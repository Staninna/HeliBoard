// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import java.lang.ref.WeakReference

/**
 * Fork: the Scan text tool. The keyboard opens [ScanTextActivity], which takes a photo and reads
 * it. Insert hands the text back here, and it goes into the field the scan started from once the
 * keyboard is back on that field. Text for another field, or older than five minutes, is dropped.
 */
object ScanText {
    private const val KEEP_MS = 5 * 60_000L
    /** The keyboard restarts its input state right after showing; insert once that's done. */
    private const val INSERT_DELAY_MS = 250L

    private var ime = WeakReference<InputMethodService>(null)
    private var shownField: String? = null
    private var scanField: String? = null
    private var pending: Pending? = null
    private val handler by lazy { Handler(Looper.getMainLooper()) }

    private class Pending(val text: String, val field: String, val until: Long)

    /** The Scan text key. */
    fun start() {
        val service = ime.get() ?: return
        scanField = shownField
        pending = null
        val intent = Intent(service, ScanTextActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { service.startActivity(intent) }
    }

    /** Insert on the scan screen: [text] goes into the field the scan started from. */
    fun insertLater(text: String) {
        val field = scanField ?: return
        pending = Pending(text, field, SystemClock.elapsedRealtime() + KEEP_MS)
    }

    fun onShown(service: InputMethodService, info: EditorInfo?) {
        ime = WeakReference(service)
        val field = key(info)
        shownField = field
        val scan = pending?.takeIf { it.field == field } ?: return
        pending = null
        if (SystemClock.elapsedRealtime() > scan.until) return
        handler.postDelayed({
            if (key(service.currentInputEditorInfo) == field) service.currentInputConnection?.commitText(scan.text, 1)
        }, INSERT_DELAY_MS)
    }

    private fun key(info: EditorInfo?) = info?.let { "${it.packageName}/${it.fieldId}/${it.inputType}" }
}
