package com.ernestlph.mahjong

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.animation.AnimationUtils
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Palette shared by all chrome. */
object Pal {
    const val CREAM_GOLD = 0xFFF7DC92.toInt()
    const val CREAM = 0xFFFBEFD2.toInt()
    const val WOOD_LIGHT = 0xFFD8995A.toInt()
    const val WOOD = 0xFFC48342.toInt()
    const val WOOD_DARK = 0xFF9A5D2B.toInt()
    const val WOOD_DEEP = 0xFF6E3B19.toInt()
    const val MAHOGANY = 0xFF3A140B.toInt()
    const val MAHOGANY_LIGHT = 0xFF5C2414.toInt()
    const val OUTLINE = 0xFF2A0E06.toInt()
    const val GREEN_TOP = 0xFF3DB563.toInt()
    const val GREEN_BOTTOM = 0xFF17793A.toInt()
    const val GOLD = 0xFFE8C25A.toInt()
}

enum class Icon { SHUFFLE, HINT, UNDO, GEAR, PLAY, RESTART, NEXT, SOUND_ON, SOUND_OFF, VIBRATE_ON, VIBRATE_OFF, CLOSE, STAR }

/** Bold, round-capped icons drawn in a 100 x 100 box. */
object Icons {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val paths = Icon.entries.map { build(it) }

    private fun build(icon: Icon): Pair<Path, Path> {
        val s = Path()
        val f = Path()
        when (icon) {
            Icon.SHUFFLE -> {
                s.moveTo(14f, 32f); s.lineTo(30f, 32f); s.cubicTo(52f, 32f, 50f, 68f, 72f, 68f); s.lineTo(76f, 68f)
                s.moveTo(14f, 68f); s.lineTo(30f, 68f); s.cubicTo(52f, 68f, 50f, 32f, 72f, 32f); s.lineTo(76f, 32f)
                arrowHead(f, 90f, 32f, 0f); arrowHead(f, 90f, 68f, 0f)
            }
            Icon.UNDO -> {
                s.moveTo(32f, 40f); s.lineTo(62f, 40f); s.cubicTo(84f, 40f, 84f, 78f, 62f, 78f); s.lineTo(40f, 78f)
                arrowHead(f, 16f, 40f, 180f)
            }
            Icon.RESTART -> {
                val r = RectF(22f, 22f, 78f, 78f)
                s.addArc(r, -60f, 290f)
                val a = Math.toRadians(-60.0)
                arrowHead(f, (50 + 28 * cos(a)).toFloat() + 4f, (50 + 28 * sin(a)).toFloat() + 9f, 75f)
            }
            Icon.HINT -> {
                f.addCircle(50f, 40f, 24f, Path.Direction.CW)
                f.addRoundRect(RectF(38f, 56f, 62f, 72f), 4f, 4f, Path.Direction.CW)
                f.addRoundRect(RectF(40f, 75f, 60f, 82f), 3f, 3f, Path.Direction.CW)
                f.addRoundRect(RectF(44f, 85f, 56f, 91f), 3f, 3f, Path.Direction.CW)
                for (k in 0 until 5) {
                    val a = Math.toRadians(-180.0 + 45.0 * k)
                    s.moveTo((50 + 32 * cos(a)).toFloat(), (40 + 32 * sin(a)).toFloat())
                    s.lineTo((50 + 42 * cos(a)).toFloat(), (40 + 42 * sin(a)).toFloat())
                }
            }
            Icon.GEAR -> {
                for (k in 0 until 8) {
                    val a = Math.toRadians(45.0 * k)
                    val m = android.graphics.Matrix()
                    val tooth = Path().apply { addRoundRect(RectF(43f, 10f, 57f, 30f), 3f, 3f, Path.Direction.CW) }
                    m.setRotate(Math.toDegrees(a).toFloat(), 50f, 50f)
                    tooth.transform(m)
                    f.addPath(tooth)
                }
                f.addCircle(50f, 50f, 28f, Path.Direction.CW)
                f.addCircle(50f, 50f, 11f, Path.Direction.CCW)
                f.fillType = Path.FillType.WINDING
            }
            Icon.PLAY -> {
                f.moveTo(34f, 20f); f.lineTo(82f, 50f); f.lineTo(34f, 80f); f.close()
            }
            Icon.NEXT -> {
                s.moveTo(16f, 50f); s.lineTo(70f, 50f)
                arrowHead(f, 88f, 50f, 0f)
            }
            Icon.SOUND_ON, Icon.SOUND_OFF -> {
                f.moveTo(14f, 38f); f.lineTo(30f, 38f); f.lineTo(50f, 20f); f.lineTo(50f, 80f); f.lineTo(30f, 62f); f.lineTo(14f, 62f); f.close()
                if (icon == Icon.SOUND_ON) {
                    s.addArc(RectF(42f, 32f, 70f, 68f), -50f, 100f)
                    s.addArc(RectF(42f, 18f, 86f, 82f), -50f, 100f)
                } else {
                    s.moveTo(62f, 36f); s.lineTo(86f, 64f); s.moveTo(86f, 36f); s.lineTo(62f, 64f)
                }
            }
            Icon.VIBRATE_ON, Icon.VIBRATE_OFF -> {
                s.addRoundRect(RectF(34f, 14f, 66f, 86f), 8f, 8f, Path.Direction.CW)
                if (icon == Icon.VIBRATE_ON) {
                    s.moveTo(22f, 34f); s.lineTo(16f, 42f); s.lineTo(22f, 50f); s.lineTo(16f, 58f); s.lineTo(22f, 66f)
                    s.moveTo(78f, 34f); s.lineTo(84f, 42f); s.lineTo(78f, 50f); s.lineTo(84f, 58f); s.lineTo(78f, 66f)
                } else {
                    s.moveTo(16f, 84f); s.lineTo(84f, 16f)
                }
            }
            Icon.CLOSE -> { s.moveTo(24f, 24f); s.lineTo(76f, 76f); s.moveTo(76f, 24f); s.lineTo(24f, 76f) }
            Icon.STAR -> star(f, 50f, 52f, 46f, 20f)
        }
        return s to f
    }

    fun star(p: Path, cx: Float, cy: Float, ro: Float, ri: Float) {
        for (k in 0 until 10) {
            val a = Math.toRadians(-90.0 + 36.0 * k)
            val r = if (k % 2 == 0) ro else ri
            val x = (cx + r * cos(a)).toFloat(); val y = (cy + r * sin(a)).toFloat()
            if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun arrowHead(p: Path, tipX: Float, tipY: Float, deg: Float) {
        val a = Math.toRadians(deg.toDouble())
        val bx = tipX - 22 * cos(a).toFloat(); val by = tipY - 22 * sin(a).toFloat()
        val nx = -sin(a).toFloat() * 15; val ny = cos(a).toFloat() * 15
        p.moveTo(tipX, tipY); p.lineTo(bx + nx, by + ny); p.lineTo(bx - nx, by - ny); p.close()
    }

    /** Draws [icon] centred at (cx, cy) with the given box size, with a soft dark drop shadow. */
    fun draw(c: Canvas, icon: Icon, cx: Float, cy: Float, size: Float, color: Int, shadow: Int = 0x99000000.toInt()) {
        val (s, f) = paths[icon.ordinal]
        val k = size / 100f
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        c.scale(k, k)
        stroke.strokeWidth = 11f
        for (pass in 0..1) {
            if (pass == 0) { if (shadow == 0) continue; c.save(); c.translate(0f, 3.5f) }
            stroke.color = if (pass == 0) shadow else color
            fill.color = stroke.color
            c.drawPath(s, stroke)
            c.drawPath(f, fill)
            if (pass == 0) c.restore()
        }
        c.restore()
    }
}

private fun Context.dp(v: Float) = v * resources.displayMetrics.density

/** Round wooden medallion with a cream-gold icon and an optional bilingual caption below. */
@SuppressLint("ViewConstructor")
class MedallionButton(context: Context, var icon: Icon, private val label: String?, private val diameterDp: Float) : View(context) {
    private val icons = Icons
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
    private val disk = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.CREAM; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
        textSize = context.dp(12.5f)
    }
    private val d = context.dp(diameterDp)
    private var cx = 0f
    private var cy = 0f
    private var pointer = -1
    private var pressStart = 0L
    private var flashStart = -1000L
    private var shakeStart = -1000L
    private val guarded = icon == Icon.UNDO || icon == Icon.SHUFFLE
    var acceptAfter = 0L
    var glowing = false
        set(v) { field = v; invalidate() }

    init {
        isClickable = true
        isSoundEffectsEnabled = false
        contentDescription = label ?: icon.name
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = (d + context.dp(if (label != null) 32f else 8f)).toInt()
        val h = (d + context.dp(if (label != null) 24f else 8f)).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cx = w / 2f
        cy = context.dp(4f) + d / 2f
        val r = d / 2f
        ring.shader = LinearGradient(0f, cy - r, 0f, cy + r,
            intArrayOf(Pal.WOOD_LIGHT, Pal.WOOD, Pal.WOOD_DARK, Pal.WOOD_DEEP), floatArrayOf(0f, 0.3f, 0.75f, 1f), Shader.TileMode.CLAMP)
        disk.shader = RadialGradient(cx - r * 0.25f, cy - r * 0.35f, r * 1.1f,
            intArrayOf(0xFF7A3420.toInt(), Pal.MAHOGANY_LIGHT, Pal.MAHOGANY), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val r = d / 2f
        val now = AnimationUtils.currentAnimationTimeMillis()
        val flash = (now - flashStart) / 320f
        val shake = (now - shakeStart) / 180f
        val press = clamp01((now - pressStart) / 70f)
        val down = if (pointer >= 0) press else 0f
        if (flash < 1f || shake < 1f || (pointer >= 0 && press < 1f)) postInvalidateOnAnimation()
        c.save()
        c.translate(if (shake < 1f) shakeOffset(shake, context.dp(3f)) else 0f, context.dp(2f) * down)
        c.scale(1f - down * 0.06f, 1f - down * 0.06f, cx, cy)
        if (glowing) {
            line.style = Paint.Style.FILL
            line.color = 0x55FFD54A
            c.drawCircle(cx, cy, r + context.dp(7f), line)
            line.style = Paint.Style.STROKE
        }
        line.color = 0x66000000
        line.style = Paint.Style.FILL
        c.drawCircle(cx, cy + context.dp(3f), r, line)
        line.style = Paint.Style.STROKE
        c.drawCircle(cx, cy, r, ring)
        line.strokeWidth = context.dp(1.2f)
        line.color = Pal.OUTLINE
        c.drawCircle(cx, cy, r, line)
        val inner = r - context.dp(if (diameterDp > 50) 6.5f else 4.5f)
        c.drawCircle(cx, cy, inner, disk)
        line.color = 0xAA1A0603.toInt(); line.strokeWidth = context.dp(1.5f)
        c.drawCircle(cx, cy, inner, line)
        line.color = 0x55F2C27A; line.strokeWidth = context.dp(1f)
        c.drawCircle(cx, cy, r - context.dp(1.5f), line)
        line.color = 0x8CFFF2C6.toInt()
        line.strokeWidth = context.dp(1.6f)
        val edge = r - context.dp(3f)
        c.drawArc(cx - edge, cy - edge, cx + edge, cy + edge, 203f, 61f, false, line)
        icons.draw(c, icon, cx, cy, inner * 1.3f, Pal.CREAM_GOLD)
        if (flash < 1f) {
            line.strokeWidth = context.dp(3f)
            line.color = 0xFF43FFE0.toInt()
            line.alpha = ((1f - flash) * 255).toInt()
            c.drawCircle(cx, cy, r + context.dp(1f), line)
            line.color = Pal.CREAM_GOLD
            line.alpha = ((1f - flash) * 255).toInt()
            c.drawCircle(cx, cy, inner, line)
        }
        c.restore()
        if (label != null) c.drawText(label, cx, height - context.dp(6f), text)
    }

    fun feedback(success: Boolean) {
        val now = AnimationUtils.currentAnimationTimeMillis()
        if (success) flashStart = now else shakeStart = now
        invalidate()
    }

    private fun inside(x: Float, y: Float, extra: Float): Boolean {
        val dx = x - cx
        val dy = y - cy
        val radius = d / 2 + context.dp(extra)
        return dx * dx + dy * dy <= radius * radius
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            if (!inside(e.x, e.y, 2f)) return false
            if (guarded && e.eventTime < acceptAfter) return true
            pointer = e.getPointerId(0)
            pressStart = e.eventTime
            invalidate()
            return true
        }
        if (pointer < 0) return true
        val i = e.findPointerIndex(pointer)
        var valid = i >= 0 && e.actionMasked != MotionEvent.ACTION_CANCEL &&
            e.actionMasked != MotionEvent.ACTION_POINTER_DOWN && inside(e.getX(i), e.getY(i), 12f)
        if (valid) for (h in 0 until e.historySize) {
            if (!inside(e.getHistoricalX(i, h), e.getHistoricalY(i, h), 12f)) { valid = false; break }
        }
        if (!valid || e.actionMasked == MotionEvent.ACTION_UP) {
            pointer = -1
            invalidate()
            if (valid && (!guarded || e.eventTime - pressStart <= 1500)) performClick()
        }
        return true
    }
}

/** Big pill button for overlays: icon + bilingual label. Primary = green with gold rim. */
@SuppressLint("ViewConstructor")
class PillButton(context: Context, var icon: Icon, label: String, private val primary: Boolean, private val heightDp: Float) : View(context) {
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (primary) 0xFFFFFBEA.toInt() else Pal.CREAM
        typeface = Typeface.DEFAULT_BOLD
        textSize = context.dp(if (primary) 22f else 18f)
    }
    private val r = RectF()
    private var first = label
    private var second = ""
    var label = label
        set(value) {
            field = value
            contentDescription = value
            first = value.substringBefore('\n')
            second = value.substringAfter('\n', "")
            text.textSize = context.dp(if (second.isEmpty()) 18f else 16f)
            invalidate()
        }
    var dimmed = false
        set(v) { field = v; invalidate() }

    init { isClickable = true; contentDescription = label }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), context.dp(heightDp + 6f).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val hh = context.dp(heightDp)
        body.shader = if (primary) LinearGradient(0f, 0f, 0f, hh, intArrayOf(0xFF52C877.toInt(), Pal.GREEN_TOP, Pal.GREEN_BOTTOM), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        else LinearGradient(0f, 0f, 0f, hh, intArrayOf(Pal.WOOD_LIGHT, Pal.WOOD_DARK, Pal.WOOD_DEEP), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val hh = context.dp(heightDp)
        val rad = hh / 2f
        r.set(0f, context.dp(4f), width.toFloat(), hh + context.dp(4f))
        c.drawRoundRect(r, rad, rad, shadow)
        r.set(0f, 0f, width.toFloat(), hh)
        c.drawRoundRect(r, rad, rad, body)
        rim.strokeWidth = context.dp(if (primary) 3f else 2f)
        rim.color = if (primary) Pal.GOLD else Pal.OUTLINE
        r.inset(rim.strokeWidth / 2f, rim.strokeWidth / 2f)
        c.drawRoundRect(r, rad, rad, rim)
        val iconSize = hh * 0.62f
        val tw = maxOf(text.measureText(first), text.measureText(second))
        val total = iconSize + context.dp(10f) + tw
        val x0 = (width - total) / 2f
        Icons.draw(c, icon, x0 + iconSize / 2f, hh / 2f, iconSize, if (primary) 0xFFFFFBEA.toInt() else Pal.CREAM_GOLD)
        text.textAlign = Paint.Align.CENTER
        val x = x0 + iconSize + context.dp(10f) + tw / 2f
        val y = hh / 2f - (text.ascent() + text.descent()) / 2f
        if (second.isEmpty()) c.drawText(first, x, y, text) else {
            c.drawText(first, x, y - context.dp(10f), text)
            c.drawText(second, x, y + context.dp(10f), text)
        }
        if (dimmed) { shadow.color = 0x88000000.toInt(); c.drawRoundRect(r, rad, rad, shadow); shadow.color = 0x66000000 }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(0.96f).scaleY(0.96f).setDuration(70).start()
            MotionEvent.ACTION_UP -> {
                animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) performClick()
            }
            MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(110).start()
        }
        return true
    }
}

/** Walnut frame with a warm mahogany panel. */
class WoodCardDrawable(private val density: Float) : Drawable() {
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG)
    private val panel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x77000000 }
    private val r = RectF()

    override fun onBoundsChange(b: android.graphics.Rect) {
        frame.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
            intArrayOf(Pal.WOOD_LIGHT, Pal.WOOD, Pal.WOOD_DARK, Pal.WOOD_DEEP), floatArrayOf(0f, 0.12f, 0.8f, 1f), Shader.TileMode.CLAMP)
        panel.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
            intArrayOf(0xFF5A2615.toInt(), 0xFF45190D.toInt(), 0xFF35120A.toInt()), null, Shader.TileMode.CLAMP)
    }

    override fun draw(c: Canvas) {
        val b = bounds
        val rad = 22 * density
        r.set(b.left.toFloat(), b.top + 6 * density, b.right.toFloat(), b.bottom.toFloat())
        c.drawRoundRect(r, rad, rad, shadow)
        r.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom - 6 * density)
        c.drawRoundRect(r, rad, rad, frame)
        line.color = Pal.OUTLINE; line.strokeWidth = 1.5f * density
        c.drawRoundRect(r, rad, rad, line)
        r.inset(9 * density, 9 * density)
        c.drawRoundRect(r, rad * 0.7f, rad * 0.7f, panel)
        line.color = 0x88F2C27A.toInt(); line.strokeWidth = 1.2f * density
        c.drawRoundRect(r, rad * 0.7f, rad * 0.7f, line)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Rounded wooden pill behind the level text. */
class BadgeDrawable(private val density: Float) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val r = RectF()
    override fun onBoundsChange(b: android.graphics.Rect) {
        p.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), 0xCC4A1D10.toInt(), 0xCC2E0F07.toInt(), Shader.TileMode.CLAMP)
    }
    override fun draw(c: Canvas) {
        r.set(bounds)
        val rad = r.height() / 2f
        c.drawRoundRect(r, rad, rad, p)
        line.color = 0x99C48342.toInt(); line.strokeWidth = 1.2f * density
        r.inset(0.6f * density, 0.6f * density)
        c.drawRoundRect(r, rad, rad, line)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Three big gold stars for the level-complete card. */
class StarsView(context: Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val paths = Array(3) { Path() }
    private var start = 0L

    fun celebrate() {
        start = AnimationUtils.currentAnimationTimeMillis()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), context.dp(92f).toInt())

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val big = min(h * 0.43f, w * 0.15f)
        for (i in paths.indices) {
            val r = if (i == 1) big else big * 0.72f
            paths[i].reset()
            Icons.star(paths[i], 0f, 0f, r, r * 0.45f)
        }
        fill.shader = LinearGradient(0f, -big, 0f, big, 0xFFFFF1A6.toInt(), 0xFFF2A81C.toInt(), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val age = AnimationUtils.currentAnimationTimeMillis() - start
        for (i in paths.indices) {
            val t = clamp01((age - i * 135) / 280f) - 1f
            val scale = 1 + 2.6f * t * t * t + 1.6f * t * t
            c.save()
            c.translate(width * (0.2f + i * 0.3f), height * (if (i == 1) 0.5f else 0.59f))
            c.scale(scale, scale)
            c.drawPath(paths[i], fill)
            line.color = 0xFF9A5D10.toInt(); line.strokeWidth = context.dp(2f)
            c.drawPath(paths[i], line)
            c.restore()
        }
        if (age < 550) postInvalidateOnAnimation()
    }
}

/** Full-screen scrim + centred wooden card; lives in the activity's view hierarchy (no Dialog window). */
class Overlay(context: Context, private val onHidden: () -> Unit) : FrameLayout(context) {
    val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = WoodCardDrawable(resources.displayMetrics.density)
        val p = context.dp(26f).toInt()
        setPadding(p, p, p, p + context.dp(6f).toInt())
        isClickable = true // taps on the card itself never fall through to the scrim
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    init {
        setBackgroundColor(0x99061A10.toInt())
        isClickable = true // swallow touches meant for the board
        visibility = GONE
        addView(card, LayoutParams(context.dp(320f).toInt(), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    fun title(text: String, sizeSp: Float = 24f): TextView = TextView(context).apply {
        this.text = text
        setTextColor(Pal.CREAM_GOLD)
        textSize = sizeSp
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
    }.also { card.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = context.dp(12f).toInt() }) }

    fun add(v: View, topMarginDp: Float = 12f) {
        card.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(topMarginDp).toInt()
        })
    }

    fun show() {
        if (visibility == VISIBLE) return
        visibility = VISIBLE
        card.alpha = 0f
        card.scaleX = 0.9f; card.scaleY = 0.9f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start()
    }

    fun hide() {
        if (visibility != VISIBLE) return
        card.animate().alpha(0f).setDuration(140).withEndAction { visibility = INVISIBLE; onHidden() }.start()
    }

    val isShowing get() = visibility == VISIBLE
}
