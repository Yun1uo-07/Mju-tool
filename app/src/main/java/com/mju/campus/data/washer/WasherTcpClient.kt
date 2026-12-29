package com.mju.campus.data.washer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * 小依洗衣机 TCP 10227 长连接客户端（设备清单 CMD04/05 与实时状态 CMD06/07）。
 *
 * 帧结构：
 * - `0..1`：帧头 `0x55 0x55`
 * - `2`：版本号 `0x00`
 * - `3..6`：整帧长度（uint32 小端，含 11 字节头）
 * - `7..10`：MD5 派生校验（校验位清零后取 digest[0], digest[7], digest[14], 0x00）
 * - `11..`：`cmd(1B)` + 可选 `GZIP(JSON)`
 */
object WasherTcpClient {

    private const val HOST = "www.qtx2015.com"
    private const val PORT = 10227
    private const val HEADER_LEN = 11

    const val CMD_CONNECT = 0x00
    const val CMD_LOGIN_PERMIT = 0x01
    const val CMD_LOGIN = 0x02
    const val CMD_LOGIN_RESPOND = 0x03
    const val CMD_GET_DEVICE_LIST = 0x04
    const val CMD_DEVICE_LIST = 0x05
    const val CMD_GET_DEVICE_STATUS = 0x06
    const val CMD_DEVICE_STATUS = 0x07
    const val CMD_CONTROL = 0x08
    const val CMD_CONTROL_RESULT = 0x09
    const val CMD_EXCEPTION = 0xFF

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    internal data class ParsedTcpFrame(
        val cmd: Int,
        val json: JsonElement?,
        val rawBody: ByteArray,
        val checksumOk: Boolean
    )

    // ============================================================ 对外同步查询（在 Dispatchers.IO 调用）
    /** 拉取当前账号绑定的设备列表（CMD00 → CMD02 → CMD04 → CMD05）。 */
    fun fetchDevices(token: String, timeoutMs: Int = 12_000): List<WasherDevice> {
        if (token.isBlank()) throw IOException("未登录小依账号")
        return withSession(token, timeoutMs) { session ->
            session.send(buildFrame(CMD_GET_DEVICE_LIST))
            val frames = session.readUntil(3500L) { it.cmd == CMD_DEVICE_LIST || it.cmd == CMD_EXCEPTION }
            val err = frames.firstOrNull { it.cmd == CMD_EXCEPTION }
            if (err != null) throw IOException(extractExceptionInfo(err.json))
            val listFrame = frames.firstOrNull { it.cmd == CMD_DEVICE_LIST }
                ?: return@withSession emptyList()
            val arr = listFrame.json as? JsonArray ?: return@withSession emptyList()
            arr.mapNotNull { (it as? JsonObject)?.let(WasherHttpClient::parseDevice) }
        }
    }

    /** 查询指定设备的实时运行状态与剩余分钟（CMD06 → CMD07）。 */
    fun queryDeviceStatus(token: String, deviceName: String, timeoutMs: Int = 10_000): WasherDevice? {
        if (token.isBlank() || deviceName.isBlank()) return null
        return withSession(token, timeoutMs) { session ->
            val payload = """{"name":${JsonPrimitive(deviceName.trim())}}""".toByteArray(Charsets.UTF_8)
            session.send(buildFrame(CMD_GET_DEVICE_STATUS, payload))
            val frames = session.readUntil(3500L) { it.cmd == CMD_DEVICE_STATUS || it.cmd == CMD_EXCEPTION }
            val statusFrame = frames.firstOrNull { it.cmd == CMD_DEVICE_STATUS } ?: return@withSession null
            val root = statusFrame.json as? JsonObject ?: return@withSession null
            val devObj = (root["device"] as? JsonObject) ?: root
            WasherHttpClient.parseDevice(devObj)
        }
    }

    internal class BeforeDispatchException(cause: IOException) : IOException(cause)

    /**
     * 通过官方 TCP 10227 `CMD08_ControlDevice` 下发联网启动指令（由小依服务端校验月卡/余额并计费）。
     *
     * @param payCategory 5=包月洗衣（设备有剩余月卡天数），1=按次/钱包余额洗衣
     */
    fun sendOnlineControl(
        token: String,
        device: WasherDevice,
        washingMode: Int,
        waterLevel: Int,
        payCategory: Int = if (device.remainDays > 0) 5 else 1,
        timeoutMs: Int = 12_000
    ): WasherDevice? {
        if (token.isBlank()) throw IOException("未登录小依账号")
        if (device.name.isBlank()) throw IOException("缺少设备编号")
        var mayHaveSent = false
        try {
            return withSession(token, timeoutMs) { session ->
                val payload = buildControlPayload(device, washingMode, waterLevel, payCategory)
                val frame = buildFrame(CMD_CONTROL, payload)
                mayHaveSent = true
                session.send(frame)
                val frames = session.readUntil(5000L) {
                    it.cmd == CMD_CONTROL_RESULT || it.cmd == CMD_DEVICE_STATUS || it.cmd == CMD_EXCEPTION
                }
                val ex = frames.firstOrNull { it.cmd == CMD_EXCEPTION }
                if (ex != null) throw IOException(extractExceptionInfo(ex.json))
                val resultFrame = frames.firstOrNull {
                    it.cmd == CMD_CONTROL_RESULT || it.cmd == CMD_DEVICE_STATUS
                } ?: throw IOException("指令已发出但未收到设备回执，请稍后刷新查看状态")
                val root = resultFrame.json as? JsonObject ?: return@withSession null
                val devObj = (root["rawDevice"] as? JsonObject)
                    ?: (root["device"] as? JsonObject)
                    ?: root
                WasherHttpClient.parseDevice(devObj)
            }
        } catch (error: IOException) {
            if (!mayHaveSent) throw BeforeDispatchException(error)
            throw error
        }
    }

    internal fun buildControlPayload(
        device: WasherDevice,
        washingMode: Int,
        waterLevel: Int,
        payCategory: Int
    ): ByteArray {
        // 严格对齐 ProtocolUtils.prepareTransfer(ControlDeviceInfo) 输出结构：
        // rawDevice.status = "10" (WashingDevice.Status.CONTROL_START)
        val rawDevice = buildJsonObject {
            put("hardType", device.hardType)
            put("type", device.type)
            put("id", device.id.ifBlank { "4" })
            put("name", device.name)
            put("areaCode", device.areaCode)
            put("areaName", device.areaName)
            put("online", device.online)
            put("status", "10")
            put("remainDays", device.remainDays)
            put("freezen", device.freezen)
            put("freezenTime", device.firmwareVersion)
            put("borrowMoney", device.borrowMoney)
            put("washMode", washingMode)
            put("waterLevel", waterLevel)
            put("washStatus", device.washStatus)
            put("leftMinutes", device.leftMinutes)
            put("strongTime", device.strongTime)
            put("standTime", device.standTime)
            put("fastTime", device.fastTime)
            put("dryerTime", device.dryerTime)
            put("three", device.three)
        }
        val ctrlInfo = buildJsonObject {
            put("device", JsonNull)
            put("ctrlStaIdx", JsonNull)
            put("rawDevice", rawDevice)
            put("mask", JsonNull)
        }
        val root = buildJsonObject {
            put("ctrlinfo", ctrlInfo)
            put("cardNumber", JsonNull)
            put("cardPass", "xiaoyi2")
            put("payCategory", payCategory)
        }
        return root.toString().toByteArray(Charsets.UTF_8)
    }

    // ============================================================ 会话管理
    private class TcpSession(private val socket: Socket) {
        private var buffer = ByteArray(0)

        fun send(frame: ByteArray) {
            socket.getOutputStream().write(frame)
            socket.getOutputStream().flush()
        }

        fun readUntil(waitMs: Long, stopWhen: (ParsedTcpFrame) -> Boolean): List<ParsedTcpFrame> {
            val collected = ArrayList<ParsedTcpFrame>()
            val deadline = System.currentTimeMillis() + waitMs
            val input = socket.getInputStream()
            val chunk = ByteArray(16 * 1024)
            while (System.currentTimeMillis() < deadline) {
                val n = try {
                    input.read(chunk)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                if (n < 0) break
                if (n > 0) {
                    buffer = concat(buffer, chunk, n)
                    val (rawFrames, rest) = splitFrames(buffer)
                    buffer = rest
                    for (rf in rawFrames) {
                        val parsed = parseFrame(rf) ?: continue
                        collected += parsed
                        if (stopWhen(parsed)) return collected
                    }
                }
            }
            return collected
        }
    }

    private fun <T> withSession(token: String, timeoutMs: Int, block: (TcpSession) -> T): T {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(HOST, PORT), timeoutMs)
            socket.soTimeout = 1500
            val session = TcpSession(socket)

            // 1) CMD00 建连 -> 等 CMD01
            session.send(buildFrame(CMD_CONNECT))
            val permitFrames = session.readUntil(3000L) {
                it.cmd == CMD_LOGIN_PERMIT || it.cmd == CMD_EXCEPTION
            }
            if (permitFrames.none { it.cmd == CMD_LOGIN_PERMIT }) {
                throw IOException("小依状态服务未响应握手，请稍后重试")
            }

            // 2) CMD02 用 HTTP 登录拿到的 token 鉴权 -> 等 CMD03
            val loginBody = """{"username":${JsonPrimitive(token.trim())},"password":null,"phoneId":null}"""
                .toByteArray(Charsets.UTF_8)
            session.send(buildFrame(CMD_LOGIN, loginBody))
            val loginFrames = session.readUntil(3500L) {
                it.cmd == CMD_LOGIN_RESPOND || it.cmd == CMD_EXCEPTION
            }
            val ex = loginFrames.firstOrNull { it.cmd == CMD_EXCEPTION }
            if (ex != null) throw IOException(extractExceptionInfo(ex.json))
            val respObj = loginFrames.firstOrNull { it.cmd == CMD_LOGIN_RESPOND }?.json as? JsonObject
                ?: throw IOException("小依状态服务登录超时")
            val ok = (respObj["result"] as? JsonPrimitive)?.booleanOrNull ?: false
            if (!ok) {
                throw IOException("登录状态已过期，请重新登录小依账号")
            }

            return block(session)
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun extractExceptionInfo(el: JsonElement?): String {
        val obj = el as? JsonObject ?: return "小依服务返回异常"
        val info = (obj["info"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return when {
            info.contains("username not exist", ignoreCase = true) -> "登录状态已失效，请重新登录小依账号"
            info.isNotBlank() -> "小依服务异常：$info"
            else -> "小依服务返回异常"
        }
    }

    // ============================================================ 帧编解码（纯函数，可单测）
    internal fun computeChecksum(frame: ByteArray): ByteArray {
        val tmp = frame.copyOf()
        tmp[7] = 0
        tmp[8] = 0
        tmp[9] = 0
        tmp[10] = 0
        val digest = MessageDigest.getInstance("MD5").digest(tmp)
        return byteArrayOf(digest[0], digest[7], digest[14], 0)
    }

    internal fun buildFrame(cmd: Int, payload: ByteArray? = null): ByteArray {
        val body = if (payload != null && payload.isNotEmpty()) {
            byteArrayOf(cmd.toByte()) + gzipCompress(payload)
        } else {
            byteArrayOf(cmd.toByte())
        }
        val total = HEADER_LEN + body.size
        val frame = ByteArray(total)
        frame[0] = 0x55
        frame[1] = 0x55
        frame[2] = 0x00
        frame[3] = (total and 0xFF).toByte()
        frame[4] = ((total ushr 8) and 0xFF).toByte()
        frame[5] = ((total ushr 16) and 0xFF).toByte()
        frame[6] = ((total ushr 24) and 0xFF).toByte()
        System.arraycopy(body, 0, frame, HEADER_LEN, body.size)
        val chk = computeChecksum(frame)
        System.arraycopy(chk, 0, frame, 7, 4)
        return frame
    }

    internal fun verifyFrame(frame: ByteArray): Boolean {
        if (frame.size < HEADER_LEN) return false
        if (frame[0] != 0x55.toByte() || frame[1] != 0x55.toByte()) return false
        val chk = computeChecksum(frame)
        return chk[0] == frame[7] && chk[1] == frame[8] && chk[2] == frame[9] && chk[3] == frame[10]
    }

    internal fun splitFrames(input: ByteArray): Pair<List<ByteArray>, ByteArray> {
        val frames = ArrayList<ByteArray>()
        var offset = 0
        while (input.size - offset >= HEADER_LEN) {
            val headIdx = findHead(input, offset)
            if (headIdx < 0) return frames to ByteArray(0)
            offset = headIdx
            if (input.size - offset < HEADER_LEN) break
            val total = readIntLE(input, offset + 3)
            if (total < HEADER_LEN || total > 4 * 1024 * 1024) {
                offset += 2
                continue
            }
            if (input.size - offset < total) break
            frames += input.copyOfRange(offset, offset + total)
            offset += total
        }
        val rest = if (offset < input.size) input.copyOfRange(offset, input.size) else ByteArray(0)
        return frames to rest
    }

    internal fun parseFrame(frame: ByteArray): ParsedTcpFrame? {
        if (frame.size <= HEADER_LEN) return null
        val cmd = frame[HEADER_LEN].toInt() and 0xFF
        val rest = frame.copyOfRange(HEADER_LEN + 1, frame.size)
        val raw = if (rest.isEmpty()) ByteArray(0) else gunzipOrRaw(rest)
        val parsedJson = if (raw.isNotEmpty()) {
            runCatching { json.parseToJsonElement(raw.toString(Charsets.UTF_8)) }.getOrNull()
        } else null
        return ParsedTcpFrame(
            cmd = cmd,
            json = parsedJson,
            rawBody = raw,
            checksumOk = verifyFrame(frame)
        )
    }

    private fun gzipCompress(data: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(data) }
        return baos.toByteArray()
    }

    private fun gunzipOrRaw(data: ByteArray): ByteArray =
        runCatching {
            GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }
        }.getOrDefault(data)

    private fun findHead(buf: ByteArray, from: Int): Int {
        var i = from
        while (i + 1 < buf.size) {
            if (buf[i] == 0x55.toByte() && buf[i + 1] == 0x55.toByte()) return i
            i++
        }
        return -1
    }

    private fun readIntLE(buf: ByteArray, off: Int): Int =
        (buf[off].toInt() and 0xFF) or
            ((buf[off + 1].toInt() and 0xFF) shl 8) or
            ((buf[off + 2].toInt() and 0xFF) shl 16) or
            ((buf[off + 3].toInt() and 0xFF) shl 24)

    private fun concat(a: ByteArray, b: ByteArray, bLen: Int): ByteArray {
        val out = ByteArray(a.size + bLen)
        System.arraycopy(a, 0, out, 0, a.size)
        System.arraycopy(b, 0, out, a.size, bLen)
        return out
    }
}
