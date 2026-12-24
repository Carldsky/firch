package com.firch.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class Stage3Test {
    private fun at(daysAgo: Int, h: Int, m: Int): Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 20, h, m, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -daysAgo)
    }.timeInMillis

    private val now = at(0, 7, 10)

    @Test fun offersMorningHabit() {
        val ev = listOf(1, 2, 3).map { Habits.Event("buka ArchiveMusic", "open:ArchiveMusic", at(it, 7, 0)) } +
            Habits.Event("buka YouTube", "open:YouTube", at(1, 21, 0))
        assertEquals(Habits.Offer("buka ArchiveMusic", "open:ArchiveMusic"), Habits.suggest(ev, now))
    }

    @Test fun needsThreeDays() {
        val ev = listOf(1, 2).map { Habits.Event("buka ArchiveMusic", "open:ArchiveMusic", at(it, 7, 0)) }
        assertNull(Habits.suggest(ev, now))
    }

    @Test fun notAtOtherHours() {
        val ev = listOf(1, 2, 3).map { Habits.Event("buka ArchiveMusic", "open:ArchiveMusic", at(it, 7, 0)) }
        assertNull(Habits.suggest(ev, at(0, 13, 0)))
    }

    @Test fun notIfDoneRecentlyOrOffered() {
        val ev = listOf(1, 2, 3).map { Habits.Event("buka ArchiveMusic", "open:ArchiveMusic", at(it, 7, 0)) }
        assertNull(Habits.suggest(ev + Habits.Event("buka ArchiveMusic", "open:ArchiveMusic", at(0, 6, 30)), now))
        assertNull(Habits.suggest(ev, now, setOf("buka ArchiveMusic")))
    }

    @Test fun drivingCommands() {
        assertEquals(true, Driving.command("mode berkendara"))
        assertEquals(true, Driving.command("aku lagi nyetir"))
        assertEquals(false, Driving.command("matikan mode berkendara"))
        assertEquals(false, Driving.command("driving mode off"))
        assertNull(Driving.command("buka youtube"))
    }
}
