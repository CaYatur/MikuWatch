package com.cayadev.mikuwatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

class CosmeticsTest {
    private val prefs = FakePrefs()
    private val pictures = File("src/main/res/drawable-nodpi")

    private fun size(f: File): Pair<Int, Int> = DataInputStream(f.inputStream()).use { it.skipBytes(16); it.readInt() to it.readInt() }

    @Test
    fun nothingIsWornUntilSomethingIsPicked() {
        val o = Cosmetics.outfit(prefs)
        assertTrue(o.items.isEmpty())
        assertTrue("level based crown and headphones stay", o.hatIsAuto)
    }

    @Test
    fun oldEffectChoiceIsNotTouched() {
        prefs.edit().putString(Prefs.KEY_EFFECT_MODE, Prefs.EFFECT_CROWN).apply()
        prefs.edit().putString(CosmeticSlot.HAIR.itemKey, "sakura").apply()
        assertEquals(Prefs.EFFECT_CROWN, Prefs.effectMode(prefs))
        assertTrue(Cosmetics.outfit(prefs).hatIsAuto)
        Cosmetics.reset(prefs)
        assertEquals(Prefs.EFFECT_CROWN, Prefs.effectMode(prefs))
        assertTrue(Cosmetics.outfit(prefs).items.isEmpty())
    }

    @Test
    fun slotsCombineAndKeepTheirColours() {
        prefs.edit().putString(CosmeticSlot.HAIR.itemKey, "sakura")
            .putString(CosmeticSlot.HAT.itemKey, "cat").putString(CosmeticSlot.HAT.colorKey, "black")
            .putString(CosmeticSlot.BACK.itemKey, "angel").apply()
        val o = Cosmetics.outfit(prefs)
        assertEquals(setOf(CosmeticSlot.HAIR, CosmeticSlot.HAT, CosmeticSlot.BACK), o.items.keys)
        assertEquals("sakura" to 0, o.items[CosmeticSlot.HAIR])
        assertEquals(Cosmetics.COLORS.first { it.id == "black" }.color, o.items.getValue(CosmeticSlot.HAT).second)
        assertFalse(o.hatIsAuto)
    }

    @Test
    fun noHatIsDifferentFromTheDefault() {
        prefs.edit().putString(CosmeticSlot.HAT.itemKey, Cosmetics.NONE).apply()
        val o = Cosmetics.outfit(prefs)
        assertFalse(o.hatIsAuto)
        assertTrue(o.items.isEmpty())
    }

    @Test
    fun unknownValuesFallBackToTheDefault() {
        prefs.edit().putString(CosmeticSlot.HAT.itemKey, "gone").putString(CosmeticSlot.FACE.itemKey, Cosmetics.AUTO)
            .putString(CosmeticSlot.NECK.itemKey, "scarf").putString(CosmeticSlot.NECK.colorKey, "gone").apply()
        val o = Cosmetics.outfit(prefs)
        assertTrue(o.hatIsAuto)
        assertEquals(mapOf(CosmeticSlot.NECK to ("scarf" to 0)), o.items)
    }

    @Test
    fun surpriseOutfitIsAlwaysValidAndNeverEmptyHanded() {
        repeat(300) { seed ->
            Cosmetics.shuffle(prefs, Random(seed))
            val o = Cosmetics.outfit(prefs)
            assertTrue(CosmeticSlot.HAT in o.items || CosmeticSlot.HAIR in o.items)
            for ((slot, worn) in o.items) assertNotNull(Cosmetics.find(slot, worn.first))
        }
    }

    @Test
    fun everyItemHasPicturesOfTheRightShape() {
        assertEquals(Cosmetics.ITEMS.size, Cosmetics.ITEMS.map { it.slot to it.id }.toSet().size)
        for (item in Cosmetics.ITEMS) {
            val base = "cos_${item.slot.key}_${item.id}"
            val top = File(pictures, "$base.png")
            assertTrue("$base is missing", top.exists())
            val (w, h) = size(top)
            val s = item.slot
            assertEquals("$base has the wrong shape", (s.right - s.left) / (s.bottom - s.top), w / h.toFloat(), .02f)
            val tint = File(pictures, "${base}_t.png")
            assertEquals("$base tint layer", item.colorable, tint.exists())
            if (tint.exists()) assertEquals(w to h, size(tint))
        }
        val used = Cosmetics.ITEMS.size + Cosmetics.ITEMS.count { it.colorable }
        assertEquals("pictures nobody can wear", used, pictures.listFiles()!!.count { it.name.startsWith("cos_") })
    }

    @Test
    fun everyPoseOfEveryStyleHasASensibleAnchor() {
        for (style in MikuCharacter.STYLES) for (pose in MikuCharacter.POSES.keys) {
            val where = "$style $pose"
            val hat = Cosmetics.place(CosmeticSlot.HAT, style, pose)
            val face = Cosmetics.place(CosmeticSlot.FACE, style, pose)
            val neck = Cosmetics.place(CosmeticSlot.NECK, style, pose)
            for (slot in CosmeticSlot.entries) {
                val p = Cosmetics.place(slot, style, pose)
                assertTrue(where, p.x in .2f..(.85f) && p.y in 0f..(.65f) && p.unit > 0f && abs(p.angle) < 45f)
            }
            assertTrue("$where: hat above face above neck", hat.y < face.y && face.y < neck.y)
            assertTrue("$where: glasses fit the face", face.stretchX in .6f..(1.15f))
        }
    }

    @Test
    fun tallestHatStaysInsideTheWindow() {
        // the window is 1.22 sprites wide, so it reaches 0.11 above the sprite
        for (style in MikuCharacter.STYLES) for (pose in MikuCharacter.POSES.keys) {
            val p = Cosmetics.place(CosmeticSlot.HAT, style, pose)
            assertTrue("$style $pose", p.y + CosmeticSlot.HAT.top * p.unit >= -.115f)
        }
    }
}
