package com.mju.campus.platform.web

import java.net.URI

internal object StudyOrigin {
    private fun host(url: String): String? {
        val origin = runCatching { URI(url) }.getOrNull() ?: return null
        if (origin.scheme != "https" || origin.userInfo != null || origin.port !in setOf(-1, 443)) return null
        return origin.host?.lowercase()
    }

    fun allowsDeviceAccess(url: String): Boolean {
        val name = host(url) ?: return false
        return name == "chaoxing.com" || name.endsWith(".chaoxing.com")
    }

    fun isActivityPage(url: String): Boolean = host(url) == "mobilelearn.chaoxing.com"
}
