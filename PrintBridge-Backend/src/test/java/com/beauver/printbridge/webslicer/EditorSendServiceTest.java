package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.filamentchoice.FilamentSlot;
import com.beauver.printbridge.filamentchoice.dto.FilamentChoiceRequest;
import com.beauver.printbridge.slicing.client.SliceResponse;
import com.beauver.printbridge.webslicer.dto.EditorSlotDto;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EditorSendServiceTest {

    private static final EditorSlotDto RED_SPOOLMAN = new EditorSlotDto("PLA", "#FF0000", 7L);
    private static final EditorSlotDto BLUE = new EditorSlotDto("PLA", "#0000FF", null);
    private static final EditorSlotDto GREEN_PETG_SPOOLMAN = new EditorSlotDto("PETG", "#00FF00", 9L);

    @Test
    void theProjectKeepsTheFilesName() {
        assertEquals("part.3mf", EditorSendService.projectName("part.stl"));
        assertEquals("box.v2.3mf", EditorSendService.projectName("box.v2.3mf"));
        assertEquals("noextension.3mf", EditorSendService.projectName("noextension"));
        assertEquals(".hidden.3mf", EditorSendService.projectName(".hidden"));
    }

    @Test
    void slicedColoursOfSlotsWithASpoolmanFilamentAreChosen() {
        SliceResponse response = new SliceResponse(List.of(
                new SliceResponse.Plate(1, 30.0, 60L, List.of(
                        new SliceResponse.Filament(1, "PLA", "#ff0000", 10.0),
                        new SliceResponse.Filament(2, "PLA", "#0000FF", 10.0),
                        new SliceResponse.Filament(3, "PETG", "#00FF00", 10.0),
                        new SliceResponse.Filament(null, "PLA", "#FFFFFF", 1.0),
                        new SliceResponse.Filament(9, "PLA", "#FFFFFF", 1.0)), null),
                new SliceResponse.Plate(2, null, null, null, "Nothing to print")));

        List<FilamentChoiceRequest> choices = EditorSendService.slicedChoices(
                List.of(RED_SPOOLMAN, BLUE, GREEN_PETG_SPOOLMAN), response);

        assertEquals(List.of(
                new FilamentChoiceRequest(false, 1, "PLA", "#FF0000", 7L),
                new FilamentChoiceRequest(false, 1, "PETG", "#00FF00", 9L)), choices);
    }

    @Test
    void theFilesColoursTakeTheFilamentOfAMatchingSlot() {
        List<FilamentSlot> fileSlots = List.of(
                new FilamentSlot(1, "PLA", "#ff0000", null),
                new FilamentSlot(1, "PLA", "#0000FF", null),
                new FilamentSlot(2, "PLA", "#00FF00", null),
                new FilamentSlot(2, null, "#00FF00", null),
                new FilamentSlot(3, "PLA", null, null));

        List<FilamentChoiceRequest> choices = EditorSendService.matchingChoices(
                Arrays.asList(RED_SPOOLMAN, BLUE, GREEN_PETG_SPOOLMAN, new EditorSlotDto(null, null, 4L)), fileSlots);

        assertEquals(List.of(
                new FilamentChoiceRequest(false, 1, "PLA", "#ff0000", 7L),
                new FilamentChoiceRequest(false, 2, null, "#00FF00", 9L)), choices);
    }

    @Test
    void aFileWithoutColoursTakesTheFilamentOfItsOnlySlot() {
        List<FilamentSlot> whole = List.of(FilamentSlot.wholeItem(null));

        assertEquals(List.of(new FilamentChoiceRequest(true, null, null, null, 7L)),
                EditorSendService.matchingChoices(List.of(RED_SPOOLMAN), whole));
        assertEquals(List.of(), EditorSendService.matchingChoices(List.of(BLUE), whole));
        assertEquals(List.of(), EditorSendService.matchingChoices(List.of(RED_SPOOLMAN, BLUE), whole));
    }
}
