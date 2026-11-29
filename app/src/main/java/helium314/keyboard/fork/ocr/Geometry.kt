// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Fork: four corners of a text box in image pixels, clockwise from the top left as the text reads:
 * top left, top right, bottom right, bottom left. A tilted photo gives a tilted quad.
 */
class Quad(val points: FloatArray) {
    init { require(points.size == 8) }

    fun x(i: Int) = points[2 * i]
    fun y(i: Int) = points[2 * i + 1]

    /** Along the text, from the left edge to the right edge. */
    val width get() = max(dist(0, 1), dist(3, 2))
    /** Across the text, from the top edge to the bottom edge. */
    val height get() = max(dist(0, 3), dist(1, 2))
    val centerX get() = (x(0) + x(1) + x(2) + x(3)) / 4
    val centerY get() = (y(0) + y(1) + y(2) + y(3)) / 4
    /** The direction the text runs, in radians; 0 is level. */
    val angle get() = atan2(y(1) - y(0), x(1) - x(0))
    val left get() = min(min(x(0), x(1)), min(x(2), x(3)))
    val right get() = max(max(x(0), x(1)), max(x(2), x(3)))
    val top get() = min(min(y(0), y(1)), min(y(2), y(3)))
    val bottom get() = max(max(y(0), y(1)), max(y(2), y(3)))

    private fun dist(a: Int, b: Int) = hypot(x(a) - x(b), y(a) - y(b))

    /** The part of this quad from [from] to [to] along the text, both fractions of the width. */
    fun slice(from: Float, to: Float): Quad {
        fun lerp(a: Int, b: Int, t: Float, axis: Int) = points[2 * a + axis] + (points[2 * b + axis] - points[2 * a + axis]) * t
        return Quad(floatArrayOf(
            lerp(0, 1, from, 0), lerp(0, 1, from, 1), lerp(0, 1, to, 0), lerp(0, 1, to, 1),
            lerp(3, 2, to, 0), lerp(3, 2, to, 1), lerp(3, 2, from, 0), lerp(3, 2, from, 1),
        ))
    }

    /**
     * How well ([px], [py]) points at this quad, lower is better: the distance to its edge, plus how far
     * off its middle line the point is, so where lines touch, the line under the finger wins.
     */
    fun touchDistance(px: Float, py: Float): Float {
        val along = hypot(x(1) - x(0), y(1) - y(0)).takeIf { it > 0 } ?: return distanceTo(px, py)
        // the normal to the text direction, through the center
        val nx = -(y(1) - y(0)) / along
        val ny = (x(1) - x(0)) / along
        val offCenter = kotlin.math.abs((px - centerX) * nx + (py - centerY) * ny)
        return distanceTo(px, py) + offCenter * 0.5f
    }

    /** Distance from ([px], [py]) to this quad, 0 inside it. */
    fun distanceTo(px: Float, py: Float): Float {
        if (contains(px, py)) return 0f
        var best = Float.MAX_VALUE
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            best = min(best, segmentDistance(px, py, x(i), y(i), x(j), y(j)))
        }
        return best
    }

    fun contains(px: Float, py: Float): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            val cross = (x(j) - x(i)) * (py - y(i)) - (y(j) - y(i)) * (px - x(i))
            val s = if (cross > 0) 1 else if (cross < 0) -1 else 0
            if (s != 0) {
                if (sign != 0 && s != sign) return false
                sign = s
            }
        }
        return true
    }

    private fun segmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val len = dx * dx + dy * dy
        val t = if (len == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / len).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    fun scaled(sx: Float, sy: Float) = Quad(FloatArray(8) { if (it % 2 == 0) points[it] * sx else points[it] * sy })

    /** This quad grown by [by] pixels on every side, along its own axes. */
    fun grown(by: Float): Quad {
        val along = hypot(x(1) - x(0), y(1) - y(0)).takeIf { it > 0 } ?: 1f
        val across = hypot(x(3) - x(0), y(3) - y(0)).takeIf { it > 0 } ?: 1f
        val ux = (x(1) - x(0)) / along * by
        val uy = (y(1) - y(0)) / along * by
        val vx = (x(3) - x(0)) / across * by
        val vy = (y(3) - y(0)) / across * by
        return Quad(floatArrayOf(
            x(0) - ux - vx, y(0) - uy - vy, x(1) + ux - vx, y(1) + uy - vy,
            x(2) + ux + vx, y(2) + uy + vy, x(3) - ux + vx, y(3) - uy + vy,
        ))
    }

    /** This quad as a closed path, for drawing and clipping. */
    fun toPath(path: android.graphics.Path = android.graphics.Path()) = path.apply {
        reset()
        moveTo(x(0), y(0)); lineTo(x(1), y(1)); lineTo(x(2), y(2)); lineTo(x(3), y(3)); close()
    }

    /** This quad with every point mapped through [matrix]. */
    fun mapped(matrix: android.graphics.Matrix) = Quad(points.copyOf().also { matrix.mapPoints(it) })
}

/** Fork: the geometry the text detector needs, in plain Kotlin so it runs in unit tests. */
object Geometry {
    /** Convex hull of the points in [xs] and [ys] (Andrew's monotone chain), counterclockwise in image coordinates. */
    fun hull(xs: FloatArray, ys: FloatArray, n: Int = xs.size): List<Pair<Float, Float>> {
        val pts = (0 until n).map { xs[it] to ys[it] }.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        if (pts.size < 3) return pts
        fun cross(o: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>) =
            (a.first - o.first) * (b.second - o.second) - (a.second - o.second) * (b.first - o.first)
        val lower = ArrayList<Pair<Float, Float>>()
        for (p in pts) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower.last(), p) <= 0) lower.removeAt(lower.lastIndex)
            lower += p
        }
        val upper = ArrayList<Pair<Float, Float>>()
        for (p in pts.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper.last(), p) <= 0) upper.removeAt(upper.lastIndex)
            upper += p
        }
        return lower.dropLast(1) + upper.dropLast(1)
    }

    /**
     * The smallest rotated rectangle around [hull], grown by [grow] pixels on every side, as a [Quad]
     * whose first edge runs along the long side, left to right.
     */
    fun minAreaRect(hull: List<Pair<Float, Float>>, grow: Float = 0f): Quad? {
        if (hull.isEmpty()) return null
        var bestArea = Float.MAX_VALUE
        var ux = 1f; var uy = 0f
        var a0 = 0f; var a1 = 0f; var b0 = 0f; var b1 = 0f
        val edges = if (hull.size < 3) listOf(1f to 0f) else hull.indices.map {
            val p = hull[it]
            val q = hull[(it + 1) % hull.size]
            q.first - p.first to q.second - p.second
        }
        for ((ex, ey) in edges) {
            val len = hypot(ex, ey)
            if (len == 0f) continue
            val cx = ex / len
            val cy = ey / len
            var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE; var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
            for ((px, py) in hull) {
                val u = px * cx + py * cy
                val v = -px * cy + py * cx
                minU = min(minU, u); maxU = max(maxU, u); minV = min(minV, v); maxV = max(maxV, v)
            }
            val area = (maxU - minU) * (maxV - minV)
            if (area < bestArea) {
                bestArea = area
                ux = cx; uy = cy; a0 = minU; a1 = maxU; b0 = minV; b1 = maxV
            }
        }
        // u runs along the first axis, v across; make u the long side, pointing right, and v point down
        var hw = (a1 - a0) / 2 + grow
        var hh = (b1 - b0) / 2 + grow
        val cu = (a0 + a1) / 2
        val cv = (b0 + b1) / 2
        val cx = cu * ux - cv * uy
        val cy = cu * uy + cv * ux
        var dx = ux; var dy = uy
        if (hh > hw) {
            val t = hw; hw = hh; hh = t
            dx = -uy; dy = ux
        }
        if (dx < 0 || (dx == 0f && dy < 0)) { dx = -dx; dy = -dy }
        var nx = -dy; var ny = dx
        if (ny < 0) { nx = -nx; ny = -ny }
        return Quad(floatArrayOf(
            cx - dx * hw - nx * hh, cy - dy * hw - ny * hh,
            cx + dx * hw - nx * hh, cy + dy * hw - ny * hh,
            cx + dx * hw + nx * hh, cy + dy * hw + ny * hh,
            cx - dx * hw + nx * hh, cy - dy * hw + ny * hh,
        ))
    }

    /** How far DB text detection grows a box: its area times [ratio], over its perimeter. */
    fun unclipDistance(width: Float, height: Float, ratio: Float) = width * height * ratio / (2 * (width + height))

    /**
     * Groups items into rows in reading order, in the text's own frame: the page is turned by the
     * median text angle first, so a tilted photo still reads top to bottom, and a row reads left to right.
     */
    fun <T> readingOrder(items: List<T>, quad: (T) -> Quad): List<List<T>> {
        if (items.isEmpty()) return emptyList()
        val angle = items.map { quad(it).angle }.sorted().let { it[it.size / 2] }
        val c = cos(-angle)
        val s = sin(-angle)
        class Placed(val item: T, val along: Float, val down: Float, val height: Float)
        val placed = items.map {
            val q = quad(it)
            Placed(it, q.centerX * c - q.centerY * s, q.centerX * s + q.centerY * c, q.height)
        }.sortedBy { it.down }
        val used = BooleanArray(placed.size)
        val rows = ArrayList<List<T>>()
        for (i in placed.indices) {
            if (used[i]) continue
            used[i] = true
            val row = arrayListOf(placed[i])
            for (j in i + 1 until placed.size) {
                if (!used[j] && kotlin.math.abs(placed[j].down - placed[i].down) < min(placed[i].height, placed[j].height) * 0.5f) {
                    row += placed[j]
                    used[j] = true
                }
            }
            rows += row.sortedBy { it.along }.map { it.item }
        }
        return rows
    }

    /** The narrowest of [widths] (ascending) that holds [width], else the widest. */
    fun bucket(width: Int, widths: IntArray) = widths.firstOrNull { it >= width } ?: widths.last()

    fun ceilDiv(a: Int, b: Int) = ceil(a.toFloat() / b).toInt()
}
