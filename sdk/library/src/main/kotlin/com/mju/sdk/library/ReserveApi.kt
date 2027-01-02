package com.mju.sdk.library

import com.mju.sdk.core.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 闽江学院图书馆预约系统（SpringBlade `mj-library`）REST 客户端。
 * - 自动携带 `Tenant-Id` / `Authorization` / `Blade-Auth` / `User-Type`
 * - 遇到 401 时由上层通过 `refreshToken` 自动续期并重放
 */
class ReserveApi {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http get() = MjuHttp.reserve

    class UnauthorizedException(message: String = "图书馆登录态已过期") : Exception(message)

    /** 用统一身份认证回跳的 OAuth2 `code` 换取图书馆 Blade-Auth 令牌。 */
    fun exchangeOAuthCode(code: String): ReserveSession {
        if (code.isBlank()) error("统一身份认证授权码为空")
        val form = FormBody.Builder()
            .add("grant_type", "app_oauth")
            .add("code", code)
            .add("tenantId", TENANT_ID)
            .add("scope", "all")
            .build()
        val req = Request.Builder()
            .url("$API_BASE/blade-auth/oauth/token")
            .header("Accept", "application/json, text/plain, */*")
            .header("Tenant-Id", TENANT_ID)
            .header("Authorization", BASIC_AUTH)
            .header("User-Type", "APP")
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("User-Agent", MjuHttp.UA)
            .post(form)
            .build()
        val (httpCode, text) = http.newCall(req).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty().trim()
        }
        return parseTokenResponse(httpCode, text, fallbackRefresh = "")
            ?: error("换取图书馆令牌失败（HTTP $httpCode）")
    }

    fun refreshToken(refreshToken: String): ReserveSession? {
        if (refreshToken.isBlank()) return null
        val form = FormBody.Builder()
            .add("refresh_token", refreshToken)
            .add("grant_type", "refresh_token")
            .add("tenantId", TENANT_ID)
            .add("scope", "all")
            .build()
        val req = Request.Builder()
            .url("$API_BASE/blade-auth/oauth/token")
            .header("Accept", "application/json, text/plain, */*")
            .header("Tenant-Id", TENANT_ID)
            .header("Authorization", BASIC_AUTH)
            .header("User-Type", "APP")
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("User-Agent", MjuHttp.UA)
            .post(form)
            .build()
        val (httpCode, text) = http.newCall(req).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty().trim()
        }
        if (httpCode >= 400) return null
        return runCatching { parseTokenResponse(httpCode, text, fallbackRefresh = refreshToken) }.getOrNull()
    }

    fun parseTokenResponse(
        httpCode: Int,
        text: String,
        fallbackRefresh: String
    ): ReserveSession? {
        if (!text.startsWith("{")) return null
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val payload = (root["data"] as? JsonObject) ?: root
        val accessToken = payload.str("access_token")
        if (accessToken.isBlank()) {
            val err = root.str("msg").ifBlank { root.str("error_description") }
            if (err.isNotBlank()) error(err)
            if (httpCode >= 400) error("换取图书馆令牌失败（HTTP $httpCode）")
            return null
        }
        return ReserveSession(
            token = accessToken,
            refreshToken = payload.str("refresh_token").ifBlank { fallbackRefresh },
            userId = payload.str("user_id"),
            userName = payload.str("user_name"),
            realName = payload.str("real_name"),
            roleName = payload.str("role_name"),
            account = payload.str("account"),
            uuid = payload.str("uuid"),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun getServerTime(token: String): String? {
        val root = getJson(token, "/mj-library/home/getServerTime")
        return root["data"]?.asStrOrNull()
    }

    fun isInBlackList(token: String): ReserveBlacklistInfo? {
        val root = getJson(token, "/mj-library/blacklist/isInBlackList")
        val data = root["data"] as? JsonObject ?: return null
        val reason = data.str("reason")
        val begin = data.str("blackBeginTime")
        val end = data.str("blackEndTime")
        if (reason.isBlank() && begin.isBlank() && end.isBlank()) return null
        return ReserveBlacklistInfo(reason = reason, blackBeginTime = begin, blackEndTime = end)
    }

    fun getCurReserveRecord(token: String): List<ReserveRecord> {
        val root = getJson(token, "/mj-library/seatReserve/getCurReserveRecord")
        ensureSuccessOrThrow(root, "获取当前预约失败")
        return parseRecords(root["data"])
    }

    fun getAllReserveRecord(token: String, beginDate: String, endDate: String): List<ReserveRecord> {
        val root = getJson(
            token,
            "/mj-library/seatReserve/getAllReserveRecord",
            mapOf("reserveBeginTime" to beginDate, "reserveEndTime" to endDate)
        )
        ensureSuccessOrThrow(root, "查询预约记录失败")
        return parseRecords(root["data"])
    }

    /** 检查是否启用周五 14:00~22:00 闭馆限制（paramKey_equal=venue.special.manage） */
    fun isFridaySpecialManageEnabled(token: String): Boolean {
        val root = getJson(
            token,
            "/mj-library/paramConfig/list",
            mapOf("paramKey_equal" to "venue.special.manage")
        )
        val data = root["data"] as? JsonObject ?: return false
        val records = data["records"] as? JsonArray ?: return false
        val first = records.firstOrNull() as? JsonObject ?: return false
        return first.str("paramValue") == "1"
    }

    fun listVenuesByType(token: String, roomType: String): List<ReserveVenue> {
        val root = getJson(token, "/mj-library/venue/listNoPageByType", mapOf("roomType" to roomType))
        val arr = root["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("id")
            val name = o.str("venueName").ifBlank { o.str("roomName") }
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            ReserveVenue(
                id = id,
                venueName = name,
                address = o.str("address"),
                status = o.str("status").ifBlank { "0" },
                canReserveNum = o.int("canReserveNum") ?: 0,
                roomType = o.str("roomType").ifBlank { roomType }
            )
        }
    }

    fun enterReservePage(token: String, venueId: String, roomType: String): ReservePageData {
        val root = getJson(
            token,
            "/mj-library/seatReserve/enterReservePage",
            mapOf("venueId" to venueId, "roomType" to roomType)
        )
        val data = root["data"] as? JsonObject ?: error(root.str("msg").ifBlank { "未获取到预约页数据" })
        return parseReservePage(venueId, data, roomType)
    }

    fun getAvailableInfoBySeat(
        token: String,
        venueId: String,
        roomId: String,
        selectDate: String,
        selectPeriod: String,
        roomType: String,
        seatIds: List<String>
    ): Map<String, Boolean> {
        val cleanSeatIds = seatIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanSeatIds.isEmpty()) return emptyMap()
        val payload = buildAvailableSeatsPayload(
            venueId = venueId,
            roomId = roomId,
            selectDate = selectDate,
            selectPeriod = selectPeriod,
            roomType = roomType,
            seatIds = cleanSeatIds
        )
        val root = postJson(token, "/mj-library/roomSeatUsage/getAvailableInfoBySeat", payload)
        ensureSuccessOrThrow(root, "查询座位空闲状态失败")
        return parseAvailabilityMap(root)
    }

    /** 构造 `getAvailableInfoBySeat` 请求体：与官方 H5 一致，`roomIds` / `seatIds` 均为逗号拼接字符串。 */
    fun buildAvailableSeatsPayload(
        venueId: String,
        roomId: String,
        selectDate: String,
        selectPeriod: String,
        roomType: String,
        seatIds: List<String>
    ): JsonObject = buildJsonObject {
        put("venueId", venueId)
        put("roomIds", roomId.trim())
        put("selectDate", selectDate)
        put("selectPeriod", selectPeriod)
        put("roomType", roomType)
        put("seatIds", seatIds.map { it.trim() }.filter { it.isNotBlank() }.joinToString(","))
    }

    /** 解析 `getAvailableInfoBySeat` / `getAvailableInfoByRoom` 返回的 `Map<id, Boolean>`。 */
    fun parseAvailabilityMap(root: JsonObject): Map<String, Boolean> {
        val data = root["data"] as? JsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, Boolean>(data.size)
        for ((k, v) in data) {
            val key = k.trim()
            if (key.isEmpty()) continue
            val prim = v as? JsonPrimitive
            val available = prim?.booleanOrNull
                ?: when (prim?.content?.trim()?.lowercase()) {
                    "true", "1" -> true
                    else -> false
                }
            out[key] = available
        }
        return out
    }

    fun hasReserveByType(token: String, selectDate: String, roomType: String): Boolean {
        val root = getJson(
            token,
            "/mj-library/roomSeatUsage/hasReserveByType",
            mapOf("selectDate" to selectDate, "roomType" to roomType)
        )
        return (root["data"] as? JsonPrimitive)?.booleanOrNull == true
    }

    /** 查询研讨/特色空间指定日期与时段各房间的可用状态（注意 H5 传逗号拼接字符串 `roomIds`） */
    fun getAvailableInfoByRoom(
        token: String,
        venueId: String,
        selectDate: String,
        selectPeriod: String,
        roomType: String,
        roomIds: List<String>
    ): Map<String, Boolean> {
        val payload = buildJsonObject {
            put("venueId", venueId)
            put("selectDate", selectDate)
            put("selectPeriod", selectPeriod)
            put("roomType", roomType)
            put("roomIds", roomIds.filter { it.isNotBlank() }.joinToString(","))
        }
        val root = postJson(token, "/mj-library/roomSeatUsage/getAvailableInfoByRoom", payload)
        ensureSuccessOrThrow(root, "查询房间空闲状态失败")
        return parseAvailabilityMap(root)
    }

    /** 校验研讨/特色空间参与人学号，成功返回与 H5 一致的脱敏姓名（仅保留最后一位） */
    fun validAttendPerson(
        token: String,
        userCode: String,
        applyDate: String,
        applyPeriods: String,
        roomType: String
    ): Result<String> {
        val root = getJson(
            token,
            "/mj-library/roomApply/validAttendPerson",
            mapOf(
                "userCode" to userCode.trim(),
                "applyDate" to applyDate,
                "applyPeriods" to applyPeriods,
                "roomType" to roomType
            )
        )
        val code = root.int("code")
        val ok = code == 200 || ((root["success"] as? JsonPrimitive)?.booleanOrNull == true && code == null)
        if (!ok) {
            return Result.failure(Exception(root.str("msg").ifBlank { "学号校验未通过" }))
        }
        val rawName = root["data"]?.asStrOrNull().orEmpty().trim()
        if (rawName.isBlank()) {
            return Result.failure(Exception(root.str("msg").ifBlank { "未查到该学号对应的读者信息" }))
        }
        return Result.success(maskRealName(rawName))
    }

    /** 提交研讨空间 / 特色空间预约申请（提交后进入审核流程） */
    fun submitRoomApply(
        token: String,
        roomType: String,
        applyDate: String,
        applyPeriod: String,
        roomId: String,
        attendNum: Int,
        attendPersonCodes: List<String>,
        phone: String,
        discussionTopic: String = "",
        applyFile: String = ""
    ): ReserveActionResult {
        val payload = buildJsonObject {
            put("applyDate", applyDate)
            put("applyPeriod", applyPeriod)
            put("attendNum", attendNum)
            put("roomId", roomId)
            put("attendPersonCodes", attendPersonCodes.joinToString(","))
            put("phone", phone.trim())
            if (roomType == ReserveRoomType.SEMINAR_ROOM.code || discussionTopic.isNotBlank()) {
                put("discussionTopic", discussionTopic.trim())
            }
            if (roomType == ReserveRoomType.MAKER_SPACE.code || applyFile.isNotBlank()) {
                put("applyFile", applyFile.trim())
            }
        }
        val root = postJson(token, "/mj-library/roomApply/save", payload)
        return parseAction(root, "申请预约成功，请等待审核")
    }

    /** 获取特色空间申请表模板下载链接（优先接口获取，失败回退 H5 静态链接） */
    fun getTemplateFileUrl(token: String, originalName: String = "特色空间申请表"): String {
        return runCatching {
            val root = getJson(
                token,
                "/blade-resource/attach/getFileByName",
                mapOf("originalName" to originalName)
            )
            val data = root["data"] as? JsonObject
            data?.str("link").orEmpty().ifBlank { DEFAULT_MAKER_TEMPLATE_URL }
        }.getOrDefault(DEFAULT_MAKER_TEMPLATE_URL)
    }

    /** 上传特色空间申请表图片/文档，返回 OSS 可访问 URL */
    fun uploadApplyFile(
        token: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): Result<String> {
        val safeName = fileName.ifBlank { "apply_${System.currentTimeMillis()}.jpg" }
        val mediaType = runCatching { mimeType.ifBlank { "application/octet-stream" }.toMediaType() }
            .getOrDefault("application/octet-stream".toMediaType())
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("fileName", safeName)
            .addFormDataPart("file", safeName, bytes.toRequestBody(mediaType))
            .build()
        val req = baseRequest(token, "$API_BASE/blade-resource/oss/endpoint/put-file")
            .post(multipart)
            .build()
        val root = executeJson(req)
        val data = root["data"] as? JsonObject
        val url = data?.str("link").orEmpty()
            .ifBlank { data?.str("url").orEmpty() }
            .ifBlank { root["data"]?.asStrOrNull().orEmpty() }
        return if (url.isNotBlank()) {
            Result.success(url)
        } else {
            Result.failure(Exception(root.str("msg").ifBlank { "文件上传失败，未返回文件地址" }))
        }
    }

    fun addSeatReserve(
        token: String,
        venueId: String,
        roomId: String,
        roomType: String,
        seatId: String,
        reserveDate: String,
        reservePeriod: String,
        userId: String
    ): ReserveActionResult {
        val payload = buildJsonObject {
            put("venueId", venueId)
            put("roomId", roomId)
            put("roomType", roomType)
            put("seatId", seatId)
            put("reserveDate", reserveDate)
            put("reservePeriod", reservePeriod)
            put("userId", userId)
        }
        val root = postJson(token, "/mj-library/seatReserve/save", payload)
        return parseAction(root, "预约成功")
    }

    fun cancelReserve(token: String, record: ReserveRecord, fallbackUserId: String): ReserveActionResult {
        val uid = record.userId.ifBlank { fallbackUserId }
        return if (record.isMeetingType) {
            val payload = buildJsonObject {
                put("id", record.id)
                put("roomType", record.roomType)
                put("reviewStatus", record.reviewStatus)
                put("userId", uid)
                put("roomId", record.roomId)
                put("applyBeginTime", record.firstReserveTime)
            }
            parseAction(postJson(token, "/mj-library/roomApply/cancelApply", payload), "已取消申请")
        } else {
            val payload = buildJsonObject {
                put("id", record.id)
                put("roomType", record.roomType)
                put("userId", uid)
                put("roomId", record.roomId)
                put("seatId", record.seatId)
                put("reserveBeginTime", record.firstReserveTime)
            }
            parseAction(postJson(token, "/mj-library/seatReserve/cancelReserve", payload), "已取消预约")
        }
    }

    fun shortLeaveSeat(token: String, record: ReserveRecord, fallbackUserName: String): ReserveActionResult {
        val root = getJson(
            token,
            "/mj-library/roomSeatUsage/shortLeaveSeat",
            mapOf(
                "id" to record.id,
                "roomType" to record.roomType,
                "seatId" to record.seatId,
                "userName" to record.userName.ifBlank { fallbackUserName },
                "reserveBeginTime" to record.firstReserveTime,
                "reserveEndTime" to record.endReserveTime
            )
        )
        return parseAction(root, "已设为暂离，请按时返回签到")
    }

    fun returnSeat(token: String, record: ReserveRecord, fallbackUserId: String): ReserveActionResult {
        val path = if (record.isMeetingType) {
            "/mj-library/roomSeatUsage/returnSeatOfMeeting"
        } else {
            "/mj-library/roomSeatUsage/returnSeat"
        }
        val root = getJson(
            token,
            path,
            mapOf(
                "id" to record.id,
                "roomType" to record.roomType,
                "venueId" to record.venueId,
                "roomId" to record.roomId,
                "seatId" to record.seatId,
                "userId" to record.userId.ifBlank { fallbackUserId },
                "uuid" to record.uuid,
                "reserveBeginTime" to record.firstReserveTime
            )
        )
        return parseAction(root, "退座成功")
    }

    fun signInByScan(token: String, scannedCode: String): ReserveActionResult {
        val trimmed = scannedCode.trim()
        return when {
            trimmed.contains("meeting", ignoreCase = true) -> {
                val clean = trimmed.replace("meeting", "", ignoreCase = true).trim()
                val check = postJson(
                    token,
                    "/mj-library/qrcode/checkCode",
                    buildJsonObject { put("qrCode", clean) }
                )
                val checkRes = parseAction(check, "二维码校验通过")
                if (!checkRes.ok) return checkRes
                val finish = getJson(token, "/mj-library/roomSeatSignIn/finishSignInOfMeeting")
                parseAction(finish, "研讨/特色空间签到成功")
            }
            trimmed.contains("@@") -> {
                val finish = getJson(
                    token,
                    "/mj-library/roomSeatSignIn/finishSignInByDynamicCode",
                    mapOf("qrCode" to trimmed)
                )
                parseAction(finish, "扫码签到落座成功")
            }
            else -> ReserveActionResult(false, "未识别到有效的图书馆签到二维码（请扫描签到屏动态码或会议室码）")
        }
    }

    // ── 内部解析（internal 便于单测） ──

    fun parseReservePage(
        fallbackVenueId: String,
        data: JsonObject,
        roomType: String = ""
    ): ReservePageData {
        val roomList = data["roomList"] as? JsonArray
        val rooms = roomList?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val rid = o.str("id")
            if (rid.isBlank()) return@mapNotNull null
            ReserveRoom(
                id = rid,
                venueId = o.str("venueId").ifBlank { fallbackVenueId },
                roomName = o.str("roomName"),
                roomType = o.str("roomType").ifBlank { roomType },
                status = o.int("status") ?: 0,
                seatNum = o.int("seatNum") ?: 0,
                scheduleDate = o.str("scheduleDate"),
                schedulePeriod = o.str("schedulePeriod"),
                openingPeriod = o.str("openingPeriod")
            )
        }.orEmpty()
        val firstRoom = rooms.firstOrNull()
        val realVenueId = firstRoom?.venueId?.ifBlank { fallbackVenueId } ?: fallbackVenueId
        val realRoomId = firstRoom?.id.orEmpty()
        val roomName = firstRoom?.roomName.orEmpty()
        val effectiveRoomType = roomType.ifBlank { firstRoom?.roomType.orEmpty() }
        val openDates = (data["openDateList"] as? JsonArray)?.mapNotNull { it.asStrOrNull() }.orEmpty()
        val todayPeriods = (data["todayOpenPeriodList"] as? JsonArray)?.mapNotNull { it.asStrOrNull() }.orEmpty()
        val normalPeriods = (data["openPeriodList"] as? JsonArray)?.mapNotNull { it.asStrOrNull() }.orEmpty()
        val seats = (data["seatList"] as? JsonArray)?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val sid = o.str("id")
            val sname = o.str("seatName")
            if (sid.isBlank() || sname.isBlank()) return@mapNotNull null
            ReserveSeat(id = sid, seatName = sname, status = o.int("status") ?: 0)
        }.orEmpty()
        val seatMap = parseSeatMap(data, seats, effectiveRoomType)
        return ReservePageData(
            venueId = realVenueId,
            roomId = realRoomId,
            roomName = roomName,
            rooms = rooms,
            openDateList = openDates,
            todayOpenPeriodList = todayPeriods,
            openPeriodList = normalPeriods,
            seatList = seats,
            seatMap = seatMap
        )
    }

    /**
     * 解析 `enterReservePage` 返回的 `layout` + `visualData` 为裁除四周空白后的二维平面图。
     * 规则与官方 H5 `index.DnxM1fPT.js` 及 `tools/reserve_layout_tool.py` 完全一致。
     */
    fun parseSeatMap(
        data: JsonObject,
        seatList: List<ReserveSeat>,
        roomType: String
    ): ReserveSeatMap? {
        val layoutInfo = extractLayoutInfo(data) ?: return null
        val seatMapById = seatList.associateBy { it.id }

        val cellMap = LinkedHashMap<Pair<Int, Int>, ReserveMapCell>()
        for (key in LAYOUT_ARRAY_KEYS) {
            val arr = layoutInfo[key] as? JsonArray ?: continue
            for (el in arr) {
                val item = el as? JsonObject ?: continue
                val row = item.int("row") ?: continue
                val col = item.int("col") ?: continue
                val rawType = item.str("type").ifBlank { if (key == "table") "table" else key }
                val sid = item.str("id").ifBlank { item.str("seatId") }.takeIf { it.isNotBlank() }
                val rawName = item.str("seatName")
                    .ifBlank { item.str("name") }
                    .ifBlank { sid?.let { seatMapById[it]?.seatName }.orEmpty() }
                val cellKind = when {
                    rawType == "table" || key == "table" -> ReserveMapCellKind.TABLE
                    key == "position" && sid == null -> ReserveMapCellKind.LANDMARK
                    sid != null && (sid in seatMapById || roomType.isBlank() || key == roomType) ->
                        ReserveMapCellKind.SEAT
                    sid != null -> ReserveMapCellKind.OTHER_SPACE
                    else -> ReserveMapCellKind.LANDMARK
                }
                cellMap[row to col] = ReserveMapCell(
                    row = row,
                    col = col,
                    kind = cellKind,
                    seatId = sid,
                    seatName = rawName,
                    rawKind = key
                )
            }
        }
        if (cellMap.isEmpty()) return null

        val minRow = cellMap.keys.minOf { it.first }
        val maxRow = cellMap.keys.maxOf { it.first }
        val minCol = cellMap.keys.minOf { it.second }
        val maxCol = cellMap.keys.maxOf { it.second }
        val trimmed = cellMap.values
            .map { it.copy(row = it.row - minRow, col = it.col - minCol) }
            .sortedWith(compareBy<ReserveMapCell> { it.row }.thenBy { it.col })

        return ReserveSeatMap(
            rows = (maxRow - minRow + 1).coerceAtLeast(1),
            columns = (maxCol - minCol + 1).coerceAtLeast(1),
            cells = trimmed,
            roomType = roomType
        )
    }

    private fun extractLayoutInfo(data: JsonObject): JsonObject? {
        val rawVisual = data["visualData"] ?: data["visual_data"]
        val parsedVisual: JsonElement? = when (rawVisual) {
            is JsonPrimitive -> rawVisual.asStrOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                runCatching { json.parseToJsonElement(raw) }.getOrNull()
            }
            is JsonArray, is JsonObject -> rawVisual
            else -> null
        }
        when (parsedVisual) {
            is JsonArray -> (parsedVisual.firstOrNull() as? JsonObject)?.let { return it }
            is JsonObject -> return parsedVisual
            else -> Unit
        }
        val rawInfo = data["layoutInfo"]
        return when (rawInfo) {
            is JsonObject -> rawInfo
            is JsonPrimitive -> rawInfo.asStrOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            }
            else -> null
        }
    }

    fun parseRecords(el: JsonElement?): List<ReserveRecord> {
        val arr = when (el) {
            is JsonArray -> el
            is JsonObject -> (el["records"] as? JsonArray)
                ?: (el["list"] as? JsonArray)
                ?: (el["rows"] as? JsonArray)
                ?: return emptyList()
            else -> return emptyList()
        }
        return arr.mapIndexedNotNull { idx, item ->
            val o = item as? JsonObject ?: return@mapIndexedNotNull null
            val seatInfo = o["seatInfo"] as? JsonObject
            val roomInfo = o["roomInfo"] as? JsonObject
            val venueName = o.str("venueName")
            val roomName = o.str("roomName")
            val reservePeriod = o.str("reservePeriod")
            val firstReserveTime = o.str("firstReserveTime")
            // 历史/空间记录中 id 可能为 null 或空，不能直接丢弃，生成稳定兜底键
            val id = o.str("id").ifBlank {
                if (venueName.isBlank() && roomName.isBlank() && reservePeriod.isBlank() && firstReserveTime.isBlank()) {
                    return@mapIndexedNotNull null
                }
                "rec_${idx}_${o.str("roomId")}_${firstReserveTime.ifBlank { reservePeriod }}"
            }
            ReserveRecord(
                id = id,
                venueId = o.str("venueId"),
                venueName = venueName,
                roomId = o.str("roomId"),
                roomName = roomName,
                roomType = o.str("roomType"),
                reservePeriod = reservePeriod,
                firstReserveTime = firstReserveTime,
                endReserveTime = o.str("endReserveTime"),
                usingStatus = o.int("usingStatus") ?: 0,
                requireSignInTime = o.str("requireSignInTime"),
                seatId = seatInfo?.str("seatId").orEmpty().ifBlank { o.str("seatId") },
                seatName = seatInfo?.str("seatName").orEmpty().ifBlank { o.str("seatName") },
                requireSitDownTime = seatInfo?.str("requireSitDownTime").orEmpty(),
                reviewStatus = roomInfo?.str("reviewStatus").orEmpty().ifBlank { o.str("reviewStatus") },
                reviewStatusName = roomInfo?.str("reviewStatusName").orEmpty().ifBlank { o.str("reviewStatusName") },
                otherAttendNames = roomInfo?.str("otherAttendNames").orEmpty().ifBlank { o.str("otherAttendNames") },
                failureReason = roomInfo?.str("failureReason").orEmpty().ifBlank { o.str("failureReason") },
                userName = o.str("userName"),
                userId = o.str("userId"),
                uuid = o.str("uuid")
            )
        }
    }

    fun maskRealName(name: String): String {
        val trimmed = name.trim()
        if (trimmed.length <= 1) return trimmed
        return "*".repeat(trimmed.length - 1) + trimmed.last()
    }

    private fun ensureSuccessOrThrow(root: JsonObject, fallbackMsg: String) {
        val code = root.int("code")
        val success = (root["success"] as? JsonPrimitive)?.booleanOrNull
        if (code == 401) throw UnauthorizedException(root.str("msg").ifBlank { "登录态已过期" })
        if ((code != null && code != 200) || success == false) {
            error(root.str("msg").ifBlank { fallbackMsg })
        }
    }

    fun parseAction(root: JsonObject, defaultOkMsg: String): ReserveActionResult {
        val code = root.int("code")
        val success = (root["success"] as? JsonPrimitive)?.booleanOrNull
        val ok = success == true || code == 200
        val msg = root.str("msg").ifBlank { if (ok) defaultOkMsg else "操作失败" }
        return ReserveActionResult(ok = ok, message = msg)
    }

    // ── HTTP 基础请求 ──

    private fun getJson(
        token: String,
        path: String,
        params: Map<String, String> = emptyMap()
    ): JsonObject {
        val urlBuilder = "$API_BASE$path".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> if (v.isNotEmpty()) urlBuilder.addQueryParameter(k, v) }
        val req = baseRequest(token, urlBuilder.build().toString())
            .header("Content-Type", "application/x-www-form-urlencoded")
            .get()
            .build()
        return executeJson(req)
    }

    private fun postJson(token: String, path: String, payload: JsonObject): JsonObject {
        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = baseRequest(token, "$API_BASE$path")
            .post(body)
            .build()
        return executeJson(req)
    }

    private fun baseRequest(token: String, url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/plain, */*")
            .header("Tenant-Id", TENANT_ID)
            .header("Authorization", BASIC_AUTH)
            .header("Blade-Auth", "bearer $token")
            .header("User-Type", "WEB")
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("User-Agent", MjuHttp.UA)

    private fun executeJson(req: Request): JsonObject {
        val (httpCode, body) = http.newCall(req).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty().trim()
        }
        if (httpCode == 401) throw UnauthorizedException()
        if (!body.startsWith("{")) {
            error(if (httpCode >= 400) "图书馆服务异常（HTTP $httpCode），请确认已连接校园网" else "服务返回非 JSON 数据")
        }
        val root = json.parseToJsonElement(body).jsonObject
        if (root.int("code") == 401) throw UnauthorizedException(root.str("msg").ifBlank { "登录态已过期" })
        return root
    }

    private fun JsonObject.str(key: String): String = this[key]?.asStrOrNull().orEmpty()

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
        ?: (this[key] as? JsonPrimitive)?.content?.toIntOrNull()

    private fun JsonElement.asStrOrNull(): String? = when (this) {
        is JsonNull -> null
        is JsonPrimitive -> content.takeIf { it != "null" }
        else -> null
    }

    companion object {
        const val ORIGIN = "http://reserve.mju.edu.cn:7090"
        const val API_BASE = "$ORIGIN/api"
        const val DEFAULT_MAKER_TEMPLATE_URL = "$ORIGIN/static/%E7%89%B9%E8%89%B2%E7%A9%BA%E9%97%B4%E7%94%B3%E8%AF%B7%E8%A1%A8.doc"
        const val OAUTH_AUTHORIZE_URL =
            "https://authserver.mju.edu.cn/authserver/oauth2.0/authorize" +
                "?response_type=code&client_id=wGMDOBUKg17TYeoEoX&redirect_uri=http://reserve.mju.edu.cn:7090"
        private const val TENANT_ID = "000000"
        private const val BASIC_AUTH = "Basic c2FiZXI6c2FiZXJfc2VjcmV0"
        val LAYOUT_ARRAY_KEYS = listOf(
            "position",
            "table",
            "reading_room",
            "seminar_room",
            "silent_pod",
            "study_room_all_day",
            "maker_space"
        )
    }
}
