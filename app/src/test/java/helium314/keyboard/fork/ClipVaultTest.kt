// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import helium314.keyboard.fork.clipboard.ClipDiff
import helium314.keyboard.fork.clipboard.ClipVault
import helium314.keyboard.fork.clipboard.ListOp
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClipVaultTest {
    private var now = 1_000_000L

    @BeforeTest fun fakeClock() {
        ClipVault.clock = { now }
        ClipVault.lock()
    }

    @AfterTest fun relock() = ClipVault.lock()

    private fun check(old: List<Long>, new: List<Long>, moved: Long? = null): List<ListOp> {
        val ops = ClipDiff.diff(old, new, moved)
        assertEquals(new, ClipDiff.apply(old, new, ops), "ops $ops")
        return ops
    }

    @Test fun unlockingInsertsTheOlderClipsAtTheirPlace() {
        // pinned 1, recent 2 3, older 4 5, pinned 6 last
        assertEquals(listOf(ListOp.Insert(3), ListOp.Insert(4)), check(listOf(1L, 2, 3, 6), listOf(1L, 2, 3, 4, 5, 6)))
    }

    @Test fun lockingRemovesThemFromTheBack() {
        assertEquals(listOf(ListOp.Remove(4), ListOp.Remove(3)), check(listOf(1L, 2, 3, 4, 5, 6), listOf(1L, 2, 3, 6)))
    }

    @Test fun aPinnedClipMovesInOneStep() {
        // pinned last: pinning 2 moves it from the top to the end
        assertEquals(listOf(ListOp.Move(0, 3)), check(listOf(2L, 3, 4, 9), listOf(3L, 4, 9, 2), moved = 2))
    }

    @Test fun aNewClipIsOneInsert() {
        assertEquals(listOf(ListOp.Insert(1)), check(listOf(1L, 2, 3), listOf(1L, 7, 2, 3)))
    }

    @Test fun anyChangeTurnsIntoTheNewList() {
        val random = Random(42)
        repeat(2000) {
            val old = (1L..20L).filter { random.nextBoolean() }.shuffled(random)
            val new = (1L..20L).filter { random.nextBoolean() }.shuffled(random)
            check(old, new, old.randomOrNull(random))
        }
    }

    @Test fun olderClipsStayForTheSetDays() {
        val day = 24 * 60 * 60 * 1000L
        assertEquals(now - 3 * day, ClipVault.deleteBefore(now, 10, 3))
        assertEquals(now - 10 * 60_000L, ClipVault.deleteBefore(now, 10, 0)) // off: upstream's retention time
    }

    @Test fun anUnlockLastsUntilTheKeyboardClosesAfterShowingIt() {
        ClipVault.onUnlocked()
        ClipVault.onKeyboardShown()
        now += 10 * 60_000L
        assertTrue(ClipVault.isUnlocked)
        ClipVault.onKeyboardHidden()
        assertFalse(ClipVault.isUnlocked)
    }

    @Test fun theKeyboardClosingForThePromptKeepsTheUnlock() {
        ClipVault.onUnlocked() // face unlock can beat the keyboard closing
        ClipVault.onKeyboardHidden()
        assertTrue(ClipVault.isUnlocked)
    }

    @Test fun anUnlockNobodySawRunsOut() {
        ClipVault.onUnlocked()
        now += ClipVault.UNSEEN_UNLOCK_MS + 1
        assertFalse(ClipVault.isUnlocked)
        ClipVault.onKeyboardShown()
        assertFalse(ClipVault.isUnlocked)
    }

    @Test fun theClipboardReopensOnlyRightAfterThePrompt() {
        assertFalse(ClipVault.reopenPending())
        ClipVault.onPromptClosed()
        assertTrue(ClipVault.reopenPending())
        now += 5000
        assertFalse(ClipVault.reopenPending())
    }
}
