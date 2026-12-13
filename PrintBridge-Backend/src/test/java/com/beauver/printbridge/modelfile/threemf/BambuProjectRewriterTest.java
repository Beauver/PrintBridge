package com.beauver.printbridge.modelfile.threemf;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BambuProjectRewriterTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static ObjectNode settings() throws Exception {
        return (ObjectNode) JSON.readTree("""
                {"filament_colour": ["#FFFFFF", "#000000"], "filament_type": ["PLA", "PETG"],
                 "filament_dev_ams_drying_time": ["1", "2", "3", "4"], "filament_odd": ["a", "b", "c"],
                 "flush_volumes_matrix": ["0", "100", "250", "0"], "flush_volumes_vector": ["140", "140", "140", "140"],
                 "nozzle_temperature": ["220", "240"], "wall_loops": "2"}
                """);
    }

    @Test
    void newSlotsGetTheLastFilamentsSettings() throws Exception {
        ObjectNode settings = settings();

        BambuProjectRewriter.resizeFilaments(settings, 3);

        assertEquals("[\"#FFFFFF\",\"#000000\",\"#000000\"]", settings.get("filament_colour").toString());
        assertEquals("[\"PLA\",\"PETG\",\"PETG\"]", settings.get("filament_type").toString());
        assertEquals("[\"1\",\"2\",\"3\",\"4\",\"3\",\"4\"]", settings.get("filament_dev_ams_drying_time").toString());
        // Not a list per filament, and not a filament setting: left alone.
        assertEquals("[\"a\",\"b\",\"c\"]", settings.get("filament_odd").toString());
        assertEquals("[\"220\",\"240\"]", settings.get("nozzle_temperature").toString());
        assertEquals("[\"0\",\"100\",\"250\",\"250\",\"0\",\"250\",\"250\",\"250\",\"0\"]",
                settings.get("flush_volumes_matrix").toString());
        assertEquals(6, settings.get("flush_volumes_vector").size());
        assertEquals("2", settings.get("wall_loops").asText());
    }

    @Test
    void removedSlotsLoseTheirSettings() throws Exception {
        ObjectNode settings = settings();

        BambuProjectRewriter.resizeFilaments(settings, 1);

        assertEquals("[\"#FFFFFF\"]", settings.get("filament_colour").toString());
        assertEquals("[\"0\"]", settings.get("flush_volumes_matrix").toString());
        assertEquals("[\"140\",\"140\"]", settings.get("flush_volumes_vector").toString());
    }

    @Test
    void sameNumberOrUnknownFilamentsChangeNothing() throws Exception {
        ObjectNode settings = settings();
        String before = settings.toString();

        BambuProjectRewriter.resizeFilaments(settings, 2);
        BambuProjectRewriter.resizeFilaments(settings, 0);
        assertEquals(before, settings.toString());

        ObjectNode empty = JSON.createObjectNode();
        BambuProjectRewriter.resizeFilaments(empty, 3);
        assertEquals("{}", empty.toString());
        ObjectNode typesOnly = (ObjectNode) JSON.readTree(
                "{\"filament_type\": [\"PLA\"], \"flush_volumes_matrix\": [\"x\"]}");
        BambuProjectRewriter.resizeFilaments(typesOnly, 2);
        assertEquals("[\"PLA\",\"PLA\"]", typesOnly.get("filament_type").toString());
        assertEquals("[\"x\",\"0\",\"0\",\"0\"]", typesOnly.get("flush_volumes_matrix").toString());
    }
}
