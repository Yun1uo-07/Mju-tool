package com.mju.campus.feature.academic

import com.mju.campus.data.AppRepository
import com.mju.campus.data.jwglxt.CourseFilterOption
import com.mju.campus.data.jwglxt.CourseOffer
import com.mju.campus.data.jwglxt.CourseScope
import com.mju.campus.data.jwglxt.CourseSection
import com.mju.campus.data.jwglxt.CourseSelectionClient
import com.mju.campus.data.jwglxt.CourseSelectionContext
import com.mju.campus.data.jwglxt.JwglSessionManager
import com.mju.campus.data.jwglxt.SelectedCourse
import com.mju.campus.data.jwglxt.SelectionOutcome
import com.mju.campus.data.jwglxt.TextbookClient
import com.mju.campus.data.jwglxt.TextbookItem
import com.mju.campus.data.jwglxt.TextbookPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class EnrolmentFeature(
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    private val selectionClient by lazy { CourseSelectionClient() }
    private val textbookClient by lazy { TextbookClient() }

    /** 自主选课（P2） */
    fun loadSelectionContext(onDone: (Boolean, CourseSelectionContext?, String) -> Unit) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val config = repo.jwglConfig.first()
                    val sid = repo.gradeStudentId.first().ifBlank { config.username }
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.loadContext(cookie, sid)
                    }
                }
            }
            res.fold(
                onSuccess = { ctx -> onDone(true, ctx, ctx.message) },
                onFailure = { e -> onDone(false, null, e.message ?: "加载选课状态失败") }
            )
        }
    }

    fun listSelectionOffers(
        courseScope: CourseScope,
        keyword: String,
        filters: Map<String, String> = emptyMap(),
        onDone: (Boolean, List<CourseOffer>, String) -> Unit
    ) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.listAllOffers(cookie, courseScope, keyword, filters)
                    }
                }
            }
            res.fold(
                onSuccess = { list -> onDone(true, list, "") },
                onFailure = { e -> onDone(false, emptyList(), e.message ?: "加载可选课程失败") }
            )
        }
    }

    /** 选课筛选下拉项：开课学院 / 年级 / 学院 / 有无余量。 */
    fun loadSelectionFilters(onDone: (Boolean, Map<String, List<CourseFilterOption>>, String) -> Unit) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.loadFilterOptions(cookie)
                    }
                }
            }
            res.fold(
                onSuccess = { map -> onDone(true, map, "") },
                onFailure = { e -> onDone(false, emptyMap(), e.message ?: "加载筛选项失败") }
            )
        }
    }

    /** 教材预订：按学年学期拉列表。 */
    fun loadTextbooks(
        xnm: String,
        xqm: String,
        keyword: String,
        onDone: (Boolean, TextbookPage, String) -> Unit
    ) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        // 纯数字/字母当课程号查 kch，其余当教材名查 jcmc，
                        // 避免一个关键词同时套两个字段导致查不到
                        val isCode = keyword.matches(Regex("[A-Za-z0-9]{4,}"))
                        textbookClient.load(
                            cookie,
                            xnm,
                            xqm,
                            courseKeyword = if (isCode) keyword else "",
                            bookKeyword = if (isCode) "" else keyword
                        )
                    }
                }
            }
            res.fold(
                onSuccess = { page -> onDone(true, page, "") },
                onFailure = { e -> onDone(false, TextbookPage(emptyList(), 0), e.message ?: "加载教材失败") }
            )
        }
    }

    fun bookTextbook(item: TextbookItem, onDone: (SelectionOutcome) -> Unit) {
        scope.launch {
            val out = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = JwglSessionManager.ensureCookie(repo)
                        ?: error("没有有效教务会话，请先重新登录")
                    textbookClient.book(cookie, item, confirmed = true)
                }.getOrElse { e -> SelectionOutcome(false, true, "网络异常，结果未知：${e.message.orEmpty()}") }
            }
            onDone(out)
        }
    }

    fun unbookTextbook(item: TextbookItem, onDone: (SelectionOutcome) -> Unit) {
        scope.launch {
            val out = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = JwglSessionManager.ensureCookie(repo)
                        ?: error("没有有效教务会话，请先重新登录")
                    textbookClient.unbook(cookie, item, confirmed = true)
                }.getOrElse { e -> SelectionOutcome(false, true, "网络异常，结果未知：${e.message.orEmpty()}") }
            }
            onDone(out)
        }
    }

    fun listSelectionSections(offer: CourseOffer, onDone: (Boolean, List<CourseSection>, String) -> Unit) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.listSections(cookie, offer)
                    }
                }
            }
            res.fold(
                onSuccess = { list -> onDone(true, list, "") },
                onFailure = { e -> onDone(false, emptyList(), e.message ?: "加载教学班失败") }
            )
        }
    }

    fun listSelectedCourses(context: CourseSelectionContext, onDone: (Boolean, List<SelectedCourse>, String) -> Unit) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.listSelected(cookie, context)
                    }
                }
            }
            res.fold(
                onSuccess = { list -> onDone(true, list, "") },
                onFailure = { e -> onDone(false, emptyList(), e.message ?: "加载已选课程失败") }
            )
        }
    }

    fun submitSelectCourse(offer: CourseOffer, section: CourseSection, confirmed: Boolean, onDone: (SelectionOutcome) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val cookie = JwglSessionManager.ensureCookie(repo)
                if (cookie.isNullOrBlank()) {
                    SelectionOutcome(false, false, "没有有效教务会话，请先重新登录")
                } else {
                    selectionClient.selectCourse(cookie, offer, section, confirmed)
                }
            }
            onDone(outcome)
        }
    }

    fun submitDropCourse(course: SelectedCourse, confirmed: Boolean, onDone: (SelectionOutcome) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val cookie = JwglSessionManager.ensureCookie(repo)
                if (cookie.isNullOrBlank()) {
                    SelectionOutcome(false, false, "没有有效教务会话，请先重新登录")
                } else {
                    selectionClient.dropCourse(cookie, course, confirmed)
                }
            }
            onDone(outcome)
        }
    }
}
