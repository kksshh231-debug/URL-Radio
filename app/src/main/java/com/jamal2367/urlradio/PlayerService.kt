/*
 * PlayerService.kt
 * Implements the PlayerService class
 * PlayerService is URLRadio's foreground service that plays radio station audio
 *
 * This file is part of
 * TRANSISTOR - Radio App for Android
 *
 * Copyright (c) 2015-22 - Y20K.org
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */


package com.jamal2367.urlradio

import android.app.PendingIntent
import android.app.TaskStackBuilder
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.jamal2367.urlradio.core.Collection
import com.jamal2367.urlradio.core.Station
import androidx.core.net.toUri
import com.jamal2367.urlradio.helpers.AudioHelper
import com.jamal2367.urlradio.helpers.CollectionChanges
import com.jamal2367.urlradio.helpers.CollectionHelper
import com.jamal2367.urlradio.helpers.FileHelper
import com.jamal2367.urlradio.helpers.NowPlaying
import com.jamal2367.urlradio.helpers.PreferencesHelper
import com.jamal2367.urlradio.podcast.PodcastAudioAddress
import com.jamal2367.urlradio.podcast.PodcastEpisode
import com.jamal2367.urlradio.podcast.PodcastLibrary
import com.jamal2367.urlradio.podcast.PodcastProgressRepository
import com.jamal2367.urlradio.podcast.PodcastStore
import com.jamal2367.urlradio.recording.StreamRecorder
import com.jamal2367.urlradio.widget.requestTileUpdate
import com.jamal2367.urlradio.widget.RadioTileState
import com.jamal2367.urlradio.widget.RadioWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/*
 * PlayerService class
 */
@UnstableApi
class PlayerService : MediaLibraryService() {

    /*
     * Value of MediaBrowserServiceCompat.BrowserRoot.EXTRA_RECENT, inlined so the app does
     * not need the legacy androidx.media library for a single string constant. The system
     * passes this when it asks for a resumable item after a reboot.
     */
    private val extraRecent: String = "android.service.media.extra.RECENT"

    /* Define log tag */
    private val tag: String = PlayerService::class.java.simpleName

    /* Main class variables */
    private lateinit var player: Player
    private lateinit var mediaLibrarySession: MediaLibrarySession
    private lateinit var sleepTimer: CountDownTimer
    var sleepTimerTimeRemaining: Long = 0L
    private var sleepTimerEndTime: Long = 0L
    private val librarySessionCallback = CustomMediaLibrarySessionCallback()
    // Lives as long as the service does. onDestroy cancels it, which is what takes the place
    // of unregistering the broadcast receiver this replaced.
    private val serviceScope = CoroutineScope(SupervisorJob() + Main)

    private var collection: Collection = Collection()
    private lateinit var metadataHistory: MutableList<String>
    private var bufferSizeMultiplier: Int = PreferencesHelper.loadBufferSizeMultiplier()
    private var playbackRestartCounter: Int = 0
    private var playLastStation: Boolean = false
    private var chip: String? = null // the tag tab (or voice tag) the station was played from
    private var manuallyCancelledSleepTimer = false
    private lateinit var recorder: StreamRecorder
    // set while a recording runs with a timer: when it ends (SystemClock.elapsedRealtime)
    private var recordingEndsAt: Long = 0L
    private val recordingTimerHandler = Handler(Looper.getMainLooper())
    private val recordingTimerRunnable = Runnable { stopRecording() }
    // writes where a podcast episode was left, every few seconds while it plays
    private var podcastProgressJob: Job? = null
    // the addresses the current episode may be played from, and which one is in use
    private var podcastAddresses: PodcastAddresses? = null


    /* Overrides onCreate from Service */
    override fun onCreate() {
        super.onCreate()
        // load collection
        collection = FileHelper.readCollection(this)
        // the recorder has to exist before the player, whose audio chain feeds it
        recorder = StreamRecorder(this, recorderListener)
        // start listening for collection changes made elsewhere in the app
        observeCollectionChanges()
        // initialize player and session
        initializePlayer()
        initializeSession()
        // Media3 only shows the media notification for a session that has been added to the
        // service, and on its own adds it only once a controller connects - the app's screen,
        // the system's media controls. Started from the widget or the quick settings tile there
        // is none yet, so playback ran without notification until the app was opened.
        addSession(mediaLibrarySession)
        val notificationProvider: DefaultMediaNotificationProvider = CustomNotificationProvider()
        notificationProvider.setSmallIcon(R.drawable.ic_notification_app_icon_white_24dp)
        setMediaNotificationProvider(notificationProvider)
        // fetch the metadata history
        metadataHistory = PreferencesHelper.loadMetadataHistory()
        // start listening for changes in shared preferences - without this the
        // "large buffer size" setting only took effect after a process restart
        PreferencesHelper.registerPreferenceChangeListener(sharedPreferenceChangeListener)
    }


    /* Overrides onDestroy from Service */
    override fun onDestroy() {
        // where a podcast episode was left, before the player goes away
        savePodcastPosition()
        // stop listening for changes in shared preferences
        PreferencesHelper.unregisterPreferenceChangeListener(sharedPreferenceChangeListener)
        // stop listening for collection changes
        serviceScope.cancel()
        // saves a recording that is still running
        recordingTimerHandler.removeCallbacks(recordingTimerRunnable)
        recorder.release()
        // player.removeAnalyticsListener(analyticsListener)
        player.removeListener(playerListener)
        player.release()
        mediaLibrarySession.release()
        super.onDestroy()
    }


    /*
     * The widget and the quick settings tile start the service with an action of their own; anything
     * else - media buttons among it - goes to MediaSessionService as before.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            Keys.ACTION_TOGGLE_PLAYBACK -> {
                togglePlayback()
                return START_NOT_STICKY
            }
            Keys.ACTION_WIDGET_PREVIOUS -> {
                stepPlaying(forward = false)
                return START_NOT_STICKY
            }
            Keys.ACTION_WIDGET_NEXT -> {
                stepPlaying(forward = true)
                return START_NOT_STICKY
            }
            Keys.ACTION_WIDGET_FAVORITE -> {
                toggleWidgetFavorite()
                return START_NOT_STICKY
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }


    /*
     * The widget's previous / next: the neighbouring station, or the neighbouring episode of
     * the podcast that is playing. Nothing loaded yet starts the station that played last.
     */
    private fun stepPlaying(forward: Boolean) {
        val item: MediaItem? = player.currentMediaItem
        if (item == null || player.playbackState == Player.STATE_IDLE) {
            if (collection.stations.isEmpty()) return
            player.setMediaItem(CollectionHelper.getRecent(this, collection))
            player.prepare()
            player.play()
            return
        }
        if (isPodcastMediaId(item.mediaId)) {
            stepPodcast(item, forward)
            return
        }
        if (forward) player.seekToNext() else player.seekToPrevious()
    }


    /*
     * A podcast episode has no neighbours in the collection; they are the feed's own, read from
     * the library on a background thread (the file can hold hundreds of episodes). The episodes
     * are stored newest first, so "next" is the older one below, "previous" the newer one above.
     */
    private fun stepPodcast(item: MediaItem, forward: Boolean) {
        val episodeId: String = podcastEpisodeId(item)
        if (episodeId.isEmpty()) return
        serviceScope.launch {
            val library: PodcastLibrary = withContext(Dispatchers.IO) { PodcastStore.readLibrary(this@PlayerService) }
            val (podcast, episode) = library.findEpisode(episodeId) ?: return@launch
            val index: Int = podcast.episodes.indexOfFirst { it.id == episode.id }
            if (index == -1) return@launch
            val neighbour: PodcastEpisode = podcast.episodes.getOrNull(if (forward) index + 1 else index - 1)
                ?: return@launch
            val startPosition: Long = PodcastProgressRepository.get(neighbour.id)
                ?.takeUnless { it.completed }?.positionMs ?: 0L
            val args = Bundle().apply {
                putString(Keys.EXTRA_PODCAST_EPISODE_ID, neighbour.id)
                putString(Keys.EXTRA_PODCAST_AUDIO_URL, neighbour.audioUrl)
                putString(Keys.EXTRA_PODCAST_EPISODE_TITLE, neighbour.displayTitle())
                putString(Keys.EXTRA_PODCAST_TITLE, podcast.title)
                putString(Keys.EXTRA_PODCAST_IMAGE_URL, neighbour.displayImage(podcast.imageUrl))
                putLong(Keys.EXTRA_PODCAST_START_POSITION, startPosition)
            }
            playPodcast(args)
        }
    }


    /*
     * The widget's heart: the playing station starred or unstarred in place. The collection is
     * the file the whole app reads, so this writes it the way the list does, and the app's own
     * screens pick the change up from the announcement that save makes.
     */
    private fun toggleWidgetFavorite() {
        val stationUuid: String = player.currentMediaItem?.mediaId ?: PreferencesHelper.loadLastPlayedStationUuid()
        if (stationUuid.isEmpty() || isPodcastMediaId(stationUuid)) return
        val current = FileHelper.readCollection(this)
        val station: Station = current.stations.firstOrNull { it.uuid == stationUuid } ?: return
        station.starred = !station.starred
        val updated = CollectionHelper.sortCollection(current)
        // the service's own copy follows the file, so the next widget update shows the new heart
        collection = updated
        CollectionHelper.saveCollection(this, updated)
        updateWidgets()
    }


    /* Play / pause - starting the station played last when nothing is loaded yet */
    private fun togglePlayback() {
        if (player.playWhenReady) {
            player.pause()
            return
        }
        if (player.currentMediaItem == null || player.playbackState == Player.STATE_IDLE) {
            if (collection.stations.isEmpty()) return
            player.setMediaItem(CollectionHelper.getRecent(this, collection))
        }
        player.prepare()
        player.play()
    }


    /* Shows the current station, state and title in the home screen widget and the quick settings tile */
    private fun updateWidgets() {
        val item: MediaItem? = player.currentMediaItem
        val mediaId: String = item?.mediaId ?: PreferencesHelper.loadLastPlayedStationUuid()
        val podcast: Boolean = isPodcastMediaId(mediaId)
        // A podcast episode is not in the collection; the widget and the tile show its podcast
        // and episode rather than falling back to the first station, which is what looking it
        // up in the collection would have done.
        val station: Station? = if (podcast) podcastAsWidgetStation(item) else
            collection.stations.firstOrNull { it.uuid == mediaId }
                ?: collection.stations.takeIf { it.isNotEmpty() }?.let { CollectionHelper.getStation(collection, mediaId) }
        // "On" from the moment playback is asked for, buffering included - the same the play
        // button in the app shows. Waiting for actual sound left widget and tile lagging behind.
        val isActive: Boolean = player.playWhenReady &&
            player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
        val title: String = if (podcast) item?.mediaMetadata?.title?.toString().orEmpty()
        else metadataHistory.lastOrNull().orEmpty()
        RadioWidget.update(this, station, isActive, title, podcast)
        RadioTileState.update(
            isActive,
            if (podcast) item?.mediaMetadata?.artist?.toString().orEmpty()
            else station?.let { CollectionHelper.nameWithoutTags(it.name) }.orEmpty(),
            title
        )
        requestTileUpdate(this)
    }


    /* The collection has no entry for a podcast episode - the widget shows what the item says. */
    private fun podcastAsWidgetStation(item: MediaItem?): Station {
        val podcastTitle: String = item?.mediaMetadata?.artist?.toString().orEmpty()
            .ifEmpty { getString(R.string.tab_podcasts) }
        // a widget has no Coil to draw a cover with: the artwork address is handed over as the
        // station's image and the widget fetches it into its own cache (see WidgetImages.Cover)
        val cover: String = item?.mediaMetadata?.artworkUri?.toString().orEmpty()
        return Station(name = podcastTitle, smallImage = cover)
}


    /* Overrides onTaskRemoved from Service */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady) {
            savePodcastPosition()
            stopSelf()
        }
    }


    /* Overrides onGetSession from MediaSessionService */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession {
        return mediaLibrarySession
    }


    /* Initializes the ExoPlayer */
    private fun initializePlayer() {
        val exoPlayer: ExoPlayer = ExoPlayer.Builder(this, RecordingRenderersFactory()).apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
            setLoadControl(createDefaultLoadControl(bufferSizeMultiplier))
            setMediaSourceFactory(createMediaSourceFactory())
        }.build()
        exoPlayer.addAnalyticsListener(analyticsListener)
        exoPlayer.addListener(playerListener)

        // manually add seek to next and seek to previous since headphones issue them, and they are translated to next and previous station
        //
        // What those commands then do is shaped here rather than in
        // MediaSession.Callback.onPlayerCommandRequest, which is deprecated: the replacement
        // for changing what a player command does is the player itself.
        player = object : ForwardingPlayer(exoPlayer) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon().add(COMMAND_SEEK_TO_NEXT)
                    .add(COMMAND_SEEK_TO_PREVIOUS).build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return availableCommands.contains(command)
            }

            override fun getDuration(): Long {
                // A radio stream is live - hiding its duration is what keeps a meaningless
                // progress bar out of the notification. A podcast episode does have a length,
                // and the same bar is how the notification seeks in it.
                if (isPodcastMediaId(currentMediaItem?.mediaId.orEmpty())) return super.getDuration()
                return C.TIME_UNSET // this will hide progress bar for HLS stations in the notification
            }

            /* Headphone "next" means the next station: it replaces the current one and starts. */
            override fun seekToNext() {
                setMediaItem(
                    CollectionHelper.getNextMediaItem(
                        this@PlayerService,
                        collection.copy(stations = CollectionHelper.getStations(collection, chip).toMutableList()),
                        currentMediaItem?.mediaId ?: String()
                    )
                )
                // super, not the overrides below: a fresh station is already at the
                // live edge, so it neither needs the resumption special case nor the seek.
                super.prepare()
                super.play()
            }

            /* Headphone "previous", likewise. */
            override fun seekToPrevious() {
                setMediaItem(
                    CollectionHelper.getPreviousMediaItem(
                        this@PlayerService,
                        collection.copy(stations = CollectionHelper.getStations(collection, chip).toMutableList()),
                        currentMediaItem?.mediaId ?: String()
                    )
                )
                super.prepare()
                super.play()
            }

            override fun prepare() {
                // Special case: the system asked for media resumption (see also
                // onGetLibraryRoot), so the last station is put in place first.
                if (playLastStation) {
                    addMediaItem(CollectionHelper.getRecent(this@PlayerService, collection))
                    playLastStation = false
                }
                super.prepare()
            }

            override fun play() {
                // A live stream that was paused would otherwise resume out of a stale buffer,
                // so playback returns to the start of the live window first. A podcast episode
                // resumes where it was - back to the start would be an episode lost.
                if (!isPodcastMediaId(currentMediaItem?.mediaId.orEmpty()) && !isPlaying) seekTo(0)
                super.play()
            }
        }
    }


    /*
     * The source factory every item is played through.
     *
     * Cross-protocol redirects are allowed here rather than left at ExoPlayer's default of
     * refusing them: SBS's podcast CDN still hands out http:// episode addresses and answers
     * them with a 301 to https:// on another host, and a refused redirect was silence with no
     * message - exactly what the SBS episodes did while the same address opened in a browser
     * played. Following the redirect costs nothing on a server that does not send one.
     */
    private fun createMediaSourceFactory(): DefaultMediaSourceFactory {
        val httpDataSourceFactory: DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
        return DefaultMediaSourceFactory(DefaultDataSource.Factory(this, httpDataSourceFactory))
            .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
    }


    /* Initializes the MediaSession */
    private fun initializeSession() {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = TaskStackBuilder.create(this).run {
            addNextIntent(intent)
            getPendingIntent(0, if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_IMMUTABLE else PendingIntent.FLAG_CANCEL_CURRENT)
        }

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, librarySessionCallback).apply {
            setSessionActivity(pendingIntent)
        }.build()
    }


    /* Creates a LoadControl - increase buffer size by given factor */
    private fun createDefaultLoadControl(factor: Int): DefaultLoadControl {
        val builder = DefaultLoadControl.Builder()
        builder.setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
        builder.setBufferDurationsMs(
            DefaultLoadControl.DEFAULT_MIN_BUFFER_MS * factor,
            DefaultLoadControl.DEFAULT_MAX_BUFFER_MS * factor,
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS * factor,
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS * factor
        )
        return builder.build()
    }


    /* Starts sleep timer / adds default duration to running sleep timer */
    private fun startSleepTimer(selectedTimeMillis: Long) {
        // stop running timer
        if (sleepTimerTimeRemaining > 0L && this::sleepTimer.isInitialized) {
            sleepTimer.cancel()
        }

        // set the end time of the sleep timer
        sleepTimerEndTime = System.currentTimeMillis() + selectedTimeMillis

        // initialize timer
        sleepTimer = object : CountDownTimer(selectedTimeMillis, 1000) {
            override fun onFinish() {
                Log.v(tag, "Sleep timer finished. Sweet dreams.")
                sleepTimerTimeRemaining = 0L
                player.stop()
            }

            override fun onTick(millisUntilFinished: Long) {
                sleepTimerTimeRemaining = millisUntilFinished
            }
        }
        // start timer
        sleepTimer.start()
        // store timer state
        PreferencesHelper.saveSleepTimerRunning(isRunning = true)
    }


    /* Cancels sleep timer */
    private fun cancelSleepTimer() {
        if (this::sleepTimer.isInitialized) {
            if (manuallyCancelledSleepTimer) {
                sleepTimerTimeRemaining = 0L
                sleepTimer.cancel()
            }
            manuallyCancelledSleepTimer = false
        }
        // store timer state
        PreferencesHelper.saveSleepTimerRunning(isRunning = false)
    }


    /* Function to cancel the timer manually */
    fun manuallyCancelSleepTimer() {
        manuallyCancelledSleepTimer = true
        cancelSleepTimer()
    }


    /*
     * Starts recording the station that is playing. With a duration greater than zero the
     * recording stops on its own once that much time has passed.
     */
    private fun startRecording(durationMillis: Long = 0L) {
        if (recorder.isRecording || !player.playWhenReady) return
        val stationName: String = player.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty()
        recorder.start(
            stationName = stationName,
            format = PreferencesHelper.loadRecordingFormat(),
            bitrateKbps = PreferencesHelper.loadRecordingBitrate(),
        )
        if (durationMillis > 0L) {
            recordingEndsAt = SystemClock.elapsedRealtime() + durationMillis
            recordingTimerHandler.postDelayed(recordingTimerRunnable, durationMillis)
        }
        broadcastRecordingState()
    }


    /* Stops a running recording - what was recorded so far is saved */
    private fun stopRecording() {
        recordingTimerHandler.removeCallbacks(recordingTimerRunnable)
        recordingEndsAt = 0L
        if (!recorder.isRecording) return
        recorder.stop()
        broadcastRecordingState()
    }


    /* ---- podcasts ---- */

    /* True for the media id of a podcast episode; a station's id is its uuid. */
    private fun isPodcastMediaId(mediaId: String): Boolean =
        mediaId.startsWith(Keys.PODCAST_MEDIA_ID_PREFIX)


    /* The stored id of the episode an item plays, empty for a station. */
    private fun podcastEpisodeId(item: MediaItem?): String =
        if (item != null && isPodcastMediaId(item.mediaId)) {
            item.mediaId.removePrefix(Keys.PODCAST_MEDIA_ID_PREFIX)
        } else {
            String()
        }


    /* A podcast episode as a media item - what the player, the notification and the widget read */
    private fun buildPodcastMediaItem(args: Bundle, audioUrl: String): MediaItem {
        val episodeTitle: String = args.getString(Keys.EXTRA_PODCAST_EPISODE_TITLE).orEmpty()
        val podcastTitle: String = args.getString(Keys.EXTRA_PODCAST_TITLE).orEmpty()
        val imageUrl: String = args.getString(Keys.EXTRA_PODCAST_IMAGE_URL).orEmpty()
        val metadata: MediaMetadata = MediaMetadata.Builder()
            .setTitle(episodeTitle.ifEmpty { podcastTitle })
            .setArtist(podcastTitle)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .apply { if (imageUrl.isNotEmpty()) setArtworkUri(imageUrl.toUri()) }
            .build()
        return MediaItem.Builder()
            .setMediaId(Keys.PODCAST_MEDIA_ID_PREFIX + args.getString(Keys.EXTRA_PODCAST_EPISODE_ID).orEmpty())
            .setUri(audioUrl.toUri())
            .setMediaMetadata(metadata)
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder().setMediaUri(audioUrl.toUri()).build()
            )
            .build()
    }


    /*
     * Starts an episode where it was left off. The position is handed to setMediaItem rather
     * than seeked afterwards: the item is not prepared yet at this point, and ExoPlayer keeps
     * a seek made before prepare as the position to start at.
     *
     * The address the feed gives is played over https first when it says http (see
     * PodcastAudioAddress): a server that speaks https answers in one request, and the
     * feed's own address stays behind as the fallback for one that does not.
     */
    private fun playPodcast(args: Bundle) {
        val episodeId: String = args.getString(Keys.EXTRA_PODCAST_EPISODE_ID).orEmpty()
        val audioUrl: String = PodcastAudioAddress.clean(
            args.getString(Keys.EXTRA_PODCAST_AUDIO_URL).orEmpty()
        )
        if (episodeId.isEmpty() || audioUrl.isEmpty()) return
        // the episode that was playing keeps its position before its item is replaced
        savePodcastPosition()
        stopRecording()
        val startPosition: Long = args.getLong(Keys.EXTRA_PODCAST_START_POSITION, 0L).coerceAtLeast(0L)
        val addresses: PodcastAddresses = PodcastAddresses(episodeId, PodcastAudioAddress.candidates(audioUrl))
        podcastAddresses = addresses
        player.setMediaItem(buildPodcastMediaItem(args, addresses.current()), startPosition)
        player.prepare()
        player.play()
        startPodcastProgressSaving()
    }


    /*
     * The forms of the current episode's address, in the order they are tried. Without a
     * second form there is nothing to fall back to, which is the ordinary case for an
     * episode that already plays over https.
     */
    private class PodcastAddresses(val episodeId: String, val addresses: List<String>) {
        private var index: Int = 0

        fun current(): String = addresses[index]

        fun hasNext(): Boolean = index + 1 < addresses.size

        /* The next form, or null when this was the last one */
        fun next(): String? {
            if (!hasNext()) return null
            index += 1
            return addresses[index]
        }

        /* True when [uri] is the form in use - what a load error reports */
        fun isCurrent(uri: String): Boolean = runCatching {
            addresses[index].toUri().toString() == uri.toUri().toString()
        }.getOrElse { addresses[index] == uri }
    }


    /*
     * A load error on the form in use, where that form cannot work here at all: the level
     * below retrying it for minutes (the policy allows 30 tries) is the wrong place to wait,
     * so the player is told not to retry and the address changes right away. A timeout, a
     * dropped connection and the like keep their retries - they are what the network does
     * halfway through an episode too.
     */
    private fun isPodcastAddressToFallBackFrom(info: LoadErrorHandlingPolicy.LoadErrorInfo): Boolean {
        val addresses: PodcastAddresses = podcastAddresses ?: return false
        if (!addresses.hasNext()) return false
        if (!addresses.isCurrent(info.loadEventInfo.dataSpec.uri.toString())) return false
        return isFormUnusable(info.exception)
    }


    /* Nothing listening on that port, a name that does not resolve, a TLS handshake refused */
    private fun isFormUnusable(error: Throwable?): Boolean {
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth < 6) {
            when (cause) {
                is java.net.ConnectException,
                is java.net.NoRouteToHostException,
                is java.net.PortUnreachableException,
                is java.net.UnknownHostException,
                is javax.net.ssl.SSLException -> return true
            }
            cause = cause.cause
            depth++
        }
        return false
    }


    /*
     * An episode whose address failed is tried from its other form - https first, then the
     * feed's own address. Only network errors move on: a file the decoder cannot read would
     * fail the same way on the other address.
     */
    private fun retryPodcastWithNextAddress(error: PlaybackException): Boolean {
        val addresses: PodcastAddresses = podcastAddresses ?: return false
        val item: MediaItem = player.currentMediaItem ?: return false
        if (podcastEpisodeId(item) != addresses.episodeId) return false
        if (!isNetworkError(error)) return false
        val address: String = addresses.next() ?: return false
        val position: Long = player.currentPosition.coerceAtLeast(0L)
        Log.i(tag, "Episode ${addresses.episodeId} failed on ${error.errorCodeName}, trying $address")
        player.setMediaItem(item.playedFrom(address), position)
        player.prepare()
        player.play()
        return true
    }


    /* The same episode item, played from another address */
    private fun MediaItem.playedFrom(address: String): MediaItem = buildUpon()
        .setUri(address.toUri())
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(address.toUri()).build())
        .build()


    /* Errors that say "this address did not work", not "this file cannot be played" */
    private fun isNetworkError(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> true
        else -> false
    }


    /*
     * Stores where the current episode is. Called whenever playback pauses, ends, the item is
     * replaced or the service goes away - and every few seconds while it plays, so a process
     * killed by the system loses seconds rather than an evening. A radio station has no
     * position to keep, so this does nothing for one.
     */
    private fun savePodcastPosition(completed: Boolean = false) {
        if (!this::player.isInitialized) return
        val item: MediaItem = player.currentMediaItem ?: return
        val episodeId: String = podcastEpisodeId(item)
        if (episodeId.isEmpty()) return
        val position: Long = player.currentPosition.coerceAtLeast(0L)
        val duration: Long = player.duration.let { if (it > 0L) it else 0L }
        PodcastProgressRepository.record(this, episodeId, position, duration, completed)
    }


    /* One job for the life of the service - it only ever writes while an episode plays. */
    private fun startPodcastProgressSaving() {
        if (podcastProgressJob?.isActive == true) return
        podcastProgressJob = serviceScope.launch {
            while (isActive) {
                delay(PODCAST_PROGRESS_SAVE_INTERVAL_MS)
                if (player.isPlaying && isPodcastMediaId(player.currentMediaItem?.mediaId.orEmpty())) {
                    savePodcastPosition()
                }
            }
        }
    }


    /* How often a playing episode's position is written */
    private val PODCAST_PROGRESS_SAVE_INTERVAL_MS: Long = 5_000L


    /* The recording state as handed to controllers */
    private fun recordingStateBundle(): Bundle = Bundle().apply {
        val remaining: Long = if (recorder.isRecording && recordingEndsAt > 0L) {
            (recordingEndsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        } else {
            0L
        }
        putBoolean(Keys.EXTRA_RECORDING_ACTIVE, recorder.isRecording)
        putLong(Keys.EXTRA_RECORDING_ELAPSED, recorder.elapsedMillis)
        putLong(Keys.EXTRA_RECORDING_REMAINING, remaining)
    }


    /* Pushes the recording state - plus an optional event - to every connected controller */
    private fun broadcastRecordingState(savedFile: String? = null, failed: Boolean = false) {
        if (!this::mediaLibrarySession.isInitialized) return
        val extras: Bundle = recordingStateBundle().apply {
            savedFile?.let { putString(Keys.EXTRA_RECORDING_SAVED_FILE, it) }
            putBoolean(Keys.EXTRA_RECORDING_FAILED, failed)
        }
        mediaLibrarySession.broadcastCustomCommand(
            SessionCommand(Keys.CMD_RECORDING_UPDATED, Bundle.EMPTY),
            extras
        )
    }


    /* Hears back from the recorder - main thread */
    private val recorderListener = object : StreamRecorder.Listener {
        override fun onRecordingSaved(fileName: String) {
            broadcastRecordingState(savedFile = fileName)
        }

        override fun onRecordingFailed() {
            // the recorder has stopped itself - a timer has nothing left to stop
            if (!recorder.isRecording) {
                recordingTimerHandler.removeCallbacks(recordingTimerRunnable)
                recordingEndsAt = 0L
            }
            broadcastRecordingState(failed = true)
        }
    }


    /*
     * Builds the player's renderers with a TeeAudioProcessor in the audio chain: it hands the
     * decoded audio to the recorder on its way to the speaker. Without a running recording
     * the recorder ignores it, so playback is unaffected.
     */
    private inner class RecordingRenderersFactory : DefaultRenderersFactory(this@PlayerService) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioOutputPlaybackParams: Boolean
        ): AudioSink {
            return DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(TeeAudioProcessor(recorder)))
                .build()
        }
    }


    /*
     * Gives the playing station the name and bitrate its server announces - but only where
     * the station has none of its own: a station added by its bare address is called by that
     * address until now, and a name the user typed in is never replaced.
     */
    private fun adoptStreamInfo(headers: IcyHeaders) {
        val stationUuid: String = player.currentMediaItem?.mediaId ?: return
        val station: Station = collection.stations.firstOrNull { it.uuid == stationUuid } ?: return
        var changed = false
        val name: String = headers.name?.trim().orEmpty()
        if (name.isNotEmpty() && !station.nameManuallySet && station.name == station.getStreamUri()) {
            station.name = name
            changed = true
        }
        // IcyHeaders carries the bitrate in bit/s, the station keeps kbit/s
        if (station.bitrate == 0 && headers.bitrate > 0) {
            station.bitrate = headers.bitrate / 1000
            changed = true
        }
        if (changed) {
            updateWidgets()
            Log.i(tag, "Adopted stream info for ${station.uuid}: name=${station.name}, bitrate=${station.bitrate}")
            CollectionHelper.saveCollection(this, collection)
        }
    }


    /* Updates metadata */
    private fun updateMetadata(metadata: String = String()) {
        /*
         * Streams that send no title at all fall back to the name of the station. The name is
         * carried as the artist of the current media item (see CollectionHelper.buildMediaItem).
         * Reading it with toString() on a nullable used to put the literal string "null" into
         * the history whenever there was neither a title nor a loaded media item.
         */
        val stationName: String = player.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty()
        val metadataString: String = metadata.trim().ifEmpty { stationName.trim() }
        if (metadataString.isEmpty()) return
        /*
         * The line the stream sent also goes to the system - the status bar, the notification,
         * the lock screen, Android Auto. This happens before the repeat check below, because
         * the history survives a restart: the first title after one is usually the title the
         * history already ends with, and the item still has to be told about it.
         */
        if (metadata.isNotBlank()) publishNowPlayingTitle(metadataString)
        // nothing to do when the stream repeats the entry that is already at the top
        if (metadataHistory.lastOrNull() == metadataString) return
        // remove duplicates
        if (metadataHistory.contains(metadataString)) {
            metadataHistory.removeAll { it == metadataString }
        }
        // append metadata to metadata history
        metadataHistory.add(metadataString)
        // trim metadata list
        if (metadataHistory.size > Keys.DEFAULT_SIZE_OF_METADATA_HISTORY) {
            metadataHistory.removeAt(0)
        }
        // save history
        PreferencesHelper.saveMetadataHistory(metadataHistory)
        // hand the new history to the UI
        broadcastMetadataHistory()
        if (this::metadataHistory.isInitialized && this::player.isInitialized) updateWidgets()
    }


    /*
     * Gives the playing station's repaired title to the media session, and with it to every
     * system surface: the status bar (Samsung's now bar), the media notification, the lock
     * screen, Android Auto, a watch and the car stereo over Bluetooth.
     *
     * media3 fills a title the media item does not carry from the ICY block itself, decoded as
     * UTF-8 and then as ISO-8859-1 - the mojibake a Korean EUC-KR station used to show in the
     * status bar while the app's own screen was right (see NowPlaying). A title on the item
     * takes precedence over the block, and replacing the item with one that only differs in
     * metadata is what media3 has for this: the address stays the same, so ExoPlayer keeps the
     * source it plays from (Player.canUpdateMediaItem -> yes) and goes on playing without a
     * rebuffer, while the session announces the new metadata.
     */
    private fun publishNowPlayingTitle(title: String) {
        if (!this::player.isInitialized) return
        val item: MediaItem = player.currentMediaItem ?: return
        // a podcast episode carries its own title; an ICY line belongs to a station
        if (isPodcastMediaId(item.mediaId)) return
        val updated: MediaItem = NowPlaying.withTitle(item, title) ?: return
        try {
            player.replaceMediaItem(player.currentMediaItemIndex, updated)
        } catch (e: RuntimeException) {
            // what a listener shows is not worth losing playback over
            Log.w(tag, "Could not hand the title to the media session: ${e.message}")
        }
    }


    /*
     * Pushes the metadata history to every connected controller.
     *
     * Without this the UI only ever asked for the history when playback started or when it
     * (re)connected, so a track change during playback stayed invisible until the station was
     * restarted.
     */
    private fun broadcastMetadataHistory() {
        if (!this::mediaLibrarySession.isInitialized) return
        val extras = Bundle().apply {
            putStringArrayList(Keys.EXTRA_METADATA_HISTORY, ArrayList(metadataHistory))
        }
        mediaLibrarySession.broadcastCustomCommand(
            SessionCommand(Keys.CMD_METADATA_UPDATED, Bundle.EMPTY),
            extras
        )
    }


    /* Reads collection of stations from storage using GSON */
    private fun loadCollection(context: Context) {
        Log.v(tag, "Loading collection of stations from storage")
        CoroutineScope(Main).launch {
            // load collection on background thread
            val deferred: Deferred<Collection> =
                async(Dispatchers.Default) { FileHelper.readCollectionSuspended(context) }
            // wait for result and update collection
            collection = deferred.await()
            // a new logo or name shows in the widget right away
            updateWidgets()
//            // special case: trigger metadata view update for stations that have no metadata
//            if (player.isPlaying && station.name == getCurrentMetadata()) {
//                station = CollectionHelper.getStation(collection, station.uuid)
//                updateMetadata(null)
//            }
        }
    }


    /*
     * Reads the collection from storage right now, on the caller's thread.
     *
     * What the station list asks for at the end of a restore: the collection on disk is the one
     * the user picked, and the next station tapped has to be looked up in it. The file is a few
     * hundred kilobytes and this runs once per restore, so the plain read is the right trade -
     * a coroutine would let the tap that follows win the race.
     */
    private fun reloadCollectionFromStorage() {
        collection = FileHelper.readCollection(this)
        updateWidgets()
        Log.v(tag, "Collection reloaded on request. Size = ${collection.stations.size}")
    }


    /*
     * Custom MediaSession Callback that handles player commands
     */
    private inner class CustomMediaLibrarySessionCallback : MediaLibrarySession.Callback {

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            val updatedMediaItems: List<MediaItem> =
                mediaItems.map { mediaItem -> resolveMediaItem(mediaItem) }
            return Futures.immediateFuture(updatedMediaItems)
        }


        /*
         * The item the player is asked to play, from the media id a controller sent.
         *
         * The station is looked up in the collection this service holds, and - when it is not
         * there - in the file on storage, read once at that moment. A backup restored a minute
         * ago is exactly the case: what the tap names is the restored station, and a collection
         * copy that has not caught up yet must not turn that into a different station or into
         * nothing at all. Playing the item as the caller built it is the last resort, and it is
         * a working one: the app's own screen builds its items from the same collection, stream
         * address and all.
         */
        private fun resolveMediaItem(mediaItem: MediaItem): MediaItem {
            val query: String? = mediaItem.requestMetadata.searchQuery
            if (query == null) {
                chip = mediaItem.mediaId.substringBefore("/", "").ifEmpty { null }
                CollectionHelper.findItem(this@PlayerService, collection, mediaItem.mediaId)
                    ?.let { return it }
                // The collection on storage may be ahead of the copy in memory (a restored
                // backup, a write from another part of the app). Read it once and look again.
                val fromStorage: Collection = FileHelper.readCollection(this@PlayerService)
                if (fromStorage.stations.isNotEmpty()) {
                    collection = fromStorage
                    CollectionHelper.findItem(this@PlayerService, collection, mediaItem.mediaId)
                        ?.let { return it }
                }
                Log.w(
                    tag,
                    "Media id \"${mediaItem.mediaId}\" is not in the collection - playing the item as sent."
                )
                return mediaItem
            }
            // Voice request: "play jazz" plays the first #jazz station, "play Lush"
            // the station whose name matches, "WFPK Louisville" the station sharing
            // the most words (a word one letter off counts, "Lsh" -> "Lush"),
            // otherwise the last played one.
            // Either way next/previous then runs through all stations.
            Log.v(tag, "Voice search: $query")
            chip = null
            val wordsOf = { s: String -> s.lowercase().split(Regex("[^\\p{L}\\d]+")).filter(String::isNotEmpty) }
            val said: List<String> = wordsOf(query)
            val words: List<String> = said - setOf("radio", "fm", "am", "the", "station") // too common to pick a station
            val shared = { s: Station -> wordsOf(s.name).count { w -> words.any { it == w || it.length >= 3 && CollectionHelper.distance(it, w) <= it.length / 6 + 1 } } }
            val voiceTag: String? = collection.stations.flatMap { CollectionHelper.getTags(it.name) }.firstOrNull { it.drop(1) in said }
            val q: String = query.filter(Char::isLetterOrDigit)
            return (voiceTag?.let { CollectionHelper.getStations(collection, it).firstOrNull() } ?: collection.stations.firstOrNull {
                val name: String = it.name.filter(Char::isLetterOrDigit)
                q.isNotEmpty() && name.isNotEmpty() && (q.contains(name, true) || name.contains(q, true))
            } ?: collection.stations.maxByOrNull(shared)?.takeIf { shared(it) > 0 })
                ?.let { CollectionHelper.buildMediaItem(this@PlayerService, it) }
                ?: CollectionHelper.getRecent(this@PlayerService, collection)
        }


        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            // add custom commands
            val connectionResult: MediaSession.ConnectionResult = super.onConnect(session, controller)
            val builder: SessionCommands.Builder = connectionResult.availableSessionCommands.buildUpon()
            builder.add(SessionCommand(Keys.CMD_START_SLEEP_TIMER, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_REQUEST_SLEEP_TIMER_REMAINING, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_REQUEST_METADATA_HISTORY, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_METADATA_UPDATED, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_PLAY_STREAM, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_PLAY_PODCAST, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_START_RECORDING, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_STOP_RECORDING, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_REQUEST_RECORDING_STATE, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_RECORDING_UPDATED, Bundle.EMPTY))
            builder.add(SessionCommand(Keys.CMD_RELOAD_COLLECTION, Bundle.EMPTY))
            // A radio has no queue: Android Auto and the system (whose commands the media
            // notification controller sets) get no GET_TIMELINE, so no queue button. The app's
            // own screen keeps it, since it needs the current station to show and pause it.
            val ownScreen: Boolean = controller.packageName == packageName && !session.isMediaNotificationController(controller)
            val playerCommands: Player.Commands = if (ownScreen) connectionResult.availablePlayerCommands
                else connectionResult.availablePlayerCommands.buildUpon().remove(Player.COMMAND_GET_TIMELINE).build()
            return MediaSession.ConnectionResult.accept(builder.build(), playerCommands)
        }

        override fun onSubscribe(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val children: List<MediaItem> = CollectionHelper.getChildren(this@PlayerService, collection, parentId)
            session.notifyChildrenChanged(browser, parentId, children.size, params)
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val children: List<MediaItem> = CollectionHelper.getChildren(this@PlayerService, collection, parentId)
            return Futures.immediateFuture(LibraryResult.ofItemList(children, params))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            return if (params?.extras?.containsKey(extraRecent) == true) {
                // special case: system requested media resumption via extraRecent
                playLastStation = true
                Futures.immediateFuture(LibraryResult.ofItem(CollectionHelper.getRecent(this@PlayerService, collection), params))
            } else {
                Futures.immediateFuture(LibraryResult.ofItem(CollectionHelper.getRootItem(), params))
            }
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item: MediaItem = CollectionHelper.getItem(this@PlayerService, collection, mediaId)
            return Futures.immediateFuture(LibraryResult.ofItem(item, /* params = */ null))
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                Keys.CMD_START_SLEEP_TIMER -> {
                    val selectedTimeMillis = args.getLong(Keys.SLEEP_TIMER_DURATION)
                    startSleepTimer(selectedTimeMillis)
                }
                Keys.CMD_CANCEL_SLEEP_TIMER -> {
                    manuallyCancelSleepTimer()
                }
                Keys.CMD_START_RECORDING -> {
                    startRecording(args.getLong(Keys.EXTRA_RECORDING_DURATION, 0L))
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, recordingStateBundle()))
                }
                Keys.CMD_STOP_RECORDING -> {
                    stopRecording()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, recordingStateBundle()))
                }
                Keys.CMD_REQUEST_RECORDING_STATE -> {
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, recordingStateBundle()))
                }
                Keys.CMD_RELOAD_COLLECTION -> {
                    // a restored backup has just rewritten the collection on storage: read it now
                    // rather than rely on the announcement having been picked up
                    reloadCollectionFromStorage()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                Keys.CMD_PLAY_STREAM -> {
                    // plays a stream address that is not part of the collection - used by the
                    // exported com.jamal2367.urlradio.action.START intent (see EXTRA_STREAM_URI)
                    val streamUri: String = args.getString(Keys.KEY_STREAM_URI) ?: String()
                    if (streamUri.isEmpty()) {
                        return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                    }
                    val station = Station(
                        name = streamUri,
                        streamUris = mutableListOf(streamUri),
                        streamContent = Keys.MIME_TYPE_OCTET_STREAM
                    )
                    player.setMediaItem(CollectionHelper.buildMediaItem(this@PlayerService, station))
                    player.prepare()
                    player.play()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                Keys.CMD_PLAY_PODCAST -> {
                    playPodcast(args)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                Keys.CMD_REQUEST_SLEEP_TIMER_REMAINING -> {
                    val resultBundle = Bundle()
                    resultBundle.putLong(Keys.EXTRA_SLEEP_TIMER_REMAINING, sleepTimerTimeRemaining)
                    return Futures.immediateFuture(
                        SessionResult(
                            SessionResult.RESULT_SUCCESS,
                            resultBundle
                        )
                    )
                }
                Keys.CMD_REQUEST_METADATA_HISTORY -> {
                    val resultBundle = Bundle()
                    resultBundle.putStringArrayList(
                        Keys.EXTRA_METADATA_HISTORY,
                        ArrayList(metadataHistory)
                    )
                    return Futures.immediateFuture(
                        SessionResult(
                            SessionResult.RESULT_SUCCESS,
                            resultBundle
                        )
                    )
                }
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

    }


    /*
    * NotificationProvider to customize Notification actions
    */
    private inner class CustomNotificationProvider :
        DefaultMediaNotificationProvider(this@PlayerService) {
        override fun getMediaButtons(
            session: MediaSession,
            playerCommands: Player.Commands,
            customLayout: ImmutableList<CommandButton>,
            showPauseButton: Boolean
        ): ImmutableList<CommandButton> {
            // ICON_UNDEFINED with a custom resource id, rather than one of the predefined
            // CommandButton.ICON_* constants: those would take precedence wherever they are
            // available and the app's own notification icons would stop being used. This is
            // what the deprecated Builder() + setIconResId pair did, spelled out.
            val seekToPreviousCommandButton =
                CommandButton.Builder(CommandButton.ICON_UNDEFINED).apply {
                    setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS)
                    setCustomIconResId(R.drawable.ic_notification_skip_to_previous_36dp)
                    setEnabled(true)
                }.build()
            val playCommandButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED).apply {
                setPlayerCommand(Player.COMMAND_PLAY_PAUSE)
                setCustomIconResId(if (player.isPlaying) R.drawable.ic_notification_stop_36dp else R.drawable.ic_notification_play_36dp)
                setEnabled(true)
            }.build()
            val seekToNextCommandButton =
                CommandButton.Builder(CommandButton.ICON_UNDEFINED).apply {
                    setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
                    setCustomIconResId(R.drawable.ic_notification_skip_to_next_36dp)
                    setEnabled(true)
                }.build()
            val commandButtons: MutableList<CommandButton> = mutableListOf(
                seekToPreviousCommandButton,
                playCommandButton,
                seekToNextCommandButton
            )
            return ImmutableList.copyOf(commandButtons)
        }
    }


    /*
     * Player.Listener: Called when one or more player states changed.
     */
    private var playerListener: Player.Listener = object : Player.Listener {

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            super.onIsPlayingChanged(isPlaying)
            // store state of playback
            val currentMediaId: String = player.currentMediaItem?.mediaId ?: String()
            val podcast: Boolean = isPodcastMediaId(currentMediaId)
            PreferencesHelper.saveIsPlaying(isPlaying)
            // "the station played last" is what the widget, the quick settings tile and a
            // reboot resume from - a podcast episode is not in the collection, so it must not
            // take that place (looking it up would fall back to the first station).
            if (!podcast) PreferencesHelper.saveCurrentStationId(currentMediaId)
            // after saving: the quick settings tile reads the saved state
            updateWidgets()
            // reset restart counter
            playbackRestartCounter = 0
            // save collection and player state

            collection = CollectionHelper.savePlaybackState(
                this@PlayerService,
                collection,
                if (podcast) String() else currentMediaId,
                isPlaying
            )
            //updatePlayerState(station, playbackState)

            if (isPlaying) {
                // playback is active
            } else {
                // cancel sleep timer
                cancelSleepTimer()
                // reset metadata
                updateMetadata()

                // playback is not active
                // Not playing because playback is paused, ended, suppressed, or the player
                // is buffering, stopped or failed. Check player.getPlayWhenReady,
                // player.getPlaybackState, player.getPlaybackSuppressionReason and
                // player.getPlaybackError for details.
                when (player.playbackState) {
                    // player is able to immediately play from its current position
                    Player.STATE_READY -> {
                        // todo
                    }
                    // buffering - data needs to be loaded
                    Player.STATE_BUFFERING -> {
                        // todo
                    }
                    // player finished playing all media
                    Player.STATE_ENDED -> {
                        // todo
                    }
                    // initial state or player is stopped or playback failed
                    Player.STATE_IDLE -> {
                        // todo
                    }
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            super.onPlayWhenReadyChanged(playWhenReady, reason)
            // widget and tile follow the request right away, not only once sound comes
            updateWidgets()
            if (!playWhenReady) {
                // paused by the user, the system or the end of the stream: the recording ends
                // here. A mere rebuffer does not change playWhenReady and keeps it running.
                stopRecording()
                // where a podcast episode was paused is where it resumes from
                savePodcastPosition()
                when (reason) {
                    Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> {
                        // playback reached end: stop / end playback
                    }
                    else -> {
                        // playback has been paused by user or OS: update media session and save state
                        // PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST or
                        // PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS or
                        // PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY or
                        // PLAY_WHEN_READY_CHANGE_REASON_REMOTE
                        // handlePlaybackChange(PlaybackStateCompat.STATE_PAUSED)
                    }
                }
            }
        }


        override fun onPlaybackStateChanged(playbackState: Int) {
            super.onPlaybackStateChanged(playbackState)
            updateWidgets()
            // stopped (also by the sleep timer), failed or ended
            if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
                stopRecording()
                // reaching the end finishes the episode; stopping early keeps the position
                savePodcastPosition(completed = playbackState == Player.STATE_ENDED)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            super.onMediaItemTransition(mediaItem, reason)
            // a recording belongs to one station
            stopRecording()
            // the addresses belong to one episode: kept while its own item is put back
            // together (a fallback does that), dropped for anything else
            val episodeId: String = podcastEpisodeId(mediaItem)
            if (episodeId.isEmpty() || episodeId != podcastAddresses?.episodeId) {
                podcastAddresses = null
            }
            if (isPodcastMediaId(mediaItem?.mediaId.orEmpty())) startPodcastProgressSaving()
        }

        /*
         * The player moved from one item to another without pausing first - the next button
         * in the notification, a skip at the end of an episode. The old item's position is
         * only in this callback, so an episode left that way is written from here.
         */
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            super.onPositionDiscontinuity(oldPosition, newPosition, reason)
            val oldItem: MediaItem? = oldPosition.mediaItem
            val episodeId: String = podcastEpisodeId(oldItem)
            if (episodeId.isEmpty()) return
            if (oldItem?.mediaId == newPosition.mediaItem?.mediaId) return
            PodcastProgressRepository.record(
                this@PlayerService,
                episodeId,
                oldPosition.positionMs.coerceAtLeast(0L),
                0L,
            )
        }

        override fun onPlayerError(error: PlaybackException) {
            super.onPlayerError(error)
            Log.d(tag, "PlayerError occurred: ${error.errorCodeName}")
            if (retryPodcastWithNextAddress(error)) return
            // todo: test if playback needs to be restarted
        }


        override fun onMetadata(metadata: Metadata) {
            super.onMetadata(metadata)
            // what an Icecast / Shoutcast server says about itself, at the start of the stream
            (0 until metadata.length()).map { metadata.get(it) }.filterIsInstance<IcyHeaders>().firstOrNull()?.let {
                adoptStreamInfo(it)
            }
            val metadataString: String = AudioHelper.getMetadataString(metadata)
            // HLS segments also carry ID3 data without a title (timestamps and the like).
            // Only an actual title - or an Icecast title update, which may deliberately be
            // empty - changes what is shown; otherwise the display would flip back to the
            // station name with every such segment.
            if (metadataString.isNotEmpty() || (0 until metadata.length()).any { metadata.get(it) is IcyInfo }) {
                updateMetadata(metadataString)
            }
        }

    }


    /*
     * Custom LoadErrorHandlingPolicy that network drop-outs
     */
    private val loadErrorHandlingPolicy: DefaultLoadErrorHandlingPolicy = object: DefaultLoadErrorHandlingPolicy()  {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            // an episode address with another form left to try is not retried: the other
            // form is tried now, instead of this one 30 times over two and a half minutes
            if (isPodcastAddressToFallBackFrom(loadErrorInfo)) {
                return C.TIME_UNSET
            }
            // try to reconnect every 5 seconds - up to 20 times
            if (loadErrorInfo.errorCount <= Keys.DEFAULT_MAX_RECONNECTION_COUNT && loadErrorInfo.exception is HttpDataSource.HttpDataSourceException) {
                return Keys.RECONNECTION_WAIT_INTERVAL
//            } else {
//                CoroutineScope(Main).launch {
//                    player.stop()
//                }
            }
            return C.TIME_UNSET
        }

        override fun getMinimumLoadableRetryCount(dataType: Int): Int {
            return Int.MAX_VALUE
        }
    }


    /*
     * Reloads the collection whenever anything else writes it -- the UI adding, editing or
     * removing a station, or a restored backup.
     */
    private fun observeCollectionChanges() {
        serviceScope.launch {
            CollectionChanges.events.collect { date ->
                if (date.after(collection.modificationDate)) {
                    Log.v(tag, "PlayerService - reload collection after change announced.")
                    loadCollection(this@PlayerService)
                }
            }
        }
    }


    /*
    * Defines the listener for changes in shared preferences
    */
    private val sharedPreferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                Keys.PREF_LARGE_BUFFER_SIZE -> {
                    val newMultiplier: Int = PreferencesHelper.loadBufferSizeMultiplier()
                    if (newMultiplier != bufferSizeMultiplier) {
                        bufferSizeMultiplier = newMultiplier
                        // only swap the player while it is idle - doing it during playback
                        // would cut the stream off mid-sentence
                        if (!player.isPlaying && !player.isLoading) {
                            recreatePlayer()
                        }
                    }
                }
            }
        }


    /*
     * Rebuilds the player with the current buffer size and hands it to the session.
     *
     * initializePlayer() on its own only reassigns the `player` field. The MediaLibrarySession
     * was built with the previous instance and would keep using it, so the new buffer size
     * would never reach playback and the old player would leak. Both are handled here.
     */
    private fun recreatePlayer() {
        val previousPlayer: Player = player
        previousPlayer.removeListener(playerListener)
        initializePlayer()
        mediaLibrarySession.player = player
        previousPlayer.release()
        Log.v(tag, "Player rebuilt with buffer size multiplier $bufferSizeMultiplier.")
    }


    /*
     * Custom AnalyticsListener that enables AudioFX equalizer integration
     */
    private val analyticsListener = object : AnalyticsListener {
        override fun onAudioSessionIdChanged(
            eventTime: AnalyticsListener.EventTime,
            audioSessionId: Int
        ) {
            super.onAudioSessionIdChanged(eventTime, audioSessionId)
            // integrate with system equalizer (AudioFX)
            val intent = Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            intent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
            intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            intent.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            sendBroadcast(intent)
            // note: remember to broadcast AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, when not needed anymore
        }
    }
}
