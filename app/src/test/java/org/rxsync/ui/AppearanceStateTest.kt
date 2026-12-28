package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.ThemeOverride

/** Поправки темы в блоке «Внешний вид»: галки и ползунки меняют только своё поле. */
class AppearanceStateTest {

    @Test
    fun mono_off_resets_statusesColored() {
        val o = ThemeOverride(mono = true, statusesColored = true)
        val off = AppearanceState.setMono(o, false)
        assertEquals(false, off.mono)
        assertNull(off.statusesColored)
        val on = AppearanceState.setMono(ThemeOverride(mono = false, statusesColored = false), true)
        assertEquals(true, on.mono)
        assertEquals(false, on.statusesColored)
    }

    @Test
    fun statusesColored_sets_flag() {
        assertEquals(true, AppearanceState.setStatusesColored(ThemeOverride(), true).statusesColored)
        assertEquals(false, AppearanceState.setStatusesColored(ThemeOverride(), false).statusesColored)
    }

    @Test
    fun stripes_on_takes_saved_or_defaults() {
        val on = AppearanceState.setStripes(ThemeOverride(), true)
        assertEquals(true, on.stripesOn)
        assertEquals(4, on.stripesStep)
        assertEquals(10, on.stripesAlpha)
        val kept = AppearanceState.setStripes(ThemeOverride(stripesStep = 7, stripesAlpha = 25), true)
        assertEquals(7, kept.stripesStep)
        assertEquals(25, kept.stripesAlpha)
        // Значения вне пределов поджимаются: шаг 1–10, яркость 0–30.
        val clamped = AppearanceState.setStripes(ThemeOverride(stripesStep = 99, stripesAlpha = 99), true)
        assertEquals(10, clamped.stripesStep)
        assertEquals(30, clamped.stripesAlpha)
        assertEquals(false, AppearanceState.setStripes(on, false).stripesOn)
    }

    @Test
    fun stripesValues_clamped() {
        val v = AppearanceState.setStripesValues(ThemeOverride(), 0, 100)
        assertEquals(true, v.stripesOn)
        assertEquals(1, v.stripesStep)
        assertEquals(30, v.stripesAlpha)
        val v2 = AppearanceState.setStripesValues(ThemeOverride(), 5, 12)
        assertEquals(5, v2.stripesStep)
        assertEquals(12, v2.stripesAlpha)
    }

    @Test
    fun gradient_on_is_card_only_and_off_clears_both() {
        val on = AppearanceState.setGradient(ThemeOverride(), true, 40, 90)
        assertEquals(true, on.gradientOn)
        assertEquals(true, on.gradientCard)
        assertEquals(false, on.gradientBg)
        assertEquals(40, on.gradientStrength)
        assertEquals(90, on.gradientAngle)
        val off = AppearanceState.setGradient(on, false, 40, 90)
        assertEquals(false, off.gradientOn)
        assertEquals(false, off.gradientCard)
        assertEquals(false, off.gradientBg)
    }

    @Test
    fun gradientValues_clamped() {
        val v = AppearanceState.setGradientValues(ThemeOverride(), card = false, bg = true, strength = 0, angle = 400)
        assertEquals(true, v.gradientOn)
        assertEquals(false, v.gradientCard)
        assertEquals(true, v.gradientBg)
        assertEquals(5, v.gradientStrength)
        assertEquals(360, v.gradientAngle)
        val v2 = AppearanceState.setGradientValues(ThemeOverride(), card = true, bg = false, strength = 55, angle = 180)
        assertEquals(55, v2.gradientStrength)
        assertEquals(180, v2.gradientAngle)
    }

    @Test
    fun accent_toggles_both_folders_and_tags() {
        val on = AppearanceState.setAccent(ThemeOverride(), true)
        assertTrue(on.folderAccent!!)
        assertTrue(on.tagAccent!!)
        val off = AppearanceState.setAccent(on, false)
        assertFalse(off.folderAccent!!)
        assertFalse(off.tagAccent!!)
    }

    @Test
    fun accentBrightness_clamped() {
        val v = AppearanceState.setAccentBrightness(ThemeOverride(), 500)
        assertTrue(v.folderAccent!!)
        assertTrue(v.tagAccent!!)
        assertEquals(100, v.tagBorder)
        assertEquals(-100, AppearanceState.setAccentBrightness(ThemeOverride(), -500).tagBorder)
        assertEquals(20, AppearanceState.setAccentBrightness(ThemeOverride(), 20).tagBorder)
    }

    @Test
    fun cardTransparency_roundTrip() {
        assertEquals(100, AppearanceState.cardAlphaFor(0))
        assertEquals(0, AppearanceState.cardAlphaFor(100))
        assertEquals(0, AppearanceState.cardAlphaFor(500))
        assertEquals(60, AppearanceState.cardAlphaFor(40))
        assertEquals(40, AppearanceState.transparencyFor(60))
        assertEquals(100, AppearanceState.transparencyFor(-5))
        assertEquals(0, AppearanceState.transparencyFor(150))
    }
}
