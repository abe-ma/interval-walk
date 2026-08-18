package com.masaki.intervalwalk

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Owns the interval-walk timer. Runs as a foreground service so it keeps ticking,
 * playing cues, and updating the notification while the screen is off or the app is
 * backgrounded (the phone is presumably in a pocket while walking).
 */
class IntervalWalkForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var soundPool: SoundPool? = null
    private var soundIdFast = 0
    private var soundIdNormal = 0
    private var soundIdFinish = 0
    private val loadedSoundIds = mutableSetOf<Int>()
    private var loopJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var startElapsedRealtime = 0L
    private var normalMillis = DEFAULT_MINUTES * 60_000L
    private var fastMillis = DEFAULT_MINUTES * 60_000L
    private var totalMillis: Long? = null
    private var lastPhaseIndex = -1L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        setupSoundPool()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTimer()
        } else {
            val normalMin = intent?.getIntExtra(EXTRA_NORMAL_MINUTES, DEFAULT_MINUTES) ?: DEFAULT_MINUTES
            val fastMin = intent?.getIntExtra(EXTRA_FAST_MINUTES, DEFAULT_MINUTES) ?: DEFAULT_MINUTES
            val totalMin = intent?.getIntExtra(EXTRA_TOTAL_MINUTES, NO_TOTAL_LIMIT) ?: NO_TOTAL_LIMIT
            startTimer(normalMin, fastMin, totalMin.takeIf { it != NO_TOTAL_LIMIT })
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseResources()
        soundPool?.release()
        soundPool = null
        super.onDestroy()
    }

    private fun startTimer(normalMinutes: Int, fastMinutes: Int, totalMinutes: Int?) {
        normalMillis = normalMinutes.coerceAtLeast(1) * 60_000L
        fastMillis = fastMinutes.coerceAtLeast(1) * 60_000L
        totalMillis = totalMinutes?.let { it.coerceAtLeast(1) * 60_000L }
        startElapsedRealtime = SystemClock.elapsedRealtime()
        lastPhaseIndex = -1L

        startForeground(NOTIFICATION_ID, buildNotification(WalkPhase.NORMAL, normalMillis))
        acquireWakeLock()

        loopJob?.cancel()
        loopJob = serviceScope.launch {
            while (isActive) {
                val elapsed = SystemClock.elapsedRealtime() - startElapsedRealtime
                val total = totalMillis
                if (total != null && elapsed >= total) {
                    finishWorkout()
                    return@launch
                }

                val state = PhaseCalculator.computeState(elapsed, normalMillis, fastMillis)
                val idx = PhaseCalculator.phaseIndex(elapsed, normalMillis, fastMillis)

                if (idx != lastPhaseIndex) {
                    // Skip the cue on the very first tick (idx == -1 -> 0): the workout
                    // is only just starting, nothing to switch away from yet.
                    if (lastPhaseIndex != -1L) {
                        playCue(state.phase)
                    }
                    lastPhaseIndex = idx
                    updateNotification(state.phase, state.remainingMillisInPhase)
                }

                IntervalWalkState.update(
                    RunningState(state.phase, state.remainingMillisInPhase, elapsed, total)
                )
                delay(TICK_MILLIS)
            }
        }
    }

    private fun stopTimer() {
        releaseResources()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Called when the configured total workout time elapses on its own (not a manual stop). */
    private fun finishWorkout() {
        releaseResources()
        playSound(soundIdFinish)
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildFinishedNotification())
        stopForeground(STOP_FOREGROUND_DETACH) // keep the "workout complete" notification visible
        stopSelf()
    }

    private fun releaseResources() {
        loopJob?.cancel()
        loopJob = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        IntervalWalkState.update(null)
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IntervalWalk:timer").apply {
            setReferenceCounted(false)
            acquire(MAX_WAKE_LOCK_MILLIS)
        }
    }

    private fun setupSoundPool() {
        // USAGE_MEDIA ties playback to the media volume stream, which is virtually always
        // audible. USAGE_ASSISTANCE_SONIFICATION was tried first but several OEMs mute that
        // stream whenever the user has "system sounds" turned off, which silently killed cues.
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val pool = SoundPool.Builder()
            .setMaxStreams(2)
            .setAudioAttributes(attrs)
            .build()
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) loadedSoundIds.add(sampleId)
        }
        soundPool = pool
        soundIdFast = pool.load(this, R.raw.beep_fast, 1)
        soundIdNormal = pool.load(this, R.raw.beep_normal, 1)
        soundIdFinish = pool.load(this, R.raw.beep_finish, 1)
    }

    private fun playCue(phase: WalkPhase) {
        playSound(if (phase == WalkPhase.FAST) soundIdFast else soundIdNormal)
    }

    private fun playSound(id: Int) {
        // Guard against the rare race where a cue fires before SoundPool finishes the async
        // decode (e.g. an extremely short first interval right after the service starts).
        if (id in loadedSoundIds) {
            soundPool?.play(id, 1f, 1f, 1, 0, 1f)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "インターバル速歩", NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "現在のフェーズと残り時間を表示します"
            setSound(null, null)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun updateNotification(phase: WalkPhase, remainingMillis: Long) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(phase, remainingMillis))
    }

    private fun buildNotification(phase: WalkPhase, remainingMillis: Long): Notification {
        val phaseLabel = if (phase == WalkPhase.FAST) "早歩き" else "普通歩き"
        val remainingText = formatMillis(remainingMillis)

        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, IntervalWalkForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("$phaseLabel  残り $remainingText")
            .setContentText("タップでアプリを開く")
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .addAction(0, "停止", stopIntent)
            .build()
    }

    private fun buildFinishedNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ワークアウト完了")
            .setContentText("お疲れ様でした")
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "com.masaki.intervalwalk.action.START"
        const val ACTION_STOP = "com.masaki.intervalwalk.action.STOP"
        const val EXTRA_NORMAL_MINUTES = "extra_normal_minutes"
        const val EXTRA_FAST_MINUTES = "extra_fast_minutes"
        const val EXTRA_TOTAL_MINUTES = "extra_total_minutes"
        const val NO_TOTAL_LIMIT = -1

        private const val CHANNEL_ID = "interval_walk_channel"
        private const val NOTIFICATION_ID = 1
        private const val DEFAULT_MINUTES = 3
        private const val TICK_MILLIS = 300L
        private const val MAX_WAKE_LOCK_MILLIS = 12 * 60 * 60 * 1000L // 12h safety cap

        fun formatMillis(millis: Long): String {
            val totalSeconds = (millis + 999) / 1000 // round up so it doesn't show 0:00 too early
            val m = totalSeconds / 60
            val s = totalSeconds % 60
            return "%d:%02d".format(m, s)
        }
    }
}
