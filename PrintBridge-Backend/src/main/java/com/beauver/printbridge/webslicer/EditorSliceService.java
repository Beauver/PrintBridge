package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.auth.Caller;
import com.beauver.printbridge.common.error.InvalidInputException;
import com.beauver.printbridge.common.error.ResourceNotFoundException;
import com.beauver.printbridge.common.error.UnprocessableContentException;
import com.beauver.printbridge.filamentchoice.ChoiceSource;
import com.beauver.printbridge.filamentchoice.dto.FilamentChoiceDto;
import com.beauver.printbridge.modelfile.analysis.ModelSource;
import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.exception.ModelTooDetailedException;
import com.beauver.printbridge.modelfile.geometry.Transform;
import com.beauver.printbridge.modelfile.mesh.PreviewBed;
import com.beauver.printbridge.modelfile.project.InvalidLayoutException;
import com.beauver.printbridge.modelfile.project.LayoutObject;
import com.beauver.printbridge.modelfile.project.LayoutPlate;
import com.beauver.printbridge.modelfile.project.ProjectFileWriter;
import com.beauver.printbridge.modelfile.project.ProjectLayout;
import com.beauver.printbridge.modelfile.project.SourceKind;
import com.beauver.printbridge.modelfile.threemf.ProjectSettings;
import com.beauver.printbridge.modelinfo.ModelInfoStatus;
import com.beauver.printbridge.modelinfo.WeightKind;
import com.beauver.printbridge.modelinfo.dto.FilamentDto;
import com.beauver.printbridge.modelinfo.dto.ModelInfoDto;
import com.beauver.printbridge.modelinfo.dto.PlateDto;
import com.beauver.printbridge.preview.PreviewService;
import com.beauver.printbridge.pricing.PricedItem;
import com.beauver.printbridge.pricing.PricingService;
import com.beauver.printbridge.printrequest.dto.EstimatedPriceDto;
import com.beauver.printbridge.settings.SettingsService;
import com.beauver.printbridge.settings.SlicingSettings;
import com.beauver.printbridge.settings.printer.PrinterSettings;
import com.beauver.printbridge.slicing.CustomResliceService;
import com.beauver.printbridge.slicing.PrioritySliceQueue;
import com.beauver.printbridge.slicing.SlicePlan;
import com.beauver.printbridge.slicing.SlicerService;
import com.beauver.printbridge.slicing.SlicingService;
import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.slicing.dto.ResliceChoiceDto;
import com.beauver.printbridge.slicing.dto.SlicerProfilesDto;
import com.beauver.printbridge.slicing.result.SliceResult;
import com.beauver.printbridge.slicing.result.SliceStatus;
import com.beauver.printbridge.webslicer.dto.EditorLayoutDto;
import com.beauver.printbridge.webslicer.dto.EditorPlateDto;
import com.beauver.printbridge.webslicer.dto.EditorPrinterDto;
import com.beauver.printbridge.webslicer.dto.EditorSliceChoiceDto;
import com.beauver.printbridge.webslicer.dto.EditorSliceDto;
import com.beauver.printbridge.webslicer.dto.EditorSliceFilamentDto;
import com.beauver.printbridge.webslicer.dto.EditorSliceOptionsDto;
import com.beauver.printbridge.webslicer.dto.EditorSlicePlateDto;
import com.beauver.printbridge.webslicer.dto.EditorSliceRequestDto;
import com.beauver.printbridge.webslicer.dto.EditorSlotDto;
import com.beauver.printbridge.webslicer.dto.PartSlotDto;
import com.beauver.printbridge.webslicer.dto.PlacedObjectDto;
import com.beauver.printbridge.webslicer.dto.SliceOverridesDto;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * Slicing the editor's arrangement (#109): what the slice settings offer, checking a choice like
 * "Re-slice with…" (#21) does, writing the arrangement as an OrcaSlicer project and having it
 * sliced before the queued files. The result is kept for {@link #RESULT_LIFETIME}; it isn't the
 * file's slicing result.
 */
@ApplicationScoped
public class EditorSliceService {

    static final Duration RESULT_LIFETIME = Duration.ofHours(1);
    static final String SLICE_NOT_FOUND = "Slice not found";
    /** Transforms are in mm: anything this far off the bed is a mistake. */
    private static final double MAX_COORDINATE = 100_000;
    private static final double MIN_DETERMINANT = 1e-9;

    @Inject
    WebSlicerService webSlicer;

    @Inject
    SettingsService settings;

    @Inject
    SlicingService slicing;

    @Inject
    SlicerService slicer;

    @Inject
    ProjectFileWriter writer;

    @Inject
    PrioritySliceQueue queue;

    @Inject
    EditorSliceStore store;

    @Inject
    PricingService pricing;

    /** The same limit as the editor scene: a model the editor couldn't open isn't sliced either. */
    @ConfigProperty(name = "printbridge.preview.max-triangles", defaultValue = "2000000")
    long maxTriangles;

    /** The printers, whether the model is a project, and where the slice settings start. */
    public EditorSliceOptionsDto getOptions(EditorSource source) {
        SlicingSettings slicingSettings = settings.getSlicing();
        List<PrinterSettings> printers = readyPrinters(slicingSettings);
        Optional<ProjectSettings> project = projectOf(source);
        SliceResult lastResult = null;
        if (source.requestFile()) {
            lastResult = slicing.find(source.fileId()).orElse(null);
        }
        ResliceChoiceDto start = CustomResliceService.start(printers, slicingSettings.defaultPrinter(), project,
                lastResult);
        EditorSliceChoiceDto startChoice = new EditorSliceChoiceDto(start.printerId(), start.nozzle(),
                project.isPresent() && start.process() == null, start.process(),
                project.isPresent() && start.filament() == null, start.filament());
        String projectPrinter = null;
        BigDecimal projectNozzle = null;
        SliceOverridesDto projectOverrides = null;
        if (project.isPresent()) {
            projectPrinter = project.get().printerModel();
            projectNozzle = project.get().nozzle();
            projectOverrides = SliceOverrides.fromSettings(project.get().keptSettings());
        }
        int projectSlots = project.map(ProjectSettings::filamentSlots).orElse(0);
        return new EditorSliceOptionsDto(printers.stream().map(EditorSliceService::toDto).toList(),
                project.isPresent(), projectPrinter, projectNozzle, startChoice, projectOverrides, projectSlots,
                settings.getSpoolman().colorSelection());
    }

    /**
     * The process and filament profiles for one of the owned printers and its nozzle, like the
     * admin's {@code /slicer/profiles} but for everyone who may use the web slicer.
     */
    public SlicerProfilesDto getProfiles(long printerId, BigDecimal nozzle, Caller caller) {
        webSlicer.checkAvailable(caller);
        PrinterSettings printer = readyPrinter(settings.getSlicing(), printerId);
        if (nozzle == null || !printer.owns(nozzle)) {
            throw new InvalidInputException("You don't own a " + mm(nozzle) + " nozzle for " + printer.model());
        }
        return slicer.profiles(printer.model(), nozzle);
    }

    /**
     * Infill, walls and supports of a process profile, to start the overrides from.
     *
     * @throws com.beauver.printbridge.slicing.client.SlicerException (503) when the slicer can't
     *                                                                 be asked
     */
    public SliceOverridesDto getProcessOverrides(String process, Caller caller) {
        webSlicer.checkAvailable(caller);
        if (process == null || process.isBlank()) {
            throw new InvalidInputException("Choose a process profile");
        }
        return SliceOverrides.fromSettings(slicer.processSettings(process.trim()));
    }

    /**
     * Checks the choice and the arrangement, writes the project and queues it before the files.
     * {@code source} was resolved for the caller, which checked that the web slicer is available.
     * Replaces the caller's slice that is still waiting. 400 for an invalid choice or arrangement,
     * 422 for a model the editor can't open, 503 when the slicer can't be asked for its profiles.
     */
    public EditorSliceDto slice(EditorSource source, EditorSliceRequestDto request, Caller caller) {
        SlicingSettings slicingSettings = settings.getSlicing();
        PrinterSettings printer = readyPrinter(slicingSettings, request.printerId());
        BigDecimal nozzle = request.nozzle();
        if (!printer.owns(nozzle)) {
            throw new InvalidInputException("You don't own a " + mm(nozzle) + " nozzle for " + printer.model());
        }
        if (!SliceOverrides.isComplete(request.overrides())) {
            throw new InvalidInputException("Fill in the infill, wall loops and supports");
        }
        Optional<ProjectSettings> project = projectOf(source);
        String process = checkProcess(request, project, printer, nozzle);
        String filament = checkFilament(request, project);
        checkProfiles(printer, nozzle, process, filament);
        Arrangement arrangement = arrange(request.plates(), request.objects(), request.slots().size(),
                PreviewService.bed(printer));
        Map<String, String> overrides = SliceOverrides.toSettings(request.overrides());
        List<String> projectColors = List.of();
        if (filament == null) {
            projectColors = projectColorsOf(request.slots());
        }
        Path file = writeProject(source, slicedLayout(request, arrangement, projectColors));
        Map<String, String> processOverrides = Map.of();
        if (process != null) {
            processOverrides = overrides;
        }
        List<String> profileColors = List.of();
        if (filament != null) {
            profileColors = request.slots().stream().map(slot -> Objects.requireNonNullElse(slot.color(), ""))
                    .toList();
        }
        // On the printer and nozzle it was made for, a project keeps its own printer settings, also with
        // a chosen process: OrcaSlicer resolves overlapping parts differently with a loaded printer profile.
        boolean projectPrinter = CustomResliceService.ownSettingsPossible(project, printer.model(), nozzle);
        SlicePlan plan = new SlicePlan("3mf", IntStream.rangeClosed(1, arrangement.plates().size()).boxed().toList(),
                printer.model(), nozzle, projectPrinter, process, filament, request.slots().size(),
                processOverrides, false, null, null, profileColors);
        EditorSlice slice = new EditorSlice(caller.id(), source, request, file, plan, slicingSettings.timeout(),
                arrangement.plates(), true);
        store.add(slice);
        queue.add(slice);
        return toDto(slice);
    }

    /**
     * Writes the project the editor sends to PrintBridge (#111), with the slots' colours in the
     * project. When {@code sliceId} is a finished slice of the caller, of this file and of exactly
     * this layout, the file is written the way it was sliced (on that printer's bed, with its
     * settings) and the slice comes along. Otherwise the plates are placed on the bed of the printer
     * server slicing will use: the project's own when it is owned, else the default printer.
     * 400 for an invalid layout, 422 for a model the editor can't open.
     *
     * @param sliceId the editor's last slice; {@code null} when it has none
     */
    public SendableProject writeForSending(EditorSource source, EditorLayoutDto layout, String sliceId,
                                           Caller caller) {
        List<String> projectColors = projectColorsOf(layout.slots());
        Optional<EditorSlice> slice = matchingSlice(source, layout, sliceId, caller);
        if (slice.isPresent()) {
            EditorSliceRequestDto request = slice.get().request();
            PrinterSettings printer = readyPrinter(settings.getSlicing(), request.printerId());
            Arrangement arrangement = arrange(layout.plates(), layout.objects(), layout.slots().size(),
                    PreviewService.bed(printer));
            Path file = writeProject(source, slicedLayout(request, arrangement, projectColors));
            return new SendableProject(file, slice);
        }
        String projectPrinter = projectOf(source).map(ProjectSettings::printerModel).orElse(null);
        PreviewBed bed = settings.getSlicing().fitPrinter(projectPrinter).map(PreviewService::bed)
                .orElseThrow(() -> new InvalidInputException("Set up a printer for server slicing first"));
        Arrangement arrangement = arrange(layout.plates(), layout.objects(), layout.slots().size(), bed);
        ProjectLayout written = new ProjectLayout(bed, arrangement.layout().plates(), Map.of(), projectColors,
                layout.slots().size());
        return new SendableProject(writeProject(source, written), Optional.empty());
    }

    /**
     * The slice to send along: finished, of the caller and this file, and of the same layout. Its
     * printer must still be one of the owned printers, so the file can be written on its bed.
     */
    private Optional<EditorSlice> matchingSlice(EditorSource source, EditorLayoutDto layout, String sliceId,
                                                Caller caller) {
        if (sliceId == null) {
            return Optional.empty();
        }
        return store.findOwn(sliceId, caller.id())
                .filter(slice -> slice.status() == SliceStatus.DONE)
                .filter(slice -> slice.source().equals(source))
                .filter(slice -> sameLayout(slice.request(), layout))
                .filter(slice -> readyPrinters(settings.getSlicing()).stream()
                        .anyMatch(printer -> printer.id() == slice.request().printerId()));
    }

    private static boolean sameLayout(EditorSliceRequestDto sliced, EditorLayoutDto layout) {
        return sliced.plates().equals(layout.plates()) && sliced.objects().equals(layout.objects())
                && sliced.slots().equals(layout.slots());
    }

    /** The layout as a slice writes it: with the project's own settings the overrides go into the project. */
    private static ProjectLayout slicedLayout(EditorSliceRequestDto request, Arrangement arrangement,
                                              List<String> projectColors) {
        Map<String, String> projectSettings = Map.of();
        if (request.projectSettings()) {
            projectSettings = SliceOverrides.toSettings(request.overrides());
        }
        return new ProjectLayout(arrangement.layout().bed(), arrangement.layout().plates(), projectSettings,
                projectColors, request.slots().size());
    }

    /** A slice of the caller; 404 for someone else's or one that is gone. */
    public EditorSliceDto getSlice(String id, Caller caller) {
        webSlicer.checkAvailable(caller);
        return store.findOwn(id, caller.id())
                .map(this::toDto)
                .orElseThrow(() -> new ResourceNotFoundException(SLICE_NOT_FOUND));
    }

    /**
     * The G-code of one of the editor's plates of the caller's own finished slice, for the preview
     * (#113). Kept whatever <i>Save G-code</i> says: that only decides what a request file keeps.
     */
    public Path getPlateGcode(String id, int plate, Caller caller) {
        webSlicer.checkAvailable(caller);
        EditorSlice slice = store.findOwn(id, caller.id())
                .orElseThrow(() -> new ResourceNotFoundException(SLICE_NOT_FOUND));
        return slice.gcodeOfPlate(plate)
                .filter(Files::isRegularFile)
                .orElseThrow(() -> new ResourceNotFoundException("This plate has no G-code"));
    }

    /** Forgets results older than {@link #RESULT_LIFETIME}; returns how many. */
    public int deleteOldSlices(Instant now) {
        return store.removeFinishedBefore(now.minus(RESULT_LIFETIME));
    }

    private static List<PrinterSettings> readyPrinters(SlicingSettings slicingSettings) {
        return slicingSettings.printers().stream().filter(PrinterSettings::readyForSlicing).toList();
    }

    private static PrinterSettings readyPrinter(SlicingSettings slicingSettings, long printerId) {
        return readyPrinters(slicingSettings).stream()
                .filter(candidate -> candidate.id() == printerId)
                .findFirst()
                .orElseThrow(() -> new InvalidInputException("Choose one of your printers"));
    }

    /** The project's saved settings: only Bambu Studio / OrcaSlicer projects, as the slicing rules read them. */
    private Optional<ProjectSettings> projectOf(EditorSource source) {
        if (writer.getSourceKind(source.path(), source.type()) != SourceKind.SLICER_PROJECT) {
            return Optional.empty();
        }
        return ProjectSettings.read(source.path());
    }

    /** The chosen process; {@code null} for the project's own. */
    private static String checkProcess(EditorSliceRequestDto request, Optional<ProjectSettings> project,
                                       PrinterSettings printer, BigDecimal nozzle) {
        if (request.projectSettings()) {
            if (!CustomResliceService.ownSettingsPossible(project, printer.model(), nozzle)) {
                throw new InvalidInputException("The project's own settings only work on the printer and nozzle "
                        + "it was made for; choose a process profile");
            }
            return null;
        }
        String process = blankToNull(request.process());
        if (process == null) {
            throw new InvalidInputException("Choose a process profile");
        }
        return process;
    }

    /**
     * The chosen filament; {@code null} for the project's own, which need exactly the project's slots
     * (its filament settings are per slot).
     */
    private static String checkFilament(EditorSliceRequestDto request, Optional<ProjectSettings> project) {
        if (request.projectFilaments()) {
            if (project.isEmpty()) {
                throw new InvalidInputException("Only projects have filaments of their own; choose a filament "
                        + "profile");
            }
            int projectSlots = project.get().filamentSlots();
            if (request.slots().size() != projectSlots) {
                throw new InvalidInputException("The project's filaments need its " + projectSlots
                        + " filament slots; choose a filament profile");
            }
            return null;
        }
        String filament = blankToNull(request.filament());
        if (filament == null) {
            throw new InvalidInputException("Choose a filament profile");
        }
        return filament;
    }

    private void checkProfiles(PrinterSettings printer, BigDecimal nozzle, String process, String filament) {
        if (process == null && filament == null) {
            return;
        }
        SlicerProfilesDto profiles = slicer.profiles(printer.model(), nozzle);
        if (process != null && !profiles.processes().contains(process)) {
            throw new InvalidInputException("The process profile " + process + " doesn't exist for "
                    + printer.model() + " with a " + mm(nozzle) + " nozzle");
        }
        if (filament != null && !profiles.filaments().contains(filament)) {
            throw new InvalidInputException("The filament profile " + filament + " doesn't exist for "
                    + printer.model() + " with a " + mm(nozzle) + " nozzle");
        }
    }

    /** The plates with objects, in order, as a layout on {@code bed}; empty plates aren't sliced. */
    static Arrangement arrange(List<EditorPlateDto> plates, List<PlacedObjectDto> objects, int slotCount,
                               PreviewBed bed) {
        Map<Integer, EditorPlateDto> platesByIndex = new LinkedHashMap<>();
        plates.stream()
                .sorted(Comparator.comparingInt(EditorPlateDto::index))
                .forEach(plate -> {
                    if (platesByIndex.putIfAbsent(plate.index(), plate) != null) {
                        throw new InvalidInputException("Plate " + plate.index() + " is listed twice");
                    }
                });
        Map<Integer, List<LayoutObject>> objectsByPlate = new LinkedHashMap<>();
        for (PlacedObjectDto object : objects) {
            if (!platesByIndex.containsKey(object.plate())) {
                throw new InvalidInputException("Object " + object.buildItem()
                        + " is on a plate that doesn't exist");
            }
            objectsByPlate.computeIfAbsent(object.plate(), plate -> new ArrayList<>())
                    .add(new LayoutObject(object.buildItem(), placementOf(object),
                            partSlotsOf(object, slotCount)));
        }
        List<LayoutPlate> layoutPlates = new ArrayList<>();
        List<EditorPlateDto> slicedPlates = new ArrayList<>();
        for (EditorPlateDto plate : platesByIndex.values()) {
            List<LayoutObject> onPlate = objectsByPlate.get(plate.index());
            if (onPlate != null) {
                layoutPlates.add(new LayoutPlate(plate.name(), onPlate));
                slicedPlates.add(plate);
            }
        }
        return new Arrangement(new ProjectLayout(bed, layoutPlates, Map.of(), List.of(), 0), slicedPlates);
    }

    /** The slot per part id; every slot must be one of the request's. */
    private static Map<Integer, Integer> partSlotsOf(PlacedObjectDto object, int slotCount) {
        Map<Integer, Integer> slots = new HashMap<>();
        for (PartSlotDto part : object.parts()) {
            if (part.slot() > slotCount) {
                throw new InvalidInputException("Object " + object.buildItem() + " uses filament slot "
                        + part.slot() + ", which doesn't exist");
            }
            if (slots.put(part.part(), part.slot()) != null) {
                throw new InvalidInputException("Object " + object.buildItem() + " lists part " + part.part()
                        + " twice");
            }
        }
        return slots;
    }

    /** The colours to write into the project's own filaments: only when every slot has one. */
    private static List<String> projectColorsOf(List<EditorSlotDto> slots) {
        if (slots.stream().anyMatch(slot -> slot.color() == null)) {
            return List.of();
        }
        return slots.stream().map(EditorSlotDto::color).toList();
    }

    private static Transform placementOf(PlacedObjectDto object) {
        double[] values = object.placement().stream().mapToDouble(Double::doubleValue).toArray();
        String invalid = "Object " + object.buildItem() + " has an invalid place";
        Transform placement = Transform.of(values).orElseThrow(() -> new InvalidInputException(invalid));
        for (double value : values) {
            if (Math.abs(value) > MAX_COORDINATE) {
                throw new InvalidInputException(invalid);
            }
        }
        // Mirrored or flattened objects can't be printed (and the editor can't make them).
        if (placement.determinant() < MIN_DETERMINANT) {
            throw new InvalidInputException(invalid);
        }
        return placement;
    }

    private Path writeProject(EditorSource source, ProjectLayout layout) {
        Path file;
        try {
            file = Files.createTempFile("printbridge-editor-slice-", ".3mf");
        } catch (IOException e) {
            throw new IllegalStateException("Could not create a temporary file", e);
        }
        try {
            writer.write(source.path(), source.type(), layout, file, maxTriangles);
            return file;
        } catch (InvalidLayoutException e) {
            deleteQuietly(file);
            throw new InvalidInputException(e.getMessage());
        } catch (ModelTooDetailedException e) {
            deleteQuietly(file);
            throw new UnprocessableContentException(WebSlicerService.TOO_DETAILED);
        } catch (ModelAnalysisException | RuntimeException e) {
            deleteQuietly(file);
            Log.infof(e, "No project written for %s", source.path().getFileName());
            throw new UnprocessableContentException(WebSlicerService.CANNOT_OPEN);
        }
    }

    private EditorSliceDto toDto(EditorSlice slice) {
        SliceStatus status = slice.status();
        SlicePlan plan = slice.plan();
        if (status != SliceStatus.DONE) {
            return new EditorSliceDto(slice.id(), status, slice.error(), plan.printer(), plan.nozzle(), List.of(),
                    null, null, null, null);
        }
        List<EditorSlicePlateDto> plates = platesOf(slice);
        Double grams = null;
        Long printSeconds = null;
        for (EditorSlicePlateDto plate : plates) {
            if (plate.grams() != null) {
                grams = sum(grams, plate.grams());
            }
            if (plate.printSeconds() != null) {
                printSeconds = sum(printSeconds, plate.printSeconds());
            }
        }
        EstimatedPriceDto price = pricing.estimate(List.of(new PricedItem(1, false, infoOf(plates, grams,
                        printSeconds), choicesOf(plates, slice.slots()))))
                .map(estimate -> new EstimatedPriceDto(estimate.amount(), estimate.partial()))
                .orElse(null);
        return new EditorSliceDto(slice.id(), status, null, plan.printer(), plan.nozzle(), plates, grams,
                printSeconds, price, settings.getCurrency());
    }

    /** The slicer's plates with the editor's index and name. */
    private static List<EditorSlicePlateDto> platesOf(EditorSlice slice) {
        List<EditorSlicePlateDto> plates = new ArrayList<>();
        for (SliceResponse.Plate plate : slice.response().plates()) {
            int position = plate.index() - 1;
            if (position < 0 || position >= slice.plates().size()) {
                continue;
            }
            EditorPlateDto editorPlate = slice.plates().get(position);
            List<EditorSliceFilamentDto> filaments = List.of();
            if (plate.filaments() != null) {
                filaments = plate.filaments().stream()
                        .map(filament -> new EditorSliceFilamentDto(filament.slot(), filament.type(),
                                filament.color(), filament.grams()))
                        .toList();
            }
            plates.add(new EditorSlicePlateDto(editorPlate.index(), editorPlate.name(), plate.grams(),
                    plate.seconds(), filaments, plate.error()));
        }
        return plates;
    }

    /** The result as model info, so the price is worked out like a request file's. */
    private static ModelInfoDto infoOf(List<EditorSlicePlateDto> plates, Double grams, Long printSeconds) {
        List<PlateDto> plateInfo = plates.stream()
                .filter(plate -> plate.grams() != null)
                .map(plate -> new PlateDto(plate.index(), plate.name(), null, null, null, plate.grams(), false,
                        plate.printSeconds(), null, filamentsOf(plate), null, false))
                .toList();
        return new ModelInfoDto(ModelInfoStatus.ANALYZED, ModelSource.BAMBU, null, grams, WeightKind.EXACT,
                printSeconds, null, null, plateInfo, null);
    }

    private static List<FilamentDto> filamentsOf(EditorSlicePlateDto plate) {
        return plate.filaments().stream()
                .map(filament -> new FilamentDto(filament.type(), filament.color(), filament.grams()))
                .toList();
    }

    /**
     * The Spoolman filaments of the slots as choices for the sliced colours, so a slot's filament
     * prices what the plate uses of that slot.
     */
    private static List<FilamentChoiceDto> choicesOf(List<EditorSlicePlateDto> plates, List<EditorSlotDto> slots) {
        List<FilamentChoiceDto> choices = new ArrayList<>();
        for (EditorSlicePlateDto plate : plates) {
            for (EditorSliceFilamentDto filament : plate.filaments()) {
                Integer slot = filament.slot();
                if (slot == null || slot < 1 || slot > slots.size()) {
                    continue;
                }
                Long spoolmanFilamentId = slots.get(slot - 1).spoolmanFilamentId();
                if (spoolmanFilamentId != null) {
                    choices.add(new FilamentChoiceDto(null, false, plate.index(), filament.type(), filament.color(),
                            spoolmanFilamentId, null, null, null, null, List.of(), null, false, null, null, null,
                            false, ChoiceSource.MANUAL));
                }
            }
        }
        return choices;
    }

    private static EditorPrinterDto toDto(PrinterSettings printer) {
        return new EditorPrinterDto(printer.id(), printer.model(), printer.ownedNozzles(), printer.defaultNozzle(),
                printer.process(), printer.filament(), PreviewService.bed(printer));
    }

    private static double sum(Double total, double value) {
        if (total == null) {
            return value;
        }
        return total + value;
    }

    private static long sum(Long total, long value) {
        if (total == null) {
            return value;
        }
        return total + value;
    }

    private static String mm(BigDecimal nozzle) {
        if (nozzle == null) {
            return "?";
        }
        return nozzle.stripTrailingZeros().toPlainString() + " mm";
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            Log.warnf(e, "Could not delete %s", file);
        }
    }

    /**
     * The layout to write, and the editor's plates it slices in the layout's order.
     */
    record Arrangement(ProjectLayout layout, List<EditorPlateDto> plates) {
    }
}
