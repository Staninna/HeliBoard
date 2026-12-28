// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.ShadowFacilitator2
import helium314.keyboard.latin.database.ClipboardDao
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ShadowFacilitator2::class,
    ShadowNoNativeDictionaries::class,
])
class SecretClipTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    @Test fun aCopiedPasswordCanBePastedButIsNotKept() {
        val clipboard = latinIME.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        fun copy(text: String, secret: Boolean) = clipboard.setPrimaryClip(ClipData.newPlainText("", text).apply {
            if (secret) description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        })
        fun history() = ClipboardDao.getInstance(latinIME)!!.getAll().map { it.text }
        copy("a link", false)
        assertEquals(listOf<String?>("a link"), history())
        copy("hunter2", true)
        assertEquals(listOf<String?>("a link"), history())
        assertEquals("hunter2", latinIME.clipboardHistoryManager.getPrimaryClipIfText())
    }
}
