package com.firch.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class BrainTest {
    @Test
    fun parsesCommands() {
        assertEquals("senter nyala", Brain.parse("DO: senter nyala")!!.command)
        assertEquals("buka youtube", Brain.parse("do: Buka YouTube.\nSAY: ok")!!.command)
        assertEquals("telpon mama di wa", Brain.parse("DO: \"telpon mama di wa\"<|im_end|>")!!.command)
    }

    @Test
    fun parsesAnswers() {
        val t = Brain.parse("SAY: **Sure!** The sky is blue because of scattering.")!!
        assertNull(t.command)
        assertEquals("Sure! The sky is blue because of scattering.", t.answer)
        assertEquals("Hello there.", Brain.parse("Hello there.")!!.answer)
        assertNull(Brain.parse("   "))
        // Placeholder yang tidak diisi bukan perintah.
        assertNull(Brain.parse("DO: buka <app>")!!.command)
    }

    @Test
    fun promptUsesChatFormat() {
        val p = Brain.prompt("aku bosen", listOf("halo" to "Hi!"), Date(0))
        assertTrue(p.startsWith("<|im_start|>system\n"))
        assertTrue(p.endsWith("<|im_start|>user\naku bosen<|im_end|>\n<|im_start|>assistant\n"))
        assertTrue(p.contains("<|im_start|>assistant\nSAY: Hi!<|im_end|>"))
    }
}
