// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

/**
 * Fork: reads the recognizer's output. The model gives a score for every character at each step along
 * the line; the best one per step, with repeats merged and blanks dropped, spells the line. The step
 * each character came from says where it sits, which is how words get their own boxes.
 */
object Ctc {
    /** A word in a line: its text, the first and last step it covers, and how sure the model was. */
    class Span(val text: String, val firstStep: Int, val lastStep: Int, val confidence: Float)

    class Line(val words: List<Span>, val confidence: Float)

    /**
     * [scores] holds [steps] rows of [classes] scores each (only the first [used] steps count; the rest
     * read padding). Class 0 is the blank, then [keys] in order, then a space.
     */
    fun decode(scores: FloatArray, steps: Int, classes: Int, used: Int, keys: List<String>): Line {
        val words = ArrayList<Span>()
        val word = StringBuilder()
        var wordFirst = -1
        var wordLast = -1
        var wordConfidence = 0f
        var wordChars = 0
        var lineConfidence = 0f
        var lineChars = 0
        var previous = -1

        fun endWord() {
            if (word.isNotEmpty()) words += Span(word.toString(), wordFirst, wordLast, wordConfidence / wordChars)
            word.clear()
            wordFirst = -1
            wordConfidence = 0f
            wordChars = 0
        }

        for (t in 0 until minOf(used, steps)) {
            var best = 0
            var bestScore = scores[t * classes]
            for (k in 1 until classes) {
                val s = scores[t * classes + k]
                if (s > bestScore) { best = k; bestScore = s }
            }
            if (best != previous && best != 0) {
                lineConfidence += bestScore
                lineChars++
                val char = keys.getOrNull(best - 1) ?: " " // past the keys is the space class
                if (char.isBlank()) {
                    endWord()
                } else {
                    if (wordFirst < 0) wordFirst = t
                    wordLast = t
                    word.append(char)
                    wordConfidence += bestScore
                    wordChars++
                }
            }
            previous = best
        }
        endWord()
        return Line(words, if (lineChars == 0) 0f else lineConfidence / lineChars)
    }
}
