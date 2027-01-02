package com.mju.campus.ui.classroom

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mju.campus.data.TermCalculator
import com.mju.campus.platform.web.ClassroomPortal
import com.mju.campus.ui.theme.MjuCampusTheme
import com.mju.design.components.CampusWebShell
import com.mju.design.theme.GlassButton
import com.mju.design.theme.LiquidBackground
import com.mju.design.theme.LiquidColors

/** 网页查询窗口，复用 `:core:design` 的 [CampusWebShell] 与教务页面适配器。 */
class ClassroomWebActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        val auto = TermCalculator.autoTerm()
        val year = intent.getStringExtra(EXTRA_YEAR).orEmpty().ifBlank { auto.xnm.toString() }
        val term = intent.getStringExtra(EXTRA_TERM).orEmpty().ifBlank { auto.jwglXqm }
        val zcd = intent.getIntExtra(EXTRA_ZCD, 0)
        val jcd = intent.getIntExtra(EXTRA_JCD, 0)
        val xqj = intent.getIntExtra(EXTRA_XQJ, 1)
        val keyword = intent.getStringExtra(EXTRA_KEYWORD).orEmpty()
        val minSeats = intent.getIntExtra(EXTRA_MIN_SEATS, 0)
        val buildingId = intent.getStringExtra(EXTRA_BUILDING).orEmpty()
        val categoryId = intent.getStringExtra(EXTRA_CATEGORY).orEmpty()

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    var progress by remember { mutableIntStateOf(0) }
                    var status by remember { mutableStateOf("正在打开教务空闲教室页面…") }
                    var loadError by remember { mutableStateOf<String?>(null) }
                    val portal = remember {
                        ClassroomPortal(
                            year, term, zcd, jcd, xqj, keyword, minSeats, buildingId, categoryId,
                            onProgress = { progress = it },
                            onUnavailable = { code ->
                                val msg = when (code) {
                                    401 -> "请先登录教务系统"
                                    403 -> "教务系统拒绝了本次访问"
                                    else -> "网页加载失败，请检查网络后重试"
                                }
                                status = msg
                                loadError = msg
                            },
                            onQuery = {
                                loadError = null
                                status = "页面已就绪，正在查询…"
                            },
                            onNeedLogin = {
                                loadError = null
                                status = "请先在教务页面完成登录"
                            },
                            onResult = { json, cookie ->
                                setResult(
                                    Activity.RESULT_OK,
                                    Intent().putExtra(EXTRA_RESULT_JSON, json).putExtra(EXTRA_COOKIE, cookie)
                                )
                                finish()
                            }
                        )
                    }

                    CampusWebShell(
                        title = "空闲教室 · 网页模式",
                        subtitle = status,
                        progress = progress,
                        loadError = loadError,
                        progressColor = LiquidColors.Purple,
                        onBack = { finish() },
                        onReloadClearError = { loadError = null },
                        onReleaseWebView = portal::release,
                        bottomBar = {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                GlassButton(
                                    text = "手动重新查询",
                                    onClick = {
                                        loadError = null
                                        status = "正在重新查询…"
                                        if (!portal.retry()) status = "请等待教务查询页面加载完成"
                                    },
                                    primary = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        },
                        createWebView = portal::createView
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_YEAR = "year"
        const val EXTRA_TERM = "term"
        const val EXTRA_ZCD = "zcd"
        const val EXTRA_JCD = "jcd"
        const val EXTRA_XQJ = "xqj"
        const val EXTRA_KEYWORD = "keyword"
        const val EXTRA_MIN_SEATS = "min_seats"
        const val EXTRA_BUILDING = "building"
        const val EXTRA_CATEGORY = "category"
        const val EXTRA_RESULT_JSON = "result_json"
        const val EXTRA_COOKIE = "cookie"
    }
}
