package com.tplayer.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder

/**
 * Keeps playback alive while the app is in the background or the screen is locked:
 * a foreground service with a media notification and lock-screen / headset controls.
 */
class PlaybackService : Service() {
    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_TOGGLE = "com.tplayer.app.TOGGLE"
        private const val ACTION_NEXT = "com.tplayer.app.NEXT"
        private const val ACTION_PREVIOUS = "com.tplayer.app.PREVIOUS"
        private const val ACTION_STOP = "com.tplayer.app.STOP"

        private var running = false

        fun start(context: Context) {
            if (running) return
            runCatching { context.startForegroundService(Intent(context, PlaybackService::class.java)) }
        }

        fun stop(context: Context) {
            if (running) context.stopService(Intent(context, PlaybackService::class.java))
        }
    }

    private lateinit var session: MediaSession

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
        )
        session = MediaSession(this, "TPlayer").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = Player.resume()
                override fun onPause() = Player.pause()
                override fun onSkipToNext() { if (Player.hasNext) Player.next() }
                override fun onSkipToPrevious() { if (Player.hasPrevious) Player.previous() }
                override fun onSeekTo(pos: Long) = Player.seekTo(pos / 1000.0)
                override fun onStop() = Player.stop()
            })
            isActive = true
        }
        Player.onChange = ::refresh
        startInForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> Player.togglePause()
            ACTION_NEXT -> if (Player.hasNext) Player.next()
            ACTION_PREVIOUS -> if (Player.hasPrevious) Player.previous()
            ACTION_STOP -> Player.stop()
        }
        if (!Player.active) stopSelf() else refresh()
        return START_NOT_STICKY
    }

    /** Swiping the app away from the recent apps list ends playback. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Player.stop()
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        Player.onChange = null
        session.release()
        super.onDestroy()
    }

    private fun startInForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /** The lock screen shows the performer on its own line, so the title goes without it. */
    private fun plainTitle(): String {
        val prefix = "${Player.artist} — "
        val title = if (Player.artist.isNotEmpty() && Player.title.startsWith(prefix)) Player.title.removePrefix(prefix) else Player.title
        return title.ifEmpty { getString(R.string.app_name) }
    }

    private fun refresh() {
        if (!Player.active) {
            stopSelf()
            return
        }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, plainTitle())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, Player.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, (Player.duration * 1000).toLong())
                // Cover art or a video frame: this is what the lock screen shows.
                .apply { Player.artwork?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
                .build()
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
                )
                .setState(
                    if (Player.paused) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING,
                    (Player.position * 1000).toLong(),
                    if (Player.paused) 0f else Player.speed.toFloat(),
                )
                .build()
        )
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun action(icon: Int, title: Int, action: String): Notification.Action {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        val pending = PendingIntent.getService(this, action.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, icon), getString(title), pending).build()
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val playing = !Player.paused && !Player.ended
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(plainTitle())
            .setContentText(Player.artist.ifEmpty { null })
            .setLargeIcon(Player.artwork)
            .setContentIntent(open)
            .setOngoing(playing)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(R.drawable.ic_prev, R.string.prev, ACTION_PREVIOUS))
            .addAction(
                action(
                    if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                    if (playing) R.string.pause else R.string.play,
                    ACTION_TOGGLE,
                )
            )
            .addAction(action(R.drawable.ic_next, R.string.next, ACTION_NEXT))
            .addAction(action(R.drawable.ic_close, R.string.close, ACTION_STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }
}
