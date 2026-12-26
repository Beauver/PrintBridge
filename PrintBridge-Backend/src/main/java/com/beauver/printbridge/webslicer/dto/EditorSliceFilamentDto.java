package com.beauver.printbridge.webslicer.dto;

/**
 * What a sliced plate uses of one filament slot (#110).
 *
 * @param slot  the editor's slot (1-based); {@code null} when the slicer doesn't say
 * @param color "#RRGGBB" as sliced; {@code null} when unknown
 */
public record EditorSliceFilamentDto(Integer slot, String type, String color, Double grams) {
}
