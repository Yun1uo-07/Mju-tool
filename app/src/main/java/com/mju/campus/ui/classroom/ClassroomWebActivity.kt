package com.mju.campus.ui.classroom

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.data.TermCalculator
import com.mju.campus.platform.web.ClassroomPortal
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.MjuCampusTheme

/** 网页查询窗口，和内嵌查询共用同一个教务页面适配器。 */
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
                    var progress by remember { mutableFloatStateOf(0f) }
                    var status by remember { mutableStateOf("正在打开教务空闲教室页面…") }
                    val bar by animateFloatAsState(progress, label = "cls-progress")
                    val portal = remember {
                        ClassroomPortal(
                            year, term, zcd, jcd, xqj, keyword, minSeats, buildingId, categoryId,
                            onProgress = { progress = it / 100f },
                            onUnavailable = { code ->
                                status = when (code) {
                                    401 -> "请先登录教务系统"
                                    403 -> "教务系统拒绝了本次访问"
                                    else -> "网页加载失败，请检查网络后重试"
                                }
                            },
                            onQuery = { status = "页面已就绪，正在查询…" },
                            onNeedLogin = { status = "请先在教务页面完成登录" },
                            onResult = { json, cookie ->
                                setResult(
                                    Activity.RESULT_OK,
                                    Intent().putExtra(EXTRA_RESULT_JSON, json).putExtra(EXTRA_COOKIE, cookie)
                                )
                                finish()
                            }
                        )
                    }

                    BackHandler { finish() }

                    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassIconButton(onClick = { finish() }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "返回",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "空闲教室 · 网页模式",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                        }

                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(Color.White.copy(alpha = 0.18f))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(bar.coerceIn(0f, 1f))
                                    .height(2.dp)
                                    .background(Brush.horizontalGradient(listOf(LiquidColors.Blue, LiquidColors.Purple)))
                            )
                        }

                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.White)
                        ) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = portal::createView,
                                onRelease = portal::release
                            )
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            GlassButton(
                                text = "手动重新查询",
                                onClick = {
                                    status = "正在重新查询…"
                                    if (!portal.retry()) status = "请等待教务查询页面加载完成"
                                },
                                primary = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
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
