/*
 * WidgetSettings.kt
 * What the home screen widget looks like, kept apart from drawing it
 *
 * The widget settings screen writes five values (opacity, theme, and three show/hide
 * switches). Turning them into an alpha, a card drawable and a set of colours is plain
 * Kotlin, so the JVM unit tests check the same rules the widget applies (see WidgetSettingsTest).
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.widget

import com.jamal2367.urlradio.R

/* The four themes the settings offer. */
enum class WidgetTheme(val key: String) {

    /** The app's dark charcoal, the default - the tone of the player card in the app. */
    DARK("dark"),

    /** The light scheme, for a bright wallpaper. */
    LIGHT("light"),

    /** Pure black, for an AMOLED screen. */
    BLACK("black"),

    /** Charcoal card, with the playing station's own colour on the play button. */
    STATION("station");

    companion object {
        /* An unknown or missing value (a widget from an older build) falls back to the default */
        fun fromKey(key: String?): WidgetTheme = entries.firstOrNull { it.key == key } ?: DARK
    }
}

/**
 * Everything the widget settings screen can change.
 *
 * [opacityPercent] is the card's own opacity - 0 draws the text and buttons straight onto the
 * wallpaper, 100 the plain card. The three switches decide which of the pieces exist at all:
 * the previous / next buttons, the favourite heart, and the second line.
 */
data class WidgetSettings(
    val opacityPercent: Int = DEFAULT_OPACITY_PERCENT,
    val theme: WidgetTheme = WidgetTheme.DARK,
    val showPreviousNext: Boolean = true,
    val showFavorite: Boolean = true,
    val showSubtitle: Boolean = true,
) {

    /* The card's alpha, 0f..1f, from the slider's 0..100 */
    fun cardAlpha(): Float = opacityPercent.coerceIn(MIN_OPACITY_PERCENT, MAX_OPACITY_PERCENT) / 100f

    /* The rounded card behind the content, one drawable per card colour */
    fun cardDrawable(): Int = when (theme) {
        WidgetTheme.DARK, WidgetTheme.STATION -> R.drawable.widget_card_dark
        WidgetTheme.LIGHT -> R.drawable.widget_card_light
        WidgetTheme.BLACK -> R.drawable.widget_card_black
    }

    companion object {

        const val DEFAULT_OPACITY_PERCENT: Int = 90
        const val MIN_OPACITY_PERCENT: Int = 0
        const val MAX_OPACITY_PERCENT: Int = 100

        /* Builds the settings from what storage holds, clamping anything out of range */
        fun of(
            opacityPercent: Int,
            themeKey: String?,
            showPreviousNext: Boolean,
            showFavorite: Boolean,
            showSubtitle: Boolean,
        ): WidgetSettings = WidgetSettings(
            opacityPercent = opacityPercent.coerceIn(MIN_OPACITY_PERCENT, MAX_OPACITY_PERCENT),
            theme = WidgetTheme.fromKey(themeKey),
            showPreviousNext = showPreviousNext,
            showFavorite = showFavorite,
            showSubtitle = showSubtitle,
        )
    }
}

/**
 * The colours one theme draws with.
 *
 * [accent] is the play button's colour - the wash behind its icon and the icon itself.
 * [darkCard] says whether the card is a dark one, which is what tells the play button's icon
 * and the heart how light they have to be to stay visible.
 */
data class WidgetColors(
    val card: Int,
    val title: Int,
    val subtitle: Int,
    val accent: Int,
    val darkCard: Boolean,
) {

    companion object {

        /* The app's own brand colours, from ui/theme/Color.kt */
        private const val BRAND_ACCENT: Int = 0xFFDAE2FF.toInt()

        private val DARK: WidgetColors = WidgetColors(
            card = 0xFF2E3038.toInt(),
            title = 0xFFF4EFF4.toInt(),
            subtitle = 0xFFC5C6D0.toInt(),
            accent = BRAND_ACCENT,
            darkCard = true,
        )

        private val LIGHT: WidgetColors = WidgetColors(
            card = 0xFFFEFBFF.toInt(),
            title = 0xFF1A1B21.toInt(),
            subtitle = 0xFF45464F.toInt(),
            accent = 0xFF495D92.toInt(),
            darkCard = false,
        )

        private val BLACK: WidgetColors = WidgetColors(
            card = 0xFF000000.toInt(),
            title = 0xFFFFFFFF.toInt(),
            subtitle = 0xFFB3B4BD.toInt(),
            accent = BRAND_ACCENT,
            darkCard = true,
        )

        /**
         * The colours for the chosen theme.
         *
         * @param stationColor the playing station's colour (Station.imageColor), or -1 when
         *   the station has none - the station theme then falls back to the brand accent,
         *   which is also what the app's player does with a colourless station.
         */
        fun of(settings: WidgetSettings, stationColor: Int): WidgetColors = when (settings.theme) {
            WidgetTheme.DARK -> DARK
            WidgetTheme.LIGHT -> LIGHT
            WidgetTheme.BLACK -> BLACK
            WidgetTheme.STATION -> DARK.copy(
                accent = readableOn(
                    color = if (stationColor != -1) stationColor else BRAND_ACCENT,
                    darkBackground = true,
                )
            )
        }
    }
}

/* The second line of the widget: what the stream announced, or what the player is doing. */
object WidgetText {

    /**
     * The subtitle under the name, with the same rule the widget always had: the announced
     * title only while playing, and only when it says something the name does not already.
     */
    fun subtitle(
        isPlaying: Boolean,
        title: String,
        name: String,
        playingLabel: String,
        nothingPlayingLabel: String,
    ): String {
        if (!isPlaying) return nothingPlayingLabel
        val announced: String = title.trim()
        return if (announced.isEmpty() || announced == "null" || announced == name) {
            playingLabel
        } else {
            announced
        }
    }
}

/* ---- colour helpers, plain integer maths so the unit tests need no Android ---- */

/* The same colour with a different alpha channel - 0..255 */
fun withAlpha(color: Int, alpha: Int): Int =
    (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

/* Rough perceived brightness, 0 (black) .. 1 (white) */
fun luminance(color: Int): Double {
    val red: Int = (color shr 16) and 0xFF
    val green: Int = (color shr 8) and 0xFF
    val blue: Int = color and 0xFF
    return (0.2126 * red + 0.7152 * green + 0.0722 * blue) / 255.0
}

/*
 * A colour that stays visible on the card it sits on: a dark station colour is lightened on a
 * dark card, and a pale one darkened on a light card. Colours that already read well are
 * returned unchanged, so the station's own tone survives wherever it can.
 */
fun readableOn(color: Int, darkBackground: Boolean): Int {
    val brightness: Double = luminance(color)
    return when {
        darkBackground && brightness < DARK_MIN_BRIGHTNESS -> mix(
            color,
            towards = 0xFFFFFFFF.toInt(),
            amount = ((DARK_MIN_BRIGHTNESS - brightness) / DARK_MIN_BRIGHTNESS * MAX_MIX).toFloat(),
        )
        !darkBackground && brightness > LIGHT_MAX_BRIGHTNESS -> mix(
            color,
            towards = 0xFF000000.toInt(),
            amount = ((brightness - LIGHT_MAX_BRIGHTNESS) / (1.0 - LIGHT_MAX_BRIGHTNESS) * MAX_MIX).toFloat(),
        )
        else -> color
    }
}

/* How far a colour may be pushed toward white / black - short of wiping the station's tone */
private const val MAX_MIX: Double = 0.75
private const val DARK_MIN_BRIGHTNESS: Double = 0.45
private const val LIGHT_MAX_BRIGHTNESS: Double = 0.65

private fun mix(color: Int, towards: Int, amount: Float): Int {
    val ratio: Float = amount.coerceIn(0f, 1f)
    val red: Int = blend((color shr 16) and 0xFF, (towards shr 16) and 0xFF, ratio)
    val green: Int = blend((color shr 8) and 0xFF, (towards shr 8) and 0xFF, ratio)
    val blue: Int = blend(color and 0xFF, towards and 0xFF, ratio)
    return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
}

private fun blend(from: Int, to: Int, ratio: Float): Int =
    (from + (to - from) * ratio).toInt().coerceIn(0, 255)
