package com.wellmusic.app.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState as PlatformPlaybackState
import android.os.Build
import android.os.IBinder
import com.wellmusic.app.MainActivity

class MusicService : Service() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        mediaSession = MediaSession(this, "WellMusicSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = WellAudioController.getInstance(applicationContext).togglePlayPause()
                override fun onPause() = WellAudioController.getInstance(applicationContext).pause()
                override fun onSkipToNext() = WellAudioController.getInstance(applicationContext).next()
                override fun onSkipToPrevious() = WellAudioController.getInstance(applicationContext).previous()
                override fun onSeekTo(pos: Long) = WellAudioController.getInstance(applicationContext).seekTo(pos)
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = WellAudioController.getInstance(applicationContext)
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> controller.togglePlayPause()
            ACTION_NEXT -> controller.next()
            ACTION_PREV -> controller.previous()
            ACTION_STOP -> {
                controller.pause()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        updateNotification(controller.state.value)
        return START_NOT_STICKY
    }

    private fun updateNotification(state: PlaybackState) {
        val track = state.currentTrack ?: return
        val session = mediaSession ?: return

        val pbState = PlatformPlaybackState.Builder()
            .setActions(
                PlatformPlaybackState.ACTION_PLAY or
                    PlatformPlaybackState.ACTION_PAUSE or
                    PlatformPlaybackState.ACTION_PLAY_PAUSE or
                    PlatformPlaybackState.ACTION_SKIP_TO_NEXT or
                    PlatformPlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlatformPlaybackState.ACTION_SEEK_TO,
            )
            .setState(
                if (state.isPlaying) PlatformPlaybackState.STATE_PLAYING else PlatformPlaybackState.STATE_PAUSED,
                state.positionMs,
                state.effectParams.effectiveTempo,
            )
            .build()
        session.setPlaybackState(pbState)

        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs)
                .build(),
        )

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val prevIntent = servicePendingIntent(ACTION_PREV, 1)
        val playPauseIntent = servicePendingIntent(ACTION_PLAY_PAUSE, 2)
        val nextIntent = servicePendingIntent(ACTION_NEXT, 3)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val notification = builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track.title)
            .setContentText("${track.artist} • ${track.formatBadge}")
            .setContentIntent(contentIntent)
            .setOngoing(state.isPlaying)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_previous, "Prev", prevIntent).build())
            .addAction(
                Notification.Action.Builder(
                    if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (state.isPlaying) "Pause" else "Play",
                    playPauseIntent,
                ).build(),
            )
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_next, "Next", nextIntent).build())
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MusicService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pemutar Musik",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Kontrol pemutar audio WellMusic"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "wellmusic_playback"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_PLAY_PAUSE = "com.wellmusic.app.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.wellmusic.app.ACTION_NEXT"
        const val ACTION_PREV = "com.wellmusic.app.ACTION_PREV"
        const val ACTION_STOP = "com.wellmusic.app.ACTION_STOP"

        fun startOrUpdate(context: Context) {
            val intent = Intent(context, MusicService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}
