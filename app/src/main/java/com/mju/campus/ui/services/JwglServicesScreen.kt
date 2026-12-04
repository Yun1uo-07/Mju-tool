package com.mju.campus.ui.services

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassSectionLabel
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar

private data class JwglWebServiceItem(
    val title: String,
    val subtitle: String,
    val url: String,
    val icon: ImageVector,
    val tint: Color
)

private val webServiceItems = listOf(
    JwglWebServiceItem(
        title = "教务系统主页",
        subtitle = "完整菜单与公告通知",
        url = "http://jwgl.mju.edu.cn/jwglxt/xtgl/index_initMenu.html",
        icon = Icons.Outlined.OpenInBrowser,
        tint = LiquidColors.Blue
    ),
    JwglWebServiceItem(
        title = "培养方案与学业情况",
        subtitle = "各学期课程要求与修读进度",
        url = "http://jwgl.mju.edu.cn/jwglxt/xsxy/xsxyqk_cxXsxyqkIndex.html?gnmkdm=N105515&layout=default",
        icon = Icons.Outlined.School,
        tint = LiquidColors.Indigo
    ),
    JwglWebServiceItem(
        title = "学生评价（评教）",
        subtitle = "期末教学质量评价入口",
        url = "http://jwgl.mju.edu.cn/jwglxt/xspjgl/xspj_cxXspjIndex.html?doType=details&gnmkdm=N401605&layout=default",
        icon = Icons.Outlined.RateReview,
        tint = LiquidColors.Orange
    ),
    JwglWebServiceItem(
        title = "重修 / 补考报名",
        subtitle = "重修课程与报名确认",
        url = "http://jwgl.mju.edu.cn/jwglxt/cxbm/cxbm_cxXscxbmIndex.html?gnmkdm=N253520&layout=default",
        icon = Icons.AutoMirrored.Outlined.Assignment,
        tint = LiquidColors.Purple
    ),
    JwglWebServiceItem(
        title = "考试 / 考级报名",
        subtitle = "四六级 / 计算机等考级报名",
        url = "http://jwgl.mju.edu.cn/jwglxt/ksbm/ksbm_cxXsksbmIndex.html?gnmkdm=N358010&layout=default",
        icon = Icons.AutoMirrored.Outlined.FactCheck,
        tint = LiquidColors.Teal
    ),
    JwglWebServiceItem(
        title = "成绩单打印",
        subtitle = "官方电子成绩单",
        url = "http://jwgl.mju.edu.cn/jwglxt/bysxx/cjd_cxXscjdIndex.html?gnmkdm=N305015&layout=default",
        icon = Icons.Outlined.Print,
        tint = Color(0xFF60646C)
    )
)

@Composable
fun JwglServicesScreen(
    onBack: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenProgress: () -> Unit,
    onOpenSelection: () -> Unit,
    onOpenTextbook: () -> Unit
) {
    val context = LocalContext.current
    val openWeb: (String, String) -> Unit = { title, url ->
        context.startActivity(
            Intent(context, JwglWebActivity::class.java)
                .putExtra(JwglWebActivity.EXTRA_TITLE, title)
                .putExtra(JwglWebActivity.EXTRA_URL, url)
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "教务服务",
                subtitle = "常用原生查询与低频网页入口",
                onBack = onBack
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GlassSectionLabel("原生适配")
            GlassCard(contentPadding = PaddingValues(0.dp)) {
                ServiceRow(
                    title = "自主选课",
                    subtitle = "查看选课轮次、可选课程、教学班与已选退课",
                    icon = Icons.Outlined.Checklist,
                    tint = LiquidColors.Blue,
                    divider = true,
                    onClick = onOpenSelection
                )
                ServiceRow(
                    title = "教材预订",
                    subtitle = "按学期查看教材、预订与退订",
                    icon = Icons.AutoMirrored.Outlined.MenuBook,
                    tint = LiquidColors.Mint,
                    divider = true,
                    onClick = onOpenTextbook
                )
                ServiceRow(
                    title = "考试安排",
                    subtitle = "考场时间、地点、座位号与倒计时",
                    icon = Icons.AutoMirrored.Outlined.EventNote,
                    tint = LiquidColors.Orange,
                    divider = true,
                    onClick = onOpenExams
                )
                ServiceRow(
                    title = "学业完成情况",
                    subtitle = "各类别学分要求与已修进度",
                    icon = Icons.Outlined.Book,
                    tint = LiquidColors.Mint,
                    divider = false,
                    onClick = onOpenProgress
                )
            }

            GlassSectionLabel("网页入口（低频模块）")
            GlassCard(contentPadding = PaddingValues(0.dp)) {
                webServiceItems.forEachIndexed { idx, item ->
                    ServiceRow(
                        title = item.title,
                        subtitle = item.subtitle,
                        icon = item.icon,
                        tint = item.tint,
                        divider = idx != webServiceItems.lastIndex,
                        onClick = { openWeb(item.title, item.url) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ServiceRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    divider: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp)
        )
    }
    if (divider) {
        GlassDivider(modifier = Modifier.padding(start = 62.dp), alpha = 0.22f)
    }
}
