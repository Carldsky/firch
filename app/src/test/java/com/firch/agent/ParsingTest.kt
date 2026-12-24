package com.firch.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pemahaman kalimat yang tidak butuh HP: panggilan, ya/tidak, basa-basi, obrolan, dan perintah. */
class ParsingTest {

    // ---- Panggilan "Firch" ----

    @Test fun wakeWithCommand() {
        assertEquals("buka youtube", WakeWord.detect("Hello Firch, buka YouTube"))
        assertEquals("", WakeWord.detect("firch"))
        assertEquals("", WakeWord.detect("hello first"))
    }

    @Test fun similarWordOnlyAtStartOfFinalResult() {
        assertEquals("thing", WakeWord.detect("first thing"))
        assertNull(WakeWord.detect("first thing", final = false))
        assertNull(WakeWord.detect("this is the first time"))
        assertNull(WakeWord.detect("good morning"))
        assertTrue(WakeWord.isNameOnly("firch"))
        assertTrue(WakeWord.isNameOnly("first"))
        assertFalse(WakeWord.isNameOnly("first thing"))
        assertTrue(WakeWord.isCallout("Hello, are you there?"))
        assertTrue(WakeWord.isCallout("yo"))
        assertTrue(WakeWord.isCallout("kamu masih di sana"))
        assertFalse(WakeWord.isCallout("halo sayang apa kabar"))
    }

    // ---- Ya / tidak ----

    @Test fun yesNo() {
        assertEquals(true, YesNo.parse("ya"))
        assertEquals(true, YesNo.parse("oke kirim"))
        assertEquals(false, YesNo.parse("ya jangan"))
        assertEquals(false, YesNo.parse("no"))
        assertNull(YesNo.parse("hmm"))
    }

    // ---- Bahasa ----

    @Test fun languageDetection() {
        assertEquals(true, Lang.detect("buka youtube dong"))
        assertEquals(false, Lang.detect("open youtube please"))
        assertNull(Lang.detect("sayang"))
    }

    @Test fun repliesStayEnglish() {
        Lang.follow("tolong buka youtube dong")
        assertFalse(Lang.indo)
        assertEquals("en", Lang.t("en", "id"))
    }

    // ---- Basa-basi ----

    @Test fun simplify() {
        assertEquals("open youtube", Phrases.simplify("can you please open youtube for me"))
        assertEquals("call sayang", Phrases.simplify("give sayang a call"))
        assertEquals("nyalakan senter", Phrases.simplify("tolong nyalakan senter dong"))
        assertEquals("alarm 6", Phrases.simplify("wake me up at 6"))
    }

    // ---- Obrolan ----

    @Test fun smallTalkDoesNotHijackCommands() {
        assertNull(SmallTalk.reply("alarm 7 malam"))
        assertNotNull(SmallTalk.reply("apa kabar"))
        assertNotNull(SmallTalk.reply("malam"))
    }

    // ---- Perintah ----

    @Test fun reminderTask() {
        assertEquals("minum obat", taskOf("ingatkan aku minum obat"))
        assertEquals("call mom", taskOf("remind me to call mom"))
        assertEquals("", taskOf("ingatkan aku"))
    }

    @Test fun volumeAndTorch() {
        assertEquals(1, volumeDirection(listOf("naikkan", "volume")))
        assertEquals(-1, volumeDirection(listOf("volume", "down")))
        assertEquals(0, volumeDirection(listOf("volume")))
        assertTrue(torchOff(listOf("matikan", "senter")))
        assertFalse(torchOff(listOf("nyalakan", "senter")))
    }

    @Test fun appNameMatching() {
        assertEquals(3, levenshtein("kitten", "sitting"))
        assertEquals(0, score("whatsapp", "whatsapp"))
        assertEquals(1, score("whatsappbusiness", "whatsapp"))
    }

    @Test fun inboxQuestions() {
        assertTrue(isInboxQuestion("ada pesan dari sayang".split(" "), "ada pesan dari sayang"))
        assertTrue(isInboxQuestion("read my messages".split(" "), "read my messages"))
        assertFalse(isInboxQuestion("kirim pesan ke sayang".split(" "), "kirim pesan ke sayang"))
    }

    @Test fun answeringCalls() {
        assertEquals(true, YesNo.parse("angkat"))
        assertEquals(true, YesNo.parse("answer it"))
        assertEquals(false, YesNo.parse("tolak"))
        assertEquals(false, YesNo.parse("jangan angkat"))
    }

    @Test fun systemCommandsNeedTheWholeSentence() {
        assertNotNull(systemCommand("kunci hp"))
        assertNotNull(systemCommand("screenshot"))
        assertNotNull(systemCommand("kembali"))
        assertNull(systemCommand("i m back"))
        assertNull(systemCommand("buka notifikasi wa"))
    }

    @Test fun chainedCommands() {
        assertEquals(listOf("buka youtube", "cari kucing"), splitSteps("buka youtube lalu cari kucing"))
        assertEquals(listOf("open spotify", "play tulus"), splitSteps("open spotify and then play tulus"))
        assertEquals(listOf("buka wa", "buka chat sayang", "ketik halo"), splitSteps("buka wa terus buka chat sayang habis itu ketik halo"))
        assertEquals(1, splitSteps("buka youtube").size)
        // Isi pesan dan pengingat tidak dipecah.
        assertEquals(1, splitSteps("kirim pesan ke sayang aku makan dulu terus tidur").size)
        assertEquals(1, splitSteps("ingatkan aku mandi lalu makan jam 7").size)
    }

    @Test fun screenCommands() {
        assertEquals("subscribe", clickTarget("klik tombol subscribe dong".split(" ")))
        assertEquals("kirim", clickTarget("tekan kirim".split(" ")))
        assertEquals(ScreenControl.Direction.DOWN, scrollDirection("scroll ke bawah".split(" ")))
        assertEquals(ScreenControl.Direction.UP, scrollDirection("scroll up".split(" ")))
        assertEquals(ScreenControl.Direction.LEFT, scrollDirection("geser ke kiri".split(" ")))
        assertEquals(ScreenControl.Direction.DOWN, scrollDirection("scroll".split(" ")))
        assertNull(scrollDirection("geser".split(" ")))
    }

    @Test fun learnsTheWordThatChanged() {
        assertEquals("ayangku" to "sayang", Learned.diffAlias("telpon ayangku di wa", "telpon sayang di wa"))
        assertEquals("wasap bisnis" to "whatsapp business", Learned.diffAlias("buka wasap bisnis", "buka whatsapp business"))
        // Kalimat yang sama sekali berbeda: tidak ada potongan kata yang dipelajari.
        assertNull(Learned.diffAlias("matiin lampu hp", "nyalakan senter"))
        // Bedanya hanya kata sambung: tidak dipelajari.
        assertNull(Learned.diffAlias("telpon di mama", "telpon ke mama"))
    }

    @Test fun onlyRelatedRepairsAreLearned() {
        assertTrue(Learned.related("buka wasap", "buka whatsapp"))
        assertTrue(Learned.related("telpon ayangku", "telpon sayang"))
        assertFalse(Learned.related("nanti kita makan di luar", "buka youtube"))
    }

    @Test fun appliesLearnedWords() {
        val (text, used) = Learned.applyAliases("kirim pesan ke ayangku halo", mapOf("ayangku" to "sayang"))
        assertEquals("kirim pesan ke sayang halo", text)
        assertEquals(listOf("ayangku"), used)
        // Hanya kata utuh: "ayangkuu" tidak ikut diganti.
        assertTrue(Learned.applyAliases("telpon ayangkuu", mapOf("ayangku" to "sayang")).second.isEmpty())
    }

    @Test fun contactNamesIgnoreEmoji() {
        assertEquals("sayang", Contacts.normalize("Sayang❤️"))
    }
}
