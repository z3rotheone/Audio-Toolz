package com.z3rotheone.avt

import com.z3rotheone.avt.video.Magnet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MagnetTest {
    @Test
    fun catchesHoldsAndLetsGo() {
        val m = Magnet(0.0, listOf(5.0, 8.0), 0.2)
        assertEquals(4.7, m.pull(4.7), 0.0)
        assertNull(m.held)
        assertEquals(5.0, m.pull(4.85), 0.0)
        assertTrue(m.caught)
        assertEquals(5.0, m.pull(5.1), 0.0)
        assertFalse("only buzzes once", m.caught)
        assertEquals("a shaky finger at the rim doesn't rattle it", 5.0, m.pull(5.22), 0.0)
        assertEquals(5.3, m.pull(5.3), 0.0)
        assertNull(m.held)
        assertEquals("and back again", 5.0, m.pull(5.15), 0.0)
        assertTrue(m.caught)
        assertEquals(8.0, m.pull(7.9), 0.0)
        assertTrue(m.caught)
    }

    @Test
    fun letsYouMoveAwayFromWhereYouStart() {
        val m = Magnet(5.05, listOf(5.0), 0.2)
        for (at in listOf(5.05, 5.08, 5.0, 4.95, 5.19, 5.3)) assertEquals(at, m.pull(at), 0.0)
        assertEquals("not far enough yet", 5.18, m.pull(5.18), 0.0)
        m.pull(5.4)
        assertEquals("awake now", 5.0, m.pull(5.18), 0.0)
    }

    @Test
    fun picksTheNearestOfTwo() {
        val m = Magnet(0.0, listOf(5.0, 5.2), 0.2)
        assertEquals(5.0, m.pull(5.09), 0.0)
        val n = Magnet(0.0, listOf(5.0, 5.2), 0.2)
        assertEquals(5.2, n.pull(5.11), 0.0)
    }

    @Test
    fun swipesLandOnCuts() {
        val cuts = listOf(4.0, 8.0)
        assertEquals(8.0, Magnet.land(1.0, 7.5, cuts, 0.6)!!, 0.0)
        assertEquals(4.0, Magnet.land(7.0, 4.3, cuts, 0.6)!!, 0.0)
        assertNull("nothing close", Magnet.land(1.0, 6.0, cuts, 0.6))
        assertNull("a short swipe off a cut still gets away", Magnet.land(4.0, 4.5, cuts, 0.6))
        assertNull("never backwards", Magnet.land(4.1, 4.5, cuts, 0.6))
    }
}
