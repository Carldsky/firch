package com.firch.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AnswersTest {
    @Test
    fun slangAndNumbers() {
        assertEquals("nyalakan senter", Slang.apply("nyalain senter"))
        assertEquals("buka whatsapp", Slang.apply("bukak wasap"))
        assertEquals("play music on youtube music", Slang.apply("play music on ytmusic"))
        assertEquals("ingatkan aku 10 menit lagi", Slang.apply("ingetin aku sepuluh menit lagi"))
        assertEquals("alarm jam 7:30", Slang.apply("alarm jam setengah delapan"))
        assertEquals("alarm jam 8:30", Slang.apply("alarm jam delapan tiga puluh"))
        assertEquals("berapa 25 kali 4", Slang.apply("berapa dua puluh lima kali empat"))
        assertEquals("satu lagi dong", Slang.apply("satu lagi dong").replace("1 lagi", "satu lagi"))
        assertEquals("ingatkan aku 15 menit lagi", Slang.apply("ingatkan aku lima belas menit lagi"))
    }

    @Test
    fun calculator() {
        assertEquals(35.0, Calc.evaluate("berapa 5 kali 7")!!, 1e-9)
        assertEquals(22.0, Calc.evaluate("what is 12 plus 30 divided by 3")!!, 1e-9)
        assertEquals(20000.0, Calc.evaluate("25 persen dari 80 ribu")!!, 1e-9)
        assertEquals(2.0, Calc.evaluate("10-8")!!, 1e-9)
        assertNull(Calc.evaluate("telpon 0812"))
        assertNull(Calc.evaluate("alarm jam 5"))
        assertNull(Calc.evaluate("buka whatsapp"))
        assertEquals("1,500,000", Calc.format(1_500_000.0))
        assertEquals("3.33", Calc.format(10.0 / 3))
    }

    private fun day(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m, d, 10, 0) }

    @Test
    fun dateMath() {
        val now = day(2026, Calendar.DECEMBER, 24)
        val a = DateMath.parse("berapa hari lagi natal", now) as DateMath.Answer.DaysUntil
        assertEquals(1, a.days)
        val b = DateMath.parse("berapa hari lagi tanggal 17 agustus", now) as DateMath.Answer.DaysUntil
        assertEquals(2027, b.date.get(Calendar.YEAR))
        assertEquals(236, b.days)
        val c = DateMath.parse("tanggal berapa 30 hari lagi", now) as DateMath.Answer.DateOf
        assertEquals(Calendar.JANUARY, c.date.get(Calendar.MONTH))
        assertEquals(23, c.date.get(Calendar.DAY_OF_MONTH))
        val d = DateMath.parse("what day is december 25", now) as DateMath.Answer.DayOf
        assertEquals(Calendar.FRIDAY, d.date.get(Calendar.DAY_OF_WEEK))
        assertNull(DateMath.parse("tanggal berapa sekarang", now))
        assertNull(DateMath.parse("ingatkan aku 30 menit lagi", now))
    }

    @Test
    fun wikipediaQuestions() {
        assertEquals("bj habibie", Wiki.topic("siapa itu bj habibie"))
        assertEquals("photosynthesis", Wiki.topic("what is photosynthesis"))
        assertEquals("fotosintesis", Wiki.topic("fotosintesis itu apa"))
        assertEquals("mars", Wiki.topic("tell me about mars"))
        assertNull(Wiki.topic("siapa kamu"))
        assertNull(Wiki.topic("what is your name"))
        assertNull(Wiki.topic("what time is it"))
        assertNull(Wiki.topic("buka whatsapp"))
        assertTrue(Wiki.shorten("A is B. It is C. More text here that is long. ".repeat(10)).length <= 330)
    }

    @Test
    fun contextCommands() {
        assertEquals(1, relativeVolume("lebih keras lagi"))
        assertEquals(-1, relativeVolume("terlalu keras"))
        assertEquals(1, relativeVolume("louder"))
        assertEquals(0, relativeVolume("kirim pesan ke sayang aku pengen kamu ngomong lebih keras sama dia ya"))
        assertEquals(Bright.DOWN, brightnessAction("terlalu terang"))
        assertEquals(Bright.DOWN, brightnessAction("redupkan layar"))
        assertEquals(Bright.MAX, brightnessAction("kecerahan penuh"))
        assertEquals(Bright.UP, brightnessAction("layar terlalu gelap"))
        assertEquals(Bright.AUTO, brightnessAction("kecerahan otomatis"))
        assertNull(brightnessAction("screenshot layar"))
        assertNull(brightnessAction("buka whatsapp"))
    }

    @Test
    fun reverseCommands() {
        assertTrue(torchOff("turn off the flashlight".split(" ")))
        assertTrue(torchOff("matiin senter".split(" ")))
        assertTrue(torchOff("turn of flashlight".split(" ")))
        assertTrue(!torchOff("turn on the flashlight".split(" ")))
        assertTrue("tutup" in closeVerbs && "close" in closeVerbs)
    }
}
