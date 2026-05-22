package com.example.plainmusicplayer

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

class MusicViewModel : ViewModel() {
    private val _songs = MutableStateFlow<List<Song>>(emptyList())
    val allSongs: StateFlow<List<Song>> = _songs.asStateFlow()

    val searchQuery = MutableStateFlow("")
    val cjkRegex = Regex("[\\u4E00-\\u9FFF\\u3040-\\u309F\\u30A0-\\u30FF]")

    val currentSong = MusicState.currentSong
    val isPlaying = MusicState.isPlaying
    val progress = MusicState.progress
    val duration = MusicState.duration
    val isShuffle = MusicState.isShuffle
    val repeatMode = MusicState.repeatMode
    val backgroundUri = MusicState.backgroundUri
    val playlists = MusicState.playlists

    fun loadSavedData(context: Context) {
        val prefs = context.getSharedPreferences("MusicAppPrefs", Context.MODE_PRIVATE)
        prefs.getString("bgUri", null)?.let { backgroundUri.value = Uri.parse(it) }
        prefs.getString("folderUri", null)?.let { scanFolder(context, Uri.parse(it)) }
        loadPlaylists(context)
    }

    private fun loadPlaylists(context: Context) {
        val prefs = context.getSharedPreferences("MusicAppPrefs", Context.MODE_PRIVATE)
        val data = prefs.getString("saved_playlists", "") ?: ""
        if (data.isNotEmpty()) {
            val list = data.split("|||").mapNotNull { entry ->
                val parts = entry.split(":::")
                if (parts.size == 3) {
                    Playlist(parts[0], parts[1], parts[2].split(",").filter { it.isNotEmpty() }.toSet())
                } else null
            }
            MusicState.playlists.value = list
        }
    }

    private fun savePlaylists(context: Context, updatedList: List<Playlist>) {
        val data = updatedList.joinToString("|||") { "${it.id}:::${it.name}:::${it.songUris.joinToString(",")}" }
        context.getSharedPreferences("MusicAppPrefs", Context.MODE_PRIVATE)
            .edit().putString("saved_playlists", data).apply()
    }

    fun createPlaylist(context: Context, name: String, uris: Set<String>) {
        val newList = MusicState.playlists.value + Playlist(UUID.randomUUID().toString(), name, uris)
        MusicState.playlists.value = newList
        savePlaylists(context, newList)
    }

    fun deletePlaylist(context: Context, id: String) {
        val newList = MusicState.playlists.value.filter { it.id != id }
        MusicState.playlists.value = newList
        savePlaylists(context, newList)
    }

    fun saveAndScanFolder(context: Context, folderUri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(folderUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.getSharedPreferences("MusicAppPrefs", Context.MODE_PRIVATE)
                .edit().putString("folderUri", folderUri.toString()).apply()
        } catch (e: Exception) {
            Log.e("MusicApp", "Failed to take persistable permission", e)
        }
        scanFolder(context, folderUri)
    }

    fun saveBackground(context: Context, imageUri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(imageUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.getSharedPreferences("MusicAppPrefs", Context.MODE_PRIVATE)
                .edit().putString("bgUri", imageUri.toString()).apply()
            backgroundUri.value = imageUri
        } catch (e: Exception) {
            Log.e("MusicApp", "Failed to take persistable permission", e)
        }
    }

    fun clearBackground(context: Context) {
        context.getSharedPreferences("MusicAppPrefs", Context.MODE_PRIVATE).edit().remove("bgUri").apply()
        backgroundUri.value = null
    }

    private fun scanFolder(context: Context, folderUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val rootFolder = DocumentFile.fromTreeUri(context, folderUri)
            val mp3Files = mutableListOf<Song>()

            rootFolder?.listFiles()?.forEach { file ->
                if (file.isFile && file.name?.endsWith(".mp3", ignoreCase = true) == true) {
                    mp3Files.add(Song(file.uri, file.name ?: "Unknown"))
                }
            }
            _songs.value = mp3Files

            // EXACT QUEUE RESTORATION LOGIC
            val prefs = context.getSharedPreferences("MusicAppPrefs", Context.MODE_PRIVATE)
            val lastUriStr = prefs.getString("lastSongUri", null)
            val lastProgress = prefs.getInt("lastProgress", 0)
            val lastQueueStr = prefs.getString("lastQueue", "") ?: ""

            // Restore the exact playlist queue we were listening to
            if (lastQueueStr.isNotEmpty()) {
                val restoredQueue = lastQueueStr.split("|||").mapNotNull { uriStr ->
                    mp3Files.find { it.uri.toString() == uriStr }
                }
                MusicState.playlist = if (restoredQueue.isNotEmpty()) restoredQueue else mp3Files
            } else {
                if (MusicState.playlist.isEmpty()) MusicState.playlist = mp3Files
            }

            // Restore the current song and duration
            if (lastUriStr != null && MusicState.currentSong.value == null) {
                val lastSong = mp3Files.find { it.uri.toString() == lastUriStr }
                if (lastSong != null) {
                    MusicState.currentSong.value = lastSong
                    MusicState.progress.value = lastProgress

                    try {
                        val retriever = MediaMetadataRetriever()
                        retriever.setDataSource(context, lastSong.uri)
                        val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        MusicState.duration.value = durStr?.toIntOrNull() ?: 0
                        retriever.release()
                    } catch (e: Exception) {
                        Log.e("MusicApp", "Failed to get duration", e)
                    }
                }
            }
        }
    }

    fun playSong(context: Context, song: Song, queue: List<Song>) {
        MusicState.currentSong.value = song
        MusicState.progress.value = 0
        MusicState.playlist = queue
        sendCommand(context, MusicService.ACTION_PLAY)
    }

    fun togglePlayPause(context: Context) { sendCommand(context, MusicService.ACTION_TOGGLE) }
    fun playNext(context: Context) { sendCommand(context, MusicService.ACTION_NEXT) }
    fun playPrevious(context: Context) { sendCommand(context, MusicService.ACTION_PREV) }

    fun seekTo(context: Context, position: Int) {
        val intent = Intent(context, MusicService::class.java).apply {
            action = MusicService.ACTION_SEEK
            putExtra(MusicService.EXTRA_SEEK_POS, position)
        }
        context.startService(intent)
        MusicState.progress.value = position
    }

    fun toggleShuffle() { MusicState.isShuffle.value = !MusicState.isShuffle.value }

    fun toggleRepeat() {
        MusicState.repeatMode.value = when (MusicState.repeatMode.value) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
    }

    fun formatTime(ms: Int): String {
        val totalSeconds = ms / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format("%02d:%02d", minutes, seconds)
    }

    private fun sendCommand(context: Context, action: String) {
        val intent = Intent(context, MusicService::class.java).apply { this.action = action }
        context.startService(intent)
    }
}