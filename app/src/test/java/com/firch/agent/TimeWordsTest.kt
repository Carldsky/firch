package com.firch.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class TimeWordsTest {

    /** Hari ini pada jam tertentu (zona waktu HP/komputer yang menjalankan tes). */
    private fun at(hour: Int, minute: Int = 0, plusDays: Int = 0): Long = Calendar.getInstance().apply {
        set(2026, Calendar.MARCH, 10, hour, minute, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, plusDays)
    }.timeInMillis

    @Test fun relativeMinutes() {
        val now = at(10)
        val f = TimeWords.find("ingatkan aku minum obat 10 menit lagi", now)!!
        assertEquals(now + 10 * 60_000L, f.at)
        assertTrue(f.relative)
        assertEquals("ingatkan aku minum obat", f.rest)
    }

    @Test fun relativeWords() {
        val now = at(10)
        assertEquals(now + 3_600_000L, TimeWords.find("jangan ganggu sejam", now)!!.at)
        assertEquals(now + 1_800_000L, TimeWords.find("ingatkan aku setengah jam lagi", now)!!.at)
        assertEquals(now + 7_200_000L, TimeWords.find("don t disturb me for two hours", now)!!.at)
        assertEquals(now + 600_000L, TimeWords.find("remind me to call mom in 10 minutes", now)!!.at)
    }

    @Test fun absoluteWithPartOfDay() {
        assertEquals(at(20), TimeWords.find("ingatkan aku jam 8 malam", at(10))!!.at)
        assertEquals(at(17), TimeWords.find("jangan ganggu sampai jam 5 sore", at(10))!!.at)
        assertEquals(at(19, 30), TimeWords.find("at 7:30 pm", at(10))!!.at)
    }

    @Test fun tomorrow() {
        val f = TimeWords.find("ingatkan aku besok jam 7.30 pagi meeting", at(10))!!
        assertEquals(at(7, 30, plusDays = 1), f.at)
        assertFalse(f.relative)
        assertEquals("ingatkan aku meeting", f.rest)
    }

    @Test fun bareHourGuessesTheNextOne() {
        assertEquals(at(8), TimeWords.find("jam 8", at(7))!!.at)          // pagi ini
        assertEquals(at(20), TimeWords.find("jam 8", at(14))!!.at)        // sudah lewat jam 8 pagi → malam ini
        assertEquals(at(8, plusDays = 1), TimeWords.find("jam 8", at(21))!!.at) // sudah lewat dua-duanya → besok pagi
    }

    @Test fun noTime() {
        assertNull(TimeWords.find("ingatkan aku minum obat", at(10)))
        assertNull(TimeWords.find("jam 25", at(10)))
    }

    @Test fun durationsInEnglish() {
        assertEquals("10 minutes", TimeWords.duration(10 * 60_000L))
        assertEquals("1 minute", TimeWords.duration(60_000L))
        assertEquals("1 hour", TimeWords.duration(3_600_000L))
        assertEquals("2 hours", TimeWords.duration(7_200_000L))
        assertEquals("1 hour 30 minutes", TimeWords.duration(90 * 60_000L))
        assertNotNull(TimeWords.clock(at(10)))
    }
}
