package cn.quit5700.buildingwand.logic;

import org.junit.jupiter.api.Test;
import static cn.quit5700.buildingwand.logic.WandRightClick.Action.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WandRightClickTest {
    @Test void doubleClickEmitsOnlyReset() {
        var gesture = new WandRightClick();
        var wand = new Object();
        assertEquals(NONE, gesture.update(wand, true, 0));
        assertEquals(NONE, gesture.update(wand, false, 50_000_000L));
        assertEquals(RESET, gesture.update(wand, true, 100_000_000L));
        assertEquals(NONE, gesture.update(wand, false, 500_000_000L));
    }

    @Test void singleClickAndToolSwitch() {
        var gesture = new WandRightClick();
        var wand = new Object();
        assertEquals(NONE, gesture.update(wand, true, 0));
        assertEquals(SINGLE, gesture.update(wand, false, 300_000_000L));
        assertEquals(NONE, gesture.update(wand, true, 350_000_000L));
        assertEquals(NONE, gesture.update(new Object(), false, 700_000_000L));
    }
}
