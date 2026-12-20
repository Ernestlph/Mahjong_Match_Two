package com.ernestlph.mahjong

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

/**
 * Short taps. The target vibrator has no amplitude control and no predefined effects, so plain
 * one-shots at DEFAULT_AMPLITUDE are used. Respects the system touch-feedback setting and the
 * in-app toggle. Vibrator binder calls run on a background thread (they can stall for tens of
 * ms on ColorOS); requests are pooled Messages, so callers never allocate.
 */
class Haptics(private val context: Context) {
    private val vibrator: Vibrator =
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    private val pick = VibrationEffect.createOneShot(20L, VibrationEffect.DEFAULT_AMPLITUDE)
    private val flip = VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE)
    private val match = VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE)
    private val blocked = VibrationEffect.createOneShot(22L, VibrationEffect.DEFAULT_AMPLITUDE)
    private val undo = VibrationEffect.createWaveform(longArrayOf(0, 24, 55, 18), -1)
    private val attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
    private val thread = HandlerThread("haptics", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val hasVibrator = vibrator.hasVibrator()
    private val handler = Handler(thread.looper) { m ->
        if (enabled && systemEnabled) vibrator.vibrate(m.obj as VibrationEffect, attrs)
        true
    }

    @Volatile var enabled = true
    @Volatile private var systemEnabled = true

    fun refreshSystemSetting() {
        @Suppress("DEPRECATION")
        systemEnabled = Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
    }

    private fun go(effect: VibrationEffect) {
        if (enabled && systemEnabled && hasVibrator) handler.obtainMessage(0, effect).sendToTarget()
    }

    fun pickup() = go(pick)
    fun match() = go(match)
    fun flip() = go(flip)
    fun blocked() = go(blocked)
    fun undo() = go(undo)

    fun release() = thread.quitSafely()
}
