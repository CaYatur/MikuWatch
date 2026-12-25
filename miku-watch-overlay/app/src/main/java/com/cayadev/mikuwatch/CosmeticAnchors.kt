package com.cayadev.mikuwatch

/**
 * v0.7.0: where accessories sit on every drawing of Miku.
 *
 * This is the only cosmetics file that belongs to her pictures; another character needs its own table
 * here and nothing else. All positions are fractions of the square sprite (0,0 = top left), angles are
 * degrees clockwise. art/cosmetics/preview.py reads this table and draws every item on every pose.
 */
object CosmeticAnchors {

    /**
     * Both eyes, the top of the skull (hair included, antenna strands not), the collar and how far the
     * body leans. The tilt of the head follows from the eyes.
     */
    class Anchor(
        val leftEyeX: Float, val leftEyeY: Float, val rightEyeX: Float, val rightEyeY: Float,
        val topX: Float, val topY: Float, val neckX: Float, val neckY: Float, val lean: Float
    ) {
        val headAngle: Float =
            Math.toDegrees(kotlin.math.atan2((rightEyeY - leftEyeY).toDouble(), (rightEyeX - leftEyeX).toDouble())).toFloat()
    }

    /** Sizes that are the same in all poses: half the head's width, distance of the eyes, half the shoulders. */
    class Scale(val head: Float, val eyes: Float, val neck: Float, val clip: Float, val back: Float)

    private val SCALES = mapOf(
        Prefs.STYLE_SHIMEJI to Scale(head = .165f, eyes = .118f, neck = .085f, clip = .140f, back = .125f),
        Prefs.STYLE_CLASSIC to Scale(head = .075f, eyes = .063f, neck = .055f, clip = .090f, back = .088f)
    )

    private val SHIMEJI = mapOf(
        Pose.IDLE to Anchor(.4895f, .2810f, .6080f, .2740f, .5300f, .0445f, .5460f, .3950f, 0f),
        Pose.POKE to Anchor(.4895f, .2810f, .6080f, .2740f, .5300f, .0445f, .5460f, .3950f, 0f),
        Pose.WAVE to Anchor(.4350f, .2875f, .5650f, .2810f, .4930f, .0445f, .5040f, .4020f, 0f),
        Pose.WALK1 to Anchor(.5120f, .2975f, .6340f, .2910f, .5430f, .0480f, .5700f, .3950f, 0f),
        Pose.WALK2 to Anchor(.5125f, .2780f, .6270f, .2740f, .5500f, .0445f, .5570f, .3820f, 0f),
        Pose.GRAB to Anchor(.5595f, .3210f, .6740f, .3210f, .6070f, .0740f, .5730f, .4150f, 27f),
        Pose.HELD to Anchor(.4420f, .3140f, .5540f, .2870f, .4865f, .0810f, .5040f, .4020f, 12f),
        Pose.FLUNG to Anchor(.4200f, .4170f, .5310f, .3700f, .3960f, .2010f, .5240f, .4850f, -24f),
        Pose.HAPPY to Anchor(.4955f, .2850f, .6180f, .2780f, .5400f, .0470f, .5470f, .3930f, 0f),
        Pose.PUSH to Anchor(.5230f, .2930f, .6350f, .2880f, .5500f, .0610f, .5635f, .4055f, 25f),
        Pose.SIT to Anchor(.4830f, .2940f, .5980f, .2910f, .5225f, .0620f, .5400f, .4050f, 0f),
        Pose.BONK to Anchor(.4325f, .2850f, .5430f, .2710f, .4930f, .0445f, .4960f, .3685f, 10f),
        Pose.SLEEP to Anchor(.4370f, .3980f, .5540f, .3780f, .4665f, .1645f, .5000f, .4820f, 5f)
    )

    private val CLASSIC = mapOf(
        Pose.IDLE to Anchor(.4650f, .1520f, .5285f, .1470f, .5000f, .0430f, .5000f, .2210f, 0f),
        Pose.POKE to Anchor(.5260f, .1705f, .5875f, .1705f, .5450f, .0440f, .5450f, .2390f, 0f),
        Pose.WAVE to Anchor(.4690f, .1780f, .5300f, .1750f, .5030f, .0610f, .4950f, .2460f, 0f),
        Pose.WALK1 to Anchor(.4195f, .1700f, .4785f, .1605f, .4595f, .0580f, .4550f, .2365f, 0f),
        Pose.WALK2 to Anchor(.4970f, .1470f, .5380f, .1450f, .5000f, .0600f, .5050f, .2020f, 0f),
        Pose.GRAB to Anchor(.5170f, .2120f, .5765f, .2010f, .5260f, .0990f, .5360f, .2720f, 9f),
        Pose.HELD to Anchor(.5130f, .2475f, .5685f, .2455f, .5400f, .1480f, .5350f, .3110f, 16f),
        Pose.FLUNG to Anchor(.6185f, .3680f, .6740f, .3860f, .6765f, .2750f, .6120f, .4490f, 33f),
        Pose.HAPPY to Anchor(.4690f, .1750f, .5310f, .1750f, .5030f, .0610f, .4950f, .2465f, 0f),
        Pose.PUSH to Anchor(.4340f, .1900f, .4910f, .1805f, .4680f, .0680f, .4750f, .2470f, -7f),
        Pose.SIT to Anchor(.4960f, .2065f, .5580f, .2065f, .5250f, .0910f, .5250f, .2740f, 0f),
        Pose.BONK to Anchor(.4645f, .1930f, .5215f, .1900f, .4950f, .0740f, .4950f, .2640f, 0f),
        Pose.SLEEP to Anchor(.4140f, .3565f, .4755f, .3310f, .4165f, .2220f, .4740f, .4090f, -16f)
    )

    fun scale(style: String): Scale = SCALES[style] ?: SCALES.getValue(Prefs.STYLE_SHIMEJI)

    fun anchor(style: String, pose: Pose): Anchor =
        (if (style == Prefs.STYLE_CLASSIC) CLASSIC else SHIMEJI).getValue(pose)
}
