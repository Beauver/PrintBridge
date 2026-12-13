package com.beauver.printbridge.webslicer.dto;

import com.beauver.printbridge.modelinfo.dto.FilamentDto;

import java.util.List;

/**
 * The result of one plate of an editor slice (#109): the numbers, or why OrcaSlicer refused it.
 *
 * @param index the editor's plate index
 */
public record EditorSlicePlateDto(
        int index,
        String name,
        Double grams,
        Long printSeconds,
        List<FilamentDto> filaments,
        String error) {
}
