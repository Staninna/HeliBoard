// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import helium314.keyboard.fork.ocr.Ctc
import helium314.keyboard.fork.ocr.Geometry
import helium314.keyboard.fork.ocr.Ocr
import helium314.keyboard.fork.ocr.Quad
import helium314.keyboard.fork.ocr.TextDetector
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OcrTest {
    private fun box(left: Float, top: Float, right: Float, bottom: Float) = Quad(floatArrayOf(left, top, right, top, right, bottom, left, bottom))
    private fun word(text: String, line: Int) = Ocr.Word(text, line, box(0f, 0f, 1f, 1f))
    private val page = listOf(word("Opening", 0), word("hours", 0), word("Mon", 1), word("9:00", 1), word("17:00", 1))

    @Test fun joinsWordsOnALineWithSpaces() {
        assertEquals("Opening hours", Ocr.text(page, 0, 1))
    }

    @Test fun breaksTheLineBetweenLines() {
        assertEquals("hours\nMon 9:00", Ocr.text(page, 1, 3))
    }

    @Test fun insertAddsASpaceAfterAWord() {
        assertEquals(" Mon", Ocr.spaced("shop", "Mon"))
    }

    @Test fun insertAddsNoSpaceAtTheStartOrAfterOne() {
        assertEquals("Mon", Ocr.spaced(null, "Mon"))
        assertEquals("Mon", Ocr.spaced("", "Mon"))
        assertEquals("Mon", Ocr.spaced("shop ", "Mon"))
        assertEquals("Mon", Ocr.spaced("shop\n", "Mon"))
    }

    @Test fun aBackwardsDragGivesTheSameText() {
        assertEquals(Ocr.text(page, 1, 4), Ocr.text(page, 4, 1))
    }

    @Test fun oneWord() {
        assertEquals("9:00", Ocr.text(page, 3, 3))
    }

    @Test fun nothingReadIsEmpty() {
        assertEquals("", Ocr.text(emptyList(), 0, 0))
    }

    // CTC: classes are blank, the keys, then a space
    private val keys = listOf("a", "b", "c")
    private fun scores(vararg best: Int): FloatArray {
        val classes = keys.size + 2
        return FloatArray(best.size * classes) { if (it % classes == best[it / classes]) 0.9f else 0.01f }
    }

    @Test fun ctcMergesRepeatsAndDropsBlanks() {
        val line = Ctc.decode(scores(1, 1, 0, 1, 2, 0), 6, 5, 6, keys)
        assertEquals(listOf("aab"), line.words.map { it.text })
    }

    @Test fun ctcSplitsWordsOnTheSpaceClassAndKeepsTheirSteps() {
        val line = Ctc.decode(scores(1, 0, 2, 4, 4, 3, 0, 1), 8, 5, 8, keys)
        assertEquals(listOf("ab", "ca"), line.words.map { it.text })
        assertEquals(0, line.words[0].firstStep)
        assertEquals(2, line.words[0].lastStep)
        assertEquals(5, line.words[1].firstStep)
        assertEquals(7, line.words[1].lastStep)
    }

    @Test fun ctcIgnoresStepsThatOnlyReadPadding() {
        val line = Ctc.decode(scores(1, 2, 3, 3, 1), 5, 5, 2, keys)
        assertEquals(listOf("ab"), line.words.map { it.text })
    }

    @Test fun minAreaRectOfATiltedBlockFollowsTheTilt() {
        // a 100 x 20 block turned 10 degrees, as pixel corners
        val a = Math.toRadians(10.0)
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        for ((u, v) in listOf(0f to 0f, 100f to 0f, 100f to 20f, 0f to 20f)) {
            xs += (50 + u * cos(a) - v * sin(a)).toFloat()
            ys += (50 + u * sin(a) + v * cos(a)).toFloat()
        }
        val quad = Geometry.minAreaRect(Geometry.hull(xs.toFloatArray(), ys.toFloatArray()))!!
        assertEquals(100f, quad.width, 0.5f)
        assertEquals(20f, quad.height, 0.5f)
        assertEquals(10.0, Math.toDegrees(quad.angle.toDouble()), 0.5)
        // corners run clockwise from the top left as the text reads
        assertTrue(quad.x(0) < quad.x(1) && quad.y(3) > quad.y(0))
    }

    @Test fun detectorTurnsAMarkedBandIntoAGrownBox() {
        val size = 64
        val map = FloatArray(size * size)
        for (y in 20 until 28) for (x in 10 until 50) map[y * size + x] = 0.9f
        val boxes = TextDetector.boxes(map, size, size, size)
        assertEquals(1, boxes.size)
        val b = boxes[0]
        // the band is 40 x 8; DB grows it by area * 1.6 / perimeter = 5.3 on each side
        assertEquals(40f + 2 * 5.3f + 1, b.width, 1.5f)
        assertEquals(8f + 2 * 5.3f + 1, b.height, 1.5f)
    }

    @Test fun detectorDropsFaintAreasAndKeepsSeparateOnesApart() {
        val size = 64
        val map = FloatArray(size * size)
        for (y in 5 until 12) for (x in 5 until 30) map[y * size + x] = 0.9f // a line
        for (y in 30 until 37) for (x in 5 until 30) map[y * size + x] = 0.9f // another line
        for (y in 50 until 57) for (x in 5 until 30) map[y * size + x] = 0.4f // above the pixel threshold, below the box threshold
        assertEquals(2, TextDetector.boxes(map, size, size, size).size)
    }

    @Test fun detectorOnlyLooksAtTheImageNotTheLetterbox() {
        val size = 64
        val map = FloatArray(size * size)
        for (y in 40 until 48) for (x in 5 until 30) map[y * size + x] = 0.9f // in the padding below a 64 x 32 image
        assertEquals(0, TextDetector.boxes(map, size, size, 32).size)
    }

    @Test fun readingOrderGoesTopToBottomThenLeftToRight() {
        val items = listOf(box(200f, 100f, 300f, 120f), box(0f, 0f, 100f, 20f), box(0f, 100f, 100f, 120f), box(150f, 2f, 250f, 22f))
        val rows = Geometry.readingOrder(items) { it }
        assertEquals(2, rows.size)
        assertEquals(listOf(0f, 150f), rows[0].map { it.left })
        assertEquals(listOf(0f, 200f), rows[1].map { it.left })
    }

    @Test fun readingOrderHoldsOnATiltedPhoto() {
        // two lines of two boxes each, the whole page turned 12 degrees: the right box of the first line
        // sits lower on screen than the left box of the second line starts
        val a = Math.toRadians(12.0)
        fun turned(l: Float, t: Float, r: Float, b: Float): Quad {
            val p = floatArrayOf(l, t, r, t, r, b, l, b)
            return Quad(FloatArray(8) { i ->
                val x = p[i - i % 2]
                val y = p[i - i % 2 + 1]
                if (i % 2 == 0) (x * cos(a) - y * sin(a)).toFloat() else (x * sin(a) + y * cos(a)).toFloat()
            })
        }
        val line1 = listOf(turned(0f, 0f, 200f, 20f), turned(220f, 0f, 420f, 20f))
        val line2 = listOf(turned(0f, 40f, 200f, 60f), turned(220f, 40f, 420f, 60f))
        assertTrue(line1[1].centerY > line2[0].centerY) // so sorting by screen position alone would mix the lines
        val rows = Geometry.readingOrder(listOf(line2[1], line1[1], line2[0], line1[0])) { it }
        assertEquals(listOf(line1, line2), rows)
    }

    @Test fun aWordGetsItsSliceOfTheLine() {
        val line = box(0f, 0f, 400f, 40f)
        val slice = line.slice(0.25f, 0.5f)
        assertEquals(100f, slice.left, 0.01f)
        assertEquals(200f, slice.right, 0.01f)
        assertEquals(0f, slice.top, 0.01f)
        assertEquals(40f, slice.bottom, 0.01f)
    }

    @Test fun distanceToAQuadIsZeroInsideIt() {
        val q = box(10f, 10f, 50f, 30f)
        assertEquals(0f, q.distanceTo(20f, 20f))
        assertEquals(10f, q.distanceTo(60f, 20f), 0.01f)
        assertTrue(abs(q.distanceTo(0f, 0f) - 14.142f) < 0.01f)
    }

    @Test fun aPhotoGoesToTheDetectorShapeClosestToItsProportions() {
        val shapes = mapOf("h960w960" to (960 to 960), "h960w1920" to (960 to 1920), "h1920w960" to (1920 to 960), "h960w1440" to (960 to 1440))
        assertEquals("h960w1920", TextDetector.shape(3200, 1600, shapes)) // the camera panel
        assertEquals("h960w1920", TextDetector.shape(4000, 1500, shapes)) // wider still
        assertEquals("h1920w960", TextDetector.shape(1000, 2100, shapes)) // a page held upright
        assertEquals("h960w960", TextDetector.shape(800, 900, shapes))
        assertEquals("h960w1440", TextDetector.shape(1500, 1000, shapes))
    }

    @Test fun whereTwoLinesOverlapTheTouchGoesToTheLineUnderTheFinger() {
        // small print: the box of the line above reaches down over the top of this line's box
        val above = box(0f, 0f, 100f, 24f)
        val below = box(0f, 18f, 100f, 40f)
        val y = 22f // inside both, but nearer the middle of the lower line
        assertEquals(0f, above.distanceTo(50f, y))
        assertEquals(0f, below.distanceTo(50f, y))
        assertTrue(below.touchDistance(50f, y) < above.touchDistance(50f, y))
    }

    @Test fun aLinePicksTheNarrowestModelThatHoldsIt() {
        val widths = intArrayOf(160, 320, 640)
        assertEquals(160, Geometry.bucket(90, widths))
        assertEquals(320, Geometry.bucket(161, widths))
        assertEquals(640, Geometry.bucket(5000, widths))
    }
}
