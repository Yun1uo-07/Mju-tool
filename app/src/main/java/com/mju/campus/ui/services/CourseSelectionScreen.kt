package com.mju.campus.ui.services

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.jwglxt.CourseFilterOption
import com.mju.campus.data.jwglxt.CourseOffer
import com.mju.campus.data.jwglxt.CourseScope
import com.mju.campus.data.jwglxt.CourseSection
import com.mju.campus.data.jwglxt.CourseSelectionContext
import com.mju.campus.data.jwglxt.SelectedCourse
import com.mju.campus.feature.academic.EnrolmentFeature
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseSelectionScreen(enrolment: EnrolmentFeature, onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) } // 0=可选课程 1=已选课程
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }

    var context by remember { mutableStateOf<CourseSelectionContext?>(null) }
    var activeScope by remember { mutableStateOf<CourseScope?>(null) }
    var keyword by remember { mutableStateOf("") }
    var filters by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var filterOptions by remember { mutableStateOf<Map<String, List<CourseFilterOption>>>(emptyMap()) }
    var showFilters by remember { mutableStateOf(false) }
    var offers by remember { mutableStateOf<List<CourseOffer>>(emptyList()) }
    var selectedCourses by remember { mutableStateOf<List<SelectedCourse>>(emptyList()) }

    var detailOffer by remember { mutableStateOf<CourseOffer?>(null) }
    var sections by remember { mutableStateOf<List<CourseSection>>(emptyList()) }
    var loadingSections by remember { mutableStateOf(false) }

    var confirmSelect by remember { mutableStateOf<Pair<CourseOffer, CourseSection>?>(null) }
    var confirmDrop by remember { mutableStateOf<SelectedCourse?>(null) }

    fun reloadOffers(scope: CourseScope) {
        loading = true
        status = ""
        isError = false
        enrolment.listSelectionOffers(scope, keyword.trim(), filters) { ok, list, msg ->
            loading = false
            isError = !ok
            if (ok) offers = list else status = msg
        }
    }

    fun reloadSelected(ctx: CourseSelectionContext) {
        loading = true
        status = ""
        isError = false
        enrolment.listSelectedCourses(ctx) { ok, list, msg ->
            loading = false
            isError = !ok
            if (ok) selectedCourses = list else status = msg
        }
    }

    fun loadAll() {
        loading = true
        status = ""
        isError = false
        enrolment.loadSelectionContext { ok, ctx, msg ->
            if (!ok || ctx == null) {
                loading = false
                isError = true
                status = msg.ifBlank { "加载选课入口失败" }
                return@loadSelectionContext
            }
            context = ctx
            if (!ctx.roundOpen) {
                loading = false
                status = msg
                return@loadSelectionContext
            }
            val scope = ctx.scopes.firstOrNull()
            activeScope = scope
            if (tab == 0 && scope != null) {
                reloadOffers(scope)
            } else {
                reloadSelected(ctx)
            }
        }
    }

    LaunchedEffect(Unit) {
        loadAll()
        enrolment.loadSelectionFilters { ok, map, _ -> if (ok) filterOptions = map }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "自主选课",
                subtitle = if (context?.roundOpen == true) "串行提交 · 写操作需二次确认" else "查询轮次与已选课程",
                onBack = onBack,
                trailing = {
                    GlassIconButton(onClick = {
                        val ctx = context
                        if (ctx == null || !ctx.roundOpen) loadAll()
                        else if (tab == 0 && activeScope != null) reloadOffers(activeScope!!)
                        else reloadSelected(ctx)
                    }) {
                        if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (status.isNotBlank()) {
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isError) MaterialTheme.colorScheme.error else LiquidColors.Blue,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            val ctx = context
            if (ctx != null && !ctx.roundOpen) {
                GlassCard(contentPadding = PaddingValues(18.dp)) {
                    Text("当前不在选课开放窗口", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        ctx.message.ifBlank { "学校尚未开放当前账号的选课轮次，开放后点击重新检查即可。" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    GlassButton(
                        text = if (loading) "检查中…" else "重新检查",
                        onClick = { loadAll() },
                        primary = true,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                return@Column
            }

            if (ctx != null && ctx.roundOpen) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(
                        label = "可选课程",
                        selected = tab == 0,
                        onClick = {
                            tab = 0
                            activeScope?.let { reloadOffers(it) }
                        }
                    )
                    GlassChip(
                        label = "已选课程 (${selectedCourses.size})",
                        selected = tab == 1,
                        onClick = {
                            tab = 1
                            reloadSelected(ctx)
                        }
                    )
                }

                if (tab == 0) {
                    if (ctx.scopes.size > 1) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ctx.scopes.forEach { scope ->
                                GlassChip(
                                    label = scope.name,
                                    selected = activeScope?.id == scope.id,
                                    onClick = {
                                        activeScope = scope
                                        reloadOffers(scope)
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassTextField(
                            value = keyword,
                            onValueChange = { keyword = it },
                            label = "搜索课程名 / 教师",
                            modifier = Modifier.weight(1f)
                        )
                        GlassIconButton(onClick = { activeScope?.let { reloadOffers(it) } }) {
                            Icon(Icons.Filled.Search, contentDescription = "搜索", tint = LiquidColors.Blue)
                        }
                        GlassChip(
                            label = if (filters.isEmpty()) "筛选" else "筛选 ${filters.size}",
                            selected = filters.isNotEmpty(),
                            onClick = {
                                showFilters = true
                                // 首次打开 / 上次拉取失败时补拉一次选项
                                if (filterOptions["kkbm"].isNullOrEmpty() || filterOptions["xy"].isNullOrEmpty()) {
                                    enrolment.loadSelectionFilters { ok, map, _ -> if (ok) filterOptions = map }
                                }
                            }
                        )
                    }

                    if (offers.isEmpty() && !loading) {
                        GlassCard(contentPadding = PaddingValues(16.dp)) {
                            Text(
                                "暂无可选课程，试试切换类别或调整关键词。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (offers.isNotEmpty()) {
                        GlassCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                            offers.forEachIndexed { idx, offer ->
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            detailOffer = offer
                                            sections = emptyList()
                                            loadingSections = true
                                            enrolment.listSelectionSections(offer) { ok, list, msg ->
                                                loadingSections = false
                                                if (ok) sections = list
                                                else {
                                                    isError = true
                                                    status = msg
                                                }
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            offer.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (offer.credit.isNotBlank()) {
                                            Text(
                                                "${offer.credit} 学分",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = LiquidColors.Blue,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    val meta = listOfNotNull(
                                        offer.teacher.takeIf { it.isNotBlank() },
                                        offer.time.takeIf { it.isNotBlank() },
                                        offer.location.takeIf { it.isNotBlank() },
                                        if (offer.selected != null && offer.capacity != null) "已选 ${offer.selected}/${offer.capacity}" else null
                                    ).joinToString(" · ")
                                    if (meta.isNotBlank()) {
                                        Text(
                                            meta,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (idx != offers.lastIndex) {
                                    GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.25f)
                                }
                            }
                        }
                    }
                } else {
                    if (selectedCourses.isEmpty() && !loading) {
                        GlassCard(contentPadding = PaddingValues(16.dp)) {
                            Text(
                                "当前已选课程为空，点右上角可刷新。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (selectedCourses.isNotEmpty()) {
                        GlassCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                            selectedCourses.forEachIndexed { idx, item ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            item.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val meta = listOf(
                                            item.credit.takeIf { it.isNotBlank() }?.let { "${it}学分" }.orEmpty(),
                                            item.teacher,
                                            item.time,
                                            item.location
                                        ).filter { it.isNotBlank() }.joinToString(" · ")
                                        if (meta.isNotBlank()) {
                                            Text(
                                                meta,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    TextButton(onClick = { confirmDrop = item }) {
                                        Text("退课", color = LiquidColors.Red)
                                    }
                                }
                                if (idx != selectedCourses.lastIndex) {
                                    GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.25f)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    detailOffer?.let { offer ->
        ModalBottomSheet(
            onDismissRequest = { detailOffer = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(offer.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (loadingSections) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("正在加载教学班…", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (sections.isEmpty()) {
                    Text(
                        "未获取到可选教学班",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    sections.forEach { sec ->
                        GlassCard(shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(14.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(sec.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    val meta = listOfNotNull(
                                        sec.teacher.takeIf { it.isNotBlank() },
                                        sec.time.takeIf { it.isNotBlank() },
                                        sec.location.takeIf { it.isNotBlank() },
                                        if (sec.selected != null && sec.capacity != null) "余量 ${sec.capacity - sec.selected}（${sec.selected}/${sec.capacity}）" else null
                                    ).joinToString(" · ")
                                    if (meta.isNotBlank()) {
                                        Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(LiquidColors.Blue)
                                        .clickable { confirmSelect = offer to sec }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text("选课", style = MaterialTheme.typography.labelMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmSelect?.let { (offer, sec) ->
        AlertDialog(
            onDismissRequest = { confirmSelect = null },
            title = { Text("确认选课") },
            text = {
                Text("确认选择「${offer.name}」（${sec.name}${if (sec.teacher.isNotBlank()) " · ${sec.teacher}" else ""}）？\n提交后不做自动重试，若结果未知请先刷新已选列表。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmSelect = null
                    detailOffer = null
                    loading = true
                    enrolment.submitSelectCourse(offer, sec, confirmed = true) { out ->
                        loading = false
                        isError = !out.success
                        status = out.message
                        if (out.success || out.uncertain) {
                            context?.let { reloadSelected(it) }
                        }
                    }
                }) { Text("确认选课") }
            },
            dismissButton = {
                TextButton(onClick = { confirmSelect = null }) { Text("取消") }
            }
        )
    }

    confirmDrop?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDrop = null },
            title = { Text("确认退课") },
            text = { Text("确认退选「${item.name}」？退课操作不可撤销，且不做自动重试。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDrop = null
                    loading = true
                    enrolment.submitDropCourse(item, confirmed = true) { out ->
                        loading = false
                        isError = !out.success
                        status = out.message
                        if (out.success || out.uncertain) {
                            context?.let { reloadSelected(it) }
                        }
                    }
                }) { Text("确认退课", color = LiquidColors.Red) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDrop = null }) { Text("取消") }
            }
        )
    }

    if (showFilters) {
        ModalBottomSheet(
            onDismissRequest = { showFilters = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("筛选课程", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "不选就是全部；选完点「应用」重新查询。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilterGroup("开课学院", "kkbm", filterOptions["kkbm"].orEmpty(), filters) { filters = it }
                FilterGroup("年级", "nj", filterOptions["nj"].orEmpty(), filters) { filters = it }
                FilterGroup("学院", "xy", filterOptions["xy"].orEmpty(), filters) { filters = it }
                FilterGroup("有无余量", "yl", filterOptions["yl"].orEmpty(), filters) { filters = it }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(
                        text = "重置",
                        onClick = {
                            filters = emptyMap()
                            showFilters = false
                            activeScope?.let { reloadOffers(it) }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "应用",
                        primary = true,
                        onClick = {
                            showFilters = false
                            activeScope?.let { reloadOffers(it) }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterGroup(
    title: String,
    key: String,
    options: List<CourseFilterOption>,
    filters: Map<String, String>,
    onChange: (Map<String, String>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassChip(
                label = "全部",
                selected = filters[key].isNullOrBlank(),
                onClick = { onChange(filters - key) }
            )
            options.forEach { o ->
                GlassChip(
                    label = o.label,
                    selected = filters[key] == o.value,
                    onClick = { onChange(filters + (key to o.value)) }
                )
            }
        }
    }
}
