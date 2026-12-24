package com.firch.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StandbyTest {
    @Test fun wakeUp() {
        assertTrue(WakeWord.isWakeUp("wake up Firch"))
        assertTrue(WakeWord.isWakeUp("Firch wake up"))
        assertTrue(WakeWord.isWakeUp("wake up first"))
        assertTrue(WakeWord.isWakeUp("bangun firch"))
        assertFalse(WakeWord.isWakeUp("firch"))
        assertFalse(WakeWord.isWakeUp("hello firch"))
        assertFalse(WakeWord.isWakeUp("wake up"))
    }

    @Test fun command() {
        assertTrue(Standby.isCommand("you can sleep firch"))
        assertTrue(Standby.isCommand("turn off system"))
        assertTrue(Standby.isCommand("okay turn off the system"))
        assertTrue(Standby.isCommand("sleep"))
        assertFalse(Standby.isCommand("turn off the flashlight"))
        assertFalse(Standby.isCommand("play sleep music"))
    }
}
