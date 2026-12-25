package com.cayadev.mikuwatch

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * v0.7.0: invisible one-tap switch. Opened from the watch's app list ("Miku On/Off"), a hardware
 * button shortcut, a phone app shortcut or an automation app; toggles Miku and closes at once.
 */
class ToggleActivity : Activity() {

    companion object {
        const val ACTION_SHOW = "com.cayadev.mikuwatch.action.SHOW"
        const val ACTION_HIDE = "com.cayadev.mikuwatch.action.HIDE"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val on = when (intent?.action) {
            ACTION_SHOW -> true
            ACTION_HIDE -> false
            else -> !MikuSwitch.isOn(this)
        }
        MikuSwitch.set(this, on)
        if (on && !MikuSwitch.isServiceEnabled(this)) {
            // nothing can be drawn until the accessibility service is on: take the user there
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            Toast.makeText(this, if (on) R.string.toast_miku_on else R.string.toast_miku_off, Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}
