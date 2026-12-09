/*
 * RadioWidget.kt
 * The home screen widget: the app's mini player, on the home screen
 *
 * One rounded card, the station's or podcast's picture on the left, the name and the current
 * title beside it, and the accent-coloured play / stop button on the right - the same pieces,
 * in the same places, as the player bar at the bottom of the app. What the widget settings
 * (see WidgetSettings) allow is switched on and off here: the card's opacity and colours, the
 * previous / next buttons, the favourite heart, and the second line.
 *
 * PlayerService pushes every change (station, playing or not, title) through update(). When the
 * launcher asks on its own - the widget was just placed, resized, or the device restarted - the
 * widget reads the same from the saved player state; when a setting changes, refresh() draws
 * every placed widget again from what the player last reported.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.jamal2367.urlradio.Keys
import com.jamal2367.urlradio.MainActivity
import com.jamal2367.urlradio.PlayerService
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.core.Station
import com.jamal2367.urlradio.helpers.CollectionHelper
import com.jamal2367.urlradio.helpers.FileHelper
import com.jamal2367.urlradio.helpers.PreferencesHelper


class RadioWidget : AppWidgetProvider() {

    /* The launcher asks for content: the widget was placed, or the device restarted */
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val playback: Playback = last ?: savedPlayback(context)
        appWidgetManager.updateAppWidget(appWidgetIds, buildViews(context, playback))
    }


    /*
     * The widget was dragged to another size. Redrawing here rather than on the next player
     * update keeps the card and its rounded corners right under the finger.
     */
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        appWidgetManager.updateAppWidget(appWidgetId, buildViews(context, last ?: savedPlayback(context)))
    }


    companion object {

        private const val REQUEST_CODE_OPEN = 5001
        private const val REQUEST_CODE_TOGGLE = 5002
        private const val REQUEST_CODE_PREVIOUS = 5003
        private const val REQUEST_CODE_NEXT = 5004
        private const val REQUEST_CODE_FAVORITE = 5005

        /* The picture the widget draws into a bitmap: 168 px stays crisp at 56dp on a xxhdpi screen */
        private const val LOGO_SIZE_PX = 168

        /* Text sizes: with the second line, and the name on its own when it is switched off */
        private const val NAME_TEXT_SIZE_SP = 16f
        private const val NAME_ONLY_TEXT_SIZE_SP = 20f
        private const val SUBTITLE_TEXT_SIZE_SP = 13f

        private const val PLAY_BUTTON_DP = 46
        private const val STEP_BUTTON_DP = 34

        /* The arrows sit inside their touch square at the play button's own icon size */
        private const val STEP_ICON_FILL = 0.7f
        private const val HEART_DP = 24

        /* An unstarred heart is drawn faint, so a starred one stands out against it */
        private const val HEART_UNSTARRED_ALPHA = 140

        /*
         * What the player last reported, kept in memory: the widget settings screen redraws the
         * widgets without going through the player, and a podcast episode cannot be looked up
         * in the collection the way a station can.
         */
        @Volatile
        private var last: Playback? = null


        /* The state one drawing is made from */
        private data class Playback(
            val station: Station?,
            val isPlaying: Boolean,
            val title: String,
            val isPodcast: Boolean,
        )


        /* Shows the given state in every placed widget - called by PlayerService */
        fun update(context: Context, station: Station?, isPlaying: Boolean, title: String, isPodcast: Boolean = false) {
            val playback = Playback(station, isPlaying, title, isPodcast)
            last = playback
            val manager: AppWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val ids: IntArray = manager.getAppWidgetIds(ComponentName(context, RadioWidget::class.java))
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, buildViews(context, playback))
        }


        /*
         * Draws every placed widget again with the state the player last reported (or the saved
         * one) - what a change of the widget settings ends with, so a widget already on the home
         * screen changes without being removed and placed again.
         */
        fun refresh(context: Context) {
            val manager: AppWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val ids: IntArray = manager.getAppWidgetIds(ComponentName(context, RadioWidget::class.java))
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, buildViews(context, last ?: savedPlayback(context)))
        }


        /* The state to draw after a restart, from what the player saved */
        private fun savedPlayback(context: Context): Playback {
            val uuid: String = PreferencesHelper.loadLastPlayedStationUuid()
            val isPodcast: Boolean = uuid.startsWith(Keys.PODCAST_MEDIA_ID_PREFIX)
            val collection = FileHelper.readCollection(context)
            val station: Station? = collection.stations.takeIf { it.isNotEmpty() && !isPodcast }
                ?.let { CollectionHelper.getStation(collection, uuid) }
            val title: String = PreferencesHelper.loadMetadataHistory().lastOrNull().orEmpty()
            return Playback(station, PreferencesHelper.loadIsPlaying(), title, isPodcast)
        }


        private fun buildViews(context: Context, playback: Playback): RemoteViews {
            val settings: WidgetSettings = PreferencesHelper.loadWidgetSettings()
            val station: Station? = playback.station
            val colors: WidgetColors = WidgetColors.of(settings, station?.imageColor ?: -1)
            val name: String = station?.let { CollectionHelper.nameWithoutTags(it.name).ifEmpty { it.name } }.orEmpty()

            val views = RemoteViews(context.packageName, R.layout.widget_player)
            val openApp: PendingIntent = openApp(context)
            views.setOnClickPendingIntent(R.id.widget_root, openApp)
            views.setOnClickPendingIntent(R.id.widget_logo, openApp)

            // the card's own colour and opacity
            views.setInt(R.id.widget_card, "setBackgroundResource", settings.cardDrawable())
            views.setFloat(R.id.widget_card, "setAlpha", settings.cardAlpha())
            views.setTextColor(R.id.widget_station, colors.title)
            views.setTextColor(R.id.widget_title, colors.subtitle)

            // nothing to play yet: the app's name, a hint, and a button that opens the app
            if (station == null || name.isEmpty()) {
                drawName(views, context.getString(R.string.app_name), settings, colors, forceSubtitle = true)
                views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_no_station))
                views.setImageViewResource(R.id.widget_logo, R.drawable.ic_default_station_image_72dp)
                drawPlayButton(views, context, colors, isPlaying = false)
                views.setOnClickPendingIntent(R.id.widget_play, openApp)
                hideSteps(views)
                hideFavorite(views)
                return views
            }

            drawName(views, name, settings, colors)
            if (settings.showSubtitle) drawSubtitle(views, context, playback, name)

            // the picture: a station's logo from the device, a podcast's cover from the internet
            val picture: Bitmap? = logo(context, station)
            if (picture != null) views.setImageViewBitmap(R.id.widget_logo, picture)
            else views.setImageViewResource(R.id.widget_logo, R.drawable.ic_default_station_image_72dp)

            drawPlayButton(views, context, colors, playback.isPlaying)
            views.setOnClickPendingIntent(R.id.widget_play, toggle(context, playback.isPlaying))

            // previous / next steps through stations, or through the podcast feed's episodes;
            // the heart stars a station, and a subscription is not starred from a widget
            if (settings.showPreviousNext) {
                drawSteps(views, context, colors, playback.isPlaying)
            } else {
                hideSteps(views)
            }

            if (settings.showFavorite && !playback.isPodcast) {
                drawFavorite(views, context, station, colors)
            } else {
                hideFavorite(views)
            }

            return views
        }


        /* The name, and under it the announced title - or the name alone, larger, when that is off */
        private fun drawName(
            views: RemoteViews,
            name: String,
            settings: WidgetSettings,
            colors: WidgetColors,
            /* the hint under the app's name is shown even when the second line is switched off */
            forceSubtitle: Boolean = false,
        ) {
            views.setTextViewText(R.id.widget_station, name)
            views.setTextColor(R.id.widget_station, colors.title)
            views.setTextColor(R.id.widget_title, colors.subtitle)
            if (!settings.showSubtitle && !forceSubtitle) {
                views.setViewVisibility(R.id.widget_title, View.GONE)
                views.setTextViewTextSize(R.id.widget_station, TypedValue.COMPLEX_UNIT_SP, NAME_ONLY_TEXT_SIZE_SP)
                views.setInt(R.id.widget_station, "setMaxLines", 2)
                return
            }
            views.setViewVisibility(R.id.widget_title, View.VISIBLE)
            views.setTextViewTextSize(R.id.widget_station, TypedValue.COMPLEX_UNIT_SP, NAME_TEXT_SIZE_SP)
            views.setInt(R.id.widget_station, "setMaxLines", 1)
            views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, SUBTITLE_TEXT_SIZE_SP)
        }


        /* The second line: what the stream announced, or what the player is doing */
        private fun drawSubtitle(views: RemoteViews, context: Context, playback: Playback, name: String) {
            views.setTextViewText(
                R.id.widget_title,
                WidgetText.subtitle(
                    isPlaying = playback.isPlaying,
                    title = playback.title,
                    name = name,
                    playingLabel = context.getString(R.string.widget_playing),
                    nothingPlayingLabel = context.getString(R.string.widget_nothing_playing),
                )
            )
        }


        /* The round play / stop button in the theme's accent colour */
        private fun drawPlayButton(views: RemoteViews, context: Context, colors: WidgetColors, isPlaying: Boolean) {
            views.setImageViewBitmap(
                R.id.widget_play,
                WidgetImages.playButton(
                    context = context,
                    iconRes = R.drawable.ic_widget_play_24dp,
                    colors = colors,
                    isPlaying = isPlaying,
                    sizeDp = PLAY_BUTTON_DP,
                )
            )
            views.setContentDescription(R.id.widget_play, context.getString(R.string.descr_player_playback_button))
        }


        private fun drawSteps(views: RemoteViews, context: Context, colors: WidgetColors, isPlaying: Boolean) {
            views.setViewVisibility(R.id.widget_previous, View.VISIBLE)
            views.setViewVisibility(R.id.widget_next, View.VISIBLE)
            views.setImageViewBitmap(
                R.id.widget_previous,
                WidgetImages.icon(context, R.drawable.ic_chevron_left_24dp, colors.subtitle, STEP_BUTTON_DP, STEP_ICON_FILL)
            )
            views.setImageViewBitmap(
                R.id.widget_next,
                WidgetImages.icon(context, R.drawable.ic_chevron_right_24dp, colors.subtitle, STEP_BUTTON_DP, STEP_ICON_FILL)
            )
            views.setOnClickPendingIntent(
                R.id.widget_previous,
                step(context, Keys.ACTION_WIDGET_PREVIOUS, REQUEST_CODE_PREVIOUS, isPlaying)
            )
            views.setOnClickPendingIntent(
                R.id.widget_next,
                step(context, Keys.ACTION_WIDGET_NEXT, REQUEST_CODE_NEXT, isPlaying)
            )
        }


        /* The heart on the picture's corner: filled in the accent when the station is starred */
        private fun drawFavorite(views: RemoteViews, context: Context, station: Station, colors: WidgetColors) {
            views.setViewVisibility(R.id.widget_favorite, View.VISIBLE)
            views.setImageViewBitmap(
                R.id.widget_favorite,
                WidgetImages.icon(
                    context = context,
                    iconRes = R.drawable.ic_favorite_24dp,
                    color = if (station.starred) colors.accent else withAlpha(colors.subtitle, HEART_UNSTARRED_ALPHA),
                    sizeDp = HEART_DP,
                )
            )
            views.setContentDescription(
                R.id.widget_favorite,
                context.getString(
                    if (station.starred) R.string.descr_widget_favorite_button_on
                    else R.string.descr_widget_favorite_button
                )
            )
            views.setOnClickPendingIntent(R.id.widget_favorite, favorite(context))
        }


        private fun hideSteps(views: RemoteViews) {
            views.setViewVisibility(R.id.widget_previous, View.GONE)
            views.setViewVisibility(R.id.widget_next, View.GONE)
        }


        private fun hideFavorite(views: RemoteViews) {
            views.setViewVisibility(R.id.widget_favorite, View.GONE)
        }


        /* A station logo from the device; a podcast cover fetched once and then drawn from cache */
        private fun logo(context: Context, station: Station): Bitmap? {
            val image: String = station.smallImage.ifEmpty { station.image }
            if (image.isEmpty()) return null
            if (WidgetImages.Cover.isRemote(image)) {
                WidgetImages.Cover.cached(context, image, LOGO_SIZE_PX)?.let { return it }
                WidgetImages.Cover.fetch(context, image, LOGO_SIZE_PX) { refresh(context) }
                return null
            }
            return WidgetImages.localLogo(context, image, LOGO_SIZE_PX)
        }


        private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )


        private fun toggle(context: Context, isPlaying: Boolean): PendingIntent = command(
            context = context,
            intent = Intent(context, PlayerService::class.java).setAction(Keys.ACTION_TOGGLE_PLAYBACK),
            requestCode = REQUEST_CODE_TOGGLE,
            foreground = !isPlaying,
        )


        /* Previous / next: a step through the collection, or through the episode's feed */
        private fun step(context: Context, action: String, requestCode: Int, isPlaying: Boolean): PendingIntent =
            command(
                context = context,
                intent = Intent(context, PlayerService::class.java).setAction(action),
                requestCode = requestCode,
                foreground = !isPlaying,
            )


        /* The heart stars the playing station - nothing has to start playing for that */
        private fun favorite(context: Context): PendingIntent = command(
            context = context,
            intent = Intent(context, PlayerService::class.java).setAction(Keys.ACTION_WIDGET_FAVORITE),
            requestCode = REQUEST_CODE_FAVORITE,
            foreground = false,
        )


        /*
         * Starting playback has to bring the service up as a foreground service, which a tap on
         * a widget is allowed to do. While something plays the service is in the foreground
         * already, and a plain start command is all it takes.
         */
        private fun command(context: Context, intent: Intent, requestCode: Int, foreground: Boolean): PendingIntent {
            val flags: Int = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            return if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(context, requestCode, intent, flags)
            } else {
                PendingIntent.getService(context, requestCode, intent, flags)
            }
        }
    }
}
