package app.vetroff.client.standalone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ImageFormat
import android.hardware.Camera
import android.os.Bundle
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.PlanarYUVLuminanceSource
import java.util.concurrent.Executors

@Suppress("DEPRECATION")
class QrScannerActivity : Activity(), SurfaceHolder.Callback {
    private val reader = Executors.newSingleThreadExecutor()
    private var camera: Camera? = null
    private lateinit var preview: SurfaceView
    private var resumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = SurfaceView(this)
        preview.holder.addCallback(this)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(preview, FrameLayout.LayoutParams(-1, -1))
        }
        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(16, 8, 16, 16)
            setBackgroundColor(0xB3000000.toInt())
            addView(TextView(this@QrScannerActivity).apply {
                text = "Наведите камеру на QR-код"
                setTextColor(Color.WHITE)
                setTextSize(16f)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Button(this@QrScannerActivity).apply {
                text = "Закрыть"
                setOnClickListener { finish() }
            })
            setOnApplyWindowInsetsListener { view, insets ->
                val bottom = if (android.os.Build.VERSION.SDK_INT >= 30) {
                    insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
                } else insets.systemWindowInsetBottom
                view.setPadding(16, 8, 16, 16 + bottom)
                insets
            }
        }
        root.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        startCameraIfReady()
    }

    override fun onPause() {
        resumed = false
        releaseCamera()
        super.onPause()
    }

    override fun onDestroy() {
        reader.shutdownNow()
        super.onDestroy()
    }

    override fun surfaceCreated(holder: SurfaceHolder) = startCameraIfReady()
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = startCameraIfReady()
    override fun surfaceDestroyed(holder: SurfaceHolder) = releaseCamera()

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != CAMERA_PERMISSION) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startCameraIfReady()
        else fail("Для сканирования QR-кода нужен доступ к камере.")
    }

    private fun startCameraIfReady() {
        if (!resumed || isFinishing || camera != null || !preview.holder.surface.isValid ||
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        try {
            val info = Camera.CameraInfo()
            val id = (0 until Camera.getNumberOfCameras()).firstOrNull {
                Camera.getCameraInfo(it, info)
                info.facing == Camera.CameraInfo.CAMERA_FACING_BACK
            } ?: error("No rear camera")
            val active = Camera.open(id)
            camera = active
            val rotation = when (windowManager.defaultDisplay.rotation) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
            active.setDisplayOrientation((info.orientation - rotation + 360) % 360)
            active.parameters = active.parameters.apply {
                previewFormat = ImageFormat.NV21
                if (Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in supportedFocusModes.orEmpty()) {
                    focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                }
            }
            active.setPreviewDisplay(preview.holder)
            active.startPreview()
            requestFrame(active)
        } catch (_: Exception) {
            releaseCamera()
            fail("Камера недоступна. QR-код можно открыть из файла.")
        }
    }

    private fun requestFrame(active: Camera) {
        val size = active.parameters.previewSize
        active.setOneShotPreviewCallback { data, _ ->
            if (data == null || camera !== active || !resumed || isFinishing) return@setOneShotPreviewCallback
            reader.execute {
                val text = runCatching {
                    val source = PlanarYUVLuminanceSource(data, size.width, size.height, 0, 0, size.width, size.height, false)
                    ProfileDocument.decodeQr(source)
                }.getOrNull()
                runOnUiThread {
                    if (camera !== active || isFinishing || !resumed) return@runOnUiThread
                    if (text.isNullOrBlank()) {
                        try {
                            requestFrame(active)
                        } catch (_: RuntimeException) {
                            fail("Не удалось продолжить сканирование.")
                        }
                    } else {
                        setResult(RESULT_OK, Intent().putExtra(RESULT_QR, text))
                        finish()
                    }
                }
            }
        }
    }

    private fun releaseCamera() {
        val active = camera ?: return
        camera = null
        runCatching { active.stopPreview() }
        active.release()
    }

    private fun fail(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        const val RESULT_QR = "qr"
        private const val CAMERA_PERMISSION = 1
    }
}
