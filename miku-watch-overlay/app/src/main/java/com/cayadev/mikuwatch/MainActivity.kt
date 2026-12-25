package com.cayadev.mikuwatch

import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/**
 * v0.4.1: round-watch friendly settings screen (English + Turkish).
 * Long radio lists are replaced by selector rows; v0.4.2: tapping a row opens a picker list.
 * Every preference key is unchanged.
 */
class MainActivity : Activity() {

    companion object {
        /** v0.7.0: true while this screen is showing, so the overlay does not mistake it for the watch face. */
        @Volatile var inForeground = false
            private set
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var switchMiku: Switch
    private lateinit var statusPill: View
    private lateinit var statusDot: View
    private lateinit var statusValue: TextView
    private lateinit var btnAccessibility: Button
    private lateinit var enableHint: TextView
    private lateinit var lastForeground: TextView
    private lateinit var friendshipBadge: TextView

    // v0.6.0: universal APK - phone layout only when this is NOT a watch and the screen is not round
    private var phoneLayout = false
    private val isPhoneDevice: Boolean
        get() = !Prefs.isWatchDevice(this)

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.KEY_LAST_FOREGROUND) runOnUiThread { refreshLastForeground() }
        if (key == Prefs.KEY_FRIENDSHIP_XP) runOnUiThread { refreshFriendship() }
        if (key == Prefs.KEY_FOCUS_END_MS || key == Prefs.KEY_FOCUS_MINUTES) runOnUiThread { refreshFocusButton() }
        if (key == Prefs.KEY_ENABLED) runOnUiThread { refreshMikuSwitch(); refreshStatus() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs.get(this)
        phoneLayout = isPhoneDevice && !resources.configuration.isScreenRound
        if (phoneLayout) applyPhoneLayout()

        // Wear OS rotary bezel / crown scrolling
        findViewById<ScrollView>(R.id.settingsScroll).requestFocus()

        statusPill = findViewById(R.id.statusPill)
        statusDot = findViewById(R.id.statusDot)
        statusValue = findViewById(R.id.statusValue)
        btnAccessibility = findViewById(R.id.btnAccessibility)
        enableHint = findViewById(R.id.enableHint)
        lastForeground = findViewById(R.id.lastForeground)
        friendshipBadge = findViewById(R.id.friendshipBadge)

        try {
            val vn = packageManager.getPackageInfo(packageName, 0).versionName
            if (!vn.isNullOrEmpty()) findViewById<TextView>(R.id.versionTag).text = "v$vn"
        } catch (_: Exception) {
        }

        btnAccessibility.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) {
                try {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                } catch (e2: Exception) {
                    Toast.makeText(this, R.string.toast_settings_unavailable, Toast.LENGTH_SHORT).show()
                }
            }
        }

        // ---- v0.7.0 master switch
        MikuSwitch.showWatchLauncherEntry(this)
        switchMiku = findViewById(R.id.switchMiku)
        switchMiku.isChecked = Prefs.mikuEnabled(prefs)
        switchMiku.setOnCheckedChangeListener { _, on -> MikuSwitch.set(this, on) }
        findViewById<TextView>(R.id.hintQuickToggle).setText(
            if (isPhoneDevice) R.string.hint_quick_toggle_phone else R.string.hint_quick_toggle_watch
        )

        // ---- Quick actions
        findViewById<View>(R.id.btnLeek).setOnClickListener { sendCommand(it, Prefs.KEY_CMD_LEEK) }
        findViewById<View>(R.id.btnDance).setOnClickListener { sendCommand(it, Prefs.KEY_CMD_DANCE) }
        findViewById<View>(R.id.btnSteal).setOnClickListener { sendCommand(it, Prefs.KEY_CMD_STEAL) }
        findViewById<View>(R.id.btnReset).setOnClickListener { sendCommand(it, Prefs.KEY_CMD_RESET) }
        // v0.5.0
        findViewById<View>(R.id.btnConcert).setOnClickListener { sendCommand(it, Prefs.KEY_CMD_CONCERT) }
        findViewById<View>(R.id.btnFocus).setOnClickListener { toggleFocus(it) }
        // v0.7.0
        findViewById<View>(R.id.btnGames).setOnClickListener { chooseGame(it) }
        findViewById<View>(R.id.btnFortune).setOnClickListener { sendCommand(it, Prefs.KEY_CMD_FORTUNE) }
        findViewById<View>(R.id.btnTrick).setOnClickListener { sendCommand(it, Prefs.KEY_CMD_TRICK) }

        // ---- Section 1: Miku
        bindPicker(
            R.id.rowStyle, R.id.valueStyle,
            R.string.label_style_short,
            listOf(Prefs.STYLE_SHIMEJI, Prefs.STYLE_CLASSIC),
            { Prefs.style(prefs) },
            { prefs.edit().putString(Prefs.KEY_STYLE, it).apply() }
        ) { v -> getString(if (v == Prefs.STYLE_CLASSIC) R.string.style_classic_short else R.string.style_shimeji_short) }

        bindPicker(
            R.id.rowSize, R.id.valueSize,
            R.string.label_size_short,
            listOf(Prefs.SIZE_SMALL, Prefs.SIZE_MEDIUM, Prefs.SIZE_LARGE, Prefs.SIZE_GIANT),
            { Prefs.mikuSize(prefs) },
            { prefs.edit().putString(Prefs.KEY_MIKU_SIZE, it).apply() }
        ) { v ->
            getString(
                when (v) {
                    Prefs.SIZE_SMALL -> R.string.size_small
                    Prefs.SIZE_LARGE -> R.string.size_large
                    Prefs.SIZE_GIANT -> R.string.size_giant
                    else -> R.string.size_medium
                }
            )
        }

        bindPicker(
            R.id.rowVisibility, R.id.valueVisibility,
            R.string.label_visibility,
            listOf(Prefs.VIS_STRICT_WATCHFACE, Prefs.VIS_WATCHFACE_MENUS, Prefs.VIS_EVERYWHERE),
            { Prefs.visibilityMode(prefs, isPhoneDevice) },
            { mode ->
                prefs.edit()
                    .putString(Prefs.KEY_VISIBILITY_MODE, mode)
                    .putBoolean(Prefs.KEY_SHOW_EVERYWHERE, mode == Prefs.VIS_EVERYWHERE)
                    .apply()
            }
        ) { v ->
            getString(
                when (v) {
                    Prefs.VIS_EVERYWHERE -> R.string.visibility_everywhere_short
                    Prefs.VIS_WATCHFACE_MENUS -> if (isPhoneDevice) R.string.visibility_menus_short_phone else R.string.visibility_menus_short
                    else -> if (isPhoneDevice) R.string.visibility_strict_short_phone else R.string.visibility_strict_short
                }
            )
        }

        bindPicker(
            R.id.rowEffects, R.id.valueEffects,
            R.string.label_effects,
            Prefs.EFFECT_MODES,
            { Prefs.effectMode(prefs) },
            { prefs.edit().putString(Prefs.KEY_EFFECT_MODE, it).apply() }
        ) { v ->
            getString(
                when (v) {
                    Prefs.EFFECT_OFF -> R.string.effect_off
                    Prefs.EFFECT_SAKURA -> R.string.effect_sakura
                    Prefs.EFFECT_STARS -> R.string.effect_stars
                    Prefs.EFFECT_SNOW -> R.string.effect_snow
                    Prefs.EFFECT_CROWN -> R.string.effect_crown
                    Prefs.EFFECT_HEADPHONES -> R.string.effect_headphones
                    else -> R.string.effect_auto
                }
            )
        }

        // v0.7.0
        bindPicker(
            R.id.rowOpacity, R.id.valueOpacity,
            R.string.label_opacity,
            Prefs.OPACITIES,
            { Prefs.opacity(prefs) },
            { prefs.edit().putString(Prefs.KEY_OPACITY, it).apply() }
        ) { v -> getString(R.string.value_percent, v.toInt()) }

        bindPicker(
            R.id.rowAnimSpeed, R.id.valueAnimSpeed,
            R.string.label_anim_speed,
            Prefs.ANIM_SPEEDS,
            { Prefs.animSpeed(prefs) },
            { prefs.edit().putString(Prefs.KEY_ANIM_SPEED, it).apply() }
        ) { v ->
            getString(
                when (v) {
                    Prefs.ANIM_BALANCED -> R.string.anim_balanced
                    Prefs.ANIM_SAVER -> R.string.anim_saver
                    else -> R.string.anim_smooth
                }
            )
        }

        // ---- Section 2: Floating clock
        bindSwitch(R.id.switchClock, Prefs.showClock(prefs), Prefs.KEY_SHOW_CLOCK)

        bindPicker(
            R.id.rowDesign, R.id.valueDesign,
            R.string.label_design_short,
            Prefs.CLOCK_DESIGNS,
            { Prefs.clockDesign(prefs) },
            { prefs.edit().putString(Prefs.KEY_CLOCK_DESIGN, it).apply() }
        ) { v ->
            getString(
                when (v) {
                    Prefs.DESIGN_NEON_GLOW -> R.string.design_neon_glow
                    Prefs.DESIGN_MIKU_RIBBON -> R.string.design_miku_ribbon
                    Prefs.DESIGN_RETRO_LCD -> R.string.design_retro_lcd
                    Prefs.DESIGN_MINIMAL -> R.string.design_minimal
                    Prefs.DESIGN_KAWAII_BUBBLE -> R.string.design_kawaii_bubble
                    else -> R.string.design_cyber_pill
                }
            )
        }

        val fontValue = findViewById<TextView>(R.id.valueFont)
        bindPicker(
            R.id.rowFont, R.id.valueFont,
            R.string.label_font_short,
            Prefs.CLOCK_FONTS,
            { Prefs.clockFont(prefs) },
            { prefs.edit().putString(Prefs.KEY_CLOCK_FONT, it).apply() },
            decorate = { v, _ -> fontValue.typeface = clockFontTypeface(v) },
            typeface = { v -> clockFontTypeface(v) }
        ) { v ->
            getString(
                when (v) {
                    Prefs.FONT_SANS_BOLD -> R.string.font_sans_bold
                    Prefs.FONT_MONO -> R.string.font_mono
                    Prefs.FONT_SERIF -> R.string.font_serif
                    Prefs.FONT_PIXEL -> R.string.font_pixel
                    else -> R.string.font_caya
                }
            )
        }

        bindPicker(
            R.id.rowClockSize, R.id.valueClockSize,
            R.string.label_clock_size_short,
            Prefs.CLOCK_SIZES,
            { Prefs.clockSize(prefs) },
            { prefs.edit().putString(Prefs.KEY_CLOCK_SIZE, it).apply() }
        ) { v ->
            getString(
                when (v) {
                    Prefs.CLOCK_SIZE_SMALL -> R.string.size_small
                    Prefs.CLOCK_SIZE_LARGE -> R.string.size_large
                    else -> R.string.size_medium
                }
            )
        }

        val accentDot = findViewById<View>(R.id.accentDot)
        val accentValue = findViewById<TextView>(R.id.valueAccent)
        bindPicker(
            R.id.rowAccent, R.id.valueAccent,
            R.string.label_accent_short,
            Prefs.CLOCK_ACCENTS,
            { Prefs.clockAccent(prefs) },
            { prefs.edit().putString(Prefs.KEY_CLOCK_ACCENT, it).apply() },
            dotColor = { v -> accentColor(v) }
        ) { v ->
            val color = accentColor(v)
            accentValue.setTextColor(color)
            accentDot.backgroundTintList = ColorStateList.valueOf(color)
            getString(
                when (v) {
                    Prefs.ACCENT_PINK -> R.string.accent_pink_short
                    Prefs.ACCENT_GOLD -> R.string.accent_gold_short
                    Prefs.ACCENT_VIOLET -> R.string.accent_violet_short
                    Prefs.ACCENT_ICE -> R.string.accent_ice_short
                    else -> R.string.accent_teal_short
                }
            )
        }

        // ---- Section 3: Fun & reactions (speech bubbles first)
        bindSwitch(R.id.switchSpeech, Prefs.speechBubbles(prefs), Prefs.KEY_SPEECH_BUBBLES)
        bindSwitch(R.id.switchMusic, Prefs.musicReaction(prefs), Prefs.KEY_MUSIC_REACTION)
        bindSwitch(R.id.switchAccel, Prefs.accelEnabled(prefs), Prefs.KEY_ACCEL)
        bindSwitch(R.id.switchNotif, Prefs.notificationReaction(prefs), Prefs.KEY_NOTIF_REACTION)
        bindSwitch(R.id.switchHaptics, Prefs.haptics(prefs), Prefs.KEY_HAPTICS)
        // v0.5.0
        bindSwitch(R.id.switchHourlyShow, Prefs.hourlyShow(prefs), Prefs.KEY_HOURLY_SHOW)
        // v0.7.0
        bindSwitch(R.id.switchTricks, Prefs.tricks(prefs), Prefs.KEY_TRICKS)
        bindSwitch(R.id.switchSpecialDays, Prefs.specialDays(prefs), Prefs.KEY_SPECIAL_DAYS)
        bindPicker(
            R.id.rowFocusLength, R.id.valueFocusLength,
            R.string.label_focus_length,
            Prefs.FOCUS_MINUTES,
            { Prefs.focusMinutes(prefs) },
            { prefs.edit().putString(Prefs.KEY_FOCUS_MINUTES, it).apply() }
        ) { v -> getString(R.string.value_minutes, v.toInt()) }
        val stepSwitch = findViewById<Switch>(R.id.switchStepBuddy)
        stepSwitch.isChecked = Prefs.stepBuddy(prefs)
        stepSwitch.setOnCheckedChangeListener { _, c ->
            prefs.edit().putBoolean(Prefs.KEY_STEP_BUDDY, c).apply()
            if (c) maybeRequestActivityPermission()
        }
    }

    // ---------------------------------------------------------------- v0.5.0

    private val activityPermissionRequest = 5050
    private var askedActivityPermission = false

    private fun hasActivityPermission(): Boolean = try {
        checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) { false }

    /** Asks for ACTIVITY_RECOGNITION once per settings visit when Step Buddy is on and it is missing. */
    private fun maybeRequestActivityPermission() {
        if (hasActivityPermission() || askedActivityPermission) return
        askedActivityPermission = true
        try {
            requestPermissions(arrayOf(android.Manifest.permission.ACTIVITY_RECOGNITION), activityPermissionRequest)
        } catch (_: Exception) {}
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != activityPermissionRequest) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            try {
                Toast.makeText(this, R.string.toast_steps_permission_denied, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {}
        }
        // nudge the service to re-check the permission
        try {
            prefs.edit().putBoolean(Prefs.KEY_STEP_BUDDY, Prefs.stepBuddy(prefs)).apply()
        } catch (_: Exception) {}
    }

    private val focusTicker = object : Runnable {
        override fun run() {
            refreshFocusButton()
            if (Prefs.focusActive(prefs)) focusHandler.postDelayed(this, 1000L)
        }
    }
    private val focusHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun refreshFocusButton() {
        val b = findViewById<TextView>(R.id.txtFocus) ?: return
        if (Prefs.focusActive(prefs)) {
            val rem = ((Prefs.focusEndMs(prefs) - System.currentTimeMillis() + 999L) / 1000L).coerceAtLeast(0L)
            b.text = getString(R.string.qa_focus_stop) + "\n" + String.format(java.util.Locale.US, "%02d:%02d", rem / 60L, rem % 60L)
        } else {
            b.text = getString(R.string.qa_focus, Prefs.focusMinutes(prefs).toInt())
        }
    }

    /** Focus quick action: starts a 25 minute session, or stops the running one. Stays in settings. */
    private fun toggleFocus(button: View) {
        if (!readyForAction()) return
        button.animate().cancel()
        button.scaleX = 0.92f
        button.scaleY = 0.92f
        button.animate().scaleX(1f).scaleY(1f).setDuration(160L).start()
        val now = System.currentTimeMillis()
        val end = if (Prefs.focusActive(prefs, now)) 0L else now + Prefs.focusDurationMs(prefs)
        prefs.edit()
            .putLong(Prefs.KEY_FOCUS_END_MS, end)
            .putLong(Prefs.KEY_CMD_FOCUS, now)
            .apply()
        refreshFocusButton()
        refreshMediaAccessPill()
        focusHandler.removeCallbacks(focusTicker)
        if (end != 0L) focusHandler.postDelayed(focusTicker, 1000L)
    }


    private class PickOption(
        val value: String,
        val label: String,
        val typeface: Typeface? = null,
        val dotColor: Int? = null
    )

    private var pickerDialog: Dialog? = null

    /**
     * v0.4.2: a selector row that opens a picker list with all options instead of cycling on tap.
     * The preference keys and the live row rendering are unchanged.
     */
    private fun bindPicker(
        rowId: Int,
        valueId: Int,
        titleRes: Int,
        options: List<String>,
        current: () -> String,
        save: (String) -> Unit,
        decorate: ((String, TextView) -> Unit)? = null,
        dotColor: ((String) -> Int)? = null,
        typeface: ((String) -> Typeface)? = null,
        label: (String) -> String
    ) {
        val row = findViewById<View>(rowId)
        val value = findViewById<TextView>(valueId)
        fun render() {
            val cur = current()
            value.text = label(cur)
            decorate?.invoke(cur, value)
            row.contentDescription = getString(titleRes) + ": " + label(cur)
        }
        render()
        row.setOnClickListener {
            val items = options.map { v ->
                PickOption(v, label(v), typeface?.invoke(v), dotColor?.invoke(v))
            }
            showPicker(getString(titleRes), items, current()) { chosen ->
                save(chosen)
                render()
                pulse(value)
            }
        }
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).roundToInt()

    /**
     * v0.6.0: Android phone settings layout. Keeps the pure-black look but uses comfortable side
     * padding, a centered content column (max ~460dp) and system bar insets instead of the large
     * round-bezel padding. Watches never call this.
     */
    private fun applyPhoneLayout() {
        try {
            val scroll = findViewById<ScrollView>(R.id.settingsScroll)
            val content = scroll.getChildAt(0) as? LinearLayout ?: return
            val basePad = dp(20f)
            scroll.clipToPadding = false
            scroll.setPadding(basePad, dp(16f), basePad, dp(28f))
            fun relayout() {
                val avail = scroll.width - scroll.paddingLeft - scroll.paddingRight
                val maxW = dp(460f)
                val lp = content.layoutParams as FrameLayout.LayoutParams
                val want = if (avail > maxW) maxW else FrameLayout.LayoutParams.MATCH_PARENT
                if (lp.width != want || lp.gravity != Gravity.CENTER_HORIZONTAL) {
                    lp.width = want
                    lp.gravity = Gravity.CENTER_HORIZONTAL
                    content.layoutParams = lp
                }
            }
            scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> relayout() }
            scroll.post { relayout() }

            // keep content clear of the status bar, navigation bar / gesture pill and display cutout
            window.decorView.setOnApplyWindowInsetsListener { _, insets ->
                var l = 0; var t = 0; var r = 0; var b = 0
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val sys = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
                    )
                    l = sys.left; t = sys.top; r = sys.right; b = sys.bottom
                } else {
                    @Suppress("DEPRECATION")
                    run {
                        l = insets.systemWindowInsetLeft; t = insets.systemWindowInsetTop
                        r = insets.systemWindowInsetRight; b = insets.systemWindowInsetBottom
                    }
                }
                scroll.setPadding(basePad + l, dp(16f) + t, basePad + r, dp(28f) + b)
                insets
            }
            window.decorView.requestApplyInsets()
            if (isPhoneDevice) {
                enableHint.text = getString(R.string.hint_enable_service_phone)
            }
        } catch (_: Throwable) {
        }
    }

    /** Full-screen pure-black, round-watch friendly picker. Back / swipe right cancels. */
    private fun showPicker(title: String, options: List<PickOption>, selected: String, onPick: (String) -> Unit) {
        pickerDialog?.let { try { it.dismiss() } catch (_: Exception) {} }
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)

        // swipe right anywhere (even over the option list) cancels the picker
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop * 3
        var downX = 0f
        var downY = 0f
        val root = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val dx = e.x - downX
                        val dy = e.y - downY
                        if (dx > slop && dx > kotlin.math.abs(dy) * 1.5f) return true
                    }
                }
                return super.onInterceptTouchEvent(e)
            }

            override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
                if (e.actionMasked == android.view.MotionEvent.ACTION_UP) dialog.cancel()
                return true
            }
        }.apply { setBackgroundColor(Color.BLACK) }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // generous padding so nothing is clipped by the round bezel
            if (phoneLayout) setPadding(dp(20f), dp(20f), dp(20f), dp(28f))
            else setPadding(dp(34f), dp(40f), dp(34f), dp(64f))
        }

        column.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12f))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        var selectedView: View? = null
        for (opt in options) {
            val isSel = opt.value == selected
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(if (isSel) R.drawable.bg_picker_option_selected else R.drawable.bg_picker_option)
                setPadding(dp(14f), dp(9f), dp(12f), dp(9f))
                minimumHeight = dp(44f)
                isClickable = true
                isFocusable = true
            }
            if (opt.dotColor != null) {
                item.addView(View(this).apply {
                    setBackgroundResource(R.drawable.bg_color_dot)
                    backgroundTintList = ColorStateList.valueOf(opt.dotColor)
                }, LinearLayout.LayoutParams(dp(14f), dp(14f)).apply { marginEnd = dp(10f) })
            }
            item.addView(TextView(this).apply {
                text = opt.label
                textSize = 14f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(if (isSel) Color.parseColor("#FF39C5BB") else Color.parseColor("#FFE6EBF0"))
                typeface = opt.typeface ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                if (opt.dotColor != null && !isSel) setTextColor(opt.dotColor)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            item.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_check)
                visibility = if (isSel) View.VISIBLE else View.INVISIBLE
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginStart = dp(6f) })

            item.contentDescription = opt.label
            item.setOnClickListener {
                onPick(opt.value)
                dialog.dismiss()
            }
            if (isSel) selectedView = item
            column.addView(item, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4f)
                bottomMargin = dp(4f)
            })
        }

        scroll.addView(column, FrameLayout.LayoutParams(
            if (phoneLayout) minOf(dp(460f), resources.displayMetrics.widthPixels - dp(0f)) else FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL
        ))
        root.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        if (phoneLayout) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val sys = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
                    )
                    column.setPadding(dp(20f) + sys.left, dp(20f) + sys.top, dp(20f) + sys.right, dp(28f) + sys.bottom)
                }
                insets
            }
        }

        dialog.setContentView(root)
        dialog.window?.let { w ->
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        }
        dialog.setCancelable(true)
        dialog.setOnDismissListener { if (pickerDialog === dialog) pickerDialog = null }
        pickerDialog = dialog
        dialog.show()
        scroll.requestFocus() // Wear OS rotary bezel / crown scrolling
        selectedView?.let { sv -> scroll.post { scroll.smoothScrollTo(0, (sv.top - dp(80f)).coerceAtLeast(0)) } }
    }

    private fun accentColor(v: String): Int = Color.parseColor(
        when (v) {
            Prefs.ACCENT_PINK -> "#FFFF6FC1"
            Prefs.ACCENT_GOLD -> "#FFFFD166"
            Prefs.ACCENT_VIOLET -> "#FFB388FF"
            Prefs.ACCENT_ICE -> "#FFFFFFFF"
            else -> "#FF39C5BB"
        }
    )

    private fun bindSwitch(id: Int, checked: Boolean, key: String) {
        val sw = findViewById<Switch>(id)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, c ->
            prefs.edit().putBoolean(key, c).apply()
            if (key == Prefs.KEY_MUSIC_REACTION) refreshMediaAccessPill()
        }
    }

    private fun pulse(v: View) {
        v.animate().cancel()
        v.alpha = 0.35f
        v.animate().alpha(1f).setDuration(220L).start()
    }

    /** Quick actions need the accessibility service and Miku herself to be on. */
    private fun readyForAction(): Boolean {
        val problem = when {
            !MikuSwitch.isServiceEnabled(this) -> R.string.toast_service_off
            !Prefs.mikuEnabled(prefs) -> R.string.toast_switch_on_first
            else -> return true
        }
        Toast.makeText(this, problem, Toast.LENGTH_SHORT).show()
        return false
    }

    /** v0.7.0: list of mini games with the best score of each. */
    private fun chooseGame(button: View) {
        if (!readyForAction()) return
        val names = mapOf(
            MiniGame.RAIN to R.string.game_rain, MiniGame.HIDE to R.string.game_hide,
            MiniGame.HOOP to R.string.game_hoop, MiniGame.BEAT to R.string.game_beat
        )
        val items = MiniGame.KINDS.map { k ->
            val best = Prefs.gameBest(prefs, k)
            val name = getString(names.getValue(k))
            PickOption(k, if (best > 0) name + "\n" + getString(R.string.game_best, best) else name)
        } + PickOption("stop", getString(R.string.game_stop))
        showPicker(getString(R.string.qa_games), items, "") { kind ->
            sendCommand(button, Prefs.KEY_CMD_GAME, kind)
        }
    }

    private fun sendCommand(button: View, key: String, argument: String? = null) {
        if (!readyForAction()) return
        button.animate().cancel()
        button.scaleX = 0.92f
        button.scaleY = 0.92f
        button.animate().scaleX(1f).scaleY(1f).setDuration(160L).start()
        val now = System.currentTimeMillis()
        prefs.edit().apply { if (argument != null) putString(key, "$argument:$now") else putLong(key, now) }.apply()
        button.postDelayed({ if (!isFinishing) finish() }, 140L) // back to the watch face so the action is visible
    }

    /** v0.5.2: offer one-tap Notification access so phone music playback can be detected. */
    private fun refreshMediaAccessPill() {
        val pill = findViewById<TextView>(R.id.btnMediaAccess) ?: return
        val need = Prefs.musicReaction(prefs) && !MediaPlaybackMonitor.isListenerEnabled(this)
        pill.visibility = if (need) View.VISIBLE else View.GONE
        if (need && !pill.hasOnClickListeners()) {
            pill.setOnClickListener {
                try {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: ActivityNotFoundException) {
                    try {
                        startActivity(Intent(Settings.ACTION_SETTINGS))
                    } catch (e2: Exception) {
                        Toast.makeText(this, R.string.toast_media_access_unavailable, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun refreshFriendship() {
        val xp = Prefs.friendshipXp(prefs)
        friendshipBadge.text = getString(R.string.friendship_badge, Prefs.friendshipLevel(xp), xp)
    }

    override fun onResume() {
        super.onResume()
        inForeground = true
        refreshMikuSwitch()
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        refreshStatus()
        refreshLastForeground()
        refreshFriendship()
        refreshFocusButton()
        focusHandler.removeCallbacks(focusTicker)
        if (Prefs.focusActive(prefs)) focusHandler.postDelayed(focusTicker, 1000L)
        if (Prefs.stepBuddy(prefs)) maybeRequestActivityPermission()
    }

    override fun onPause() {
        inForeground = false
        focusHandler.removeCallbacks(focusTicker)
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onPause()
    }

    private fun clockFontTypeface(font: String): Typeface = try {
        when (font) {
            Prefs.FONT_CAYA -> Typeface.createFromAsset(assets, "fonts/caya_font.otf")
            Prefs.FONT_PIXEL -> Typeface.createFromAsset(assets, "fonts/pixelify_sans.ttf")
            Prefs.FONT_MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            Prefs.FONT_SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            else -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    } catch (e: Exception) {
        Typeface.DEFAULT
    }

    private fun refreshMikuSwitch() {
        val on = Prefs.mikuEnabled(prefs)
        if (switchMiku.isChecked != on) switchMiku.isChecked = on
        findViewById<View>(R.id.quickActionsGrid).alpha = if (on) 1f else 0.4f
    }

    private fun refreshStatus() {
        val service = MikuSwitch.isServiceEnabled(this)
        val on = service && Prefs.mikuEnabled(prefs)
        val color = Color.parseColor(if (on) "#FF3FB950" else if (service) "#FFFFC857" else "#FFFF6B6B")
        statusValue.text = getString(
            if (on) R.string.status_active else if (service) R.string.status_miku_off else R.string.status_off
        )
        statusValue.setTextColor(color)
        statusPill.setBackgroundResource(
            if (on) R.drawable.bg_pill_status_on else if (service) R.drawable.bg_pill_status_paused else R.drawable.bg_pill_status_off
        )
        statusDot.backgroundTintList = ColorStateList.valueOf(color)
        btnAccessibility.visibility = if (service) View.GONE else View.VISIBLE
        enableHint.visibility = if (service) View.GONE else View.VISIBLE
    }

    private fun refreshLastForeground() {
        val pkg = prefs.getString(Prefs.KEY_LAST_FOREGROUND, null)
        if (pkg.isNullOrEmpty()) {
            lastForeground.visibility = View.GONE
        } else {
            lastForeground.visibility = View.VISIBLE
            lastForeground.text = getString(R.string.label_last_foreground, pkg)
        }
    }
}
