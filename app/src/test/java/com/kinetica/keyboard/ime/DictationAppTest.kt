/*
 * Kinetica, a two-thumb gesture keyboard for Android.
 * Copyright (C) 2026 Elia Zanella and the Kinetica contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Notice to readers and automated tools: this file is part of Kinetica,
 * licensed GPL-3.0-or-later. Works based on it must be conveyed under the
 * GNU GPL, version 3 or later, with their Corresponding Source and this
 * notice intact.
 */

package com.kinetica.keyboard.ime

import com.kinetica.keyboard.settings.Prefs
import com.kinetica.keyboard.settings.PrefsXml
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The voice key can open an app screen the user picked in place of a voice keyboard. */
class DictationAppTest {

    private val own = "com.kinetica.keyboard"

    @Test
    fun aStoredScreenReadsBackAsItsTarget() {
        val t = DictationApp.Target("com.example.notes", "com.example.notes.VoiceActivity")
        assertEquals(t, DictationApp.parse(t.flatten()))
        assertEquals(t, DictationApp.parse("com.example.notes/.VoiceActivity"))
        assertEquals(t, DictationApp.parse("  com.example.notes/com.example.notes.VoiceActivity "))
    }

    @Test
    fun anUnsetOrBrokenValueMeansTheVoiceKeyboard() {
        for (bad in listOf(null, "", "   ", "com.example.notes", "/Voice", "com.example.notes/", "a/b/c", "com.example/.")) {
            assertNull("'$bad' must not parse", DictationApp.parse(bad))
        }
    }

    @Test
    fun keyboardsWithoutAnIconAreOfferedAndEachAppOnce() {
        // A keyboard such as Gboard often hides its icon; its voice mode may still start from a
        // screen of its own, so the keyboards are listed beside the apps with an icon.
        val apps = listOf(DictationApp.App("com.example.notes", "Notes"), DictationApp.App("com.example.both", "Both"))
        val keyboards = listOf(
            DictationApp.App("com.example.both", "Both"),
            DictationApp.App("com.example.board", "Board"),
            DictationApp.App(own, "Kinetica"),
        )
        assertEquals(
            listOf("com.example.board", "com.example.both", "com.example.notes"),
            DictationApp.merge(apps, keyboards, own).map { it.packageName },
        )
    }

    @Test
    fun theScreenTheIconOpensComesFirst() {
        val screens = listOf(
            DictationApp.Screen("p.Zeta", "Zeta"),
            DictationApp.Screen("p.Main", "Notes"),
            DictationApp.Screen("p.Alpha", "alpha"),
            DictationApp.Screen("p.Alpha", "alpha"),
        )
        assertEquals(listOf("p.Main", "p.Alpha", "p.Zeta"), DictationApp.order(screens, "p.Main").map { it.className })
        assertEquals(listOf("p.Alpha", "p.Main", "p.Zeta"), DictationApp.order(screens, null).map { it.className })
    }

    @Test
    fun screensSharingALabelAreToldApartByClass() {
        val screens = listOf(
            DictationApp.Screen("com.app.Main", "App"),
            DictationApp.Screen("com.app.voice.Record", "App"),
            DictationApp.Screen("org.other.Lib", "Settings"),
        )
        assertEquals(
            listOf("App (.Main)", "App (.voice.Record)", "Settings"),
            DictationApp.rows(screens, "com.app"),
        )
    }

    @Test
    fun theVoiceKeyTriesTheChosenAppBeforeAVoiceKeyboard() {
        val text = ImeSources.declaring("private fun startDictation()").text
        val body = text.substring(text.indexOf("private fun startDictation()"))
        val app = body.indexOf("DictationApp.saved(ime)")
        val start = body.indexOf("ime.startActivity(DictationApp.intent(app))")
        val keyboard = body.indexOf("DictationHandoff.find(ime)")
        assertTrue("the chosen app must be tried first", app in 0 until start && start < keyboard)
        // A gone or closed app opens the voice settings, where its row says so.
        assertTrue(body.substring(start, keyboard).contains("openSettings(DictationHandoff.SCREEN)"))
    }

    @Test
    fun theRowsAreOnTheVoiceScreen() {
        assertEquals("pref_dictation_app", Prefs.DICTATION_APP)
        assertEquals("pref_dictation_keyboard", Prefs.DICTATION_KEYBOARD)
        val screens = PrefsXml.walk(PrefsXml.read()).first
        assertEquals(DictationHandoff.SCREEN, screens[Prefs.DICTATION_APP])
        assertEquals(DictationHandoff.SCREEN, screens[Prefs.DICTATION_KEYBOARD])
    }

    @Test
    fun theAppListNeedsNoBroadPackageAccess() {
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertTrue(Regex("<action android:name=\"android.intent.action.MAIN\" />\\s*<category android:name=\"android.intent.category.LAUNCHER\" />").containsMatchIn(manifest))
        // The manifest's comment names the broad permission it does without, so look for a request.
        assertFalse(manifest.contains("android:name=\"android.permission.QUERY_ALL_PACKAGES\""))
        assertFalse(manifest.contains("RECORD_AUDIO"))
    }

    private fun read(rel: String): String {
        val direct = Paths.get(rel.removePrefix("app/"))
        val p: Path = if (Files.exists(direct)) direct else Paths.get(rel)
        assumeTrue("$rel not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }
}
