package com.mju.campus.data.shower

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.util.UUID

sealed interface BleConnectResult {
    data object Ready : BleConnectResult
    /** 连上了但没有 FF00/FF01/FF02 水控服务——说明不是蓝牙直连水表。 */
    data object NoService : BleConnectResult
    data class Failed(val reason: String) : BleConnectResult
}

/**
 * 趣智蓝牙水表 GATT 直连控制器（纯 Kotlin 协程挂起封装）。
 *
 * 协议通道：Service `FF00` / Notify `FF01` / Write `FF02`，
 * 线上帧 `#HEX\n`，单次 20B 分片 + 20ms 间隔 + 逐片等回执。
 */
@SuppressLint("MissingPermission")
class ShowerBleController(private val context: Context) {

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000FF00-0000-1000-8000-00805F9B34FB")
        val NOTIFY_UUID: UUID = UUID.fromString("0000FF01-0000-1000-8000-00805F9B34FB")
        val WRITE_UUID: UUID = UUID.fromString("0000FF02-0000-1000-8000-00805F9B34FB")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private const val CHUNK = 20
        private const val CHUNK_GAP_MS = 20L
        private const val ACK_OK = 0x80
        const val DEFAULT_TIMEOUT_MS = 8_000L

        const val CMD_QUERY = 0x23
        const val CMD_RATE = 0x21
        const val CMD_CLOSE = 0x22
        const val CMD_COLLECT = 0x85
        const val CMD_WRITE_BACK = 0x86
    }

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private val incoming = Channel<Pair<Int, ByteArray>>(Channel.UNLIMITED)
    private val rxBuf = ByteArrayOutputStream()

    private var notifySignal: CompletableDeferred<Boolean>? = null
    private var writeSignal: CompletableDeferred<Boolean>? = null

    @Volatile
    private var ready = false

    @Volatile
    private var sawNoService = false

    val isReady: Boolean get() = ready
    val isBluetoothOn: Boolean get() = adapter?.isEnabled == true

    suspend fun connect(mac: String, timeoutMs: Long = 15_000L): BleConnectResult {
        val a = adapter ?: return BleConnectResult.Failed("本机不支持蓝牙")
        if (!a.isEnabled) return BleConnectResult.Failed("请先开启手机蓝牙")

        val normalized = ShowerMacFormat.normalizeColon(mac)
            ?: return BleConnectResult.Failed("设备蓝牙地址无效")

        val device = try {
            a.getRemoteDevice(normalized)
        } catch (_: Throwable) {
            return BleConnectResult.Failed("无法识别设备蓝牙地址")
        }

        disconnect()
        ready = false
        sawNoService = false
        val notifyDone = CompletableDeferred<Boolean>()
        notifySignal = notifyDone

        return try {
            withTimeout(timeoutMs) {
                gatt = device.connectGatt(context, false, callback)
                when {
                    notifyDone.await() -> BleConnectResult.Ready
                    sawNoService -> BleConnectResult.NoService
                    else -> BleConnectResult.Failed("蓝牙连接中断，请靠近水表重试")
                }
            }
        } catch (_: TimeoutCancellationException) {
            if (sawNoService) BleConnectResult.NoService
            else BleConnectResult.Failed("连接水表超时，请靠近设备后重试")
        } catch (_: SecurityException) {
            BleConnectResult.Failed("缺少蓝牙权限，请在授权后重试")
        } catch (_: Throwable) {
            BleConnectResult.Failed("蓝牙连接异常")
        } finally {
            notifySignal = null
            if (sawNoService || !ready) disconnect()
        }
    }

    fun disconnect() {
        ready = false
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        writeChar = null
        synchronized(rxBuf) { rxBuf.reset() }
        notifySignal?.takeIf { !it.isCompleted }?.complete(false)
        writeSignal?.takeIf { !it.isCompleted }?.complete(false)
    }

    suspend fun query(timeoutMs: Long = DEFAULT_TIMEOUT_MS): BleDeviceQueryState? {
        val payload = sendAndAwait(CMD_QUERY, BleDeviceQueryParser.requestData(), timeoutMs = timeoutMs)
            ?: return null
        return BleDeviceQueryParser.parse(payload)
    }

    suspend fun writeRate(downData: ByteArray, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Boolean {
        val payload = sendAndAwait(CMD_RATE, downData, timeoutMs = timeoutMs) ?: return false
        return payload.isNotEmpty() && (payload[0].toInt() and 0xFF) == ACK_OK
    }

    suspend fun closeValve(timeoutMs: Long = DEFAULT_TIMEOUT_MS): Boolean {
        val payload = sendAndAwait(CMD_CLOSE, byteArrayOf(0), timeoutMs = timeoutMs) ?: return false
        return payload.isNotEmpty() && (payload[0].toInt() and 0xFF) == ACK_OK
    }

    suspend fun collect(timeoutMs: Long = DEFAULT_TIMEOUT_MS): ByteArray? =
        sendAndAwait(CMD_COLLECT, byteArrayOf(0), timeoutMs = timeoutMs)

    suspend fun writeBack(data: ByteArray, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Boolean {
        val payload = sendAndAwait(CMD_WRITE_BACK, data, timeoutMs = timeoutMs) ?: return false
        return payload.isNotEmpty() && (payload[0].toInt() and 0xFF) == ACK_OK
    }

    private suspend fun sendAndAwait(
        cmd: Int,
        data: ByteArray = ByteArray(0),
        replyCmd: Int = cmd,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): ByteArray? {
        if (!ready) return null
        // 先清空旧残留/主动推送帧，再发送新命令
        drainIncoming()
        if (!writeWire(ShowerBleFrame.cmdToWire(cmd, data))) return null
        return try {
            withTimeout(timeoutMs) {
                while (true) {
                    val (gotCmd, payload) = incoming.receive()
                    if (gotCmd == replyCmd) return@withTimeout payload
                }
                @Suppress("UNREACHABLE_CODE") null
            }
        } catch (_: TimeoutCancellationException) {
            null
        }
    }

    private fun drainIncoming() {
        while (incoming.tryReceive().isSuccess) {
            // discard stale frames
        }
    }

    private suspend fun writeWire(wire: ByteArray): Boolean {
        val c = writeChar ?: return false
        val g = gatt ?: return false
        var offset = 0
        while (offset < wire.size) {
            val len = minOf(CHUNK, wire.size - offset)
            val chunk = wire.copyOfRange(offset, offset + len)
            val signal = CompletableDeferred<Boolean>()
            writeSignal = signal

            val accepted = try {
                writeChunk(g, c, chunk)
            } catch (_: Throwable) {
                writeSignal = null
                return false
            }
            if (!accepted) {
                writeSignal = null
                return false
            }
            val ok = try {
                withTimeout(3_000L) { signal.await() }
            } catch (_: TimeoutCancellationException) {
                writeSignal = null
                return false
            }
            writeSignal = null
            if (!ok) return false

            offset += len
            if (offset < wire.size) delay(CHUNK_GAP_MS)
        }
        return true
    }

    private fun writeChunk(
        g: BluetoothGatt,
        c: BluetoothGattCharacteristic,
        chunk: ByteArray
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        g.writeCharacteristic(c, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
            BluetoothStatusCodes.SUCCESS
    } else {
        @Suppress("DEPRECATION")
        c.value = chunk
        @Suppress("DEPRECATION")
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        @Suppress("DEPRECATION")
        g.writeCharacteristic(c)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> runCatching { g.discoverServices() }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    ready = false
                    notifySignal?.takeIf { !it.isCompleted }?.complete(false)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                notifySignal?.takeIf { !it.isCompleted }?.complete(false)
                return
            }
            val svc = g.getService(SERVICE_UUID)
            val notify = svc?.getCharacteristic(NOTIFY_UUID)
            val write = svc?.getCharacteristic(WRITE_UUID)
            if (svc == null || notify == null || write == null) {
                sawNoService = true
                notifySignal?.takeIf { !it.isCompleted }?.complete(false)
                return
            }
            writeChar = write
            runCatching { g.setCharacteristicNotification(notify, true) }
            val cccd = notify.getDescriptor(CCCD_UUID)
            if (cccd == null) {
                notifySignal?.takeIf { !it.isCompleted }?.complete(false)
                return
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(cccd)
                }
            }.onFailure {
                notifySignal?.takeIf { !it.isCompleted }?.complete(false)
            }
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            val ok = status == BluetoothGatt.GATT_SUCCESS
            ready = ok
            notifySignal?.takeIf { !it.isCompleted }?.complete(ok)
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            writeSignal?.takeIf { !it.isCompleted }?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            @Suppress("DEPRECATION")
            val bytes = characteristic.value ?: return
            appendAndDispatch(bytes)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            appendAndDispatch(value)
        }
    }

    private fun appendAndDispatch(bytes: ByteArray) {
        val frames = mutableListOf<ByteArray>()
        synchronized(rxBuf) {
            rxBuf.write(bytes)
            val all = rxBuf.toByteArray()
            var start = 0
            for (i in all.indices) {
                if (all[i].toInt() and 0xFF == ShowerBleFrame.WIRE_END) {
                    frames += all.copyOfRange(start, i + 1)
                    start = i + 1
                }
            }
            rxBuf.reset()
            if (start < all.size) rxBuf.write(all, start, all.size - start)
        }
        for (raw in frames) {
            val frame = ShowerBleFrame.parseWire(raw) ?: continue
            val cmd = ShowerBleFrame.cmdOf(frame)
            val payload = ShowerBleFrame.payloadOf(frame) ?: ByteArray(0)
            incoming.trySend(cmd to payload)
        }
    }
}
