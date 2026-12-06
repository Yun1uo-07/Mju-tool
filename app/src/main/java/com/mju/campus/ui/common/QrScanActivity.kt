package com.mju.campus.ui.common

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 通用轻量二维码扫描页（Camera2 + ZXing core，零 CameraX / ML Kit 依赖）。
 *
 * 相比基础扫描，补齐：
 * - 自定义引导文案（[EXTRA_HINT]）；
 * - 暗光手电筒切换（`FLASH_MODE_TORCH`）；
 * - 相册选图识码（`PickVisualMedia`，无需存储权限）。
 */
class QrScanActivity : ComponentActivity() {

    private lateinit var preview: SurfaceView
    private lateinit var hintView: TextView
    private lateinit var torchBtn: TextView
    private lateinit var cameraManager: CameraManager

    private var backCameraId: String? = null
    private var hasFlash: Boolean = false
    private var torchEnabled: Boolean = false
    private var cameraDevice: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null

    private val thread = HandlerThread("mju-qr-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val decoder = Executors.newSingleThreadExecutor()
    private val done = AtomicBoolean(false)
    private val decoding = AtomicBoolean(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) openCamera() else {
            Toast.makeText(this, "未授予相机权限，仍可从相册选图识别", Toast.LENGTH_SHORT).show()
        }
    }

    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) decodeGalleryUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        backCameraId = cameraManager.cameraIdList.firstOrNull { id ->
            runCatching {
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }.getOrDefault(false)
        } ?: cameraManager.cameraIdList.firstOrNull()
        hasFlash = backCameraId?.let { id ->
            runCatching {
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }.getOrDefault(false)
        } ?: false

        val hintText = intent.getStringExtra(EXTRA_HINT)
            ?.takeIf { it.isNotBlank() }
            ?: "将取景框对准二维码"

        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
        }
        preview = SurfaceView(this)
        root.addView(
            preview,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // 顶部返回胶囊
        val closeBtn = makePillButton("返回") {
            setResult(RESULT_CANCELED)
            finish()
        }
        root.addView(
            closeBtn,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                topMargin = dp(48)
                marginStart = dp(20)
            }
        )

        // 底部提示 + 操作栏（手电筒 / 相册）
        val bottomBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(16), dp(20), dp(36))
        }
        hintView = TextView(this).apply {
            text = hintText
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(18))
        }
        bottomBox.addView(hintView)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        torchBtn = makePillButton("手电筒：关") { toggleTorch() }.apply {
            visibility = if (hasFlash) android.view.View.VISIBLE else android.view.View.GONE
        }
        val galleryBtn = makePillButton("相册选图") {
            galleryLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        actionRow.addView(
            torchBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(16) }
        )
        actionRow.addView(galleryBtn)
        bottomBox.addView(actionRow)

        root.addView(
            bottomBox,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )
        setContentView(root)

        preview.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (cameraDevice != null) startSession()
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
        })

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            openCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun makePillButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                setColor(0x991C1C1E.toInt())
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), 0x66FFFFFF)
            }
            setOnClickListener { onClick() }
        }

    private fun updateTorchUi() {
        torchBtn.text = if (torchEnabled) "手电筒：开" else "手电筒：关"
        torchBtn.background = GradientDrawable().apply {
            setColor(if (torchEnabled) 0xCCFF9F0A.toInt() else 0x991C1C1E.toInt())
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), if (torchEnabled) 0xCCFFD60A.toInt() else 0x66FFFFFF)
        }
    }

    private fun toggleTorch() {
        if (!hasFlash) return
        torchEnabled = !torchEnabled
        updateTorchUi()
        applyRepeatingRequest()
    }

    private fun openCamera() {
        val id = backCameraId
        if (id == null) {
            Toast.makeText(this, "未找到可用相机，可从相册选图识别", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            cameraManager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    cameraDevice = device
                    if (preview.holder.surface.isValid) startSession()
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    cameraDevice = null
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    cameraDevice = null
                    runOnUiThread {
                        Toast.makeText(this@QrScanActivity, "相机打开失败（$error）", Toast.LENGTH_SHORT).show()
                    }
                }
            }, handler)
        } catch (_: SecurityException) {
            Toast.makeText(this, "缺少相机权限", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "相机不可用：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startSession() {
        val device = cameraDevice ?: return
        val surface = preview.holder.surface
        if (!surface.isValid) return
        runCatching { session?.close() }

        val size = chooseAnalysisSize()
        val imageReader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
        reader?.close()
        reader = imageReader
        imageReader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                if (!done.get() && decoding.compareAndSet(false, true)) {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val data = ByteArray(buffer.remaining())
                    buffer.get(data)
                    val w = image.width
                    val h = image.height
                    val stride = plane.rowStride
                    decoder.execute {
                        try {
                            val text = decodeYuv(data, stride, h, w)
                            if (text != null && done.compareAndSet(false, true)) {
                                runOnUiThread { finishWith(text) }
                            }
                        } finally {
                            decoding.set(false)
                        }
                    }
                }
            } finally {
                image.close()
            }
        }, handler)

        runCatching {
            @Suppress("DEPRECATION")
            device.createCaptureSession(
                listOf(surface, imageReader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        session = s
                        applyRepeatingRequest()
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        runOnUiThread {
                            Toast.makeText(this@QrScanActivity, "相机预览启动失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                handler
            )
        }
    }

    private fun applyRepeatingRequest() {
        val device = cameraDevice ?: return
        val s = session ?: return
        val surface = preview.holder.surface
        val readerSurface = reader?.surface ?: return
        if (!surface.isValid) return
        val req = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            addTarget(readerSurface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            if (hasFlash) {
                set(
                    CaptureRequest.FLASH_MODE,
                    if (torchEnabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                )
            }
        }
        runCatching { s.setRepeatingRequest(req.build(), null, handler) }
    }

    private fun chooseAnalysisSize(): Size {
        val id = backCameraId ?: return Size(1280, 720)
        val map = runCatching {
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        }.getOrNull() ?: return Size(1280, 720)
        val sizes = runCatching { map.getOutputSizes(ImageFormat.YUV_420_888) }.getOrNull()
            ?: return Size(1280, 720)
        return sizes.filter { it.width <= 1920 }
            .minByOrNull { kotlin.math.abs(it.width * it.height - 1280 * 720) }
            ?: Size(1280, 720)
    }

    private fun decodeYuv(data: ByteArray, rowStride: Int, height: Int, width: Int): String? =
        runCatching {
            val source = PlanarYUVLuminanceSource(data, rowStride, height, 0, 0, width, height, false)
            QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), decodeHints()).text
        }.getOrNull()

    private fun decodeGalleryUri(uri: Uri) {
        decoder.execute {
            val text = runCatching {
                val bmp = decodeScaledBitmap(uri, maxEdge = 1600) ?: return@runCatching null
                try {
                    val pixels = IntArray(bmp.width * bmp.height)
                    bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                    val source = RGBLuminanceSource(bmp.width, bmp.height, pixels)
                    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), decodeHints()).text
                } finally {
                    bmp.recycle()
                }
            }.getOrNull()
            runOnUiThread {
                if (text != null && done.compareAndSet(false, true)) {
                    finishWith(text)
                } else {
                    Toast.makeText(this, "未在所选图片中识别到二维码", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun decodeScaledBitmap(uri: Uri, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxEdge || bounds.outHeight / sample > maxEdge) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun decodeHints(): Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8"
    )

    private fun finishWith(text: String) {
        if (isFinishing) return
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, text))
        finish()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        runCatching { session?.close() }
        runCatching { cameraDevice?.close() }
        runCatching { reader?.close() }
        decoder.shutdownNow()
        thread.quitSafely()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT = "qr_result"
        const val EXTRA_HINT = "qr_hint"

        fun createIntent(context: Context, hint: String): Intent =
            Intent(context, QrScanActivity::class.java).putExtra(EXTRA_HINT, hint)
    }
}
