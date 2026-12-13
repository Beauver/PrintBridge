package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.webslicer.dto.SliceOverridesDto;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The editor's infill, walls and supports to and from OrcaSlicer's settings (#109). */
class SliceOverridesTest {

    @Test
    void readsOrcaSlicerValues() {
        assertEquals(new SliceOverridesDto(15, 2, true), SliceOverrides.fromSettings(Map.of(
                "sparse_infill_density", "15%", "wall_loops", "2", "enable_support", "1")));
        assertEquals(new SliceOverridesDto(13, 3, false), SliceOverrides.fromSettings(Map.of(
                "sparse_infill_density", " 12.6 ", "wall_loops", "3", "enable_support", "false")));
        assertEquals(true, SliceOverrides.fromSettings(Map.of("enable_support", "TRUE")).supports());
    }

    @Test
    void missingOrUnreadableValuesStayEmpty() {
        Map<String, String> settings = new HashMap<>();
        settings.put("sparse_infill_density", "lots");
        settings.put("enable_support", "maybe");
        assertEquals(new SliceOverridesDto(null, null, null), SliceOverrides.fromSettings(settings));
        assertEquals(new SliceOverridesDto(null, null, null), SliceOverrides.fromSettings(Map.of()));
    }

    @Test
    void writesAllThree() {
        assertEquals(Map.of("sparse_infill_density", "40%", "wall_loops", "4", "enable_support", "0"),
                SliceOverrides.toSettings(new SliceOverridesDto(40, 4, false)));
        assertTrue(SliceOverrides.isComplete(new SliceOverridesDto(0, 0, false)));
        assertFalse(SliceOverrides.isComplete(new SliceOverridesDto(null, 0, false)));
        assertFalse(SliceOverrides.isComplete(new SliceOverridesDto(0, null, false)));
        assertFalse(SliceOverrides.isComplete(new SliceOverridesDto(0, 0, null)));
    }
}
