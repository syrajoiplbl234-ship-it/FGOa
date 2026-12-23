package com.fgoa.storypilot.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.fgoa.storypilot.core.AppPreferences
import com.fgoa.storypilot.core.LogBus
import com.fgoa.storypilot.engine.BotAction
import com.fgoa.storypilot.engine.OcrResult
import com.fgoa.storypilot.engine.OcrToken
import com.fgoa.storypilot.engine.StoryEngine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.random.Random

class FgoaAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val engine = StoryEngine()

    private var overlay: FloatingOverlay? = null
    private var loopJob: Job? = null

    @Volatile
    private var isRunning = false

    private val logListener: (List<String>, String) -> Unit = { _, status ->
        overlay?.updateState(isRunning, status)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        LogBus.addListener(logListener)
        LogBus.log("Dịch vụ Trợ năng đã sẵn sàng", "Sẵn sàng")
        showOverlay()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // State is driven cleanly by visual OCR loop when the user presses Play.
    }

    override fun onInterrupt() {
        stopAutomation("Tạm dừng bởi hệ thống")
    }

    override fun onDestroy() {
        stopAutomation("Đã tắt dịch vụ")
        overlay?.hide()
        LogBus.removeListener(logListener)
        serviceScope.cancel()
        screenshotExecutor.shutdown()
        recognizer.close()
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun showOverlay() {
        mainHandler.post {
            if (overlay == null) {
                overlay = FloatingOverlay(
                    context = this,
                    onToggleRun = { toggleAutomation() },
                    onClose = {
                        stopAutomation("Đã ẩn thanh nổi")
                        overlay?.hide()
                    }
                )
            }
            overlay?.show(isRunning, LogBus.lastStatus)
        }
    }

    fun toggleAutomation() {
        if (isRunning) {
            stopAutomation("Đã tạm dừng")
        } else {
            startAutomation()
        }
    }

    fun startAutomation() {
        if (isRunning) return
        isRunning = true
        engine.reset()
        LogBus.log("Bắt đầu tự động cày Story FGO NA!", "Đang chạy...")
        mainHandler.post {
            overlay?.updateState(true, "Đang chạy...")
        }

        loopJob = serviceScope.launch {
            while (isActive && isRunning) {
                val settings = AppPreferences.load(applicationContext)
                val bitmap = captureScreenBitmap()
                if (bitmap == null) {
                    LogBus.log("Chờ chụp màn hình (Android 11+)", "Chờ ảnh...")
                    delay(850L)
                    continue
                }

                try {
                    val ocr = runOcr(bitmap)
                    val action = engine.decide(bitmap, ocr, settings)
                    when (action) {
                        is BotAction.Tap -> {
                            LogBus.log(action.reason, action.pillStatus)
                            performTap(action.point)
                            delay(action.delayAfterMs)
                        }
                        is BotAction.TapSequence -> {
                            LogBus.log(action.reason, action.pillStatus)
                            for (pt in action.points) {
                                if (!isRunning) break
                                performTap(pt)
                                delay(action.gapMs)
                            }
                            delay(action.delayAfterMs)
                        }
                        is BotAction.Wait -> {
                            mainHandler.post { overlay?.updateState(isRunning, action.pillStatus) }
                            delay(action.delayMs)
                        }
                        is BotAction.StopWithAlert -> {
                            LogBus.log(action.reason, action.pillStatus)
                            mainHandler.post {
                                Toast.makeText(applicationContext, action.reason, Toast.LENGTH_LONG).show()
                            }
                            stopAutomation(action.pillStatus)
                            break
                        }
                    }
                } catch (e: Exception) {
                    LogBus.log("Lỗi tạm thời: ${e.message}", "Đang thử lại...")
                    delay(1000L)
                } finally {
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    fun stopAutomation(statusText: String = "Đã tạm dừng") {
        isRunning = false
        loopJob?.cancel()
        loopJob = null
        mainHandler.post {
            overlay?.updateState(false, statusText)
        }
    }

    private suspend fun captureScreenBitmap(): Bitmap? = suspendCancellableCoroutine { cont ->
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            screenshotExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val buffer = screenshot.hardwareBuffer
                    val colorSpace = screenshot.colorSpace
                    val rawBitmap = try {
                        Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                    } catch (_: Exception) {
                        null
                    }
                    val softCopy = try {
                        rawBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                    } catch (_: Exception) {
                        null
                    } finally {
                        rawBitmap?.recycle()
                        buffer.close()
                    }
                    if (cont.isActive) cont.resume(softCopy)
                }

                override fun onFailure(errorCode: Int) {
                    // Android rate-limits takeScreenshot() (~333ms-1000ms); simply retry next tick.
                    if (cont.isActive) cont.resume(null)
                }
            }
        )
    }

    private suspend fun runOcr(bitmap: Bitmap): OcrResult = suspendCancellableCoroutine { cont ->
        val overlayBounds = overlay?.getScreenBounds()
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val tokens = mutableListOf<OcrToken>()
                val builder = StringBuilder()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox ?: continue
                        val raw = line.text.trim()
                        if (raw.isEmpty()) continue
                        if (overlayBounds != null &&
                            overlayBounds.contains(box.centerX(), box.centerY())
                        ) {
                            continue
                        }
                        val norm = raw.lowercase()
                        tokens.add(OcrToken(raw, norm, Rect(box)))
                        builder.append(norm).append(' ')
                    }
                }
                if (cont.isActive) {
                    cont.resume(OcrResult(tokens, builder.toString().trim()))
                }
            }
            .addOnFailureListener {
                if (cont.isActive) {
                    cont.resume(OcrResult(emptyList(), ""))
                }
            }
    }

    private fun performTap(point: PointF) {
        val jitterX = Random.nextFloat() * 8f - 4f
        val jitterY = Random.nextFloat() * 8f - 4f
        val tx = (point.x + jitterX).coerceAtLeast(1f)
        val ty = (point.y + jitterY).coerceAtLeast(1f)

        val path = Path().apply {
            moveTo(tx, ty)
        }
        val duration = Random.nextLong(55L, 105L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
            .build()

        mainHandler.post {
            try {
                dispatchGesture(gesture, null, null)
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        @Volatile
        var instance: FgoaAccessibilityService? = null
            private set
    }
}
