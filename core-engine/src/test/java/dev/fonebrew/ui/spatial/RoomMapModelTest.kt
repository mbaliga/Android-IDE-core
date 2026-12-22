package dev.fonebrew.ui.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every room has to be reachable without a gesture, so the map may never miss one. */
class RoomMapModelTest {

    @Test
    fun theMapLeadsToEveryRoomOnce() {
        assertEquals(SpatialTarget.entries.toSet(), RoomMapModel.all.map { it.target }.toSet())
        assertEquals(RoomMapModel.all.size, RoomMapModel.all.map { it.target }.distinct().size)
    }

    @Test
    fun chatIsReadFirstAndEveryRoomNamesItsGesture() {
        assertEquals(SpatialTarget.HOME, RoomMapModel.all.first().target)
        assertTrue(RoomMapModel.all.all { it.name.isNotBlank() && it.gesture.isNotBlank() })
    }

    @Test
    fun openingARoomResetsTheOtherAxes() {
        assertEquals(AxisGoal(1f, 0f, 0f), AxisGoal.of(SpatialTarget.CHATS))
        assertEquals(AxisGoal(-1f, 0f, 0f), AxisGoal.of(SpatialTarget.SETTINGS))
        assertEquals(AxisGoal(0f, 1f, 0f), AxisGoal.of(SpatialTarget.PROJECT))
        assertEquals(AxisGoal(0f, -1f, 0f), AxisGoal.of(SpatialTarget.DEVELOP))
        assertEquals(AxisGoal(0f, 0f, 1f), AxisGoal.of(SpatialTarget.TREE))
        assertEquals(AxisGoal(0f, 0f, -1f), AxisGoal.of(SpatialTarget.LOOPS))
        assertEquals(AxisGoal(0f, 0f, 0f), AxisGoal.of(SpatialTarget.HOME))
    }
}
