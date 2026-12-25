package com.cayadev.mikuwatch

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.Executors

/**
 * Miku's drawings in one style. The small ones are always in memory; above [HD_FROM] px a sharper one
 * is read in the background the first time a pose is shown and [onReady] asks for a new frame.
 * Until then the small drawing is shown, so no frame ever waits. Only the last few large ones are kept.
 */
class SpriteStore(private val res: Resources, private val pkg: String, private val onReady: () -> Unit) {
    private var small: Map<Pose, Bitmap> = emptyMap()
    var style = ""; private set
    val loaded: Boolean get() = small.isNotEmpty()

    private val main = Handler(Looper.getMainLooper())
    private val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "miku-hd").apply { isDaemon = true } }
    private val large = LinkedHashMap<Pose, Bitmap>(16, 0.75f, true)
    private val asked = HashSet<Pose>()
    private var sample = 0
    /** Results of an earlier style or size are thrown away. */
    private var generation = 0

    @Suppress("DiscouragedApi") // the names are built from style and pose
    private fun decode(name: String, sampleSize: Int): Bitmap? {
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        return BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply { inScaled = false; inSampleSize = sampleSize })
    }

    fun load(newStyle: String) {
        if (newStyle == style && loaded) return
        dropLarge()
        val map = HashMap<Pose, Bitmap>()
        for (pose in MikuCharacter.POSES.keys) decode(MikuCharacter.drawableName(newStyle, pose), 1)?.let { map[pose] = it }
        small = map
        style = newStyle
    }

    fun clear() {
        dropLarge()
        small = emptyMap()
        style = ""
    }

    private fun dropLarge() {
        generation++
        large.clear()
        asked.clear()
        sample = 0
    }

    /** The best drawing available right now for a Miku of [size] px. */
    fun get(pose: Pose, size: Float): Bitmap? {
        val fallback = small[pose] ?: small[Pose.IDLE]
        val want = sampleFor(size)
        if (want != sample) { dropLarge(); sample = want }
        if (want == 0) return fallback
        large[pose]?.let { return it }
        if (asked.add(pose)) {
            val g = generation
            val name = MikuCharacter.hdDrawableName(style, pose)
            reader.execute {
                val bmp = try { decode(name, want) } catch (e: Throwable) { Log.w("MikuWatch", "no large drawing for $pose", e); null }
                bmp?.prepareToDraw()
                main.post {
                    if (g != generation) return@post
                    if (bmp == null) return@post // stays in "asked": the small drawing is used from now on
                    large[pose] = bmp
                    asked.remove(pose)
                    if (large.size > keep(want)) large.remove(large.keys.first())
                    onReady()
                }
            }
        }
        return fallback
    }

    companion object {
        /** The 256 px drawings look fine up to here. */
        const val HD_FROM = 330f

        /** 0 = small drawing, 2 = the 1024 px one at half size (1 MB), 1 = all of it (4 MB). */
        fun sampleFor(size: Float): Int = when {
            size <= HD_FROM -> 0
            size <= 620f -> 2
            else -> 1
        }

        private fun keep(sample: Int) = if (sample == 1) 6 else MikuCharacter.POSES.size
    }
}
