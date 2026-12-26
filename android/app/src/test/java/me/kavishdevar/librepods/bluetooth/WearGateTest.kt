package me.kavishdevar.librepods.bluetooth

import org.junit.Test
import org.junit.Assert.*

class WearGateTest {
    @Test fun sparseReports() {
        val g = WearGate()
        assertNull(g.observe(true))
        val removal = g.observe(false)!!
        assertEquals(false,g.settle(removal))
        assertNull(g.settle(removal))
        assertEquals(true,g.settle(g.observe(true)!!))
    }
    @Test fun noInitialCommand() {
        val g = WearGate()
        assertNull(g.observe(false))
        assertNull(g.observe(false))
    }
    @Test fun bounceCancels() {
        val g = WearGate()
        g.reset(true)
        val t=g.observe(false)!!
        g.observe(true)
        assertNull(g.settle(t))
    }
    @Test fun repeatedFramesDoNotPostpone() {
        val g = WearGate()
        g.reset(true)
        val t=g.observe(false)!!
        assertNull(g.observe(false))
        assertEquals(false,g.settle(t))
    }
    @Test fun routeChangeInvalidates() {
        val g = WearGate()
        g.reset(true)
        val t=g.observe(false)!!
        g.reset()
        assertNull(g.settle(t))
    }
}
