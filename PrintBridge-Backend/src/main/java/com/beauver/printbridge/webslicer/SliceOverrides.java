package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.webslicer.dto.SliceOverridesDto;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The editor's infill, walls and supports (#109) to and from OrcaSlicer's settings
 * ({@code sparse_infill_density} "15%", {@code wall_loops} "2", {@code enable_support} "0"/"1").
 */
final class SliceOverrides {

    static final String INFILL = "sparse_infill_density";
    static final String WALL_LOOPS = "wall_loops";
    static final String SUPPORTS = "enable_support";

    private SliceOverrides() {
    }

    /** What the settings say; a missing or unreadable value stays {@code null}. */
    static SliceOverridesDto fromSettings(Map<String, String> settings) {
        return new SliceOverridesDto(percentage(settings.get(INFILL)), whole(settings.get(WALL_LOOPS)),
                flag(settings.get(SUPPORTS)));
    }

    /** All three, as OrcaSlicer writes them; {@code overrides} must have every value. */
    static Map<String, String> toSettings(SliceOverridesDto overrides) {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put(INFILL, overrides.infill() + "%");
        settings.put(WALL_LOOPS, String.valueOf(overrides.wallLoops()));
        String supports = "0";
        if (overrides.supports()) {
            supports = "1";
        }
        settings.put(SUPPORTS, supports);
        return settings;
    }

    static boolean isComplete(SliceOverridesDto overrides) {
        return overrides.infill() != null && overrides.wallLoops() != null && overrides.supports() != null;
    }

    private static Integer percentage(String value) {
        if (value == null) {
            return null;
        }
        return whole(value.replace("%", ""));
    }

    private static Integer whole(String value) {
        if (value == null) {
            return null;
        }
        try {
            return (int) Math.round(Double.parseDouble(value.trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Boolean flag(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.equals("1") || trimmed.equalsIgnoreCase("true")) {
            return true;
        }
        if (trimmed.equals("0") || trimmed.equalsIgnoreCase("false")) {
            return false;
        }
        return null;
    }
}
