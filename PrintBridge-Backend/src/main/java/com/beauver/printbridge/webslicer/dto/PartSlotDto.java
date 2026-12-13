package com.beauver.printbridge.webslicer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * The filament slot of one part of an object (#110).
 *
 * @param part the part id as in the editor scene
 * @param slot the slot (1-based) in the request's {@code slots}
 */
public record PartSlotDto(@Min(0) int part, @Min(1) @Max(16) int slot) {
}
