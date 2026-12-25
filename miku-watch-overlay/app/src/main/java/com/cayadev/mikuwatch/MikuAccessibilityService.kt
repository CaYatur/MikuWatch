package com.cayadev.mikuwatch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AlarmManager
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Display
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowInsets
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Non-root floating overlay host. Adds two small TYPE_ACCESSIBILITY_OVERLAY windows
 * (clock + Miku) so touches outside them pass straight through to the watch face.
 */
class MikuAccessibilityService : AccessibilityService(), MikuController.Host {

    companion object {
        private const val TAG = "MikuWatch"
        private const val STEP_BATCH_US = 5_000_000
        // Same values as res/xml/miku_accessibility_config.xml. Not read back from the system, because
        // it may still report the reduced set from an earlier "Miku off" period.
        private const val EVENT_TYPES = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED or
            AccessibilityEvent.TYPE_VIEW_SCROLLED or AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
        private const val SERVICE_FLAGS = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        /** Re-checks after Miku was hidden: quick at first, then rare, so an open app costs no battery. */
        private val HIDDEN_RECHECK_MS = longArrayOf(350L, 550L, 900L, 2000L, 5000L)
        @Volatile var isRunning = false
            private set

        private val KNOWN_HOME_PACKAGES = setOf(
            "com.samsung.android.watch.watchface",
            "com.samsung.android.wearable.sysui",
            "com.google.android.wearable.app",
            "com.google.android.wearable.watchface",
            "com.google.android.apps.wearable.launcher",
            // v0.6.0: common Android phone launchers (used together with the dynamically resolved default home)
            "com.sec.android.app.launcher",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher",
            "com.android.launcher3",
            "com.miui.home",
            "com.mi.android.globallauncher",
            "com.huawei.android.launcher",
            "com.hihonor.android.launcher",
            "com.oppo.launcher",
            "com.android.launcher.oppo",
            "com.bbk.launcher2",
            "com.vivo.launcher",
            "com.oneplus.launcher",
            "com.nothing.launcher",
            "com.motorola.launcher3",
            "com.teslacoilsw.launcher",
            "com.microsoft.launcher",
            "com.sonymobile.home",
            "com.asus.launcher",
            "com.lge.launcher3",
            "com.realme.launcher"
        )
        private val TRANSIENT_PACKAGES = setOf(
            "android",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard"
        )
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private lateinit var power: PowerManager
    private lateinit var controller: MikuController

    private var clockView: ClockOverlayView? = null
    private var mikuView: MikuOverlayView? = null
    private var clockParams: WindowManager.LayoutParams? = null
    private var mikuParams: WindowManager.LayoutParams? = null
    /** v0.7.0: takes the touches for a big Miku, see [MikuController.splitTouch]. */
    private var touchView: MikuTouchView? = null
    private var touchParams: WindowManager.LayoutParams? = null
    private var touchAdded = false
    /** Big Miku over our own settings: faint and out of reach, so she can always be made smaller again. */
    private var steppedBack = false
    private var clockAdded = false
    private var mikuAdded = false
    private var windowsAddedMs = 0L

    private val sprites by lazy { SpriteStore(resources, packageName) { mikuView?.invalidate() } }
    private val wardrobe by lazy { CosmeticRenderer(resources) }

    private val handler = Handler(Looper.getMainLooper())
    private var loopRunning = false
    private var powerSave = false
    private var lastFrameMs = 0L
    private var screenOn = true
    private var onWatchFace = true
    private var onPureWatchFace = true
    private var lastPureCheckMs = 0L
    private var lastForegroundPackage = ""
    private var homePackage: String? = null

    // v0.6.0: universal APK device detection
    private var isWatch = true
    private var isRoundScreen = true
    /** Phone launchers can show app drawers / folders with list views; treat the home screen as "pure" there. */
    private val isPhone: Boolean get() = !isWatch

    private var lastClockLeft = Int.MIN_VALUE
    private var lastClockTop = Int.MIN_VALUE
    private var lastMikuLeft = Int.MIN_VALUE
    private var lastMikuTop = Int.MIN_VALUE

    // v0.2
    private var sensors: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var sensorRegistered = false
    private var lastShakeMs = 0L
    private var mikuCurrentlyVisible = false
    private var batteryRegistered = false
    private var lastNotificationReactionMs = 0L
    /** True only while the service is bound AND Miku is switched on; every callback checks it. */
    private var active = false
    private var displayManager: DisplayManager? = null
    private var displayListenerRegistered = false
    private var lastDisplayState = Display.STATE_UNKNOWN
    private var lastKnownHome = true
    private var lastInteractionEndMs = 0L
    private var wasInteracting = false

    // v0.4
    private var leekView: LeekOverlayView? = null
    private var bubbleView: BubbleOverlayView? = null
    private var leekParams: WindowManager.LayoutParams? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var leekAdded = false
    private var bubbleAdded = false
    private var overlayType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    private var lastLeekLeft = Int.MIN_VALUE
    private var lastLeekTop = Int.MIN_VALUE
    private var lastBubbleLeft = Int.MIN_VALUE
    private var lastBubbleTop = Int.MIN_VALUE
    private var lastBubbleText = ""
    private var leekShown = false
    private var bubbleShown = false
    private var audio: AudioManager? = null
    private var alarms: AlarmManager? = null
    private var focusAlarmSet = false
    private var screenReceiverRegistered = false
    private var lastMusicCheckMs = 0L
    private var clockCurrentlyVisible = false
    private var lastStepCheckMs = 0L

    // v0.5.1: full-screen touch-pass-through effects layer (behind clock / Miku / leek)
    private var effectsView: EffectsOverlayView? = null
    private var effectsParams: WindowManager.LayoutParams? = null
    private var effectsAdded = false
    private var effectsShown = false
    private var vibrator: Vibrator? = null

    // v0.5.0
    private var stepSensor: Sensor? = null
    private var stepRegistered = false
    private var pendingStepMilestone = -1
    private var steps = StepTracker()
    private var shakePeakActive = false
    private var firstShakePeakMs = 0L
    private var lastShakePeakMs = 0L
    private val singleShakeRunnable = Runnable {
        firstShakePeakMs = 0L
        lastShakeMs = SystemClock.uptimeMillis()
        if (active && mikuCurrentlyVisible) controller.onShake()
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (::controller.isInitialized) shutDown() // reconnected without onDestroy: start clean
        isRunning = true
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        power = getSystemService(Context.POWER_SERVICE) as PowerManager
        prefs = Prefs.get(this)
        controller = MikuController(resources.displayMetrics.density)
        controller.host = this
        controller.wardrobe = wardrobe
        audio = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        alarms = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        sensors = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometer = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        stepSensor = try { sensors?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) } catch (_: Exception) { null }

        detectDevice()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        MikuSwitch.showWatchLauncherEntry(this)
        if (Prefs.mikuEnabled(prefs)) turnOn(starting = true) else turnOff()
        Log.i(TAG, "Miku overlay service connected, home=$homePackage, miku=$active")
    }

    /** Reads every setting; needed at start and after a pause because changes are ignored while Miku is off. */
    private fun loadSettings() {
        updateScreenSize()
        controller.setClockSize(Prefs.clockSize(prefs)) // before the position: the clamp depends on the size
        controller.restoreClock(prefs.getFloat(Prefs.KEY_CLOCK_X, -1f), prefs.getFloat(Prefs.KEY_CLOCK_Y, -1f))
        controller.clockEnabled = Prefs.showClock(prefs)
        controller.setSize(Prefs.mikuSize(prefs, isPhone))
        controller.accelEnabled = Prefs.accelEnabled(prefs)
        // v0.4
        controller.musicReactionEnabled = Prefs.musicReaction(prefs)
        controller.speechEnabled = Prefs.speechBubbles(prefs)
        controller.friendshipXp = Prefs.friendshipXp(prefs)
        controller.lastMikuTimeHour = try { prefs.getLong(Prefs.KEY_LAST_39_HOUR, -1L) } catch (_: Exception) { -1L }
        updateLanguage()
        // v0.5.0
        controller.effectMode = Prefs.effectMode(prefs)
        wardrobe.outfit = Cosmetics.outfit(prefs)
        controller.hourlyShowEnabled = Prefs.hourlyShow(prefs)
        controller.tricksEnabled = Prefs.tricks(prefs)
        controller.specialDaysEnabled = Prefs.specialDays(prefs)
        controller.lastSpecialDay = prefs.getInt(Prefs.KEY_LAST_SPECIAL_DAY, 0)
        controller.lastHourlyShowKey = prefs.getString(Prefs.KEY_LAST_HOURLY_SHOW, "") ?: ""
        // a session that ran out while Miku was off or the device was down ends silently
        val focusEnd = Prefs.focusEndMs(prefs)
        if (focusEnd != 0L && focusEnd <= System.currentTimeMillis()) {
            prefs.edit().putLong(Prefs.KEY_FOCUS_END_MS, 0L).apply()
        }
        controller.setFocusEnd(if (focusEnd > System.currentTimeMillis()) focusEnd else 0L)
        steps = StepTracker(
            prefs.getString(Prefs.KEY_STEP_DAY, null),
            prefs.getFloat(Prefs.KEY_STEP_BASELINE, -1f),
            prefs.getFloat(Prefs.KEY_STEP_LAST_RAW, -1f),
            prefs.getInt(Prefs.KEY_STEP_COUNT, 0),
            prefs.getInt(Prefs.KEY_STEP_LAST_MILESTONE, 0)
        )
    }

    // ---------------------------------------------------------------- v0.7.0 master switch

    /** Miku switched on: load settings, add the windows and start listening. */
    private fun turnOn(starting: Boolean) {
        if (active) return
        loadSettings()
        loadSprites(Prefs.style(prefs))
        resolveHomePackage()
        applyServiceInfo(on = true)

        createWindows()
        registerScreenReceiver()
        registerDisplayListener()
        registerBatteryReceiver()
        // v0.5.2
        MediaPlaybackMonitor.onPlaybackChanged = mediaPlaybackCallback
        active = true
        MikuNotificationListenerService.sync(this)
        scheduleFocusAlarm()

        screenOn = power.isInteractive
        if (screenOn) checkMorningGreeting()
        // v0.5.4: startup greeting wave
        if (screenOn) controller.onScreenWake()
        // At start assume the watch face until the first window event arrives. After a manual switch the
        // user may be on a tile or in the app list, so look first (the re-syncs below run in 150 ms).
        onWatchFace = starting
        onPureWatchFace = starting
        lastKnownHome = true
        if (starting && MainActivity.inForeground) refreshForegroundFromActiveWindow(onWake = false)
        applyVisibility()
        // the window list needs a moment after the service starts listening again
        scheduleWakeResyncs()
    }

    /**
     * Miku switched off (or the service is going away): nothing stays behind except this idle
     * service object waiting for the switch. No windows, timers, sensors, receivers or events.
     */
    private fun turnOff() {
        if (active) {
            saveClockPosition()
            saveSteps()
        }
        active = false
        stopLoop()
        focusAlarmCancel()
        unregisterAccel()
        unregisterSteps()
        handler.removeCallbacksAndMessages(null)
        shakePeakActive = false
        firstShakePeakMs = 0L
        purePending = false
        hiddenAttempt = -1
        if (batteryRegistered) { try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}; batteryRegistered = false }
        if (screenReceiverRegistered) { try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}; screenReceiverRegistered = false }
        if (displayListenerRegistered) {
            try { displayManager?.unregisterDisplayListener(displayListener) } catch (_: Exception) {}
            displayListenerRegistered = false
        }
        if (MediaPlaybackMonitor.onPlaybackChanged === mediaPlaybackCallback) MediaPlaybackMonitor.onPlaybackChanged = null
        if (::controller.isInitialized) controller.quiet()
        removeWindows()
        clockView = null; mikuView = null; touchView = null; leekView = null; bubbleView = null; effectsView = null
        sprites.clear()
        wardrobe.clear()
        mikuCurrentlyVisible = false
        clockCurrentlyVisible = false
        pendingStepMilestone = -1
        try { vibrator?.cancel() } catch (_: Exception) {}
        if (isRunning) {
            applyServiceInfo(on = false)
            MikuNotificationListenerService.sync(this)
        }
    }

    /** While Miku is off the system does not even wake this process for window events. */
    private fun applyServiceInfo(on: Boolean) {
        try {
            val info = serviceInfo ?: return
            var types = if (on) EVENT_TYPES else 0
            if (on && isPhone) {
                // Phone launchers are recognised by their window alone; content and scroll events of
                // every app are only needed to spot the panels inside the watch's own system UI.
                types = types and (AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED).inv()
            }
            info.eventTypes = types
            info.flags = if (on) info.flags or SERVICE_FLAGS else info.flags and SERVICE_FLAGS.inv()
            serviceInfo = info
        } catch (e: Exception) {
            Log.w(TAG, "could not update service info", e)
        }
    }

    override fun onDestroy() {
        shutDown()
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutDown()
        return super.onUnbind(intent)
    }

    private fun shutDown() {
        if (!isRunning) return
        isRunning = false
        try { prefs.unregisterOnSharedPreferenceChangeListener(prefListener) } catch (_: Exception) {}
        turnOff()
    }

    private fun updateLanguage() {
        controller.turkish = java.util.Locale.getDefault().language == "tr"
    }

    override fun onInterrupt() {}

    /** v0.6.0: watch vs phone, round vs rectangular screen. */
    private fun detectDevice() {
        isWatch = try { packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH) } catch (_: Exception) { false }
        isRoundScreen = resources.configuration.isScreenRound
        controller.setScreenShape(isRoundScreen)
    }

    private fun updateScreenSize() {
        var w = 0; var h = 0
        var il = 0; var it = 0; var ir = 0; var ib = 0
        // Round watches keep the original getRealSize() path unchanged; phones use window metrics.
        if (!isRoundScreen && Build.VERSION.SDK_INT >= 30) {
            try {
                val metrics = wm.currentWindowMetrics
                w = metrics.bounds.width(); h = metrics.bounds.height()
                if (!isRoundScreen) {
                    val ins = metrics.windowInsets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                    )
                    il = ins.left; it = ins.top; ir = ins.right; ib = ins.bottom
                }
            } catch (_: Exception) { w = 0; h = 0 }
        }
        if (w <= 0 || h <= 0) {
            val p = Point()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealSize(p)
            w = p.x; h = p.y
        }
        if (w <= 0 || h <= 0) {
            w = resources.displayMetrics.widthPixels; h = resources.displayMetrics.heightPixels
        }
        controller.setScreenShape(isRoundScreen)
        controller.setScreen(w, h)
        controller.setInsets(il, it, ir, ib)
    }

    /** v0.6.0: rotation / fold / size changes (phones) -> refresh real screen size, insets and window sizes. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!active) return
        updateLanguage() // v0.7.0: speech bubbles follow a language change without a restart
        // Round watches keep their original behavior (no configuration-driven re-layout).
        if (isRoundScreen && newConfig.isScreenRound) return
        try {
            val oldMw = controller.mikuWin
            isRoundScreen = newConfig.isScreenRound
            updateScreenSize()
            resolveHomePackage()
            if (controller.mikuWin != oldMw) {
                mikuParams?.let { mp ->
                    mp.width = controller.mikuWin; mp.height = controller.mikuWin
                    mikuView?.let { mv -> if (mikuAdded) try { wm.updateViewLayout(mv, mp) } catch (_: Exception) {} }
                }
            }
            effectsParams?.let { ep ->
                ep.width = WindowManager.LayoutParams.MATCH_PARENT
                ep.height = WindowManager.LayoutParams.MATCH_PARENT
                effectsView?.let { ev -> if (effectsAdded) try { wm.updateViewLayout(ev, ep) } catch (_: Exception) {} }
            }
            refreshForegroundFromActiveWindow(onWake = false)
            applyVisibility(forceRestore = true)
            syncWindowPositions(true)
            mikuView?.invalidate(); clockView?.invalidate(); effectsView?.invalidate()
        } catch (e: Exception) {
            Log.w(TAG, "configuration change handling failed", e)
        }
    }

    private fun resolveHomePackage() {
        try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val ri = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            val pkg = ri?.activityInfo?.packageName
            homePackage = if (pkg.isNullOrEmpty() || pkg == "android") null else pkg
        } catch (e: Exception) {
            homePackage = null
        }
    }

    // ---------------------------------------------------------------- sprites

    private fun loadSprites(style: String) {
        val s = MikuCharacter.styleOrDefault(style)
        sprites.load(s)
        controller.spriteStyle = s
        mikuView?.invalidate()
    }

    // ---------------------------------------------------------------- windows

    private fun baseFlags() =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    private fun makeParams(name: String, w: Int, h: Int, type: Int) = WindowManager.LayoutParams(
        w, h, type, baseFlags(), PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        title = "MikuWatch overlay $name" // seen in dumpsys and by detectPureWatchFace()
    }

    private fun createWindows() {
        clockView = ClockOverlayView(this, controller).also { it.reloadAppearance() }
        mikuView = MikuOverlayView(this, controller, sprites::get)
        touchView = mikuView?.let { MikuTouchView(this, it) }?.apply { visibility = View.GONE }
        leekView = LeekOverlayView(this, controller).apply { visibility = View.GONE }
        bubbleView = BubbleOverlayView(this).apply { visibility = View.GONE }
        effectsView = EffectsOverlayView(this, controller).apply { visibility = View.GONE }
        addWindowsPreferAccessibility()
    }

    private fun addWindowsPreferAccessibility() {
        val cv = clockView ?: return
        val mv = mikuView ?: return
        try {
            addEffectsWindow(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
            clockParams = makeParams("clock", controller.clockW.roundToInt(), controller.clockH.roundToInt(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
            mikuParams = makeParams("miku", controller.mikuWin, controller.mikuWin,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY).apply { alpha = Prefs.opacityAlpha(prefs) }
            wm.addView(cv, clockParams); clockAdded = true
            wm.addView(mv, mikuParams); mikuAdded = true
            addTouchWindow(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
            overlayType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            windowsAddedMs = SystemClock.uptimeMillis()
            addFunWindows()
        } catch (e: Exception) {
            Log.w(TAG, "TYPE_ACCESSIBILITY_OVERLAY failed, trying TYPE_APPLICATION_OVERLAY", e)
            removeWindows()
            if (!Settings.canDrawOverlays(this)) {
                Log.e(TAG, "No overlay permission available; overlays disabled")
                return
            }
            try {
                addEffectsWindow(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                clockParams = makeParams("clock", controller.clockW.roundToInt(), controller.clockH.roundToInt(),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                mikuParams = makeParams("miku", controller.mikuWin, controller.mikuWin,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY).apply { alpha = Prefs.opacityAlpha(prefs) }
                wm.addView(cv, clockParams); clockAdded = true
                wm.addView(mv, mikuParams); mikuAdded = true
                addTouchWindow(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                windowsAddedMs = SystemClock.uptimeMillis()
                addFunWindows()
            } catch (e2: Exception) {
                Log.e(TAG, "Fallback overlay failed", e2)
                removeWindows()
            }
        }
        syncWindowPositions(true)
    }

    private fun addTouchWindow(type: Int) {
        val tv = touchView ?: return
        steppedBack = false
        try {
            touchParams = makeParams("touch", 1, 1, type).apply {
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
            wm.addView(tv, touchParams); touchAdded = true
        } catch (e: Exception) { Log.w(TAG, "touch window failed", e); touchAdded = false }
    }

    /** Decides which window takes her touches and keeps the small one on her body. */
    private fun syncTouchWindow() {
        val tv = touchView; val tp = touchParams; val mv = mikuView
        if (!touchAdded || tv == null || tp == null || mv == null) return
        val split = mikuCurrentlyVisible && controller.splitTouch
        val back = split && MainActivity.inForeground
        if (back != steppedBack) {
            steppedBack = back
            if (back) mv.cancelTouch()
            applyOpacity()
        }
        val reachable = split && !back
        setShown(tv, reachable)
        setTouchable(tp, tv, reachable)
        setTouchable(mikuParams, mv, mikuAdded && mikuCurrentlyVisible && !split)
        if (!reachable) return
        val w = controller.touchW.roundToInt(); val h = controller.touchH.roundToInt()
        val l = (controller.mx - w / 2f).roundToInt()
        val t = (controller.my + controller.bob - h / 2f).roundToInt()
        tv.windowLeft = l.toFloat(); tv.windowTop = t.toFloat()
        // half a dp of breathing is not worth a window update
        if (w != tp.width || h != tp.height || abs(l - tp.x) > touchSlack || abs(t - tp.y) > touchSlack) {
            tp.width = w; tp.height = h; tp.x = l; tp.y = t
            try { wm.updateViewLayout(tv, tp) } catch (_: Exception) {}
        } else {
            tv.windowLeft = tp.x.toFloat(); tv.windowTop = tp.y.toFloat()
        }
    }

    private val touchSlack by lazy { (6f * resources.displayMetrics.density).roundToInt() }

    override fun onMikuResized() = resizeMikuWindow()

    /**
     * v0.4: leek + speech bubble windows (hidden while inactive).
     * The bubble is never touchable; the v0.4.2 leek window starts untouchable and becomes
     * touchable only while the leek is on screen (see syncFunWindows).
     */
    private fun funParams(name: String, w: Int, h: Int) = makeParams(name, w, h, overlayType).apply {
        flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    }

    /** v0.5.1: adds the full-screen effects layer first so it stays behind every other overlay window. */
    private fun addEffectsWindow(type: Int) {
        val ev = effectsView ?: return
        try {
            effectsParams = makeParams(
                "effects", WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type
            ).apply {
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                x = 0; y = 0
            }
            wm.addView(ev, effectsParams)
            effectsAdded = true
        } catch (e: Exception) {
            Log.w(TAG, "effects window failed", e)
            effectsAdded = false
        }
        effectsShown = false
    }

    /** v0.5.1: show the effects layer only while Miku is visible and a full-screen effect is active. */
    private fun syncEffectsWindow(mikuVisible: Boolean) {
        val ev = effectsView ?: return
        if (!effectsAdded) return
        val show = mikuVisible && controller.hasFullScreenEffects()
        setShown(ev, show)
        effectsShown = show
        if (show) ev.invalidate()
    }

    /** v0.4.2: side of the leek touch window (56dp), comfortably grabbable by a finger. */
    private fun leekWindowSide() = (56f * resources.displayMetrics.density).roundToInt()

    private fun addFunWindows() {
        val d = resources.displayMetrics.density
        val side = leekWindowSide()
        try {
            leekView?.let {
                leekParams = funParams("leek", side, side)
                wm.addView(it, leekParams); leekAdded = true
            }
        } catch (e: Exception) { Log.w(TAG, "leek window failed", e); leekAdded = false }
        try {
            bubbleView?.let {
                bubbleParams = funParams("bubble", WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
                wm.addView(it, bubbleParams); bubbleAdded = true
            }
        } catch (e: Exception) { Log.w(TAG, "bubble window failed", e); bubbleAdded = false }
        leekShown = false; bubbleShown = false
    }

    private fun setShown(v: View?, show: Boolean) {
        if (v == null) return
        val want = if (show) View.VISIBLE else View.GONE
        if (v.visibility != want) v.visibility = want
    }

    private fun syncFunWindows(mikuVisible: Boolean) {
        val d = resources.displayMetrics.density
        // ---- leek
        val lv = leekView; val lp = leekParams
        if (leekAdded && lv != null && lp != null) {
            val show = mikuVisible && controller.leekActive
            if (show) {
                val side = lp.width
                val l = (controller.leekX - side / 2f).roundToInt()
                val t = (controller.leekY - side / 2f).roundToInt()
                lv.angle = controller.leekAngle
                if (!leekShown || l != lastLeekLeft || t != lastLeekTop) {
                    lp.x = l; lp.y = t
                    lastLeekLeft = l; lastLeekTop = t
                    try { wm.updateViewLayout(lv, lp) } catch (_: Exception) {}
                }
                lv.invalidate()
            }
            setShown(lv, show)
            // v0.4.2: touchable only while visible, so an inactive leek never intercepts watch-face touches
            setTouchable(lp, lv, show)
            leekShown = show
        }
        // ---- speech bubble
        val bv = bubbleView; val bp = bubbleParams
        if (bubbleAdded && bv != null && bp != null) {
            val txt = controller.speechText
            val show = mikuVisible && controller.speechEnabled && txt != null && controller.speechVisible()
            if (show && txt != null) {
                var textChanged = false
                if (txt != lastBubbleText) {
                    bv.text = txt
                    lastBubbleText = txt
                    textChanged = true
                }
                if (textChanged || bv.measuredWidth <= 0) {
                    bv.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                }
                val bw = if (bv.measuredWidth > 0) bv.measuredWidth else bv.width
                val bh = if (bv.measuredHeight > 0) bv.measuredHeight else bv.height
                val headTop = controller.my - controller.mikuSize * 0.50f
                var top = headTop - bh - 1f * d
                var bottomPlacement = false
                if (!controller.roundScreen) {
                    // v0.6.0: rectangular phone screen -> keep the bubble inside the safe rectangle
                    val minTop = controller.insetTop + 2f * d
                    if (top < minTop) {
                        top = controller.my + controller.mikuSize * 0.50f + 1f * d
                        bottomPlacement = true
                    }
                    val maxTop = controller.screenH - controller.insetBottom - bh - 2f * d
                    if (top > maxTop) top = maxOf(minTop, maxTop)
                    var left = controller.mx - bw / 2f
                    val minL = controller.insetLeft + 2f * d
                    val maxL = controller.screenW - controller.insetRight - bw - 2f * d
                    left = if (maxL > minL) left.coerceIn(minL, maxL) else (controller.screenW - bw) / 2f
                    val l = left.roundToInt(); val t = top.roundToInt()
                    bv.bubbleAlpha = controller.speechAlpha()
                    if (textChanged || !bubbleShown || l != lastBubbleLeft || t != lastBubbleTop) {
                        bp.x = l; bp.y = t
                        lastBubbleLeft = l; lastBubbleTop = t
                        try { wm.updateViewLayout(bv, bp) } catch (_: Exception) {}
                    }
                    bv.invalidate()
                    setShown(bv, show)
                    bubbleShown = show
                    return
                }
                if (top < controller.cy - controller.safeR + 2f * d) {
                    // too close to the top edge: show the bubble under Miku instead
                    top = controller.my + controller.mikuSize * 0.50f + 1f * d
                    bottomPlacement = true
                }
                var left = controller.mx - bw / 2f
                // keep inside the round screen horizontally at the bubble's vertical span
                val midY = top + bh / 2f
                val dy = midY - controller.cy
                val halfChord = kotlin.math.sqrt(maxOf(0f, controller.safeR * controller.safeR - dy * dy))
                val minL = controller.cx - halfChord + 2f * d
                val maxL = controller.cx + halfChord - bw - 2f * d
                left = if (maxL > minL) left.coerceIn(minL, maxL) else controller.cx - bw / 2f
                if (bottomPlacement) {
                    val dy2 = (top + bh) - controller.cy
                    if (dy2 * dy2 + (left + bw / 2f - controller.cx) * (left + bw / 2f - controller.cx) > controller.safeR * controller.safeR) {
                        top = controller.my + controller.mikuSize * 0.30f
                    }
                }
                val l = left.roundToInt(); val t = top.roundToInt()
                bv.bubbleAlpha = controller.speechAlpha()
                if (textChanged || !bubbleShown || l != lastBubbleLeft || t != lastBubbleTop) {
                    bp.x = l; bp.y = t
                    lastBubbleLeft = l; lastBubbleTop = t
                    try { wm.updateViewLayout(bv, bp) } catch (_: Exception) {}
                }
                bv.invalidate()
            }
            setShown(bv, show)
            bubbleShown = show
        }
    }

    private fun removeWindows() {
        if (effectsAdded) { try { wm.removeViewImmediate(effectsView) } catch (_: Exception) {}; effectsAdded = false }
        if (leekAdded) { try { wm.removeViewImmediate(leekView) } catch (_: Exception) {}; leekAdded = false }
        if (bubbleAdded) { try { wm.removeViewImmediate(bubbleView) } catch (_: Exception) {}; bubbleAdded = false }
        if (clockAdded) { try { wm.removeViewImmediate(clockView) } catch (_: Exception) {}; clockAdded = false }
        if (touchAdded) { try { wm.removeViewImmediate(touchView) } catch (_: Exception) {}; touchAdded = false }
        if (mikuAdded) { try { wm.removeViewImmediate(mikuView) } catch (_: Exception) {}; mikuAdded = false }
    }

    private fun syncWindowPositions(force: Boolean = false) {
        val sw = controller.screenW.roundToInt().coerceAtLeast(240)
        val sh = controller.screenH.roundToInt().coerceAtLeast(240)
        val cp = clockParams; val cv = clockView
        if (clockAdded && cp != null && cv != null) {
            val rawL = controller.clockX - controller.clockW / 2f
            val rawT = controller.clockY - controller.clockH / 2f
            val cw = cp.width.coerceAtLeast(1)
            val ch = cp.height.coerceAtLeast(1)
            val l = (if (rawL.isFinite()) rawL.roundToInt() else (sw - cw) / 2).coerceIn(-cw / 2, sw - cw / 2)
            val t = (if (rawT.isFinite()) rawT.roundToInt() else (sh - ch) / 4).coerceIn(-ch / 2, sh - ch / 2)
            if (force || l != lastClockLeft || t != lastClockTop) {
                cp.x = l; cp.y = t
                lastClockLeft = l; lastClockTop = t
                try { wm.updateViewLayout(cv, cp) } catch (_: Exception) {}
            }
        }
        val mp = mikuParams; val mv = mikuView
        if (mikuAdded && mp != null && mv != null) {
            val rawL = controller.mx - controller.mikuWin / 2f
            val rawT = controller.my + controller.windowBob() - controller.mikuWin / 2f
            val mw = controller.mikuWin.coerceAtLeast(1)
            // at least half of her stays on screen, except while she plays hide and seek
            val keep = if (controller.isHidingInGame()) -mw / 4 else mw / 2
            val l = (if (rawL.isFinite()) rawL.roundToInt() else (sw - mw) / 2).coerceIn(keep - mw, sw - keep)
            val t = (if (rawT.isFinite()) rawT.roundToInt() else (sh - mw) / 2).coerceIn(keep - mw, sh - keep)
            mv.windowLeft = l.toFloat(); mv.windowTop = t.toFloat()
            if (force || l != lastMikuLeft || t != lastMikuTop) {
                mp.x = l; mp.y = t
                lastMikuLeft = l; lastMikuTop = t
                try { wm.updateViewLayout(mv, mp) } catch (_: Exception) {}
            }
        }
        syncTouchWindow()
        syncFunWindows(mikuCurrentlyVisible)
        syncEffectsWindow(mikuCurrentlyVisible)
    }

    private fun applyMikuSize() {
        controller.setSize(Prefs.mikuSize(prefs, isPhone))
        resizeMikuWindow()
    }

    private fun resizeMikuWindow() {
        val mp = mikuParams
        val mv = mikuView
        if (mp != null && mv != null && mikuAdded) {
            mp.width = controller.mikuWin
            mp.height = controller.mikuWin
            try { wm.updateViewLayout(mv, mp) } catch (_: Exception) {}
        }
        syncWindowPositions(true)
        mv?.invalidate()
    }

    private fun saveClockPosition() {
        if (!::prefs.isInitialized || !::controller.isInitialized) return
        prefs.edit().putFloat(Prefs.KEY_CLOCK_X, controller.clockX).putFloat(Prefs.KEY_CLOCK_Y, controller.clockY).apply()
    }

    // ---------------------------------------------------------------- visibility

    private fun isDisplayFullyOn(): Boolean {
        val d = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        if (d == null) return power.isInteractive
        return d.state == Display.STATE_ON ||
            (Build.VERSION.SDK_INT >= 28 && d.state == Display.STATE_ON_SUSPEND && power.isInteractive)
    }

    private fun isUserInteracting(): Boolean {
        val active = (mikuView?.isTouching == true) ||
            (clockView?.isTouching == true) ||
            (leekView?.isTouching == true) ||
            (::controller.isInitialized && controller.isUserInteracting())
        if (active) {
            wasInteracting = true
        } else if (wasInteracting) {
            wasInteracting = false
            lastInteractionEndMs = SystemClock.uptimeMillis()
        }
        return active
    }

    private fun inInteractionGrace(): Boolean =
        isUserInteracting() || (SystemClock.uptimeMillis() - lastInteractionEndMs < 450L)

    private fun cancelActiveInteractions() {
        mikuView?.cancelTouch()
        clockView?.cancelTouch()
        leekView?.cancelTouch()
        if (::controller.isInitialized) controller.cancelActiveInteractions()
        wasInteracting = false
    }

    private fun ensureWindowsAttached() {
        if (!active) return
        // v0.7.0: a view is attached one frame after addView(); don't rebuild fresh windows meanwhile
        val settled = SystemClock.uptimeMillis() - windowsAddedMs > 1500L
        val mikuMissing = !mikuAdded || mikuView == null || (settled && mikuView?.isAttachedToWindow == false)
        val clockMissing = !clockAdded || clockView == null || (settled && clockView?.isAttachedToWindow == false)
        if (mikuMissing || clockMissing) {
            Log.w(TAG, "Re-attaching overlay windows (mikuMissing=$mikuMissing, clockMissing=$clockMissing)")
            removeWindows()
            createWindows()
        }
    }

    private fun applyVisibility(forceRestore: Boolean = false) {
        if (!active) return
        val mode = Prefs.visibilityMode(prefs, isPhone)
        val showClockPref = Prefs.showClock(prefs)
        val displayOn = isDisplayFullyOn()
        val awake = (screenOn || displayOn) && (power.isInteractive || displayOn)
        val mikuVisible = when (mode) {
            Prefs.VIS_EVERYWHERE -> awake
            Prefs.VIS_WATCHFACE_MENUS -> awake && onWatchFace
            else -> awake && onWatchFace && onPureWatchFace
        }
        val clockVisible = when (mode) {
            Prefs.VIS_WATCHFACE_MENUS -> awake && onWatchFace && showClockPref
            else -> awake && onWatchFace && onPureWatchFace && showClockPref
        }
        val wasVisible = mikuCurrentlyVisible

        if (mikuVisible || clockVisible) {
            ensureWindowsAttached()
        }

        if (!mikuVisible && wasVisible) {
            cancelActiveInteractions()
        }

        clockView?.visibility = if (clockVisible) View.VISIBLE else View.GONE
        mikuView?.visibility = if (mikuVisible) View.VISIBLE else View.GONE
        // Make hidden windows untouchable as well
        setTouchable(clockParams, clockView, clockAdded && clockVisible)

        mikuCurrentlyVisible = mikuVisible
        setTouchable(mikuParams, mikuView, mikuAdded && mikuVisible && !controller.splitTouch)
        syncTouchWindow()
        if (clockVisible && !clockCurrentlyVisible) { lastClockKey = ""; lastClockSecond = 0L }
        clockCurrentlyVisible = clockVisible

        if ((mikuVisible && (!wasVisible || forceRestore)) || (clockVisible && forceRestore)) {
            syncWindowPositions(true)
            mikuView?.requestLayout()
            mikuView?.invalidate()
            clockView?.requestLayout()
            clockView?.invalidate()
        }

        if (mikuVisible || clockVisible) {
            cancelHiddenRecovery()
            startLoop()
        } else {
            stopLoop()
            if (awake && mode != Prefs.VIS_EVERYWHERE) {
                // a fresh hide starts the quick re-checks; otherwise let the running back-off continue
                if (wasVisible || hiddenAttempt < 0) scheduleHiddenRecovery(0)
            } else {
                cancelHiddenRecovery()
            }
        }
        if (!mikuVisible) {
            setShown(leekView, false); leekShown = false
            setTouchable(leekParams, leekView, false)
            setShown(bubbleView, false); bubbleShown = false
        }
        syncEffectsWindow(mikuVisible)
        updateAccelRegistration()
        updateStepRegistration()
        if (mikuVisible && pendingStepMilestone > 0 && ::controller.isInitialized) {
            val m = pendingStepMilestone
            pendingStepMilestone = -1
            controller.onStepMilestone(m)
        }
    }

    // ---------------------------------------------------------------- accelerometer (v0.2)

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            val ax = event.values[0]
            val ay = event.values[1]
            val az = event.values[2]
            // Android reports +g on the axis pointing up. Screen x grows right, screen y grows down,
            // so the downhill direction on screen is (-ax, +ay).
            controller.tiltX = -ax
            controller.tiltY = ay
            val mag = sqrt(ax * ax + ay * ay + az * az)
            // v0.5.0: detect distinct shake peaks; two strong peaks within ~1.4 s = double-shake (concert),
            // a single peak = the classic bonk (fired after the double-shake window closes).
            val dev = abs(mag - SensorManager.GRAVITY_EARTH)
            val now = SystemClock.uptimeMillis()
            if (!shakePeakActive && dev > 9.5f) {
                shakePeakActive = true
                onShakePeak(now)
            } else if (shakePeakActive && dev < 5f) {
                shakePeakActive = false
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun onShakePeak(now: Long) {
        if (now - lastShakePeakMs < 220L) return // same shake oscillation
        lastShakePeakMs = now
        if (firstShakePeakMs != 0L && now - firstShakePeakMs <= 1400L && now - firstShakePeakMs >= 220L) {
            // second peak: concert
            firstShakePeakMs = 0L
            handler.removeCallbacks(singleShakeRunnable)
            lastShakeMs = now
            controller.onDoubleShake()
            requestFrame()
            return
        }
        if (now - lastShakeMs < 1400L && firstShakePeakMs == 0L) return // cooldown after a bonk / concert
        firstShakePeakMs = now
        handler.removeCallbacks(singleShakeRunnable)
        handler.postDelayed(singleShakeRunnable, 1400L)
    }

    // ---------------------------------------------------------------- v0.5.0 step counter

    private val stepListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_STEP_COUNTER) return
            try { handleSteps(event.values[0]) } catch (e: Exception) { Log.w(TAG, "step handling failed", e) }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun todayKey(): String {
        val c = java.util.Calendar.getInstance()
        return String.format(java.util.Locale.US, "%04d-%02d-%02d",
            c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
    }

    private fun handleSteps(raw: Float) {
        if (!active) return
        val reached = steps.onReading(raw, todayKey())
        if (reached > 0 || steps.needsSave()) saveSteps()
        if (reached == 0) return
        if (mikuCurrentlyVisible && screenOn) {
            controller.onStepMilestone(reached)
            requestFrame()
        } else {
            pendingStepMilestone = reached
        }
    }

    private fun saveSteps() {
        if (!::prefs.isInitialized || steps.day == null) return
        prefs.edit()
            .putString(Prefs.KEY_STEP_DAY, steps.day)
            .putFloat(Prefs.KEY_STEP_BASELINE, steps.baseline)
            .putFloat(Prefs.KEY_STEP_LAST_RAW, steps.lastRaw)
            .putInt(Prefs.KEY_STEP_COUNT, steps.count)
            .putInt(Prefs.KEY_STEP_LAST_MILESTONE, steps.milestone)
            .apply()
        steps.markSaved()
    }

    private fun hasActivityPermission(): Boolean = try {
        checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) { false }

    private fun updateStepRegistration() {
        if (!active || !::prefs.isInitialized) return
        val want = Prefs.stepBuddy(prefs) && stepSensor != null && hasActivityPermission()
        if (want && !stepRegistered) {
            stepRegistered = try {
                // v0.7.0: let the sensor hub collect steps for a few seconds instead of waking us for each one
                sensors?.registerListener(stepListener, stepSensor, SensorManager.SENSOR_DELAY_NORMAL, STEP_BATCH_US) ?: false
            } catch (e: Exception) { Log.w(TAG, "step sensor unavailable", e); false }
        } else if (!want && stepRegistered) {
            unregisterSteps()
        }
    }

    private fun unregisterSteps() {
        if (stepRegistered) {
            try { sensors?.unregisterListener(stepListener) } catch (_: Exception) {}
            stepRegistered = false
        }
    }

    private fun updateAccelRegistration() {
        if (!active) return
        val want = screenOn && power.isInteractive && mikuCurrentlyVisible && Prefs.accelEnabled(prefs) && accelerometer != null
        if (want && !sensorRegistered) {
            sensorRegistered = sensors?.registerListener(sensorListener, accelerometer, SensorManager.SENSOR_DELAY_UI) ?: false
        } else if (!want && sensorRegistered) {
            unregisterAccel()
        }
        if (!want) { controller.tiltX = 0f; controller.tiltY = 0f }
    }

    private fun unregisterAccel() {
        if (sensorRegistered) {
            try { sensors?.unregisterListener(sensorListener) } catch (_: Exception) {}
            sensorRegistered = false
        }
        if (::controller.isInitialized) { controller.tiltX = 0f; controller.tiltY = 0f }
    }

    // ---------------------------------------------------------------- battery (v0.2)

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null || intent.action != Intent.ACTION_BATTERY_CHANGED) return
            handleBattery(intent)
        }
    }

    private fun handleBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL || plugged != 0
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else 100
        controller.onBattery(pct, charging)
    }

    private fun registerBatteryReceiver() {
        val f = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(batteryReceiver, f, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(batteryReceiver, f)
        }
        batteryRegistered = true
        sticky?.let { handleBattery(it) }
    }

    private fun setTouchable(p: WindowManager.LayoutParams?, v: View?, touchable: Boolean) {
        if (p == null || v == null) return
        val nf = if (touchable) p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (nf != p.flags) {
            p.flags = nf
            try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
        }
    }

    // ---------------------------------------------------------------- foreground detection

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !active) return
        // Self-heal if a wake broadcast/display transition was missed while the watch is interactive.
        if (!screenOn && isDisplayFullyOn() && power.isInteractive) {
            handleScreenWake()
        }
        if (event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            handleNotification(event)
            return
        }
        val eventPkg = event.packageName?.toString() ?: ""
        val type = event.eventType

        // Never let our own overlay windows (drag/pat/bubble/leek layout updates) trigger a hide check.
        if (eventPkg == packageName && type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }

        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            type == AccessibilityEvent.TYPE_VIEW_SCROLLED ||
            type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            // While the user is actively dragging/patting/interacting with Miku, moving overlay windows
            // generates TYPE_WINDOWS_CHANGED constantly — never hide Miku mid-interaction.
            if (inInteractionGrace() && mikuCurrentlyVisible) return
            if (screenOn) {
                if (onWatchFace) {
                    schedulePureWatchFaceCheck(force = (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED))
                } else if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                    // Recover if a transient non-watchface window disappeared without a new STATE_CHANGED
                    refreshForegroundFromActiveWindow(onWake = false)
                    applyVisibility()
                }
            }
            return
        }
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = eventPkg.ifEmpty { return }
        val cls = event.className?.toString() ?: ""
        if (isTransient(pkg, cls)) return

        val face = isWatchFace(pkg, cls)
        lastKnownHome = face
        lastForegroundPackage = pkg
        prefs.edit().putString(Prefs.KEY_LAST_FOREGROUND, pkg).apply()
        val pureNow = if (face) detectPureWatchFace() else false
        if (face != onWatchFace || pureNow != onPureWatchFace) {
            onWatchFace = face
            onPureWatchFace = pureNow
            applyVisibility()
        }
    }

    private var purePending = false
    private val pureCheckRunnable = Runnable {
        purePending = false
        if (active && screenOn && onWatchFace) schedulePureWatchFaceCheck(force = true)
    }

    private fun schedulePureWatchFaceCheck(force: Boolean = false) {
        if (inInteractionGrace() && mikuCurrentlyVisible) return
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastPureCheckMs < 90L) {
            // v0.7.0: the last event of a burst used to be dropped, leaving a stale answer
            if (!purePending) { purePending = true; handler.postDelayed(pureCheckRunnable, 100L) }
            return
        }
        if (purePending) { purePending = false; handler.removeCallbacks(pureCheckRunnable) }
        lastPureCheckMs = now
        val pure = detectPureWatchFace()
        if (pure != onPureWatchFace) {
            onPureWatchFace = pure
            applyVisibility()
        }
    }

    /**
     * Samsung One UI Watch hosts the watch face, swipe-right notifications, swipe-left tiles,
     * swipe-up app drawer, and swipe-down quick settings inside the same SysUiActivity package.
     * Inspect active windows and the live accessibility node tree to hide Miku on menus/panels.
     */
    private fun detectPureWatchFace(assumePureOnNullRoot: Boolean = false): Boolean {
        try {
            val winList = windows
            if (winList != null) {
                for (w in winList) {
                    val title = w.title?.toString()?.lowercase() ?: ""
                    if (title.contains("mikuwatch")) continue
                    if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM) {
                        if (title.contains("statusbarsubpanel") || title.contains("notification") ||
                            title.contains("quicksetting") || title.contains("shade")
                        ) {
                            val r = Rect()
                            w.getBoundsInScreen(r)
                            if (r.height() > 80 && r.bottom > 40) return false
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        val root = try { rootInActiveWindow } catch (_: Exception) { null }
            ?: return if (assumePureOnNullRoot) true else onPureWatchFace
        val rootPkg = root.packageName?.toString() ?: ""
        if (rootPkg.isNotEmpty() && rootPkg != packageName && !isWatchFace(rootPkg, "")) {
            return false
        }
        if (isPhone) {
            // v0.6.0: phone launchers legitimately contain RecyclerView / GridView / folders,
            // so the home screen counts as "pure" unless a notification shade / panel is open (checked above).
            return true
        }

        val sw = controller.screenW.toInt().coerceAtLeast(320)
        val sh = controller.screenH.toInt().coerceAtLeast(320)
        val nodeRect = Rect()
        val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        stack.addLast(root to 0)
        var visited = 0
        while (stack.isNotEmpty() && visited < 140) {
            val (node, depth) = stack.removeLast()
            visited++
            if (node.isVisibleToUser) {
                node.getBoundsInScreen(nodeRect)
                val onScreen = nodeRect.width() > 4 && nodeRect.height() > 4 &&
                    nodeRect.right > 8 && nodeRect.left < sw - 8 &&
                    nodeRect.bottom > 8 && nodeRect.top < sh - 8
                if (onScreen) {
                    val cls = node.className?.toString()?.lowercase() ?: ""
                    val id = node.viewIdResourceName?.lowercase() ?: ""
                    if (cls.contains("recyclerview") || cls.contains("listview") ||
                        cls.contains("gridview") || cls.contains("scrollview") ||
                        cls.contains("switch") || cls.contains("seekbar") ||
                        cls.contains("edittext") || cls.contains("checkbox")
                    ) {
                        return false
                    }
                    if (id.contains("notif") || id.contains("tile") || id.contains("carousel") ||
                        id.contains("quick") || id.contains("qs_") || id.contains("shade") ||
                        id.contains("panel") || id.contains("drawer") || id.contains("app_tray") ||
                        id.contains("all_apps") || id.contains("applist") || id.contains("clear_all") ||
                        id.contains("stream") || id.contains("media_control") || id.contains("settings") ||
                        id.contains("picker") || id.contains("add_tile") || id.contains("launcher_grid")
                    ) {
                        return false
                    }
                }
            }
            if (depth < 10) {
                val n = node.childCount
                for (i in 0 until n) {
                    val ch = node.getChild(i) ?: continue
                    stack.addLast(ch to (depth + 1))
                }
            }
        }
        return true
    }

    private fun handleNotification(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        if (!Prefs.notificationReaction(prefs)) return
        if (!isRealNotification(event)) return
        if (!mikuCurrentlyVisible || !screenOn || !power.isInteractive) return
        val now = SystemClock.uptimeMillis()
        if (now - lastNotificationReactionMs < 3000L) return
        lastNotificationReactionMs = now
        controller.onNotification()
        requestFrame()
    }

    /**
     * v0.7.0: the same event type is also sent for toasts, and again and again for progress bars,
     * media players and group headers. Miku only jumps for something new.
     */
    private fun isRealNotification(event: AccessibilityEvent): Boolean {
        if (event.className?.toString()?.contains("Toast") == true) return false
        val n = event.parcelableData as? Notification ?: return true
        val skip = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY
        return n.flags and skip == 0 &&
            n.category != Notification.CATEGORY_TRANSPORT && n.category != Notification.CATEGORY_PROGRESS
    }

    private fun isTransient(pkg: String, cls: String): Boolean {
        if (pkg == packageName) {
            // our settings activity is a real screen; our own overlay windows are transient
            return !cls.contains("MainActivity")
        }
        if (pkg in TRANSIENT_PACKAGES) return true
        if (pkg.contains("inputmethod")) return true
        if (cls.contains("Toast")) return true
        val lc = cls.lowercase()
        if (lc.contains("aod") || lc.contains("ambient") || lc.contains("doze") ||
            lc.contains("dream") || lc.contains("keyguard")
        ) return true
        return false
    }

    private fun isWatchFace(pkg: String, cls: String): Boolean {
        val c = cls.lowercase()
        val p = pkg.lowercase()
        // Notification shade / quick settings / tiles / recents are NOT the watch face
        val shadeLike = c.contains("notification") || c.contains("quicksetting") || c.contains("shade") ||
            c.contains("tile") || c.contains("recent")
        if (shadeLike) return false
        if (pkg == packageName) return false
        if (isPhone && pkg == "com.android.systemui") return false
        if (homePackage != null && pkg == homePackage) return true
        if (pkg in KNOWN_HOME_PACKAGES) return true
        if (p.contains("watchface")) return true
        if (pkg == "com.android.systemui" &&
            (c.contains("watchface") || c.contains("home") || c.contains("launcher") || c.contains("clock"))
        ) return true
        return false
    }

    // ---------------------------------------------------------------- screen on/off & AOD wake

    private fun cancelWakeResyncs() {
        handler.removeCallbacks(postWakeResync1)
        handler.removeCallbacks(postWakeResync2)
        handler.removeCallbacks(postWakeResync3)
    }

    private fun scheduleWakeResyncs() {
        cancelWakeResyncs()
        handler.postDelayed(postWakeResync1, 150L)
        handler.postDelayed(postWakeResync2, 450L)
        handler.postDelayed(postWakeResync3, 1000L)
    }

    /** Index into HIDDEN_RECHECK_MS of the pending re-check, -1 when none is pending. */
    private var hiddenAttempt = -1

    private fun cancelHiddenRecovery() {
        hiddenAttempt = -1
        handler.removeCallbacks(hiddenRecovery)
    }

    /**
     * v0.7.0: these re-checks used to restart themselves every 350 ms for as long as another app was
     * open. They now back off and stay at one cheap check every 5 s.
     */
    private fun scheduleHiddenRecovery(attempt: Int) {
        handler.removeCallbacks(hiddenRecovery)
        hiddenAttempt = attempt.coerceIn(0, HIDDEN_RECHECK_MS.size - 1)
        handler.postDelayed(hiddenRecovery, HIDDEN_RECHECK_MS[hiddenAttempt])
    }

    private val hiddenRecovery = Runnable {
        val attempt = hiddenAttempt
        if (active && attempt >= 0 && !mikuCurrentlyVisible && (screenOn || isDisplayFullyOn())) {
            refreshForegroundFromActiveWindow(onWake = false)
            applyVisibility(forceRestore = true)
            if (hiddenAttempt >= 0) scheduleHiddenRecovery(attempt + 1)
        } else {
            hiddenAttempt = -1
        }
    }

    private fun handleScreenOffOrAmbient() {
        screenOn = false
        mikuCurrentlyVisible = false
        clockCurrentlyVisible = false
        cancelWakeResyncs()
        cancelHiddenRecovery()
        cancelActiveInteractions()
        controller.stopGame() // a game nobody can see is over
        unregisterAccel()
        handler.removeCallbacks(singleShakeRunnable)
        firstShakePeakMs = 0L
        stopLoop()
        clockView?.visibility = View.GONE
        mikuView?.visibility = View.GONE
        setShown(leekView, false); leekShown = false
        setTouchable(leekParams, leekView, false)
        setShown(bubbleView, false); bubbleShown = false
        setShown(effectsView, false); effectsShown = false
        setTouchable(clockParams, clockView, false)
        setTouchable(mikuParams, mikuView, false)
        setShown(touchView, false)
        setTouchable(touchParams, touchView, false)
        saveClockPosition()
    }

    private fun handleScreenWake() {
        screenOn = true
        checkMorningGreeting()
        // v0.5.4: brief contextual greeting wave when the screen wakes / wrist is raised
        if (::controller.isInitialized) controller.onScreenWake()
        refreshForegroundFromActiveWindow(onWake = true)
        applyVisibility(forceRestore = true)
        syncWindowPositions(true)
        mikuView?.invalidate()
        clockView?.invalidate()
        // Wear OS AOD -> active transition can finish compositing & updating the accessibility tree
        // 150-1000ms after STATE_ON / ACTION_SCREEN_ON.
        scheduleWakeResyncs()
    }

    private fun runPostWakeResync() {
        if (!active) return
        if (isDisplayFullyOn() || power.isInteractive) {
            screenOn = true
            refreshForegroundFromActiveWindow(onWake = true)
            applyVisibility(forceRestore = true)
            syncWindowPositions(true)
            mikuView?.invalidate()
            clockView?.invalidate()
        }
    }

    private val postWakeResync1 = Runnable { runPostWakeResync() }
    private val postWakeResync2 = Runnable { runPostWakeResync() }
    private val postWakeResync3 = Runnable { runPostWakeResync() }

    private fun findActiveAppPackageFromWindows(): String? {
        try {
            val winList = windows ?: return null
            var fallback: String? = null
            for (w in winList) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val pkg = try { w.root?.packageName?.toString() } catch (_: Exception) { null }
                if (pkg.isNullOrEmpty() || pkg == packageName || isTransient(pkg, "")) continue
                if (w.isActive || w.isFocused) return pkg
                if (fallback == null) fallback = pkg
            }
            return fallback
        } catch (_: Exception) {
            return null
        }
    }

    private fun refreshForegroundFromActiveWindow(onWake: Boolean = false) {
        if (MainActivity.inForeground) {
            // our own settings screen is a real screen, not a gap in the watch face
            onWatchFace = false
            onPureWatchFace = false
            lastKnownHome = false
            return
        }
        try {
            var pkg = rootInActiveWindow?.packageName?.toString()
            if (pkg.isNullOrEmpty() || pkg == packageName || isTransient(pkg, "")) {
                pkg = findActiveAppPackageFromWindows()
            }
            if (!pkg.isNullOrEmpty()) {
                if (isWatchFace(pkg, "")) {
                    onWatchFace = true
                    lastKnownHome = true
                    onPureWatchFace = detectPureWatchFace(assumePureOnNullRoot = onWake)
                } else {
                    onWatchFace = false
                    lastKnownHome = false
                    onPureWatchFace = false
                }
            } else if (onWake && lastKnownHome) {
                // During Wear OS AOD -> Active wake, rootInActiveWindow can be temporarily null.
                // Do not leave Miku stuck hidden when we were on the watch face.
                onWatchFace = true
                onPureWatchFace = detectPureWatchFace(assumePureOnNullRoot = true)
            }
        } catch (_: Exception) {}
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY || !active) return
            val state = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.state ?: return
            val prevState = lastDisplayState
            lastDisplayState = state
            when (state) {
                Display.STATE_ON -> {
                    // Ignore repeated STATE_ON callbacks from LTPO refresh-rate / brightness changes
                    // when we are already awake and visible.
                    if (prevState != Display.STATE_ON || !screenOn) {
                        handleScreenWake()
                    } else if (!mikuCurrentlyVisible && hiddenAttempt < 0) {
                        // v0.7.0: brightness / refresh-rate changes inside other apps no longer run a full wake
                        scheduleHiddenRecovery(0)
                    }
                }
                Display.STATE_OFF, Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> {
                    // Guard against a stale transitional DOZE callback firing right after ACTION_SCREEN_ON
                    if (power.isInteractive && state != Display.STATE_OFF) {
                        handler.removeCallbacks(postWakeResync1)
                        handler.postDelayed(postWakeResync1, 180L)
                    } else {
                        handleScreenOffOrAmbient()
                    }
                }
            }
        }
    }

    private fun registerDisplayListener() {
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        lastDisplayState = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.state ?: Display.STATE_UNKNOWN
        displayManager?.registerDisplayListener(displayListener, handler)
        displayListenerRegistered = displayManager != null
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> handleScreenOffOrAmbient()
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> handleScreenWake()
            }
        }
    }

    private fun registerScreenReceiver() {
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(screenReceiver, f)
        }
        screenReceiverRegistered = true
    }

    // ---------------------------------------------------------------- prefs

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key == Prefs.KEY_ENABLED) {
            if (Prefs.mikuEnabled(p)) turnOn(starting = false) else turnOff()
        } else if (active) {
            onSettingChanged(p, key)
        }
    }

    private fun onSettingChanged(p: SharedPreferences, key: String?) {
        if (key != null && key.startsWith(Cosmetics.KEY_PREFIX)) {
            wardrobe.outfit = Cosmetics.outfit(p)
            syncWindowPositions()
            mikuView?.invalidate()
            requestFrame()
            return
        }
        when (key) {
            Prefs.KEY_STYLE -> loadSprites(Prefs.style(p))
            Prefs.KEY_CLOCK_DESIGN, Prefs.KEY_CLOCK_FONT, Prefs.KEY_CLOCK_ACCENT -> {
                clockView?.reloadAppearance()
                clockView?.invalidate()
            }
            Prefs.KEY_MIKU_SIZE -> applyMikuSize()
            Prefs.KEY_ACCEL -> {
                controller.accelEnabled = Prefs.accelEnabled(p)
                updateAccelRegistration()
            }
            Prefs.KEY_SHOW_EVERYWHERE, Prefs.KEY_VISIBILITY_MODE -> {
                if (onWatchFace) onPureWatchFace = detectPureWatchFace()
                applyVisibility()
            }
            Prefs.KEY_SHOW_CLOCK -> {
                controller.onClockVisibilityChanged(Prefs.showClock(p))
                applyVisibility()
            }
            Prefs.KEY_CMD_STEAL -> {
                controller.triggerSteal()
                requestFrame()
            }
            Prefs.KEY_CMD_RESET -> {
                controller.resetPositions()
                requestFrame()
            }
            Prefs.KEY_CLOCK_SIZE -> applyClockSize()
            Prefs.KEY_MUSIC_REACTION -> {
                controller.onMusicReactionSettingChanged(Prefs.musicReaction(p))
                MikuNotificationListenerService.sync(this)
            }
            Prefs.KEY_OPACITY -> applyOpacity()
            Prefs.KEY_SPEECH_BUBBLES -> {
                val enabled = Prefs.speechBubbles(p)
                controller.speechEnabled = enabled
                if (!enabled) {
                    // v0.4.1: hide the bubble that is on screen right now, not only future ones
                    controller.clearSpeech()
                    setShown(bubbleView, false)
                    bubbleShown = false
                    lastBubbleText = ""
                }
                syncFunWindows(mikuCurrentlyVisible)
                if (!enabled) {
                    setShown(bubbleView, false)
                    bubbleShown = false
                }
            }
            Prefs.KEY_CMD_DANCE -> {
                controller.triggerDance()
                requestFrame()
            }
            Prefs.KEY_CMD_LEEK -> {
                controller.throwLeek()
                requestFrame()
            }
            // v0.5.0
            Prefs.KEY_CMD_CONCERT -> {
                controller.toggleConcert()
                requestFrame()
            }
            Prefs.KEY_CMD_FOCUS, Prefs.KEY_FOCUS_END_MS -> {
                controller.setFocusEnd(Prefs.focusEndMs(p))
                scheduleFocusAlarm()
                requestFrame()
            }
            Prefs.KEY_EFFECT_MODE -> {
                controller.effectMode = Prefs.effectMode(p)
                mikuView?.invalidate()
                requestFrame()
            }
            // v0.7.0
            Prefs.KEY_CMD_GAME -> {
                controller.playGame((p.getString(Prefs.KEY_CMD_GAME, "") ?: "").substringBefore(':'))
                requestFrame()
            }
            Prefs.KEY_CMD_FORTUNE -> { controller.tellFortune(); requestFrame() }
            Prefs.KEY_CMD_TRICK -> { controller.showTrick(); requestFrame() }
            Prefs.KEY_TRICKS -> controller.tricksEnabled = Prefs.tricks(p)
            Prefs.KEY_SPECIAL_DAYS -> controller.specialDaysEnabled = Prefs.specialDays(p)
            Prefs.KEY_HOURLY_SHOW -> controller.hourlyShowEnabled = Prefs.hourlyShow(p)
            Prefs.KEY_STEP_BUDDY -> updateStepRegistration()
        }
    }

    private fun applyOpacity() {
        val mp = mikuParams ?: return
        val mv = mikuView ?: return
        mp.alpha = Prefs.opacityAlpha(prefs) * (if (steppedBack) 0.3f else 1f)
        if (mikuAdded) try { wm.updateViewLayout(mv, mp) } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- v0.7.0 focus timer alarm

    /**
     * The animation loop stops with the screen, so the end of a focus session needs its own alarm.
     * Listener alarms are exact without any extra permission and work while this service is alive.
     */
    private val focusAlarm = AlarmManager.OnAlarmListener {
        focusAlarmSet = false
        if (!active || !controller.focusActive && controller.focusEndMs == 0L) return@OnAlarmListener
        val seen = mikuCurrentlyVisible
        controller.checkFocusEnd()
        if (controller.focusEndMs != 0L) { scheduleFocusAlarm(); return@OnAlarmListener } // clock was changed
        if (!seen) vibrateFocusEnd()
    }

    private fun scheduleFocusAlarm() {
        focusAlarmCancel()
        val end = controller.focusEndMs
        if (!active || end <= System.currentTimeMillis()) return
        try {
            alarms?.setExact(AlarmManager.RTC_WAKEUP, end, "MikuWatch:focus", focusAlarm, handler)
            focusAlarmSet = alarms != null
        } catch (e: Exception) {
            Log.w(TAG, "focus alarm not set", e)
        }
    }

    private fun focusAlarmCancel() {
        if (!focusAlarmSet) return
        try { alarms?.cancel(focusAlarm) } catch (_: Exception) {}
        focusAlarmSet = false
    }

    /** Screen is off or another app is open: announce the break with an alarm-class vibration. */
    private fun vibrateFocusEnd() {
        if (!Prefs.haptics(prefs)) return
        try {
            val v = vibratorOrNull() ?: return
            if (!v.hasVibrator()) return
            val effect = VibrationEffect.createWaveform(
                longArrayOf(0L, 180L, 140L, 180L, 140L, 320L), intArrayOf(0, 200, 0, 200, 0, 255), -1
            )
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            }
        } catch (_: Exception) {}
    }

    private fun applyClockSize() {
        controller.setClockSize(Prefs.clockSize(prefs))
        val cp = clockParams
        val cv = clockView
        if (cp != null && cv != null && clockAdded) {
            cp.width = controller.clockW.roundToInt()
            cp.height = controller.clockH.roundToInt()
            try { wm.updateViewLayout(cv, cp) } catch (_: Exception) {}
        }
        cv?.reloadAppearance()
        syncWindowPositions(true)
        cv?.invalidate()
        requestFrame()
    }

    // ---------------------------------------------------------------- v0.4: morning, music, haptics, friendship

    private fun checkMorningGreeting() {
        if (!::controller.isInitialized || !::prefs.isInitialized) return
        try {
            val last = prefs.getInt(Prefs.KEY_LAST_MORNING_DAY, -1)
            val day = controller.onWake(last)
            if (day > 0) prefs.edit().putInt(Prefs.KEY_LAST_MORNING_DAY, day).apply()
        } catch (_: Exception) {}
    }

    private fun pollMusic() {
        val now = SystemClock.uptimeMillis()
        if (now - lastMusicCheckMs < 1500L) return
        lastMusicCheckMs = now
        // v0.5.2: local watch audio OR phone/remote media sessions seen by the notification listener
        val local = try { audio?.isMusicActive ?: false } catch (_: Exception) { false }
        controller.onMusicChanged(local || MediaPlaybackMonitor.isRemoteMediaPlaying)
    }

    /** v0.5.2: immediate reaction when the phone/watch media play state changes. */
    private val mediaPlaybackCallback: (Boolean) -> Unit = { _ ->
        handler.post {
            if (active && ::controller.isInitialized) {
                lastMusicCheckMs = 0L
                pollMusic()
                requestFrame()
            }
        }
    }

    private fun vibratorOrNull(): Vibrator? {
        vibrator?.let { return it }
        vibrator = try {
            if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) { null }
        return vibrator
    }

    override fun onHaptic(kind: Int) {
        if (!::prefs.isInitialized || !Prefs.haptics(prefs)) return
        if (!mikuCurrentlyVisible) return
        try {
            val v = vibratorOrNull() ?: return
            if (!v.hasVibrator()) return
            when (kind) {
                MikuController.HAPTIC_BONK -> v.vibrate(VibrationEffect.createOneShot(25L, 140))
                MikuController.HAPTIC_GRAB -> v.vibrate(VibrationEffect.createOneShot(12L, 80))
                MikuController.HAPTIC_TICK -> v.vibrate(VibrationEffect.createOneShot(8L, 55))
                MikuController.HAPTIC_LIGHT -> v.vibrate(VibrationEffect.createOneShot(14L, 100))
                MikuController.HAPTIC_HAPPY -> v.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0L, 14L, 45L, 18L), intArrayOf(0, 150, 0, 190), -1)
                )
            }
        } catch (_: Exception) {}
    }

    override fun onFriendship(delta: Int) {
        if (!::prefs.isInitialized) return
        try {
            val xp = Prefs.friendshipXp(prefs) + delta
            prefs.edit().putInt(Prefs.KEY_FRIENDSHIP_XP, xp).apply()
            controller.friendshipXp = xp
        } catch (_: Exception) {}
    }

    override fun onHourlyShow(hourKey: String) {
        if (!::prefs.isInitialized) return
        try { prefs.edit().putString(Prefs.KEY_LAST_HOURLY_SHOW, hourKey).apply() } catch (_: Exception) {}
    }

    override fun gameBest(kind: String): Int = Prefs.gameBest(prefs, kind)

    override fun onGameBest(kind: String, score: Int) {
        try { prefs.edit().putInt(Prefs.KEY_GAME_BEST + kind, score).apply() } catch (_: Exception) {}
    }

    override fun onSpecialDay(dayKey: Int) {
        try { prefs.edit().putInt(Prefs.KEY_LAST_SPECIAL_DAY, dayKey).apply() } catch (_: Exception) {}
    }

    override fun onFocusEnded() {
        if (!::prefs.isInitialized) return
        try {
            if (Prefs.focusEndMs(prefs) != 0L) prefs.edit().putLong(Prefs.KEY_FOCUS_END_MS, 0L).apply()
        } catch (_: Exception) {}
    }

    override fun onMikuTime(hourKey: Long) {
        if (!::prefs.isInitialized) return
        try { prefs.edit().putLong(Prefs.KEY_LAST_39_HOUR, hourKey).apply() } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- animation loop

    private var lastClockSecond = 0L
    private var lastClockKey = ""

    /**
     * v0.7.0: the clock is a software-rendered view with blur shadows. Moving its window is free, so
     * redraw it only when the minute, the 12/24-hour setting or the drag highlight changes.
     */
    private fun refreshClockIfChanged() {
        if (!clockCurrentlyVisible) return
        val second = System.currentTimeMillis() / 1000L
        val dragging = controller.clockDragging
        if (second == lastClockSecond && dragging == lastClockKey.endsWith("d")) return
        lastClockSecond = second
        val key = controller.currentTimeText(android.text.format.DateFormat.is24HourFormat(this)) + if (dragging) "d" else ""
        if (key == lastClockKey) return
        lastClockKey = key
        clockView?.invalidate()
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!loopRunning) return
            try {
                val now = SystemClock.uptimeMillis()
                val dt = if (lastFrameMs == 0L) 0.033f else (now - lastFrameMs) / 1000f
                lastFrameMs = now
                pollMusic()
                // v0.5.0: pick up a permission grant / day change without extra listeners
                if (now - lastStepCheckMs > 5000L) {
                    lastStepCheckMs = now
                    updateStepRegistration()
                    powerSave = power.isPowerSaveMode
                }
                controller.update(dt)
                syncWindowPositions()
                mikuView?.invalidate()
                refreshClockIfChanged()
            } catch (e: Throwable) {
                Log.e(TAG, "Frame update failed", e)
            } finally {
                if (loopRunning) scheduleNext()
            }
        }
    }

    private fun scheduleNext() {
        if (!loopRunning) return
        // the system's battery saver counts as "saver"
        val speed = if (powerSave) Prefs.ANIM_SAVER else Prefs.animSpeed(prefs)
        // a speech bubble or vibration during update() may already have queued a frame; keep one chain only
        handler.removeCallbacks(frameRunnable)
        handler.postDelayed(frameRunnable, controller.frameDelayMs(speed))
    }

    private fun startLoop() {
        if (loopRunning) return
        if (!clockAdded && !mikuAdded) return
        loopRunning = true
        lastFrameMs = 0L
        handler.post(frameRunnable)
    }

    private fun stopLoop() {
        loopRunning = false
        handler.removeCallbacks(frameRunnable)
    }

    override fun requestFrame() {
        if (!active) return
        if (!loopRunning) {
            if (screenOn) applyVisibility()
            return
        }
        handler.removeCallbacks(frameRunnable)
        handler.post(frameRunnable)
    }

    override fun onClockMoved() {
        saveClockPosition()
    }
}
