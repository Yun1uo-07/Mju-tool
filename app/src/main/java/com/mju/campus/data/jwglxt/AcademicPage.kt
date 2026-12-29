package com.mju.campus.data.jwglxt

import com.mju.campus.data.TermSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Authentication, authorization, malformed data and a verified empty result are distinct. */
internal sealed class AcademicQueryException(message: String) : IllegalStateException(message) {
    class SignedOut : AcademicQueryException("教务会话已失效，请重新登录")
    class Denied : AcademicQueryException("教务系统拒绝了本次查询，请在教务网页确认是否开放")
    class Invalid : AcademicQueryException("教务返回的数据无法识别，已保留上次结果")
    class Incomplete : AcademicQueryException("教务返回的数据不完整，请重新查询")
    class WrongTerm : AcademicQueryException("教务返回的学期与查询条件不一致，请重新选择学期")
}

internal data class AcademicPage(
    val rows: JsonArray,
    val number: Int,
    val total: Int?,
    val pages: Int?
) {
    val hasNext get() = pages?.let { number < it } ?: (total != null && rows.size < total && number == 1)
}

internal fun parseAcademicPage(body: String, requestedPage: Int? = 1): AcademicPage {
    val text = body.trim().removePrefix("\uFEFF").trim()
    if (JwglSession.isLoginHtml(text)) throw AcademicQueryException.SignedOut()
    if (!text.startsWith("{") && ("没有访问权限" in text || "无权限" in text || "无权访问" in text)) {
        throw AcademicQueryException.Denied()
    }
    val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        ?: throw AcademicQueryException.Invalid()
    val levels = mutableListOf<JsonObject>()

    fun locate(obj: JsonObject, depth: Int = 0): JsonArray? {
        if (depth > 3) return null
        levels.add(obj)
        fun value(key: String) = (obj[key] as? JsonPrimitive)?.content.orEmpty()
        val msg = listOf("message", "error", "msg", "errorMessage").joinToString(" ") { value(it) }
        if (value("code") == "403" || "无权限" in msg || "没有访问权限" in msg || "无权访问" in msg) {
            throw AcademicQueryException.Denied()
        }
        if (value("code") == "401" || "未登录" in msg || "重新登录" in msg) {
            throw AcademicQueryException.SignedOut()
        }
        if (listOf("success", "sucess", "ok").any { value(it).lowercase() in listOf("false", "0") } ||
            value("error").lowercase() !in listOf("", "null", "0", "false") ||
            (value("code").toIntOrNull() ?: 0) >= 400) throw AcademicQueryException.Invalid()
        for (key in listOf("items", "tmpList", "data", "result")) {
            when (val content = obj[key]) {
                is JsonArray -> return content
                is JsonObject -> if (key == "result" || key == "data") locate(content, depth + 1)?.let { return it }
                else -> Unit
            }
        }
        return null
    }
    val rows = locate(root) ?: throw AcademicQueryException.Invalid()
    fun metadata(vararg keys: String): Int? {
        for (key in keys) for (obj in levels) {
            val element = obj[key] ?: continue
            val value = (element as? JsonPrimitive)?.intOrNull ?: throw AcademicQueryException.Invalid()
            if (value < 0) throw AcademicQueryException.Invalid()
            return value
        }
        return null
    }
    val page = metadata("currentPage") ?: requestedPage ?: 1
    val total = metadata("totalResult", "totalCount")
    val pages = metadata("totalPage")
    if (page <= 0 || (requestedPage != null && page != requestedPage) || rows.any { it !is JsonObject } ||
        (rows.isEmpty() && ((total ?: 0) > 0 || page > 1 || (pages ?: 0) > 1)) ||
        (rows.isNotEmpty() && ((total != null && rows.size > total) || (pages != null && page > pages)))) {
        throw AcademicQueryException.Incomplete()
    }
    return AcademicPage(rows, page, total, pages)
}

internal fun TermSpec.checkResponseTerm(year: String, code: String) {
    if ((year.isNotBlank() && year != xnm.toString() && year != academicYearLabel) ||
        (code.isNotBlank() && code != jwglXqm && (term == 3 || code != term.toString()))) {
        throw AcademicQueryException.WrongTerm()
    }
}

internal fun AcademicPage.checkTerm(term: TermSpec) {
    rows.forEach { row ->
        val obj = row as JsonObject
        val year = (obj["xnm"] as? JsonPrimitive)?.content.orEmpty().trim()
        val code = (obj["xqm"] as? JsonPrimitive)?.content.orEmpty().trim()
        term.checkResponseTerm(year, code)
    }
}

internal fun <T> collectAcademicPages(
    term: TermSpec,
    fetch: (Int) -> String,
    decode: (JsonArray) -> List<T>
): List<T> {
    val result = mutableListOf<T>()
    var expected: Int? = null
    var number = 1
    var received = 0
    var previous: JsonArray? = null
    while (true) {
        val page = parseAcademicPage(fetch(number), number)
        page.checkTerm(term)
        if (number == 1) expected = page.total
        if (page.rows == previous || page.total != expected) throw AcademicQueryException.Incomplete()
        previous = page.rows
        result.addAll(decode(page.rows))
        received += page.rows.size
        if (!page.hasNext && (page.pages != null || received >= (expected ?: 0))) break
        if (page.rows.isEmpty() || ++number > 100) throw AcademicQueryException.Incomplete()
    }
    if (expected != null && received != expected) throw AcademicQueryException.Incomplete()
    return result
}

internal fun gridOptions(page: Int, count: Int = 15, now: Long = System.currentTimeMillis()): String =
    "&_search=false&nd=$now&queryModel.showCount=$count&queryModel.currentPage=$page" +
        "&queryModel.sortName=+&queryModel.sortOrder=asc&time=${page - 1}"
