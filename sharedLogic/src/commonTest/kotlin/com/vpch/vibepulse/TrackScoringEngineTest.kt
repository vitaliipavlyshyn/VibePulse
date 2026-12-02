package com.vpch.vibepulse.domain.service

import com.vpch.vibepulse.domain.model.PaceZone
import com.vpch.vibepulse.domain.model.PlaylistPreferences
import com.vpch.vibepulse.domain.model.Track
import com.vpch.vibepulse.domain.model.TrackAudioFeatures
import com.vpch.vibepulse.domain.model.TrackCandidate
import com.vpch.vibepulse.domain.model.WeatherSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrackScoringEngineTest {

    private val engine = TrackScoringEngine()

    @Test
    fun `selectGenres returns up to two normalized genres from user preferences`() {
        val prefs = PlaylistPreferences(
            genres = listOf("Drum & Bass", "R&B", "Hip-Hop")
        )

        val result = engine.selectGenres(
            zone = PaceZone.RUN,
            weather = null,
            preferences = prefs
        )

        assertEquals(2, result.size)
        assertTrue(result.all { it in setOf("drum-and-bass", "r-n-b", "hip-hop") })
    }

    @Test
    fun `selectGenres falls back to zone and weather pool when user genres empty`() {
        val rainWeather = WeatherSnapshot(
            area = "Lviv",
            temperature = 11.0,
            condition = "Light rain",
            conditionMain = "Rain",
            iconUrl = null
        )

        val result = engine.selectGenres(
            zone = PaceZone.WALK,
            weather = rainWeather,
            preferences = PlaylistPreferences(weatherEnabled = true, genres = emptyList())
        )

        assertEquals(2, result.size)
        assertTrue(result.all { it in setOf("indie", "r-n-b", "soul", "alternative") })
    }

    @Test
    fun `isSpam identifies spam keywords in title or artist`() {
        val spamCandidate = TrackCandidate(
            track = Track(
                spotifyUri = "spotify:track:1",
                title = "Deep Sleep White Noise",
                artist = "Ambient",
                durationMs = 300_000L
            ),
            popularity = 20,
            isPlayable = true
        )
        val regularCandidate = TrackCandidate(
            track = Track(
                spotifyUri = "spotify:track:2",
                title = "Pace Setter",
                artist = "Runner",
                durationMs = 190_000L
            ),
            popularity = 75,
            isPlayable = true
        )

        assertTrue(engine.isSpam(spamCandidate))
        assertTrue(!engine.isSpam(regularCandidate))
    }

    @Test
    fun `score ranks tempo and vibe match higher than mismatch`() {
        val goodMatch = TrackAudioFeatures(
            tempo = 170.0,
            energy = 0.85,
            danceability = 0.68,
            valence = 0.60,
            instrumentalness = 0.0
        )
        val poorMatch = TrackAudioFeatures(
            tempo = 75.0,
            energy = 0.20,
            danceability = 0.30,
            valence = 0.20,
            instrumentalness = 0.0
        )

        val highScore = engine.score(
            features = goodMatch,
            popularity = 80,
            targetCadence = 170,
            zone = PaceZone.RUN,
            weather = null,
            weatherEnabled = false
        )
        val lowScore = engine.score(
            features = poorMatch,
            popularity = 80,
            targetCadence = 170,
            zone = PaceZone.RUN,
            weather = null,
            weatherEnabled = false
        )

        assertTrue(highScore > lowScore)
    }
}