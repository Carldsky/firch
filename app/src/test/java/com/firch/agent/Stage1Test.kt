package com.firch.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage1Test {
    @Test fun durations() {
        assertEquals(600, Durations.seconds("timer 10 menit"))
        assertEquals(5400, Durations.seconds("timer 1 jam 30 menit"))
        assertEquals(5400, Durations.seconds("timer 1 jam setengah"))
        assertEquals(1800, Durations.seconds("timer setengah jam"))
        assertEquals(900, Durations.seconds("hitung mundur lima belas menit"))
        assertEquals(90, Durations.seconds("set a timer for 90 seconds"))
        assertEquals(3600, Durations.seconds("timer sejam"))
        assertEquals(300, Durations.seconds("timer for five minutes"))
        assertNull(Durations.seconds("timer"))
        assertEquals("2 menit 15 detik", Durations.say(135, true))
        assertEquals("1 hour 1 second", Durations.say(3601, false))
    }

    @Test fun commandsDetected() {
        assertTrue(isTimerCommand("pasang timer 5 menit"))
        assertTrue(isStopwatchCommand("mulai stopwatch"))
        assertFalse(isTimerCommand("buka youtube"))
    }

    @Test fun ordinals() {
        assertEquals(2, ordinalTap("klik yang kedua".split(" ")))
        assertEquals(1, ordinalTap("yang pertama".split(" ")))
        assertEquals(3, ordinalTap("buka nomor 3".split(" ")))
        assertEquals(3, ordinalTap("tekan nomor tiga".split(" ")))
        assertEquals(1, ordinalTap("play the first one".split(" ")))
        assertEquals(2, ordinalTap("putar lagu yang kedua".split(" ")).let { it ?: ordinalTap("putar yang kedua".split(" ")) })
        assertNull(ordinalTap("yang dua".split(" ")))
        assertNull(ordinalTap("buka youtube".split(" ")))
        assertNull(ordinalTap("kirim pesan yang pertama ke sayang".split(" ")))
    }

    @Test fun scrolling() {
        assertTrue(isBareScroll("turun".split(" ")))
        assertTrue(isBareScroll("ke bawah lagi".split(" ")))
        assertTrue(isBareScroll("naik dikit".split(" ")))
        assertFalse(isBareScroll("lagi".split(" ")))
        assertFalse(isBareScroll("turun hujan gak".split(" ")))
        assertTrue(isScrollToEnd("scroll ke paling atas"))
        assertTrue(isScrollToEnd("balik ke paling atas"))
        assertFalse(isScrollToEnd("yang paling atas"))
    }
}
