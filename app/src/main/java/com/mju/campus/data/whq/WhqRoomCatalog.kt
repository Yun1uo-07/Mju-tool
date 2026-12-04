package com.mju.campus.data.whq

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 内置房间表（assets/whq_rooms.json）。
 *
 * 数据来自电费页 HTML 的 `yd_roominfo`：6 个区域 / 66 栋 / 5614 个房间。
 * 放 assets 里而不是每次联网拉，原因是这份表基本不变，且断网时用户也要能改房间。
 */
object WhqRoomCatalog {

    private val floorRegex = Regex("""(\d{3,4})(?!.*\d)""")

    @Volatile
    private var cached: List<WhqRoom>? = null

    fun load(context: Context): List<WhqRoom> {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val text = context.assets.open("whq_rooms.json").bufferedReader().use { it.readText() }
            val parsed = runCatching { parse(text) }.getOrDefault(emptyList())
            cached = parsed
            return parsed
        }
    }

    fun find(context: Context, areaId: String, buildingId: String, roomId: String): WhqRoom? =
        load(context).firstOrNull {
            it.areaId == areaId && it.buildingId == buildingId && it.roomId == roomId
        }

    /**
     * 兼容旧版本保存的错误 room_id：如果三级 ID 查不到，但楼栋名 + 房间名
     * 能唯一匹配到一间房，就返回正确的那间。
     *
     * 典型场景：1区3B 407 被旧版本存成 `1 / 1 / 407`，接口只会返回
     * `****未查到电量信息！`；正确值是 `1 / 6 / 10864`。
     */
    fun resolve(
        context: Context,
        areaId: String,
        buildingId: String,
        roomId: String,
        buildingName: String = "",
        roomName: String = ""
    ): WhqRoom? {
        find(context, areaId, buildingId, roomId)?.let { return it }
        if (roomName.isBlank()) return null
        val byName = load(context).filter {
            it.roomName == roomName &&
                (buildingName.isBlank() || it.buildingName == buildingName)
        }
        return byName.singleOrNull()
    }

    /** 按顺序返回全部区域名称。 */
    fun areas(context: Context): List<String> =
        load(context).map { it.areaName }.distinct()

    /** 返回某个区域下的楼栋列表（areaName 为空时返回全校楼栋）。 */
    fun buildings(context: Context, areaName: String): List<String> =
        load(context)
            .asSequence()
            .filter { areaName.isBlank() || it.areaName == areaName }
            .map { it.buildingName }
            .distinct()
            .toList()

    /**
     * 模糊搜索：支持「1区1 101」「一区一 101」「1区/1区1/101」「1区1101」。
     * 可选按 [areaName] 和 [buildingName] 过滤。
     *
     * [limit] 默认不截断：一栋楼最多两百多间，宿舍选择器必须能完整列出所有楼层。
     */
    fun search(
        context: Context,
        query: String,
        areaName: String = "",
        buildingName: String = "",
        limit: Int = Int.MAX_VALUE
    ): List<WhqRoom> {
        return searchIn(load(context), query, areaName, buildingName, limit)
    }

    /** 纯内存版本，方便单测；[limit] 小于等于 0 时不截断。 */
    internal fun searchIn(
        rooms: List<WhqRoom>,
        query: String,
        areaName: String = "",
        buildingName: String = "",
        limit: Int = Int.MAX_VALUE
    ): List<WhqRoom> {
        val q = normalize(query)
        val result = ArrayList<WhqRoom>()
        for (room in rooms) {
            if (areaName.isNotBlank() && room.areaName != areaName) continue
            if (buildingName.isNotBlank() && room.buildingName != buildingName) continue
            if (q.isNotBlank()) {
                val haystack = normalize(room.areaName + room.buildingName + room.roomName)
                if (!haystack.contains(q)) continue
            }
            result += room
            if (limit > 0 && result.size >= limit) break
        }
        return result
    }

    /**
     * 从房间名解析楼层：101 / 101卫 / 3#-101 → 1，1201 → 12。
     * 空调、消防等非房号返回 null，界面归到「其他」。
     */
    internal fun floorOf(roomName: String): Int? {
        val digits = floorRegex.find(roomName.trim())?.groupValues?.get(1) ?: return null
        return when (digits.length) {
            3 -> digits.first().digitToInt()
            4 -> digits.take(2).toIntOrNull()
            else -> null
        }
    }

    internal fun normalize(value: String): String =
        value.replace(" ", "")
            .replace("/", "")
            .replace("-", "")
            .replace("\\", "")
            .replace("一", "1")
            .replace("二", "2")
            .replace("三", "3")
            .replace("四", "4")
            .replace("五", "5")
            .replace("六", "6")
            .lowercase()

    private fun parse(text: String): List<WhqRoom> {
        val root = JSONObject(text)
        val areas: JSONArray = root.optJSONArray("areas") ?: JSONArray(text)
        val result = ArrayList<WhqRoom>(5614)
        for (i in 0 until areas.length()) {
            val area = areas.optJSONObject(i) ?: continue
            val areaId = area.optString("id")
            val areaName = area.optString("name")
            val buildings = area.optJSONArray("subMenus") ?: continue
            for (j in 0 until buildings.length()) {
                val building = buildings.optJSONObject(j) ?: continue
                val buildingId = building.optString("id")
                val buildingName = building.optString("name")
                val rooms = building.optJSONArray("subMenus") ?: continue
                for (k in 0 until rooms.length()) {
                    val room = rooms.optJSONObject(k) ?: continue
                    result += WhqRoom(
                        areaId = areaId,
                        areaName = areaName,
                        buildingId = buildingId,
                        buildingName = buildingName,
                        roomId = room.optString("id"),
                        roomName = room.optString("name")
                    )
                }
            }
        }
        return result
    }
}
