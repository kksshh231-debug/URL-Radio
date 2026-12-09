/*
 * WidgetSettingsTest.kt
 * The rules behind the widget settings, checked without a device
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSettingsTest {

    @Test
    fun `an unconfigured widget is a ninety percent dark card with everything shown`() {
        val settings = WidgetSettings.of(
            opacityPercent = 90,
            themeKey = null,
            showPreviousNext = true,
            showFavorite = true,
            showSubtitle = true,
        )
        assertEquals(90, settings.opacityPercent)
        assertEquals(WidgetSettings.DEFAULT_OPACITY_PERCENT, settings.opacityPercent)
        assertEquals(WidgetTheme.DARK, settings.theme)
        assertTrue(settings.showPreviousNext)
        assertTrue(settings.showFavorite)
        assertTrue(settings.showSubtitle)
        assertEquals(0.9f, settings.cardAlpha(), 0.001f)
    }

    @Test
    fun `an opacity outside the slider's range is pulled back into it`() {
        val tooHigh = WidgetSettings.of(150, "dark", true, true, true)
        val tooLow = WidgetSettings.of(-20, "dark", true, true, true)
        assertEquals(WidgetSettings.MAX_OPACITY_PERCENT, tooHigh.opacityPercent)
        assertEquals(WidgetSettings.MIN_OPACITY_PERCENT, tooLow.opacityPercent)
        assertEquals(1f, tooHigh.cardAlpha(), 0.001f)
        assertEquals(0f, tooLow.cardAlpha(), 0.001f)
    }

    @Test
    fun `the slider's ends are a see-through card and a solid one`() {
        assertEquals(0f, WidgetSettings(opacityPercent = 0).cardAlpha(), 0.001f)
        assertEquals(0.5f, WidgetSettings(opacityPercent = 50).cardAlpha(), 0.001f)
        assertEquals(1f, WidgetSettings(opacityPercent = 100).cardAlpha(), 0.001f)
    }

    @Test
    fun `a theme key is read back, and an unknown one means the default`() {
        assertEquals(WidgetTheme.DARK, WidgetTheme.fromKey(null))
        assertEquals(WidgetTheme.DARK, WidgetTheme.fromKey(""))
        assertEquals(WidgetTheme.DARK, WidgetTheme.fromKey("something-else"))
        for (theme in WidgetTheme.entries) {
            assertEquals(theme, WidgetTheme.fromKey(theme.key))
        }
        assertEquals(WidgetTheme.BLACK, WidgetSettings.of(90, "black", true, true, true).theme)
    }

    @Test
    fun `every theme draws its own card`() {
        val dark = WidgetSettings.of(90, WidgetTheme.DARK.key, true, true, true).cardDrawable()
        val light = WidgetSettings.of(90, WidgetTheme.LIGHT.key, true, true, true).cardDrawable()
        val black = WidgetSettings.of(90, WidgetTheme.BLACK.key, true, true, true).cardDrawable()
        // the station theme keeps the dark card and moves the accent to the station's colour
        val station = WidgetSettings.of(90, WidgetTheme.STATION.key, true, true, true).cardDrawable()
        assertNotEquals(dark, light)
        assertNotEquals(dark, black)
        assertNotEquals(light, black)
        assertEquals(dark, station)
    }

    @Test
    fun `each theme has its own tint, and the dark one is the app's brand accent`() {
        val dark = WidgetColors.of(WidgetSettings(theme = WidgetTheme.DARK), stationColor = -1)
        val light = WidgetColors.of(WidgetSettings(theme = WidgetTheme.LIGHT), stationColor = -1)
        val black = WidgetColors.of(WidgetSettings(theme = WidgetTheme.BLACK), stationColor = -1)

        assertEquals(0xFFDAE2FF.toInt(), dark.accent)
        assertNotEquals(dark.accent, light.accent)
        assertNotEquals(dark.title, light.title)
        assertTrue(dark.darkCard)
        assertTrue(!light.darkCard)
        assertTrue(black.darkCard)
        assertEquals(0xFF000000.toInt(), black.card)
    }

    @Test
    fun `the station theme uses the station's colour, and the brand accent without one`() {
        val station = WidgetSettings(theme = WidgetTheme.STATION)
        val withoutColour = WidgetColors.of(station, stationColor = -1)
        assertEquals(0xFFDAE2FF.toInt(), withoutColour.accent)

        // a bright station colour needs no help on the dark card
        val bright = WidgetColors.of(station, stationColor = 0xFF63D2FF.toInt())
        assertEquals(0xFF63D2FF.toInt(), bright.accent)

        // a very dark one is lightened so the play button stays visible
        val veryDark = WidgetColors.of(station, stationColor = 0xFF101010.toInt())
        assertTrue(luminance(veryDark.accent) > luminance(0xFF101010.toInt()))
        assertTrue(luminance(veryDark.accent) >= 0.3)

        // the card stays the dark one, only the accent moves
        assertEquals(0xFF2E3038.toInt(), WidgetColors.of(station, stationColor = 0xFF63D2FF.toInt()).card)
    }

    @Test
    fun `the second line follows the player, not just a stored title`() {
        val playing = "Playing"
        val nothing = "Not playing"
        assertEquals(
            nothing,
            WidgetText.subtitle(isPlaying = false, title = "Some song", name = "KBS", playingLabel = playing, nothingPlayingLabel = nothing),
        )
        assertEquals(
            playing,
            WidgetText.subtitle(isPlaying = true, title = "", name = "KBS", playingLabel = playing, nothingPlayingLabel = nothing),
        )
        assertEquals(
            playing,
            WidgetText.subtitle(isPlaying = true, title = "KBS", name = "KBS", playingLabel = playing, nothingPlayingLabel = nothing),
        )
        assertEquals(
            playing,
            WidgetText.subtitle(isPlaying = true, title = "null", name = "KBS", playingLabel = playing, nothingPlayingLabel = nothing),
        )
        assertEquals(
            "Some song",
            WidgetText.subtitle(isPlaying = true, title = "  Some song ", name = "KBS", playingLabel = playing, nothingPlayingLabel = nothing),
        )
    }

    @Test
    fun `an alpha is written into a colour without touching its tone`() {
        val color = 0xFF204060.toInt()
        assertEquals(0x80204060.toInt(), withAlpha(color, 128))
        assertEquals(0x00204060, withAlpha(color, 0))
        assertEquals(0xFF204060.toInt(), withAlpha(color, 255))
        // out of range values are clamped rather than wrapping around
        assertEquals(0xFF204060.toInt(), withAlpha(color, 999))
        assertEquals(0x00204060, withAlpha(color, -5))
    }

    @Test
    fun `a colour is only changed when it would disappear on its card`() {
        // a readable colour is left exactly as it is, on either card
        val mid = 0xFF7F7F7F.toInt()
        assertEquals(mid, readableOn(mid, darkBackground = true))
        assertEquals(mid, readableOn(mid, darkBackground = false))

        // white on a dark card, black on a light one: nothing to fix
        assertEquals(0xFFFFFFFF.toInt(), readableOn(0xFFFFFFFF.toInt(), darkBackground = true))
        assertEquals(0xFF000000.toInt(), readableOn(0xFF000000.toInt(), darkBackground = false))

        // a dark colour on a dark card is lightened, and a pale one on a white card darkened
        assertTrue(luminance(readableOn(0xFF151515.toInt(), darkBackground = true)) > luminance(0xFF151515.toInt()))
        assertTrue(luminance(readableOn(0xFFF2F2F2.toInt(), darkBackground = false)) < luminance(0xFFF2F2F2.toInt()))
    }
}
