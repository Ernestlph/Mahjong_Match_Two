package com.ernestlph.mahjong

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.os.Process
import android.os.SystemClock

/**
 * SoundPool wrapper. 48 kHz mono PCM files match the device mixer, so streams take the fast
 * mixer path with no resampling. Sounds are primed silently once loaded so the first real
 * play has no decode or warm-up delay.
 *
 * On ColorOS a SoundPool.play() binder round-trip can take tens of milliseconds, so every
 * call is handed to a dedicated audio-priority thread through pooled Messages: the UI and
 * render paths never block and never allocate.
 */
class Sfx {
    private val thread = HandlerThread("sfx", Process.THREAD_PRIORITY_URGENT_AUDIO).apply { start() }
    private val ids = IntArray(N)
    private val loaded = BooleanArray(N)
    private lateinit var pool: SoundPool

    @Volatile var enabled = true

    private var streak = 0
    private var lastMatch = 0L
    private var pickVariant = 0

    private val handler = Handler(thread.looper) { m -> onMessage(m); true }

    fun load(context: Context) {
        val app = context.applicationContext
        handler.post {
            pool = SoundPool.Builder()
                .setMaxStreams(8)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
            pool.setOnLoadCompleteListener { p, id, status ->
                if (status == 0) {
                    val k = ids.indexOf(id)
                    if (k >= 0) loaded[k] = true
                    p.play(id, 0f, 0f, 0, 0, 1f) // silent prime
                }
            }
            for (k in 0 until N) ids[k] = pool.load(app, RES[k], 1)
        }
    }

    private fun onMessage(m: Message) {
        when (m.what) {
            MSG_PLAY -> {
                val k = m.arg1
                if (!enabled || !loaded[k]) return
                val rate = if (k == MATCH) PENTATONIC[m.arg2] else 1f
                pool.play(ids[k], VOLUME[k], VOLUME[k], if (k == MATCH || k == WIN || k == UNDO || k == TRAY_FULL) 2 else 1, 0, rate)
            }
            MSG_PAUSE -> if (::pool.isInitialized) pool.autoPause()
            MSG_RESUME -> if (::pool.isInitialized) pool.autoResume()
        }
    }

    private fun send(k: Int, arg2: Int = 0) {
        if (enabled) handler.obtainMessage(MSG_PLAY, k, arg2).sendToTarget()
    }

    fun pickup() {
        pickVariant = (pickVariant + 1 + (SystemClock.uptimeMillis() % 2).toInt()) % 3
        send(PICKUP_0 + pickVariant)
    }

    fun land() = send(LAND)
    fun blocked() = send(BLOCKED)
    fun shuffle() = send(SHUFFLE)
    fun undo() = send(UNDO)
    fun hint() = send(HINT)
    fun win() = send(WIN)
    fun flip() = send(FLIP)
    fun trayFull() = send(TRAY_FULL)

    /**
     * The smash clack + celebratory chord, played at the moment the pair collides; consecutive
     * matches within 3.5 s climb a pentatonic scale.
     */
    fun match(): Int {
        val now = SystemClock.uptimeMillis()
        streak = if (now - lastMatch < 3_500) minOf(streak + 1, PENTATONIC.size - 1) else 0
        lastMatch = now
        send(MATCH, streak)
        return streak
    }

    fun pauseAll() { handler.sendEmptyMessage(MSG_PAUSE) }
    fun resumeAll() { handler.sendEmptyMessage(MSG_RESUME) }

    fun release() {
        handler.post { if (::pool.isInitialized) pool.release() }
        thread.quitSafely()
    }

    private companion object {
        const val MSG_PLAY = 1
        const val MSG_PAUSE = 2
        const val MSG_RESUME = 3
        const val PICKUP_0 = 0
        const val LAND = 3
        const val MATCH = 4
        const val BLOCKED = 5
        const val SHUFFLE = 6
        const val UNDO = 7
        const val HINT = 8
        const val WIN = 9
        const val FLIP = 10
        const val TRAY_FULL = 11
        const val N = 12
        val RES = intArrayOf(
            R.raw.sfx_pickup_0, R.raw.sfx_pickup_1, R.raw.sfx_pickup_2, R.raw.sfx_land, R.raw.sfx_match,
            R.raw.sfx_blocked, R.raw.sfx_shuffle, R.raw.sfx_undo, R.raw.sfx_hint, R.raw.sfx_win,
            R.raw.sfx_flip, R.raw.sfx_tray_full,
        )
        // Loud and clear on a phone speaker: key feedback at 0.9–1.0, the tray knock at 0.85.
        val VOLUME = floatArrayOf(1f, 1f, 1f, 0.85f, 1f, 0.92f, 0.95f, 1f, 0.9f, 1f, 0.95f, 0.9f)
        val PENTATONIC = floatArrayOf(1f, 9f / 8f, 5f / 4f, 3f / 2f, 5f / 3f, 2f)
    }
}
