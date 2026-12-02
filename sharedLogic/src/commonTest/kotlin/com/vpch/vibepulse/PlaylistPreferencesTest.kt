package com.vpch.vibepulse.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaylistPreferencesTest {

    @Test
    fun `toggleGenre adds new genre and removes existing ignoring case`() {
        val base = PlaylistPreferences(genres = listOf("Pop"))

        val added = base.toggleGenre("electronic")
        assertEquals(listOf("Pop", "electronic"), added.genres)

        val removed = added.toggleGenre("POP")
        assertEquals(listOf("electronic"), removed.genres)
    }

    @Test
    fun `isTrackAllowed filters explicit tracks when excludeExplicit is true`() {
        val prefs = PlaylistPreferences(excludeExplicit = true)

        val explicitTrack = Track(
            spotifyUri = "spotify:track:explicit",
            title = "Track",
            artist = "Artist",
            durationMs = 200_000L,
            isExplicit = true
        )
        val cleanTrack = Track(
            spotifyUri = "spotify:track:clean",
            title = "Track",
            artist = "Artist",
            durationMs = 200_000L,
            isExplicit = false
        )

        assertFalse(prefs.isTrackAllowed(explicitTrack))
        assertTrue(prefs.isTrackAllowed(cleanTrack))
    }

    @Test
    fun `isTrackAllowed blocks remixes and covers when excludeRemixesAndCovers is true`() {
        val prefs = PlaylistPreferences(excludeRemixesAndCovers = true)

        val remix = Track(
            spotifyUri = "spotify:track:remix",
            title = "Run Away (Club Remix)",
            artist = "DJ",
            durationMs = 210_000L
        )
        val live = Track(
            spotifyUri = "spotify:track:live",
            title = "Run Away - Live",
            artist = "DJ",
            durationMs = 210_000L
        )
        val original = Track(
            spotifyUri = "spotify:track:original",
            title = "Run Away",
            artist = "DJ",
            durationMs = 210_000L
        )

        assertFalse(prefs.isTrackAllowed(remix))
        assertFalse(prefs.isTrackAllowed(live))
        assertTrue(prefs.isTrackAllowed(original))
    }
}