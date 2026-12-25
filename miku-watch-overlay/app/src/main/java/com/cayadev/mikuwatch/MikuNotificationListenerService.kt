package com.cayadev.mikuwatch

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import java.util.Locale

/**
 * v0.5.2: watches media sessions (including the paired phone's playback, which Galaxy Watch
 * bridges through com.samsung.android.wearable.media.sessions) and reports whether anything
 * is playing to [MediaPlaybackMonitor]. Reads only media playback state.
 */
class MikuNotificationListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "MikuNotifListener"

        @Volatile private var instance: MikuNotificationListenerService? = null

        private fun wanted(context: Context): Boolean {
            val p = Prefs.get(context)
            return Prefs.mikuEnabled(p) && Prefs.musicReaction(p)
        }

        /**
         * v0.7.0: stay connected to notifications only while Miku is on and may dance to music.
         * The user's permission is untouched, so switching back on needs no settings visit.
         */
        fun sync(context: Context) {
            try {
                if (wanted(context)) {
                    if (instance == null && MediaPlaybackMonitor.isListenerEnabled(context)) {
                        requestRebind(ComponentName(context, MikuNotificationListenerService::class.java))
                    }
                } else {
                    instance?.requestUnbind()
                }
            } catch (e: Exception) {
                Log.w(TAG, "listener sync failed", e)
            }
        }
        private const val SAMSUNG_BRIDGE = "com.samsung.android.wearable.media.sessions"
        private const val SAMSUNG_ONGOING_TAG = "ongoing_media_notification_tag"
        private val MEDIA_PACKAGES = setOf(
            "com.samsung.android.wearable.media.sessions",
            "com.samsung.android.mediacontroller",
            "com.samsung.android.wearable.music",
            "com.google.android.wearable.media.sessions"
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private var sessionManager: MediaSessionManager? = null
    private var sessionsListenerRegistered = false
    private val component by lazy { ComponentName(this, MikuNotificationListenerService::class.java) }

    /** Callbacks registered on active controllers, keyed by session token. */
    private val registered = LinkedHashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private var refreshPending = false

    private val sessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener {
        refreshMediaState()
    }

    private val delayedRefresh = Runnable {
        refreshPending = false
        refreshMediaState()
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        if (!wanted(this)) {
            // e.g. the system reconnects every listener after a reboot
            try { requestUnbind() } catch (_: Exception) {}
            return
        }
        MediaPlaybackMonitor.listenerConnected = true
        try {
            val msm = getSystemService(MEDIA_SESSION_SERVICE) as? MediaSessionManager
            sessionManager = msm
            if (msm != null && !sessionsListenerRegistered) {
                msm.addOnActiveSessionsChangedListener(sessionsChangedListener, component, handler)
                sessionsListenerRegistered = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not register session listener", e)
        }
        refreshMediaState()
        Log.i(TAG, "notification listener connected")
    }

    override fun onListenerDisconnected() {
        instance = null
        cleanUp()
        MediaPlaybackMonitor.listenerConnected = false
        MediaPlaybackMonitor.update(false, "")
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        instance = null
        cleanUp()
        MediaPlaybackMonitor.listenerConnected = false
        MediaPlaybackMonitor.update(false, "")
        super.onDestroy()
    }

    private fun cleanUp() {
        handler.removeCallbacks(delayedRefresh)
        refreshPending = false
        if (sessionsListenerRegistered) {
            try { sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener) } catch (_: Exception) {}
            sessionsListenerRegistered = false
        }
        unregisterAll()
    }

    // ---------------------------------------------------------------- notification events

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (isMediaRelated(sbn)) scheduleRefresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (isMediaRelated(sbn)) scheduleRefresh()
    }

    private fun isMediaRelated(sbn: StatusBarNotification?): Boolean {
        val n = sbn?.notification ?: return true // unknown: refresh to be safe
        if (sessionToken(n) != null) return true
        if (n.category == Notification.CATEGORY_TRANSPORT) return true
        val pkg = sbn.packageName ?: return false
        if (pkg in MEDIA_PACKAGES) return true
        if (pkg.contains("media", ignoreCase = true) || pkg.contains("music", ignoreCase = true)) return true
        if (sbn.tag == SAMSUNG_ONGOING_TAG) return true
        return false
    }

    /** Coalesce bursts of notification updates into one refresh. */
    private fun scheduleRefresh() {
        if (refreshPending) return
        refreshPending = true
        handler.postDelayed(delayedRefresh, 120L)
    }

    // ---------------------------------------------------------------- state evaluation

    private fun sessionToken(n: Notification): MediaSession.Token? = try {
        val extras = n.extras
        if (extras == null) null
        else if (Build.VERSION.SDK_INT >= 33) extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        else {
            @Suppress("DEPRECATION")
            extras.getParcelable(Notification.EXTRA_MEDIA_SESSION) as? MediaSession.Token
        }
    } catch (_: Exception) { null }

    private fun isPlaying(c: MediaController): Boolean = try {
        c.playbackState?.state == PlaybackState.STATE_PLAYING
    } catch (_: Exception) { false }

    private fun refreshMediaState() {
        var playing = false
        var playingPkg = ""
        val wanted = LinkedHashMap<MediaSession.Token, MediaController>()

        // 1. Active media sessions visible to this notification listener.
        val sessions: List<MediaController> = try {
            sessionManager?.getActiveSessions(component) ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        for (c in sessions) {
            wanted[c.sessionToken] = c
            if (!playing && isPlaying(c)) { playing = true; playingPkg = c.packageName ?: "" }
        }

        // 2. Notifications carrying a MediaSession token (phone media bridged to the watch).
        val sbns: Array<StatusBarNotification> = try {
            activeNotifications ?: emptyArray()
        } catch (_: Exception) {
            emptyArray()
        }
        for (sbn in sbns) {
            val n = sbn.notification ?: continue
            val token = sessionToken(n)
            if (token != null) {
                val c = wanted[token] ?: try { MediaController(this, token) } catch (_: Exception) { null }
                if (c != null) {
                    wanted[token] = c
                    // Token present: trust PlaybackState only.
                    if (!playing && isPlaying(c)) { playing = true; playingPkg = c.packageName ?: sbn.packageName ?: "" }
                }
                continue
            }
            // 3. Fallback: Samsung ongoing media bridge notification without a readable token.
            if (!playing && sbn.packageName == SAMSUNG_BRIDGE && sbn.tag == SAMSUNG_ONGOING_TAG &&
                sbn.isOngoing && hasPauseAction(n)
            ) {
                playing = true
                playingPkg = sbn.packageName
            }
        }

        syncCallbacks(wanted)
        MediaPlaybackMonitor.update(playing, playingPkg)
    }

    private fun hasPauseAction(n: Notification): Boolean {
        val actions = n.actions ?: return false
        for (a in actions) {
            val t = a.title?.toString()?.lowercase(Locale.ROOT) ?: continue
            if (t.contains("pause") || t.contains("duraklat") || t.contains("durdur")) return true
        }
        return false
    }

    /** Keep callbacks exactly on the currently relevant controllers; unregister everything else. */
    private fun syncCallbacks(wanted: Map<MediaSession.Token, MediaController>) {
        val it = registered.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (!wanted.containsKey(e.key)) {
                try { e.value.first.unregisterCallback(e.value.second) } catch (_: Exception) {}
                it.remove()
            }
        }
        for ((token, c) in wanted) {
            if (registered.containsKey(token)) continue
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    refreshMediaState()
                }
                override fun onSessionDestroyed() {
                    val entry = registered.remove(token)
                    if (entry != null) try { entry.first.unregisterCallback(entry.second) } catch (_: Exception) {}
                    scheduleRefresh()
                }
            }
            try {
                c.registerCallback(cb, handler)
                registered[token] = c to cb
            } catch (_: Exception) {}
        }
    }

    private fun unregisterAll() {
        for ((_, pair) in registered) {
            try { pair.first.unregisterCallback(pair.second) } catch (_: Exception) {}
        }
        registered.clear()
    }
}
