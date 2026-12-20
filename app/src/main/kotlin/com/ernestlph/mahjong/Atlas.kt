package com.ernestlph.mahjong

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.ernestlph.mahjong.core.Tiles

/**
 * One pre-rendered tile atlas (tools/build_atlas.py): 42 faces + the crimson face-down back
 * ([Tiles.BACK]), each lit and pre-dimmed, every cell holding face, 3D bevel and soft shadow.
 * Decoded straight into a HARDWARE bitmap so it lives in GPU memory and draws as a textured
 * quad; at 1:1 scale the result is pixel-exact.
 */
class Atlas private constructor(
    val bitmap: Bitmap,
    val faceW: Int,
    val faceH: Int,
    val depth: Int,
    val cellW: Int,
    val cellH: Int,
    val faceX: Int,
    val faceY: Int,
    private val cols: Int,
    /** sprites per state; the dimmed copy of sprite s is cell s + sprites */
    private val sprites: Int,
) {
    private val src = Rect()
    private val dst = RectF()

    /** Draws [sprite] with its face's top-left at ([left], [top]); [scale] 1 = pixel-exact. */
    fun draw(c: Canvas, sprite: Int, dim: Boolean, left: Float, top: Float, paint: Paint, scale: Float = 1f) {
        val k = sprite + if (dim) sprites else 0
        val sx = (k % cols) * cellW
        val sy = (k / cols) * cellH
        src.set(sx, sy, sx + cellW, sy + cellH)
        val l = left - faceX * scale
        val t = top - faceY * scale
        dst.set(l, t, l + cellW * scale, t + cellH * scale)
        c.drawBitmap(bitmap, src, dst, paint)
    }

    /**
     * Draws scaled independently in x and y about the face centre ([cx], [cy]): squash and
     * stretch, and the horizontal squeeze of a flip. No allocation.
     */
    fun drawScaled(c: Canvas, sprite: Int, dim: Boolean, cx: Float, cy: Float, paint: Paint, sx: Float, sy: Float) {
        val k = sprite + if (dim) sprites else 0
        val px = (k % cols) * cellW
        val py = (k / cols) * cellH
        src.set(px, py, px + cellW, py + cellH)
        val l = cx - (faceW / 2f + faceX) * sx
        val t = cy - (faceH / 2f + faceY) * sy
        dst.set(l, t, l + cellW * sx, t + cellH * sy)
        c.drawBitmap(bitmap, src, dst, paint)
    }

    /** Draws scaled about the face centre ([cx], [cy]). */
    fun drawCentered(c: Canvas, sprite: Int, dim: Boolean, cx: Float, cy: Float, paint: Paint, scale: Float) {
        draw(c, sprite, dim, cx - faceW * scale / 2f, cy - faceH * scale / 2f, paint, scale)
    }

    companion object {
        fun bitmap(assets: AssetManager, name: String): Bitmap {
            val src = ImageDecoder.createSource(assets, "atlas/$name")
            return ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
            }.also { it.prepareToDraw() }
        }

        fun load(assets: AssetManager, facePx: Int): Atlas {
            val meta = HashMap<String, Int>()
            assets.open("atlas/tiles_$facePx.txt").bufferedReader().useLines { lines ->
                for (l in lines) if ('=' in l) meta[l.substringBefore('=').trim()] = l.substringAfter('=').trim().toInt()
            }
            val bmp = bitmap(assets, "tiles_$facePx.png")
            return Atlas(
                bmp, meta.getValue("faceW"), meta.getValue("faceH"), meta.getValue("depth"),
                meta.getValue("cellW"), meta.getValue("cellH"), meta.getValue("faceX"), meta.getValue("faceY"),
                meta.getValue("cols"), meta["sprites"] ?: Tiles.ATLAS_SPRITES,
            )
        }

        /** Available board face sizes (px at 3.0x), largest first, and the tray size. */
        val BOARD_SIZES = intArrayOf(165, 147, 129)
        const val TRAY_SIZE = 123
    }
}
