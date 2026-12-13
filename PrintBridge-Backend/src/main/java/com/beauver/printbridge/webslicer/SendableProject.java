package com.beauver.printbridge.webslicer;

import java.nio.file.Path;
import java.util.Optional;

/**
 * The project file the editor sends (#111), in a temporary file the caller deletes.
 *
 * @param slice the editor's finished slice of exactly this file, to become its slicing result;
 *              empty when the layout wasn't sliced or was edited since
 */
public record SendableProject(Path file, Optional<EditorSlice> slice) {
}
