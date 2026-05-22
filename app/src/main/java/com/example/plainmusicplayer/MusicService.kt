package com.example.plainmusicplayer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.MediaStore
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import android.graphics.BitmapFactory

class MusicService : Service() {
    private var mediaPlayer: MediaPlayer? = null
    private lateinit var audioManager: AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private lateinit var mediaSession: MediaSessionCompat

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)
    private var progressJob: Job? = null

    private val CHANNEL_ID = "MusicPlayerChannel"

    companion object {
        const val ACTION_PLAY = "ACTION_PLAY"
        const val ACTION_PAUSE = "ACTION_PAUSE"
        const val ACTION_TOGGLE = "ACTION_TOGGLE"
        const val ACTION_NEXT = "ACTION_NEXT"
        const val ACTION_PREV = "ACTION_PREV"
        const val ACTION_SEEK = "ACTION_SEEK"
        const val ACTION_STOP = "ACTION_STOP"
        const val EXTRA_SEEK_POS = "EXTRA_SEEK_POS"
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                mediaPlayer?.setVolume(1.0f, 1.0f)
                if (!MusicState.isPlaying.value) playMusic()
            }
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pauseMusic()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> mediaPlayer?.setVolume(0.2f, 0.2f)
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pauseMusic()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
        setupMediaSession()
        registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    private fun setupMediaSession() {
        mediaSession = MediaSessionCompat(this, "MusicService").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { playMusic() }
                override fun onPause() { pauseMusic() }
                override fun onSkipToNext() { playNext() }
                override fun onSkipToPrevious() { playPrevious() }
                override fun onSeekTo(pos: Long) {
                    mediaPlayer?.seekTo(pos.toInt())
                    MusicState.progress.value = pos.toInt()
                }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> startNewSong()
            ACTION_PAUSE -> pauseMusic()
            ACTION_TOGGLE -> {
                if (MusicState.isPlaying.value) {
                    pauseMusic()
                } else {
                    if (mediaPlayer == null && MusicState.currentSong.value != null) {
                        startNewSong()
                    } else {
                        playMusic()
                    }
                }
            }
            ACTION_NEXT -> playNext()
            ACTION_PREV -> playPrevious()
            ACTION_SEEK -> {
                val pos = intent.getIntExtra(EXTRA_SEEK_POS, 0)
                mediaPlayer?.seekTo(pos)
                MusicState.progress.value = pos
            }
            ACTION_STOP -> stopApp()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        stopApp()
    }

    private fun getSafeBitmap(): Bitmap? {
        val original = try {
            val uri = MusicState.backgroundUri.value
            if (uri != null) {
                // Load the custom background
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, _, _ ->
                        decoder.setTargetSampleSize(2)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(contentResolver, uri)
                }
            } else {
                // Load the built-in default background
                BitmapFactory.decodeResource(resources, R.drawable.default_bg)
            }
        } catch (e: Exception) {
            // If anything fails, fallback to default
            BitmapFactory.decodeResource(resources, R.drawable.default_bg)
        } ?: return null // Return null if even the default fails to load

        // Scale it down so it doesn't crash the Notification system
        val max = 512f
        val ratio = Math.min(max / original.width, max / original.height)
        if (ratio >= 1.0f) return original

        return Bitmap.createScaledBitmap(original, (original.width * ratio).toInt(), (original.height * ratio).toInt(), true)
    }

    private fun startNewSong() {
        if (!requestAudioFocus()) return
        val song = MusicState.currentSong.value ?: return

        mediaPlayer?.release()
        mediaPlayer = MediaPlayer.create(this, song.uri).apply {
            setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            setOnCompletionListener {
                if (MusicState.repeatMode.value == RepeatMode.ONE) {
                    seekTo(0)
                    start()
                } else {
                    playNext(isAutoSkip = true)
                }
            }

            if (MusicState.progress.value > 0) {
                seekTo(MusicState.progress.value)
            }

            start()
        }

        MusicState.duration.value = mediaPlayer?.duration ?: 0
        startProgressTracker()

        updatePlaybackState(PlaybackStateCompat.STATE_PLAYING)

        val bitmap = getSafeBitmap()
        updateMetadata(song, bitmap)
        showNotification(bitmap)
    }

    private fun startProgressTracker() {
        progressJob?.cancel()
        progressJob = serviceScope.launch {
            while (isActive) {
                mediaPlayer?.let {
                    if (it.isPlaying) {
                        MusicState.progress.value = it.currentPosition
                    }
                }
                delay(500)
            }
        }
    }

    private fun playMusic() {
        if (!requestAudioFocus()) return
        mediaPlayer?.start()
        updatePlaybackState(PlaybackStateCompat.STATE_PLAYING)
        showNotification(getSafeBitmap())
    }

    private fun pauseMusic() {
        mediaPlayer?.pause()
        updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
        showNotification(getSafeBitmap())
    }

    private fun stopApp() {
        // SAVING THE EXACT QUEUE AND PROGRESS TO PREFS
        MusicState.currentSong.value?.let {
            getSharedPreferences("MusicAppPrefs", Context.MODE_PRIVATE)
                .edit()
                .putString("lastSongUri", it.uri.toString())
                .putInt("lastProgress", mediaPlayer?.currentPosition ?: MusicState.progress.value)
                .putString("lastQueue", MusicState.playlist.joinToString("|||") { song -> song.uri.toString() })
                .apply()
        }

        pauseMusic()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        MusicState.currentSong.value = null
        MusicState.progress.value = 0
        MusicState.duration.value = 0
    }

    private fun playNext(isAutoSkip: Boolean = false) {
        val list = MusicState.playlist
        val current = MusicState.currentSong.value
        if (list.isEmpty() || current == null) return

        MusicState.progress.value = 0

        if (MusicState.isShuffle.value) {
            if (list.size > 1) {
                MusicState.currentSong.value = list.filter { it != current }.random()
            } else {
                MusicState.currentSong.value = list.firstOrNull()
            }
            startNewSong()
            return
        }

        val currentIndex = list.indexOf(current)
        val nextIndex = currentIndex + 1

        if (nextIndex >= list.size) {
            if (isAutoSkip && MusicState.repeatMode.value == RepeatMode.OFF) {
                pauseMusic()
                mediaPlayer?.seekTo(0)
                MusicState.progress.value = 0
                return
            }
        }

        MusicState.currentSong.value = list[nextIndex % list.size]
        startNewSong()
    }

    private fun playPrevious() {
        val list = MusicState.playlist
        val current = MusicState.currentSong.value
        if (list.isEmpty() || current == null) return

        if ((mediaPlayer?.currentPosition ?: 0) > 3000) {
            mediaPlayer?.seekTo(0)
            MusicState.progress.value = 0
            return
        }

        MusicState.progress.value = 0

        val currentIndex = list.indexOf(current)
        val prevIndex = if (currentIndex - 1 < 0) list.size - 1 else currentIndex - 1
        MusicState.currentSong.value = list[prevIndex]
        startNewSong()
    }

    private fun updatePlaybackState(state: Int) {
        MusicState.isPlaying.value = (state == PlaybackStateCompat.STATE_PLAYING)
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO)
                .setState(state, (mediaPlayer?.currentPosition?.toLong() ?: 0L), 1.0f)
                .build()
        )
    }

    private fun updateMetadata(song: Song, bitmap: Bitmap?) {
        val metadataBuilder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song.name.removeSuffix(".mp3"))
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Plain Music Player")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, (mediaPlayer?.duration?.toLong() ?: 0L))

        bitmap?.let {
            metadataBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it)
        }

        mediaSession.setMetadata(metadataBuilder.build())
    }

    private fun showNotification(bitmap: Bitmap?) {
        val isPlaying = MusicState.isPlaying.value
        val playPauseAction = if (isPlaying) {
            NotificationCompat.Action(android.R.drawable.ic_media_pause, "Pause", buildPendingIntent(ACTION_PAUSE))
        } else {
            NotificationCompat.Action(android.R.drawable.ic_media_play, "Play", buildPendingIntent(ACTION_PLAY))
        }

        val stopAction = NotificationCompat.Action(android.R.drawable.ic_menu_close_clear_cancel, "Stop", buildPendingIntent(ACTION_STOP))

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(MusicState.currentSong.value?.name?.removeSuffix(".mp3") ?: "Unknown Song")
            .setContentText("Plain Music Player")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setLargeIcon(bitmap)
            .addAction(android.R.drawable.ic_media_previous, "Previous", buildPendingIntent(ACTION_PREV))
            .addAction(playPauseAction)
            .addAction(android.R.drawable.ic_media_next, "Next", buildPendingIntent(ACTION_NEXT))
            .addAction(stopAction)
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .setOngoing(isPlaying)
            .build()

        startForeground(1, notification)
    }

    private fun buildPendingIntent(action: String): PendingIntent {
        val intent = Intent(this, MusicService::class.java).setAction(action)
        return PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
            audioManager.requestAudioFocus(audioFocusRequest!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(audioFocusChangeListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    override fun onDestroy() {
        serviceJob.cancel()
        unregisterReceiver(noisyReceiver)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusChangeListener)
        }
        mediaSession.release()
        mediaPlayer?.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Music Playback", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}