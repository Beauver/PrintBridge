package com.beauver.printbridge.webslicer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** A plate of the editor (#109); {@code name} may be empty. */
public record EditorPlateDto(@Min(1) @Max(500) int index, @Size(max = 100) String name) {
}
