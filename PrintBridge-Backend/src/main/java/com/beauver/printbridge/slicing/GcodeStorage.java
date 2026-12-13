package com.beauver.printbridge.slicing;

import com.beauver.printbridge.common.transaction.AfterTransaction;
import com.beauver.printbridge.slicing.client.SlicedGcode;
import com.beauver.printbridge.storage.FileStorage;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * The saved G-code of request files (#112): {@code <request>/gcode/<file id>/plate_N.gcode}, next
 * to the model file, so deleting a request's directory removes it too. The slicing result says
 * which plates have G-code ({@code SlicedPlate.gcodeSaved}).
 */
@ApplicationScoped
public class GcodeStorage {

    @Inject
    FileStorage storage;

    @Inject
    AfterTransaction afterTransaction;

    /**
     * Copies the G-code of a slice next to the model file; a rollback removes it again.
     *
     * @param modelStoragePath the model file's path relative to the storage root
     * @return the plates that have G-code now
     */
    public Set<Integer> store(long fileId, String modelStoragePath, SlicedGcode gcode) {
        if (gcode.isEmpty()) {
            return Set.of();
        }
        String directory = directoryOf(fileId, modelStoragePath);
        afterTransaction.onRollback(() -> storage.deleteDirectory(directory));
        Set<Integer> stored = new TreeSet<>();
        for (Map.Entry<Integer, Path> plate : gcode.plates().entrySet()) {
            storage.storeAs(plate.getValue(), plateFile(directory, plate.getKey()));
            stored.add(plate.getKey());
        }
        return stored;
    }

    /** The saved G-code of one plate; empty when it isn't on disk. */
    public Optional<Path> find(long fileId, String modelStoragePath, int plate) {
        Path path = storage.resolve(plateFile(directoryOf(fileId, modelStoragePath), plate));
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        return Optional.of(path);
    }

    /** Removes a file's G-code once the transaction commits (re-sliced, replaced or removed). */
    public void deleteAfterCommit(long fileId, String modelStoragePath) {
        String directory = directoryOf(fileId, modelStoragePath);
        afterTransaction.onCommit(() -> storage.deleteDirectory(directory));
    }

    private static String directoryOf(long fileId, String modelStoragePath) {
        int slash = modelStoragePath.lastIndexOf('/');
        String requestDirectory = "";
        if (slash > 0) {
            requestDirectory = modelStoragePath.substring(0, slash) + "/";
        }
        return requestDirectory + "gcode/" + fileId;
    }

    private static String plateFile(String directory, int plate) {
        return directory + "/plate_" + plate + ".gcode";
    }
}
