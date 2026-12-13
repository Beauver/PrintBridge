package com.beauver.printbridge.slicing.client;

import io.quarkus.logging.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/**
 * The G-code of a slice (#112), one temporary file per sliced plate. Whoever holds it deletes it
 * once the files are stored or no longer needed.
 *
 * @param directory the temporary directory holding the files; empty for {@link #none()}
 * @param plates    the file per plate index; plates OrcaSlicer refused have none
 */
public record SlicedGcode(Optional<Path> directory, Map<Integer, Path> plates) {

    public SlicedGcode {
        plates = Map.copyOf(plates);
    }

    /** A slice whose G-code was thrown away. */
    public static SlicedGcode none() {
        return new SlicedGcode(Optional.empty(), Map.of());
    }

    public boolean isEmpty() {
        return plates.isEmpty();
    }

    /** Removes the temporary files; failures are logged, a leftover temporary file harms nothing. */
    public void delete() {
        for (Path file : plates.values()) {
            deleteQuietly(file);
        }
        directory.ifPresent(SlicedGcode::deleteQuietly);
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            Log.warnf(e, "Could not delete the temporary G-code %s", path);
        }
    }
}
