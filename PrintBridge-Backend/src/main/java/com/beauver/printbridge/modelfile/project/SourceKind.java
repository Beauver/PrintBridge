package com.beauver.printbridge.modelfile.project;

/**
 * What a model file is to {@link ProjectFileWriter}, which decides how its project is written.
 * Bambu Studio and OrcaSlicer projects share one format, so they are one kind.
 */
public enum SourceKind {
    /** A Bambu Studio / OrcaSlicer project: rewritten, keeping its settings, painting and modifiers. */
    SLICER_PROJECT,
    /** An STL or another 3MF: written as a new OrcaSlicer project. */
    PLAIN_MODEL
}
