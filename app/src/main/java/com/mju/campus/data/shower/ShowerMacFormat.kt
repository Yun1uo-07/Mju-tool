package com.mju.campus.data.shower

/**
 * 蓝牙水表的「空口广播地址 ↔ 服务端台账 MAC」换算与二维码 MAC 解析。
 *
 * 部分学校蓝牙水表使用随机静态地址（首字节最高两位为 `11`），
 * 空口扫描地址（如 `C0:15:83:04:D3:00`）与服务端台账 MAC（`00:15:83:04:D3:00`）差首字节最高两位：
 * - 查 `/device/info/mac`：原样优先，未命中再试清掉最高两位后的派生地址；
 * - 蓝牙 `getRemoteDevice()`：带冒号大写，且必要时置上最高两位。
 */
object ShowerMacFormat {

    /** 规范化为 12 位无分隔大写 HEX，非法返回 null。 */
    fun normalizePlain(mac: String): String? {
        val hex = mac.filter { it.isLetterOrDigit() }.uppercase()
        if (hex.length != 12) return null
        if (!hex.all { it in '0'..'9' || it in 'A'..'F' }) return null
        return hex
    }

    /** 规范化为带冒号大写 MAC（`AA:BB:CC:DD:EE:FF`），供 `BluetoothAdapter.getRemoteDevice()` 与接口查询。 */
    fun normalizeColon(mac: String): String? =
        normalizePlain(mac)?.chunked(2)?.joinToString(":")

    /**
     * 解析设备二维码或手动输入的 MAC：
     * 支持 `KLCXKJ-Water,W,C47F0A048E3A`、12 位纯 HEX、带冒号/横杠的 MAC。
     * 返回带冒号大写 MAC。
     */
    fun parseQrToColonMac(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val parts = s.split(',')
        val candidate = when {
            parts.size >= 3 -> parts[2]
            else -> s
        }
        return normalizeColon(candidate)
    }

    /** 查 `/device/info/mac` 依次尝试的候选列表（原样带冒号优先，其次去高两位小写无分隔）。 */
    fun lookupVariants(mac: String): List<String> {
        val colon = normalizeColon(mac) ?: return listOf(mac.trim())
        val canon = normalizePlain(mac) ?: return listOf(colon)
        val out = mutableListOf(colon)
        publicAddressOf(canon)?.let { derived ->
            val derivedColon = derived.chunked(2).joinToString(":")
            if (derivedColon != colon) {
                out.add(derivedColon)
                out.add(derived.lowercase())
            }
        }
        return out.distinct()
    }

    /** 空口广播地址 → 台账 MAC（清首字节最高两位）；本来就是公开地址返回 null。 */
    fun publicAddressOf(mac: String): String? {
        val canon = normalizePlain(mac) ?: return null
        val first = canon.substring(0, 2).toIntOrNull(16) ?: return null
        if (first and 0xC0 == 0) return null
        return (first and 0x3F).toString(16).uppercase().padStart(2, '0') + canon.substring(2)
    }

    /** 台账 MAC → 蓝牙连接地址（置首字节最高两位为 1，返回带冒号大写 MAC）。 */
    fun connectAddressFor(ledgerMac: String): String {
        val canon = normalizePlain(ledgerMac) ?: return ledgerMac
        val first = canon.substring(0, 2).toIntOrNull(16) ?: return normalizeColon(canon) ?: ledgerMac
        val resolved = if (first and 0xC0 != 0) {
            canon
        } else {
            (first or 0xC0).toString(16).uppercase().padStart(2, '0') + canon.substring(2)
        }
        return resolved.chunked(2).joinToString(":")
    }
}
