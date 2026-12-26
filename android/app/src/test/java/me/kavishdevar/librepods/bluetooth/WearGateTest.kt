package me.kavishdevar.librepods.bluetooth

import org.junit.Test
import org.junit.Assert.*

class WearGateTest {
    @Test fun independentWearSources() {
        val s = WearSources()
        for (id in listOf(1,2)) {
            assertFalse(s.update(id,false))
            assertFalse(s.update(3-id,true))
            assertTrue(s.update(id,true))
        }
    }
    @Test fun fasterSwitch() {
        val w = CandidateWindow()
        assertFalse(w.ready(500,0))
        assertTrue(w.ready(2400,0))
    }
    @Test fun eitherEarRemoved() {
        for (flags in listOf(0,32,64,96)) {
            val gate = WearGate()
            gate.reset(true)
            val sides = listOf(2,8).map { wearLabel(flags or it) }
            assertEquals(setOf("L","R"), sides.toSet())
            for (side in sides) {
                assertEquals(false,gate.settle(gate.observe(side=="L + R")!!))
                assertEquals(true,gate.settle(gate.observe(wearLabel(flags or 10)=="L + R")!!))
            }
        }
    }
    @Test fun denseAndLateHandoffs() {
        val w = CandidateWindow()
        assertFalse(w.ready(7000,0))
        assertFalse(w.ready(7100,0))
        assertTrue(w.ready(7200,0))
        assertFalse(w.ready(120000,0))
        assertFalse(w.ready(120500,0))
        assertTrue(w.ready(121000,0))
        assertFalse(w.ready(121100,121050))
    }
    @Test fun repeatedCyclesWithLatePlayConfirmation() {
        val gate = WearGate()
        gate.reset(true)
        repeat(10) {
            val ticket = gate.observe(false)!!
            gate.playbackConfirmed()
            assertEquals(false, gate.settle(ticket))
            assertEquals(true, gate.settle(gate.observe(true)!!))
            gate.playbackConfirmed()
            assertNull(gate.observe(true))
        }
    }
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

class PauseWindowTest {
    @Test fun delayedPlayerAndRepeatedCycles() {
        val w=PauseWindow()
        repeat(4) {
            val now=it*10000L
            w.request(now)
            assertFalse(w.check(now+500,true))
            assertTrue(w.check(now+1500,false))
            assertTrue(w.consume(now+6000,false))
            assertFalse(w.consume(now+6500,false))
        }
    }
    @Test fun manualOrExpiredPauseCannotResume() {
        val w=PauseWindow()
        assertFalse(w.consume(500,false))
        w.request(1000)
        assertFalse(w.check(4000,false))
        w.request(5000)
        assertTrue(w.check(5400,false))
        assertFalse(w.consume(36000,false))
    }
    @Test fun resetAndPlaybackInvalidateOwnership() {
        val w=PauseWindow()
        w.request(0)
        w.check(400,false)
        w.clear()
        assertFalse(w.consume(600,false))
        w.request(1000)
        w.check(1500,false)
        w.check(3000,true)
        assertFalse(w.consume(4000,false))
    }
    @Test fun repeatedRemovalAfterReturn() {
        val g=WearGate()
        g.reset(true)
        repeat(5) {
            assertEquals(false,g.settle(g.observe(false)!!))
            assertEquals(true,g.settle(g.observe(true)!!))
        }
    }
}
