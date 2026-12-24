package com.firch.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage2Test {
    @Test fun weatherParsing() {
        assertTrue(Weather.isQuestion("besok hujan gak".split(" ")))
        assertTrue(Weather.isQuestion("what s the weather like".split(" ")))
        assertFalse(Weather.isQuestion("buka youtube".split(" ")))
        assertEquals(1, Weather.dayOf("besok hujan gak"))
        assertEquals(2, Weather.dayOf("cuaca lusa"))
        assertEquals(0, Weather.dayOf("cuaca hari ini"))
        assertTrue(Weather.asksRain("besok hujan gak"))
        assertEquals("medan", Weather.cityOf("cuaca di medan besok"))
        assertEquals("kuala lumpur", Weather.cityOf("weather in kuala lumpur tomorrow"))
        assertNull(Weather.cityOf("cuaca hari ini"))
        assertEquals("medan", Weather.homeCity("kotaku medan"))
        assertEquals("bandung", Weather.homeCity("aku tinggal di bandung"))
        assertNull(Weather.homeCity("cuaca di medan"))
    }

    @Test fun weatherReply() {
        val f = Weather.Forecast("Medan", 29, 3, listOf(Weather.Day(63, 24, 32, 80), Weather.Day(0, 23, 34, 10)))
        val rain = Weather.reply(f, 0, askRain = true, indo = true)
        assertTrue(rain, rain.startsWith("Kemungkinan besar iya"))
        assertTrue(rain, rain.contains("payung"))
        val tomorrow = Weather.reply(f, 1, askRain = false, indo = false)
        assertTrue(tomorrow, tomorrow.startsWith("Tomorrow: clear, 23 to 34 degrees"))
        assertTrue(tomorrow, tomorrow.contains("hydrated"))
    }

    @Test fun queue() {
        assertEquals("separuh aku", queueQuery("abis ini putar separuh aku"))
        assertEquals("noah", queueQuery("habis ini lagu noah"))
        assertEquals("shape of you", queueQuery("play shape of you next"))
        assertEquals("tulus hati hati di jalan", queueQuery("tambahkan tulus hati hati di jalan ke antrean"))
        assertEquals("perfect", queueQuery("add perfect to the queue"))
        assertNull(queueQuery("putar lagu noah"))
        assertNull(queueQuery("buka youtube"))
    }

    @Test fun sleepWindow() {
        assertTrue(SleepHours.inWindow(90, 60, 360))
        assertFalse(SleepHours.inWindow(400, 60, 360))
        assertTrue(SleepHours.inWindow(23 * 60 + 30, 23 * 60, 6 * 60))
        assertTrue(SleepHours.inWindow(120, 23 * 60, 6 * 60))
        assertFalse(SleepHours.inWindow(12 * 60, 23 * 60, 6 * 60))
        assertFalse(SleepHours.inWindow(100, 60, 60))
        assertEquals("01:05", SleepHours.clock(65))
    }
}
