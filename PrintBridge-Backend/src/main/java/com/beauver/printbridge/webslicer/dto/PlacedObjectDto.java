package com.beauver.printbridge.webslicer.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Where the editor put an object (#109).
 *
 * @param buildItem the object's {@code buildItem} in the editor scene
 * @param plate     the plate's index
 * @param placement the 12 numbers of the 3MF transform that puts it on the bed (row vectors,
 *                  translation last), like the scene's {@code placement}
 */
public record PlacedObjectDto(
        @Min(0) int buildItem,
        @Min(1) int plate,
        @NotNull @Size(min = 12, max = 12) List<@NotNull Double> placement) {
}
