package com.anistream.app.ui.screen.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.anistream.app.core.common.EpisodeSlug
import com.anistream.app.core.common.toUserMessage
import com.anistream.app.domain.model.AnimeDetail
import com.anistream.app.domain.model.Episode
import com.anistream.app.domain.model.OfficialLink
import com.anistream.app.domain.model.StreamProvider
import com.anistream.app.domain.repository.AnimeRepository
import com.anistream.app.domain.repository.EpisodeMediaSourceRepository
import com.anistream.app.domain.repository.LibraryRepository
import com.anistream.app.domain.repository.SettingsRepository
import com.anistream.app.player.engine.PlaybackEngine
import com.anistream.app.player.provider.PlaybackProviderRegistry
import com.anistream.app.player.provider.PlaybackRequest
import com.anistream.app.player.source.EmbeddedPlaybackSource
import com.anistream.app.player.source.PlaybackKind
import com.anistream.app.player.source.PlaybackResolution
import com.anistream.app.player.source.PlaybackResolver
import com.anistream.app.player.source.SourceKind
import com.anistream.app.player.state.PlaybackEngineState
import com.anistream.app.player.state.TrackKind
import com.anistream.app.player.state.TrackOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val animeTitle: String = "",
    val animeCoverUrl: String? = null,
    val detail: AnimeDetail? = null,
    val episode: Episode? = null,
    val sourceAvailable: Boolean = false,
    val unavailableReason: String? = null,
    val providers: List<StreamProvider> = emptyList(),
    val officialLinks: List<OfficialLink> = emptyList(),
    val playbackKind: PlaybackKind = PlaybackKind.UNAVAILABLE,
    /** Name of the provider that produced a direct stream, shown as "via …". */
    val sourceProviderName: String? = null,
    val embeddedSources: List<EmbeddedPlaybackSource> = emptyList(),
    val selectedEmbeddedSource: EmbeddedPlaybackSource? = null,
    val embeddedLoading: Boolean = false,
    val embeddedError: String? = null,
    val availableQualities: List<String> = emptyList(),
    val selectedQuality: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackError: String? = null,
    val ended: Boolean = false,
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val autoplayNext: Boolean = true,
    val savedSourceLabel: String? = null,
    val mediaSourceError: String? = null,
    val resumedFromMs: Long = 0L,
    val showResumeNotice: Boolean = false,
    val episodeSwitchLoading: Boolean = false
)

class PlayerViewModel(
    private val animeSlug: String,
    initialEpisodeSlug: String,
    private val animeRepository: AnimeRepository,
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val mediaSourceRepository: EpisodeMediaSourceRepository,
    private val playbackProviders: PlaybackProviderRegistry,
    private val engine: PlaybackEngine,
    private val applicationScope: CoroutineScope
) : ViewModel() {

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    val player: Player? get() = engine.player

    private var currentDetail: AnimeDetail? = null
    private var currentEpisode: Episode? = null
    private var currentResolution: PlaybackResolution? = null
    private var preferredQuality: String? = null
    private var preferHighestQuality = true
    private var autoplayNext = true
    private var lastSavedAt = 0L
    private var wasPlaying = false
    private var handledEnd = false
    private var loadJob: Job? = null
    private var requestedEpisodeSlug: String = initialEpisodeSlug
    private var autoRefreshUsed = false

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                preferHighestQuality = settings.preferHighestQuality
                autoplayNext = settings.autoplayNext
                _state.update { it.copy(autoplayNext = settings.autoplayNext) }
            }
        }
        viewModelScope.launch {
            engine.state.collect { engineState -> onEngineState(engineState) }
        }
        loadEpisode(initialEpisodeSlug, allowResume = true)
    }

    fun loadEpisode(episodeSlug: String, allowResume: Boolean = true) {
        autoRefreshUsed = false
        loadEpisodeInternal(episodeSlug, allowResume, isAutoRefresh = false)
    }

    private fun loadEpisodeInternal(
        episodeSlug: String,
        allowResume: Boolean,
        isAutoRefresh: Boolean
    ) {
        loadJob?.cancel()
        requestedEpisodeSlug = episodeSlug
        handledEnd = false
        wasPlaying = false
        _state.update {
            it.copy(
                loading = true,
                error = null,
                episodeSwitchLoading = !isAutoRefresh,
                playbackError = null,
                sourceAvailable = false,
                unavailableReason = null,
                playbackKind = PlaybackKind.UNAVAILABLE,
                sourceProviderName = null,
                embeddedSources = emptyList(),
                selectedEmbeddedSource = null,
                embeddedLoading = false,
                embeddedError = null,
                showResumeNotice = false
            )
        }
        loadJob = viewModelScope.launch {
            if (currentEpisode != null) {
                saveProgress(engine.state.value.positionMs, engine.state.value.durationMs)
                engine.stop()
            }
            val cachedDetail = currentDetail
            val detailResult = if (cachedDetail != null && cachedDetail.slug == animeSlug) {
                Result.success(cachedDetail)
            } else {
                animeRepository.getAnimeDetail(animeSlug)
            }
            val detail = detailResult.getOrNull()
            val episode = detail?.episodes?.firstOrNull { it.slug == episodeSlug }
                ?: EpisodeSlug.number(episodeSlug)?.let { number ->
                    Episode(
                        slug = episodeSlug,
                        title = "Episode $number",
                        number = number,
                        displayTitle = "Episode $number"
                    )
                }

            if (detail == null || episode == null) {
                engine.stop()
                _state.update {
                    it.copy(
                        loading = false,
                        episodeSwitchLoading = false,
                        error = detailResult.exceptionOrNull()?.toUserMessage()
                            ?: "This episode is not in the metadata catalogue."
                    )
                }
                return@launch
            }

            currentDetail = detail
            currentEpisode = episode

            // Playback is resolved by an authorized provider, never by the
            // metadata catalogue. With no provider configured this is an
            // explicit unavailable result, not an invented stream.
            val resolution = playbackProviders.resolve(
                request = PlaybackRequest(
                    animeId = detail.slug,
                    animeTitle = detail.title,
                    episodeNumber = episode.number,
                    episodeTitle = episode.displayTitle,
                    episodePageUrl = episode.url,
                    officialLinks = detail.officialLinks
                ),
                preferredQuality = preferredQuality,
                preferHighestQuality = preferHighestQuality
            )
            currentResolution = resolution

            libraryRepository.touchEpisode(detail, episode)
            val savedSource = runCatching {
                mediaSourceRepository.find(detail.slug, episode.number)
            }.getOrNull()
            val saved = libraryRepository.getHistoryEntry(detail.slug, episode.number)
            val resumeAt = if (
                allowResume &&
                saved != null &&
                saved.positionMs > RESUME_MIN_MS &&
                !saved.completed &&
                (saved.durationMs <= 0L || saved.positionMs < saved.durationMs - RESUME_END_GUARD_MS)
            ) {
                saved.positionMs
            } else {
                0L
            }

            val listIndex = detail.episodes.indexOfFirst { it.slug == episode.slug }
            val nextSlug = if (listIndex in 0 until detail.episodes.lastIndex) {
                detail.episodes[listIndex + 1].slug
            } else {
                null
            }
            val previousSlug = if (listIndex > 0) {
                detail.episodes[listIndex - 1].slug
            } else {
                null
            }

            _state.update {
                it.copy(
                    loading = false,
                    episodeSwitchLoading = false,
                    error = null,
                    animeTitle = detail.title,
                    animeCoverUrl = detail.coverUrl,
                    detail = detail,
                    episode = episode,
                    sourceAvailable = resolution.isNative,
                    unavailableReason = resolution.unavailableReason,
                    providers = resolution.providers,
                    officialLinks = detail.officialLinks,
                    playbackKind = resolution.kind,
                    sourceProviderName = resolution.sources.firstOrNull()?.providerName,
                    embeddedSources = resolution.embeddedSources,
                    selectedEmbeddedSource = resolution.embeddedSources.firstOrNull(),
                    embeddedLoading = resolution.isEmbedded,
                    embeddedError = null,
                    availableQualities = resolution.sources.map { source -> source.qualityLabel }.distinct(),
                    selectedQuality = resolution.sources.firstOrNull()?.qualityLabel
                        ?: resolution.embeddedSources.firstOrNull()?.qualityLabel,
                    positionMs = resumeAt,
                    durationMs = saved?.durationMs ?: 0L,
                    resumedFromMs = resumeAt,
                    showResumeNotice = resumeAt > 0L,
                    playbackError = null,
                    ended = false,
                    savedSourceLabel = savedSource?.label,
                    hasNext = !nextSlug.isNullOrBlank(),
                    hasPrevious = !previousSlug.isNullOrBlank()
                )
            }

            if (resolution.isNative) {
                val source = resolution.sources.first()
                lastSavedAt = 0L
                engine.prepare(
                    url = source.url,
                    startPositionMs = resumeAt,
                    headers = source.headers,
                    mimeType = source.mimeType
                )
            } else {
                engine.stop()
            }
        }
    }

    fun togglePlayPause() {
        if (engine.state.value.isPlaying) engine.pause() else engine.play()
    }

    fun seekToFraction(fraction: Float) {
        val duration = _state.value.durationMs
        if (duration > 0L) {
            engine.seekTo((duration * fraction.coerceIn(0f, 1f)).toLong())
        }
    }

    fun selectQuality(label: String) {
        val resolution = currentResolution ?: return
        val source = resolution.sources.firstOrNull {
            it.qualityLabel.equals(label, ignoreCase = true)
        } ?: return
        val position = engine.state.value.positionMs
        preferredQuality = source.qualityLabel
        _state.update {
            it.copy(
                selectedQuality = source.qualityLabel,
                playbackError = null,
                showResumeNotice = false
            )
        }
        lastSavedAt = 0L
        engine.prepare(
            url = source.url,
            startPositionMs = position,
            headers = source.headers,
            mimeType = source.mimeType
        )
    }

    fun selectEmbeddedSource(source: EmbeddedPlaybackSource) {
        val available = currentResolution?.embeddedSources.orEmpty()
        if (available.none { it.url == source.url }) return
        _state.update {
            it.copy(
                selectedEmbeddedSource = source,
                embeddedLoading = true,
                embeddedError = null,
                selectedQuality = source.qualityLabel
            )
        }
    }

    fun onEmbeddedPageStarted() {
        _state.update { it.copy(embeddedLoading = true, embeddedError = null) }
    }

    fun onEmbeddedPageFinished() {
        _state.update { it.copy(embeddedLoading = false) }
    }

    fun onEmbeddedPageError(message: String) {
        _state.update {
            it.copy(
                embeddedLoading = false,
                embeddedError = message.ifBlank { "The provider player could not be loaded." }
            )
        }
    }

    fun selectAudioTrack(option: TrackOption) {
        if (option.kind == TrackKind.AUDIO) engine.selectTrack(option)
    }

    fun selectSubtitleTrack(option: TrackOption) {
        if (option.kind == TrackKind.SUBTITLE) engine.selectTrack(option)
    }

    fun disableSubtitles() {
        engine.disableTracks(TrackKind.SUBTITLE)
    }

    fun retryPlayback() {
        autoRefreshUsed = false
        loadEpisodeInternal(requestedEpisodeSlug, allowResume = true, isAutoRefresh = false)
    }

    fun nextEpisode() {
        val detail = currentDetail ?: return
        val episode = currentEpisode ?: return
        val index = detail.episodes.indexOfFirst { it.slug == episode.slug }
        val slug = if (index in 0 until detail.episodes.lastIndex) {
            detail.episodes[index + 1].slug
        } else {
            null
        }
        if (!slug.isNullOrBlank()) loadEpisode(slug)
    }

    fun previousEpisode() {
        val detail = currentDetail ?: return
        val episode = currentEpisode ?: return
        val index = detail.episodes.indexOfFirst { it.slug == episode.slug }
        val slug = if (index > 0) detail.episodes[index - 1].slug else null
        if (!slug.isNullOrBlank()) loadEpisode(slug)
    }

    fun dismissResumeNotice() {
        _state.update { it.copy(showResumeNotice = false) }
    }

    /**
     * Saves a direct media URL the user is authorized to play for this episode
     * and reloads the player. Only direct HLS/MP4/DASH files are accepted: a
     * provider page would need extraction, which AniStream does not do.
     */
    fun saveEpisodeSource(url: String) {
        val detail = currentDetail ?: return
        val episode = currentEpisode ?: return
        val resolver = PlaybackResolver()
        val trimmed = url.trim()
        if (resolver.classify(trimmed) != SourceKind.DIRECT_MEDIA) {
            _state.update {
                it.copy(
                    mediaSourceError = "Use a direct HLS (.m3u8), MP4, DASH (.mpd), WebM or MKV " +
                        "link. Provider pages and embed players are not opened here."
                )
            }
            return
        }
        viewModelScope.launch {
            runCatching {
                mediaSourceRepository.save(
                    animeSlug = detail.slug,
                    episodeNumber = episode.number,
                    url = trimmed,
                    mimeType = PlaybackResolver.mimeTypeFor(trimmed),
                    label = "Your source"
                )
            }.onSuccess {
                _state.update { it.copy(mediaSourceError = null) }
                loadEpisode(episode.slug, allowResume = false)
            }.onFailure { error ->
                _state.update { it.copy(mediaSourceError = error.toUserMessage()) }
            }
        }
    }

    /** Removes the saved source and returns to the explicit unavailable state. */
    fun clearEpisodeSource() {
        val detail = currentDetail ?: return
        val episode = currentEpisode ?: return
        viewModelScope.launch {
            runCatching { mediaSourceRepository.remove(detail.slug, episode.number) }
            engine.stop()
            _state.update {
                it.copy(
                    sourceAvailable = false,
                    playbackKind = PlaybackKind.UNAVAILABLE,
                    savedSourceLabel = null,
                    mediaSourceError = null
                )
            }
            loadEpisode(episode.slug, allowResume = false)
        }
    }

    fun saveNow() {
        if (!_state.value.sourceAvailable) return
        val anime = currentDetail ?: return
        val episode = currentEpisode ?: return
        val engineState = engine.state.value
        if (engineState.positionMs <= 0L) return
        applicationScope.launch {
            libraryRepository.saveProgress(
                animeSlug = anime.slug,
                animeTitle = anime.title,
                coverUrl = anime.coverUrl,
                episode = episode,
                positionMs = engineState.positionMs,
                durationMs = engineState.durationMs
            )
        }
    }

    override fun onCleared() {
        saveNow()
        engine.release()
        super.onCleared()
    }

    private suspend fun onEngineState(engineState: PlaybackEngineState) {
        _state.update { current ->
            current.copy(
                isPlaying = engineState.isPlaying,
                isBuffering = engineState.isBuffering,
                positionMs = engineState.positionMs,
                durationMs = if (engineState.durationMs > 0L) {
                    engineState.durationMs
                } else {
                    current.durationMs
                },
                playbackError = engineState.error,
                ended = engineState.ended,
                audioTracks = engineState.audioTracks,
                subtitleTracks = engineState.subtitleTracks
            )
        }

        if (
            engineState.error != null &&
            currentResolution?.isNative == true &&
            !autoRefreshUsed &&
            !_state.value.loading &&
            !_state.value.episodeSwitchLoading
        ) {
            // A temporary CDN URL commonly expires with a 403/404. Ask the
            // playback provider once more, then let the normal error UI handle
            // a repeat.
            autoRefreshUsed = true
            loadEpisodeInternal(requestedEpisodeSlug, allowResume = true, isAutoRefresh = true)
            return
        }

        val anime = currentDetail
        val episode = currentEpisode
        if (anime == null || episode == null) return

        if (engineState.isPlaying) {
            val now = System.currentTimeMillis()
            if (now - lastSavedAt >= PROGRESS_SAVE_INTERVAL_MS && engineState.positionMs > 0L) {
                lastSavedAt = now
                saveProgress(engineState.positionMs, engineState.durationMs)
            }
        } else if (wasPlaying && engineState.positionMs > 0L && !engineState.ended) {
            saveProgress(engineState.positionMs, engineState.durationMs)
        }

        if (engineState.ended && !handledEnd) {
            handledEnd = true
            saveProgress(engineState.durationMs, engineState.durationMs)
            if (autoplayNext) nextEpisode()
        }

        wasPlaying = engineState.isPlaying
    }

    private suspend fun saveProgress(positionMs: Long, durationMs: Long) {
        if (positionMs <= PROGRESS_MIN_MS) return
        val anime = currentDetail ?: return
        val episode = currentEpisode ?: return
        libraryRepository.saveProgress(
            animeSlug = anime.slug,
            animeTitle = anime.title,
            coverUrl = anime.coverUrl,
            episode = episode,
            positionMs = positionMs,
            durationMs = durationMs
        )
    }

    private companion object {
        const val RESUME_MIN_MS = 10_000L
        const val RESUME_END_GUARD_MS = 5_000L
        const val PROGRESS_SAVE_INTERVAL_MS = 5_000L
        const val PROGRESS_MIN_MS = 1_000L
    }
}
