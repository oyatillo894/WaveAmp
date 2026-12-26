package com.waveamp.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver

/**
 * Foreground media service: keeps playback alive with the screen off and exposes
 * a media notification + MediaSession (lockscreen, headset and Bluetooth buttons).
 * Playback itself lives in [PlayerEngine]; this service mirrors its state.
 */
class PlaybackService : LifecycleService() {

    companion object {
        const val CHANNEL_ID = "waveamp_playback"
        const val NOTIF_ID = 1001
        const val ACTION_UPDATE = "com.waveamp.UPDATE"
        const val ACTION_PLAY_PAUSE = "com.waveamp.PLAY_PAUSE"
        const val ACTION_NEXT = "com.waveamp.NEXT"
        const val ACTION_PREV = "com.waveamp.PREV"
    }

    private var session: MediaSessionCompat? = null
    private var noisyReceiver: BroadcastReceiver? = null
    private val engine: PlayerEngine get() = Player.get(this)

    override fun onCreate() {
        super.onCreate()
        createChannel()

        val s = MediaSessionCompat(this, "WaveAmp")
        session = s
        s.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() { if (!engine.isPlaying) engine.resume() }
            override fun onPause() { if (engine.isPlaying) engine.pause() }
            override fun onSkipToNext() { engine.next() }
            override fun onSkipToPrevious() { engine.previous() }
            override fun onStop() { if (engine.isPlaying) engine.pause() }
            override fun onSeekTo(pos: Long) { engine.seekTo(pos); updateNotification() }
        })
        s.setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS)
        try {
            s.setMediaButtonReceiver(
                MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_PLAY_PAUSE)
            )
        } catch (e: Exception) { /* manifest receiver missing — notification buttons still work */ }
        s.isActive = true

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && engine.isPlaying) {
                    engine.pause()
                }
            }
        }
        noisyReceiver = receiver
        try {
            ContextCompat.registerReceiver(
                this, receiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (e: Exception) { }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val s = session
        if (s != null && intent != null) {
            try { MediaButtonReceiver.handleIntent(s, intent) } catch (e: Exception) { }
        }

        when (intent?.action) {
            ACTION_PLAY_PAUSE -> engine.togglePlayPause()
            ACTION_NEXT -> engine.next()
            ACTION_PREV -> engine.previous()
        }

        // The service only runs once something is loaded; otherwise bow out quietly.
        if (engine.current == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        updateNotification()
        return START_STICKY
    }

    private fun updateNotification() {
        val e = engine
        val t = e.current ?: run { stopSelf(); return }
        val playing = e.isPlaying

        session?.let { s ->
            s.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, t.title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, t.artist)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, t.album)
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, t.durationMs)
                    .build()
            )
            s.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(
                        PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SEEK_TO
                    )
                    .setState(
                        if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                        e.currentPosition(), if (playing) 1f else 0f
                    )
                    .build()
            )
        }

        val notif = buildNotification(t, playing)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(this, NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                ServiceCompat.startForeground(this, NOTIF_ID, notif, 0)
            }
        } catch (e: Exception) { /* notification permission missing on Android 13+ */ }
    }

    private fun actionIntent(action: String, code: Int): PendingIntent {
        val i = Intent(this, PlaybackService::class.java).setAction(action)
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildNotification(track: Track, playing: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val playPauseIcon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_note)
            .setContentIntent(openIntent)
            .setContentTitle(track.title)
            .setContentText("${track.artist} • ${track.album}")
            .setSubText("WaveAmp")
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Previous", actionIntent(ACTION_PREV, 1))
            .addAction(playPauseIcon, if (playing) "Pause" else "Play", actionIntent(ACTION_PLAY_PAUSE, 2))
            .addAction(android.R.drawable.ic_media_next, "Next", actionIntent(ACTION_NEXT, 3))
            .setStyle(MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onDestroy() {
        noisyReceiver?.let { try { unregisterReceiver(it) } catch (e: Exception) { } }
        noisyReceiver = null
        session?.release()
        session = null
        super.onDestroy()
    }
}
