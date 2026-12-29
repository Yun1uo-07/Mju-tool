package com.mju.campus.feature.study

import java.net.URI

/** 学习通登录回调的最小判断及分域会话合并规则。 */
internal object StudySession {
    private fun items(value: String): List<String> = value.split(';')
        .map { it.trim() }.filter { it.indexOf('=') > 0 && '\n' !in it && '\r' !in it }

    fun hasLogin(value: String): Boolean = items(value).any {
        it.substringBefore('=').trim() in setOf("_uid", "uf", "_d") && it.substringAfter('=').isNotBlank()
    }

    fun loginComplete(url: String, value: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.host.equals("i.chaoxing.com", true) &&
            uri.userInfo == null && uri.port in setOf(-1, 443) &&
            !uri.path.orEmpty().contains("passport") && hasLogin(value)
    }

    fun merge(notice: String, main: String): String {
        val result = linkedMapOf<String, String>()
        for (item in items(notice) + items(main)) result[item.substringBefore('=').trim()] = item
        return result.values.joinToString("; ")
    }
}
