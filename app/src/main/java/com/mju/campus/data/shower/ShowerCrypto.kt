package com.mju.campus.data.shower

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 趣智校园纯 Kotlin 加密与签名集合（零 native .so 依赖）：
 * 1. [encryptPassword]：密码 MD5 后取末尾 10 位大写；
 * 2. [smsSecret]：短信验证码接口 secret（手机号前3 + 后4 + "klcx" 的 MD5 小写）；
 * 3. [signRateOrder] / [signUpload] / [signFail]：蓝牙通道嵌套 MD5 签名；
 * 4. [decryptClData]：蓝牙结算写回 `clData` 的 AES-128-ECB 解密（用于 0x86 清理设备记录）。
 */
object ShowerCrypto {

    /** 蓝牙通道外层固定密钥（自带 `&key=` 前缀，属算法规范） */
    private const val BLE_OUTER_KEY = "&key=sign-kailu-855c74a88b8b494187c99b08b8c9a744"

    /** 凯路设备域 AES-128-ECB 密钥（用于解密结算 clData） */
    private const val CL_AES_KEY = "20210118klcx@002"

    fun encryptPassword(plain: String): String {
        val md5 = md5Hex(plain)
        return if (md5.length >= 10) md5.takeLast(10).uppercase() else md5.uppercase()
    }

    fun smsSecret(telephone: String): String {
        val clean = telephone.trim()
        require(clean.length == 11) { "需要 11 位手机号" }
        return md5Hex(clean.take(3) + clean.takeLast(4) + "klcx")
    }

    fun bleSign(sessionKey: String, raw: String): String {
        require(sessionKey.isNotEmpty()) { "sessionKey 为空" }
        val inner = md5Hex(raw + "&key=" + sessionKey)
        return md5Hex(inner + BLE_OUTER_KEY)
    }

    /** key 按字典序升序拼接 `key1value1key2value2...`；value 为 null 时连同 key 跳过。 */
    fun rawOf(params: Map<String, String?>): String =
        params.keys.sorted().joinToString("") { k ->
            val v = params[k] ?: return@joinToString ""
            k + v
        }

    fun macType(devType: Int, a1: Int): String =
        String.format("%02x%02x", devType and 0xFF, a1 and 0xFF)

    fun signRateOrder(
        loginCode: String,
        telephone: String,
        deviceId: String,
        xfModel: String,
        randomNumber: String
    ): String = bleSign(
        loginCode,
        rawOf(
            mapOf(
                "telephone" to telephone,
                "deviceId" to deviceId,
                "xfModel" to xfModel,
                "randomNumber" to randomNumber.lowercase()
            )
        )
    )

    /** ⚠️ xfData 必须小写，大写会被服务端以 170 拒签。 */
    fun signUpload(loginCode: String, telephone: String, xfData: String): String =
        bleSign(
            loginCode,
            rawOf(
                mapOf(
                    "loginCode" to loginCode,
                    "telephone" to telephone,
                    "xfData" to xfData.lowercase()
                )
            )
        )

    fun signFail(loginCode: String, telephone: String, consumeDate: String): String =
        bleSign(
            loginCode,
            rawOf(
                mapOf(
                    "consumeDate" to consumeDate,
                    "loginCode" to loginCode,
                    "telephone" to telephone
                )
            )
        )

    /**
     * 解密蓝牙上传结算响应中的 `clData`（格式 `<前缀>-<dataHex>`），
     * 返回 `-` 之后的十六进制写回数据（供 0x86 清除设备离线记录）。
     */
    fun decryptClData(cipherText: String): String? {
        if (cipherText.isBlank()) return null
        return try {
            val decoded = base64Decode(cipherText)
            val decrypted = if (decoded.isNotEmpty() && decoded.size % 16 == 0) {
                val cipher = Cipher.getInstance("AES/ECB/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(CL_AES_KEY.toByteArray(Charsets.US_ASCII), "AES"))
                cipher.doFinal(decoded)
            } else {
                decoded
            }
            stripPaddingToText(decrypted).takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        }
    }

    fun extractWriteBackHex(clData: String?): String? {
        if (clData.isNullOrBlank()) return null
        val plain = decryptClData(clData) ?: return null
        return plain.substringAfter("-", "").trim().takeIf { it.isNotEmpty() }
    }

    fun md5Hex(s: String): String =
        MessageDigest.getInstance("MD5")
            .digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun mask(s: String): String =
        if (s.length <= 6) "***" else s.take(3) + "***" + s.takeLast(3)

    private fun stripPaddingToText(decrypted: ByteArray): String {
        val n = decrypted.size
        if (n == 0) return ""
        val last = decrypted[n - 1].toInt() and 0xFF
        var effective = decrypted
        if (last in 1..n) {
            val start = n - last
            for (i in n - 1 downTo start) {
                if ((decrypted[i].toInt() and 0xFF) != last) return ""
            }
            effective = decrypted.copyOf(n - last)
        }
        val zeroIndex = effective.indexOfFirst { it.toInt() == 0 }
        val end = if (zeroIndex >= 0) zeroIndex else effective.size
        return String(effective, 0, end, Charsets.UTF_8)
    }

    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private fun base64Decode(input: String): ByteArray {
        val out = ByteArrayOutputStream()
        val quad = IntArray(4)
        var cnt = 0
        for (ch in input) {
            if (ch == '=') break
            val idx = B64_ALPHABET.indexOf(ch)
            if (idx < 0) break
            quad[cnt++] = idx
            if (cnt == 4) {
                out.write(((quad[0] shl 2) or ((quad[1] and 0x30) shr 4)) and 0xFF)
                out.write((((quad[1] and 0x0F) shl 4) or ((quad[2] and 0x3C) shr 2)) and 0xFF)
                out.write((((quad[2] and 0x03) shl 6) or quad[3]) and 0xFF)
                cnt = 0
            }
        }
        if (cnt == 2) {
            out.write(((quad[0] shl 2) or ((quad[1] and 0x30) shr 4)) and 0xFF)
        } else if (cnt == 3) {
            out.write(((quad[0] shl 2) or ((quad[1] and 0x30) shr 4)) and 0xFF)
            out.write((((quad[1] and 0x0F) shl 4) or ((quad[2] and 0x3C) shr 2)) and 0xFF)
        }
        return out.toByteArray()
    }
}
