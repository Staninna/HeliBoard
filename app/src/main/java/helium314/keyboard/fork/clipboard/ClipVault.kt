// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.clipboard

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.View
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.R
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.preferences.SliderPreference

/**
 * Fork: clipboard history with a longer memory behind a lock.
 *
 * Clips younger than upstream's retention time show as before. Older ones are no longer deleted:
 * they are kept for a few days and hidden in the clipboard panel until the user unlocks them with
 * a fingerprint (or the screen lock). An unlock lasts until the keyboard closes.
 *
 * While the panel is open, [Session] is the list it shows: upstream's adapter asks it for positions
 * and clips, and the database's change notifications go through it, so hidden clips never reach
 * the RecyclerView.
 */
object ClipVault {
    const val PREF_DAYS = "fork_clipboard_locked_days"
    const val DEFAULT_DAYS = 3
    const val MAX_DAYS = 14
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    /** Upstream's "no limit" retention: nothing ages out, so nothing gets locked. */
    private const val NO_LIMIT_MINUTES = 120L
    /** An unlock the user never gets to see (the keyboard didn't come back) runs out after this. */
    internal const val UNSEEN_UNLOCK_MS = 30_000L
    /** The keyboard reloads more than once on the way back from the prompt; the clipboard reopens after each for this long. */
    private const val REOPEN_MS = 3000L

    internal var clock: () -> Long = { SystemClock.elapsedRealtime() }
    internal var wallClock: () -> Long = { System.currentTimeMillis() }

    // ---- the lock ----------------------------------------------------------------------------

    private var unlockedAt = -1L
    private var seenSinceUnlock = false
    private var reopenUntil = 0L
    private var lastUnlockRequest = -REOPEN_MS

    val isUnlocked get() = unlockedAt >= 0 && (seenSinceUnlock || clock() - unlockedAt < UNSEEN_UNLOCK_MS)

    /** The prompt succeeded. */
    fun onUnlocked() {
        unlockedAt = clock()
        seenSinceUnlock = false
        session?.reveal()
    }

    /** The lock button, and closing the keyboard after an unlock. */
    fun lock() {
        val wasUnlocked = unlockedAt >= 0
        unlockedAt = -1
        seenSinceUnlock = false
        if (wasUnlocked) session?.hide()
    }

    @JvmStatic
    fun onKeyboardShown() {
        if (isUnlocked) seenSinceUnlock = true
    }

    /**
     * The keyboard closed. An unlock the user has seen ends here. One not seen yet stays: the
     * keyboard also closes while the prompt opens, and with face unlock that can come after the unlock.
     */
    @JvmStatic
    fun onKeyboardHidden() {
        if (unlockedAt >= 0 && (seenSinceUnlock || !isUnlocked)) lock()
    }

    /** The unlock screen closed, with or without an unlock: bring the clipboard back. */
    fun onPromptClosed() {
        reopenUntil = clock() + REOPEN_MS
    }

    /** Called on every switch to the main keyboard (see ForkPanels). True when the clipboard should open instead. */
    fun reopenPending() = clock() < reopenUntil

    fun reopenClipboard() {
        val switcher = KeyboardSwitcher.getInstance()
        if (switcher.isShowingClipboardHistory || Settings.getValues()?.mClipboardHistoryEnabled != true) return
        switcher.setClipboardKeyboard()
    }

    /** Opens the prompt, or the screen lock settings when there is no screen lock to check. */
    internal fun requestUnlock(context: Context) {
        if (clock() - lastUnlockRequest < 1000) return // a double tap opens one prompt
        lastUnlockRequest = clock()
        val intent = if (hasScreenLock(context)) Intent(context, UnlockActivity::class.java)
            else Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)
        runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }

    internal fun hasScreenLock(context: Context) =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    // ---- how long clips stay -----------------------------------------------------------------

    fun days(prefs: SharedPreferences) = prefs.getInt(PREF_DAYS, DEFAULT_DAYS).coerceIn(0, MAX_DAYS)

    /** The app's preferences, for the database which has no context. Set when the clipboard history starts. */
    private var prefs: SharedPreferences? = null

    @JvmStatic
    fun remember(context: Context) {
        prefs = context.prefs()
    }

    private val retentionMinutes get() = Settings.getValues()?.mClipboardHistoryRetentionTime ?: (NO_LIMIT_MINUTES + 1)

    /** Whether clips past the retention time are kept behind the lock. */
    val isOn get() = retentionMinutes <= NO_LIMIT_MINUTES && (prefs?.let(::days) ?: 0) > 0

    /**
     * Clips older than this (wall clock) are deleted; the database calls it instead of using its own
     * cut-off. Before the setting can be read nothing goes, so a longer setting never loses clips.
     */
    @JvmStatic
    fun deleteBefore(retentionMinutes: Long): Long {
        val days = prefs?.let(::days) ?: return Long.MIN_VALUE
        return deleteBefore(wallClock(), retentionMinutes, days)
    }

    internal fun deleteBefore(now: Long, retentionMinutes: Long, days: Int) =
        now - if (days > 0) days * DAY_MS else retentionMinutes * 60_000L

    // ---- the list the panel shows ------------------------------------------------------------

    private var session: Session? = null

    /** The panel is about to open, right after old clips were cleared: decide which clips it shows. */
    @JvmStatic
    fun onPrepare(dao: ClipboardDao?) {
        dao ?: return
        if (isUnlocked) seenSinceUnlock = true
        session = Session(dao).apply {
            lockOlder()
            visible = target()
        }
    }

    /** Wraps the panel's listener, so database positions turn into shown positions. Null closes the panel. */
    @JvmStatic
    fun wrap(listener: ClipboardDao.Listener?): ClipboardDao.Listener? {
        val s = session ?: return listener
        if (listener == null) {
            session = null
            return null
        }
        s.listener = listener
        return object : ClipboardDao.Listener {
            override fun onClipInserted(position: Int) = s.fromDatabase(null)
            override fun onClipsRemoved(position: Int, count: Int) = s.fromDatabase(null)
            override fun onClipMoved(oldPosition: Int, newPosition: Int) =
                s.fromDatabase(s.dao.getAll().getOrNull(newPosition)?.id)
        }
    }

    @JvmStatic
    fun size(dao: ClipboardDao?): Int = session?.visible?.size ?: dao?.count() ?: 0

    @JvmStatic
    fun entryAt(dao: ClipboardDao?, position: Int): ClipboardHistoryEntry? {
        val s = session ?: return dao?.getAll()?.getOrNull(position)
        val id = s.visible.getOrNull(position) ?: return null
        return s.dao.getAll().firstOrNull { it.id == id }
    }

    /** The user swiped the clip at [position] away; returns its database position. RecyclerView animates it itself. */
    @JvmStatic
    fun removeAt(position: Int): Int {
        val s = session ?: return position
        val id = s.visible.removeAt(position)
        s.pill?.update()
        return s.dao.getAll().indexOfFirst { it.id == id }
    }

    /** The database was sorted again; upstream then redraws the whole list. */
    @JvmStatic
    fun resync() {
        session?.let { it.visible = it.target() }
    }

    /** The panel opened: put the unlock button in it. */
    @JvmStatic
    fun attach(panel: View) {
        remember(panel.context)
        val s = session ?: return
        val list = panel.findViewById<RecyclerView>(R.id.clipboard_list) ?: return
        s.list = list
        s.pill = VaultPill.on(list)
        s.pill?.update()
    }

    /** What the unlock button shows. */
    internal enum class PillState { HIDDEN, LOCKED, NEEDS_SCREEN_LOCK, UNLOCKED }

    internal class PillInfo(val state: PillState, val count: Int, val nothingRecent: Boolean)

    internal fun pillInfo(context: Context): PillInfo {
        val s = session ?: return PillInfo(PillState.HIDDEN, 0, false)
        val locked = s.locked.size
        val state = when {
            !isOn -> PillState.HIDDEN
            locked > 0 -> if (hasScreenLock(context)) PillState.LOCKED else PillState.NEEDS_SCREEN_LOCK
            isUnlocked && s.olderShown() > 0 -> PillState.UNLOCKED
            else -> PillState.HIDDEN
        }
        return PillInfo(state, locked, s.visible.isEmpty() && locked > 0)
    }

    internal class Session(val dao: ClipboardDao) {
        var listener: ClipboardDao.Listener? = null
        var list: RecyclerView? = null
        var pill: VaultPill? = null
        val locked = HashSet<Long>()
        var visible = mutableListOf<Long>()
        /** Clips older than this are the older ones. Fixed while the panel is open, so clips don't vanish while looking at them. */
        private var threshold = cutOff()

        private fun cutOff() = wallClock() - retentionMinutes * 60_000L

        private fun isOlder(clip: ClipboardHistoryEntry) = !clip.isPinned && clip.timeStamp < threshold

        fun lockOlder() {
            locked.clear()
            if (isOn && !isUnlocked) dao.getAll().filter(::isOlder).mapTo(locked) { it.id }
        }

        fun target() = dao.getAll().filter { it.id !in locked }.mapTo(mutableListOf()) { it.id }

        fun olderShown() = dao.getAll().count { it.id !in locked && isOlder(it) }

        /** The database changed: tell upstream's panel what happened to the clips it shows. */
        fun fromDatabase(moved: Long?) {
            // a locked clip that was deleted, pinned, or copied again (and so is new again) is no longer locked
            val byId = dao.getAll().associateBy { it.id }
            locked.removeAll { id -> byId[id]?.let { !isOlder(it) } ?: true }
            val new = target()
            val ops = ClipDiff.diff(visible, new, moved)
            visible = new
            val l = listener ?: return
            for (op in ops) when (op) {
                is ListOp.Remove -> l.onClipsRemoved(op.at, 1)
                is ListOp.Insert -> l.onClipInserted(op.at)
                is ListOp.Move -> l.onClipMoved(op.from, op.to)
            }
            pill?.update()
        }

        fun reveal() {
            locked.clear()
            show(scrollToFirstInsert = true)
        }

        fun hide() {
            threshold = cutOff()
            lockOlder()
            show(scrollToFirstInsert = false)
        }

        /** Our own change, not the database's: notify the adapter directly, without upstream scrolling to every clip. */
        private fun show(scrollToFirstInsert: Boolean) {
            val new = target()
            val ops = ClipDiff.diff(visible, new)
            visible = new
            val adapter = list?.adapter
            if (adapter != null) for (op in ops) when (op) {
                is ListOp.Remove -> adapter.notifyItemRemoved(op.at)
                is ListOp.Insert -> adapter.notifyItemInserted(op.at)
                is ListOp.Move -> adapter.notifyItemMoved(op.from, op.to)
            }
            val first = ops.firstNotNullOfOrNull { (it as? ListOp.Insert)?.at }
            if (scrollToFirstInsert && first != null) list?.post { list?.smoothScrollToPosition(first) }
            pill?.update(revealed = scrollToFirstInsert && first != null)
        }
    }

    // ---- the setting -------------------------------------------------------------------------

    /** Shown below upstream's retention time, unless that is "no limit". */
    @JvmStatic
    fun settingKey(prefs: SharedPreferences, clipboardHistoryEnabled: Boolean): String? {
        val retention = prefs.getInt(Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME, Defaults.PREF_CLIPBOARD_HISTORY_RETENTION_TIME)
        return if (clipboardHistoryEnabled && retention <= NO_LIMIT_MINUTES) PREF_DAYS else null
    }

    @JvmStatic
    fun setting(context: Context) = Setting(context, PREF_DAYS, R.string.fork_clip_vault_setting) { setting ->
        val ctx = LocalContext.current
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = DEFAULT_DAYS,
            description = {
                if (it <= 0) stringResource(R.string.fork_clip_vault_off)
                else pluralStringResource(R.plurals.fork_clip_vault_days, it, it)
            },
            range = 0f..MAX_DAYS.toFloat(),
            asks = true, // fewer days delete clips
        ) {
            remember(ctx)
            ClipboardDao.getInstance(ctx)?.clearOldClips(true)
        }
    }
}
