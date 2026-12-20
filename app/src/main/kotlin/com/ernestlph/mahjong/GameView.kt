package com.ernestlph.mahjong

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.animation.AnimationUtils
import com.ernestlph.mahjong.core.Game
import com.ernestlph.mahjong.core.GameEvent
import com.ernestlph.mahjong.core.Tiles
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The play surface: felt, tray, board, flights and particles in one hardware-accelerated View.
 *
 * - onDraw allocates nothing (preallocated paints, rects, pools; indexed loops only).
 * - Frames are requested only while something moves; a resting board draws zero frames.
 * - Taps act on ACTION_DOWN / ACTION_POINTER_DOWN and commit to [Game] synchronously; the
 *   animation layer follows the returned events.
 */
@SuppressLint("ViewConstructor")
class GameView(context: Context, private val host: Host) : View(context) {

    interface Host {
        fun atlas(facePx: Int): Atlas?
        fun onBoardTap(time: Long)
        fun onStateChanged()
        fun onTrayFull()
        fun onWin()
        fun onNoMoves()
        val sfx: Sfx
        val haptics: Haptics
    }

    private val dp = resources.displayMetrics.density
    private var game: Game? = null

    // ---- metrics (px)
    private var safeTop = 0
    private lateinit var trayAtlas: Atlas
    private var atlas: Atlas? = null
    private var boardScale = 1f
    private var faceL = FloatArray(0)
    private var faceT = FloatArray(0)
    private var faceW = 0f
    private var faceH = 0f
    private val trayRect = RectF()
    private var trayFaceTop = 0f
    private var trayInnerL = 0f
    private var slotW = 0f
    private var felt: Bitmap? = null
    var trayBitmap: Bitmap? = null
    private var trayBmpX = 0f
    private var trayBmpY = 0f
    private var halo: Bitmap? = null
    private val gold = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(0xFFFFCB51.toInt(), PorterDuff.Mode.SRC_IN)
    }
    private val turquoise = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(UNDO_COLOR, PorterDuff.Mode.SRC_IN)
    }
    val ready get() = atlas != null
    private val feltDst = RectF()
    private var boardTop = 0f
    private var boardBottom = 0f

    // ---- paints & scratch
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tmpRect = RectF()

    // ---- animation state
    private val trayPool = Array(16) { TrayTile() }
    private val vt = ArrayList<TrayTile>(16)
    private val returns = Array(8) { ReturnFlight() }
    private val particles = Array(200) { Particle() }
    private val rings = Array(6) { Ring() }
    private val shakes = PosEffect(4).apply { dur = Timing.SHAKE }
    private val flips = PosEffect(8).apply { dur = Timing.FLIP }
    /** per position: the running flip turns the tile face-down (an undone flip) instead of face-up */
    private var flipToBack = BooleanArray(0)
    /** per position: the sprite shown before the last shuffle (-1 = was empty) */
    private var shuffleFrom = IntArray(0)
    /** per position: ripple delay (fraction of the shuffle) and unit direction away from the board centre */
    private var shufDelay = FloatArray(0)
    private var shufDirX = FloatArray(0)
    private var shufDirY = FloatArray(0)
    private val pulses = PosEffect(16).apply { dur = Timing.PULSE }
    private val appears = PosEffect(8).apply { dur = Timing.APPEAR }
    private val hints = PosEffect(2).apply { dur = Timing.HINT }
    private val destinations = PosEffect(4).apply { dur = 450L }
    private var wake = LongArray(0)
    private var dealStart = -1L
    private var dipStart = -1000L
    private var warningStart = -1000L
    private var exitUntil = 0L
    private var hintTrayTile = -1
    private var hintT0 = 0L
    private var shuffleT0 = -1L
    private var hidden = BooleanArray(0)
    private var lastFrame = 0L
    private var pendingTrayFull = false
    private var pendingWin = false
    private val rnd = java.util.Random()

    private val trayFullRunnable = Runnable { if (game?.isTrayFull == true) host.onTrayFull() }
    private val winRunnable = Runnable { host.onWin() }

    // ---- input state
    var inputEnabled = true
    private var lastTapTime = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var recentlyUncovered = BooleanArray(0)
    private var freeBefore = BooleanArray(0)

    // ------------------------------------------------------------------ setup

    fun setSafeTop(px: Int) {
        if (px != safeTop) { safeTop = px; relayout() }
    }

    fun setTable(felt: Bitmap, halo: Bitmap) {
        this.felt = felt
        this.halo = halo
        invalidate()
    }

    fun showExit(show: Boolean) {
        exitUntil = if (show) AnimationUtils.currentAnimationTimeMillis() + 2000 else 0
        if (show) postInvalidateDelayed(2000)
        invalidate()
    }

    fun finishDeal() {
        if (dealStart >= 0) { dealStart = -1; invalidate() }
    }

    fun bind(g: Game, fresh: Boolean = true) {
        game = g
        settleAll()
        val n = g.tileCount
        atlas = null
        dealStart = if (fresh) 0L else -1L
        wake = LongArray(n)
        hidden = BooleanArray(n)
        recentlyUncovered = BooleanArray(n)
        freeBefore = BooleanArray(n)
        flipToBack = BooleanArray(n)
        shuffleFrom = IntArray(n) { -1 }
        hints.clear(); pulses.clear(); shakes.clear(); appears.clear(); flips.clear()
        for (r in rings) r.active = false
        hintTrayTile = -1
        pendingWin = false; pendingTrayFull = false
        for (p in particles) p.active = false
        relayout()
        if (g.isTrayFull) { pendingTrayFull = true }
        kick()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = relayout()

    fun relayout() {
        val g = game ?: return
        if (width == 0 || height == 0) return
        atlas = null
        trayAtlas = host.atlas(Atlas.TRAY_SIZE) ?: return
        // ---- tray
        val frame = (6 * dp).roundToInt()
        val pad = 3
        slotW = trayAtlas.faceW.toFloat()
        val innerW = 8 * trayAtlas.faceW + trayAtlas.depth + 2 * pad
        val trayW = innerW + 2 * frame
        val trayH = (68 * dp).roundToInt()
        val trayLeft = ((width - trayW) / 2).toFloat()
        val trayTopPx = (safeTop + 44 * dp).roundToInt().toFloat()
        trayRect.set(trayLeft, trayTopPx, trayLeft + trayW, trayTopPx + trayH)
        trayInnerL = trayLeft + frame + pad
        val wellH = trayH - 2 * frame
        trayFaceTop = (trayTopPx + frame + ((wellH - trayAtlas.faceH - trayAtlas.depth) / 2f)).roundToInt().toFloat()

        // ---- board: largest atlas that fits the free area
        boardTop = trayRect.bottom + 8 * dp
        boardBottom = height - 104 * dp - 4 * dp
        val availH = boardBottom - boardTop
        val geo = g.geo
        val (size, scale) = pickBoardSize(geo, width, height, safeTop, dp)
        val chosen = host.atlas(size) ?: return
        atlas = chosen
        boardScale = scale
        faceW = chosen.faceW * scale
        faceH = chosen.faceH * scale
        val zs = (chosen.faceW * ZSHIFT).roundToInt() * scale
        val n = geo.size
        faceL = FloatArray(n)
        faceT = FloatArray(n)
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (p in 0 until n) {
            val x = (geo.x[p] * chosen.faceW / 4f).roundToInt() * scale - geo.z[p] * zs
            val y = (geo.y[p] * chosen.faceH / 4f).roundToInt() * scale - geo.z[p] * zs
            faceL[p] = x; faceT[p] = y
            minX = min(minX, x); maxX = max(maxX, x + faceW + chosen.depth * scale)
            minY = min(minY, y); maxY = max(maxY, y + faceH + chosen.depth * scale)
        }
        val ox = ((width - (maxX - minX)) / 2f - minX).roundToInt()
        val oy = (boardTop + (availH - (maxY - minY)) / 2f - minY).roundToInt()
        for (p in 0 until n) { faceL[p] += ox; faceT[p] += oy }
        // shuffle ripple: delay grows with distance from the board centre
        val bcx = ox + (minX + maxX) / 2f
        val bcy = oy + (minY + maxY) / 2f
        shufDelay = FloatArray(n); shufDirX = FloatArray(n); shufDirY = FloatArray(n)
        var maxD = 1f
        for (p in 0 until n) {
            val dx = faceL[p] + faceW / 2f - bcx
            val dy = faceT[p] + faceH / 2f - bcy
            val d = sqrt(dx * dx + dy * dy)
            shufDelay[p] = d
            if (d > maxD) maxD = d
            shufDirX[p] = if (d > 0.5f) dx / d else 0f
            shufDirY[p] = if (d > 0.5f) dy / d else -1f
        }
        for (p in 0 until n) shufDelay[p] = SHUFFLE_SPREAD * shufDelay[p] / maxD
        trayBmpX = trayRect.left - frame
        trayBmpY = trayRect.top - frame
        rebuildTray()
        invalidate()
    }

    private fun drawBackground(c: Canvas) {
        val f = felt
        if (f == null) c.drawColor(0xFF13523D.toInt()) else {
            feltDst.set(0f, 0f, width.toFloat(), height.toFloat())
            c.drawBitmap(f, null, feltDst, bmpPaint)
        }
    }

    private fun drawTray(c: Canvas, count: Int, now: Long): Boolean {
        trayBitmap?.let { c.drawBitmap(it, trayBmpX, trayBmpY, null) }
        if (count != 6 && count != 7) return false
        val t = clamp01((now - warningStart) / 400f)
        val pulse = if (count == 7) sin(t * PI) else 0f
        for (i in count until 8) {
            val x = slotX(i)
            tmpRect.set(x + 2 * dp, trayRect.top + 8 * dp, x + slotW - 2 * dp, trayRect.bottom - 8 * dp)
            fxPaint.color = 0xFFFFAD27.toInt()
            fxPaint.alpha = (if (count == 6) 42 else 62 + (pulse * 100).toInt())
            c.drawRoundRect(tmpRect, 5 * dp, 5 * dp, fxPaint)
            glowPaint.color = if (count == 7) 0xFFFFCE56.toInt() else 0x88FFB032.toInt()
            glowPaint.strokeWidth = (if (count == 7) 2f + pulse else 1f) * dp
            c.drawRoundRect(tmpRect, 5 * dp, 5 * dp, glowPaint)
        }
        return count == 7 && t < 1f
    }

    /** Bake the tray alongside its atlas, entirely off the main thread. */
    fun buildTray(atlas: Atlas): Bitmap {
        val frame = (6 * dp).roundToInt()
        val slotW = atlas.faceW.toFloat()
        val trayInnerL = frame * 2 + 3f
        val w = 8 * atlas.faceW + atlas.depth + 6 + 4 * frame
        val h = (68 * dp).roundToInt() + 2 * frame
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val f = frame.toFloat()
        val r = RectF(f, f, w - f, h - f)
        val tmpRect = RectF()
        val rad = 12 * dp
        // drop shadow
        p.color = 0x55000000
        tmpRect.set(r); tmpRect.offset(0f, 3 * dp)
        c.drawRoundRect(tmpRect, rad, rad, p)
        // walnut frame (opaque paint colour: the shader inherits the paint's alpha)
        p.color = Color.BLACK
        p.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            intArrayOf(0xFFD8995A.toInt(), 0xFFC48342.toInt(), 0xFF9A5D2B.toInt(), 0xFF7A4520.toInt()),
            floatArrayOf(0f, 0.18f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, rad, rad, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.2f * dp
        p.color = 0xFF4A2410.toInt()
        c.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.FILL
        // recessed mahogany well
        tmpRect.set(r.left + frame, r.top + frame, r.right - frame, r.bottom - frame)
        p.color = 0xFF3A140B.toInt()
        c.drawRoundRect(tmpRect, rad * 0.6f, rad * 0.6f, p)
        p.shader = LinearGradient(0f, tmpRect.top, 0f, tmpRect.top + 10 * dp,
            0xCC1A0603.toInt(), 0x003A140B, Shader.TileMode.CLAMP)
        c.drawRoundRect(tmpRect, rad * 0.6f, rad * 0.6f, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * dp
        p.color = 0x66E0A860
        tmpRect.inset(-0.5f * dp, -0.5f * dp)
        c.drawRoundRect(tmpRect, rad * 0.6f, rad * 0.6f, p)
        p.style = Paint.Style.FILL
        // slot dividers
        for (i in 1 until 8) {
            val x = trayInnerL + i * slotW
            p.color = 0xFF240A05.toInt()
            c.drawRect(x - 1.2f * dp, r.top + frame + 4 * dp, x, r.bottom - frame - 4 * dp, p)
            p.color = 0x384E1E12
            c.drawRect(x, r.top + frame + 4 * dp, x + 0.8f * dp, r.bottom - frame - 4 * dp, p)
        }
        return bmp.copy(Bitmap.Config.HARDWARE, false).also { bmp.recycle(); it.prepareToDraw() }
    }

    // ------------------------------------------------------------------ input

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val a = ev.actionMasked
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            if (inputEnabled && ready) {
                val i = ev.actionIndex
                val y = ev.getY(i)
                if (y >= boardTop && y <= boardBottom) {
                    host.onBoardTap(ev.eventTime)
                    onTap(ev.getX(i), y, ev.eventTime)
                }
            }
        }
        return true
    }

    private fun hitTest(x: Float, y: Float): Int {
        val g = game ?: return -1
        val order = g.geo.drawOrder
        for (k in order.indices.reversed()) {
            val p = order[k]
            if (g.posTile[p] < 0 || hidden[p]) continue
            if (x >= faceL[p] && x < faceL[p] + faceW && y >= faceT[p] && y < faceT[p] + faceH) return p
        }
        return -1
    }

    /** The single free tile whose face lies within 8 dp of the touch, or -1 (none or ambiguous). */
    private fun snapToFree(x: Float, y: Float): Int {
        val g = game ?: return -1
        val lim = 8 * dp
        var found = -1
        for (p in 0 until g.tileCount) {
            if (g.posTile[p] < 0 || hidden[p] || !g.isFree(p)) continue
            val dx = max(max(faceL[p] - x, 0f), x - (faceL[p] + faceW))
            val dy = max(max(faceT[p] - y, 0f), y - (faceT[p] + faceH))
            if (dx * dx + dy * dy <= lim * lim) {
                if (found >= 0) return -1
                found = p
            }
        }
        return found
    }

    private fun onTap(x: Float, y: Float, time: Long) {
        val g = game ?: return
        var p = hitTest(x, y)
        if (p < 0) {
            p = snapToFree(x, y)
            if (p < 0) return
        }
        if (!g.isFree(p)) { handle(g.onTapTile(p)); return }
        // tremor guard: a second touch right on top of the last one, landing on a tile that the
        // last tap just uncovered (lifted a tile off it), is a shaky double-tap, not a decision.
        // A tile that was only turned over is never "uncovered", so a deliberate second tap on a
        // freshly flipped tile always takes it.
        val dist = sqrt((x - lastTapX) * (x - lastTapX) + (y - lastTapY) * (y - lastTapY))
        if (time - lastTapTime < 180 && dist < 12 * dp && recentlyUncovered[p]) return
        for (q in 0 until g.tileCount) freeBefore[q] = g.isFree(q)
        val events = g.onTapTile(p)
        if (events.isEmpty() || events[0] is GameEvent.TrayFull) { handle(events); return }
        lastTapTime = time; lastTapX = x; lastTapY = y
        java.util.Arrays.fill(recentlyUncovered, false)
        if (events[0] is GameEvent.TileFlipped) { handle(events); return }
        val geo = g.geo
        for (k in geo.coversStart[p] until geo.coversStart[p + 1]) recentlyUncovered[geo.covers[k]] = true
        for (q in 0 until g.tileCount) if (!freeBefore[q] && g.isFree(q)) {
            recentlyUncovered[q] = true
            wake[q] = time
        }
        if (g.tray.size == 7) warningStart = time
        handle(events)
    }

    // ------------------------------------------------------------------ events

    fun handle(events: List<GameEvent>) {
        val g = game ?: return
        val now = AnimationUtils.currentAnimationTimeMillis()
        for (e in events) when (e) {
            is GameEvent.TilePicked -> {
                ensureSlotRoom()
                val t = obtainTray() ?: continue
                t.tileId = e.tile; t.sprite = g.spriteOf[e.tile]; t.phase = TrayTile.FLYING; t.t0 = now
                t.fromX = faceL[e.fromPos]; t.fromY = faceT[e.fromPos]; t.fromScale = boardScale
                t.partner = null; t.matcher = false
                t.x = slotX(occupiedCount())
                vt.add(t)
                host.sfx.pickup(); host.haptics.pickup()
                clearHint()
            }
            is GameEvent.PairMatched -> {
                val partner = findTray(e.partner)
                val t = obtainTray()
                if (partner == null || t == null) { rebuildTray(); continue }
                t.tileId = e.tile; t.sprite = g.spriteOf[e.tile]; t.phase = TrayTile.FLYING; t.t0 = now
                t.fromX = faceL[e.fromPos]; t.fromY = faceT[e.fromPos]; t.fromScale = boardScale
                t.matcher = true; t.partner = partner; partner.partner = t
                t.released = false
                t.x = partner.x
                vt.add(t)
                host.sfx.pickup(); host.haptics.pickup()
                clearHint()
            }
            is GameEvent.TileFlipped -> {
                flips.start(e.pos, now)
                flipToBack[e.pos] = !e.faceUp
                host.sfx.flip(); host.haptics.flip()
                clearHint()
            }
            is GameEvent.BlockedTap -> {
                shakes.start(e.pos, now)
                for (b in e.blockers) pulses.start(b, now)
                host.sfx.blocked(); host.haptics.blocked()
            }
            is GameEvent.TrayFull -> pendingTrayFull = true
            is GameEvent.LevelWon -> pendingWin = true
            else -> {}
        }
        host.onStateChanged()
        kick()
    }

    /** Undo / rescue / shuffle: finish everything in flight, then animate the change. */
    fun handleBooster(events: List<GameEvent>) {
        val g = game ?: return
        val now = AnimationUtils.currentAnimationTimeMillis()
        for (e in events) when (e) {
            is GameEvent.UndoPerformed -> {
                if (e.fromTraySlot >= 0) {
                    startReturn(e.positions[0], g.spriteOf[e.tiles[0]], slotX(e.fromTraySlot), now)
                } else for (p in e.positions) appears.start(p, now)
                for (p in e.positions) destinations.start(p, now + if (e.fromTraySlot >= 0) Timing.RETURN else Timing.APPEAR)
                host.sfx.undo()
            }
            is GameEvent.TileFlipped -> {
                // an undone flip: the tile turns back over in place
                flips.start(e.pos, now)
                flipToBack[e.pos] = !e.faceUp
                destinations.start(e.pos, now + Timing.FLIP)
                host.sfx.undo()
            }
            is GameEvent.Rescued -> {
                for (i in e.positions.indices) {
                    // the game removed the newest tray tiles first: tiles[i] came from slot old-1-i
                    val slot = g.tray.size + e.positions.size - 1 - i
                    startReturn(e.positions[i], g.spriteOf[e.tiles[i]], slotX(slot), now)
                }
                host.sfx.undo()
                if (e.shuffled) { shuffleT0 = now; host.sfx.shuffle() }
            }
            is GameEvent.Shuffled -> { shuffleT0 = now; host.sfx.shuffle() }
            is GameEvent.HintFound -> {
                clearHint()
                if (e.positions.isEmpty()) host.onNoMoves()
                else {
                    for (p in e.positions) hints.start(p, now)
                    hintTrayTile = if (e.traySlot >= 0) g.tray[e.traySlot] else -1
                    hintT0 = now
                    host.sfx.hint()
                }
            }
            else -> {}
        }
        if (events.any { it !is GameEvent.HintFound }) {
            rebuildTray()
            host.onStateChanged()
        }
        kick()
    }

    /** Completes every running tray animation and re-syncs the tray with the game. */
    fun settleAll() {
        for (i in vt.indices) recycle(vt[i])
        vt.clear()
        for (r in returns) if (r.active) { r.active = false; if (r.pos in hidden.indices) hidden[r.pos] = false }
        shuffleT0 = -1L
        appears.clear()
        destinations.clear()
        clearHint()
        wake.fill(0)
        flips.clear()
        if (pendingWin) { pendingWin = false; removeCallbacks(winRunnable); post(winRunnable) }
    }

    /**
     * Remembers what every position shows before a shuffle (call right before Game.shuffle or a
     * rescue), so the ripple can flip each tile from its old face to its new one.
     */
    fun prepareShuffle() {
        val g = game ?: return
        for (p in 0 until g.tileCount) shuffleFrom[p] = g.visibleSprite(p)
    }

    private fun startReturn(pos: Int, sprite: Int, fromX: Float, now: Long) {
        val r = returns.firstOrNull { !it.active } ?: return
        r.active = true; r.pos = pos; r.sprite = sprite; r.fromX = fromX; r.fromY = trayFaceTop; r.t0 = now
        hidden[pos] = true
    }

    private fun clearHint() { hints.clear(); hintTrayTile = -1 }

    private fun rebuildTray() {
        val g = game ?: return
        for (i in vt.indices) recycle(vt[i])
        vt.clear()
        for (i in g.tray.indices) {
            val t = obtainTray() ?: break
            t.tileId = g.tray[i]; t.sprite = g.spriteOf[g.tray[i]]; t.phase = TrayTile.SETTLED
            t.x = slotX(i); t.partner = null; t.matcher = false; t.released = false
            vt.add(t)
        }
    }

    private fun obtainTray(): TrayTile? {
        for (t in trayPool) if (t.tileId < 0) return t
        return null
    }

    private fun recycle(t: TrayTile) { t.tileId = -1; t.partner = null; t.matcher = false; t.released = false }

    private fun findTray(tileId: Int): TrayTile? {
        for (i in vt.indices) if (vt[i].tileId == tileId && !vt[i].matcher && vt[i].phase != TrayTile.POPPING) return vt[i]
        return null
    }

    private fun occupiedCount(): Int {
        var n = 0
        for (i in vt.indices) if (vt[i].occupiesSlot) n++
        return n
    }

    /**
     * If a new tile would not fit because a matched pair is still on its way to the smash, the
     * waiting mate gives up its slot: it stays where it is and the pair finishes in the overlay
     * above the tray, so rapid taps never block and never overflow the eight slots.
     */
    private fun ensureSlotRoom() {
        while (occupiedCount() >= 8) {
            var done = false
            for (i in vt.indices) {
                val t = vt[i]
                if (t.partner != null && t.occupiesSlot) { t.released = true; done = true; break }
            }
            if (!done) return
        }
    }

    private fun slotX(i: Int) = trayInnerL + i * slotW

    /** Where a matcher lands: just right of its waiting mate (kept on screen) and raised above the tray. */
    private fun meetX(mate: TrayTile) = meetXAt(mate.x)
    private fun meetXAt(x: Float) = min(x + MEET_OFFSET * dp, width - trayAtlas.faceW * ANTICIPATE_SCALE - 4f * dp)
    private fun meetTop() = trayFaceTop - SMASH_LIFT * dp

    /**
     * Centre of the collision for a mate whose slot starts at [x]: over the slot, but never so
     * close to an edge that the pulled-apart pair leaves the screen.
     */
    private fun smashCenter(x: Float): Float {
        val half = trayAtlas.faceW * ANTICIPATE_SCALE / 2f + SMASH_APART * dp + 6f * dp
        return (x + trayAtlas.faceW / 2f).coerceIn(half, width - half)
    }

    fun kick() = postInvalidateOnAnimation()

    // ------------------------------------------------------------------ frame

    override fun isOpaque() = true

    override fun onDraw(c: Canvas) {
        val g = game ?: return
        val now = AnimationUtils.currentAnimationTimeMillis()
        val dt = if (lastFrame == 0L) 16f else min(64f, (now - lastFrame).toFloat())
        lastFrame = now
        drawBackground(c)
        val at = atlas ?: return
        var active = updateTray(now, dt)

        // Land before the board pass so the restored face is visible on this frame.
        for (r in returns) if (r.active && now - r.t0 >= Timing.RETURN) {
            r.active = false
            hidden[r.pos] = false
            host.sfx.land()
        }
        val recoil = clamp01((now - dipStart) / 165f)
        val dip = if (recoil < 1f) 3 * dp * sin(recoil * PI) else 0f
        c.save()
        c.translate(0f, dip)
        if (drawTray(c, g.tray.size, now) || recoil < 1f) active = true
        c.restore()

        // ---- board
        if (dealStart == 0L) dealStart = now
        val deal = if (dealStart < 0) 1f else (now - dealStart) / 320f
        if (deal < 1f) active = true else dealStart = -1
        val shuffleT = if (shuffleT0 >= 0) (now - shuffleT0).toFloat() / Timing.SHUFFLE else 2f
        if (shuffleT >= 1f) shuffleT0 = -1L else active = true
        val order = g.geo.drawOrder
        val shakeAmp = 3f * dp
        for (k in order.indices) {
            val p = order[k]
            val t = g.posTile[p]
            if (t < 0 || hidden[p]) continue
            // flipping tiles are drawn above the board (below), so their lift is never clipped
            if (flips.progress(p, now) >= 0f) { active = true; continue }
            var x = faceL[p]
            var y = faceT[p]
            var sprite = g.visibleSprite(p)
            val st = shakes.progress(p, now)
            if (st >= 0f) { x += shakeOffset(st, shakeAmp); active = true }
            var s = boardScale
            var sx = 1f
            if (deal < 1f) {
                val remaining = 1f - easeOutCubic(clamp01((deal - shufDelay[p]) / (1f - SHUFFLE_SPREAD)))
                y -= 8 * dp * remaining
                s *= 1f - 0.06f * remaining
            }
            val ap = appears.progress(p, now)
            if (ap >= 0f) { s *= 0.6f + 0.4f * easeOutCubic(ap); active = true }
            if (shuffleT < 1f) {
                // ripple from the centre: each tile lifts, scatters a little, turns edge-on to swap
                // its old face for its new one, then settles back
                val u = clamp01((shuffleT - shufDelay[p]) / (1f - SHUFFLE_SPREAD))
                if (u < 0.5f && shuffleFrom[p] >= 0) sprite = shuffleFrom[p] // not turned yet: old face
                if (u > 0f && u < 1f) {
                    val bump = sin(u * PI)
                    x += shufDirX[p] * 9f * dp * bump
                    y += shufDirY[p] * 9f * dp * bump - 7f * dp * bump
                    s *= 1f + 0.10f * bump
                    // a crisp turn in the middle of the tile's lift
                    sx = abs(cos(clamp01((u - 0.3f) / 0.4f) * PI))
                }
            }
            val waking = (now - wake[p]) / 160f
            if (waking < 1f && wake[p] != 0L) {
                at.draw(c, sprite, true, x, y, bmpPaint, s)
                bmpPaint.alpha = (255 * clamp01(waking)).toInt()
                active = true
            }
            if (s != boardScale || sx != 1f) {
                at.drawScaled(c, sprite, !g.isFree(p), x + faceW / 2f, y + faceH / 2f, bmpPaint, s * max(sx, 0.02f), s)
            } else {
                at.draw(c, sprite, !g.isFree(p), x, y, bmpPaint, s)
            }
            if (waking < 1f) bmpPaint.alpha = 255
        }
        drawFlips(c, g, at, now)
        for (i in destinations.pos.indices) {
            val p = destinations.pos[i]
            if (p < 0) continue
            val t = (now - destinations.t0[i]).toFloat() / destinations.dur
            if (t >= 1f || g.posTile[p] < 0) { destinations.pos[i] = -1; continue }
            active = true
            if (t >= 0f) drawGlow(c, faceL[p], faceT[p], faceW, faceH, UNDO_COLOR, 1f - t * t)
        }

        // ---- highlights on the board: blockers (amber pulse) and hints (gold glow)
        for (i in pulses.pos.indices) {
            val p = pulses.pos[i]
            if (p < 0) continue
            val t = (now - pulses.t0[i]).toFloat() / pulses.dur
            if (t >= 1f || g.posTile[p] < 0) { pulses.pos[i] = -1; continue }
            active = true
            val a = sin(t * PI)
            drawGlow(c, faceL[p], faceT[p], faceW, faceH, 0xFFFFB12E.toInt(), a)
        }
        for (i in hints.pos.indices) {
            val p = hints.pos[i]
            if (p < 0) continue
            val t = (now - hints.t0[i]).toFloat() / hints.dur
            if (t >= 1f || g.posTile[p] < 0) { hints.pos[i] = -1; continue }
            active = true
            drawGlow(c, faceL[p], faceT[p], faceW, faceH, 0xFFFFD54A.toInt(), hintAlpha(t))
        }

        // ---- tray tiles resting in their slots
        val ta = trayAtlas
        c.save()
        c.translate(0f, dip)
        for (i in vt.indices) {
            val t = vt[i]
            if (t.phase == TrayTile.SETTLED && !isPaired(t)) ta.draw(c, t.sprite, false, t.x, trayFaceTop, bmpPaint)
        }
        if (hintTrayTile >= 0) {
            val t = ((now - hintT0).toFloat() / Timing.HINT)
            if (t >= 1f) hintTrayTile = -1 else {
                active = true
                for (i in vt.indices) if (vt[i].tileId == hintTrayTile && vt[i].phase == TrayTile.SETTLED && !isPaired(vt[i]))
                    drawGlow(c, vt[i].x, trayFaceTop, ta.faceW.toFloat(), ta.faceH.toFloat(), 0xFFFFD54A.toInt(), hintAlpha(t))
            }
        }

        c.restore()

        // ---- the match choreography: waiting mates anticipate, pairs smash, then burst
        if (drawPairs(c, ta, now)) active = true
        if (drawRings(c, now)) active = true

        // ---- flights (above everything)
        val endScale = ta.faceW.toFloat() / at.faceW
        for (i in vt.indices) {
            val t = vt[i]
            if (t.phase != TrayTile.FLYING) continue
            val elapsed = now - t.t0
            if (elapsed < Timing.PRESS) {
                val press = clamp01(elapsed.toFloat() / Timing.PRESS)
                at.drawCentered(c, t.sprite, false, t.fromX + faceW / 2, t.fromY + faceH / 2 + 1.5f * dp * press,
                    bmpPaint, t.fromScale * (1f - 0.04f * press))
                continue
            }
            val age = (elapsed - Timing.PRESS).toFloat()
            val startX = t.fromX + faceW * 0.02f
            val startY = t.fromY + faceH * 0.02f + 1.5f * dp
            val startScale = t.fromScale * 0.96f
            if (t.matcher) {
                // high bold arc that comes down beside the waiting mate, growing to its lifted size
                val u = easeOutQuad(clamp01(age / (Timing.MATCH_FLIGHT - Timing.PRESS)))
                val mate = t.partner
                val tx = if (mate != null) meetX(mate) else t.x
                val ty = meetTop()
                val x = startX + (tx - startX) * u
                val y = startY + (ty - startY) * u - MATCH_ARC * dp * 4f * u * (1f - u)
                val s = startScale + (endScale * ANTICIPATE_SCALE - startScale) * u
                at.draw(c, t.sprite, false, x, y, bmpPaint, s)
            } else {
                val u = easeOutCubic(clamp01(age / (Timing.FLIGHT - Timing.PRESS)))
                val x = startX + (t.x - startX) * u
                val y = startY + (trayFaceTop - startY) * u - 20f * dp * 4f * u * (1f - u)
                val s = startScale + (endScale - startScale) * u
                at.draw(c, t.sprite, false, x, y, bmpPaint, s)
            }
        }
        for (r in returns) {
            if (!r.active) continue
            val u0 = (now - r.t0).toFloat() / Timing.RETURN
            active = true
            val u = easeOutCubic(clamp01(u0))
            val x = r.fromX + (faceL[r.pos] - r.fromX) * u
            val y = r.fromY + (faceT[r.pos] - r.fromY) * u - 20f * dp * 4f * u * (1f - u)
            val s0 = ta.faceW.toFloat() / at.faceW
            at.draw(c, r.sprite, false, x, y, bmpPaint, s0 + (boardScale - s0) * u)
        }

        if (drawParticles(c, now, dt)) active = true

        // ---- deferred overlays once the motion that leads to them has finished
        if (pendingTrayFull && !anyFlying()) {
            pendingTrayFull = false
            host.sfx.trayFull()
            removeCallbacks(trayFullRunnable); postDelayed(trayFullRunnable, 120)
        }
        if (pendingWin && vt.isEmpty()) {
            pendingWin = false
            startConfetti(now)
            host.sfx.win()
            removeCallbacks(winRunnable); postDelayed(winRunnable, 650)
            active = true
        }
        if (now < exitUntil) {
            val x = width / 2f
            val y = safeTop + 22f * dp
            fxPaint.color = Pal.MAHOGANY
            c.drawRoundRect(x - 27*dp, y - 15*dp, x + 27*dp, y + 15*dp, 15*dp, 15*dp, fxPaint)
            fxPaint.color = Pal.CREAM_GOLD
            fxPaint.strokeWidth = 3f * dp
            for (i in 0..1) {
                val tip = x + (i * 12 - 10) * dp
                c.drawLine(tip, y, tip + 8*dp, y - 8*dp, fxPaint)
                c.drawLine(tip, y, tip + 8*dp, y + 8*dp, fxPaint)
            }
        }
        if (active) postInvalidateOnAnimation() else lastFrame = 0L
    }

    /**
     * 3D horizontal flip in place: the tile lifts and grows a little, squeezes edge-on showing
     * the side it had, then opens out showing the other side, with a golden glint on a reveal.
     */
    private fun drawFlips(c: Canvas, g: Game, at: Atlas, now: Long) {
        for (i in flips.pos.indices) {
            val p = flips.pos[i]
            if (p < 0) continue
            val u = (now - flips.t0[i]).toFloat() / flips.dur
            val t = g.posTile[p]
            if (u >= 1f || t < 0 || hidden[p]) { if (u >= 1f || t < 0) flips.pos[i] = -1; continue }
            val bump = sin(u * PI)
            val s = boardScale * (1f + (FLIP_SCALE - 1f) * bump)
            val sx = max(abs(cos(u * PI)), 0.02f)
            val firstHalf = u < 0.5f
            val face = g.spriteOf[t]
            // reveal: back then face; undone flip: face then back
            val sprite = if (flipToBack[p] == firstHalf) face else Tiles.BACK
            val cx = faceL[p] + faceW / 2f
            val cy = faceT[p] + faceH / 2f - FLIP_LIFT * dp * bump
            at.drawScaled(c, sprite, !g.isFree(p), cx, cy, bmpPaint, s * sx, s)
            if (!firstHalf && !flipToBack[p]) {
                // golden glint sweeping off the freshly revealed face
                val k = (u - 0.5f) / 0.5f
                val w = faceW * s / boardScale * sx
                val h = faceH * s / boardScale
                drawGlow(c, cx - w / 2f, cy - h / 2f, w, h, 0xFFFFE08A.toInt(), (1f - k) * 0.9f)
            }
        }
    }

    /** True for a tray tile that is part of a pending pair (drawn by [drawPairs], not the slot row). */
    private fun isPaired(t: TrayTile) = t.partner != null

    /**
     * Anticipation, smash and burst. While a matcher flies in, its waiting mate lifts and grows
     * with a warm glow; once both have arrived they spring apart, tilt inward and slam together
     * above the slot; at the impact they squash, then burst outward and vanish.
     */
    private fun drawPairs(c: Canvas, ta: Atlas, now: Long): Boolean {
        var any = false
        val tw = ta.faceW.toFloat()
        val th = ta.faceH.toFloat()
        for (i in vt.indices) {
            val t = vt[i]
            when {
                t.phase == TrayTile.SETTLED && t.partner != null -> {
                    any = true
                    if (t.matcher) {
                        // arrived first; hovers beside its mate until the mate lands
                        val mate = t.partner!!
                        ta.drawScaled(c, t.sprite, false, meetX(mate) + tw / 2f, meetTop() + th / 2f, bmpPaint, ANTICIPATE_SCALE, ANTICIPATE_SCALE)
                    } else {
                        val m = t.partner!!
                        val e = if (m.phase == TrayTile.FLYING) easeOutCubic(clamp01((now - m.t0).toFloat() / (Timing.MATCH_FLIGHT * 0.6f))) else 1f
                        val s = 1f + (ANTICIPATE_SCALE - 1f) * e
                        val cy = trayFaceTop + th / 2f - ANTICIPATE_LIFT * dp * e
                        drawGlow(c, t.x + tw / 2f - tw * s / 2f, cy - th * s / 2f, tw * s, th * s, 0xFFFFC94A.toInt(), 0.85f * e)
                        ta.drawScaled(c, t.sprite, false, t.x + tw / 2f, cy, bmpPaint, s, s)
                    }
                }
                t.phase == TrayTile.SMASH && !t.matcher -> {
                    any = true
                    val m = t.partner ?: continue
                    val u = clamp01((now - t.t0).toFloat() / Timing.SMASH)
                    val cx = smashCenter(t.popX)
                    // the mate starts over its slot on the left, the matcher at its landing spot on the right
                    val lStart = t.popX + tw / 2f
                    val rStart = meetXAt(t.popX) + tw / 2f
                    val gap = SMASH_APART * dp
                    val lx: Float
                    val rx: Float
                    val tilt: Float
                    val rise: Float
                    if (u < SMASH_PULL) {
                        // spring apart, tilting inward
                        val k = easeOutCubic(u / SMASH_PULL)
                        lx = lStart + (cx - gap - lStart) * k
                        rx = rStart + (cx + gap - rStart) * k
                        tilt = SMASH_TILT * k
                        rise = ANTICIPATE_LIFT + (SMASH_LIFT - ANTICIPATE_LIFT) * k
                    } else {
                        // slam together, accelerating into the impact
                        val k = (u - SMASH_PULL) / (1f - SMASH_PULL)
                        val apart = gap * (1f - k * k)
                        lx = cx - apart
                        rx = cx + apart
                        tilt = SMASH_TILT * (1f - k * k)
                        rise = SMASH_LIFT
                    }
                    val cy = trayFaceTop + th / 2f - rise * dp
                    drawRotated(c, ta, t.sprite, lx, cy, tilt, ANTICIPATE_SCALE, ANTICIPATE_SCALE)
                    drawRotated(c, ta, m.sprite, rx, cy, -tilt, ANTICIPATE_SCALE, ANTICIPATE_SCALE)
                }
                t.phase == TrayTile.POPPING && !t.matcher -> {
                    any = true
                    val m = t.partner ?: continue
                    val u = clamp01((now - t.t0).toFloat() / Timing.POP)
                    val cx = smashCenter(t.popX)
                    val cy = trayFaceTop + th / 2f - SMASH_LIFT * dp
                    if (u < POP_SQUASH) {
                        // impact squash and rebound, the pair pressed together
                        val k = easeOutCubic(u / POP_SQUASH)
                        val sx = ANTICIPATE_SCALE * (SQUASH_X + (1f - SQUASH_X) * k)
                        val sy = ANTICIPATE_SCALE * (SQUASH_Y + (1f - SQUASH_Y) * k)
                        ta.drawScaled(c, t.sprite, false, cx - 3f * dp, cy, bmpPaint, sx, sy)
                        ta.drawScaled(c, m.sprite, false, cx + 3f * dp, cy, bmpPaint, sx, sy)
                    } else {
                        val k = (u - POP_SQUASH) / (1f - POP_SQUASH)
                        val e = easeOutCubic(k)
                        val s = ANTICIPATE_SCALE * (1f + 0.3f * e)
                        val off = 3f * dp + 16f * dp * e
                        bmpPaint.alpha = ((1f - k) * (1f - k) * 255).toInt()
                        drawRotated(c, ta, t.sprite, cx - off, cy - 4f * dp * e, -10f * e, s, s)
                        drawRotated(c, ta, m.sprite, cx + off, cy - 4f * dp * e, 10f * e, s, s)
                        bmpPaint.alpha = 255
                    }
                }
            }
        }
        return any
    }

    private fun drawRotated(c: Canvas, a: Atlas, sprite: Int, cx: Float, cy: Float, deg: Float, sx: Float, sy: Float) {
        if (deg == 0f) { a.drawScaled(c, sprite, false, cx, cy, bmpPaint, sx, sy); return }
        c.save()
        c.rotate(deg, cx, cy)
        a.drawScaled(c, sprite, false, cx, cy, bmpPaint, sx, sy)
        c.restore()
    }

    /** White-gold shockwave rings and the impact flash star. */
    private fun drawRings(c: Canvas, now: Long): Boolean {
        var any = false
        for (r in rings) {
            if (!r.active) continue
            val age = (now - r.t0).toFloat()
            if (age >= Timing.RING) { r.active = false; continue }
            any = true
            val u = age / Timing.RING
            val e = easeOutCubic(u)
            glowPaint.color = 0xFFFFE9A8.toInt()
            glowPaint.alpha = ((1f - u) * 235).toInt()
            glowPaint.strokeWidth = (7f * (1f - u) + 1f) * dp
            c.drawCircle(r.x, r.y, (14f + 62f * e) * dp, glowPaint)
            glowPaint.color = Color.WHITE
            glowPaint.alpha = ((1f - u) * (1f - u) * 200).toInt()
            glowPaint.strokeWidth = (3f * (1f - u) + 0.5f) * dp
            c.drawCircle(r.x, r.y, (8f + 40f * e) * dp, glowPaint)
            if (age < Timing.FLASH) {
                val f = age / Timing.FLASH
                val rad = (82f + f * 18f) * dp
                drawHalo(c, r.x, r.y, rad, rad, gold, 1f - f)
                fxPaint.style = Paint.Style.FILL
                fxPaint.color = 0xFFFFF6D8.toInt()
                fxPaint.alpha = ((1f - f) * 230).toInt()
                c.drawCircle(r.x, r.y, (12f + 10f * f) * dp, fxPaint)
                fxPaint.color = Color.WHITE
                fxPaint.alpha = ((1f - f) * 255).toInt()
                fxPaint.strokeWidth = 3.2f * dp * (1f - 0.5f * f)
                val l = (26f + 30f * f) * dp
                val d = l * 0.55f
                c.drawLine(r.x - l, r.y, r.x + l, r.y, fxPaint)
                c.drawLine(r.x, r.y - l, r.x, r.y + l, fxPaint)
                fxPaint.strokeWidth = 2f * dp * (1f - 0.5f * f)
                c.drawLine(r.x - d, r.y - d, r.x + d, r.y + d, fxPaint)
                c.drawLine(r.x - d, r.y + d, r.x + d, r.y - d, fxPaint)
            }
        }
        return any
    }

    private fun hintAlpha(t: Float): Float {
        val fade = if (t > 0.8f) (1f - t) / 0.2f else 1f
        return (0.75f + 0.25f * sin(t * 2f * PI * 2.2f)) * fade
    }

    private fun drawHalo(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, paint: Paint, a: Float) {
        val bitmap = halo ?: return
        tmpRect.set(x - rx, y - ry, x + rx, y + ry)
        paint.alpha = (255 * a).toInt().coerceIn(0, 255)
        c.drawBitmap(bitmap, null, tmpRect, paint)
    }

    private fun drawGlow(c: Canvas, l: Float, t: Float, w: Float, h: Float, color: Int, a: Float) {
        drawHalo(c, l + w / 2, t + h / 2, w, h, if (color == UNDO_COLOR) turquoise else gold, a * 0.32f)
        val r = w * 0.09f
        tmpRect.set(l, t, l + w, t + h)
        fxPaint.style = Paint.Style.FILL
        fxPaint.color = color
        fxPaint.alpha = (a * 58).toInt().coerceIn(0, 255)
        c.drawRoundRect(tmpRect, r, r, fxPaint)
        glowPaint.color = color
        glowPaint.alpha = (a * 255).toInt().coerceIn(0, 255)
        glowPaint.strokeWidth = 5f * dp
        tmpRect.inset(-2f * dp, -2f * dp)
        c.drawRoundRect(tmpRect, r, r, glowPaint)
    }

    private fun anyFlying(): Boolean {
        for (i in vt.indices) if (vt[i].phase == TrayTile.FLYING) return true
        for (r in returns) if (r.active) return true
        return false
    }

    /** Advances tray tiles: lands flights, runs smash → pop, slides the row closed. */
    private fun updateTray(now: Long, dt: Float): Boolean {
        var active = false
        // slot targets for tiles that occupy a slot
        var idx = 0
        for (i in vt.indices) {
            val t = vt[i]
            if (!t.occupiesSlot) continue
            val target = slotX(idx++)
            if (t.phase == TrayTile.SETTLED) {
                if (abs(t.x - target) > 0.5f) { t.x = approach(t.x, target, dt, Timing.SLIDE_TAU); active = true }
                else t.x = target
            } else {
                t.x = target // flying tiles aim at their (moving) slot
            }
        }
        var i = 0
        while (i < vt.size) {
            val t = vt[i]
            when (t.phase) {
                TrayTile.FLYING -> {
                    active = true
                    if (now - t.t0 >= (if (t.matcher) Timing.MATCH_FLIGHT else Timing.FLIGHT)) {
                        t.phase = TrayTile.SETTLED
                        val o = t.partner
                        if (o == null) host.sfx.land()
                        else if (o.phase == TrayTile.SETTLED) startSmash(t, o, now)
                    }
                }
                TrayTile.SMASH -> {
                    active = true
                    if (!t.matcher && now - t.t0 >= Timing.SMASH) t.partner?.let { startPop(t, it, now) }
                }
                TrayTile.POPPING -> {
                    active = true
                    if (now - t.t0 >= Timing.POP) {
                        val o = t.partner
                        vt.removeAt(i); recycle(t)
                        if (o != null) { val k = vt.indexOf(o); if (k >= 0) { vt.removeAt(k); recycle(o); if (k < i) i-- } }
                        continue
                    }
                }
            }
            i++
        }
        return active
    }

    /** Both tiles of a pair have arrived: the waiting mate leads the smash above its slot. */
    private fun startSmash(a: TrayTile, b: TrayTile, now: Long) {
        val mate = if (a.matcher) b else a
        val m = if (a.matcher) a else b
        mate.phase = TrayTile.SMASH; m.phase = TrayTile.SMASH
        mate.t0 = now; m.t0 = now
        mate.popX = mate.x; m.popX = mate.x
    }

    /** The impact: flash, shockwave, sparkle burst, smash + chord and a firm buzz. */
    private fun startPop(mate: TrayTile, m: TrayTile, now: Long) {
        mate.phase = TrayTile.POPPING; m.phase = TrayTile.POPPING
        mate.t0 = now; m.t0 = now
        val cx = smashCenter(mate.popX)
        val cy = trayFaceTop + trayAtlas.faceH / 2f - SMASH_LIFT * dp
        for (r in rings) if (!r.active) { r.active = true; r.x = cx; r.y = cy; r.t0 = now; break }
        dipStart = now
        spawnSparkles(cx, cy, now, 22 + host.sfx.match() * 2)
        host.haptics.match()
    }

    // ------------------------------------------------------------------ particles

    private fun spawnSparkles(cx: Float, cy: Float, now: Long, count: Int) {
        var made = 0
        for (p in particles) {
            if (p.active) continue
            val a = (made / count.toFloat()) * 2f * PI + rnd.nextFloat() * 0.35f
            val v = (170 + rnd.nextInt(190)) * dp / 1000f
            p.active = true; p.confetti = false; p.diamond = made % 2 == 1
            p.x = cx; p.y = cy; p.vx = cos(a) * v * 1.24f; p.vy = sin(a) * v - 0.04f * dp
            p.t0 = now; p.life = Timing.SPARKLE - rnd.nextInt(140)
            p.color = SPARKLE_COLORS[made % SPARKLE_COLORS.size]
            p.size = (2.6f + rnd.nextFloat() * 2.2f) * dp
            p.rot = rnd.nextFloat() * 90f; p.vrot = (rnd.nextFloat() - 0.5f) * 0.5f
            if (++made == count) break
        }
    }

    private fun startConfetti(now: Long) {
        var made = 0
        for (p in particles) {
            if (p.active) continue
            p.active = true; p.confetti = true; p.diamond = false
            p.x = rnd.nextFloat() * width; p.y = -rnd.nextFloat() * height * 0.4f
            p.vx = (rnd.nextFloat() - 0.5f) * 0.08f * dp; p.vy = (0.18f + rnd.nextFloat() * 0.22f) * dp
            p.t0 = now; p.life = Timing.CONFETTI
            p.color = CONFETTI_COLORS[made % CONFETTI_COLORS.size]
            p.size = (5f + rnd.nextFloat() * 4f) * dp
            p.rot = rnd.nextFloat() * 360f; p.vrot = (rnd.nextFloat() - 0.5f) * 0.6f
            if (++made == 120) break
        }
    }

    private fun drawParticles(c: Canvas, now: Long, dt: Float): Boolean {
        var any = false
        fxPaint.style = Paint.Style.FILL
        for (p in particles) {
            if (!p.active) continue
            val age = now - p.t0
            if (age >= p.life) { p.active = false; continue }
            any = true
            val u = age.toFloat() / p.life
            p.x += p.vx * dt; p.y += p.vy * dt
            if (p.confetti) {
                p.vx += sin((now + p.t0) * 0.004f) * 0.0004f * dp * dt
                p.rot += p.vrot * dt
                fxPaint.color = p.color
                fxPaint.alpha = if (u > 0.8f) ((1f - u) / 0.2f * 255).toInt() else 255
                val angle = p.rot * (PI / 180f)
                val dx = cos(angle) * p.size / 2f
                val dy = sin(angle) * p.size / 2f
                fxPaint.strokeWidth = p.size / 2f
                c.drawLine(p.x - dx, p.y - dy, p.x + dx, p.y + dy, fxPaint)
            } else {
                p.vy += 0.0009f * dp * dt // gravity
                p.vx *= 0.995f
                fxPaint.color = p.color
                fxPaint.alpha = (if (u < 0.6f) 255f else (1f - u) / 0.4f * 255f).toInt()
                val s = p.size * (1f - 0.45f * u)
                if (p.diamond) {
                    p.rot += p.vrot * dt
                    c.save()
                    c.rotate(45f + p.rot, p.x, p.y)
                    c.drawRect(p.x - s * 0.7f, p.y - s * 0.7f, p.x + s * 0.7f, p.y + s * 0.7f, fxPaint)
                    c.restore()
                } else {
                    c.drawCircle(p.x, p.y, s * 0.55f, fxPaint)
                    fxPaint.strokeWidth = s * 0.35f
                    c.drawLine(p.x - s * 1.6f, p.y, p.x + s * 1.6f, p.y, fxPaint)
                    c.drawLine(p.x, p.y - s * 1.6f, p.x, p.y + s * 1.6f, fxPaint)
                }
            }
        }
        return any
    }

    companion object {
        /** Largest board atlas whose formation fits between the tray and the booster bar. */
        fun pickBoardSize(geo: com.ernestlph.mahjong.core.BoardGeometry, width: Int, height: Int, safeTop: Int, dp: Float): Pair<Int, Float> {
            val trayBottom = (safeTop + 44 * dp).roundToInt() + (68 * dp).roundToInt()
            val availW = width - 4 * dp
            val availH = height - 108 * dp - (trayBottom + 8 * dp)
            for (size in Atlas.BOARD_SIZES) {
                val (bw, bh) = extent(geo, size, (size * ASPECT).roundToInt(), (size * DEPTH).roundToInt())
                if (bw <= availW && bh <= availH) return size to 1f
            }
            val s = Atlas.BOARD_SIZES.last()
            val (bw, bh) = extent(geo, s, (s * ASPECT).roundToInt(), (s * DEPTH).roundToInt())
            return s to min(availW / bw, availH / bh)
        }

        private fun extent(geo: com.ernestlph.mahjong.core.BoardGeometry, w: Int, h: Int, d: Int): Pair<Float, Float> {
            val zs = (w * ZSHIFT).roundToInt()
            var minX = Int.MAX_VALUE; var maxX = Int.MIN_VALUE; var minY = Int.MAX_VALUE; var maxY = Int.MIN_VALUE
            for (p in 0 until geo.size) {
                val x = (geo.x[p] * w / 4f).roundToInt() - geo.z[p] * zs
                val y = (geo.y[p] * h / 4f).roundToInt() - geo.z[p] * zs
                minX = min(minX, x); maxX = max(maxX, x + w + d)
                minY = min(minY, y); maxY = max(maxY, y + h + d)
            }
            return (maxX - minX).toFloat() to (maxY - minY).toFloat()
        }

        const val ASPECT = 1.18f
        const val DEPTH = 0.11f
        const val ZSHIFT = 0.08f
        private const val PI = Math.PI.toFloat()

        // match choreography (dp / degrees / fractions)
        private const val MATCH_ARC = 46f         // extra height of the matcher's arc
        private const val MEET_OFFSET = 20f       // matcher lands this far right of its mate
        private const val ANTICIPATE_LIFT = 8f    // waiting mate rises...
        private const val ANTICIPATE_SCALE = 1.12f // ...and grows
        private const val SMASH_LIFT = 14f        // the pair meets this far above the slot
        private const val SMASH_APART = 20f       // pull apart ± this much...
        private const val SMASH_TILT = 8f         // ...tilting inward
        private const val SMASH_PULL = 0.42f      // share of the smash spent pulling apart
        private const val POP_SQUASH = 0.32f      // share of the pop spent in squash-and-rebound
        private const val SQUASH_X = 0.82f
        private const val SQUASH_Y = 1.22f
        private const val UNDO_COLOR = 0xFF27FEDA.toInt()
        // flips and shuffles
        private const val FLIP_LIFT = 10f
        private const val FLIP_SCALE = 1.08f
        private const val SHUFFLE_SPREAD = 0.36f  // the outermost tile starts this late in the ripple

        private val SPARKLE_COLORS = intArrayOf(
            0xFFFFD54A.toInt(), 0xFFFFF3B0.toInt(), 0xFFFFB300.toInt(), 0xFFFFFFFF.toInt(),
            0xFFFFE082.toInt(), 0xFFFF9F1C.toInt(), 0xFFFFF8E1.toInt(), 0xFFFFC94A.toInt(),
        )
        private val CONFETTI_COLORS = intArrayOf(
            0xFFE53935.toInt(), 0xFFFFC107.toInt(), 0xFF43A047.toInt(), 0xFF1E88E5.toInt(),
            0xFFFF7043.toInt(), 0xFFFFEB3B.toInt(), 0xFFEC407A.toInt(), Color.WHITE,
        )
    }
}
