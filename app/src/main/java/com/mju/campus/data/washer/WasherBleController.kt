package com.mju.campus.data.washer

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.random.Random

/**
 * 小依洗衣机 BLE 近场连接控制器。
 *
 * - 支持按广播名扫描并连接洗衣机，实时监听运行状态与剩余分钟；
 * - 启动洗衣时严格走小依云端 `/api/operInfo/bleControl` 授信发帧链路
 *   （服务端校验月卡/余额与设备状态后返回建链帧与控制帧），不绕过官方计费闸门。
 */
@SuppressLint("MissingPermission")
class WasherBleController(private val context: Context) {

    enum class LinkPhase { IDLE, SCANNING, CONNECTING, CONNECTED }

    data class CloudStartRequest(
        val phone: String,
        val token: String,
        val deviceName: String,
        val washingMode: Int,
        val waterLevel: Int
    )

    var onPhaseChanged: ((LinkPhase, String) -> Unit)? = null
    var onState: ((WasherBleState) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onStartSucceeded: ((String) -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val cccdUuid = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private var activeScanCallback: ScanCallback? = null
    private var scanTimeoutRunnable: Runnable? = null

    private var gatt: BluetoothGatt? = null
    private var svcUuid: UUID? = null
    private var writeUuid: UUID? = null
    private var notifyUuid: UUID? = null
    private var isCatOne = false
    private var chunkSize = 20

    private var sessionPwd = ByteArray(4)
    private val rxBuf = ArrayList<Byte>()
    private var pendingCloudStart: CloudStartRequest? = null
    private var cloudStage = 0

    fun isBluetoothReady(): Boolean = adapter != null && adapter.isEnabled

    /** 仅连接设备读取实时 BLE 状态（不启动洗衣）。 */
    fun connectAndMonitor(deviceName: String, timeoutMs: Long = 10_000L) {
        pendingCloudStart = null
        cloudStage = 0
        startScanInternal(deviceName.trim(), timeoutMs)
    }

    /**
     * 云端授信蓝牙启动：
     * 1) 向小依 `/api/operInfo/bleControl (type=0)` 校验余额/月卡并申请建链帧；
     * 2) 扫描连接目标设备，写入云端建链帧；
     * 3) 收到设备 `0x01` PN 上报后交给云端推进并下发控制帧。
     */
    fun connectAndStartWithCloudAuth(req: CloudStartRequest, timeoutMs: Long = 12_000L) {
        if (!isBluetoothReady()) {
            onError?.invoke("请先开启手机蓝牙")
            return
        }
        pendingCloudStart = req
        cloudStage = 0
        emitPhase(LinkPhase.SCANNING, "正在向小依云端校验权限并搜索蓝牙 ${req.deviceName}…")
        ioScope.launch {
            val initFrameHex = runCatching {
                WasherHttpClient.fetchCloudBleFrame(
                    phone = req.phone,
                    token = req.token,
                    deviceName = req.deviceName,
                    washingMode = req.washingMode,
                    waterLevel = req.waterLevel,
                    stepType = 0,
                    receivedHex = ""
                )
            }.getOrElse { err ->
                handler.post {
                    pendingCloudStart = null
                    emitPhase(LinkPhase.IDLE, "云端校验未通过")
                    onError?.invoke(err.message ?: "小依云端校验失败")
                }
                return@launch
            }
            val initFrame = WasherBleProtocol.fromHex(initFrameHex)
            if (initFrame.size < 10) {
                handler.post {
                    pendingCloudStart = null
                    emitPhase(LinkPhase.IDLE, "未获取到云端授信帧")
                    onError?.invoke("小依服务端未返回有效启动帧（机器可能运行中或账号无可用额度）")
                }
                return@launch
            }
            sessionPwd = initFrame.copyOfRange(6, 10)
            cloudStage = 1
            handler.post {
                startScanInternal(req.deviceName.trim(), timeoutMs, cloudInitFrame = initFrame)
            }
        }
    }

    private var queuedInitFrame: ByteArray? = null

    private fun startScanInternal(deviceName: String, timeoutMs: Long, cloudInitFrame: ByteArray? = null) {
        stopScan()
        closeGattOnly()
        queuedInitFrame = cloudInitFrame

        if (deviceName.isBlank()) {
            onError?.invoke("缺少设备编号")
            return
        }
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null || !isBluetoothReady()) {
            onError?.invoke("蓝牙未开启或不可用")
            return
        }
        emitPhase(LinkPhase.SCANNING, "正在附近搜索洗衣机 $deviceName…")

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val foundName = result.device.name ?: result.scanRecord?.deviceName ?: return
                if (foundName.equals(deviceName, ignoreCase = true)) {
                    stopScan()
                    connectDevice(result.device)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                stopScan()
                emitPhase(LinkPhase.IDLE, "蓝牙扫描失败")
                onError?.invoke("蓝牙扫描失败（错误码 $errorCode）")
            }
        }
        activeScanCallback = cb
        runCatching { scanner.startScan(null, settings, cb) }.onFailure {
            activeScanCallback = null
            emitPhase(LinkPhase.IDLE, "无法启动蓝牙扫描")
            onError?.invoke("请授予附近设备蓝牙权限后再试")
            return
        }
        val timeout = Runnable {
            if (activeScanCallback === cb) {
                stopScan()
                emitPhase(LinkPhase.IDLE, "未搜索到设备")
                onError?.invoke("未在附近搜索到洗衣机 $deviceName，请靠近机器并确认已通电")
            }
        }
        scanTimeoutRunnable = timeout
        handler.postDelayed(timeout, timeoutMs)
    }

    private fun connectDevice(device: BluetoothDevice) {
        if (queuedInitFrame == null) {
            sessionPwd = ByteArray(4).also { Random.nextBytes(it) }
        }
        rxBuf.clear()
        emitPhase(LinkPhase.CONNECTING, "正在连接洗衣机蓝牙…")
        gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } else {
            @Suppress("DEPRECATION")
            device.connectGatt(context, false, gattCallback)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                handler.post { emitPhase(LinkPhase.CONNECTING, "已连接，正在匹配通信特征…") }
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                handler.post {
                    emitPhase(LinkPhase.IDLE, "蓝牙连接已断开")
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            svcUuid = null
            writeUuid = null
            notifyUuid = null
            for (svc in g.services) {
                for (ch in svc.characteristics) {
                    val p = ch.properties
                    if (p and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                    ) {
                        svcUuid = svc.uuid
                        writeUuid = ch.uuid
                    }
                    if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
                        notifyUuid = ch.uuid
                    }
                }
            }
            val s = svcUuid
            val w = writeUuid
            val n = notifyUuid
            if (s == null || w == null || n == null) {
                handler.post {
                    emitPhase(LinkPhase.IDLE, "特征不匹配")
                    onError?.invoke("该设备未暴露可用的蓝牙读写特征")
                }
                return
            }
            val samePrefix = w.toString().substring(0, 8) == n.toString().substring(0, 8)
            isCatOne = samePrefix && w.toString().lowercase().contains("ff11")
            chunkSize = if (samePrefix) 10 else 20

            val notifyChar = g.getService(s)?.getCharacteristic(n)
            val cccd = notifyChar?.getDescriptor(cccdUuid)
            if (notifyChar == null || cccd == null) {
                handler.post { onError?.invoke("无法开启设备状态通知") }
                return
            }
            g.setCharacteristicNotification(notifyChar, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid != cccdUuid) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                handler.post { onError?.invoke("开启蓝牙通知失败（status=$status）") }
                return
            }
            handler.post { emitPhase(LinkPhase.CONNECTED, "蓝牙已连接，同步状态中…") }
            val firstFrame = queuedInitFrame ?: WasherBleProtocol.buildConnectFrame(sessionPwd)
            queuedInitFrame = null
            writeRaw(firstFrame)
        }

        @Deprecated("API < 33 callback")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val data = ch.value ?: return
            handleIncomingBytes(data)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleIncomingBytes(value)
        }
    }

    private fun handleIncomingBytes(data: ByteArray) {
        if (isCatOne) {
            feedCatOne(data)
        } else {
            feedLegacy(data)
        }
    }

    private fun feedLegacy(data: ByteArray) {
        data.forEach { rxBuf.add(it) }
        while (rxBuf.size >= 6) {
            if ((rxBuf[0].toInt() and 0xFF) != WasherBleProtocol.HEAD ||
                (rxBuf[1].toInt() and 0xFF) != WasherBleProtocol.HEAD
            ) {
                rxBuf.removeAt(0)
                continue
            }
            val need = rxBuf[2].toInt() and 0xFF
            if (need < 6) {
                rxBuf.removeAt(0)
                continue
            }
            if (rxBuf.size < need) return
            val frame = ByteArray(need) { rxBuf[it] }
            repeat(need) { rxBuf.removeAt(0) }
            handleLegacyFrame(frame)
        }
    }

    private fun handleLegacyFrame(frame: ByteArray) {
        if (!WasherBleProtocol.verifyLegacy(frame, sessionPwd)) return
        val code = frame[5].toInt() and 0xFF
        when (code) {
            WasherBleProtocol.CODE_UPDATE_ID -> {
                val rawHex = WasherBleProtocol.toHex(frame)
                if (frame.size >= 14) {
                    val pn = frame.copyOfRange(6, 14)
                    sessionPwd = WasherBleProtocol.deriveNextPwd(sessionPwd, pn)
                }
                writeRaw(WasherBleProtocol.buildAckFrame(code, 0, sessionPwd))
                val cloudReq = pendingCloudStart
                if (cloudReq != null && cloudStage == 1) {
                    cloudStage = 2
                    dispatchCloudControlFrame(cloudReq, rawHex)
                }
            }
            WasherBleProtocol.CODE_UPDATE_STATE -> {
                WasherBleProtocol.parseStateFrame(frame)?.let { state ->
                    handler.post { onState?.invoke(state) }
                }
                writeRaw(WasherBleProtocol.buildAckFrame(code, 0, sessionPwd))
            }
            else -> writeRaw(WasherBleProtocol.buildAckFrame(code, 0, sessionPwd))
        }
    }

    private fun feedCatOne(data: ByteArray) {
        data.forEach { rxBuf.add(it) }
        while (rxBuf.size >= 4) {
            if ((rxBuf[0].toInt() and 0xFF) != WasherBleProtocol.HEAD ||
                (rxBuf[1].toInt() and 0xFF) != WasherBleProtocol.HEAD
            ) {
                rxBuf.removeAt(0)
                continue
            }
            val need = rxBuf[2].toInt() and 0xFF
            if (need < 4 || rxBuf.size < need) return
            val frame = ByteArray(need) { rxBuf[it] }
            repeat(need) { rxBuf.removeAt(0) }
            val code = frame[3].toInt() and 0xFF
            if (code == 0x02 && frame.size > 4) {
                val st = frame[4].toInt() and 0xFF
                handler.post {
                    onState?.invoke(WasherBleState(deviceState = st, rawHex = WasherBleProtocol.toHex(frame)))
                }
            }
            val cloudReq = pendingCloudStart
            if (cloudReq != null && (code == 0x01 || code == 0x02)) {
                dispatchCloudControlFrame(cloudReq, WasherBleProtocol.toHex(frame))
            }
        }
    }

    /** 将设备上报帧交回小依云端获取下一帧并写入设备（保证完整走云端鉴权计费）。 */
    private fun dispatchCloudControlFrame(req: CloudStartRequest, deviceFrameHex: String) {
        ioScope.launch {
            val nextHex = runCatching {
                WasherHttpClient.fetchCloudBleFrame(
                    phone = req.phone,
                    token = req.token,
                    deviceName = req.deviceName,
                    washingMode = req.washingMode,
                    waterLevel = req.waterLevel,
                    stepType = 2,
                    receivedHex = deviceFrameHex
                )
            }.getOrElse { err ->
                handler.post {
                    pendingCloudStart = null
                    onError?.invoke(err.message ?: "获取云端控制帧失败")
                }
                return@launch
            }
            val nextBytes = WasherBleProtocol.fromHex(nextHex)
            if (nextBytes.isEmpty()) {
                handler.post {
                    pendingCloudStart = null
                    onError?.invoke("小依服务端未下发有效控制帧")
                }
                return@launch
            }
            writeRaw(nextBytes)
            pendingCloudStart = null
            handler.post {
                onStartSucceeded?.invoke("云端授信蓝牙指令已发送至 ${req.deviceName}")
            }
        }
    }

    private fun writeRaw(frame: ByteArray) {
        val g = gatt ?: return
        val s = svcUuid ?: return
        val w = writeUuid ?: return
        val ch = g.getService(s)?.getCharacteristic(w) ?: return
        if (!isCatOne) {
            writeCharacteristicCompat(g, ch, frame)
            return
        }
        var offset = 0
        fun sendNext() {
            if (offset >= frame.size) return
            val end = minOf(offset + chunkSize, frame.size)
            writeCharacteristicCompat(g, ch, frame.copyOfRange(offset, end))
            offset = end
            if (offset < frame.size) {
                handler.postDelayed({ sendNext() }, 300L)
            }
        }
        sendNext()
    }

    private fun writeCharacteristicCompat(
        g: BluetoothGatt,
        ch: BluetoothGattCharacteristic,
        payload: ByteArray
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val writeType = if (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }
            g.writeCharacteristic(ch, payload, writeType)
        } else {
            @Suppress("DEPRECATION")
            ch.value = payload
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
    }

    fun stopScan() {
        scanTimeoutRunnable?.let { handler.removeCallbacks(it) }
        scanTimeoutRunnable = null
        activeScanCallback?.let { cb ->
            runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
        }
        activeScanCallback = null
    }

    private fun closeGattOnly() {
        runCatching {
            gatt?.disconnect()
            gatt?.close()
        }
        gatt = null
        rxBuf.clear()
    }

    fun close() {
        stopScan()
        closeGattOnly()
        pendingCloudStart = null
        queuedInitFrame = null
        cloudStage = 0
        emitPhase(LinkPhase.IDLE, "未连接")
    }

    private fun emitPhase(phase: LinkPhase, message: String) {
        onPhaseChanged?.invoke(phase, message)
    }
}
