package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.auth.Caller;
import com.beauver.printbridge.common.error.InvalidInputException;
import com.beauver.printbridge.common.transaction.Transactions;
import com.beauver.printbridge.filamentchoice.FilamentChoiceService;
import com.beauver.printbridge.filamentchoice.FilamentSlot;
import com.beauver.printbridge.filamentchoice.FilamentSlots;
import com.beauver.printbridge.filamentchoice.dto.FilamentChoiceRequest;
import com.beauver.printbridge.modelfile.analysis.FilamentUsage;
import com.beauver.printbridge.modelinfo.ModelInfoService;
import com.beauver.printbridge.modelinfo.dto.ModelInfoDto;
import com.beauver.printbridge.printrequest.AfterAnalysis;
import com.beauver.printbridge.printrequest.NewPrintRequest;
import com.beauver.printbridge.printrequest.PrintRequestService;
import com.beauver.printbridge.printrequest.dto.PrintRequestDto;
import com.beauver.printbridge.printrequest.file.UploadedModel;
import com.beauver.printbridge.settings.SettingsService;
import com.beauver.printbridge.slicing.SlicingService;
import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.webslicer.dto.EditorLayoutDto;
import com.beauver.printbridge.webslicer.dto.EditorSlotDto;
import com.beauver.printbridge.webslicer.dto.SendDraftRequestDto;
import com.beauver.printbridge.webslicer.dto.SendFileRequestDto;
import com.beauver.printbridge.webslicer.dto.SendMode;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * <i>Send to PrintBridge</i> (#111): the editor's project becomes a request file, like an upload. A
 * finished slice of exactly that project becomes its slicing result; otherwise it is queued as
 * usual. The slots' Spoolman filaments become its filament choices.
 */
@ApplicationScoped
public class EditorSendService {

    @Inject
    WebSlicerService webSlicer;

    @Inject
    EditorSliceService slices;

    @Inject
    PrintRequestService requests;

    @Inject
    SlicingService slicing;

    @Inject
    ModelInfoService modelInfo;

    @Inject
    FilamentChoiceService filamentChoices;

    @Inject
    SettingsService settings;

    @Inject
    Transactions transactions;

    /** A new request with the draft's project as its file; the draft is closed afterwards. */
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public PrintRequestDto sendDraft(long draftId, SendDraftRequestDto request, Caller caller) {
        EditorSource source = webSlicer.getDraftSource(draftId, caller);
        SendableProject project = slices.writeForSending(source, request.layout(), request.sliceId(), caller);
        try {
            NewPrintRequest newRequest = new NewPrintRequest(request.name(), request.description(),
                    uploadOf(source, project), null, request.quantity());
            PrintRequestDto created = requests.create(caller.id(), newRequest,
                    afterAnalysis(project, request.layout()));
            webSlicer.deleteDraft(draftId, caller);
            return created;
        } finally {
            deleteQuietly(project.file());
        }
    }

    /**
     * Adds the project to the request of the edited file, or puts it in that file's place; the same
     * rules as adding and removing files apply (409 when the caller may not).
     */
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public PrintRequestDto sendFile(long requestId, long fileId, SendFileRequestDto request, Caller caller) {
        EditorSource source = webSlicer.getFileSource(requestId, fileId, caller);
        SendableProject project = slices.writeForSending(source, request.layout(), request.sliceId(), caller);
        try {
            UploadedModel upload = uploadOf(source, project);
            AfterAnalysis afterAnalysis = afterAnalysis(project, request.layout());
            if (request.mode() == SendMode.REPLACE_FILE) {
                return requests.replaceFile(requestId, fileId, upload, caller, afterAnalysis);
            }
            return requests.addFile(requestId, upload, 1, caller, afterAnalysis);
        } finally {
            deleteQuietly(project.file());
        }
    }

    /** The project under the edited file's name, as a 3MF: {@code part.stl} becomes {@code part.3mf}. */
    private static UploadedModel uploadOf(EditorSource source, SendableProject project) {
        try {
            return new UploadedModel(projectName(source.filename()), project.file(), Files.size(project.file()));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the written project", e);
        }
    }

    static String projectName(String filename) {
        String name = filename;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return name + ".3mf";
    }

    /** Stores the slice or queues the file, then chooses the slots' filaments. */
    private AfterAnalysis afterAnalysis(SendableProject project, EditorLayoutDto layout) {
        Optional<EditorSlice> slice = project.slice();
        return fileId -> {
            if (slice.isPresent()) {
                EditorSlice sliced = slice.get();
                transactions.run(() -> slicing.storeSliced(fileId, sliced.plan(), sliced.response(), sliced.gcode()));
            } else {
                transactions.run(() -> slicing.enqueueIfEnabled(fileId));
            }
            transactions.run(() -> chooseFilaments(fileId, layout.slots(), slice.map(EditorSlice::response)));
        };
    }

    /**
     * The slots' Spoolman filaments as the file's filament choices, as if picked with the picker
     * (#11): per sliced colour of the slot when there is a slice, else per colour of the file that
     * matches a slot. A colour the file doesn't list (anymore) is skipped.
     */
    private void chooseFilaments(long fileId, List<EditorSlotDto> slots, Optional<SliceResponse> response) {
        if (!settings.getSpoolman().colorSelection()) {
            return;
        }
        ModelInfoDto info = modelInfo.describe(List.of(fileId), false).get(fileId);
        List<FilamentChoiceRequest> choices = new ArrayList<>();
        if (response.isPresent()) {
            choices = slicedChoices(slots, response.get());
        } else {
            choices = matchingChoices(slots, FilamentSlots.of(info));
        }
        for (FilamentChoiceRequest choice : choices) {
            try {
                filamentChoices.choose(fileId, info, choice);
            } catch (InvalidInputException e) {
                Log.infof("Filament %d not chosen for file %d: %s", choice.spoolmanFilamentId(), fileId,
                        e.getMessage());
            }
        }
    }

    /** Per plate, each colour the slicer reported for a slot with a Spoolman filament. */
    static List<FilamentChoiceRequest> slicedChoices(List<EditorSlotDto> slots, SliceResponse response) {
        List<FilamentChoiceRequest> choices = new ArrayList<>();
        for (SliceResponse.Plate plate : response.plates()) {
            if (plate.filaments() == null) {
                continue;
            }
            for (SliceResponse.Filament filament : plate.filaments()) {
                Long spoolmanFilamentId = spoolmanFilamentOf(slots, filament.slot());
                if (spoolmanFilamentId != null) {
                    FilamentUsage usage = FilamentUsage.cleaned(filament.type(), filament.color(), filament.grams());
                    choices.add(new FilamentChoiceRequest(false, plate.index(), usage.type(), usage.color(),
                            spoolmanFilamentId));
                }
            }
        }
        return choices;
    }

    /**
     * The file's colours that a slot with a Spoolman filament has (same colour, and the same type
     * when both are known); a file without colours takes the filament of its only slot.
     */
    static List<FilamentChoiceRequest> matchingChoices(List<EditorSlotDto> slots, List<FilamentSlot> fileSlots) {
        List<FilamentChoiceRequest> choices = new ArrayList<>();
        for (FilamentSlot fileSlot : fileSlots) {
            if (fileSlot.isWholeItem()) {
                if (slots.size() == 1 && slots.getFirst().spoolmanFilamentId() != null) {
                    choices.add(new FilamentChoiceRequest(true, null, null, null,
                            slots.getFirst().spoolmanFilamentId()));
                }
                continue;
            }
            slots.stream()
                    .filter(slot -> slot.spoolmanFilamentId() != null)
                    .filter(slot -> matches(slot, fileSlot))
                    .findFirst()
                    .ifPresent(slot -> choices.add(new FilamentChoiceRequest(false, fileSlot.plateIndex(),
                            fileSlot.type(), fileSlot.color(), slot.spoolmanFilamentId())));
        }
        return choices;
    }

    private static boolean matches(EditorSlotDto slot, FilamentSlot fileSlot) {
        if (slot.color() == null || fileSlot.color() == null || !slot.color().equalsIgnoreCase(fileSlot.color())) {
            return false;
        }
        return slot.type() == null || fileSlot.type() == null || slot.type().equalsIgnoreCase(fileSlot.type());
    }

    private static Long spoolmanFilamentOf(List<EditorSlotDto> slots, Integer slot) {
        if (slot == null || slot < 1 || slot > slots.size()) {
            return null;
        }
        return slots.get(slot - 1).spoolmanFilamentId();
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            Log.warnf(e, "Could not delete %s", file);
        }
    }
}
