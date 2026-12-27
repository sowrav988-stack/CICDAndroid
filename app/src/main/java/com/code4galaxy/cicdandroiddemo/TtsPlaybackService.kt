package com.code4galaxy.cicdandroiddemo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class TtsPlaybackService : Service(), TextToSpeech.OnInitListener {

    inner class LocalBinder : Binder() {
        fun getService(): TtsPlaybackService = this@TtsPlaybackService
    }

    private val binder = LocalBinder()
    private val channelId = "inkvoice_media_channel"
    private val notifId = 1001

    private lateinit var tts: TextToSpeech
    private lateinit var mediaSession: MediaSessionCompat
    private var wakeLock: PowerManager.WakeLock? = null

    private var ttsReady = false
    private var pendingPlay = false
    private var speechRate = 1.0f

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        mediaSession = MediaSessionCompat(this, "InkVoiceSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    startPlayback(speechRate)
                }

                override fun onPause() {
                    pausePlayback()
                }

                override fun onSkipToNext() {
                    stepParagraph(1)
                }

                override fun onSkipToPrevious() {
                    stepParagraph(-1)
                }
            })
            isActive = true
        }

        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            applyPreferredVoice()
            tts.setSpeechRate(speechRate)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    if (PlaybackState.isPlaying.value) {
                        stepParagraph(1)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {}
            })
            ttsReady = true
            if (pendingPlay) {
                pendingPlay = false
                speakCurrent()
            }
        }
    }

    private fun applyPreferredVoice() {
        val targetName = "en-us-x-iol-local"
        val voices = runCatching { tts.voices }.getOrNull().orEmpty()
        val matched = voices.firstOrNull { it.name.equals(targetName, ignoreCase = true) }
        if (matched != null) {
            tts.voice = matched
            PlaybackState.voiceStatus.value = matched.name
        } else {
            tts.language = Locale.forLanguageTag("en-US")
            PlaybackState.voiceStatus.value = tts.voice?.name ?: "en-US (fallback)"
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        speechRate = intent?.getFloatExtra("speech_rate", speechRate) ?: speechRate
        when (intent?.action) {
            "PLAY" -> startPlayback(speechRate)
            "PAUSE" -> pausePlayback()
            "PREV" -> stepParagraph(-1)
            "NEXT" -> stepParagraph(1)
            "SET_RATE" -> {
                if (::tts.isInitialized) {
                    applyPreferredVoice()
                    tts.setSpeechRate(speechRate)
                }
                if (PlaybackState.isPlaying.value) speakCurrent()
            }
        }
        return START_STICKY
    }

    private fun startPlayback(rate: Float) {
        speechRate = rate
        PlaybackState.isPlaying.value = true
        mediaSession.isActive = true
        acquireWakeLock()
        startForeground(notifId, buildNotification())

        if (!ttsReady) {
            pendingPlay = true
            return
        }
        applyPreferredVoice()
        tts.setSpeechRate(speechRate)
        speakCurrent()
    }

    private fun pausePlayback() {
        PlaybackState.isPlaying.value = false
        mediaSession.isActive = true
        if (::tts.isInitialized) tts.stop()
        releaseWakeLock()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, buildNotification())
    }

    private fun stepParagraph(delta: Int) {
        val chs = PlaybackState.chapters.value
        if (chs.isEmpty()) return
        var c = PlaybackState.chapterIndex.value.coerceIn(0, chs.lastIndex)
        var p = PlaybackState.paragraphIndex.value + delta

        while (delta > 0 && p >= chs[c].paragraphs.size) {
            if (c < chs.lastIndex) {
                c++
                p = 0
            } else {
                p = chs[c].paragraphs.lastIndex
                break
            }
        }
        while (delta < 0 && p < 0) {
            if (c > 0) {
                c--
                p = chs[c].paragraphs.lastIndex
            } else {
                p = 0
                break
            }
        }

        PlaybackState.chapterIndex.value = c
        PlaybackState.paragraphIndex.value = p
        if (PlaybackState.isPlaying.value) {
            speakCurrent()
        } else {
            updateMediaMetadata(chs[c].title)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(notifId, buildNotification())
        }
    }

    private fun speakCurrent() {
        val chs = PlaybackState.chapters.value
        if (chs.isEmpty()) return
        val cIdx = PlaybackState.chapterIndex.value.coerceIn(0, chs.lastIndex)
        val chapter = chs[cIdx]
        if (chapter.paragraphs.isEmpty()) return
        val pIdx = PlaybackState.paragraphIndex.value.coerceIn(0, chapter.paragraphs.lastIndex)

        if (tts.voice?.name?.equals("en-us-x-iol-local", ignoreCase = true) != true) {
            applyPreferredVoice()
        }

        updateMediaMetadata(chapter.title)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, buildNotification())

        tts.speak(chapter.paragraphs[pIdx], TextToSpeech.QUEUE_FLUSH, null, "para_${cIdx}_$pIdx")
    }

    private fun updateMediaMetadata(title: String) {
        val drawable = ContextCompat.getDrawable(this, R.drawable.ic_inkvoice_fg) ?: return
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#0B3C49"))
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)

        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "InkVoice")
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bmp)
            .build()
        mediaSession.setMetadata(metadata)
    }

    private fun buildNotification(): Notification {
        val chs = PlaybackState.chapters.value
        val cIdx = PlaybackState.chapterIndex.value.coerceIn(0, (chs.lastIndex).coerceAtLeast(0))
        val title = chs.getOrNull(cIdx)?.title ?: "InkVoice"

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val prevIntent = actionPendingIntent(1, "PREV")
        val toggleIntent = actionPendingIntent(2, if (PlaybackState.isPlaying.value) "PAUSE" else "PLAY")
        val nextIntent = actionPendingIntent(3, "NEXT")

        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_stat_inkvoice)
            .setContentTitle(title)
            .setContentText("InkVoice")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Previous", prevIntent)
            .addAction(
                if (PlaybackState.isPlaying.value) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (PlaybackState.isPlaying.value) "Pause" else "Play",
                toggleIntent
            )
            .addAction(android.R.drawable.ic_media_next, "Next", nextIntent)
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun actionPendingIntent(reqCode: Int, action: String): PendingIntent {
        val intent = Intent(this, TtsPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "InkVoice:TtsWakeLock")
        }
        if (wakeLock?.isHeld != true) wakeLock?.acquire(60 * 60 * 1000L)
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "InkVoice Audiobook",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        releaseWakeLock()
        mediaSession.isActive = false
        mediaSession.release()
        if (::tts.isInitialized) tts.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
