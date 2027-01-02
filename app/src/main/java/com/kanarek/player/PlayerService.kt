@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.kanarek.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.kanarek.HomeActivity
import com.kanarek.R
import com.kanarek.cast.CastGlue
import com.kanarek.data.SettingsStore
import com.kanarek.data.Station
import com.kanarek.data.StationKind
import com.kanarek.data.stationIndexForHandoff
import com.kanarek.data.readBytesCapped
import com.kanarek.widget.PlayerWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/** Snapshot the Activity/widget read to render the current playlist position. */
data class PlayerUiState(
    val stations: List<Station> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    /** In-stream "now playing" text (ICY StreamTitle) for the current station — the track/show
     *  an internet radio announces mid-stream. Null when the stream carries none (typical for
     *  TV) or between stations; player errors temporarily replace it with a localized status. */
    val nowPlaying: String? = null,
    /** Track cover announced in-stream (ICY StreamUrl); null when the stream sends no image link. */
    val streamArtworkUrl: String? = null,
    val failure: PlayerFailure? = null,
    /** Something has played since the service started, not just been restored. */
    val hasPlayed: Boolean = false,
) {
    val currentStation: Station? get() = stations.getOrNull(currentIndex)
}

/** Current decoded video dimensions, pushed to the Activity so it can size the video surface to
 *  the stream's aspect ratio. [width]/[height] are 0 when the current stream carries no video
 *  (a radio station), which the UI reads as "hide the surface, this is audio-only". */
data class VideoSize(
    val width: Int = 0,
    val height: Int = 0,
) {
    val hasVideo: Boolean get() = width > 0 && height > 0
}

/**
 * Background playback engine: one [ExoPlayer] + [MediaSession] for the whole app, so playback
 * (and the system media notification / lock-screen controls that come with a MediaSession) keeps
 * running independent of any Activity. The player UI (`PlayerScreen`, hosted by
 * [com.kanarek.HomeActivity]) binds to this directly —
 * same process, so a plain [Binder] is enough, no MediaController/SessionToken round-trip needed.
 * The home-screen widget can't hold a live binder, so it drives playback through simple service
 * actions instead (see [PlayerWidgetProvider]); this service pushes the resulting state back out
 * to every widget instance via [PlayerWidgetProvider.updateAll].
 *
 * Not annotated `@UnstableApi` itself — that would make every external reference to this class
 * (Activity, widget) require its own opt-in too. The file-level opt-in above covers the unstable
 * Media3 calls made *inside* this file only; PlayerService's own public surface (LocalBinder,
 * uiState, setPlaylist, next, previous, togglePlayPause) is plain Kotlin/our own types.
 */
class PlayerService : MediaSessionService() {
    private lateinit var player: ExoPlayer

    /** The play flavor's CastPlayer (null in foss or when Play services are missing). Lives for
     *  the whole service lifetime; [activePlayer] flips between it and the local [player] as cast
     *  sessions come and go. */
    private var castPlayer: Player? = null

    /** Whichever engine currently owns playback — the local ExoPlayer or the CastPlayer. Every
     *  control path (toggle/next/prev/setPlaylist/pushState) goes through this, never [player]
     *  directly; only the video surface stays pinned to the local player (cast has no surface). */
    private lateinit var activePlayer: Player
    private lateinit var session: MediaSession
    private lateinit var settings: SettingsStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    /** Decoded video dimensions of the current stream (0×0 for audio), so the player UI
     *  can show and aspect-size a video surface for TV and hide it for radio. */
    private val _videoSize = MutableStateFlow(VideoSize())
    val videoSize: StateFlow<VideoSize> = _videoSize.asStateFlow()

    // True from a playback error until a new frame is rendered. Clearing the error is not enough:
    // retry and station changes reset it while the surface still holds the old frame.
    private val _videoFrameStale = MutableStateFlow(false)
    val videoFrameStale: StateFlow<Boolean> = _videoFrameStale.asStateFlow()

    /** Per-URL HTTP headers (User-Agent/Referer) for streams that need spoofed headers to pass
     *  geo/hotlink checks — keyed by [Station.streamUrl], repopulated on every [setPlaylistInternal]
     *  and read back by the [ResolvingDataSource] wired into the player in [onCreate]. Media3's
     *  [MediaItem] has no per-item request-headers field of its own, so this side-table plus a
     *  resolver keyed on the request URI is the standard way to get there. */
    private val streamHeaders = mutableMapOf<String, Map<String, String>>()
    private var currentVideoSurface: android.view.Surface? = null
    private var videoSurfaceGeneration = 0L

    private lateinit var playerListener: Player.Listener
    private val failureMachine = PlayerFailureMachine()
    private var retryJob: Job? = null
    private var retryGeneration = 0L

    /** A flaky stream can briefly reach isPlaying/STATE_READY before failing again. Only clearing
     *  the automatic-retry budget after playback holds for [STABILITY_RESET_DELAY_MS] - not on
     *  every transient blip - stops that from silently resetting the retry count on each blip and
     *  turning the bounded backoff in [PlayerFailureMachine] into an unbounded play/stop loop. */
    private var stabilityJob: Job? = null
    private var stabilityGeneration = 0L

    private val logoPrefetchGate = LogoPrefetchGate()

    private val binder = LocalBinder()

    inner class LocalBinder : Binder() {
        val service: PlayerService get() = this@PlayerService
    }

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(applicationContext)

        val httpDataSourceFactory =
            DefaultHttpDataSource
                .Factory()
                .setUserAgent("kanarek/1.0 (Android)")
                .setAllowCrossProtocolRedirects(true)
        val dataSourceFactory: DataSource.Factory =
            ResolvingDataSource.Factory(httpDataSourceFactory) { dataSpec ->
                val headers = streamHeaders[dataSpec.uri.toString()]
                if (headers.isNullOrEmpty()) {
                    dataSpec
                } else {
                    dataSpec.buildUpon().setHttpRequestHeaders(headers).build()
                }
            }
        val mediaSourceFactory =
            DefaultMediaSourceFactory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(
                    DefaultLoadErrorHandlingPolicy(INTERNAL_LOAD_RETRY_COUNT),
                )

        player =
            ExoPlayer
                .Builder(applicationContext)
                .setMediaSourceFactory(mediaSourceFactory)
                .build()
                .apply {
                    setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        true,
                    )
                    setHandleAudioBecomingNoisy(true)
                }
        activePlayer = player
        session = MediaSession.Builder(this, player).setSessionActivity(openPlayerIntent()).build()

        playerListener =
            object : Player.Listener {
                override fun onPlayWhenReadyChanged(
                    playWhenReady: Boolean,
                    reason: Int,
                ) {
                    // The UI binds locally, so no controller registers the session. Unregistered,
                    // media3 keeps no foreground service and Android ends background playback.
                    // Added on first play, not in onCreate: browsing stations shows no notification.
                    if (playWhenReady) addSession(session)
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) onPlaybackRecovering()
                    pushState()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) onPlaybackRecovering()
                    pushState()
                }

                override fun onMediaItemTransition(
                    mediaItem: MediaItem?,
                    reason: Int,
                ) {
                    resetFailure()
                    pushState()
                    mediaItem?.mediaId?.let { id ->
                        scope.launch { settings.setLastStationId(id) }
                    }
                }

                override fun onMetadata(metadata: androidx.media3.common.Metadata) {
                    if (_uiState.value.failure != null) return
                    for (i in 0 until metadata.length()) {
                        val entry = metadata.get(i)
                        if (entry is androidx.media3.extractor.metadata.icy.IcyInfo) {
                            updateNowPlaying(entry.title)
                            updateStreamArtwork(icyArtworkUrl(entry.url))
                            return
                        }
                    }
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    if (_uiState.value.failure != null) return
                    updateNowPlaying(
                        streamMetadataText(
                            station = _uiState.value.currentStation,
                            title = mediaMetadata.title,
                            artist = mediaMetadata.artist,
                        ),
                    )
                }

                override fun onPlayerError(error: PlaybackException) {
                    handlePlayerError(error)
                }

                override fun onRenderedFirstFrame() {
                    _videoFrameStale.value = false
                }

                override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                    _videoSize.value = VideoSize(size.width, size.height)
                }
            }
        activePlayer.addListener(playerListener)

        castPlayer =
            CastGlue.createCastPlayer(applicationContext) { cast ->
                switchTo(cast ?: player)
            }

        scope.launch {
            val stations = settings.stationsNow()
            if (stations.isNotEmpty()) {
                if (activePlayer === player) {
                    setPlaylistInternal(
                        stations,
                        startId = settings.lastStationIdNow(),
                        autoplay = false,
                    )
                } else {
                    // Preserve a receiver queue already active during service startup.
                    updateStreamHeaders(stations)
                    _uiState.value = _uiState.value.copy(stations = stations)
                    pushState()
                }
            }
        }
    }

    /** Target of a tap on the media notification. */
    private fun openPlayerIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            // The action keeps this apart from the news notification's PendingIntent, which has the
            // same component and request code; extras do not tell PendingIntents apart.
            Intent(this, HomeActivity::class.java)
                .setAction(ACTION_OPEN_PLAYER)
                .putExtra(HomeActivity.EXTRA_PAGE, HomeActivity.PAGE_PLAYER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onBind(intent: Intent): IBinder? =
        if (intent.action == SERVICE_INTERFACE) super.onBind(intent) else binder

    override fun onUnbind(intent: Intent): Boolean {
        if (intent.action == SERVICE_INTERFACE || !this::player.isInitialized) return super.onUnbind(intent)
        // Video cannot outlive its screen: leaving ends it, as before. Radio and casting play on.
        if (activePlayer === player && isPlayingVideo()) close()
        videoSurfaceGeneration++
        currentVideoSurface = null
        player.clearVideoSurface()
        // True, so this runs again when the UI rebinds to the surviving service and leaves once more.
        return true
    }

    private fun isPlayingVideo(): Boolean =
        when (_uiState.value.currentStation?.kind) {
            StationKind.TV -> true
            StationKind.UNKNOWN -> player.currentTracks.containsType(C.TRACK_TYPE_VIDEO)
            StationKind.RADIO, null -> false
        }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> if (PlayerActionAuth.accepts(this, intent)) togglePlayPause()
            ACTION_NEXT -> if (PlayerActionAuth.accepts(this, intent)) skipFromWidget(forward = true)
            ACTION_PREV -> if (PlayerActionAuth.accepts(this, intent)) skipFromWidget(forward = false)
            ACTION_CLOSE -> if (PlayerActionAuth.accepts(this, intent)) close()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /** "Close app": ends playback on a cast receiver too, even with an outside controller still bound. */
    private fun close() {
        retryJob?.cancel()
        activePlayer.stop()
        pauseAllPlayersAndStopSelf()
    }

    fun setPlaylist(stations: List<Station>) {
        val currentId =
            if (activePlayer.mediaItemCount > 0) {
                activePlayer.currentMediaItem?.mediaId
            } else {
                null
            }
        val wasPlaying = activePlayer.playWhenReady
        scope.launch {
            val keepId = currentId?.takeIf { id -> stations.any { it.id == id } }
            setPlaylistInternal(
                stations,
                startId = keepId ?: settings.lastStationIdNow(),
                autoplay = wasPlaying && keepId != null,
            )
        }
    }

    fun playStationById(id: String) {
        scope.launch {
            setPlaylistInternal(settings.stationsNow(), startId = id, autoplay = true)
        }
    }

    fun togglePlayPause() {
        if (_uiState.value.failure != null) {
            retry()
            return
        }
        if (activePlayer.mediaItemCount == 0) {
            scope.launch {
                setPlaylistInternal(
                    settings.stationsNow(),
                    startId = settings.lastStationIdNow(),
                    autoplay = true,
                )
            }
            return
        }
        activePlayer.playWhenReady = !activePlayer.playWhenReady
    }

    fun retry() {
        if (_uiState.value.failure == null || activePlayer.mediaItemCount == 0) return
        resetFailure()
        activePlayer.prepare()
        activePlayer.playWhenReady = true
        pushState()
    }

    fun next() {
        if (activePlayer.mediaItemCount == 0) return
        resetFailure()
        activePlayer.seekToNextMediaItem()
        activePlayer.prepare()
    }

    fun previous() {
        if (activePlayer.mediaItemCount == 0) return
        resetFailure()
        activePlayer.seekToPreviousMediaItem()
        activePlayer.prepare()
    }

    /** Widget Next/Previous. Unlike [next]/[previous] from the app UI, a widget skip always starts
     *  playback: the widget starts the service with startForegroundService, and Android kills the
     *  app with ForegroundServiceDidNotStartInTimeException when the service never reaches the
     *  foreground. On a cold service the stations load like in [togglePlayPause], starting from the
     *  last station, then step one. The seek calls are the ones [next]/[previous] make, so the list
     *  ends behave the same. With no stations nothing plays - the same hole [togglePlayPause] has;
     *  Media3 1.11.1 has no public way to satisfy a foreground-service start without playback. */
    private fun skipFromWidget(forward: Boolean) {
        if (activePlayer.mediaItemCount == 0) {
            scope.launch {
                val stations = settings.stationsNow()
                if (stations.isEmpty()) return@launch
                setPlaylistInternal(
                    stations,
                    startId = settings.lastStationIdNow(),
                    autoplay = false,
                )
                skipLoaded(forward)
            }
            return
        }
        skipLoaded(forward)
    }

    private fun skipLoaded(forward: Boolean) {
        resetFailure()
        if (forward) activePlayer.seekToNextMediaItem() else activePlayer.seekToPreviousMediaItem()
        activePlayer.prepare()
        activePlayer.playWhenReady = true
    }

    /** Detach the video surface right now, synchronously - call this *before* triggering an
     *  inline<->fullscreen swap, not from the old SurfaceView's surfaceDestroyed callback. Android
     *  force-disconnects a SurfaceView's BufferQueue producer synchronously with that callback; if
     *  MediaCodec still holds a live connection at that instant (as it does with the deferred
     *  release in [setVideoSurface]), that force-disconnect is a fatal MediaCodecVideoRenderer
     *  crash, not a clean handoff - confirmed on-device, 100% reproducible on every fullscreen
     *  toggle while a video station is playing. Releasing here, before Compose tears the old
     *  AndroidView down, lets ExoPlayer detach from the surface through its own API first. */
    fun releaseVideoSurfaceForHandoff() {
        videoSurfaceGeneration++
        currentVideoSurface = null
        player.clearVideoSurface()
    }

    /** Attach a valid output immediately. Null means a view is going away; defer that detach long
     *  enough for a replacement fullscreen/inline surface to attach, then clear only when the same
     *  surface is still current and has actually become invalid. */
    fun setVideoSurface(surface: android.view.Surface?) {
        if (surface != null) {
            if (!surface.isValid) return
            videoSurfaceGeneration++
            currentVideoSurface = surface
            player.setVideoSurface(surface)
            return
        }

        val candidate = currentVideoSurface ?: return
        val generation = videoSurfaceGeneration
        scope.launch {
            delay(SURFACE_RELEASE_DELAY_MS)
            if (videoSurfaceGeneration != generation ||
                currentVideoSurface !== candidate ||
                candidate.isValid
            ) {
                return@launch
            }
            currentVideoSurface = null
            player.clearVideoSurface()
        }
    }

    private fun setPlaylistInternal(
        stations: List<Station>,
        startId: String?,
        autoplay: Boolean,
    ) {
        resetFailure()
        if (stations.isEmpty()) {
            activePlayer.stop()
            activePlayer.clearMediaItems()
            streamHeaders.clear()
            _videoSize.value = VideoSize()
            _uiState.value = PlayerUiState(hasPlayed = _uiState.value.hasPlayed)
            pushWidget()
            return
        }
        _videoSize.value = VideoSize()
        updateStreamHeaders(stations)
        val items = stations.map { it.toMediaItem() }
        val startIndex =
            stations.indexOfFirst { it.id == startId }.let { index ->
                if (index >= 0) index else 0
            }
        activePlayer.setMediaItems(items, startIndex, C.TIME_UNSET)
        activePlayer.prepare()
        activePlayer.playWhenReady = autoplay
        _uiState.value =
            PlayerUiState(
                stations = stations,
                currentIndex = startIndex,
                isPlaying = autoplay,
                hasPlayed = _uiState.value.hasPlayed,
            )
        pushWidget()
    }

    private fun updateStreamHeaders(stations: List<Station>) {
        streamHeaders.clear()
        stations.forEach { station ->
            val headers =
                buildMap {
                    station.userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
                    station.referrer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
                }
            if (headers.isNotEmpty()) streamHeaders[station.streamUrl] = headers
        }
    }

    private fun switchTo(target: Player) {
        if (!this::activePlayer.isInitialized || target === activePlayer) return
        resetFailure()
        val old = activePlayer
        val wasPlaying = old.playWhenReady
        val mediaId = old.currentMediaItem?.mediaId
        val index =
            if (old.mediaItemCount > 0) {
                old.currentMediaItemIndex
            } else {
                _uiState.value.currentIndex.coerceAtLeast(0)
            }
        old.removeListener(playerListener)
        old.stop()
        activePlayer = target
        target.addListener(playerListener)
        session.player = target
        _videoSize.value = VideoSize()
        val stations = _uiState.value.stations
        // Only the stopped local engine needs automatic restoration. Cast can have
        // a receiver queue not yet reflected in its timeline; never overwrite it here.
        if (target === player) {
            if (stations.isEmpty()) {
                target.clearMediaItems()
            } else {
                val startIndex = stationIndexForHandoff(stations, mediaId, index)
                target.setMediaItems(stations.map { it.toMediaItem() }, startIndex, C.TIME_UNSET)
                target.prepare()
                target.playWhenReady = wasPlaying
            }
        }
        // A receiver that is already playing fires no playWhenReady change.
        if (target.playWhenReady) addSession(session)
        pushState()
    }

    private fun handlePlayerError(error: PlaybackException) {
        retryJob?.cancel()
        stabilityJob?.cancel()
        stabilityJob = null
        stabilityGeneration++
        _videoFrameStale.value = true
        val kind = PlayerFailures.classify(error.errorCode)
        val transition = failureMachine.onError(kind, findHttpStatus(error))
        val failure = transition.failure
        _uiState.value =
            _uiState.value.copy(
                isPlaying = false,
                isBuffering = false,
                nowPlaying = failureText(failure),
                streamArtworkUrl = null,
                failure = failure,
            )
        pushWidget()

        val retryDelayMs = transition.retryDelayMs ?: return
        val generation = ++retryGeneration
        val mediaId = activePlayer.currentMediaItem?.mediaId
        retryJob =
            scope.launch {
                delay(retryDelayMs)
                if (generation != retryGeneration ||
                    mediaId != activePlayer.currentMediaItem?.mediaId ||
                    _uiState.value.failure != failure
                ) {
                    return@launch
                }
                activePlayer.prepare()
                activePlayer.playWhenReady = true
            }
    }

    /** Playback reached isPlaying/STATE_READY. Clears the visible error right away (it's not
     *  failing right now), but only restores the automatic-retry budget once that holds for
     *  [STABILITY_RESET_DELAY_MS] - see [stabilityJob]'s doc. */
    private fun onPlaybackRecovering() {
        retryJob?.cancel()
        retryJob = null
        retryGeneration++
        if (_uiState.value.failure != null) {
            _uiState.value = _uiState.value.copy(failure = null, nowPlaying = null, streamArtworkUrl = null)
        }
        val generation = ++stabilityGeneration
        stabilityJob?.cancel()
        stabilityJob =
            scope.launch {
                delay(STABILITY_RESET_DELAY_MS)
                if (generation == stabilityGeneration) failureMachine.reset()
            }
    }

    private fun resetFailure() {
        retryJob?.cancel()
        retryJob = null
        retryGeneration++
        stabilityJob?.cancel()
        stabilityJob = null
        stabilityGeneration++
        failureMachine.reset()
        _uiState.value = _uiState.value.copy(failure = null, nowPlaying = null, streamArtworkUrl = null)
    }

    private fun findHttpStatus(error: PlaybackException): Int? {
        var cause: Throwable? = error
        repeat(MAX_CAUSE_DEPTH) {
            val current = cause ?: return null
            if (current is HttpDataSource.InvalidResponseCodeException) {
                return current.responseCode
            }
            cause = current.cause
        }
        return null
    }

    private fun failureText(failure: PlayerFailure): String {
        val base =
            when (failure.kind) {
                PlayerFailureKind.NETWORK -> getString(R.string.player_error_network)
                PlayerFailureKind.HTTP ->
                    failure.httpStatus?.let { status ->
                        getString(R.string.player_error_http_status, status)
                    } ?: getString(R.string.player_error_http)
                PlayerFailureKind.DECODER -> getString(R.string.player_error_decoder)
                PlayerFailureKind.UNAVAILABLE -> getString(R.string.player_error_unavailable)
            }
        return if (failure.retryPending) {
            getString(
                R.string.player_error_retrying,
                base,
                failure.automaticRetryAttempt,
                failure.maxAutomaticRetries,
            )
        } else {
            getString(R.string.player_error_retry_hint, base)
        }
    }

    private fun pushState() {
        _uiState.value =
            _uiState.value.copy(
                currentIndex = activePlayer.currentMediaItemIndex,
                isPlaying = activePlayer.isPlaying,
                isBuffering = activePlayer.playbackState == Player.STATE_BUFFERING,
                hasPlayed = _uiState.value.hasPlayed || activePlayer.isPlaying,
            )
        pushWidget()
    }

    private fun updateNowPlaying(value: CharSequence?) {
        val normalized = value?.toString()?.trim()?.takeIf(String::isNotEmpty)
        if (_uiState.value.nowPlaying == normalized) return
        _uiState.value = _uiState.value.copy(nowPlaying = normalized)
        pushWidget()
    }

    private fun updateStreamArtwork(url: String?) {
        if (_uiState.value.streamArtworkUrl == url) return
        _uiState.value = _uiState.value.copy(streamArtworkUrl = url)
    }

    private fun pushWidget(scheduleLogoFetch: Boolean = true) {
        val state = _uiState.value
        val station =
            state.currentStation?.let { current ->
                if (current.logoUrl.isNullOrBlank()) {
                    com.kanarek.data.Favicons
                        .firstFor(current.streamUrl)
                        ?.let { current.copy(logoUrl = it) } ?: current
                } else {
                    current
                }
            }
        if (scheduleLogoFetch) prefetchLogo(station?.logoUrl)
        PlayerWidgetProvider.updateAll(
            context = applicationContext,
            station = station,
            isPlaying = state.isPlaying,
            errorText = state.failure?.let(::failureText),
            nowPlaying = state.nowPlaying,
        )
    }

    private fun prefetchLogo(url: String?) {
        if (url.isNullOrBlank() || !logoPrefetchGate.tryStart(url)) return
        scope.launch(Dispatchers.IO) {
            var ready = false
            try {
                val cached =
                    runCatching {
                        com.kanarek.widget.WidgetImageCache.get(applicationContext, url)
                    }.getOrNull()
                ready = cached != null || fetchAndCacheBitmap(applicationContext, url)
                // Serialize widget updates on Main; never reschedule from the completion.
                if (ready && logoPrefetchGate.shouldRefresh(url, downloaded = cached == null)) {
                    scope.launch(Dispatchers.Main.immediate) {
                        pushWidget(scheduleLogoFetch = false)
                    }
                }
            } finally {
                logoPrefetchGate.finish(url, ready)
            }
        }
    }

    override fun onDestroy() {
        retryJob?.cancel()
        stabilityJob?.cancel()
        session.release()
        CastGlue.releaseCastPlayer(castPlayer)
        player.release()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_TOGGLE = "com.kanarek.player.action.TOGGLE"
        const val ACTION_CLOSE = "com.kanarek.player.action.CLOSE"
        private const val ACTION_OPEN_PLAYER = "com.kanarek.player.action.OPEN_PLAYER"
        const val ACTION_NEXT = "com.kanarek.player.action.NEXT"
        const val ACTION_PREV = "com.kanarek.player.action.PREV"

        private const val INTERNAL_LOAD_RETRY_COUNT = 1
        private const val MAX_CAUSE_DEPTH = 8
        private const val IMG_TIMEOUT_MS = 6_000
        private const val MAX_IMAGE_PX = 200
        private const val MAX_IMAGE_BYTES = 3 * 1024 * 1024
        private const val SURFACE_RELEASE_DELAY_MS = 750L
        private const val STABILITY_RESET_DELAY_MS = 10_000L

        private fun Station.toMediaItem(): MediaItem =
            MediaItem
                .Builder()
                .setMediaId(id)
                .setUri(streamUrl)
                .setMediaMetadata(
                    MediaMetadata
                        .Builder()
                        .setTitle(name)
                        .setArtist(groupTitle)
                        .setArtworkUri(
                            logoUrl
                                ?.takeIf { it.isNotBlank() }
                                ?.let { Uri.parse(it) },
                        ).build(),
                ).build()

        private fun fetchAndCacheBitmap(
            context: Context,
            url: String,
        ): Boolean =
            runCatching {
                val conn =
                    (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = IMG_TIMEOUT_MS
                        readTimeout = IMG_TIMEOUT_MS
                        instanceFollowRedirects = true
                    }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching false
                    val bytes = conn.inputStream.use { it.readBytesCapped(MAX_IMAGE_BYTES) }
                    val image = decodeScaled(bytes, MAX_IMAGE_PX) ?: return@runCatching false
                    com.kanarek.widget.WidgetImageCache.put(context, url, image)
                    true
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(false)

        private fun decodeScaled(
            bytes: ByteArray,
            maxPx: Int,
        ): android.graphics.Bitmap? {
            val bounds =
                android.graphics.BitmapFactory
                    .Options()
                    .apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            var width = bounds.outWidth
            var height = bounds.outHeight
            while (width / 2 >= maxPx || height / 2 >= maxPx) {
                width /= 2
                height /= 2
                sample *= 2
            }
            val options =
                android.graphics.BitmapFactory
                    .Options()
                    .apply { inSampleSize = sample }
            return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }
    }
}
