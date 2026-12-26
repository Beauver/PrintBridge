package com.beauver.printbridge.slicing;

import com.beauver.printbridge.common.error.ConflictException;
import com.beauver.printbridge.common.transaction.AfterTransaction;
import com.beauver.printbridge.modelfile.analysis.FilamentUsage;
import com.beauver.printbridge.modelfile.ModelFileType;
import com.beauver.printbridge.modelfile.analysis.ModelSource;
import com.beauver.printbridge.modelfile.analysis.PlateAnalysis;
import com.beauver.printbridge.modelfile.StoredModelFile;
import com.beauver.printbridge.modelfile.StoredModelFiles;
import com.beauver.printbridge.modelfile.threemf.ProjectSettings;
import com.beauver.printbridge.modelinfo.ModelInfo;
import com.beauver.printbridge.modelinfo.ModelInfoRepository;
import com.beauver.printbridge.modelinfo.ModelInfoStatus;
import com.beauver.printbridge.settings.SettingsService.SlicingToggled;
import com.beauver.printbridge.settings.SettingsService;
import com.beauver.printbridge.settings.SlicingSettings;
import com.beauver.printbridge.settings.printer.PrinterSettings;
import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.slicing.client.SlicedGcode;
import com.beauver.printbridge.slicing.result.SliceResult;
import com.beauver.printbridge.slicing.result.SliceResultRepository;
import com.beauver.printbridge.slicing.result.SliceStatus;
import com.beauver.printbridge.slicing.result.SlicedPlate;
import com.beauver.printbridge.storage.FileStorage;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Server slicing (#15): queues files, hands jobs to the {@link SliceWorker} one at a time and
 * stores the results. The queue is the {@code slice_results} table, so it survives restarts.
 */
@ApplicationScoped
public class SlicingService {

    private static final int MAX_ERROR_LENGTH = 1000;

    @Inject
    SliceResultRepository results;

    @Inject
    ModelInfoRepository modelInfos;

    @Inject
    SettingsService settings;

    @Inject
    SlicePlanner planner;

    @Inject
    FileStorage storage;

    @Inject
    StoredModelFiles files;

    @Inject
    AfterTransaction afterTransaction;

    @Inject
    SliceWorker worker;

    @Inject
    GcodeStorage gcodeStorage;

    /** Queues a new upload while server slicing is on. Runs inside the upload's transaction. */
    @Transactional(Transactional.TxType.MANDATORY)
    public void enqueueIfEnabled(long fileId) {
        if (settings.getSlicing().enabled()) {
            queue(fileId, null, true);
        }
    }

    /**
     * Slices one file again with the admin's choice (#21), which {@link CustomResliceService}
     * checked. Refused while slicing is off or the file is already in the queue.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void resliceWith(long fileId, CustomSlice choice) {
        checkMayReslice(fileId);
        queue(fileId, choice, true);
    }

    /** Refused (409) while slicing is off or the file is queued or running. */
    public void checkMayReslice(long fileId) {
        if (!settings.getSlicing().enabled()) {
            throw new ConflictException("Server slicing is off");
        }
        Optional<SliceResult> existing = results.findByIdOptional(fileId);
        if (existing.isPresent() && existing.get().status.isPending()) {
            throw new ConflictException("This file is already being sliced");
        }
    }

    /**
     * The saved settings of a Bambu Studio / OrcaSlicer project, read from the file; empty for
     * other files, files without them, and files that are gone or not analysed yet.
     */
    public Optional<ProjectSettings> projectSettings(long fileId) {
        Optional<StoredModelFile> file = files.find(fileId);
        ModelInfo info = modelInfos.findById(fileId);
        if (file.isEmpty() || info == null || info.status != ModelInfoStatus.ANALYZED
                || info.source != ModelSource.BAMBU) {
            return Optional.empty();
        }
        Path path = storage.resolve(file.get().storagePath());
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        return ProjectSettings.read(path);
    }

    public Optional<SliceResult> find(long fileId) {
        return results.findByIdOptional(fileId);
    }

    /** The slicing results of these files, by file id; files that were never queued are left out. */
    public Map<Long, SliceResult> find(Collection<Long> fileIds) {
        if (fileIds.isEmpty()) {
            return Map.of();
        }
        return results.list("fileId in ?1", fileIds).stream()
                .collect(Collectors.toMap(result -> result.fileId, Function.identity()));
    }

    /** Switching slicing off drops waiting jobs (a running one finishes); switching it on starts the worker. */
    void onToggle(@Observes SlicingToggled toggled) {
        if (toggled.enabled()) {
            afterTransaction.onCommit(worker::wake);
        } else {
            results.deleteQueued();
        }
    }

    /** Puts jobs that were running when the backend stopped back into the queue. */
    @Transactional
    public void requeueInterrupted() {
        int count = results.requeueRunning();
        if (count > 0) {
            Log.infof("Re-queued %d interrupted slicing job(s)", count);
        }
    }

    /**
     * Takes the oldest queued job and marks it RUNNING. A job that can't be prepared (file
     * missing, no model details) fails right away and the next one is tried.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public Optional<SliceJob> claimNext() {
        SlicingSettings slicing = settings.getSlicing();
        if (!slicing.enabled() || slicing.defaultPrinter() == null) {
            return Optional.empty();
        }
        Optional<SliceResult> next = results.nextQueued();
        while (next.isPresent()) {
            SliceResult result = next.get();
            Optional<SliceJob> job = prepare(result, slicing);
            if (job.isPresent()) {
                result.status = SliceStatus.RUNNING;
                return job;
            }
            next = results.nextQueued();
        }
        return Optional.empty();
    }

    private Optional<SliceJob> prepare(SliceResult result, SlicingSettings slicing) {
        StoredModelFile file = files.find(result.fileId).orElse(null);
        Path path = null;
        if (file != null) {
            path = storage.resolve(file.storagePath());
        }
        if (file == null || !Files.isRegularFile(path)) {
            markFailed(result, "The model file is missing on disk");
            return Optional.empty();
        }
        ModelInfo info = modelInfos.findById(result.fileId);
        ModelSource source = ModelSource.MESH;
        List<Integer> plates = List.of();
        if (info != null && info.status == ModelInfoStatus.ANALYZED) {
            source = info.source;
            plates = info.plates.stream().filter(plate -> plate.size() != null).map(PlateAnalysis::index).toList();
        } else if (file.type() == ModelFileType.THREE_MF && info == null) {
            markFailed(result, "Model details aren't available yet; try again in a moment");
            return Optional.empty();
        }
        Optional<ProjectSettings> project = Optional.empty();
        if (source == ModelSource.BAMBU) {
            project = ProjectSettings.read(path);
        }
        Optional<CustomSlice> choice = result.choice();
        if (choice.isEmpty()) {
            SlicePlan plan = planner.plan(slicing, file.type(), source, plates, project);
            return Optional.of(new SliceJob(file.id(), path, plan, slicing.timeout(), slicing.saveGcode()));
        }
        // The printer or its nozzle may have been removed since the admin chose them.
        String gone = missingChoice(choice.get(), slicing);
        if (gone != null) {
            markFailed(result, gone);
            return Optional.empty();
        }
        SlicePlan plan = planner.planCustom(choice.get(), file.type(), source, plates, project);
        return Optional.of(new SliceJob(file.id(), path, plan, slicing.timeout(), slicing.saveGcode()));
    }

    /** Why the chosen printer or nozzle can't be used any more; {@code null} when they still can. */
    static String missingChoice(CustomSlice choice, SlicingSettings slicing) {
        Optional<PrinterSettings> printer = slicing.printer(choice.printer());
        if (printer.isEmpty()) {
            return "The chosen printer " + choice.printer() + " isn't one of your printers any more";
        }
        if (!printer.get().owns(choice.nozzle())) {
            return "The chosen " + choice.nozzle().stripTrailingZeros().toPlainString() + " mm nozzle isn't owned on "
                    + choice.printer() + " any more";
        }
        return null;
    }

    /**
     * Stores what the slicer returned, with the G-code it kept (#112). Ignored when the file was
     * deleted in the meantime. The row is locked, so a file that is removed meanwhile waits until
     * its G-code is on disk and then removes it too.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void complete(long fileId, SlicePlan plan, SliceResponse response, SlicedGcode gcode) {
        results.findByIdOptional(fileId, LockModeType.PESSIMISTIC_WRITE)
                .ifPresent(result -> fill(result, plan, response, gcode));
    }

    private void fill(SliceResult result, SlicePlan plan, SliceResponse response, SlicedGcode gcode) {
        Set<Integer> saved = Set.of();
        Optional<StoredModelFile> file = files.find(result.fileId);
        if (file.isPresent()) {
            saved = gcodeStorage.store(result.fileId, file.get().storagePath(), gcode);
        }
        Set<Integer> withGcode = saved;
        result.status = SliceStatus.DONE;
        result.printer = plan.printer();
        result.nozzle = plan.nozzle();
        result.madeForPrinter = plan.madeForPrinter();
        result.madeForNozzle = plan.madeForNozzle();
        result.plates = response.plates().stream()
                .map(plate -> toPlate(plate, withGcode.contains(plate.index())))
                .toList();
        result.error = null;
        result.finishedAt = Instant.now();
    }

    /**
     * Stores a slice that was made before the file existed (#111: the web slicer's slice of the
     * project it sends) as the file's result, with the choice it was sliced with, instead of
     * queueing the file. Its G-code is kept while Save G-code is on (#112); it is copied, the
     * caller still deletes its own.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void storeSliced(long fileId, SlicePlan plan, SliceResponse response, SlicedGcode gcode) {
        SliceResult result = queue(fileId, new CustomSlice(plan.printer(), plan.nozzle(), plan.process(),
                plan.filament()), false);
        SlicedGcode kept = SlicedGcode.none();
        if (settings.getSlicing().saveGcode()) {
            kept = gcode;
        }
        fill(result, plan, response, kept);
    }

    /** The saved G-code of one plate of a file (#112); empty when there is none. */
    public Optional<Path> findGcode(long fileId, int plate) {
        Optional<SliceResult> result = results.findByIdOptional(fileId);
        Optional<StoredModelFile> file = files.find(fileId);
        if (result.isEmpty() || file.isEmpty() || !hasGcode(result.get(), plate)) {
            return Optional.empty();
        }
        return gcodeStorage.find(fileId, file.get().storagePath(), plate);
    }

    /** The plates of a file with saved G-code (#112), in order. */
    public List<Integer> platesWithGcode(long fileId) {
        Optional<SliceResult> result = results.findByIdOptional(fileId);
        if (result.isEmpty() || result.get().status != SliceStatus.DONE || result.get().plates == null) {
            return List.of();
        }
        return result.get().plates.stream()
                .filter(SlicedPlate::gcodeSaved)
                .map(SlicedPlate::index)
                .sorted()
                .toList();
    }

    private static boolean hasGcode(SliceResult result, int plate) {
        if (result.status != SliceStatus.DONE || result.plates == null) {
            return false;
        }
        return result.plates.stream().anyMatch(sliced -> sliced.index() == plate && sliced.gcodeSaved());
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void fail(long fileId, String message) {
        results.findByIdOptional(fileId).ifPresent(result -> markFailed(result, message));
    }

    /**
     * @param choice the admin's choice (#21); {@code null} for the automatic rules
     * @param wake   whether the worker should pick it up; not for a result that is stored right away
     */
    private SliceResult queue(long fileId, CustomSlice choice, boolean wake) {
        SliceResult result = results.findById(fileId);
        if (result == null) {
            result = new SliceResult();
            result.fileId = fileId;
        } else {
            dropGcode(result);
        }
        result.custom = choice != null;
        result.chosenPrinter = null;
        result.chosenNozzle = null;
        result.chosenProcess = null;
        result.chosenFilament = null;
        if (choice != null) {
            result.chosenPrinter = choice.printer();
            result.chosenNozzle = choice.nozzle();
            result.chosenProcess = choice.process();
            result.chosenFilament = choice.filament();
        }
        result.status = SliceStatus.QUEUED;
        result.printer = null;
        result.nozzle = null;
        result.madeForPrinter = null;
        result.madeForNozzle = null;
        result.plates = null;
        result.error = null;
        result.queuedAt = Instant.now();
        result.finishedAt = null;
        results.persist(result);
        if (wake) {
            afterTransaction.onCommit(worker::wake);
        }
        return result;
    }

    /** A new slice replaces the old G-code; it leaves the disk once the queueing commits. */
    private void dropGcode(SliceResult result) {
        if (result.plates == null || result.plates.stream().noneMatch(SlicedPlate::gcodeSaved)) {
            return;
        }
        files.find(result.fileId).ifPresent(file -> gcodeStorage.deleteAfterCommit(file.id(), file.storagePath()));
    }

    private static void markFailed(SliceResult result, String message) {
        Log.warnf("Slicing file %d failed: %s", result.fileId, message);
        result.status = SliceStatus.FAILED;
        result.plates = null;
        result.error = truncate(message);
        result.finishedAt = Instant.now();
    }

    private static SlicedPlate toPlate(SliceResponse.Plate plate, boolean gcodeSaved) {
        List<FilamentUsage> filaments = List.of();
        if (plate.filaments() != null) {
            filaments = plate.filaments().stream()
                    .map(filament -> FilamentUsage.cleaned(filament.type(), filament.color(), filament.grams()))
                    .toList();
        }
        return new SlicedPlate(plate.index(), plate.grams(), plate.seconds(), filaments, truncate(plate.error()),
                gcodeSaved && plate.error() == null);
    }

    private static String truncate(String message) {
        if (message == null || message.length() <= MAX_ERROR_LENGTH) {
            return message;
        }
        return message.substring(0, MAX_ERROR_LENGTH);
    }
}
