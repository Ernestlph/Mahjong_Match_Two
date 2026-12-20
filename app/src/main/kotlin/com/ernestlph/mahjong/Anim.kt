package com.ernestlph.mahjong

import kotlin.math.exp
import kotlin.math.sin

/** Animation timings (ms). */
object Timing {
    const val PRESS = 33L
    const val FLIGHT = 210L
    /** a tile whose mate waits in the tray: a high arc that lands beside the mate */
    const val MATCH_FLIGHT = 200L
    /** the pair springs apart and slams together */
    const val SMASH = 110L
    /** squash rebound, then both tiles burst outward and vanish */
    const val POP = 200L
    const val RING = 340L
    const val FLASH = 150L
    const val FLIP = 220L
    const val SLIDE_TAU = 36f        // exponential slide time constant; ~140 ms to settle
    const val SHAKE = 180L
    const val PULSE = 300L
    const val HINT = 2200L
    const val RETURN = 220L
    const val APPEAR = 200L
    const val SHUFFLE = 420L
    const val SPARKLE = 520L
    const val CONFETTI = 2600L
}

fun easeOutCubic(t: Float): Float { val u = 1f - t; return 1f - u * u * u }
fun easeInOut(t: Float): Float = t * t * (3f - 2f * t)
fun easeOutQuad(t: Float): Float = 1f - (1f - t) * (1f - t)
fun clamp01(t: Float) = if (t < 0f) 0f else if (t > 1f) 1f else t
fun approach(cur: Float, target: Float, dtMs: Float, tau: Float): Float = target + (cur - target) * exp(-dtMs / tau)

/** A tile shown in (or flying to) the tray. */
class TrayTile {
    var tileId = -1
    var sprite = 0
    /** current face left (px) while settled/sliding */
    var x = 0f
    var phase = SETTLED
    var t0 = 0L
    // flight start (face left/top in px) and start scale relative to the board atlas
    var fromX = 0f
    var fromY = 0f
    var fromScale = 1f
    /** For a pending pair: the other tile. The tile that flew in to match is the "matcher". */
    var partner: TrayTile? = null
    var matcher = false
    /** the waiting mate's slot x when the pair met (the smash happens above it) */
    var popX = 0f
    /** a waiting mate that gave its slot up early because the tray needed room; it plays on in the overlay */
    var released = false

    val occupiesSlot: Boolean get() = !matcher && !released && phase != SMASH && phase != POPPING

    companion object {
        const val FLYING = 0
        const val SETTLED = 1
        const val SMASH = 2
        const val POPPING = 3
    }
}

/** A tile flying from the tray back to its board position (undo / rescue). */
class ReturnFlight {
    var active = false
    var pos = -1
    var sprite = 0
    var fromX = 0f
    var fromY = 0f
    var t0 = 0L
}

/** An expanding shockwave ring + impact flash where a pair smashes together. */
class Ring {
    var active = false
    var x = 0f
    var y = 0f
    var t0 = 0L
}

class Particle {
    var active = false
    var confetti = false
    /** sparkle shape: true = diamond, false = four-point star */
    var diamond = false
    var x = 0f
    var y = 0f
    var vx = 0f
    var vy = 0f
    var t0 = 0L
    var life = 0L
    var color = 0
    var size = 0f
    var rot = 0f
    var vrot = 0f
}

/** Timed per-position effect (blocked shake, blocker pulse, appear, hint glow). */
class PosEffect(capacity: Int) {
    val pos = IntArray(capacity) { -1 }
    val t0 = LongArray(capacity)
    var dur = 0L

    fun start(p: Int, now: Long) {
        var slot = -1
        var oldest = Long.MAX_VALUE
        for (i in pos.indices) {
            if (pos[i] == p) { slot = i; break }
            if (pos[i] < 0) { slot = i; break }
            if (t0[i] < oldest) { oldest = t0[i]; slot = i }
        }
        pos[slot] = p; t0[slot] = now
    }

    /** Progress 0..1 of the effect on [p], or -1 when none. Expires finished entries. */
    fun progress(p: Int, now: Long): Float {
        for (i in pos.indices) if (pos[i] == p) {
            val t = (now - t0[i]).toFloat() / dur
            if (t >= 1f) { pos[i] = -1; return -1f }
            return t
        }
        return -1f
    }

    fun any(now: Long): Boolean {
        var a = false
        for (i in pos.indices) if (pos[i] >= 0) { if (now - t0[i] >= dur) pos[i] = -1 else a = true }
        return a
    }

    fun clear() { pos.fill(-1) }
}

fun shakeOffset(t: Float, amp: Float): Float = amp * sin(t * 6f * Math.PI.toFloat()) * (1f - t)
