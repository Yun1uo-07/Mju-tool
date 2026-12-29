package com.mju.campus.data.leshuang

import kotlinx.serialization.Serializable

enum class LeshuangMachineState(val code: Int, val label: String) {
    IDLE(1, "空闲"),
    RUNNING(2, "运行中"),
    OFFLINE(3, "离线"),
    FAULT(4, "故障"),
    RESERVED(5, "已被预约"),
    UNKNOWN(0, "未知");

    companion object {
        fun of(code: Int?): LeshuangMachineState = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

data class LeshuangPriceTier(
    val priceId: String,
    val name: String,
    val money: Double,
    val memberMoney: Double,
    val times: Int
) {
    val effectivePrice: Double get() = if (memberMoney > 0.0) memberMoney else money
}

data class LeshuangMachine(
    val sn: Int,
    val typeName: String,
    val address: String,
    val state: LeshuangMachineState,
    val stateLabel: String,
    val online: Boolean,
    val remainingMinutes: Int,
    val prices: List<LeshuangPriceTier>,
    val serviceMobile: String = ""
) {
    val isIdle: Boolean get() = state == LeshuangMachineState.IDLE && online
    val isDryer: Boolean get() = typeName.contains("烘干") || sn in LeshuangCatalog.DRYERS
}

data class LeshuangProfile(
    val userId: String,
    val userName: String,
    val realName: String,
    val mobile: String,
    val balance: Double,
    val giveBalance: Double
) {
    val total: Double get() = balance + giveBalance
}

data class LeshuangCreateOrderResult(
    val orderId: String,
    val payMent: String,
    val needDelay: Boolean,
    val needA1Cmd: Int
)

/** 敏感凭据：个人 userId / 从 GitHub 拉取的只读查询 userId 与缓存 token 均经 SecureStore AES-GCM 存入 mju_secure。 */
@Serializable
data class LeshuangCredential(
    val userId: String = "",
    val cachedToken: String = "",
    val sharedUserId: String = "",
    val sharedToken: String = "",
    val sharedFetchedAt: Long = 0L
) {
    /** 是否已绑定个人账号（解锁个人余额与余额直付）。 */
    val isValid: Boolean get() = userId.isNotBlank()
    /** 是否已有本地保存的公共只读查询 userId（仅用于直连国内 applet.cooleasy.net 查空闲）。 */
    val hasShared: Boolean get() = sharedUserId.isNotBlank()
    val hasAnyCredential: Boolean get() = isValid || hasShared
}

@Serializable
enum class OrderStage { CREATING, STARTING, RUNNING, STOPPING }

@Serializable
data class LeshuangActiveOrder(
    val orderId: String,
    val sn: Int,
    val address: String,
    val priceName: String,
    val money: Double,
    val durationMinutes: Int,
    val startedAtMillis: Long,
    val stage: OrderStage = OrderStage.RUNNING
)

/** 乐爽洗衣非敏感本地配置快照（不含 userId / token）。 */
@Serializable
data class LeshuangConfig(
    val isBound: Boolean = false,
    val userName: String = "",
    val mobile: String = "",
    val lastCash: Double = 0.0,
    val lastGift: Double = 0.0,
    val lastCheck: Long = 0L,
    val pinnedFloor: String = "",
    val onlyIdle: Boolean = false,
    val activeOrder: LeshuangActiveOrder? = null,
    /** 是否已在本地保存从 GitHub 拉取的只读查询配置。 */
    val hasSharedQueryCred: Boolean = false,
    /** 上次从 GitHub 同步只读配置的时间戳（毫秒）。 */
    val sharedSyncedAt: Long = 0L,
    /** 可选：自定义只读配置 JSON 链接（留空则通过国内 8 路镜像拉取仓库默认 config/leshuang-query.json）。 */
    val customConfigUrl: String = ""
) {
    val totalBalance: Double get() = lastCash + lastGift
}

/**
 * 乐爽设备目录（107 台，47 个位置，按区 → 层数排好序）与链接/二维码解析工具。
 */
object LeshuangCatalog {

    val BY_FLOOR: Map<String, List<Int>> = linkedMapOf(
        // 1区
        "1区2A一层" to listOf(801631, 801632, 801633),
        "1区2C一层" to listOf(801634, 801635, 801636),
        "1区3一层洗漱间" to listOf(801603),
        "1区2A二层" to listOf(801642, 801643, 801644),
        "1区2C二层" to listOf(801639, 801640, 801641),
        "1区3二层" to listOf(801613),
        "1区3二层浴室" to listOf(801604),
        "1区2A三层" to listOf(801645, 801646, 801647),
        "1区2C三层" to listOf(801648, 801649, 801650),
        "1区3三层浴室" to listOf(801605, 801606),
        "1区2A四层" to listOf(801654, 801655, 801656),
        "1区2C四层" to listOf(801651, 801652, 801653),
        "1区3四层浴室" to listOf(801607, 801608),
        "1区2A五层" to listOf(801657, 801658, 801659),
        "1区2C五层" to listOf(801660, 801661, 801662),
        "1区3五层浴室" to listOf(801609, 801610),
        "1区2A六层" to listOf(801663, 801664, 801665),
        "1区2C六层" to listOf(801666, 801667, 801668),
        "1区3六层浴室" to listOf(801611, 801612),
        // 2区
        "2区1A一层" to listOf(801714, 801715, 801716),
        "2区1C一层" to listOf(801717, 801718, 801719),
        "2区2A一层" to listOf(801669, 801670),
        "2区2C一层" to listOf(801671, 801672),
        "2区1A二层" to listOf(801711, 801712, 801713),
        "2区1C二层" to listOf(801722, 801723, 801724),
        "2区2A二层" to listOf(801673, 801674),
        "2区2C二层" to listOf(801685),
        "2区1A三层" to listOf(801708, 801709, 801710),
        "2区1C三层" to listOf(801725, 801726),
        "2区2A三层" to listOf(801600, 801601),
        "2区2C三层" to listOf(801684),
        "2区1A四层" to listOf(801704, 801705, 801707),
        "2区1C四层" to listOf(801728, 801729, 801730),
        "2区2A四层" to listOf(801675, 801676),
        "2区2C四层" to listOf(801683),
        "2区1A五层" to listOf(801701, 801702, 801703),
        "2区1C五层" to listOf(801731, 801732, 801755),
        "2区2A五层" to listOf(801677, 801678),
        "2区2C五层" to listOf(801682),
        "2区1A六层" to listOf(801698, 801699, 801700),
        "2区1C六层" to listOf(801734, 801735, 801736),
        "2区2A六层" to listOf(801679, 801680),
        "2区2C六层" to listOf(801681),
        // 独立区域 & 烘干机
        "女生一楼" to listOf(801614, 801615, 801616),
        "民政女生" to listOf(801836),
        "女生大烘干机29号" to listOf(801793),
        "男生大烘干机29号" to listOf(801794)
    )

    val FLOOR_ORDER: List<String> = BY_FLOOR.keys.toList()
    val ALL: List<Int> = BY_FLOOR.values.flatten()
    val DRYERS: Set<Int> = setOf(801793, 801794)

    val DISTRICTS: List<String> = listOf("全部", "1区", "2区", "烘干/其他")

    fun floorsForDistrict(district: String): List<String> = when (district) {
        "1区" -> FLOOR_ORDER.filter { it.startsWith("1区") }
        "2区" -> FLOOR_ORDER.filter { it.startsWith("2区") }
        "烘干/其他" -> FLOOR_ORDER.filter { !it.startsWith("1区") && !it.startsWith("2区") }
        else -> FLOOR_ORDER
    }

    /**
     * 从任意链接、剪贴板文本或纯 UUID 中提取标准小写 36 位 `userId`。
     */
    fun extractUserId(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
            .find(s)?.let { return it.value.lowercase() }
        Regex("(?<![0-9a-fA-F])[0-9a-fA-F]{32}(?![0-9a-fA-F])")
            .find(s)?.let { m ->
                val h = m.value.lowercase()
                return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-" +
                    "${h.substring(16, 20)}-${h.substring(20)}"
            }
        return null
    }

    /**
     * 从扫码链接（如 `https://c.cooleasy.net/801699`、`machineSn=801699`）或纯数字中提取 6 位设备号。
     */
    fun extractMachineSn(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        Regex("""(?:machineSn|sn)=(\d{5,8})""", RegexOption.IGNORE_CASE)
            .find(s)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        Regex("""cooleasy\.net/(\d{5,8})""", RegexOption.IGNORE_CASE)
            .find(s)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        Regex("""(?<!\d)(\d{6})(?!\d)""")
            .find(s)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return s.toIntOrNull()?.takeIf { it in 10000..99999999 }
    }
}
