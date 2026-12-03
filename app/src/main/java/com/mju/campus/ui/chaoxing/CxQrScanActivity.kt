package com.mju.campus.ui.chaoxing

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 扫一扫：直接开相机实时解码二维码。
 *
 * 为什么不能用「贴二维码内容」那套：学习通签到的二维码是**动态刷新**的，
 * 老师投屏上的码几十秒就换一次，复制粘贴根本来不及，只能现场扫。
 *
 * 实现刻意保持轻量：Camera2 + zxing core，不引 CameraX / ML Kit。
 *  - 预览用 SurfaceView，分析用 ImageReader(YUV_420_888)；
 *  - 只在 Y 平面做灰度解码（`PlanarYUVLuminanceSource`），不转 Bitmap；
 *  - 解码跑在单线程池里，成功一次就回传并关闭相机。
 */
class CxQrScanActivity : ComponentActivity() {

    private lateinit var preview: SurfaceView
    private lateinit var hint: TextView
    private lateinit var cameraManager: CameraManager
    private var cameraDevice: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private val thread = HandlerThread("qr-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val decoder = Executors.newSingleThreadExecutor()
    private val done = AtomicBoolean(false)
    private val decoding = AtomicBoolean(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) openCamera() else finishError("没有相机权限，无法扫码")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager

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
        hint = TextView(this).apply {
            text = "把取景框对准签到二维码"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
        }
        root.addView(
            hint,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = 160 }
        )
        setContentView(root)

        preview.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                // 预览尺寸就绪后再开会话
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

    private fun openCamera() {
        val id = cameraManager.cameraIdList.firstOrNull { candidate ->
            cameraManager.getCameraCharacteristics(candidate)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: cameraManager.cameraIdList.firstOrNull()
        if (id == null) {
            finishError("这台设备没有可用相机")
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
                    finishError("相机打开失败（$error）")
                }
            }, handler)
        } catch (e: SecurityException) {
            finishError("没有相机权限，无法扫码")
        } catch (e: Exception) {
            finishError("相机不可用：${e.message}")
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
                            val text = decode(data, stride, h, w)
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

        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            addTarget(imageReader.surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        device.createCaptureSession(
            listOf(surface, imageReader.surface),
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    runCatching { s.setRepeatingRequest(request.build(), null, handler) }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    finishError("相机预览启动失败")
                }
            },
            handler
        )
    }

    /** 分析尺寸取 1280×720 一类的 16:9，够解码又不至于太慢。 */
    private fun chooseAnalysisSize(): Size {
        val id = runCatching {
            cameraManager.cameraIdList.firstOrNull { candidate ->
                cameraManager.getCameraCharacteristics(candidate)
                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
        }.getOrNull() ?: return Size(1280, 720)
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

    private fun decode(data: ByteArray, rowStride: Int, height: Int, width: Int): String? {
        return runCatching {
            val source = PlanarYUVLuminanceSource(
                data,
                rowStride,
                height,
                0,
                0,
                width,
                height,
                false
            )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            QRCodeReader().decode(bitmap).text
        }.getOrNull()
    }

    private fun finishWith(text: String) {
        if (isFinishing) return
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, text))
        finish()
    }

    /** 失败 / 取消统一回 RESULT_CANCELED，让上层退化成手动贴码。 */
    private fun finishError(message: String) {
        if (isFinishing) return
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
        setResult(RESULT_CANCELED, Intent().putExtra(EXTRA_RESULT, ""))
        finish()
    }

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
    }
}
