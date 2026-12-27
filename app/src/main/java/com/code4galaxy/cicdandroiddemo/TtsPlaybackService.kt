package com.code4galaxy.cicdandroiddemo

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow

object PlaybackState {
    val chapters = MutableStateFlow<List<Chapter>>(emptyList())
    val chapterIndex = MutableStateFlow(0)
    val paragraphIndex = MutableStateFlow(0)
    val isPlaying = MutableStateFlow(false)
    val voiceStatus = MutableStateFlow("Initializing TTS...")
}

class TtsPlaybackService : Service(), TextToSpeech.OnInitListener {
    private lateinit var tts: TextToSpeech
    private var wakeLock: PowerManager.WakeLock? = null
    private val targetVoiceName = "en-us-x-iol-local"
    private val channelId = "readera_tts_channel"

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ReadEraLite::TtsWakeLock")
        // Try Samsung TTS engine first; falls back to system default if unavailable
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

            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onError(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (PlaybackState.isPlaying.value) {
                        advanceAndSpeak()
                    }
                }
            })

            if (PlaybackState.isPlaying.value) speakCurrent()
        } else {
            PlaybackState.voiceStatus.value = "TTS Init Failed"
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "PLAY" -> {
                PlaybackState.isPlaying.value = true
                wakeLock?.acquire(60 * 60 * 1000L)
                startForeground(1, buildNotification())
                speakCurrent()
            }
            "PAUSE" -> {
                PlaybackState.isPlaying.value = false
                tts.stop()
                if (wakeLock?.isHeld == true) wakeLock?.release()
                startForeground(1, buildNotification())
            }
            "STOP" -> {
                PlaybackState.isPlaying.value = false
                tts.stop()
                if (wakeLock?.isHeld == true) wakeLock?.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            "SKIP_NEXT" -> {
                advanceAndSpeak()
            }
        }
        return START_STICKY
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

        val text = paras[pIdx]
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "p_${cIdx}_$pIdx")
        startForeground(1, buildNotification())
    }

    private fun advanceAndSpeak() {
        val chs = PlaybackState.chapters.value
        var cIdx = PlaybackState.chapterIndex.value
        var pIdx = PlaybackState.paragraphIndex.value + 1

        if (cIdx in chs.indices && pIdx >= chs[cIdx].paragraphs.size) {
            cIdx++
            pIdx = 0
        }
        if (cIdx < chs.size) {
            PlaybackState.chapterIndex.value = cIdx
            PlaybackState.paragraphIndex.value = pIdx
            speakCurrent()
        } else {
            PlaybackState.isPlaying.value = false
        }
    }

    private fun buildNotification(): Notification {
        val title = PlaybackState.chapters.value.getOrNull(PlaybackState.chapterIndex.value)?.title
            ?: "Reading EPUB"
        val toggleAction = if (PlaybackState.isPlaying.value) "PAUSE" else "PLAY"
        val toggleLabel = if (PlaybackState.isPlaying.value) "Pause" else "Play"

        val toggleIntent = PendingIntent.getService(
            this, 0, Intent(this, TtsPlaybackService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, TtsPlaybackService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle(title)
            .setContentText(PlaybackState.voiceStatus.value)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .addAction(0, toggleLabel, toggleIntent)
            .addAction(0, "Stop", stopIntent)
            .setOngoing(PlaybackState.isPlaying.value)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            channelId, "Audiobook Playback", NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onDestroy() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
        tts.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
