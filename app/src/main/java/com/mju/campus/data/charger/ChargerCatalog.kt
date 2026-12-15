package com.mju.campus.data.charger

/**
 * 闽江学院校内已验证充电桩静态目录（壹米快联 / 智能C型 10 口充电桩）：
 * - 已确认 20 台（G581388~G581408 排除未注册的 G581406）+ 抽样确认 3 台（G581410/G581420/G581450），共 23 台 230 口；
 * - 避免每次打开页面枚举调用限流极严的 `equipmentPara`，后续新增设备可通过扫码/输编号动态补录并持久化。
 */
object ChargerCatalog {

    const val DEFAULT_ZONE = "闽江二区一"
    const val DEFAULT_PRICE_DESC = "充满自动断电，1元/4小时（不足按4小时）；2元/8小时（超4小时按8小时）"
    const val DEFAULT_POWER_OFF_TIP = "每晚 23:00 后自动断电且订单清零，请先插好充电器再扫码付款避免空载结束。"
    const val WECHAT_LOGIN_URL = "https://www.washpayer.com/userLogin?l=G581405&chargeIndex=1"
    const val ALIPAY_MINI_APP_ID = "2021004128639148"
    const val MJU_AGENT_ID = "63759b0c00304878f025aac9"

    /** 内置零成本 GitHub Actions 定时快照模式标识（自动走国内多镜像容灾） */
    const val BUILTIN_SNAPSHOT_KEY = "builtin:github-snapshot"

    /**
     * 零成本 GitHub Actions 快照国内多镜像列表（无服务器、无域名）：
     * 工作流推送孤立分支 `charger-data` 后会自动调用 `purge.jsdelivr.net` 刷清边缘缓存。
     */
    val BUILTIN_SNAPSHOT_MIRRORS: List<String> = listOf(
        "https://cdn.jsdelivr.net/gh/Yun1uo-07/Mju-tool@charger-data/status.json",
        "https://fastly.jsdelivr.net/gh/Yun1uo-07/Mju-tool@charger-data/status.json",
        "https://ghfast.top/https://raw.githubusercontent.com/Yun1uo-07/Mju-tool/charger-data/status.json",
        "https://raw.githubusercontent.com/Yun1uo-07/Mju-tool/charger-data/status.json"
    )

    /**
     * 自定义项目组中转接口默认地址（留空时自动静默尝试内置多镜像快照，不可用时无感保持免登目录模式）。
     */
    const val DEFAULT_RELAY_URL = ""

    val BUILT_IN_DEVICES: List<ChargerDeviceMeta> = listOf(
        // 闽江一区二（8 台）
        ChargerDeviceMeta("G581388", "闽江一区二", "661e0de97a7624a813a736c8", "闽江学院", "863482060912520"),
        ChargerDeviceMeta("G581390", "闽江一区二", "661e0de97a7624a813a736c8", "闽江学院", "863482060897135"),
        ChargerDeviceMeta("G581398", "闽江一区二", "661e0de97a7624a813a736c8", "闽江学院", "863482060930753"),
        ChargerDeviceMeta("G581399", "闽江一区二", "661e0de97a7624a813a736c8", "闽江学院", "863482060902281"),
        ChargerDeviceMeta("G581401", "闽江一区二", "661e0de97a7624a813a736c8", "闽江学院", "863482060902299"),
        ChargerDeviceMeta("G581402", "闽江一区二", "661e0de97a7624a813a736c8", "闽江学院", "863482060930688"),
        ChargerDeviceMeta("G581403", "闽江一区二", "661e0de97a7624a813a736c8", "闽江学院"),
        ChargerDeviceMeta("G581450", "闽江一区二", "661e0de97a7624a813a736c8", "闽江学院"),

        // 闽江二区一（6 台）
        ChargerDeviceMeta("G581389", "闽江二区一", "661e0e0e7a7624a813a97804", "闽江学院", "863482060926710"),
        ChargerDeviceMeta("G581395", "闽江二区一", "661e0e0e7a7624a813a97804", "闽江学院", "863482060926728"),
        ChargerDeviceMeta("G581396", "闽江二区一", "661e0e0e7a7624a813a97804", "闽江学院", "863482060902562"),
        ChargerDeviceMeta("G581397", "闽江二区一", "661e0e0e7a7624a813a97804", "闽江学院", "863482060930761"),
        ChargerDeviceMeta("G581404", "闽江二区一", "661e0e0e7a7624a813a97804", "闽江学院"),
        ChargerDeviceMeta("G581405", "闽江二区一", "661e0e0e7a7624a813a97804", "闽江学院", "863482060913395"),

        // 闽江二区三（物业处）（3 台）
        ChargerDeviceMeta("G581391", "闽江二区三（物业处）", "661e0e397a7624a813ac1fbd", "闽江学院", "863482060930746"),
        ChargerDeviceMeta("G581392", "闽江二区三（物业处）", "661e0e397a7624a813ac1fbd", "闽江学院", "863482060902406"),
        ChargerDeviceMeta("G581408", "闽江二区三（物业处）", "661e0e397a7624a813ac1fbd", "闽江学院"),

        // 闽江三区七（6 台）
        ChargerDeviceMeta("G581393", "闽江三区七", "661e0f407a7624a813bbf796", "闽江学院", "863482060902398"),
        ChargerDeviceMeta("G581394", "闽江三区七", "661e0f407a7624a813bbf796", "闽江学院", "863482060902554"),
        ChargerDeviceMeta("G581400", "闽江三区七", "661e0f407a7624a813bbf796", "闽江学院", "863482060897192"),
        ChargerDeviceMeta("G581407", "闽江三区七", "661e0f407a7624a813bbf796", "闽江学院"),
        ChargerDeviceMeta("G581410", "闽江三区七", "661e0f407a7624a813bbf796", "闽江学院"),
        ChargerDeviceMeta("G581420", "闽江三区七", "661e0f407a7624a813bbf796", "闽江学院")
    )

    private val QUERY_CODE_REGEX = Regex("""(?i)(?:logicalCode|[?&]l)=([A-Z]\d{5,8})""")
    private val DIRECT_CODE_REGEX = Regex("""(?i)\b([A-Z]\d{5,8})\b""")
    private val SIX_DIGIT_REGEX = Regex("""^\d{6}$""")

    /**
     * 从桩身二维码 URL（如 `https://www.washpayer.com/userLogin?l=G581405&chargeIndex=3`）
     * 或手输文本（如 `G581405` / `581405`）中提取标准化设备逻辑编号。
     */
    fun parseLogicalCode(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        QUERY_CODE_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it.uppercase() }
        DIRECT_CODE_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it.uppercase() }
        if (SIX_DIGIT_REGEX.matches(text)) return "G$text"
        return null
    }

    /**
     * 构造官方支付宝小程序直达深链（来源：实测 `www.washpayer.com/pages/mp-alipay.html`）：
     * 无需任何 Cookie / 登录态，点任意校内桩可直接跳支付宝打开该台充电桩的实时端口页。
     */
    fun buildAlipaySchemeUrl(logicalCode: String, chargeIndex: String = ""): String {
        val code = logicalCode.trim().uppercase()
        val rawQuery = buildString {
            append("logicalCode=").append(code)
            if (chargeIndex.isNotBlank()) append("&chargeIndex=").append(chargeIndex.trim())
            append("&agentId=").append(MJU_AGENT_ID)
        }
        val encodedQuery = java.net.URLEncoder.encode(rawQuery, "UTF-8")
        return "alipays://platformapi/startapp?appId=$ALIPAY_MINI_APP_ID&page=pages/device/index&query=$encodedQuery"
    }

    /** 支付宝通用跳转链接兜底（未直接响应 alipays:// 时用浏览器唤起） */
    fun buildAlipayWebFallbackUrl(logicalCode: String, chargeIndex: String = ""): String {
        val scheme = buildAlipaySchemeUrl(logicalCode, chargeIndex)
        return "https://ds.alipay.com/?scheme=${java.net.URLEncoder.encode(scheme, "UTF-8")}"
    }
}
