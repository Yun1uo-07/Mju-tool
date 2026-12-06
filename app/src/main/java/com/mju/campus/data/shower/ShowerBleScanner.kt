package com.mju.campus.data.shower

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * 附近趣智水控蓝牙扫描器（过滤广播名含 `KLCXKJ-Water` 的设备）。
 *
 * 调用方需在启动前完成 `BLUETOOTH_SCAN` 权限检查与蓝牙开关检测。
 */
class ShowerBleScanner(
    context: Context,
    private val onDeviceFound: (NearbyShowerDevice) -> Unit,
    private val onFinished: (ok: Boolean) -> Unit
) {
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    private val handler = Handler(Looper.getMainLooper())
    private var isScanning = false
    private var finishedDelivered = false
    private var timeoutRunnable: Runnable? = null

    val isBluetoothReady: Boolean get() = adapter != null && adapter.isEnabled

    private fun deliverFinish(ok: Boolean) {
        if (finishedDelivered) return
        finishedDelivered = true
        onFinished(ok)
    }

    private val callback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val name = runCatching { device.name }.getOrNull()
                ?: result.scanRecord?.deviceName
                ?: return
            if (name.contains("KLCXKJ-Water", ignoreCase = true)) {
                onDeviceFound(
                    NearbyShowerDevice(
                        broadcastName = name,
                        mac = device.address,
                        rssi = result.rssi
                    )
                )
            }
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            timeoutRunnable?.let(handler::removeCallbacks)
            timeoutRunnable = null
            deliverFinish(false)
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan(timeoutMillis: Long = ShowerConstants.BLE_SCAN_TIMEOUT_MS): Boolean {
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: return false
        if (isScanning) return true
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        finishedDelivered = false
        isScanning = true
        return try {
            scanner.startScan(null, settings, callback)
            timeoutRunnable = Runnable {
                if (!isScanning) return@Runnable
                stopInternal()
                deliverFinish(true)
            }.also { handler.postDelayed(it, timeoutMillis) }
            true
        } catch (_: SecurityException) {
            isScanning = false
            false
        } catch (_: Throwable) {
            isScanning = false
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        finishedDelivered = true
        stopInternal()
    }

    @SuppressLint("MissingPermission")
    private fun stopInternal() {
        timeoutRunnable?.let(handler::removeCallbacks)
        timeoutRunnable = null
        if (!isScanning) return
        isScanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) }
    }
}
