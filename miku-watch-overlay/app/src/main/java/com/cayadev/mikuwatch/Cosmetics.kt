package com.cayadev.mikuwatch

import android.content.SharedPreferences
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * v0.7.0: accessories Miku can wear, one per [CosmeticSlot], freely combined.
 *
 * Nothing is worn by default: until something is picked, the level based crown, headphones and
 * particles look exactly as before. The pictures come from art/cosmetics, their place on her from
 * [CosmeticAnchors].
 */
enum class CosmeticSlot(
    val key: String, val label: Int, val behind: Boolean,
    /** Area of the pictures around the anchor, in the unit of the slot (same numbers as in art.py). */
    val left: Float, val top: Float, val right: Float, val bottom: Float
) {
    // in drawing order
    BACK("back", R.string.cos_slot_back, true, -3.6f, -2.7f, 3.6f, 3.7f),
    NECK("neck", R.string.cos_slot_neck, false, -1.7f, -.6f, 1.7f, 2.6f),
    FACE("face", R.string.cos_slot_face, false, -1.35f, -.75f, 1.35f, .95f),
    HAIR("hair", R.string.cos_slot_hair, false, -.8f, -.8f, .8f, .8f),
    HAT("hat", R.string.cos_slot_hat, false, -1.45f, -.95f, 1.45f, 1.55f);

    val itemKey: String get() = Cosmetics.KEY_PREFIX + key
    val colorKey: String get() = Cosmetics.KEY_PREFIX + key + "_color"

    companion object {
        /** Order in the settings: what is noticed first comes first. */
        val MENU = listOf(HAIR, HAT, FACE, NECK, BACK)
    }
}

/** [tint] is the layer that takes [color]; 0 when the item has fixed colours. */
class CosmeticItem(
    val id: String, val slot: CosmeticSlot, val label: Int,
    val picture: Int, val tint: Int = 0, val color: Int = 0
) {
    val colorable: Boolean get() = tint != 0
}

/** What is worn right now: item per slot and its colour (0 = the item's own colour). */
data class Outfit(val items: Map<CosmeticSlot, Pair<String, Int>> = emptyMap(), val hatIsAuto: Boolean = true)

object Cosmetics {
    const val KEY_PREFIX = "cos_"
    /** HAT only: crown and headphones by level, party hat on special days. Default. */
    const val AUTO = "auto"
    const val NONE = "none"
    /** Colour value for "the item's own colour". */
    const val OWN_COLOR = "own"

    private const val WHITE = 0xFFFFFFFF.toInt()

    val ITEMS: List<CosmeticItem> = listOf(
        CosmeticItem("sakura", CosmeticSlot.HAIR, R.string.cos_sakura, R.drawable.cos_hair_sakura, R.drawable.cos_hair_sakura_t, 0xFFFFA9CF.toInt()),
        CosmeticItem("sakura2", CosmeticSlot.HAIR, R.string.cos_sakura2, R.drawable.cos_hair_sakura2, R.drawable.cos_hair_sakura2_t, 0xFFFFB9D8.toInt()),
        CosmeticItem("ribbonrose", CosmeticSlot.HAIR, R.string.cos_rose, R.drawable.cos_hair_ribbonrose, R.drawable.cos_hair_ribbonrose_t, 0xFFFF5470.toInt()),
        CosmeticItem("sunflower", CosmeticSlot.HAIR, R.string.cos_sunflower, R.drawable.cos_hair_sunflower),
        CosmeticItem("bow", CosmeticSlot.HAIR, R.string.cos_bow, R.drawable.cos_hair_bow, R.drawable.cos_hair_bow_t, 0xFFFF6FA8.toInt()),
        CosmeticItem("star", CosmeticSlot.HAIR, R.string.cos_star, R.drawable.cos_hair_star, R.drawable.cos_hair_star_t, 0xFFFFD23F.toInt()),
        CosmeticItem("heart", CosmeticSlot.HAIR, R.string.cos_heart, R.drawable.cos_hair_heart, R.drawable.cos_hair_heart_t, 0xFFFF5C8A.toInt()),
        CosmeticItem("butterfly", CosmeticSlot.HAIR, R.string.cos_butterfly, R.drawable.cos_hair_butterfly, R.drawable.cos_hair_butterfly_t, 0xFFB388FF.toInt()),
        CosmeticItem("snow", CosmeticSlot.HAIR, R.string.cos_snowflake, R.drawable.cos_hair_snow),
        CosmeticItem("strawberry", CosmeticSlot.HAIR, R.string.cos_strawberry, R.drawable.cos_hair_strawberry),
        CosmeticItem("note", CosmeticSlot.HAIR, R.string.cos_note, R.drawable.cos_hair_note, R.drawable.cos_hair_note_t, 0xFFFF9FD0.toInt()),

        CosmeticItem("cat", CosmeticSlot.HAT, R.string.cos_cat, R.drawable.cos_hat_cat, R.drawable.cos_hat_cat_t, 0xFF39C5BB.toInt()),
        CosmeticItem("bunny", CosmeticSlot.HAT, R.string.cos_bunny, R.drawable.cos_hat_bunny, R.drawable.cos_hat_bunny_t, WHITE),
        CosmeticItem("crown", CosmeticSlot.HAT, R.string.cos_crown, R.drawable.cos_hat_crown, R.drawable.cos_hat_crown_t, 0xFFFFC93C.toInt()),
        CosmeticItem("flowers", CosmeticSlot.HAT, R.string.cos_flowers, R.drawable.cos_hat_flowers),
        CosmeticItem("halo", CosmeticSlot.HAT, R.string.cos_halo, R.drawable.cos_hat_halo, R.drawable.cos_hat_halo_t, 0xFFFFE066.toInt()),
        CosmeticItem("phones", CosmeticSlot.HAT, R.string.cos_headphones, R.drawable.cos_hat_phones, R.drawable.cos_hat_phones_t, 0xFFFF6FA8.toInt()),
        CosmeticItem("beanie", CosmeticSlot.HAT, R.string.cos_beanie, R.drawable.cos_hat_beanie, R.drawable.cos_hat_beanie_t, 0xFFFF7FA8.toInt()),
        CosmeticItem("beret", CosmeticSlot.HAT, R.string.cos_beret, R.drawable.cos_hat_beret, R.drawable.cos_hat_beret_t, 0xFFE8475B.toInt()),
        CosmeticItem("tophat", CosmeticSlot.HAT, R.string.cos_tophat, R.drawable.cos_hat_tophat, R.drawable.cos_hat_tophat_t, 0xFF5A5470.toInt()),
        CosmeticItem("party", CosmeticSlot.HAT, R.string.cos_party, R.drawable.cos_hat_party, R.drawable.cos_hat_party_t, 0xFFFF6FA8.toInt()),
        CosmeticItem("santa", CosmeticSlot.HAT, R.string.cos_santa, R.drawable.cos_hat_santa, R.drawable.cos_hat_santa_t, 0xFFE63946.toInt()),
        CosmeticItem("antlers", CosmeticSlot.HAT, R.string.cos_antlers, R.drawable.cos_hat_antlers),
        CosmeticItem("witch", CosmeticSlot.HAT, R.string.cos_witch, R.drawable.cos_hat_witch, R.drawable.cos_hat_witch_t, 0xFF7B5CD6.toInt()),

        CosmeticItem("round", CosmeticSlot.FACE, R.string.cos_glasses, R.drawable.cos_face_round, R.drawable.cos_face_round_t, 0xFFE8475B.toInt()),
        CosmeticItem("sun", CosmeticSlot.FACE, R.string.cos_sunglasses, R.drawable.cos_face_sun, R.drawable.cos_face_sun_t, 0xFF6A6480.toInt()),
        CosmeticItem("heart", CosmeticSlot.FACE, R.string.cos_heart_glasses, R.drawable.cos_face_heart, R.drawable.cos_face_heart_t, 0xFFFF5C9A.toInt()),
        CosmeticItem("star", CosmeticSlot.FACE, R.string.cos_star_glasses, R.drawable.cos_face_star, R.drawable.cos_face_star_t, 0xFFFFC93C.toInt()),
        CosmeticItem("blush", CosmeticSlot.FACE, R.string.cos_blush, R.drawable.cos_face_blush, R.drawable.cos_face_blush_t, 0xFFFF6FA8.toInt()),
        CosmeticItem("whiskers", CosmeticSlot.FACE, R.string.cos_whiskers, R.drawable.cos_face_whiskers),
        CosmeticItem("plaster", CosmeticSlot.FACE, R.string.cos_plaster, R.drawable.cos_face_plaster, R.drawable.cos_face_plaster_t, 0xFFF4B183.toInt()),

        CosmeticItem("scarf", CosmeticSlot.NECK, R.string.cos_scarf, R.drawable.cos_neck_scarf, R.drawable.cos_neck_scarf_t, 0xFFE8475B.toInt()),
        CosmeticItem("bowtie", CosmeticSlot.NECK, R.string.cos_bowtie, R.drawable.cos_neck_bowtie, R.drawable.cos_neck_bowtie_t, 0xFFFF6FA8.toInt()),
        CosmeticItem("bell", CosmeticSlot.NECK, R.string.cos_bell, R.drawable.cos_neck_bell, R.drawable.cos_neck_bell_t, 0xFFE63946.toInt()),
        CosmeticItem("medal", CosmeticSlot.NECK, R.string.cos_medal, R.drawable.cos_neck_medal, R.drawable.cos_neck_medal_t, 0xFFE63946.toInt()),
        CosmeticItem("lei", CosmeticSlot.NECK, R.string.cos_lei, R.drawable.cos_neck_lei),

        CosmeticItem("angel", CosmeticSlot.BACK, R.string.cos_angel, R.drawable.cos_back_angel, R.drawable.cos_back_angel_t, WHITE),
        CosmeticItem("butterfly", CosmeticSlot.BACK, R.string.cos_butterfly_wings, R.drawable.cos_back_butterfly, R.drawable.cos_back_butterfly_t, 0xFFB388FF.toInt()),
        CosmeticItem("fairy", CosmeticSlot.BACK, R.string.cos_fairy, R.drawable.cos_back_fairy, R.drawable.cos_back_fairy_t, 0xFFBDF3FF.toInt()),
        CosmeticItem("bat", CosmeticSlot.BACK, R.string.cos_bat, R.drawable.cos_back_bat, R.drawable.cos_back_bat_t, 0xFF7A62A8.toInt()),
        CosmeticItem("cape", CosmeticSlot.BACK, R.string.cos_cape, R.drawable.cos_back_cape, R.drawable.cos_back_cape_t, 0xFFE63946.toInt()),
        CosmeticItem("balloons", CosmeticSlot.BACK, R.string.cos_balloons, R.drawable.cos_back_balloons, R.drawable.cos_back_balloons_t, 0xFFFF5C7A.toInt())
    )

    class Tint(val id: String, val label: Int, val color: Int)

    val COLORS = listOf(
        Tint("pink", R.string.color_pink, 0xFFFF9CC8.toInt()),
        Tint("red", R.string.color_red, 0xFFE8394F.toInt()),
        Tint("orange", R.string.color_orange, 0xFFFF9F43.toInt()),
        Tint("gold", R.string.color_gold, 0xFFFFD23F.toInt()),
        Tint("green", R.string.color_green, 0xFF6FCF6A.toInt()),
        Tint("teal", R.string.color_teal, 0xFF39C5BB.toInt()),
        Tint("blue", R.string.color_blue, 0xFF5AA9FF.toInt()),
        Tint("violet", R.string.color_violet, 0xFFB388FF.toInt()),
        Tint("white", R.string.color_white, WHITE),
        Tint("black", R.string.color_black, 0xFF5A5466.toInt()) // dark grey: outlines stay visible
    )

    fun items(slot: CosmeticSlot): List<CosmeticItem> = ITEMS.filter { it.slot == slot }
    fun find(slot: CosmeticSlot, id: String): CosmeticItem? = ITEMS.firstOrNull { it.slot == slot && it.id == id }
    fun default(slot: CosmeticSlot): String = if (slot == CosmeticSlot.HAT) AUTO else NONE

    /** Saved choice of a slot; ids that no longer exist count as the default. */
    fun chosen(p: SharedPreferences, slot: CosmeticSlot): String {
        val v = p.getString(slot.itemKey, null) ?: return default(slot)
        return if (v == NONE || (v == AUTO && slot == CosmeticSlot.HAT) || find(slot, v) != null) v else default(slot)
    }

    /** Saved colour id of a slot, or [OWN_COLOR]. */
    fun chosenColor(p: SharedPreferences, slot: CosmeticSlot): String =
        p.getString(slot.colorKey, null)?.takeIf { id -> COLORS.any { it.id == id } } ?: OWN_COLOR

    fun outfit(p: SharedPreferences): Outfit {
        val worn = LinkedHashMap<CosmeticSlot, Pair<String, Int>>()
        for (slot in CosmeticSlot.entries) {
            val item = find(slot, chosen(p, slot)) ?: continue
            val color = if (item.colorable) COLORS.firstOrNull { it.id == chosenColor(p, slot) }?.color ?: 0 else 0
            worn[slot] = item.id to color
        }
        return Outfit(worn, chosen(p, CosmeticSlot.HAT) == AUTO)
    }

    /** Everything back to how Miku looked before anything was picked. */
    fun reset(p: SharedPreferences) {
        val e = p.edit()
        for (slot in CosmeticSlot.entries) e.remove(slot.itemKey).remove(slot.colorKey)
        e.apply()
    }

    /** A surprise outfit: always something in her hair or on her head, the rest by chance. */
    fun shuffle(p: SharedPreferences, rnd: kotlin.random.Random) {
        val e = p.edit()
        val hat = rnd.nextBoolean()
        for (slot in CosmeticSlot.entries) {
            val wear = when (slot) {
                CosmeticSlot.HAT -> hat
                CosmeticSlot.HAIR -> !hat || rnd.nextInt(3) == 0
                else -> rnd.nextInt(2) == 0
            }
            val item = if (wear) items(slot).random(rnd) else null
            e.putString(slot.itemKey, item?.id ?: NONE)
            if (item != null && item.colorable && rnd.nextBoolean()) e.putString(slot.colorKey, COLORS.random(rnd).id)
            else e.remove(slot.colorKey)
        }
        e.apply()
    }

    /** Where a slot sits on the sprite: x, y, angle, size of one unit, all as fractions of the sprite. */
    class Place { var x = 0f; var y = 0f; var angle = 0f; var unit = 0f; var stretchX = 1f }

    /** Hair clip: this far beside and below the top of the skull, in half head widths. */
    private const val CLIP_X = .62f
    private const val CLIP_Y = .46f
    /** Shoulder blades: this far below the collar, in units of the back. */
    private const val BACK_DOWN = .35f

    fun place(slot: CosmeticSlot, style: String, pose: Pose, out: Place = Place()): Place {
        val a = CosmeticAnchors.anchor(style, pose)
        val s = CosmeticAnchors.scale(style)
        out.stretchX = 1f
        when (slot) {
            CosmeticSlot.HAT -> { out.x = a.topX; out.y = a.topY; out.angle = a.headAngle; out.unit = s.head }
            CosmeticSlot.HAIR -> {
                val r = Math.toRadians(a.headAngle.toDouble())
                val c = kotlin.math.cos(r).toFloat(); val n = kotlin.math.sin(r).toFloat()
                val dx = CLIP_X * s.head; val dy = CLIP_Y * s.head
                out.x = a.topX + dx * c - dy * n; out.y = a.topY + dx * n + dy * c
                out.angle = a.headAngle; out.unit = s.clip
            }
            CosmeticSlot.FACE -> {
                out.x = (a.leftEyeX + a.rightEyeX) / 2f; out.y = (a.leftEyeY + a.rightEyeY) / 2f
                out.angle = a.headAngle; out.unit = s.eyes
                // glasses get narrower when she is seen from the side
                out.stretchX = hypot(a.rightEyeX - a.leftEyeX, a.rightEyeY - a.leftEyeY) / s.eyes
            }
            CosmeticSlot.NECK -> { out.x = a.neckX; out.y = a.neckY; out.angle = a.lean; out.unit = s.neck }
            CosmeticSlot.BACK -> {
                val r = Math.toRadians(a.lean.toDouble()); val d = BACK_DOWN * s.back
                out.x = a.neckX - d * kotlin.math.sin(r).toFloat(); out.y = a.neckY + d * kotlin.math.cos(r).toFloat()
                out.angle = a.lean; out.unit = s.back
            }
        }
        return out
    }
}

/**
 * Draws an [Outfit] onto the sprite. Keeps one ready-made picture per worn item (tinted and already
 * scaled to about its size on screen), so a frame costs one small bitmap per item and no memory.
 */
class CosmeticRenderer(private val res: Resources) {
    private class Ready(val slot: CosmeticSlot, val bitmap: Bitmap)

    private var ready: List<Ready> = emptyList()
    private var built: Any? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val place = Cosmetics.Place()

    var outfit = Outfit()

    fun wears(slot: CosmeticSlot): Boolean = slot in outfit.items

    fun clear() { ready = emptyList(); built = null }

    /** Pictures are made on the first frame that needs them and again when size, style or outfit change. */
    private fun prepare(style: String, spriteSize: Float, items: Map<CosmeticSlot, Pair<String, Int>>) {
        // size in half octaves: moving the size slider does not repaint the pictures at every step
        val step = ceil(log2(spriteSize.coerceAtLeast(1f)) * 2f).toInt()
        val key = Triple(style, step, items)
        if (key == built) return
        built = key
        ready = CosmeticSlot.entries.mapNotNull { slot ->
            val (id, color) = items[slot] ?: return@mapNotNull null
            val item = Cosmetics.find(slot, id) ?: return@mapNotNull null
            val width = Cosmetics.place(slot, style, Pose.IDLE, place).unit * (slot.right - slot.left) * 2f.pow(step / 2f)
            picture(res, item, color, width.roundToInt())?.let { Ready(slot, it) }
        }
    }

    /**
     * Call inside the sprite's own canvas transform (centre of the sprite at 0,0), once with
     * [behind] = true before the sprite and once with false after it.
     */
    fun draw(canvas: Canvas, style: String, pose: Pose, spriteSize: Float, behind: Boolean, extraHat: String? = null) {
        var items = outfit.items
        if (extraHat != null && CosmeticSlot.HAT !in items) items = items + (CosmeticSlot.HAT to (extraHat to 0))
        if (items.isEmpty()) return
        prepare(style, spriteSize, items)
        for (r in ready) {
            if (r.slot.behind != behind) continue
            val s = r.slot
            Cosmetics.place(s, style, pose, place)
            val u = place.unit * spriteSize
            canvas.save()
            canvas.translate((place.x - .5f) * spriteSize, (place.y - .5f) * spriteSize)
            canvas.rotate(place.angle)
            rect.set(s.left * u * place.stretchX, s.top * u, s.right * u * place.stretchX, s.bottom * u)
            canvas.drawBitmap(r.bitmap, null, rect, paint)
            canvas.restore()
        }
    }

    companion object {
        /** One item in one colour (0 = its own), about [width] px wide. */
        fun picture(res: Resources, item: CosmeticItem, color: Int, width: Int): Bitmap? = try {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val top = BitmapFactory.decodeResource(res, item.picture, opts)
            var bmp = Bitmap.createBitmap(top.width, top.height, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            if (item.colorable) {
                val p = Paint().apply {
                    colorFilter = PorterDuffColorFilter(if (color != 0) color else item.color, PorterDuff.Mode.MULTIPLY)
                }
                c.drawBitmap(BitmapFactory.decodeResource(res, item.tint, opts), 0f, 0f, p)
            }
            c.drawBitmap(top, 0f, 0f, null)
            // halving keeps thin outlines smooth where one big step would break them up
            while (bmp.width >= width * 1.5f && bmp.width > 8 && bmp.height > 8) {
                bmp = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }
}
