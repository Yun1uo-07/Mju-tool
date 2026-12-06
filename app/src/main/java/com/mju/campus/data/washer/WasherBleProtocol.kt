package com.mju.campus.data.washer

/**
 * 小依洗衣机 BLE 私有协议纯算法层（无 Android 依赖，可完整运行 JVM 单元测试）。
 *
 * - Legacy 一代帧：`AA AA | LEN | CHK_LO | CHK_HI | CODE | PAYLOAD`
 * - CatOne 二代帧：`AA AA | LEN | CODE | PAYLOAD`（含 SM4 密钥交错）
 */
object WasherBleProtocol {

    const val HEAD = 0xAA
    const val CODE_CONNECT = 0x00
    const val CODE_UPDATE_ID = 0x01
    const val CODE_UPDATE_STATE = 0x02
    const val CODE_CONTROL = 0x03
    const val CODE_ACK = 0xFE

    val LEN_BLE = mapOf(
        CODE_CONNECT to 0x0A,
        CODE_UPDATE_ID to 0x18,
        CODE_UPDATE_STATE to 0x0B,
        CODE_CONTROL to 0x10,
        CODE_ACK to 0x07
    )

    val DEVICE_SETTING = intArrayOf(0x10, 0x11, 0x12, 0x13) // 0开机 1关机 2暂停 3恢复
    val MODE_SETTING = intArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08)
    val WASHING_LEVEL = intArrayOf(0x01, 0x02, 0x03)

    /** 4 路分道累加和校验，写回 `frame[3..4]` 并返回副本。 */
    fun applyChecksum(frame: ByteArray, key4: ByteArray): ByteArray {
        require(frame.size >= 6) { "帧长度不足 6 字节" }
        require(key4.size >= 4) { "会话密钥不足 4 字节" }
        val b = frame.copyOf()
        b[3] = 0
        b[4] = 0
        val lane = IntArray(4)
        for (i in 0 until 4) {
            var s = 0
            var j = i
            while (j < b.size) {
                s = (s + (b[j].toInt() and 0xFF)) and 0xFF
                j += 4
            }
            lane[i] = s
        }
        val lo = (lane[0] + lane[2] + (key4[0].toInt() and 0xFF) + (key4[2].toInt() and 0xFF)) and 0xFF
        val hi = (lane[1] + lane[3] + (key4[1].toInt() and 0xFF) + (key4[3].toInt() and 0xFF) + lo) and 0xFF
        b[3] = lo.toByte()
        b[4] = hi.toByte()
        return b
    }

    fun verifyLegacy(frame: ByteArray, key4: ByteArray): Boolean {
        if (frame.size < 6 || key4.size < 4) return false
        if ((frame[0].toInt() and 0xFF) != HEAD || (frame[1].toInt() and 0xFF) != HEAD) return false
        val calc = applyChecksum(frame, key4)
        return calc[3] == frame[3] && calc[4] == frame[4]
    }

    fun buildConnectFrame(key4: ByteArray): ByteArray {
        require(key4.size == 4) { "建链密钥必须为 4 字节" }
        val head = byteArrayOf(
            HEAD.toByte(),
            HEAD.toByte(),
            LEN_BLE.getValue(CODE_CONNECT).toByte(),
            0,
            0,
            CODE_CONNECT.toByte()
        )
        return applyChecksum(head + key4, key4)
    }

    /** 应答帧（协议约定 LEN 字段写 0x07，实际载荷含 code + result 共 8 字节）。 */
    fun buildAckFrame(code: Int, result: Int, key4: ByteArray): ByteArray {
        val frame = byteArrayOf(
            HEAD.toByte(),
            HEAD.toByte(),
            LEN_BLE.getValue(CODE_ACK).toByte(),
            0,
            0,
            CODE_ACK.toByte(),
            code.toByte(),
            result.toByte()
        )
        return applyChecksum(frame, key4)
    }

    /**
     * 构造 16 字节 legacy 控制帧。
     * @param whenTime `"yyyy-MM-dd HH:mm:ss"`
     */
    fun buildControlFrame(
        setting: Int,
        mode: Int,
        level: Int,
        key4: ByteArray,
        whenTime: String
    ): ByteArray {
        require(setting in DEVICE_SETTING.indices) { "无效 setting: $setting" }
        require(mode in 1..MODE_SETTING.size) { "无效 mode: $mode" }
        require(level in 1..WASHING_LEVEL.size) { "无效 level: $level" }
        require(whenTime.length >= 19) { "时间格式需为 yyyy-MM-dd HH:mm:ss" }

        val body = byteArrayOf(
            DEVICE_SETTING[setting].toByte(),
            MODE_SETTING[mode - 1].toByte(),
            WASHING_LEVEL[level - 1].toByte(),
            0x01
        )
        for (i in 0 until 4) {
            body[i] = ((body[i].toInt() and 0xFF) xor (key4[i].toInt() and 0xFF)).toByte()
        }
        val head = byteArrayOf(
            HEAD.toByte(),
            HEAD.toByte(),
            LEN_BLE.getValue(CODE_CONTROL).toByte(),
            0,
            0,
            CODE_CONTROL.toByte()
        )
        val tail = byteArrayOf(
            whenTime.substring(2, 4).toInt().toByte(),
            whenTime.substring(6, 7).toInt().toByte(),
            whenTime.substring(8, 10).toInt().toByte(),
            whenTime.substring(11, 13).toInt().toByte(),
            whenTime.substring(14, 16).toInt().toByte(),
            whenTime.substring(17, 19).toInt().toByte()
        )
        return applyChecksum(head + body + tail, key4)
    }

    /** 收到设备 `0x01` PN 帧后轮换 4 字节会话密钥。 */
    fun deriveNextPwd(key4: ByteArray, pn8: ByteArray): ByteArray {
        require(key4.size >= 4 && pn8.size >= 8)
        val a0 = ((pn8[0].toInt() and 0xFF) + (pn8[4].toInt() and 0xFF)) and 0xFF
        val a1 = (pn8[1].toInt() and 0xFF) xor (pn8[5].toInt() and 0xFF)
        val a2 = ((pn8[2].toInt() and 0xFF) * (pn8[6].toInt() and 0xFF)) and 0xFF
        val a3 = ((pn8[7].toInt() and 0xFF) xor (pn8[3].toInt() and 0xFF)).inv() and 0xFF
        val delta = intArrayOf(a0, a1, a2, a3)
        return ByteArray(4) { i -> (((key4[i].toInt() and 0xFF) + delta[i]) and 0xFF).toByte() }
    }

    fun parseStateFrame(frame: ByteArray): WasherBleState? {
        if (frame.size < 11) return null
        return WasherBleState(
            deviceState = frame[6].toInt() and 0xFF,
            washingState = frame[7].toInt() and 0xFF,
            leftMinutes = frame[8].toInt() and 0xFF,
            buttonState = frame[9].toInt() and 0xFF,
            controlState = frame[10].toInt() and 0xFF,
            rawHex = toHex(frame)
        )
    }

    /** CatOne 代 16 字节 SM4 密钥交错。 */
    fun sm4KeyOf(server8: ByteArray, device8: ByteArray): ByteArray {
        require(server8.size >= 8 && device8.size >= 8)
        return byteArrayOf(
            server8[0], server8[1], server8[2], device8[0], device8[1], device8[2],
            server8[3], server8[4], server8[5], device8[3], device8[4], device8[5],
            server8[6], server8[7], device8[6], device8[7]
        )
    }

    fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }

    fun fromHex(hex: String): ByteArray {
        val clean = hex.trim().replace(" ", "")
        if (clean.length % 2 != 0 || clean.isEmpty()) return ByteArray(0)
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
