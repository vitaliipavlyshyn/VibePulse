package com.vpch.vibepulse


import com.vpch.vibepulse.domain.coordinator.ActivityCoordinator
import com.vpch.vibepulse.domain.model.PlaybackSnapshot
import com.vpch.vibepulse.domain.model.Track
import com.vpch.vibepulse.domain.model.User
import com.vpch.vibepulse.domain.model.WeatherSnapshot
import com.vpch.vibepulse.domain.repository.PlaybackRepository
import com.vpch.vibepulse.domain.repository.WeatherRepository
import com.vpch.vibepulse.domain.service.TrackScoringEngine
import com.vpch.vibepulse.domain.usecase.GenerateActivityPlaylistUseCase
import com.vpch.vibepulse.sensor.CadenceMeter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActivityCoordinatorTest {

    private class FakeCadenceMeter(override var currentCadence: Int = 0) : CadenceMeter {

        var isRunning: Boolean = false
            private set

        override fun start() {
            isRunning = true
        }

        override fun stop() {
            isRunning = false
        }

        override fun getCadence(): Int = currentCadence
    }

    private class FakeWeatherRepository : WeatherRepository {
        private val _currentWeather = MutableStateFlow<WeatherSnapshot?>(null)
        override val currentWeather: StateFlow<WeatherSnapshot?> = _currentWeather

        override suspend fun getWeather(forceRefresh: Boolean): Result<WeatherSnapshot> =
            _currentWeather.value?.let { Result.success(it) }
                ?: Result.failure(IllegalStateException("No weather"))
    }

    private class FakePlaybackRepository : PlaybackRepository {
        private val _state = MutableStateFlow(PlaybackSnapshot())
        override val state: StateFlow<PlaybackSnapshot> = _state

        val playedBatches = mutableListOf<List<Track>>()
        var resetQueueCalls = 0
        var clearPlaybackStateCalls = 0
        var pauseImmediateCalls = 0
        var pauseCalls = 0
        var resumeCalls = 0

        override suspend fun connectRemote(): Result<Unit> = Result.success(Unit)
        override fun disconnectRemote() {
            _state.value = _state.value.copy(isRemoteConnected = false)
        }

        override fun resetQueue() {
            resetQueueCalls++
        }

        override suspend fun playBatch(tracks: List<Track>): Result<Unit> {
            playedBatches.add(tracks)
            val first = tracks.firstOrNull()
            _state.value = _state.value.copy(
                currentTrack = first,
                isPlaying = first != null,
                positionMs = 0L,
                durationMs = first?.durationMs ?: 0L
            )
            return Result.success(Unit)
        }

        override suspend fun resume(): Result<Unit> {
            resumeCalls++
            _state.value = _state.value.copy(isPlaying = true)
            return Result.success(Unit)
        }

        override suspend fun pause(): Result<Unit> {
            pauseCalls++
            _state.value = _state.value.copy(isPlaying = false)
            return Result.success(Unit)
        }

        override fun pauseImmediate() {
            pauseImmediateCalls++
            _state.value = _state.value.copy(isPlaying = false)
        }

        override suspend fun skipToNext(): Result<Unit> = Result.success(Unit)
        override suspend fun seekTo(positionMs: Long): Result<Unit> = Result.success(Unit)
        override suspend fun enqueueNextIfNeeded(nextTrackProvider: suspend () -> Track?) {}
        override suspend fun syncState() {}

        override fun clearPlaybackState() {
            clearPlaybackStateCalls++
            _state.value = PlaybackSnapshot()
        }
    }

    private fun sampleTrack(id: String) = Track(
        spotifyUri = "spotify:track:$id",
        title = "Track $id",
        artist = "Artist $id",
        durationMs = 180_000L
    )

    private fun createCoordinator(
        cadenceMeter: FakeCadenceMeter,
        weatherRepository: FakeWeatherRepository,
        playbackRepository: FakePlaybackRepository,
        generator: ((Int) -> List<Track>)? = null
    ): ActivityCoordinator {
        val useCase = GenerateActivityPlaylistUseCase(
            trackRepository = object : com.vpch.vibepulse.domain.repository.TrackRepository {
                override suspend fun searchTracks(query: String, limit: Int, offset: Int) =
                    Result.success(emptyList<com.vpch.vibepulse.domain.model.TrackCandidate>())

                override suspend fun getAudioFeatures(trackIds: List<String>) =
                    Result.success(emptyMap<String, com.vpch.vibepulse.domain.model.TrackAudioFeatures>())

                override suspend fun isTrackSaved(trackId: String) = Result.success(false)
                override suspend fun setTrackSaved(trackId: String, saved: Boolean) = Result.success(Unit)
            },
            scoringEngine = TrackScoringEngine()
        )
        return ActivityCoordinator(
            cadenceMeter = cadenceMeter,
            weatherRepository = weatherRepository,
            generatePlaylist = useCase,
            playbackRepository = playbackRepository
        )
    }

    @Test
    fun `startSession initializes state and starts cadence meter`() {
        val meter = FakeCadenceMeter(currentCadence = 115)
        val weatherRepo = FakeWeatherRepository()
        val playbackRepo = FakePlaybackRepository()
        val coordinator = createCoordinator(meter, weatherRepo, playbackRepo)

        val user = User(spotifyId = "u1", displayName = "Vitalii", hasPremium = true)
        val activity = coordinator.startSession(user)

        assertNotNull(activity)
        assertTrue(meter.isRunning)
        assertEquals(1, playbackRepo.resetQueueCalls)
        assertFalse(coordinator.sessionState.value.isAutoPaused)
    }

    @Test
    fun `endSession finishes activity and clears playback state`() = runTest {
        val meter = FakeCadenceMeter(currentCadence = 140)
        val weatherRepo = FakeWeatherRepository()
        val playbackRepo = FakePlaybackRepository()
        val coordinator = createCoordinator(meter, weatherRepo, playbackRepo)

        val user = User(spotifyId = "u1", displayName = "Vitalii", hasPremium = true)
        coordinator.startSession(user)
        playbackRepo.playBatch(listOf(sampleTrack("1"), sampleTrack("2")))

        val finished = coordinator.endSession()

        assertNotNull(finished)
        assertFalse(meter.isRunning)
        assertEquals(1, playbackRepo.clearPlaybackStateCalls)
        assertNull(playbackRepo.state.value.currentTrack)
        assertFalse(playbackRepo.state.value.isPlaying)
    }

    @Test
    fun `onTick triggers autoPause after four consecutive zero cadence ticks following movement`() = runTest {
        val meter = FakeCadenceMeter(currentCadence = 120)
        val weatherRepo = FakeWeatherRepository()
        val playbackRepo = FakePlaybackRepository()
        val coordinator = createCoordinator(meter, weatherRepo, playbackRepo)

        coordinator.startSession(User(spotifyId = "u1", displayName = "Vitalii", hasPremium = true))
        coordinator.onTick()

        meter.currentCadence = 0
        repeat(3) {
            coordinator.onTick()
            assertFalse(coordinator.sessionState.value.isAutoPaused)
        }

        coordinator.onTick()
        assertTrue(coordinator.sessionState.value.isAutoPaused)
        assertEquals(0, coordinator.sessionState.value.currentCadence)
        assertTrue(playbackRepo.pauseImmediateCalls >= 1)
    }

    @Test
    fun `onTick resumes playback when cadence rises above zero while autoPaused`() = runTest {
        val meter = FakeCadenceMeter(currentCadence = 120)
        val weatherRepo = FakeWeatherRepository()
        val playbackRepo = FakePlaybackRepository()
        val coordinator = createCoordinator(meter, weatherRepo, playbackRepo)

        coordinator.startSession(User(spotifyId = "u1", displayName = "Vitalii", hasPremium = true))
        coordinator.onTick()

        meter.currentCadence = 0
        repeat(4) { coordinator.onTick() }
        assertTrue(coordinator.sessionState.value.isAutoPaused)

        val resumesBefore = playbackRepo.resumeCalls
        meter.currentCadence = 110
        coordinator.onTick()

        assertFalse(coordinator.sessionState.value.isAutoPaused)
        assertEquals(resumesBefore + 1, playbackRepo.resumeCalls)
        assertNotEquals(-1, coordinator.sessionState.value.currentCadence)
    }
}