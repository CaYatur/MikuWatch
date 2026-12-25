package com.cayadev.mikuwatch

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log

/**
 * v0.7.0: the one place that switches Miku on and off.
 *
 * Settings screen, watch tile, phone Quick Settings tile, app shortcut and the "Miku On/Off" app
 * entry all end up here. The choice is stored on disk before this returns, so it survives screen
 * wake, app restart and reboot; the running overlay service reacts to the preference change.
 */
object MikuSwitch {
    private const val TAG = "MikuSwitch"

    fun isOn(context: Context): Boolean = Prefs.mikuEnabled(Prefs.get(context))

    @SuppressLint("ApplySharedPref") // must be on disk even if the process is killed right after a tile tap
    fun set(prefs: SharedPreferences, on: Boolean): Boolean {
        if (Prefs.mikuEnabled(prefs) == on) return false
        prefs.edit()
            .putBoolean(Prefs.KEY_ENABLED, on)
            .putInt(Prefs.KEY_ENABLED_SEQ, Prefs.enabledSeq(prefs) + 1)
            .commit()
        return true
    }

    fun set(context: Context, on: Boolean) {
        if (set(Prefs.get(context), on)) refreshSurfaces(context)
    }

    // ---- watch tile taps

    /** Id of the tile button; carries the switch counter so an old tap can never be applied twice. */
    fun tapId(prefs: SharedPreferences): String =
        (if (Prefs.mikuEnabled(prefs)) "off" else "on") + ":" + Prefs.enabledSeq(prefs)

    /** Applies a tile tap. Ids from an earlier state of the tile are ignored. */
    fun applyTap(prefs: SharedPreferences, id: String): Boolean {
        if (id.isEmpty() || id != tapId(prefs)) return false
        return set(prefs, id.startsWith("on:"))
    }

    // ---- accessibility service state

    /** True when the user has turned on the overlay's accessibility service in system settings. */
    fun isServiceEnabled(context: Context): Boolean {
        if (MikuAccessibilityService.isRunning) return true
        val enabled = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (_: Exception) { null } ?: return false
        val me = ComponentName(context, MikuAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    // ---- other places that show the state

    /** Redraws the watch tile after a change made somewhere else. Phones refresh their tile when the panel opens. */
    fun refreshSurfaces(context: Context) {
        if (!Prefs.isWatchDevice(context)) return
        try {
            androidx.wear.tiles.TileService.getUpdater(context).requestUpdate(MikuTileService::class.java)
        } catch (e: Exception) {
            Log.w(TAG, "tile refresh failed", e)
        }
    }

    /**
     * Watches get a second entry in the app list that toggles Miku in one tap and can be assigned to
     * a hardware button. Phones have the Quick Settings tile instead, so the entry stays hidden there.
     */
    fun showWatchLauncherEntry(context: Context) {
        if (!Prefs.isWatchDevice(context)) return
        try {
            val alias = ComponentName(context.packageName, "com.cayadev.mikuwatch.ToggleLauncher")
            val pm = context.packageManager
            if (pm.getComponentEnabledSetting(alias) == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                pm.setComponentEnabledSetting(
                    alias, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "launcher entry failed", e)
        }
    }
}
