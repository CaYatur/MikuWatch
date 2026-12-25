package com.cayadev.mikuwatch

/**
 * v0.7.0: what makes this app *Miku*: her drawings and styles. Together with [SpecialDays] and the
 * strings this is the place to look when the app is built for another character.
 */
object MikuCharacter {
    /** Drawable names are miku_<style>_<pose>, 256 x 256 px, feet on the same line in every pose. */
    val STYLES = listOf(Prefs.STYLE_SHIMEJI, Prefs.STYLE_CLASSIC)

    val POSES = mapOf(
        Pose.IDLE to "idle", Pose.WAVE to "wave", Pose.WALK1 to "walk1", Pose.WALK2 to "walk2", Pose.GRAB to "grab",
        Pose.HELD to "held", Pose.FLUNG to "flung", Pose.POKE to "poke", Pose.HAPPY to "happy",
        Pose.PUSH to "push", Pose.SIT to "sit", Pose.BONK to "bonk", Pose.SLEEP to "sleep"
    )

    fun styleOrDefault(style: String): String = if (style in STYLES) style else Prefs.STYLE_SHIMEJI

    fun drawableName(style: String, pose: Pose): String = "miku_" + style + "_" + POSES.getValue(pose)

    /** The same drawing with 1024 px, made by art/hd/upscale.py. */
    fun hdDrawableName(style: String, pose: Pose): String = drawableName(style, pose) + "_hd"
}
