package com.cayadev.mikuwatch

import android.content.Context
import android.content.SharedPreferences

/** Central place for SharedPreferences keys shared by the settings screen and the overlay service. */
object Prefs {
    const val FILE = "miku_watch_prefs"

    // v0.7.0: master switch. While false the overlay service stays bound but completely idle.
    const val KEY_ENABLED = "miku_enabled"           // Boolean, default true
    const val KEY_ENABLED_SEQ = "miku_enabled_seq"   // Int, +1 on every switch (guards against replayed tile taps)

    const val KEY_STYLE = "style"                    // "shimeji" | "classic"
    const val KEY_SHOW_EVERYWHERE = "show_everywhere" // legacy Boolean
    const val KEY_VISIBILITY_MODE = "visibility_mode" // strict_watchface | watchface_menus | everywhere
    const val VIS_STRICT_WATCHFACE = "strict_watchface"
    const val VIS_WATCHFACE_MENUS = "watchface_menus"
    const val VIS_EVERYWHERE = "everywhere"
    const val KEY_SHOW_CLOCK = "show_clock"           // Boolean, default true
    const val KEY_LAST_FOREGROUND = "last_foreground_package"
    const val KEY_CMD_STEAL = "cmd_steal_seq"
    const val KEY_CMD_RESET = "cmd_reset_seq"
    const val KEY_CLOCK_X = "clock_x"
    const val KEY_CLOCK_Y = "clock_y"

    // v0.2
    const val KEY_MIKU_SIZE = "miku_size"                         // small | medium | large | giant | p<per cent>, see MikuSize
    const val KEY_ACCEL = "accel_physics_enabled"                 // Boolean, default false
    const val KEY_NOTIF_REACTION = "notification_reaction_enabled" // Boolean, default true

    // v0.3: floating clock appearance
    const val KEY_CLOCK_DESIGN = "clock_design"
    const val KEY_CLOCK_FONT = "clock_font"

    const val DESIGN_CYBER_PILL = "cyber_pill"
    const val DESIGN_NEON_GLOW = "neon_glow"
    const val DESIGN_MIKU_RIBBON = "miku_ribbon"
    const val DESIGN_RETRO_LCD = "retro_lcd"
    const val DESIGN_MINIMAL = "minimal_pure"
    const val DESIGN_KAWAII_BUBBLE = "kawaii_bubble"
    val CLOCK_DESIGNS = listOf(
        DESIGN_CYBER_PILL, DESIGN_NEON_GLOW, DESIGN_MIKU_RIBBON,
        DESIGN_RETRO_LCD, DESIGN_MINIMAL, DESIGN_KAWAII_BUBBLE
    )

    const val FONT_CAYA = "caya"
    const val FONT_SANS_BOLD = "sans_bold"
    const val FONT_MONO = "mono"
    const val FONT_SERIF = "serif"
    const val FONT_PIXEL = "pixel"
    val CLOCK_FONTS = listOf(FONT_CAYA, FONT_SANS_BOLD, FONT_MONO, FONT_SERIF, FONT_PIXEL)

    const val STYLE_SHIMEJI = "shimeji"
    const val STYLE_CLASSIC = "classic"
    const val SIZE_SMALL = "small"
    const val SIZE_MEDIUM = "medium"
    const val SIZE_LARGE = "large"
    const val SIZE_GIANT = "giant"

    // v0.4: fun update
    const val KEY_MUSIC_REACTION = "music_reaction_enabled"   // Boolean, default true
    const val KEY_SPEECH_BUBBLES = "speech_bubbles_enabled"   // Boolean, default false
    const val KEY_HAPTICS = "haptics_enabled"                 // Boolean, default true
    const val KEY_CMD_DANCE = "cmd_dance_seq"
    const val KEY_CMD_LEEK = "cmd_leek_seq"
    const val KEY_CLOCK_SIZE = "clock_size"                   // small | medium | large
    const val KEY_CLOCK_ACCENT = "clock_accent"               // teal | pink | gold | violet | ice
    const val KEY_FRIENDSHIP_XP = "friendship_xp"             // Int
    const val KEY_LAST_MORNING_DAY = "last_morning_day"       // Int yyyyMMdd
    const val KEY_LAST_39_HOUR = "last_39_hour"               // Long yyyyMMddHH
    const val KEY_LAST_NIGHT_MSG = "last_night_msg"           // Long epoch ms

    const val CLOCK_SIZE_SMALL = "small"
    const val CLOCK_SIZE_MEDIUM = "medium"
    const val CLOCK_SIZE_LARGE = "large"
    val CLOCK_SIZES = listOf(CLOCK_SIZE_SMALL, CLOCK_SIZE_MEDIUM, CLOCK_SIZE_LARGE)

    const val ACCENT_TEAL = "teal"
    const val ACCENT_PINK = "pink"
    const val ACCENT_GOLD = "gold"
    const val ACCENT_VIOLET = "violet"
    const val ACCENT_ICE = "ice"
    val CLOCK_ACCENTS = listOf(ACCENT_TEAL, ACCENT_PINK, ACCENT_GOLD, ACCENT_VIOLET, ACCENT_ICE)

    // v0.5.0: interactive features
    const val KEY_EFFECT_MODE = "effect_mode"          // auto | off | sakura | stars | snow | crown | headphones
    const val EFFECT_AUTO = "auto"
    const val EFFECT_OFF = "off"
    const val EFFECT_SAKURA = "sakura"
    const val EFFECT_STARS = "stars"
    const val EFFECT_SNOW = "snow"
    const val EFFECT_CROWN = "crown"
    const val EFFECT_HEADPHONES = "headphones"
    val EFFECT_MODES = listOf(
        EFFECT_AUTO, EFFECT_OFF, EFFECT_SAKURA, EFFECT_STARS, EFFECT_SNOW, EFFECT_CROWN, EFFECT_HEADPHONES
    )

    const val KEY_STEP_BUDDY = "step_buddy_enabled"    // Boolean, default true
    const val KEY_HOURLY_SHOW = "hourly_show_enabled"  // Boolean, default true
    const val KEY_CMD_CONCERT = "cmd_concert_seq"
    const val KEY_CMD_FOCUS = "cmd_focus_seq"          // toggles the 25 min focus session
    const val KEY_FOCUS_END_MS = "focus_end_ms"        // Long epoch ms, 0 when inactive
    const val KEY_FOCUS_MINUTES = "focus_minutes"      // 15 | 25 | 45 | 60 (String), default 25
    const val FOCUS_MINUTES_DEFAULT = "25"
    val FOCUS_MINUTES = listOf("15", "25", "45", "60")

    // v0.7.0: fun extras
    const val KEY_TRICKS = "tricks_enabled"            // Boolean, default true
    const val KEY_SPECIAL_DAYS = "special_days_enabled" // Boolean, default true
    const val KEY_LAST_SPECIAL_DAY = "last_special_day" // Int yyyyMMdd
    const val KEY_CMD_GAME = "cmd_game"                // String "<MiniGame kind>:<time>"
    const val KEY_GAME_BEST = "game_best_"             // + MiniGame kind -> Int
    const val KEY_CMD_FORTUNE = "cmd_fortune_seq"
    const val KEY_CMD_TRICK = "cmd_trick_seq"

    // v0.7.0: battery / look
    const val KEY_ANIM_SPEED = "anim_speed"            // smooth | balanced | saver
    const val ANIM_SMOOTH = "smooth"
    const val ANIM_BALANCED = "balanced"
    const val ANIM_SAVER = "saver"
    val ANIM_SPEEDS = listOf(ANIM_SMOOTH, ANIM_BALANCED, ANIM_SAVER)
    const val KEY_OPACITY = "miku_opacity"             // percent as String: 100 | 75 | 50
    const val OPACITY_DEFAULT = "100"
    val OPACITIES = listOf("100", "75", "50")

    const val KEY_STEP_DAY = "step_day_key"            // String yyyy-MM-dd
    const val KEY_STEP_BASELINE = "step_day_baseline"  // Float sensor value at day start (-1 = unset)
    const val KEY_STEP_COUNT = "step_day_count"        // Int steps today
    const val KEY_STEP_LAST_RAW = "step_last_raw"      // Float last sensor value
    const val KEY_STEP_LAST_MILESTONE = "step_last_milestone" // Int
    const val KEY_LAST_HOURLY_SHOW = "last_hourly_show_key"   // String yyyy-MM-dd-HH

    /** v0.7.0: false = the user switched Miku off (also hides the clock and stops every reaction). */
    fun mikuEnabled(p: SharedPreferences): Boolean = p.getBoolean(KEY_ENABLED, true)
    fun enabledSeq(p: SharedPreferences): Int = p.getInt(KEY_ENABLED_SEQ, 0)
    fun focusMinutes(p: SharedPreferences): String =
        (p.getString(KEY_FOCUS_MINUTES, FOCUS_MINUTES_DEFAULT) ?: FOCUS_MINUTES_DEFAULT)
            .let { if (it in FOCUS_MINUTES) it else FOCUS_MINUTES_DEFAULT }
    fun focusDurationMs(p: SharedPreferences): Long = focusMinutes(p).toLong() * 60_000L
    fun animSpeed(p: SharedPreferences): String =
        (p.getString(KEY_ANIM_SPEED, ANIM_SMOOTH) ?: ANIM_SMOOTH).let { if (it in ANIM_SPEEDS) it else ANIM_SMOOTH }
    fun opacity(p: SharedPreferences): String =
        (p.getString(KEY_OPACITY, OPACITY_DEFAULT) ?: OPACITY_DEFAULT).let { if (it in OPACITIES) it else OPACITY_DEFAULT }
    fun opacityAlpha(p: SharedPreferences): Float = opacity(p).toInt() / 100f

    fun tricks(p: SharedPreferences): Boolean = p.getBoolean(KEY_TRICKS, true)
    fun gameBest(p: SharedPreferences, kind: String): Int = p.getInt(KEY_GAME_BEST + kind, 0)
    fun specialDays(p: SharedPreferences): Boolean = p.getBoolean(KEY_SPECIAL_DAYS, true)

    fun effectMode(p: SharedPreferences): String =
        (p.getString(KEY_EFFECT_MODE, EFFECT_AUTO) ?: EFFECT_AUTO).let { if (it in EFFECT_MODES) it else EFFECT_AUTO }
    fun stepBuddy(p: SharedPreferences): Boolean = p.getBoolean(KEY_STEP_BUDDY, true)
    fun hourlyShow(p: SharedPreferences): Boolean = p.getBoolean(KEY_HOURLY_SHOW, true)
    fun focusEndMs(p: SharedPreferences): Long = try { p.getLong(KEY_FOCUS_END_MS, 0L) } catch (_: Exception) { 0L }
    fun focusActive(p: SharedPreferences, now: Long = System.currentTimeMillis()): Boolean {
        val end = focusEndMs(p)
        return end > now
    }

    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun style(p: SharedPreferences): String = p.getString(KEY_STYLE, STYLE_SHIMEJI) ?: STYLE_SHIMEJI
    fun showEverywhere(p: SharedPreferences): Boolean = visibilityMode(p) == VIS_EVERYWHERE
    fun visibilityMode(p: SharedPreferences): String = visibilityMode(p, false)

    /**
     * v0.6.0: when the user has not chosen a mode yet, watches keep "Watch face only" while
     * Android phones default to "Show everywhere". An explicit choice is always respected.
     */
    fun visibilityMode(p: SharedPreferences, phone: Boolean): String {
        val m = p.getString(KEY_VISIBILITY_MODE, null)
        if (m == VIS_STRICT_WATCHFACE || m == VIS_WATCHFACE_MENUS || m == VIS_EVERYWHERE) return m
        return if (phone) VIS_EVERYWHERE else VIS_STRICT_WATCHFACE
    }

    /** v0.6.0: true on Wear OS watches. */
    fun isWatchDevice(context: Context): Boolean = try {
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WATCH)
    } catch (_: Exception) {
        false
    }
    fun showClock(p: SharedPreferences): Boolean = p.getBoolean(KEY_SHOW_CLOCK, true)
    /** A size picked in an earlier version stays; without a choice phones start bigger than watches. */
    fun mikuSize(p: SharedPreferences, phone: Boolean): String = MikuSize.valid(p.getString(KEY_MIKU_SIZE, null), phone)
    fun accelEnabled(p: SharedPreferences): Boolean = p.getBoolean(KEY_ACCEL, false)
    fun clockDesign(p: SharedPreferences): String =
        (p.getString(KEY_CLOCK_DESIGN, DESIGN_CYBER_PILL) ?: DESIGN_CYBER_PILL).let { if (it in CLOCK_DESIGNS) it else DESIGN_CYBER_PILL }
    fun clockFont(p: SharedPreferences): String =
        (p.getString(KEY_CLOCK_FONT, FONT_CAYA) ?: FONT_CAYA).let { if (it in CLOCK_FONTS) it else FONT_CAYA }
    fun notificationReaction(p: SharedPreferences): Boolean = p.getBoolean(KEY_NOTIF_REACTION, true)

    // v0.4
    fun musicReaction(p: SharedPreferences): Boolean = p.getBoolean(KEY_MUSIC_REACTION, true)
    fun speechBubbles(p: SharedPreferences): Boolean = p.getBoolean(KEY_SPEECH_BUBBLES, false)
    fun haptics(p: SharedPreferences): Boolean = p.getBoolean(KEY_HAPTICS, true)
    fun clockSize(p: SharedPreferences): String =
        (p.getString(KEY_CLOCK_SIZE, CLOCK_SIZE_MEDIUM) ?: CLOCK_SIZE_MEDIUM).let { if (it in CLOCK_SIZES) it else CLOCK_SIZE_MEDIUM }
    fun clockAccent(p: SharedPreferences): String =
        (p.getString(KEY_CLOCK_ACCENT, ACCENT_TEAL) ?: ACCENT_TEAL).let { if (it in CLOCK_ACCENTS) it else ACCENT_TEAL }
    fun friendshipXp(p: SharedPreferences): Int = try { p.getInt(KEY_FRIENDSHIP_XP, 0) } catch (_: Exception) { 0 }
    fun friendshipLevel(xp: Int): Int = (1 + xp / 15).coerceIn(1, 99)
}
