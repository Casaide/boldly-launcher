package casa.cassidy.boldly.codes

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import casa.cassidy.boldly.dp

// The camera, reading the first code it sees, then on to naming it
// (CodeActivity). Bars held either way round are read. A card with a QR
// code and a small barcode: the barcode often reads first, so a barcode is
// held a moment in case the QR code comes too.
class ScanActivity : Activity() {
    private val thread = HandlerThread("boldly-scan").apply { start() }
    private val worker = Handler(thread.looper)
    private var camera: CameraDevice? = null
    private var reader: ImageReader? = null
    @Volatile private var done = false
    private var lineAt = 0L
    private lateinit var preview: TextureView
    private lateinit var hint: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = 0; window.navigationBarColor = 0
        preview = TextureView(this)
        hint = TextView(this).apply {
            text = "Point at the code"; setTextColor(Color.WHITE); textSize = 17f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val h = dp(20f).toInt(); setPadding(h, dp(12f).toInt(), h, dp(12f).toInt())
            background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(0x99000000.toInt()) }
        }
        val picture = TextView(this).apply {
            text = "From a picture instead"; setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
            val h = dp(20f).toInt(); setPadding(h, dp(12f).toInt(), h, dp(12f).toInt())
            background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(0x55000000); setStroke(dp(1f).toInt(), 0x66FFFFFF) }
            setOnClickListener { done = true; startActivity(Intent(this@ScanActivity, CodeActivity::class.java).putExtra(CodeActivity.PICK, true)); finish() }
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            addView(hint, LinearLayout.LayoutParams(-2, -2))
            addView(picture, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12f).toInt() })
        }
        val stage = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(preview, FrameLayout.LayoutParams(-1, -1))
            addView(bottom, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        }
        stage.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars())
            (bottom.layoutParams as FrameLayout.LayoutParams).bottomMargin = bars.bottom + dp(48f).toInt(); bottom.requestLayout(); ins
        }
        setContentView(stage)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
        else whenReady()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) whenReady()
        else hint.text = "Boldly needs the camera to scan. You can pick a picture instead."
    }

    private fun whenReady() {
        if (preview.isAvailable) return open()
        preview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) = open()
            override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(s: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
        }
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        val cm = getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
            ?: cm.cameraIdList.firstOrNull() ?: run { hint.text = "This phone has no camera Boldly can use"; return }
        val r = ImageReader.newInstance(1280, 720, ImageFormat.YUV_420_888, 2)
        reader = r
        r.setOnImageAvailableListener({ ir ->
            val image = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            image.use {
                if (done) return@use
                val plane = it.planes[0]
                val data = ByteArray(plane.buffer.remaining()).also(plane.buffer::get)
                Read.square(data, it.width, it.height, plane.rowStride)?.let { f -> return@use found(f) }
                val line = Read.any(data, it.width, it.height, plane.rowStride) ?: return@use
                if (Art.square(line.format)) return@use found(line)
                val now = SystemClock.uptimeMillis()
                if (lineAt == 0L) lineAt = now
                if (now - lineAt > LINE_WAIT) found(line)
            }
        }, worker)
        cm.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(device: CameraDevice) {
                camera = device
                val texture = preview.surfaceTexture ?: return
                texture.setDefaultBufferSize(1280, 720)
                val screen = Surface(texture)
                device.createCaptureSession(listOf(screen, r.surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(screen); addTarget(r.surface)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        }.build()
                        runCatching { session.setRepeatingRequest(request, null, worker) }
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) { runOnUiThread { hint.text = "The camera didn't start. Try again." } }
                }, worker)
            }
            override fun onDisconnected(device: CameraDevice) = device.close()
            override fun onError(device: CameraDevice, error: Int) { device.close(); runOnUiThread { hint.text = "The camera is busy in another app" } }
        }, worker)
    }

    private fun found(f: Read.Found) {
        if (done) return
        done = true
        runOnUiThread {
            preview.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            startActivity(Intent(this, CodeActivity::class.java).putExtra(CodeActivity.TEXT, f.text).putExtra(CodeActivity.FORMAT, f.format))
            finish()
        }
    }

    override fun onDestroy() {
        done = true
        camera?.close(); reader?.close(); thread.quitSafely()
        super.onDestroy()
    }

    private companion object { const val LINE_WAIT = 900L }
}
