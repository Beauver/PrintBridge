package com.beauver.printbridge.modelinfo;

import com.beauver.printbridge.modelfile.analysis.FilamentUsage;
import com.beauver.printbridge.modelfile.analysis.PlateAnalysis;
import com.beauver.printbridge.settings.printer.BuildPlate;
import com.beauver.printbridge.settings.printer.PrinterSettings;
import com.beauver.printbridge.settings.SlicingSettings;
import com.beauver.printbridge.slicing.result.SliceResult;
import com.beauver.printbridge.slicing.result.SliceStatus;
import com.beauver.printbridge.slicing.result.SlicedPlate;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Turns a stored analysis and server slicing result into what the detail page shows. Per plate
 * the numbers come from, in order: server slicing, the slice data saved in the file, an
 * estimate from the plate's volume. The fit check uses the current build plate of the printer the
 * file was sliced for, else of the default printer, so changing a printer applies to existing
 * requests too.
 */
@ApplicationScoped
public class ModelDetailsCalculator {

    /** What the calculation needs to know besides the stored rows. */
    public record Context(SlicingSettings settings, boolean admin) {
    }

    /** @param densities the density for estimated plates (#72); {@link FilamentDensities#NONE} for the default */
    public ModelDetails calculate(ModelInfo info, SliceResult slice, Context context, FilamentDensities densities) {
        SlicingDetails slicing = slicingInfo(slice, context);
        if (info == null) {
            return ModelDetails.withStatus(ModelInfoStatus.PENDING, slicing);
        }
        if (info.status != ModelInfoStatus.ANALYZED) {
            return ModelDetails.withStatus(info.status, slicing);
        }
        Map<Integer, SlicedPlate> sliced = serverPlates(slice);
        // Sliced with the admin's filament (another printer or nozzle): the project's colours tell more.
        boolean projectColours = slice != null && (slice.madeForNozzle != null || slice.madeForPrinter != null);
        Optional<PrinterSettings> fitPrinter = fitPrinter(slice, context);
        Optional<BuildPlate> buildPlate = fitPrinter.map(PrinterSettings::buildPlate);
        List<PlateDetails> plates = info.plates.stream()
                .map(plate -> plate(plate, sliced.get(plate.index()), projectColours, buildPlate, context, densities))
                .toList();

        List<PlateDetails> filled = plates.stream().filter(plate -> plate.grams() != null).toList();
        Double totalGrams = null;
        WeightKind weight = null;
        if (!filled.isEmpty()) {
            totalGrams = round(filled.stream().mapToDouble(PlateDetails::grams).sum(), 2);
            weight = weightKind(filled);
        }
        Long printSeconds = null;
        if (!filled.isEmpty() && filled.stream().allMatch(plate -> plate.printSeconds() != null)) {
            printSeconds = filled.stream().mapToLong(PlateDetails::printSeconds).sum();
        }
        Boolean fits = null;
        if (buildPlate.isPresent()) {
            fits = plates.stream().allMatch(plate -> plate.fits() == null || plate.fits());
        }
        return new ModelDetails(ModelInfoStatus.ANALYZED, info.source, round(info.volumeMm3 / 1000, 1),
                totalGrams, weight, printSeconds, fits, fitPrinter.map(PrinterSettings::model).orElse(null), plates,
                slicing);
    }

    /** The printer it was sliced for while it is still owned, else the default printer. */
    private static Optional<PrinterSettings> fitPrinter(SliceResult slice, Context context) {
        String slicedFor = null;
        if (slice != null && slice.status == SliceStatus.DONE) {
            slicedFor = slice.printer;
        }
        return context.settings().fitPrinter(slicedFor);
    }

    private static SlicingDetails slicingInfo(SliceResult slice, Context context) {
        if (slice == null) {
            return new SlicingDetails(context.settings().enabled(), null, null, null, null, null, false, null, null,
                    null);
        }
        String error = null;
        if (context.admin()) {
            error = slice.error;
        }
        return new SlicingDetails(context.settings().enabled(), slice.status, slice.printer, slice.nozzle,
                slice.madeForPrinter, slice.madeForNozzle, slice.custom, slice.chosenProcess, slice.chosenFilament,
                error);
    }

    private static Map<Integer, SlicedPlate> serverPlates(SliceResult slice) {
        if (slice == null || slice.status != SliceStatus.DONE || slice.plates == null) {
            return Map.of();
        }
        return slice.plates.stream().collect(Collectors.toMap(SlicedPlate::index, Function.identity(),
                (first, second) -> first));
    }

    private static PlateDetails plate(PlateAnalysis plate, SlicedPlate server, boolean projectColours,
                                  Optional<BuildPlate> buildPlate, Context context, FilamentDensities densities) {
        String sliceError = null;
        if (server != null && server.error() != null && context.admin()) {
            sliceError = server.error();
        }
        boolean gcodeSaved = server != null && server.gcodeSaved() && context.admin();
        if (plate.size() == null) {
            return new PlateDetails(plate.index(), plate.name(), null, null, null, null, null, null, null,
                    plate.filaments(), sliceError, gcodeSaved);
        }
        Boolean fits = buildPlate.map(plateSize -> plateSize.fits(plate.size())).orElse(null);
        Double grams;
        Long seconds;
        List<FilamentUsage> filaments;
        boolean estimated = false;
        if (server != null && server.error() == null && server.grams() != null) {
            grams = server.grams();
            seconds = server.seconds();
            filaments = mergeSame(server.filaments());
            if (projectColours) {
                filaments = withoutGrams(plate.filaments());
            }
        } else if (plate.grams() != null) {
            grams = plate.grams();
            seconds = plate.printSeconds();
            filaments = plate.filaments();
        } else {
            Double density = densities.densityFor(plate.index(), plate.filaments());
            grams = (double) Math.round(FilamentEstimate.grams(plate.volumeMm3(), density));
            seconds = null;
            filaments = plate.filaments();
            estimated = true;
        }
        return new PlateDetails(plate.index(), plate.name(), plate.size().width(), plate.size().depth(),
                plate.size().height(), grams, estimated, seconds, fits, filaments, sliceError, gcodeSaved);
    }

    private static WeightKind weightKind(List<PlateDetails> filled) {
        long estimated = filled.stream().filter(plate -> Boolean.TRUE.equals(plate.estimated())).count();
        if (estimated == 0) {
            return WeightKind.EXACT;
        }
        if (estimated == filled.size()) {
            return WeightKind.ESTIMATED;
        }
        return WeightKind.PARTLY_ESTIMATED;
    }

    /** One entry per type and colour; OrcaSlicer lists each slot separately. */
    private static List<FilamentUsage> mergeSame(List<FilamentUsage> filaments) {
        Map<List<String>, FilamentUsage> merged = new LinkedHashMap<>();
        for (FilamentUsage filament : filaments) {
            List<String> key = new ArrayList<>();
            key.add(filament.type());
            key.add(filament.color());
            merged.merge(key, filament, (first, second) -> new FilamentUsage(first.type(), first.color(),
                    sum(first.grams(), second.grams())));
        }
        return List.copyOf(merged.values());
    }

    private static Double sum(Double first, Double second) {
        if (first == null || second == null) {
            return Objects.requireNonNullElse(first, second);
        }
        return round(first + second, 2);
    }

    private static List<FilamentUsage> withoutGrams(List<FilamentUsage> filaments) {
        return filaments.stream().map(filament -> new FilamentUsage(filament.type(), filament.color(), null)).toList();
    }

    private static double round(double value, int decimals) {
        double factor = Math.pow(10, decimals);
        return Math.round(value * factor) / factor;
    }
}
