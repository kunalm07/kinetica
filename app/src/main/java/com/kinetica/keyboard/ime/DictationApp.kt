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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.view.inputmethod.InputMethodManager
import androidx.preference.PreferenceManager
import com.kinetica.keyboard.settings.Prefs

/**
 * An app screen the voice key opens in place of a voice keyboard.
 *
 * For dictation that lives in an app rather than in a voice subtype: a voice notes app, or a
 * keyboard whose voice mode starts from a screen of its own. The user picks the app, then the
 * screen; only screens the app lets other apps open are offered. Kinetica still never records:
 * the app it opens does, under that app's own permissions.
 */
object DictationApp {

    /** The screen to open: an activity of [packageName], by its full class name. */
    data class Target(val packageName: String, val className: String) {
        /** How it is stored: `package/class`, the form [parse] reads back. */
        fun flatten(): String = "$packageName/$className"
    }

    /**
     * A stored value back to its target, or null for unset, empty or malformed. A class starting
     * with a dot is relative to the package, as in `ComponentName.flattenToShortString`.
     */
    fun parse(stored: String?): Target? {
        val s = stored?.trim().orEmpty()
        val slash = s.indexOf('/')
        if (slash <= 0 || slash == s.length - 1 || s.indexOf('/', slash + 1) >= 0) return null
        val pkg = s.substring(0, slash)
        val cls = s.substring(slash + 1)
        if (cls == ".") return null
        return Target(pkg, if (cls.startsWith(".")) pkg + cls else cls)
    }

    /** An app the picker offers, by its package and the name the phone shows for it. */
    data class App(val packageName: String, val label: String)

    /**
     * The apps the picker lists: every app with an icon plus every installed keyboard, since a
     * keyboard often hides its icon and may still have a screen that starts its voice mode. One
     * row per package, never this app's own, in label order.
     */
    fun merge(launchable: List<App>, keyboards: List<App>, ownPackage: String): List<App> =
        (launchable + keyboards)
            .filter { it.packageName != ownPackage }
            .distinctBy { it.packageName }
            .sortedWith(compareBy<App>({ it.label.lowercase() }, { it.packageName }))

    /** A screen of the chosen app as the picker lists it. */
    data class Screen(val className: String, val label: String)

    /**
     * An app's screens in the picker's order: the one its icon opens first, then by label, then by
     * class, so two screens with one label keep a stable order.
     */
    fun order(screens: List<Screen>, launcher: String?): List<Screen> =
        screens.distinctBy { it.className }
            .sortedWith(compareBy<Screen>({ it.className != launcher }, { it.label.lowercase() }, { it.className }))

    /**
     * The row text for each screen in [ordered]: its label, with the class name after it when
     * another screen has the same label, since many screens inherit the app's name.
     */
    fun rows(ordered: List<Screen>, packageName: String): List<String> {
        val counts = ordered.groupingBy { it.label }.eachCount()
        return ordered.map { s ->
            if ((counts[s.label] ?: 0) > 1) "${s.label} (${shortName(s.className, packageName)})" else s.label
        }
    }

    /** The class name with the package prefix dropped: `com.app.Voice` in `com.app` is `.Voice`. */
    fun shortName(className: String, packageName: String): String =
        if (className.startsWith("$packageName.")) className.substring(packageName.length) else className

    /** The screen the voice key opens, or null for a voice keyboard. */
    fun saved(context: Context): Target? =
        parse(PreferenceManager.getDefaultSharedPreferences(context).getString(Prefs.DICTATION_APP, null))

    /** Stores [target], or with null goes back to the voice keyboard. */
    fun save(context: Context, target: Target?) {
        val edit = PreferenceManager.getDefaultSharedPreferences(context).edit()
        if (target == null) edit.remove(Prefs.DICTATION_APP) else edit.putString(Prefs.DICTATION_APP, target.flatten())
        edit.apply()
    }

    /** Opens [target] from the keyboard: a service context has no task of its own. */
    fun intent(target: Target): Intent =
        Intent(Intent.ACTION_MAIN)
            .setComponent(ComponentName(target.packageName, target.className))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The name of [target]'s app, or null when the app is gone from the phone. */
    fun appLabel(context: Context, target: Target): String? = try {
        val pm = context.packageManager
        pm.getApplicationInfo(target.packageName, 0).loadLabel(pm).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** The apps the picker lists, read from the phone; see [merge]. */
    fun apps(context: Context): List<App> {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchable = pm.queryIntentActivities(launcher, 0).map {
            App(it.activityInfo.packageName, it.activityInfo.applicationInfo.loadLabel(pm).toString())
        }
        val imm = context.getSystemService(InputMethodManager::class.java)
        val keyboards = imm?.inputMethodList.orEmpty().map {
            App(it.packageName, it.serviceInfo.applicationInfo.loadLabel(pm).toString())
        }
        return merge(launchable, keyboards, context.packageName)
    }

    /**
     * The screens of [packageName] that another app may open: exported, enabled, and asking for
     * no permission this app does not hold. In the picker's order.
     */
    fun screens(context: Context, packageName: String): List<Screen> {
        val pm = context.packageManager
        val info: PackageInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_ACTIVITIES)
            }
        } catch (e: PackageManager.NameNotFoundException) {
            return emptyList()
        }
        val open = info.activities.orEmpty().filter { opensFromOutside(context, it) }
        val launcher = pm.getLaunchIntentForPackage(packageName)?.component?.className
        return order(open.map { Screen(it.name, it.loadLabel(pm).toString()) }, launcher)
    }

    private fun opensFromOutside(context: Context, a: ActivityInfo): Boolean =
        a.exported && a.enabled && (a.permission == null ||
            context.checkSelfPermission(a.permission) == PackageManager.PERMISSION_GRANTED)
}
