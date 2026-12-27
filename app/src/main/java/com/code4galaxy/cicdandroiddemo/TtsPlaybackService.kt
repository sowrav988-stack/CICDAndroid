package com.code4galaxy.cicdandroiddemo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.support.v4.media.session.MediaSessionCompat
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.support.v4.media.MediaMetadataCompat
import androidx.core.content.ContextCompat

object PlaybackState {
    val chapters = MutableStateFlow<List<Chapter>>(emptyList())
    val chapterIndex = MutableStateFlow(0)
    val paragraphIndex = MutableStateFlow(0)
    val isPlaying = MutableStateFlow(false)
    val voiceStatus = MutableStateFlow("Initializing TTS...")
}

class TtsPlaybackService : Service(), TextToSpeech.OnInitListener {
    private lateinit var tts: TextToSpeech
    private lateinit var mediaSession: MediaSessionCompat
    private var wakeLock: PowerManager.WakeLock? = null
    private val targetVoiceName = "en-us-x-iol-local"
    private val channelId = "inkvoice_media_channel"
    private var speechRate = 1.0f

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        mediaSession = MediaSessionCompat(this, "InkVoiceSession").apply {
            isActive = true
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "InkVoice::TtsWakeLock")
        tts = TextToSpeech(this, this, "com.samsung.SMT")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val match = tts.voices?.firstOrNull { it.name.equals(targetVoiceName, ignoreCase = true) }
            if (match != null) {
                tts.voice = match
                PlaybackState.voiceStatus.value = "Locked: $targetVoiceName"
            } else {
                PlaybackState.voiceStatus.value = "$targetVoiceName not found (using default)"
            }
            tts.setSpeechRate(speechRate)

            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onError(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (PlaybackState.isPlaying.value) advanceParagraph()
                }
            })

            if (PlaybackState.isPlaying.value) speakCurrent()
        } else {
            PlaybackState.voiceStatus.value = "TTS Init Failed"
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        speechRate = intent?.getFloatExtra("speech_rate", speechRate) ?: speechRate
        when (intent?.action) {
            "PLAY" -> {
                PlaybackState.isPlaying.value = true
                if (::tts.isInitialized) tts.setSpeechRate(speechRate)
                if (wakeLock?.isHeld != true) wakeLock?.acquire(60 * 60 * 1000L)
                startForeground(1, buildNotification())
                if (::tts.isInitialized) speakCurrent()
            }
            "PAUSE" -> {
                PlaybackState.isPlaying.value = false
                if (::tts.isInitialized) tts.stop()
                if (wakeLock?.isHeld == true) wakeLock?.release()
                startForeground(1, buildNotification())
            }
            "SET_RATE" -> {
                if (::tts.isInitialized) {
                    tts.setSpeechRate(speechRate)
                    if (PlaybackState.isPlaying.value) speakCurrent()
                }
            }
            "NEXT_PARA" -> {
                stepParagraph(1)
            }
            "PREV_PARA" -> {
                stepParagraph(-1)
            }
            "STOP" -> {
                PlaybackState.isPlaying.value = false
                if (::tts.isInitialized) tts.stop()
                if (wakeLock?.isHeld == true) wakeLock?.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun stepParagraph(delta: Int) {
        val chs = PlaybackState.chapters.value
        if (chs.isEmpty()) return
        var c = PlaybackState.chapterIndex.value.coerceIn(0, chs.lastIndex)
        var p = PlaybackState.paragraphIndex.value + delta

        while (delta > 0 && p >= chs[c].paragraphs.size) {
            if (c < chs.lastIndex) { c++; p = 0 } else { p = chs[c].paragraphs.lastIndex; break }
        }
        while (delta < 0 && p < 0) {
            if (c > 0) { c--; p = chs[c].paragraphs.lastIndex } else { p = 0; break }
        }

        PlaybackState.chapterIndex.value = c
        PlaybackState.paragraphIndex.value = p
        if (PlaybackState.isPlaying.value) speakCurrent()
    }

    private fun advanceParagraph() {
        val chs = PlaybackState.chapters.value
        var c = PlaybackState.chapterIndex.value
        var p = PlaybackState.paragraphIndex.value + 1
        if (c in chs.indices && p >= chs[c].paragraphs.size) {
            c++
            p = 0
        }
        if (c < chs.size) {
            PlaybackState.chapterIndex.value = c
            PlaybackState.paragraphIndex.value = p
            speakCurrent()
        } else {
            PlaybackState.isPlaying.value = false
            startForeground(1, buildNotification())
        }
    }

    private fun speakCurrent() {
        val chs = PlaybackState.chapters.value
        val cIdx = PlaybackState.chapterIndex.value
        val pIdx = PlaybackState.paragraphIndex.value
        if (cIdx !in chs.indices) return
        val paras = chs[cIdx].paragraphs
        if (pIdx !in paras.indices) return

        getSharedPreferences("reader", MODE_PRIVATE).edit()
            .putInt("chapter", cIdx)
            .putInt("paragraph", pIdx)
            .apply()
        updateMediaMetadata(chs[cIdx].title)
        tts.speak(paras[pIdx], TextToSpeech.QUEUE_FLUSH, null, "p_${cIdx}_$pIdx")
        startForeground(1, buildNotification())
    }

    private fun buildNotification(): Notification {
        val title = PlaybackState.chapters.value.getOrNull(PlaybackState.chapterIndex.value)?.title
            ?: "InkVoice Audiobook"
        val playing = PlaybackState.isPlaying.value

        fun actionIntent(action: String, req: Int): PendingIntent = PendingIntent.getService(
            this, req, Intent(this, TtsPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val openAppIntent = PendingIntent.getActivity(
            this, 9, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle(title)
            .setContentText(PlaybackState.voiceStatus.value)
            .setSmallIcon(R.drawable.ic_inkvoice_fg)
            .setContentIntent(openAppIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .addAction(android.R.drawable.ic_media_previous, "Prev", actionIntent("PREV_PARA", 2))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play",
                actionIntent(if (playing) "PAUSE" else "PLAY", 3)
            )
            .addAction(android.R.drawable.ic_media_next, "Next", actionIntent("NEXT_PARA", 4))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            channelId, "InkVoice Audiobook", NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onDestroy() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
        mediaSession.release()
        if (::tts.isInitialized) tts.shutdown()
        super.onDestroy()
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

    override fun onBind(intent: Intent?): IBinder? = null
}
