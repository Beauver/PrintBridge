package com.beauver.printbridge.webslicer.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A filament slot of the editor (#110).
 *
 * @param type               the material ("PLA"); {@code null} when unknown
 * @param color              "#RRGGBB"; {@code null} when unknown (the filament profile's own colour is
 *                           used)
 * @param spoolmanFilamentId the Spoolman filament chosen for it, for the price; {@code null} when the
 *                           slot was set by hand
 */
public record EditorSlotDto(
        @Size(max = 50) String type,
        @Pattern(regexp = "#[0-9A-Fa-f]{6}") String color,
        Long spoolmanFilamentId) {
}
