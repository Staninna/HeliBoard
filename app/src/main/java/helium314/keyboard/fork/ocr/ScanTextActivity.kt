// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fork: Scan text. Asks the camera app for a photo (so the keyboard needs no camera permission),
 * reads it with [Ocr], and shows the text to fix up or select from. Insert puts it in the field the
 * keyboard was on, Copy puts it on the clipboard. The photo is deleted once it's read.
 */
class ScanTextActivity : ComponentActivity() {
    private sealed interface State {
        data object Reading : State
        data class Result(val text: TextFieldValue) : State
        data class Problem(val message: Int) : State
    }

    private var state by mutableStateOf<State>(State.Reading)

    private val photo by lazy { File(cacheDir, "fork_scans/scan.jpg") }

    // the app has no Fragment library, so lint's check for an old one doesn't apply
    @SuppressLint("InvalidFragmentVersionForActivityResult")
    private val takePicture = registerForActivityResult(TakePhoto()) { taken ->
        if (taken) read() else if (state !is State.Result) finish() // backed out of the camera
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Theme { Surface { Screen() } } }
        if (savedInstanceState == null) return takePhoto()
        // turning the phone recreates the screen; without saved text the camera is still open
        savedInstanceState.getString(KEY_TEXT)?.let { state = State.Result(TextFieldValue(it)) }
        savedInstanceState.getInt(KEY_PROBLEM).takeIf { it != 0 }?.let { state = State.Problem(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        when (val s = state) {
            is State.Result -> outState.putString(KEY_TEXT, s.text.text)
            is State.Problem -> outState.putInt(KEY_PROBLEM, s.message)
            State.Reading -> Unit
        }
    }

    private fun takePhoto() {
        photo.parentFile?.mkdirs()
        val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fork.gifs", photo)
        try {
            takePicture.launch(uri)
        } catch (_: ActivityNotFoundException) {
            state = State.Problem(R.string.fork_scan_no_camera)
        }
    }

    private fun read() {
        state = State.Reading
        lifecycleScope.launch {
            val text = withContext(Dispatchers.Default) {
                try {
                    Ocr.read(this@ScanTextActivity, photo)
                } catch (_: Exception) {
                    null
                } finally {
                    photo.delete()
                }
            }
            state = when {
                text == null -> State.Problem(R.string.fork_scan_failed)
                text.isBlank() -> State.Problem(R.string.fork_scan_nothing)
                else -> State.Result(TextFieldValue(text))
            }
        }
    }

    /** The selected part, or all of it when nothing is selected. */
    private fun chosen(value: TextFieldValue): String {
        val selection = value.selection
        val text = if (selection.collapsed) value.text else value.text.substring(selection.min, selection.max)
        return text.trim()
    }

    private fun insert(value: TextFieldValue) {
        ScanText.insertLater(chosen(value))
        finish()
    }

    private fun copy(value: TextFieldValue) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.scan_text), chosen(value)))
        Toast.makeText(this, R.string.fork_scan_copied, Toast.LENGTH_SHORT).show()
        finish()
    }

    @Composable
    private fun Screen() {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp)) {
            when (val s = state) {
                State.Reading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.padding(8.dp))
                        Text(stringResource(R.string.fork_scan_reading))
                    }
                }
                is State.Problem -> {
                    Text(stringResource(s.message), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(::finish) { Text(stringResource(android.R.string.cancel)) }
                        if (s.message != R.string.fork_scan_no_camera)
                            Button(::takePhoto) { Text(stringResource(R.string.fork_scan_retake)) }
                    }
                }
                is State.Result -> {
                    Text(stringResource(R.string.fork_scan_hint), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.padding(4.dp))
                    OutlinedTextField(
                        value = s.text,
                        onValueChange = { state = State.Result(it) },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        textStyle = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.padding(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        TextButton(::takePhoto) { Text(stringResource(R.string.fork_scan_retake)) }
                        OutlinedButton({ copy(s.text) }) { Text(stringResource(R.string.fork_scan_copy)) }
                        Button({ insert(s.text) }, enabled = chosen(s.text).isNotEmpty()) {
                            Text(stringResource(R.string.fork_scan_insert))
                        }
                    }
                }
            }
        }
    }

    /** The camera app gets write access to the photo file explicitly; Android stops granting it implicitly. */
    private class TakePhoto : ActivityResultContracts.TakePicture() {
        override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
            clipData = ClipData.newRawUri(null, input)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private companion object {
        const val KEY_TEXT = "text"
        const val KEY_PROBLEM = "problem"
    }
}
