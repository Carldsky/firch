package com.firch.agent

import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenGuideTest {
    private fun snap(texts: List<String>, buttons: List<String>, pkg: String = "com.app", popup: Boolean = false,
                     fields: List<ScreenGuide.Field> = emptyList(), loading: Boolean = false) =
        ScreenGuide.Snapshot(pkg, texts, buttons, fields, loading, popup)

    @Test
    fun permissionPopup() {
        val s = snap(listOf("Allow Maps to access this device's location?"), listOf("While using the app", "Only this time", "Don't allow"),
            pkg = "com.google.android.permissioncontroller")
        val d = ScreenGuide.describe(s, "Maps")
        assertTrue(d, d.contains("permission") && d.contains("klik While using the app") && d.contains("klik Don't allow"))
    }

    @Test
    fun errorWithRetry() {
        val d = ScreenGuide.describe(snap(listOf("No internet connection"), listOf("Coba lagi")), "YouTube")
        assertTrue(d, d.contains("problem") && d.contains("klik Coba lagi"))
    }

    @Test
    fun simpleDialog() {
        val d = ScreenGuide.describe(snap(listOf("Update available", "A new version is ready"), listOf("Update", "Later"), popup = true), "App")
        assertTrue(d, d.contains("popup") && d.contains("\"Update\"") && d.contains("\"Later\""))
    }

    @Test
    fun normalScreenWithField() {
        val d = ScreenGuide.describe(
            snap(listOf("Chats", "Sayang", "halo"), listOf("Camera", "Search", "New chat"),
                fields = listOf(ScreenGuide.Field("Message", "", true))), "WhatsApp")
        assertTrue(d, d.contains("You're in WhatsApp") && d.contains("\"Message\" box") && d.contains("klik"))
    }

    @Test
    fun loading() {
        val d = ScreenGuide.describe(snap(emptyList(), emptyList(), loading = true), "Shopee")
        assertTrue(d, d.contains("loading"))
    }
}
