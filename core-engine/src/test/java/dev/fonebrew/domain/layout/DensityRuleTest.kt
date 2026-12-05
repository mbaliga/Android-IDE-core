package dev.fonebrew.domain.layout

import org.junit.Test
import org.junit.Assert.assertEquals

class DensityRuleTest {
    @Test fun handheldClassesKeepTouchDensity() {
        assertEquals(false, usesPointerDensity(ScreenClass.PHONE))
        assertEquals(false, usesPointerDensity(ScreenClass.TABLET))
    }

    @Test fun dockedClassesGetPointerDensity() {
        assertEquals(true, usesPointerDensity(ScreenClass.DESKTOP))
        assertEquals(true, usesPointerDensity(ScreenClass.ULTRAWIDE))
    }

    @Test fun everyClassIsDecided() {
        // A new ScreenClass must be decided here on purpose.
        assertEquals(4, ScreenClass.values().size)
    }
}
