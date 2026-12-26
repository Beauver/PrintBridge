package com.beauver.printbridge.support;

import com.beauver.printbridge.slicing.SlicePlan;
import com.beauver.printbridge.slicing.client.GcodeSlice;
import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.slicing.client.SlicedGcode;
import com.beauver.printbridge.slicing.client.SlicerClient;
import com.beauver.printbridge.slicing.client.SlicerException;
import com.beauver.printbridge.slicing.client.SlicerPrinter;
import com.beauver.printbridge.slicing.client.SlicerProfiles;
import jakarta.annotation.Priority;
import jakarta.inject.Singleton;
import jakarta.enterprise.inject.Alternative;

import java.math.BigDecimal;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Replaces the slicer service in @QuarkusTest tests: records the plans and answers as told.
 * A singleton (no client proxy), so tests can set its public fields directly.
 */
@Alternative
@Priority(1)
@Singleton
public class FakeSlicerClient extends SlicerClient {

    public final List<SlicePlan> plans = new CopyOnWriteArrayList<>();
    /** The files that were sliced, as they were sent (the editor's are deleted afterwards). */
    public final List<byte[]> files = new CopyOnWriteArrayList<>();
    public Map<String, String> processSettings;
    public boolean configured;
    public RuntimeException failure;
    public Function<SlicePlan, SliceResponse> answer;
    /** How many slices asked for G-code (#112). */
    public int gcodeSlices;

    public FakeSlicerClient() {
        reset();
    }

    public final void reset() {
        plans.clear();
        files.clear();
        processSettings = Map.of("sparse_infill_density", "15%", "wall_loops", "2", "enable_support", "0");
        configured = true;
        failure = null;
        gcodeSlices = 0;
        answer = plan -> new SliceResponse(plan.plates().stream()
                .map(index -> new SliceResponse.Plate(index, 20.0 + index, 600L * index,
                        List.of(new SliceResponse.Filament(1, "PLA", "#00FF00", 20.0 + index)), null))
                .toList());
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    @Override
    public String version() {
        throwIfFailing();
        return "2.5.0";
    }

    @Override
    public List<SlicerPrinter> printers() {
        throwIfFailing();
        return List.of(new SlicerPrinter("Bambu Lab P1S", "BBL", List.of(new SlicerPrinter.Nozzle(
                new BigDecimal("0.4"), "Bambu Lab P1S 0.4 nozzle", new SlicerPrinter.Bed(256, 256, 250)))));
    }

    @Override
    public SlicerProfiles profiles(String printer, BigDecimal nozzle) {
        throwIfFailing();
        return new SlicerProfiles(printer + " " + nozzle.toPlainString() + " nozzle", List.of("0.20mm Standard"),
                List.of("PLA Basic"));
    }

    @Override
    public Map<String, String> processSettings(String process) {
        throwIfFailing();
        return processSettings;
    }

    @Override
    public SliceResponse slice(Path file, SlicePlan plan, Duration timeout) {
        plans.add(plan);
        try {
            files.add(Files.readAllBytes(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        throwIfFailing();
        return answer.apply(plan);
    }

    /** Writes {@code ; plate N of <printer>} as the G-code of each plate that was sliced. */
    @Override
    public GcodeSlice sliceWithGcode(Path file, SlicePlan plan, Duration timeout) {
        SliceResponse response = slice(file, plan, timeout);
        gcodeSlices++;
        try {
            Path directory = Files.createTempDirectory("fake-gcode-");
            Map<Integer, Path> plates = new HashMap<>();
            for (SliceResponse.Plate plate : response.plates()) {
                if (plate.error() == null) {
                    Path gcode = directory.resolve("plate_" + plate.index() + ".gcode");
                    Files.writeString(gcode, "; plate " + plate.index() + " of " + plan.printer() + "\n");
                    plates.put(plate.index(), gcode);
                }
            }
            return new GcodeSlice(response, new SlicedGcode(Optional.of(directory), plates));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void throwIfFailing() {
        if (failure != null) {
            throw failure;
        }
    }

    public static SlicerException unreachable() {
        return new SlicerException("The slicer can't be reached");
    }
}
