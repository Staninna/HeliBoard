// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.clipboard

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs

/**
 * Fork: Android only checks a fingerprint for the app in front, and a keyboard never is. So the
 * clipboard's unlock button opens this see-through screen, which shows the system prompt
 * (fingerprint, or the screen lock PIN, pattern or password) and closes again. The keyboard comes
 * back with the clipboard open, see [ClipVault.reopenPending].
 */
class UnlockActivity : Activity() {
    private val cancel = CancellationSignal()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val days = ClipVault.days(prefs()).coerceAtLeast(1)
        BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.fork_clip_vault_prompt_title))
            .setSubtitle(resources.getQuantityString(R.plurals.fork_clip_vault_prompt_subtitle, days, days))
            // strong biometrics only: clips can hold passwords. The screen lock is the fallback.
            .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
            .setConfirmationRequired(false)
            .build()
            .authenticate(cancel, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    ClipVault.onUnlocked()
                    close()
                }

                // cancelled, too many tries, no screen lock: the clips stay locked
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = close()
            })
    }

    // leaving for another app makes the system cancel the prompt, which closes this screen through onAuthenticationError
    override fun onDestroy() {
        ClipVault.onPromptClosed()
        if (!cancel.isCanceled) cancel.cancel()
        super.onDestroy()
    }

    private fun close() {
        if (isFinishing) return
        ClipVault.onPromptClosed()
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}
