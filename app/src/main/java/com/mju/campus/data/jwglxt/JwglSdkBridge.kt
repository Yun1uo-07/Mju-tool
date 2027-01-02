package com.mju.campus.data.jwglxt

import com.mju.sdk.jwgl.TermSpec
import kotlinx.serialization.json.JsonArray

/** 正方教务协议客户端与解析工具已下沉至独立纯 Kotlin 模块 `:sdk:jwgl`。 */
typealias AcademicPage = com.mju.sdk.jwgl.AcademicPage
typealias MjuCasClient = com.mju.sdk.cas.MjuCasClient
typealias AcademicSessionLock = com.mju.sdk.jwgl.AcademicSessionLock
typealias SeededCookieJar = com.mju.sdk.jwgl.SeededCookieJar
typealias JwglSession = com.mju.sdk.jwgl.JwglSession
typealias StudentQuery = com.mju.sdk.jwgl.StudentQuery
typealias ClassroomPage = com.mju.sdk.jwgl.ClassroomPage
typealias ClassroomClient = com.mju.sdk.jwgl.ClassroomClient
typealias JwglxtClient = com.mju.sdk.jwgl.JwglxtClient
typealias JwglxtStudyClient = com.mju.sdk.jwgl.JwglxtStudyClient
typealias CourseScope = com.mju.sdk.jwgl.CourseScope
typealias CourseOffer = com.mju.sdk.jwgl.CourseOffer
typealias CourseSection = com.mju.sdk.jwgl.CourseSection
typealias SelectedCourse = com.mju.sdk.jwgl.SelectedCourse
typealias CourseSelectionContext = com.mju.sdk.jwgl.CourseSelectionContext
typealias CourseFilterOption = com.mju.sdk.jwgl.CourseFilterOption
typealias SelectionOutcome = com.mju.sdk.jwgl.SelectionOutcome
typealias CourseSelectionClient = com.mju.sdk.jwgl.CourseSelectionClient
typealias TextbookItem = com.mju.sdk.jwgl.TextbookItem
typealias TextbookPage = com.mju.sdk.jwgl.TextbookPage
typealias TextbookClient = com.mju.sdk.jwgl.TextbookClient

internal fun parseAcademicPage(body: String, requestedPage: Int? = 1): AcademicPage =
    com.mju.sdk.jwgl.parseAcademicPage(body, requestedPage)

internal fun <T> collectAcademicPages(
    term: TermSpec,
    fetch: (Int) -> String,
    decode: (JsonArray) -> List<T>
): List<T> = com.mju.sdk.jwgl.collectAcademicPages(term, fetch, decode)

internal fun gridOptions(page: Int, count: Int = 15, now: Long = System.currentTimeMillis()): String =
    com.mju.sdk.jwgl.gridOptions(page, count, now)

internal fun classroomForm(
    year: String,
    semester: String,
    weekMask: Int,
    periodMask: Int,
    day: Int,
    keyword: String,
    minSeats: Int,
    buildingId: String,
    categoryId: String = "",
    campusId: String = "1",
    pageSize: Int = 200,
    page: Int = 1,
    now: Long = System.currentTimeMillis()
): String = com.mju.sdk.jwgl.classroomForm(
    year = year,
    semester = semester,
    weekMask = weekMask,
    periodMask = periodMask,
    day = day,
    keyword = keyword,
    minSeats = minSeats,
    buildingId = buildingId,
    categoryId = categoryId,
    campusId = campusId,
    pageSize = pageSize,
    page = page,
    now = now
)
