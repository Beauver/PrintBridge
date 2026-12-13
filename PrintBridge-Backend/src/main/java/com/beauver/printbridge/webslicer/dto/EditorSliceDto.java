package com.beauver.printbridge.webslicer.dto;

import com.beauver.printbridge.printrequest.dto.EstimatedPriceDto;
import com.beauver.printbridge.slicing.result.SliceStatus;

import java.math.BigDecimal;
import java.util.List;

/**
 * An editor slice (#109): waiting, running, failed or its result. Plates, totals and the price
 * are only filled in when it is {@code DONE}.
 *
 * @param error        why it failed; {@code null} otherwise
 * @param plates       the plates that were sliced (empty plates aren't)
 * @param grams        all sliced plates together; {@code null} when none could be sliced
 * @param printSeconds all sliced plates together; {@code null} when none could be sliced
 * @param price        the estimate for one copy with the pricing settings; {@code null} without one
 */
public record EditorSliceDto(
        String id,
        SliceStatus status,
        String error,
        String printer,
        BigDecimal nozzle,
        List<EditorSlicePlateDto> plates,
        Double grams,
        Long printSeconds,
        EstimatedPriceDto price,
        String currency) {
}
