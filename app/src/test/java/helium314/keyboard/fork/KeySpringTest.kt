// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KeySpringTest {
    private fun Spring.path() = (0..100).map { getInterpolation(it / 100f) }

    @Test fun aSpringStartsAtZeroAndEndsAtOne() {
        for (spring in listOf(Spring(0.6, 800.0), Spring(1.0, 3800.0), Spring(1.0, 300.0))) {
            assertEquals(0f, spring.getInterpolation(0f), 0.001f)
            assertEquals(1f, spring.getInterpolation(1f))
            assertEquals(1f, spring.getInterpolation(0.99f), 0.02f) // no jump at the end
        }
    }

    @Test fun movementBouncesAndAFadeDoesNot() {
        assertTrue(Spring(0.6, 800.0).path().max() in 1.05f..1.15f)
        assertTrue(Spring(1.0, 3800.0).path().all { it in 0f..1f }) // alpha can't go past its end
    }

    @Test fun itIsOverBeforeItGetsInTheWay() {
        assertTrue(Spring(0.6, 800.0).duration in 200..350)
        assertTrue(Spring(1.0, 3800.0).duration < 130)
    }
}
