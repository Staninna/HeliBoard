// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint

/** Fork: bitmap helpers for OCR. */
object Images {
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)

    /**
     * [source] scaled to [width] by [height]. Bilinear filtering alone skips pixels when shrinking a lot,
     * which breaks thin strokes, so it halves first until one bilinear step is left; each halving
     * averages four pixels.
     */
    fun scale(source: Bitmap, width: Int, height: Int): Bitmap {
        var current = source
        while (current.width >= width * 2 && current.height >= height * 2) {
            val half = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
            if (current !== source) current.recycle()
            current = half
        }
        if (current.width == width && current.height == height) return if (current === source) current.copy(Bitmap.Config.ARGB_8888, false) else current
        val out = Bitmap.createScaledBitmap(current, width, height, true)
        if (current !== source && current !== out) current.recycle()
        return out
    }

    /**
     * The [quad] of [source] cut out and straightened to [height] pixels high, as wide as it needs to be
     * to keep its proportions. Returns null for a degenerate quad.
     */
    fun straighten(source: Bitmap, quad: Quad, height: Int): Bitmap? {
        val w = quad.width
        val h = quad.height
        if (w < 1 || h < 1) return null
        // cut it out at the photo's own resolution (at most twice the target height), then scale down
        val cutH = h.coerceAtMost(height * 2f).coerceAtLeast(height.toFloat()).toInt()
        val cutW = (cutH * w / h).toInt().coerceAtLeast(1)
        val cut = Bitmap.createBitmap(cutW, cutH, Bitmap.Config.ARGB_8888)
        val matrix = Matrix()
        val dst = floatArrayOf(0f, 0f, cutW.toFloat(), 0f, cutW.toFloat(), cutH.toFloat(), 0f, cutH.toFloat())
        if (!matrix.setPolyToPoly(quad.points, 0, dst, 0, 4)) return null
        Canvas(cut).drawBitmap(source, matrix, filter)
        val outW = (height * w / h).toInt().coerceAtLeast(8)
        if (cutW == outW && cutH == height) return cut
        val out = Bitmap.createScaledBitmap(cut, outW, height, true)
        if (out !== cut) cut.recycle()
        return out
    }
}
