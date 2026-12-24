package com.firch.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FlavorTest {
    @Test fun appName() {
        assertEquals("Spotify", Flavor.appOf("Opening Spotify."))
        assertEquals("ArchiveMusic", Flavor.appOf("Looking for separuh aku on ArchiveMusic."))
        assertEquals("ArchiveMusic", Flavor.appOf("Memutar noah di ArchiveMusic."))
    }

    @Test fun hurriedIsShort() {
        Flavor.reset()
        assertEquals("YouTube.", Flavor.liven("buka youtube cepat", "Opening YouTube.", false, 12, 0L))
        assertEquals("Beres.", Flavor.liven("buruan matiin senter", "Senter mati.", true, 12, 10_000_000L))
    }

    @Test fun repeatedSaysAgain() {
        Flavor.reset()
        Flavor.liven("buka instagram", "Opening Instagram.", false, 12, 1000L, Random(1))
        val again = Flavor.liven("buka instagram", "Opening Instagram.", false, 12, 2000L, Random(1))
        assertTrue(again, again.startsWith("Opening Instagram again."))
    }

    @Test fun keepsMeaning() {
        repeat(50) { seed ->
            Flavor.reset()
            val out = Flavor.liven("buka spotify", "Opening Spotify.", false, 14, 0L, Random(seed))
            assertTrue(out, out.contains("Spotify"))
        }
        Flavor.reset()
        assertEquals("", Flavor.liven("x", "", false, 1, 0L))
    }
}
