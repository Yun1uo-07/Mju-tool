package com.mju.campus.data.water

import com.mju.campus.BuildConfig
import com.mju.campus.data.net.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.FormBody
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 亚都直饮水个人账号查询客户端。
 *
 * 统一以「直饮水用户 ID（`uid`）」作为主标识，仅调用标准 HTTP 业务接口：
 * - `GET /water/rechargeApi/getRecharges`：按手机号或 `uid` 关联直饮水会员 `uid` 与学校信息（覆盖未建水卡档案的纯直饮水用户）；
 * - `GET /water/xcxApi/userList` + `userInfo`：检索水卡/洗浴档案，获取实时钱包（本金 + 赠送）与实体水卡状态；
 * - `GET /water/xcxApi/walletLogs`：按 `uid` 分页查询账单流水与最新余额快照；
 * - `GET /water/withdrawApi/getLogs` / `orderApi/getReports`：手机号补充索引（仅用于关联本人 `uid`）；
 * - `POST /water/xcxApi/saveUserInfo`：完善本人水卡资料。
 *
 * 不包含任何越权通道、凭据伪造或代下单逻辑；充值统一引导至微信官方页面完成。
 */
object WaterClient {

    private const val DEFAULT_BASE = "http://water.admin.yadujingshui.com"

    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

    private val base: String
        get() = BuildConfig.WATER_BASE.ifBlank { DEFAULT_BASE }.trimEnd('/')

    /** 官方充值页（需在微信内置浏览器中打开）。 */
    val officialRechargeUrl: String get() = "$base/water/user/recharge"

    private val http by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    internal data class RechargeHit(
        val uid: Int,
        val mobile: String? = null,
        val school: String? = null,
        val lastPayTime: String? = null
    )

    internal data class WithdrawHit(
        val uid: Int,
        val mobile: String? = null,
        val money: Double? = null,
        val give: Double? = null
    )

    // ------------------------------------------------------------ 统一检索入口
    /**
     * 按手机号、直饮水 `uid` 或姓名检索本人账号。
     *
     * 所有结果统一归一化到真实的直饮水 `uid`（`lookupUid`），
     * 避免把水卡档案自增编号当作 `uid` 展示或因编号重叠误命中他人账号。
     */
    fun search(raw: String, onProgress: (String) -> Unit = {}): WaterSearchOutcome {
        val text = raw.trim()
        if (text.isBlank()) {
            return WaterSearchOutcome(
                users = emptyList(),
                query = raw,
                kind = WaterQueryKind.NAME,
                diagnostics = listOf("请输入手机号、直饮水 UID 或姓名")
            )
        }
        val digits = normalizePhone(text)
        val kind = when {
            digits.matches(Regex("""1\d{10}""")) -> WaterQueryKind.PHONE
            text.all { it.isDigit() } -> WaterQueryKind.ID
            else -> WaterQueryKind.NAME
        }
        val diagnostics = ArrayList<String>()
        return when (kind) {
            WaterQueryKind.PHONE -> searchByPhone(digits, text, diagnostics, onProgress)
            WaterQueryKind.ID -> searchByUid(text.toIntOrNull() ?: 0, text, diagnostics, onProgress)
            WaterQueryKind.NAME -> searchByName(text, diagnostics, onProgress)
        }
    }

    /** 兼容调用：按手机号检索。 */
    fun queryByPhone(phone: String): List<WaterUser> =
        search(phone).users

    /** 兼容调用：按姓名检索。 */
    fun queryByName(name: String): List<WaterUser> =
        search(name).users

    /**
     * 按直饮水 `uid` 查询账号；若未查到流水或充值记录，再尝试按档案编号兜底。
     */
    fun queryById(id: Int): WaterUser? {
        if (id <= 0) return null
        queryMemberByUid(id)?.let { return it }
        return queryArchiveById(id)
    }

    /**
     * 刷新本地已绑定的个人账号，严格按绑定类型刷新，不串号。
     */
    fun refreshBound(config: WaterConfig): WaterUser? {
        if (!config.isBound) return null
        val savedName = config.name.takeIf { it.isNotBlank() }
        val savedMobile = config.mobile.takeIf { it.isNotBlank() }
        val savedSchool = config.school.takeIf { it.isNotBlank() }
        return if (config.membersOnly) {
            val targetUid = config.uid.takeIf { it > 0 } ?: config.userId
            queryMemberByUid(
                uid = targetUid,
                savedName = savedName,
                savedMobile = savedMobile,
                savedSchool = savedSchool
            )
        } else {
            val archive = queryArchiveById(config.userId)
            if (archive != null) {
                val filledSchool = archive.school ?: savedSchool
                archive.copy(school = filledSchool)
            } else {
                val targetUid = config.uid.takeIf { it > 0 } ?: return null
                queryMemberByUid(
                    uid = targetUid,
                    savedName = savedName,
                    savedMobile = savedMobile,
                    savedSchool = savedSchool
                )
            }
        }
    }

    // ------------------------------------------------------------ 手机号检索（多源合并，按 uid 去重）
    private fun searchByPhone(
        digits: String,
        raw: String,
        diagnostics: MutableList<String>,
        onProgress: (String) -> Unit
    ): WaterSearchOutcome {
        // 按 uid（无 uid 的旧档案用负的 archiveId 做临时键）合并来自多个标准接口的候选
        val mergedByKey = LinkedHashMap<Int, WaterUser>()

        // 1) 水卡/洗浴档案（实时余额 + 实体水卡信息）
        onProgress("正在查询水卡档案…")
        val archives = runCatching { archiveUsersByPhone(digits) }.getOrDefault(emptyList())
        archives.forEach { user ->
            val key = user.lookupUid.takeIf { it > 0 } ?: -user.id
            mergedByKey[key] = user
        }

        // 2) 直饮水充值记录（覆盖所有充值过的纯直饮水用户，直接返回真实 uid 与学校）
        onProgress("正在同步直饮水会员 UID…")
        val rechargeHits = runCatching { queryRechargesByMobile(digits) }.getOrDefault(emptyList())
        for (hit in rechargeHits) {
            val existing = mergedByKey[hit.uid]
            if (existing != null) {
                if (existing.school.isNullOrBlank() && !hit.school.isNullOrBlank()) {
                    mergedByKey[hit.uid] = existing.copy(school = hit.school)
                }
            } else {
                val member = queryMemberByUid(
                    uid = hit.uid,
                    savedMobile = hit.mobile ?: digits,
                    savedSchool = hit.school,
                    fallbackTime = hit.lastPayTime,
                    allowWithoutLogs = true
                )
                if (member != null) {
                    mergedByKey[hit.uid] = member
                }
            }
        }

        // 3) 若前两个接口都未命中，再查提现与工单反馈记录补充关联 uid
        if (mergedByKey.isEmpty()) {
            onProgress("正在检索历史提现与订单记录…")
            val withdrawHits = runCatching { queryWithdrawsByMobile(digits) }.getOrDefault(emptyList())
            for (hit in withdrawHits) {
                if (mergedByKey.containsKey(hit.uid)) continue
                val total = if (hit.money != null || hit.give != null) {
                    (hit.money ?: 0.0) + (hit.give ?: 0.0)
                } else null
                val logUser = queryMemberByUid(
                    uid = hit.uid,
                    savedMobile = hit.mobile ?: digits,
                    allowWithoutLogs = true
                )
                mergedByKey[hit.uid] = if (total != null) {
                    (logUser ?: WaterUser(id = hit.uid, uid = hit.uid, mobile = hit.mobile ?: digits, source = WaterSource.MEMBERS))
                        .copy(
                            balance = total,
                            money = hit.money,
                            give = hit.give,
                            balanceSource = WaterBalanceSource.WALLET
                        )
                } else {
                    logUser ?: continue
                }
            }
        }
        if (mergedByKey.isEmpty()) {
            val reportUids = runCatching { queryReportUidsByMobile(digits) }.getOrDefault(emptyList())
            for (uid in reportUids) {
                if (mergedByKey.containsKey(uid)) continue
                queryMemberByUid(uid = uid, savedMobile = digits, allowWithoutLogs = true)?.let {
                    mergedByKey[uid] = it
                }
            }
        }

        val users = sortUsers(mergedByKey.values.toList())
        if (users.isEmpty()) {
            diagnostics += "该手机号在水卡档案与历史充值记录中均未匹配到账号"
            diagnostics += "若你在微信「亚都直饮水」未绑定该手机号或从未充值过，请直接在微信个人中心顶部查看纯数字「ID：xxxxxx」后输入查询"
            return WaterSearchOutcome(emptyList(), raw, WaterQueryKind.PHONE, diagnostics)
        }
        if (users.size > 1) {
            diagnostics += "该手机号关联了 ${users.size} 个直饮水 UID，已按余额从高到低排序，请核对后选择本人账号"
        }
        return WaterSearchOutcome(
            users = users,
            query = raw,
            kind = WaterQueryKind.PHONE,
            diagnostics = diagnostics,
            usedMembersFallback = users.any { it.source == WaterSource.MEMBERS }
        )
    }

    // ------------------------------------------------------------ 数字 UID 检索（以 uid 为主，避免档案号串号）
    private fun searchByUid(
        uid: Int,
        raw: String,
        diagnostics: MutableList<String>,
        onProgress: (String) -> Unit
    ): WaterSearchOutcome {
        if (uid <= 0) {
            return WaterSearchOutcome(emptyList(), raw, WaterQueryKind.ID, listOf("直饮水 UID 必须是正整数"))
        }

        onProgress("正在按直饮水 UID #$uid 查询充值与账单…")
        val rechargeHit = runCatching { queryRechargeByUid(uid) }.getOrNull()
        val withdrawHit = if (rechargeHit == null) {
            runCatching { queryWithdrawByUid(uid) }.getOrNull()
        } else null

        val knownMobile = rechargeHit?.mobile ?: withdrawHit?.mobile
        val knownSchool = rechargeHit?.school

        // 若已知该 uid 对应的手机号，优先在水卡档案中精确匹配 archive.uid == uid，拿到实时本金+赠送与水卡信息
        if (!knownMobile.isNullOrBlank()) {
            onProgress("正在匹配该 UID 对应的实时钱包…")
            val matchedArchive = runCatching { archiveUsersByPhone(normalizePhone(knownMobile)) }
                .getOrDefault(emptyList())
                .firstOrNull { it.lookupUid == uid }
            if (matchedArchive != null) {
                val enriched = matchedArchive.copy(school = matchedArchive.school ?: knownSchool)
                return WaterSearchOutcome(listOf(enriched), raw, WaterQueryKind.ID, diagnostics)
            }
        }

        val memberUser = queryMemberByUid(
            uid = uid,
            savedMobile = knownMobile,
            savedSchool = knownSchool,
            fallbackTime = rechargeHit?.lastPayTime,
            allowWithoutLogs = rechargeHit != null || withdrawHit != null
        )
        if (memberUser != null) {
            val enriched = if (memberUser.balance == null && withdrawHit != null &&
                (withdrawHit.money != null || withdrawHit.give != null)
            ) {
                val total = (withdrawHit.money ?: 0.0) + (withdrawHit.give ?: 0.0)
                memberUser.copy(
                    balance = total,
                    money = withdrawHit.money,
                    give = withdrawHit.give,
                    balanceSource = WaterBalanceSource.WALLET
                )
            } else {
                memberUser
            }
            return WaterSearchOutcome(
                users = listOf(enriched),
                query = raw,
                kind = WaterQueryKind.ID,
                diagnostics = diagnostics,
                usedMembersFallback = true
            )
        }

        // 仅当按 uid 查不到任何账单/充值记录时，才尝试按水卡档案编号兜底，并明确标注其真实 uid
        onProgress("未查到 UID #$uid 的账单记录，尝试按水卡档案号核对…")
        val archiveUser = runCatching { queryArchiveById(uid) }.getOrNull()
        if (archiveUser != null) {
            val realUid = archiveUser.lookupUid
            val note = if (realUid > 0 && realUid != uid) {
                "你输入的是水卡档案编号 #$uid，该账号对应的直饮水 UID 为 $realUid"
            } else {
                null
            }
            return WaterSearchOutcome(
                users = listOf(archiveUser.copy(note = note)),
                query = raw,
                kind = WaterQueryKind.ID,
                diagnostics = diagnostics
            )
        }

        diagnostics += "未查到 UID #$uid 的账单或充值记录"
        diagnostics += "请确认输入的是微信「亚都直饮水」个人中心顶部显示的纯数字 ID（全新未消费且未充值过的账号可能尚无账单记录）"
        return WaterSearchOutcome(emptyList(), raw, WaterQueryKind.ID, diagnostics)
    }

    // ------------------------------------------------------------ 姓名检索
    private fun searchByName(
        name: String,
        diagnostics: MutableList<String>,
        onProgress: (String) -> Unit
    ): WaterSearchOutcome {
        onProgress("正在按姓名查询水卡档案…")
        val matched = runCatching { archiveUsersByName(name) }.getOrDefault(emptyList())
        if (matched.isNotEmpty()) {
            val dedup = LinkedHashMap<Int, WaterUser>()
            matched.forEach { u ->
                val key = u.lookupUid.takeIf { it > 0 } ?: -u.id
                if (!dedup.containsKey(key)) dedup[key] = u
            }
            val list = sortUsers(dedup.values.toList())
            if (list.size > 1) {
                diagnostics += "找到 ${list.size} 个同名档案，请核对 UID、手机号或余额后选择本人账号"
            }
            return WaterSearchOutcome(list, name, WaterQueryKind.NAME, diagnostics)
        }
        diagnostics += "按姓名未找到已建档记录，建议直接输入手机号或直饮水 UID 查询"
        return WaterSearchOutcome(emptyList(), name, WaterQueryKind.NAME, diagnostics)
    }

    // ------------------------------------------------------------ 标准业务接口
    private fun queryArchiveById(id: Int): WaterUser? {
        if (id <= 0) return null
        val text = httpGet("$base/water/xcxApi/userInfo?id=$id") ?: return null
        return parseUserJson(text)
    }

    private fun archiveUsersByPhone(phone: String): List<WaterUser> {
        if (!phone.matches(Regex("""1\d{10}"""))) return emptyList()
        val encoded = URLEncoder.encode(phone, "UTF-8")
        return fetchArchiveList("$base/water/xcxApi/userList?mobile=$encoded&page=1&page_size=20")
    }

    private fun archiveUsersByName(name: String): List<WaterUser> {
        if (name.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(name.trim(), "UTF-8")
        return fetchArchiveList("$base/water/xcxApi/userList?name=$encoded&page=1&page_size=15")
    }

    /** 列表接口仅返回基础档案，补查一次详情接口拿到实时余额、真实 uid 与实体卡状态。 */
    private fun fetchArchiveList(url: String): List<WaterUser> {
        val text = httpGet(url) ?: return emptyList()
        val root = parseJsonObject(text) ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()
        val seenIds = HashSet<Int>()
        val rows = ArrayList<WaterUser>()
        for (elem in data) {
            val item = elem as? JsonObject ?: continue
            val id = intOrNull(item, "id") ?: 0
            if (id <= 0 || !seenIds.add(id)) continue
            rows += queryArchiveById(id) ?: parseUser(item) ?: continue
        }
        return rows
    }

    /** 通过充值接口按手机号查找所有直饮水 `uid` 与学校名称（按最近充值倒序去重）。 */
    private fun queryRechargesByMobile(phone: String): List<RechargeHit> {
        if (!phone.matches(Regex("""1\d{10}"""))) return emptyList()
        val encoded = URLEncoder.encode(phone, "UTF-8")
        val text = httpGet("$base/water/rechargeApi/getRecharges?mobile=$encoded&page=1&page_size=50")
            ?: return emptyList()
        return parseRechargesJson(text)
    }

    /** 通过充值接口按 `uid` 补充手机号与学校名称。 */
    private fun queryRechargeByUid(uid: Int): RechargeHit? {
        if (uid <= 0) return null
        val text = httpGet("$base/water/rechargeApi/getRecharges?uid=$uid&page=1&page_size=1")
            ?: return null
        return parseRechargesJson(text).firstOrNull { it.uid == uid }
    }

    /** 通过提现记录接口按手机号补充 `uid` 与实时钱包余额。 */
    private fun queryWithdrawsByMobile(phone: String): List<WithdrawHit> {
        if (!phone.matches(Regex("""1\d{10}"""))) return emptyList()
        val encoded = URLEncoder.encode(phone, "UTF-8")
        val text = httpGet("$base/water/withdrawApi/getLogs?mobile=$encoded&page=1&page_size=20")
            ?: return emptyList()
        return parseWithdrawsJson(text)
    }

    private fun queryWithdrawByUid(uid: Int): WithdrawHit? {
        if (uid <= 0) return null
        val text = httpGet("$base/water/withdrawApi/getLogs?uid=$uid&page=1&page_size=1")
            ?: return null
        return parseWithdrawsJson(text).firstOrNull { it.uid == uid }
    }

    /** 通过订单反馈接口按手机号补充 `uid`。 */
    private fun queryReportUidsByMobile(phone: String): List<Int> {
        if (!phone.matches(Regex("""1\d{10}"""))) return emptyList()
        val encoded = URLEncoder.encode(phone, "UTF-8")
        val text = httpGet("$base/water/orderApi/getReports?mobile=$encoded&page=1&page_size=20")
            ?: return emptyList()
        val root = parseJsonObject(text) ?: return emptyList()
        val arr = root["data"] as? JsonArray ?: return emptyList()
        val seen = LinkedHashSet<Int>()
        for (elem in arr) {
            val obj = elem as? JsonObject ?: continue
            intOrNull(obj, "uid")?.let { seen += it }
        }
        return seen.toList()
    }

    /**
     * 按直饮水 `uid` 通过标准流水接口获取最近一笔账单的余额快照。
     */
    private fun queryMemberByUid(
        uid: Int,
        savedName: String? = null,
        savedMobile: String? = null,
        savedSchool: String? = null,
        fallbackTime: String? = null,
        allowWithoutLogs: Boolean = false
    ): WaterUser? {
        if (uid <= 0) return null
        val page = runCatching { queryWalletLogs(uid = uid, page = 1, pageSize = 1) }.getOrNull()
        val latest = page?.logs?.firstOrNull()
        if (!allowWithoutLogs && (page == null || (page.total <= 0 && latest == null))) return null
        val timeText = latest?.addTime?.takeIf { it.isNotBlank() } ?: fallbackTime
        return WaterUser(
            id = uid,
            uid = uid,
            name = savedName,
            mobile = savedMobile,
            school = savedSchool,
            balance = latest?.balance,
            balanceSource = if (latest?.balance != null) {
                WaterBalanceSource.LOG_SNAPSHOT
            } else {
                WaterBalanceSource.UNKNOWN
            },
            source = WaterSource.MEMBERS,
            note = if (!timeText.isNullOrBlank()) {
                "余额取自最近一笔账单快照（$timeText）"
            } else {
                "直饮水 UID 账号"
            }
        )
    }

    private fun httpGet(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty().trim()
            if (!response.isSuccessful || !text.startsWith("{")) return null
            return text
        }
    }

    // ------------------------------------------------------------ 账单流水
    /**
     * 分页查询账户余额变动流水。
     *
     * @param uid 直饮水用户 UID
     * @param typeFilter 可选筛选：null=全部，1=充值，2=消费，3=转账，4=退款
     */
    fun queryWalletLogs(
        uid: Int,
        page: Int = 1,
        pageSize: Int = 20,
        typeFilter: Int? = null
    ): WaterWalletLogPage {
        if (uid <= 0) return WaterWalletLogPage(emptyList(), page, 0, 0)
        val url = buildString {
            append("$base/water/xcxApi/walletLogs?uid=$uid&page=$page&page_size=$pageSize")
            if (typeFilter != null && typeFilter in 1..4) {
                append("&type=$typeFilter")
            }
        }
        val text = httpGet(url) ?: return WaterWalletLogPage(emptyList(), page, 0, 0)
        return parseWalletLogsJson(text, fallbackPage = page)
    }

    // ------------------------------------------------------------ 资料完善
    fun updateProfile(
        id: Int,
        mobile: String? = null,
        schoolId: Int? = null,
        clazz: String? = null,
        sex: Int? = null,
        identify: Int? = null
    ): Boolean {
        val form = FormBody.Builder().add("id", id.toString())
        mobile?.takeIf { it.isNotBlank() }?.let { form.add("mobile", it.trim()) }
        schoolId?.takeIf { it > 0 }?.let { form.add("school", it.toString()) }
        clazz?.takeIf { it.isNotBlank() }?.let { form.add("class", it.trim()) }
        sex?.takeIf { it in 1..2 }?.let { form.add("sex", it.toString()) }
        identify?.takeIf { it in 1..3 }?.let { form.add("identify", it.toString()) }
        val request = Request.Builder()
            .url("$base/water/xcxApi/saveUserInfo")
            .post(form.build())
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return false
            val text = response.body?.string().orEmpty().trim()
            if (!text.startsWith("{")) return false
            val json = parseJsonObject(text) ?: return false
            return intOrNull(json, "status") == 1 || intOrNull(json, "code") == 1
        }
    }

    // ------------------------------------------------------------ JSON 解析（可单测）
    internal fun normalizePhone(value: String): String {
        var digits = value.filter { it.isDigit() }
        if (digits.startsWith("0086")) digits = digits.drop(4)
        else if (digits.startsWith("86") && digits.length == 13) digits = digits.drop(2)
        return digits
    }

    internal fun parseUserJson(text: String): WaterUser? =
        parseJsonObject(text)?.let { parseUser(it) }

    internal fun parseRechargesJson(text: String): List<RechargeHit> {
        val root = parseJsonObject(text) ?: return emptyList()
        val arr = root["data"] as? JsonArray ?: return emptyList()
        val byUid = LinkedHashMap<Int, RechargeHit>()
        for (elem in arr) {
            val item = elem as? JsonObject ?: continue
            val uid = intOrNull(item, "uid") ?: continue
            val mobile = stringOrNull(item, "mobile")
            val school = stringOrNull(item, "school")
            val payTime = stringOrNull(item, "pay_time")
            val prev = byUid[uid]
            if (prev == null) {
                byUid[uid] = RechargeHit(uid = uid, mobile = mobile, school = school, lastPayTime = payTime)
            } else if (prev.school.isNullOrBlank() && !school.isNullOrBlank()) {
                byUid[uid] = prev.copy(school = school)
            }
        }
        return byUid.values.toList()
    }

    internal fun parseWithdrawsJson(text: String): List<WithdrawHit> {
        val root = parseJsonObject(text) ?: return emptyList()
        val arr = root["data"] as? JsonArray ?: return emptyList()
        val byUid = LinkedHashMap<Int, WithdrawHit>()
        for (elem in arr) {
            val item = elem as? JsonObject ?: continue
            val uid = intOrNull(item, "uid") ?: continue
            if (byUid.containsKey(uid)) continue
            byUid[uid] = WithdrawHit(
                uid = uid,
                mobile = stringOrNull(item, "mobile"),
                money = doubleOrNull(item, "account"),
                give = doubleOrNull(item, "money_give")
            )
        }
        return byUid.values.toList()
    }

    internal fun parseSexValue(raw: Any?): Int? {
        val text = raw?.toString()?.trim().orEmpty()
        return when (text) {
            "1", "男" -> 1
            "2", "女" -> 2
            else -> null
        }
    }

    internal fun parseIdentifyValue(raw: Any?): Int? {
        val text = raw?.toString()?.trim().orEmpty()
        return when (text) {
            "1", "学生" -> 1
            "2", "老师", "教师" -> 2
            "3", "工作人员", "职工" -> 3
            else -> null
        }
    }

    private fun parseUser(json: JsonObject): WaterUser? {
        val id = intOrNull(json, "id") ?: 0
        if (id <= 0) return null
        val cardType = intOrNullAllowZero(json, "card_type")
        val isNew = intOrNullAllowZero(json, "is_new")
        val money = doubleOrNull(json, "wallet_money")
        val give = doubleOrNull(json, "wallet_give")
        val total = doubleOrNull(json, "wallet_total")
            ?: if (money != null || give != null) (money ?: 0.0) + (give ?: 0.0) else null
        return WaterUser(
            id = id,
            uid = intOrNull(json, "uid"),
            name = stringOrNull(json, "name"),
            mobile = stringOrNull(json, "mobile"),
            sex = parseSexValue(stringOrNull(json, "sex")),
            identify = parseIdentifyValue(stringOrNull(json, "identify")),
            schoolId = intOrNull(json, "school_id"),
            school = stringOrNull(json, "school"),
            clazz = stringOrNull(json, "class"),
            balance = total,
            money = money,
            give = give,
            cardType = cardType,
            cardId = stringOrNull(json, "card_id"),
            klCard = stringOrNull(json, "kl_card"),
            klCardStatus = stringOrNull(json, "kl_card_status"),
            klBigWallet = doubleOrNull(json, "kl_big_wallet"),
            klNotGet = doubleOrNull(json, "kl_not_get"),
            source = WaterSource.WASHER,
            balanceSource = when {
                isNew == 1 -> WaterBalanceSource.WALLET
                isNew != null -> WaterBalanceSource.LEGACY_WALLET
                total != null -> WaterBalanceSource.WALLET
                else -> WaterBalanceSource.UNKNOWN
            },
            isNew = isNew
        )
    }

    internal fun parseWalletLogsJson(text: String, fallbackPage: Int = 1): WaterWalletLogPage {
        val root = parseJsonObject(text)
            ?: return WaterWalletLogPage(emptyList(), fallbackPage, 0, 0)
        val arr = root["data"] as? JsonArray
        val logs = ArrayList<WaterWalletLog>()
        if (arr != null) {
            for (i in arr.indices) {
                val item = arr[i] as? JsonObject ?: continue
                val id = intOrNull(item, "id") ?: (i + 1)
                val typeTitle = stringOrNull(item, "type")
                    ?: stringOrNull(item, "title")
                    ?: "账户变动"
                val sign = stringOrNull(item, "sign") ?: "+"
                val money = doubleOrNull(item, "money") ?: 0.0
                val balance = doubleOrNull(item, "balance")
                val orderSn = stringOrNull(item, "order_sn").orEmpty()
                val addTime = stringOrNull(item, "add_time").orEmpty()
                logs += WaterWalletLog(
                    id = id,
                    typeTitle = typeTitle,
                    sign = sign,
                    money = money,
                    balance = balance,
                    orderSn = orderSn,
                    addTime = addTime,
                    remark = stringOrNull(item, "remark")
                )
            }
        }
        val page = intOrNullAllowZero(root, "page") ?: fallbackPage
        val total = intOrNullAllowZero(root, "total") ?: logs.size
        val totalPage = intOrNullAllowZero(root, "total_page") ?: if (logs.isEmpty()) 0 else 1
        return WaterWalletLogPage(logs = logs, page = page, total = total, totalPage = totalPage)
    }

    private fun parseJsonObject(text: String): JsonObject? =
        runCatching { jsonParser.parseToJsonElement(text) as? JsonObject }.getOrNull()

    private fun stringOrNull(json: JsonObject, key: String): String? {
        val elem = json[key] ?: return null
        if (elem is JsonNull) return null
        val raw = (elem as? JsonPrimitive)?.contentOrNull ?: return null
        return raw.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun intOrNullAllowZero(json: JsonObject, key: String): Int? {
        val elem = json[key] ?: return null
        if (elem is JsonNull) return null
        val p = elem as? JsonPrimitive ?: return null
        return p.intOrNull ?: p.contentOrNull?.trim()?.toIntOrNull()
    }

    private fun intOrNull(json: JsonObject, key: String): Int? =
        intOrNullAllowZero(json, key)?.takeIf { it != 0 }

    private fun doubleOrNull(json: JsonObject, key: String): Double? {
        val elem = json[key] ?: return null
        if (elem is JsonNull) return null
        val p = elem as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.contentOrNull?.trim()?.toDoubleOrNull()
    }

    /** 多候选时优先按余额倒序、再按实时档案优先、最后按真实 uid 倒序。 */
    internal fun sortUsers(users: List<WaterUser>): List<WaterUser> =
        users.sortedWith(
            compareByDescending<WaterUser> { it.balance ?: -1.0 }
                .thenBy { if (it.source == WaterSource.WASHER) 0 else 1 }
                .thenByDescending { it.lookupUid.takeIf { uid -> uid > 0 } ?: it.id }
        )
}
