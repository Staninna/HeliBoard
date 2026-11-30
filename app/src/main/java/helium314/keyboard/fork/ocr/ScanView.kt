// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnAttach
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import helium314.keyboard.fork.ForkPanels
import helium314.keyboard.fork.PanelCard
import helium314.keyboard.fork.PanelKit
import helium314.keyboard.fork.PanelKit.dp
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Fork: the Scan text panel over the keys. The camera runs in the panel; tap the preview to focus
 * there, and the bolt turns on the torch. The shutter freezes the frame and [Ocr] reads it on the
 * phone. The words it found light up, and dragging over them selects a run of words in reading order,
 * like Lens. Insert types the selection, or all the text when nothing is selected, into the field;
 * Copy puts it on the clipboard. A QR code or barcode in the photo gets a chip of its own. The camera
 * only runs while the panel is on screen.
 */
@SuppressLint("ViewConstructor")
class ScanView(context: Context) : FrameLayout(context) {
    private val scope = MainScope()
    private val camera = PanelLifecycle()
    private var provider: ProcessCameraProvider? = null
    private var capture: ImageCapture? = null
    private var control: CameraControl? = null
    private var live = false
    private var torchOn = false
    private val torch = ImageView(context).apply {
        setImageResource(R.drawable.ic_fork_torch)
        scaleType = ImageView.ScaleType.CENTER
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(110, 0, 0, 0)) }
        contentDescription = context.getString(R.string.fork_scan_torch)
        setOnClickListener { setTorch(!torchOn) }
    }

    private val preview = PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE // a TextureView, which sits in the keyboard window like any view
        scaleType = PreviewView.ScaleType.FILL_CENTER
    }
    private val words = WordsView(context, ::onSelectionChanged)
    private val card = PanelCard(context)
    private val shutter = PanelKit.pill(context, filled = true, icon = R.drawable.ic_fork_scan_text)
    private val retake = PanelKit.pill(context, filled = false, icon = R.drawable.ic_fork_refresh)
    private val copy = PanelKit.pill(context, filled = false)
    private val insert = PanelKit.pill(context, filled = true)
    private val spacer = View(context)
    /** The text of a QR code or barcode in the photo; its chip types it, a long press copies it. */
    private var code: String? = null
    private val codeChip = PanelKit.pill(context, filled = true, icon = R.drawable.ic_fork_qr).apply {
        setSingleLine()
        contentDescription = context.getString(R.string.fork_scan_code)
        setOnClickListener { code?.let { insertText(it) } }
        setOnLongClickListener { code?.let { copyText(it) }; true }
    }

    init {
        setBackgroundColor(Settings.getValues().mColors.get(ColorType.MAIN_BACKGROUND))
        isClickable = true // the keys below stay out of reach
        val margin = PanelKit.MARGIN_DP.dp(context)

        val stage = FrameLayout(context).apply {
            background = GradientDrawable().apply { cornerRadius = 24.dp(context).toFloat(); setColor(Color.BLACK) }
            clipToOutline = true
            addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(words, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(torch, LayoutParams(40.dp(context), 40.dp(context), Gravity.TOP or Gravity.END).apply { setMargins(0, 10.dp(context), 10.dp(context), 0) })
            addView(codeChip, LayoutParams(LayoutParams.WRAP_CONTENT, 40.dp(context), Gravity.TOP or Gravity.START).apply { setMargins(10.dp(context), 10.dp(context), 10.dp(context), 0) })
        }
        @SuppressLint("ClickableViewAccessibility")
        preview.setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP) focusAt(event.x, event.y)
            true
        }
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(stage, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            .apply { setMargins(margin, 8.dp(context), margin, 0) })

        val buttons = LinearLayout(context).apply { gravity = Gravity.CENTER }
        shutter.setText(R.string.fork_scan_shutter)
        shutter.setOnClickListener { takePicture() }
        retake.setText(R.string.fork_scan_retake)
        retake.setOnClickListener { startCamera() }
        copy.setText(R.string.fork_scan_copy)
        copy.setOnClickListener { onCopy() }
        insert.setText(R.string.fork_scan_insert)
        insert.setOnClickListener { onInsert() }
        buttons.addView(retake, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 48.dp(context)))
        buttons.addView(spacer, LinearLayout.LayoutParams(0, 0, 1f))
        buttons.addView(shutter, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 48.dp(context)))
        buttons.addView(copy, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 48.dp(context)).apply { marginEnd = 8.dp(context) })
        buttons.addView(insert, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 48.dp(context)))
        column.addView(buttons, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 48.dp(context))
            .apply { setMargins(margin, 12.dp(context), margin, 12.dp(context)) })
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        setMode(Mode.CAMERA)
        doOnAttach {
            PanelKit.keepAboveNavBar(this)
            preview.doOnLayout { startCamera() }
            // the models load while you aim, so the shot is read right away
            scope.launch(Dispatchers.Default) { runCatching { Ocr.load(context) } }
        }
    }

    private enum class Mode { CAMERA, READING, WORDS, MESSAGE }

    private fun setMode(mode: Mode) {
        preview.isVisible = mode == Mode.CAMERA
        words.isVisible = mode == Mode.READING || mode == Mode.WORDS
        card.isVisible = mode == Mode.MESSAGE || mode == Mode.READING
        card.background.alpha = if (mode == Mode.READING) 200 else 255 // the frozen frame shows through while it's read
        shutter.isVisible = mode == Mode.CAMERA
        retake.isVisible = mode != Mode.CAMERA
        PanelKit.setReady(retake, mode != Mode.READING)
        copy.isVisible = mode == Mode.WORDS
        insert.isVisible = mode == Mode.WORDS
        spacer.isVisible = mode != Mode.CAMERA // without it the shutter sits centered
        torch.isVisible = mode == Mode.CAMERA && control != null && hasTorch
        codeChip.isVisible = mode == Mode.WORDS && code != null
    }

    private var hasTorch = false

    private fun setTorch(on: Boolean) {
        val control = control ?: return
        torchOn = on
        control.enableTorch(on)
        torch.setColorFilter(if (on) PanelKit.accent else Color.WHITE)
    }

    /** Focuses and meters on the spot you tapped in the preview. */
    private fun focusAt(x: Float, y: Float) {
        val control = control ?: return
        val point = preview.meteringPointFactory.createPoint(x, y)
        runCatching { control.startFocusAndMetering(FocusMeteringAction.Builder(point).build()) }
    }

    private val hasCamera get() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        words.clear()
        code = null
        if (!hasCamera) {
            card.showMessage(R.string.fork_scan_need_camera, R.string.fork_scan_allow_camera, icon = false) {
                runCatching { context.startActivity(Intent(context, ScanPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            setMode(Mode.MESSAGE)
            return
        }
        setMode(Mode.CAMERA)
        PanelKit.setReady(shutter, false)
        scope.launch {
            configureCameraX()
            val provider = runCatching { ProcessCameraProvider.awaitInstance(context.applicationContext) }.getOrNull()
            val viewPort = preview.viewPort
            if (provider == null || viewPort == null || runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrNull() != true) {
                return@launch showMessage(R.string.fork_scan_no_camera)
            }
            this@ScanView.provider = provider
            val shown = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
            val still = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            // the viewport crops the photo to what the preview shows, so the frozen frame matches it
            val group = UseCaseGroup.Builder().addUseCase(shown).addUseCase(still).setViewPort(viewPort).build()
            provider.unbindAll() // only this panel binds the camera
            val bound = runCatching { provider.bindToLifecycle(camera, CameraSelector.DEFAULT_BACK_CAMERA, group) }.getOrNull()
                ?: return@launch showMessage(R.string.fork_scan_no_camera)
            capture = still
            control = bound.cameraControl
            hasTorch = bound.cameraInfo.hasFlashUnit()
            live = true
            camera.follow(windowVisibility == VISIBLE)
            if (torchOn) setTorch(true) // a retake keeps the light on
            setMode(Mode.CAMERA)
            PanelKit.setReady(shutter, true)
        }
    }

    private fun stopCamera() {
        live = false
        capture = null
        control = null
        provider?.unbindAll()
    }

    private fun takePicture() {
        val still = capture ?: return
        preview.bitmap?.let { words.show(it, emptyList()) } // freeze at once, the sharp photo follows
        setMode(Mode.READING)
        card.showProgress(R.string.fork_scan_reading)
        still.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                stopCamera()
                if (!isAttachedToWindow) return image.close() // the panel closed while the photo was taken
                scope.launch { read(image) }
            }

            override fun onError(exception: ImageCaptureException) {
                stopCamera()
                showMessage(R.string.fork_scan_failed)
            }
        })
    }

    private suspend fun read(image: ImageProxy) {
        val result = withContext(Dispatchers.Default) {
            runCatching {
                val frame = image.use { upright(it) }
                coroutineScope {
                    val barcode = async { runCatching { Barcodes.read(frame) }.getOrNull() } // next to the text, on another core
                    Triple(frame, Ocr.read(context, frame), barcode.await())
                }
            }
        }
        val (frame, read, barcode) = result.getOrNull() ?: return showMessage(R.string.fork_scan_failed)
        val area = barcode?.area
        val found = if (area == null) read else read.filterNot { area.contains(it.quad.centerX, it.quad.centerY) } // a code's pattern isn't text
        if (found.isEmpty() && barcode == null) {
            frame.recycle()
            return showMessage(R.string.fork_scan_nothing)
        }
        code = barcode?.text
        barcode?.let { codeChip.text = Barcodes.label(it.text) }
        words.show(frame, found)
        setMode(Mode.WORDS)
    }

    private fun showMessage(text: Int) {
        words.clear()
        card.showMessage(text)
        setMode(Mode.MESSAGE)
    }

    private fun onSelectionChanged() {
        val label = if (words.hasSelection) R.string.fork_scan_insert else R.string.fork_scan_insert_all
        insert.setText(label)
        copy.setText(if (words.hasSelection) R.string.fork_scan_copy else R.string.fork_scan_copy_all)
    }

    /** Insert and Copy take the selected words, all words, or the code when the photo has only a code. */
    private val chosen get() = words.text.ifEmpty { code.orEmpty() }

    private fun onInsert() = insertText(chosen)

    private fun onCopy() = copyText(chosen)

    private fun insertText(text: String) {
        if (text.isEmpty()) return
        val listener = KeyboardSwitcher.getInstance().wrapperView?.keyboardActionListener ?: return
        val before = helium314.keyboard.fork.ai.ForkAi.inputConnection?.getTextBeforeCursor(1, 0)
        ForkPanels.close()
        listener.onTextInput(Ocr.spaced(before, text)) // through the keyboard, so a word being typed is finished, not replaced
    }

    private fun copyText(text: String) {
        if (text.isEmpty()) return
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(context.getString(R.string.scan_text), text))
        // Android 13 and up shows its own copy confirmation
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, R.string.fork_scan_copied, Toast.LENGTH_SHORT).show()
        ForkPanels.close()
    }

    /** The keyboard hid or came back: the camera stops and starts with it. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (live) camera.follow(visibility == VISIBLE)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopCamera()
        camera.destroy()
        words.clear()
        scope.cancel()
        thread(name = "fork-ocr-release") { Ocr.release() } // waits for a read still running, then frees the models
    }

    private companion object {
        private var cameraXConfigured = false

        /** Only the back camera: CameraX otherwise checks for a front one too, and on a phone without one it retries for seconds. */
        fun configureCameraX() {
            if (cameraXConfigured) return
            cameraXConfigured = true
            runCatching {
                ProcessCameraProvider.configureInstance(CameraXConfig.Builder.fromConfig(Camera2Config.defaultConfig())
                    .setAvailableCamerasLimiter(CameraSelector.DEFAULT_BACK_CAMERA).build())
            }
        }

        /** Long side of the photo the OCR gets. Lines are cut out of it at full size, so small print keeps its detail. */
        const val MAX_SIDE = 3200

        /** The photo cropped to what the preview showed, turned upright and at most [MAX_SIDE] long. */
        fun upright(image: ImageProxy): Bitmap {
            val full = image.toBitmap()
            val crop = image.cropRect
            val scale = min(1f, MAX_SIDE.toFloat() / max(crop.width(), crop.height()))
            val matrix = Matrix().apply {
                postRotate(image.imageInfo.rotationDegrees.toFloat())
                postScale(scale, scale)
            }
            val frame = Bitmap.createBitmap(full, crop.left, crop.top, crop.width(), crop.height(), matrix, true)
            if (frame !== full) full.recycle()
            return frame
        }
    }
}

/** An IME isn't a LifecycleOwner, so the panel is one for CameraX: started while it's on screen. */
private class PanelLifecycle : LifecycleOwner {
    private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.CREATED }
    override val lifecycle: Lifecycle get() = registry

    fun follow(visible: Boolean) {
        registry.currentState = if (visible) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

/**
 * The frozen frame with the words the OCR found on it. The picture dims and the words stay bright,
 * each in its own box, turned with the text. A tap selects one word, a drag selects every word between
 * where it started and where the finger is, in reading order. Once a selection is made, its two ends
 * get round handles, like Lens: drag a handle to move that end.
 */
@SuppressLint("ViewConstructor")
private class WordsView(context: Context, private val onChange: () -> Unit) : View(context) {
    private var frame: Bitmap? = null
    private var found: List<Ocr.Word> = emptyList()
    /** Each word's box in view pixels, grown a little so the letters don't touch the edge. */
    private var boxes: List<Quad> = emptyList()
    /** The same boxes without the margin, for touches: on small print the grown boxes of two lines overlap. */
    private var targets: List<Quad> = emptyList()
    private var anchor = -1
    private var end = -1
    private var dragging = Drag.NONE
    private val toView = Matrix()
    private val path = Path()
    private val pad = 3.dp(context).toFloat()
    private val reach = 24.dp(context).toFloat()
    private val handleRadius = 9.dp(context).toFloat()

    private enum class Drag { NONE, NEW, START, END }

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dim = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val wordEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.dp(context).toFloat()
        color = Color.argb(110, 255, 255, 255)
        pathEffect = CornerPathEffect(4.dp(context).toFloat())
    }
    private val selectedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(PanelKit.accent, 110)
        pathEffect = CornerPathEffect(4.dp(context).toFloat())
    }
    private val selectedEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.dp(context).toFloat()
        color = PanelKit.accent
        pathEffect = CornerPathEffect(4.dp(context).toFloat())
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PanelKit.accent }
    private val handleStem = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PanelKit.accent; strokeWidth = 2.dp(context).toFloat() }

    val hasSelection get() = anchor >= 0
    /** The selected words, or all of them when none are selected. */
    val text get() = if (hasSelection) Ocr.text(found, anchor, end) else Ocr.text(found, 0, found.lastIndex)

    fun show(image: Bitmap, words: List<Ocr.Word>) {
        if (frame !== image) frame?.recycle()
        frame = image
        found = words
        anchor = -1
        end = -1
        fit()
        invalidate()
        onChange()
    }

    fun clear() {
        frame?.recycle()
        frame = null
        found = emptyList()
        boxes = emptyList()
        targets = emptyList()
        anchor = -1
        end = -1
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = fit()

    /** Centers the frame in the view, filling it the way the preview did, and places the word boxes. */
    private fun fit() {
        val image = frame ?: return
        if (width == 0 || height == 0) return
        val scale = max(width.toFloat() / image.width, height.toFloat() / image.height)
        toView.setScale(scale, scale)
        toView.postTranslate((width - image.width * scale) / 2, (height - image.height * scale) / 2)
        targets = found.map { it.quad.mapped(toView) }
        boxes = targets.map { it.grown(pad) }
    }

    /** The photo dimmed, with each word cut out of it at full brightness. Selected words get the accent color. */
    override fun onDraw(canvas: Canvas) {
        val image = frame ?: return
        canvas.drawBitmap(image, toView, bitmapPaint)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
        val first = min(anchor, end)
        val last = max(anchor, end)
        for ((i, box) in boxes.withIndex()) {
            box.toPath(path)
            canvas.save()
            canvas.clipPath(path)
            canvas.drawBitmap(image, toView, bitmapPaint)
            canvas.restore()
            if (hasSelection && i in first..last) {
                canvas.drawPath(path, selectedFill)
                canvas.drawPath(path, selectedEdge)
            } else {
                canvas.drawPath(path, wordEdge)
            }
        }
        if (hasSelection && dragging != Drag.NEW) {
            handle(canvas, boxes[first], start = true)
            handle(canvas, boxes[last], start = false)
        }
    }

    /** A Lens-style handle: a stem down the word's leading (or trailing) edge and a dot below it. */
    private fun handle(canvas: Canvas, box: Quad, start: Boolean) {
        val e = edge(box, start)
        canvas.drawLine(e[0], e[1], e[2], e[3], handleStem)
        val (hx, hy) = handlePoint(box, start)
        canvas.drawCircle(hx, hy, handleRadius, handlePaint)
    }

    private fun edge(box: Quad, start: Boolean) =
        if (start) floatArrayOf(box.x(0), box.y(0), box.x(3), box.y(3)) else floatArrayOf(box.x(1), box.y(1), box.x(2), box.y(2))

    /** Where a handle's dot sits: just past the bottom of the word's leading or trailing edge. */
    private fun handlePoint(box: Quad, start: Boolean): Pair<Float, Float> {
        val e = edge(box, start)
        val len = hypot(e[2] - e[0], e[3] - e[1]).takeIf { it > 0 } ?: 1f
        return e[2] + (e[2] - e[0]) / len * handleRadius to e[3] + (e[3] - e[1]) / len * handleRadius
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (found.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = grabbedHandle(event.x, event.y)
                if (dragging == Drag.NONE) {
                    val hit = nearest(event.x, event.y, reach)
                    anchor = hit
                    end = hit
                    dragging = if (hit >= 0) Drag.NEW else Drag.NONE
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val hit = nearest(event.x, event.y, Float.MAX_VALUE).takeIf { it >= 0 } ?: return true
                when (dragging) {
                    Drag.NEW -> end = hit
                    // anchor and end hold the two ends in either order; move whichever is the dragged one
                    Drag.START -> if (anchor <= end) anchor = hit else end = hit
                    Drag.END -> if (anchor <= end) end = hit else anchor = hit
                    Drag.NONE -> return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = Drag.NONE
            else -> return true
        }
        invalidate()
        onChange()
        return true
    }

    /** Which handle, if any, is under ([x], [y]). */
    private fun grabbedHandle(x: Float, y: Float): Drag {
        if (!hasSelection) return Drag.NONE
        val first = min(anchor, end)
        val last = max(anchor, end)
        val (sx, sy) = handlePoint(boxes[first], start = true)
        val (ex, ey) = handlePoint(boxes[last], start = false)
        val toStart = hypot(x - sx, y - sy)
        val toEnd = hypot(x - ex, y - ey)
        return when {
            min(toStart, toEnd) > reach -> Drag.NONE
            toStart <= toEnd -> Drag.START
            else -> Drag.END
        }
    }

    /** The word under ([x], [y]), else the closest one within [limit] pixels, else -1. */
    private fun nearest(x: Float, y: Float, limit: Float): Int {
        var best = -1
        var bestDistance = Float.MAX_VALUE
        for ((i, box) in targets.withIndex()) {
            if (box.distanceTo(x, y) > limit) continue
            val distance = box.touchDistance(x, y)
            if (distance < bestDistance) {
                best = i
                bestDistance = distance
            }
        }
        return best
    }
}
