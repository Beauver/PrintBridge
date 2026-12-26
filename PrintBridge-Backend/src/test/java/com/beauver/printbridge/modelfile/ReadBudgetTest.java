package com.beauver.printbridge.modelfile;

import com.beauver.printbridge.modelfile.exception.ModelTooDetailedException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReadBudgetTest {

    @Test
    void paintingIsLimited() throws Exception {
        ReadBudget budget = new ReadBudget();
        budget.addPaint(ReadBudget.MAX_PAINT_CHARACTERS);

        ModelTooDetailedException e = assertThrows(ModelTooDetailedException.class, () -> budget.addPaint(1));
        assertEquals("The model's painting is too detailed", e.getMessage());
    }
}
