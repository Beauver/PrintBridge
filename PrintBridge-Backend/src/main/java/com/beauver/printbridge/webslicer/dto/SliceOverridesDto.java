package com.beauver.printbridge.webslicer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * The process settings the editor can change (#109). Read from a profile or project, a value is
 * {@code null} when it leaves the setting to OrcaSlicer's default; to slice, all three are needed.
 *
 * @param infill    sparse infill density in %
 * @param wallLoops number of walls
 * @param supports  whether supports are generated
 */
public record SliceOverridesDto(
        @Min(0) @Max(100) Integer infill,
        @Min(0) @Max(100) Integer wallLoops,
        Boolean supports) {
}
