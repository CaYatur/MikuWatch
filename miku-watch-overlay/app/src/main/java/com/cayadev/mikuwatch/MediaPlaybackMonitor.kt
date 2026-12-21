package com.cayadev.mikuwatch

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log

/**
 * v0.5.2: shared in-process state for phone + watch media playback.
 *
 * AudioManager.isMusicActive only sees audio played locally on the watch. Music started on the
 * paired phone reaches the watch as a MediaSession (on Galaxy Watch bridged by
 * com.samsung.android.wearable.media.sessions), which MikuNotificationListenerService observes
 * and reports here.
 */
object MediaPlaybackMonitor {
    private const val TAG = "MikuMediaMonitor"

    /** True while any remote/phone (or notification-exposed) media session is in STATE_PLAYING. */
    @Volatile
    var isRemoteMediaPlaying: Boolean = false
        internal set

    @Volatile
    var listenerConnected: Boolean = false
        internal set

    @Volatile
    var lastPlayingPackage: String = ""
        internal set

    /** Called on the main thread whenever [isRemoteMediaPlaying] changes. */
    @Volatile
    var onPlaybackChanged: ((Boolean) -> Unit)? = null

    /** True when the user granted Notification access to MikuNotificationListenerService. */
    fun isListenerEnabled(context: Context): Boolean {
        if (listenerConnected) return true
        return try {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: return false
            val me = ComponentName(context, MikuNotificationListenerService::class.java)
            flat.split(':').any { entry ->
                val cn = ComponentName.unflattenFromString(entry.trim())
                cn != null && cn.packageName == me.packageName && cn.className == me.className
            }
        } catch (_: Exception) {
            false
        }
    }

    internal fun update(playing: Boolean, pkg: String) {
        lastPlayingPackage = if (playing) pkg else ""
        if (isRemoteMediaPlaying == playing) return
        isRemoteMediaPlaying = playing
        Log.i(TAG, "remote media playing=$playing pkg=$pkg")
        val cb = onPlaybackChanged ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try { cb(playing) } catch (e: Exception) { Log.w(TAG, "callback failed", e) }
        } else {
            Handler(Looper.getMainLooper()).post {
                try { cb(playing) } catch (e: Exception) { Log.w(TAG, "callback failed", e) }
            }
        }
    }
}
