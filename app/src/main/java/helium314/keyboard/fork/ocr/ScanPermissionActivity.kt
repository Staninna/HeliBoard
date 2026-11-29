// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import helium314.keyboard.fork.ForkPanels

/**
 * Fork: a keyboard can't show the system permission prompt, so the Scan text panel opens this
 * see-through screen to ask for the camera. It closes again right away, and the keyboard comes
 * back with the panel open.
 */
class ScanPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requestPermissions(arrayOf(Manifest.permission.CAMERA), 0)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) ForkPanels.onCameraAllowed()
        finish()
    }
}
