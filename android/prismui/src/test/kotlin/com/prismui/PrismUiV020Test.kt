package com.prismui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import com.prismui.icons.Glyphs
import com.prismui.navigation.NavigatorState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PrismUiV020Test {

    @Test
    fun seededColorSchemePopulatesStatusAndGlyphFills() {
        val vividLight = seededColorScheme(Color(0xFF007AFF), Brightness.Light, ColorStyle.Vivid)
        val vividDark = seededColorScheme(Color(0xFF007AFF), Brightness.Dark, ColorStyle.Vivid)
        val softLight = seededColorScheme(Color(0xFF007AFF), Brightness.Light, ColorStyle.Soft)

        assertEquals(StatusFills.vivid(Brightness.Light), vividLight.statusFills)
        assertEquals(StatusFills.vivid(Brightness.Dark), vividDark.statusFills)
        assertNotEquals(vividLight.statusFills, softLight.statusFills)

        for (tone in GlyphTone.entries) {
            val (plate, icon) = vividLight.glyphFills.of(tone)
            assertTrue(plate.alpha > 0f)
            assertTrue(icon.alpha > 0f)
        }
        val (connPlate, connIcon) = vividLight.glyphFills.of(GlyphTone.Connection)
        assertEquals(vividLight.primary, connPlate)
        assertEquals(vividLight.onPrimary, connIcon)
    }

    @Test
    fun pureBlackZeroesDarkSurfaceAndKeepsLightUnchanged() {
        val light = seededColorScheme(Color(0xFF007AFF), Brightness.Light)
        val dark = seededColorScheme(Color(0xFF007AFF), Brightness.Dark)
        assertEquals(light, light.toPureBlack(true))
        val black = dark.toPureBlack(true)
        assertEquals(Colors.Black, black.surface)
        assertEquals(Colors.Black, black.surfaceContainerLowest)
        assertEquals(dark.glyphFills, black.glyphFills)
        assertEquals(dark.statusFills, black.statusFills)
    }

    @Test
    fun themeElevatedIsDerivedAndIdempotent() {
        val dark = seededColorScheme(Color(0xFF007AFF), Brightness.Dark)
        val base = ThemeData(colorScheme = dark)
        val elevated = base.elevated
        assertNotEquals(base.colorScheme.surface, elevated.colorScheme.surface)
        assertEquals(dark.surfaceContainer, elevated.colorScheme.surface)
        assertSame(elevated, elevated.elevated)

        val light = seededColorScheme(Color(0xFF007AFF), Brightness.Light)
        val lightTheme = ThemeData(colorScheme = light)
        assertEquals(light, lightTheme.elevated.colorScheme)
    }

    @Test
    fun focusRingRingsPrimaryFillInOnSurface() {
        val cs = seededColorScheme(Color(0xFF007AFF), Brightness.Light)
        val onPrimary = focusRingSide(cs, fill = cs.primary)
        val onNeutral = focusRingSide(cs, fill = cs.surfaceContainer)
        assertEquals(cs.onSurface, onPrimary.color)
        assertEquals(cs.primary, onNeutral.color)
    }

    @Test
    fun iconButtonDataResolvesSelectedGlyphAndFallback() {
        val plain = IconButtonData(glyph = Glyphs.more, onPressed = {})
        assertEquals(Glyphs.more, plain.resolveGlyph(selectedFallback = Glyphs.check))

        val selectedDefault = IconButtonData(glyph = Glyphs.more, isSelected = true, onPressed = {})
        assertEquals(Glyphs.check, selectedDefault.resolveGlyph(selectedFallback = Glyphs.check))
        assertEquals(Glyphs.more, selectedDefault.resolveGlyph())

        val selectedCustom = IconButtonData(
            glyph = Glyphs.more,
            selectedGlyph = Glyphs.close,
            isSelected = true,
            onPressed = {},
        )
        assertEquals(Glyphs.close, selectedCustom.resolveGlyph(selectedFallback = Glyphs.check))
    }

    @Test
    fun focusMovedByKeyCountsSpaceAndArrowsOnlyOutsideEditableText() {
        assertTrue(shouldSetFocusMovedByKey(Key.Tab, editingText = true))
        assertTrue(shouldSetFocusMovedByKey(Key.Enter, editingText = true))
        assertTrue(shouldSetFocusMovedByKey(Key.Spacebar, editingText = false))
        assertTrue(shouldSetFocusMovedByKey(Key.DirectionDown, editingText = false))
        assertFalse(shouldSetFocusMovedByKey(Key.Spacebar, editingText = true))
        assertFalse(shouldSetFocusMovedByKey(Key.DirectionDown, editingText = true))
    }

    @Test
    fun keyboardDepartureAndGlideRunCriticallyDampedWithoutOvershoot() {
        var typing = true
        val departure = KeyboardDeparture { typing }
        departure.keyboardIs(280.0)
        assertFalse(departure.isLeaving)

        typing = false
        departure.onFocusChanged()
        assertTrue(departure.isLeaving)

        // Glide monotonically from 500 -> 220 without ever crossing below 220.
        val glide = DepartureGlide()
        glide.begin(500.0)
        var prev = 500.0
        for (ms in 16L..600L step 16L) {
            val pos = glide.at(220.0, ms * 1_000_000L)
            assertTrue("Expected monotonic descent: $pos <= $prev", pos <= prev + 1e-6)
            assertTrue("Expected no overshoot below target: $pos >= 220.0", pos >= 220.0 - 1e-6)
            prev = pos
        }
        assertTrue(glide.isAt(220.0))

        // Once the Android IME inset actually reaches 0, leaving clears.
        departure.keyboardIs(0.0)
        assertFalse(departure.isLeaving)
    }

    @Test
    fun snapSheetGlidesOnKeyboardDepartureUnlessHeldByDrag() {
        val nav = NavigatorState(CoroutineScope(Dispatchers.Unconfined))
        val route = SnapSheetRoute<Unit>(builder = {}, sheetBarrierColor = Colors.Black, detents = listOf(0.5, 0.9))
        nav.addInitial(route)

        var typing = true
        val departure = KeyboardDeparture { typing }
        val model = SheetModel(route).also { it.departure = departure }

        // Sheet open with keyboard up (300dp).
        model.beginLayout(available = 800.0, width = 400.0, keyboard = 300.0, nowNanos = 0L)
        val heightWithKeyboard = model.height + 300.0

        // Focus leaves text field before Android lowers keyboard inset.
        typing = false
        departure.onFocusChanged()
        model.departed()
        assertTrue(model.gliding)

        // Even while Android still reports keyboard = 300dp, sheet glides smoothly toward 400dp (0.5 * 800).
        model.beginLayout(available = 800.0, width = 400.0, keyboard = 300.0, nowNanos = 16_000_000L)
        model.beginLayout(available = 800.0, width = 400.0, keyboard = 300.0, nowNanos = 116_000_000L)
        val midHeight = model.height
        assertTrue(midHeight < heightWithKeyboard)
        assertTrue(midHeight > 400.0)

        // Once spring finishes and keyboard inset reaches 0, sheet rests at 400dp.
        model.beginLayout(available = 800.0, width = 400.0, keyboard = 0.0, nowNanos = 800_000_000L)
        assertFalse(model.gliding)
        assertEquals(400.0, model.height, 0.5)
    }
}
