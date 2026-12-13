package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.modelfile.ModelFileType;

import java.nio.file.Path;

/**
 * The model file an editor works on (#109): a draft, or a request file.
 *
 * @param requestFile whether it is a request file; then {@code fileId} is its id
 */
public record EditorSource(Path path, ModelFileType type, boolean requestFile, long fileId) {
}
