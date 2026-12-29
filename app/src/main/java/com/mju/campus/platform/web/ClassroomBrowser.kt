package com.mju.campus.platform.web

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.feature.classroom.ClassroomSearch
import com.mju.campus.feature.classroom.ClassroomState.Browser
import com.mju.campus.feature.classroom.ClassroomState.Failure
import com.mju.campus.ui.classroom.ClassroomWebActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ClassroomBrowser(
    search: ClassroomSearch,
    request: Browser?,
    onResult: (Browser, String, String) -> Unit
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = search.state.value as? Browser ?: return@rememberLauncherForActivityResult
        if (!pending.visible) return@rememberLauncherForActivityResult
        if (result.resultCode != Activity.RESULT_OK) search.fail(pending, Failure.CANCELLED)
        else onResult(
            pending,
            result.data?.getStringExtra(ClassroomWebActivity.EXTRA_RESULT_JSON).orEmpty(),
            result.data?.getStringExtra(ClassroomWebActivity.EXTRA_COOKIE).orEmpty()
        )
    }
    if (request == null) return
    LaunchedEffect(request) {
        if (request.visible) {
            if (search.claimManualLaunch(request)) {
                val intent = Intent(context, ClassroomWebActivity::class.java)
                    .putExtra(ClassroomWebActivity.EXTRA_YEAR, request.year)
                    .putExtra(ClassroomWebActivity.EXTRA_TERM, request.term)
                    .putExtra(ClassroomWebActivity.EXTRA_ZCD, request.zcd)
                    .putExtra(ClassroomWebActivity.EXTRA_JCD, request.jcd)
                    .putExtra(ClassroomWebActivity.EXTRA_XQJ, request.xqj)
                    .putExtra(ClassroomWebActivity.EXTRA_KEYWORD, request.keyword)
                    .putExtra(ClassroomWebActivity.EXTRA_MIN_SEATS, request.minSeats)
                    .putExtra(ClassroomWebActivity.EXTRA_BUILDING, request.query.buildingId)
                    .putExtra(ClassroomWebActivity.EXTRA_CATEGORY, request.query.categoryId)
                runCatching { launcher.launch(intent) }.onFailure { search.fail(request, Failure.WEB_UNAVAILABLE) }
            }
        } else {
            delay(ClassroomSearch.SILENT_TIMEOUT_MS)
            search.fail(request, Failure.TIMEOUT)
        }
    }
    if (!request.visible) key(request) {
        val portal = remember(request) {
            ClassroomPortal(
                year = request.year,
                term = request.term,
                zcd = request.zcd,
                jcd = request.jcd,
                xqj = request.xqj,
                keyword = request.keyword,
                minSeats = request.minSeats,
                buildingId = request.query.buildingId,
                categoryId = request.query.categoryId,
                seedCookie = request.seedCookie,
                onResult = { json, cookie -> onResult(request, json, cookie) },
                onUnavailable = { status ->
                    val reason = when (status) {
                        401 -> Failure.LOGIN_REQUIRED
                        403 -> Failure.DENIED
                        else -> Failure.WEB_UNAVAILABLE
                    }
                    search.fail(request, reason)
                },
                onNeedLogin = { search.fail(request, Failure.LOGIN_REQUIRED) }
            )
        }
        AndroidView(
            modifier = Modifier.size(1.dp).alpha(0f),
            factory = portal::createView,
            onRelease = portal::release
        )
    }
}
