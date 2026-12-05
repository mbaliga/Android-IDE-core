package dev.fonebrew.ui.rooms

import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.component.HyleDensity
import com.asystemofcells.hyle.component.hyleMenuRowHeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the numbers the rooms' menus rely on when they opt in to the density table. */
class MenuDensityPinTest {
    @Test fun `touch menu rows meet the 48 dp target`() {
        assertTrue(hyleMenuRowHeight(HyleDensity.TOUCH) >= 48.dp)
    }

    @Test fun `pointer rows are tighter and the legacy default is 46 dp`() {
        assertEquals(34.dp, hyleMenuRowHeight(HyleDensity.POINTER))
        assertEquals(46.dp, hyleMenuRowHeight(null))
    }
}
