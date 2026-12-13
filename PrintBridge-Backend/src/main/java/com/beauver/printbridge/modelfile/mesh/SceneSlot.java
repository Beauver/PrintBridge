package com.beauver.printbridge.modelfile.mesh;

/**
 * A filament slot of a model file in the web slicer's editor (#110): the project's filament, or
 * the one slot of a file without filaments.
 *
 * @param type  the material ("PLA"); {@code null} when the file doesn't say
 * @param color "#RRGGBB"; {@code null} when the file doesn't say
 */
public record SceneSlot(String type, String color) {

    /** The one slot of a file that has no filaments of its own. */
    public static final SceneSlot UNKNOWN = new SceneSlot(null, null);
}
