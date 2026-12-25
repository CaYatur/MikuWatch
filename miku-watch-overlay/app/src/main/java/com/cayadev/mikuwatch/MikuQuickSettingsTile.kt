package com.cayadev.mikuwatch

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** v0.7.0: phone Quick Settings tile that shows and switches Miku. */
class MikuQuickSettingsTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val serviceOn = MikuSwitch.isServiceEnabled(this)
        if (!serviceOn) {
            MikuSwitch.set(this, true)
            render()
            openSettings()
            return
        }
        MikuSwitch.set(this, !MikuSwitch.isOn(this))
        render()
    }

    private fun render() {
        val tile = qsTile ?: return
        val serviceOn = MikuSwitch.isServiceEnabled(this)
        val on = serviceOn && MikuSwitch.isOn(this)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_label)
        tile.subtitle = getString(
            when {
                !serviceOn -> R.string.tile_service_off
                on -> R.string.tile_state_on
                else -> R.string.tile_state_off
            }
        )
        tile.contentDescription = tile.label.toString() + ", " + tile.subtitle
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openSettings() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }
}
