package com.mju.campus.data.pickup

import com.mju.campus.data.pickup.model.ExpressItem
import com.mju.campus.data.pickup.model.Platform

/**
 * 闽江学院校内两大取件站点：
 * - 东门快递站：中通快递、申通快递
 * - 三堂菜鸟驿站（第三食堂旁）：其余全部快递
 */
enum class CampusPickupStation(
    val id: String,
    val displayName: String,
    val shortName: String,
    val landmark: String,
    val coverageHint: String,
    val mapQuery: String,
    val accentHex: Long,
) {
    EAST_GATE(
        id = "east_gate",
        displayName = "东门快递站",
        shortName = "东门快递站",
        landmark = "东门门卫室旁",
        coverageHint = "中通快递 · 申通快递",
        mapQuery = "东门快递站",
        accentHex = 0xFFF97316L,
    ),
    THIRD_CANTEEN_CAINIAO(
        id = "third_canteen",
        displayName = "三堂菜鸟驿站",
        shortName = "三堂菜鸟驿站",
        landmark = "第三食堂旁 · 菜鸟驿站",
        coverageHint = "圆通 / 韵达 / 极兔 / 顺丰 / 京东 / 邮政EMS / 德邦 / 其他",
        mapQuery = "三堂菜鸟驿站",
        accentHex = 0xFF14B8A6L,
    ),
}

/**
 * 校内常见快递品牌目录与所属取件点映射。
 */
enum class ExpressCarrier(
    val code: String,
    val displayName: String,
    val shortLabel: String,
    val monogram: String,
    val brandColorHex: Long,
    val brandDarkHex: Long,
    val station: CampusPickupStation,
    val matchTokens: List<String>,
) {
    ZTO(
        code = "ZTO",
        displayName = "中通快递",
        shortLabel = "中通",
        monogram = "中通",
        brandColorHex = 0xFF1677FFL,
        brandDarkHex = 0xFF0958D9L,
        station = CampusPickupStation.EAST_GATE,
        matchTokens = listOf("中通", "ZTO"),
    ),
    STO(
        code = "STO",
        displayName = "申通快递",
        shortLabel = "申通",
        monogram = "申通",
        brandColorHex = 0xFFF97316L,
        brandDarkHex = 0xFFEA580CL,
        station = CampusPickupStation.EAST_GATE,
        matchTokens = listOf("申通", "STO"),
    ),
    YTO(
        code = "YTO",
        displayName = "圆通速递",
        shortLabel = "圆通",
        monogram = "圆通",
        brandColorHex = 0xFF7C3AEDL,
        brandDarkHex = 0xFF5B21B6L,
        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
        matchTokens = listOf("圆通", "YTO", "妈妈驿站", "如意邻里"),
    ),
    YUNDA(
        code = "YUNDA",
        displayName = "韵达快递",
        shortLabel = "韵达",
        monogram = "韵达",
        brandColorHex = 0xFFD97706L,
        brandDarkHex = 0xFFB45309L,
        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
        matchTokens = listOf("韵达", "YUNDA", "YD"),
    ),
    JT(
        code = "JT",
        displayName = "极兔速递",
        shortLabel = "极兔",
        monogram = "极兔",
        brandColorHex = 0xFFEF4444L,
        brandDarkHex = 0xFFDC2626L,
        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
        matchTokens = listOf("极兔", "J&T", "JITU", "JT"),
    ),
    SF(
        code = "SF",
        displayName = "顺丰速运",
        shortLabel = "顺丰",
        monogram = "顺丰",
        brandColorHex = 0xFF1E293BL,
        brandDarkHex = 0xFF0F172AL,
        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
        matchTokens = listOf("顺丰", "SF", "丰巢"),
    ),
    JD(
        code = "JD",
        displayName = "京东物流",
        shortLabel = "京东",
        monogram = "京东",
        brandColorHex = 0xFFDC2626L,
        brandDarkHex = 0xFF991B1BL,
        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
        matchTokens = listOf("京东", "JD", "JDL"),
    ),
    EMS(
        code = "EMS",
        displayName = "中国邮政/EMS",
        shortLabel = "邮政",
        monogram = "邮政",
        brandColorHex = 0xFF16A34AL,
        brandDarkHex = 0xFF15803DL,
        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
        matchTokens = listOf("邮政", "EMS", "POSTB", "CHINA POST", "中邮"),
    ),
    DEPPON(
        code = "DEPPON",
        displayName = "德邦快递",
        shortLabel = "德邦",
        monogram = "德邦",
        brandColorHex = 0xFF1D4ED8L,
        brandDarkHex = 0xFF1E3A8AL,
        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
        matchTokens = listOf("德邦", "DEPPON", "DBKD", "DOP"),
    ),
    CAINIAO(
        code = "CAINIAO",
        displayName = "菜鸟速递",
        shortLabel = "菜鸟",
        monogram = "菜鸟",
        brandColorHex = 0xFF0284C7L,
        brandDarkHex = 0xFF0369A1L,
        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
        matchTokens = listOf("菜鸟速递", "丹鸟", "CNSD", "DANNIAO"),
    ),
    OTHER(
        code = "OTHER",
        displayName = "其他快递",
        shortLabel = "其他",
        monogram = "快递",
        brandColorHex = 0xFF64748BL,
        brandDarkHex = 0xFF475569L,
        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
        matchTokens = emptyList(),
    );

    companion object {
        /** 展示在校内位置指南中的 10 个主流快递品牌（不含兜底 OTHER） */
        val MAJOR_CARRIERS: List<ExpressCarrier> = listOf(
            ZTO, STO, YTO, YUNDA, JT, SF, JD, EMS, DEPPON, CAINIAO
        )

        fun forStation(station: CampusPickupStation): List<ExpressCarrier> =
            MAJOR_CARRIERS.filter { it.station == station }
    }
}

data class ResolvedExpressLocation(
    val carrier: ExpressCarrier,
    val station: CampusPickupStation,
)

/**
 * 快递品牌与校内取件站点自动识别引擎：
 * 优先级：平台承运商字段 -> 摘要文案 -> 运单号前缀/号段规律 -> 站点名提示 -> 来源平台兜底。
 */
object ExpressCarrierResolver {
    private val DIGITS_ONLY = Regex("^\\d+$")

    fun resolve(item: ExpressItem): ResolvedExpressLocation {
        val carrier = resolveCarrier(
            courierRaw = item.courier,
            summary = item.summary,
            trackingNo = item.trackingNo,
            station = item.station,
            stationAddress = item.stationAddress,
            platform = item.platform,
        )
        val station = resolveStation(
            carrier = carrier,
            stationText = item.station,
            stationAddress = item.stationAddress,
        )
        return ResolvedExpressLocation(carrier = carrier, station = station)
    }

    fun resolveCarrier(
        courierRaw: String?,
        summary: String? = null,
        trackingNo: String? = null,
        station: String? = null,
        stationAddress: String? = null,
        platform: Platform? = null,
    ): ExpressCarrier {
        matchText(courierRaw)?.let { return it }
        matchText(summary)?.let { return it }
        matchTrackingNo(trackingNo)?.let { return it }
        matchText(station)?.let { return it }
        matchText(stationAddress)?.let { return it }
        return when (platform) {
            Platform.SF -> ExpressCarrier.SF
            Platform.JD -> ExpressCarrier.JD
            Platform.RYLL -> ExpressCarrier.YTO
            else -> ExpressCarrier.OTHER
        }
    }

    fun resolveStation(
        carrier: ExpressCarrier,
        stationText: String? = null,
        stationAddress: String? = null,
    ): CampusPickupStation {
        if (carrier != ExpressCarrier.OTHER) return carrier.station
        val combined = "${stationText.orEmpty()} ${stationAddress.orEmpty()}"
        if (combined.contains("东门")) return CampusPickupStation.EAST_GATE
        return CampusPickupStation.THIRD_CANTEEN_CAINIAO
    }

    fun matchText(raw: String?): ExpressCarrier? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val upper = text.uppercase()
        for (carrier in ExpressCarrier.MAJOR_CARRIERS) {
            if (carrier.code == upper) return carrier
        }
        // 精确短码匹配（如 "承运：ZTO" / "cp:STO"），避免英文词中误包含两字母码
        val tokenRegex = Regex("[A-Z0-9&]+")
        val upperTokens = tokenRegex.findAll(upper).map { it.value }.toSet()
        for (carrier in ExpressCarrier.MAJOR_CARRIERS) {
            for (kw in carrier.matchTokens) {
                val isAscii = kw.all { it.code < 128 }
                if (isAscii) {
                    if (kw.uppercase() in upperTokens) return carrier
                } else {
                    if (text.contains(kw)) return carrier
                }
            }
        }
        return null
    }

    fun matchTrackingNo(rawNo: String?): ExpressCarrier? {
        val no = rawNo?.trim()?.uppercase().orEmpty()
        if (no.length < 8) return null
        return when {
            no.startsWith("ZTO") -> ExpressCarrier.ZTO
            no.startsWith("STO") -> ExpressCarrier.STO
            no.startsWith("YTO") || no.startsWith("YT") -> ExpressCarrier.YTO
            no.startsWith("YD") -> ExpressCarrier.YUNDA
            no.startsWith("JT") -> ExpressCarrier.JT
            no.startsWith("SF") -> ExpressCarrier.SF
            no.startsWith("JD") -> ExpressCarrier.JD
            no.startsWith("DPK") || no.startsWith("DP") -> ExpressCarrier.DEPPON
            no.startsWith("CN") -> ExpressCarrier.CAINIAO
            no.startsWith("EMS") || no.startsWith("EA") || no.startsWith("EB") ||
                no.startsWith("EE") || no.startsWith("EH") -> ExpressCarrier.EMS
            DIGITS_ONLY.matches(no) -> matchNumericTrackingNo(no)
            else -> null
        }
    }

    private fun matchNumericTrackingNo(no: String): ExpressCarrier? = when {
        // 中通纯数字单号：14 位 73/75/78 开头
        no.length == 14 && (no.startsWith("73") || no.startsWith("75") || no.startsWith("78")) ->
            ExpressCarrier.ZTO
        // 申通纯数字单号：15 位 77 开头
        no.length == 15 && no.startsWith("77") ->
            ExpressCarrier.STO
        // 韵达纯数字单号：13~15 位 31/38/39/43/46 开头
        no.length in 13..15 && (
            no.startsWith("31") || no.startsWith("38") || no.startsWith("39") ||
                no.startsWith("43") || no.startsWith("46")
            ) -> ExpressCarrier.YUNDA
        // 中国邮政/EMS 纯数字单号：13 位 97/98/99/11/12 开头
        no.length == 13 && (
            no.startsWith("97") || no.startsWith("98") || no.startsWith("99") ||
                no.startsWith("11") || no.startsWith("12")
            ) -> ExpressCarrier.EMS
        else -> null
    }
}
