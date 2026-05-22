package com.example.plainmusicplayer

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow

data class Song(val uri: Uri, val name: String)

// NEW: Data structure for Playlists
data class Playlist(
    val id: String,
    val name: String,
    val songUris: Set<String>
)

enum class RepeatMode { OFF, ALL, ONE }

object MusicState {
    val currentSong = MutableStateFlow<Song?>(null)
    val isPlaying = MutableStateFlow(false)
    var playlist: List<Song> = emptyList() // The active queue

    val progress = MutableStateFlow(0)
    val duration = MutableStateFlow(0)
    val isShuffle = MutableStateFlow(false)
    val repeatMode = MutableStateFlow(RepeatMode.OFF)

    val backgroundUri = MutableStateFlow<Uri?>(null)

    // NEW: Global playlist state
    val playlists = MutableStateFlow<List<Playlist>>(emptyList())
}