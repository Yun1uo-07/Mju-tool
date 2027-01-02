package com.mju.campus.ui.services

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.jwglxt.TextbookItem
import com.mju.campus.feature.academic.EnrolmentFeature
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassConfirmDialog
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular

/**
 * 教材预订（原生）。
 *
 * 入口不是 `jcgl` 而是 `jcydgl`：`jwglxt/jcydgl/xsjcyd_cxXsjcydIndex.html?gnmkdm=N253545`。
 * 列表接口是 POST 表单；预订/退订要带整行教材字段。
 */
@Composable
fun TextbookScreen(enrolment: EnrolmentFeature, onBack: () -> Unit) {
    val term = remember { TermCalculator.autoTerm() }
    var items by remember { mutableStateOf<List<TextbookItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var confirmBook by remember { mutableStateOf<TextbookItem?>(null) }
    var confirmUnbook by remember { mutableStateOf<TextbookItem?>(null) }

    fun reload() {
        loading = true
        status = ""
        isError = false
        enrolment.loadTextbooks(term.xnm.toString(), term.jwglXqm, keyword.trim()) { ok, page, msg ->
            loading = false
            isError = !ok
            if (ok) {
                items = page.items
                notice = page.notice
                status = "共 ${page.total} 条教材"
            } else {
                status = msg
            }
        }
    }

    LaunchedEffect(Unit) { reload() }

    MjuPageScaffold(
        title = "教材预订",
        subtitle = term.label,
        onBack = onBack,
        trailing = {
            GlassIconButton(
                onClick = { if (!loading) reload() },
                contentDescription = "刷新教材列表"
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
            }
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MjuSpacing.screenHorizontal)
                .padding(top = MjuSpacing.xs, bottom = MjuSpacing.bottomSafe),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            GlassCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    "按学期查看教材，可预订 / 退订。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (notice.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        notice,
                        style = MaterialTheme.typography.labelSmall,
                        color = LiquidColors.Orange,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = "课程 / 教材名",
                        modifier = Modifier.weight(1f)
                    )
                    GlassIconButton(
                        onClick = { if (!loading) reload() },
                        contentDescription = "查询教材"
                    ) {
                        if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.Search, contentDescription = null, tint = LiquidColors.Blue)
                    }
                    GlassChip(
                        label = "刷新",
                        selected = false,
                        onClick = { if (!loading) reload() }
                    )
                }
                if (status.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        status,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isError) MaterialTheme.colorScheme.error else LiquidColors.Mint
                    )
                }
            }

            if (items.isEmpty() && !loading) {
                GlassCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        "没有查到教材（可能本学期没有预订任务或不在预订时间）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items.forEach { item ->
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(14.dp),
                    tint = if (item.booked) LiquidColors.Mint else LiquidColors.Blue
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.courseName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                item.bookName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = listOf(item.author, item.publisher, item.edition)
                                .filter { it.isNotBlank() }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                            val price = buildString {
                                if (item.price.isNotBlank()) append("¥").append(item.price)
                                if (item.discountPrice.isNotBlank()) append("  折后 ¥").append(item.discountPrice)
                            }
                            if (price.isNotBlank()) {
                                Text(
                                    price,
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = LiquidColors.Orange,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            GlassBadge(
                                text = if (item.booked) "已预订" else "未预订",
                                tone = if (item.booked) GlassBadgeTone.SUCCESS else GlassBadgeTone.NEUTRAL
                            )
                            Spacer(Modifier.height(8.dp))
                            GlassChip(
                                label = if (item.booked) "退订" else "预订",
                                selected = item.booked,
                                accent = if (item.booked) LiquidColors.Red else LiquidColors.Mint,
                                onClick = {
                                    if (item.booked) confirmUnbook = item else confirmBook = item
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    confirmBook?.let { item ->
        GlassConfirmDialog(
            onDismissRequest = { confirmBook = null },
            title = "确认预订",
            message = "预订《${item.bookName}》？折后价 ${item.discountPrice.ifBlank { item.price }} 元。",
            confirmText = "确认预订",
            onConfirm = {
                confirmBook = null
                loading = true
                enrolment.bookTextbook(item) { out ->
                    loading = false
                    status = out.message
                    isError = !out.success
                    reload()
                }
            }
        )
    }

    confirmUnbook?.let { item ->
        GlassConfirmDialog(
            onDismissRequest = { confirmUnbook = null },
            title = "确认退订",
            message = "退订《${item.bookName}》？",
            confirmText = "确认退订",
            destructive = true,
            onConfirm = {
                confirmUnbook = null
                loading = true
                enrolment.unbookTextbook(item) { out ->
                    loading = false
                    status = out.message
                    isError = !out.success
                    reload()
                }
            }
        )
    }
}
