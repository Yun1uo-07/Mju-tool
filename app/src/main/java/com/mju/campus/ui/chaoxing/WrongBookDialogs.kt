package com.mju.campus.ui.chaoxing

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mju.campus.data.CxQuestion
import com.mju.campus.data.ai.AiProviderPresets
import com.mju.campus.data.ai.AiSolverConfig
import com.mju.campus.data.chaoxing.WrongBookPdfMode
import com.mju.campus.data.chaoxing.WrongBookPdfOptions
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassBottomSheet
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing

/**
 * AI 解答配置液态玻璃抽屉：支持 OpenAI 兼容端点快捷预设 + 自定义 BaseURL / Model / API Key。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiConfigDialog(
    initial: AiSolverConfig,
    onDismiss: () -> Unit,
    onTest: (AiSolverConfig, String?, (Boolean, String) -> Unit) -> Unit,
    onSave: (AiSolverConfig, String?, Boolean) -> Unit
) {
    val semantic = LocalMjuSemanticColors.current
    var providerId by remember(initial) { mutableStateOf(initial.providerId) }
    var baseUrl by remember(initial) { mutableStateOf(initial.baseUrl) }
    var model by remember(initial) { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var clearKey by remember { mutableStateOf(false) }
    var enableCampusRag by remember(initial) { mutableStateOf(initial.enableCampusRag) }
    var contributeToCampusBank by remember(initial) { mutableStateOf(initial.contributeToCampusBank) }
    var testing by remember { mutableStateOf(false) }
    var testOk by remember { mutableStateOf(false) }
    var testMsg by remember { mutableStateOf("") }

    val hasStoredKey = initial.hasApiKey && !clearKey

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = "AI 错题解答配置",
        subtitle = "OpenAI 兼容直连 · API Key 经系统 Keystore 仅存本机"
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassSectionLabel("厂商快捷预设")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiProviderPresets.all.forEach { preset ->
                        GlassChip(
                            label = preset.name,
                            selected = providerId == preset.id,
                            onClick = {
                                providerId = preset.id
                                if (preset.defaultBaseUrl.isNotBlank()) baseUrl = preset.defaultBaseUrl
                                if (preset.defaultModel.isNotBlank()) model = preset.defaultModel
                                testMsg = ""
                            }
                        )
                    }
                }
                Text(
                    AiProviderPresets.resolve(providerId).hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            GlassTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it; testMsg = "" },
                label = "接口地址 (Base URL)",
                placeholder = "https://api.deepseek.com/v1",
                modifier = Modifier.fillMaxWidth()
            )

            GlassTextField(
                value = model,
                onValueChange = { model = it; testMsg = "" },
                label = "模型名称 (Model)",
                placeholder = "deepseek-chat",
                modifier = Modifier.fillMaxWidth()
            )

            GlassTextField(
                value = apiKey,
                onValueChange = { apiKey = it; clearKey = false; testMsg = "" },
                label = "API Key",
                placeholder = if (hasStoredKey) "已加密保存（留空则沿用原 Key）" else "sk-...",
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    GlassIconButton(
                        onClick = { showKey = !showKey },
                        contentDescription = if (showKey) "隐藏 Key" else "显示 Key"
                    ) {
                        Icon(
                            if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (hasStoredKey && apiKey.isBlank()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassBadge(text = "本机已加密保存 Key", tone = GlassBadgeTone.SUCCESS)
                    GlassTextButton(
                        text = "清除 Key",
                        destructive = true,
                        onClick = { clearKey = true; testMsg = "" }
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassButton(
                    text = if (testing) "测试中…" else "测试连通性",
                    onClick = {
                        if (testing) return@GlassButton
                        testing = true
                        testMsg = ""
                        val draft = AiSolverConfig(
                            providerId = providerId,
                            baseUrl = baseUrl,
                            model = model,
                            hasApiKey = hasStoredKey || apiKey.isNotBlank()
                        )
                        onTest(draft, apiKey.takeIf { it.isNotBlank() }) { ok, msg ->
                            testing = false
                            testOk = ok
                            testMsg = msg
                        }
                    },
                    variant = GlassButtonVariant.TONAL,
                    size = GlassButtonSize.COMPACT,
                    loading = testing,
                    icon = if (testing) null else Icons.Outlined.AutoAwesome
                )
                if (testMsg.isNotBlank()) {
                    Text(
                        testMsg,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (testOk) semantic.success else semantic.danger,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 本校 RAG 共享题库两级瀑布流开关
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                level = GlassSurfaceLevel.SUBTLE,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                "优先查本校共享题库",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "命中已收录原题 0 Token 秒答，免配 Key 也能查",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = enableCampusRag, onCheckedChange = { enableCampusRag = it })
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                "匿名共享新题解析到本校题库",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "仅回流脱敏题干与解析，绝不上传学号、个人作答或 Key",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = contributeToCampusBank, onCheckedChange = { contributeToCampusBank = it })
                    }
                }
            }

            Spacer(Modifier.height(2.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassButton(
                    text = "取消",
                    onClick = onDismiss,
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = "保存配置",
                    enabled = baseUrl.isNotBlank() && model.isNotBlank(),
                    onClick = {
                        val next = AiSolverConfig(
                            providerId = providerId,
                            baseUrl = baseUrl,
                            model = model,
                            hasApiKey = hasStoredKey || apiKey.isNotBlank(),
                            enableCampusRag = enableCampusRag,
                            contributeToCampusBank = contributeToCampusBank,
                            campusRagBaseUrl = initial.campusRagBaseUrl
                        )
                        onSave(next, apiKey.takeIf { it.isNotBlank() }, clearKey)
                    },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1.2f)
                )
            }
        }
    }
}

enum class PdfExportScope(val label: String) {
    CURRENT_FILTER("当前筛选"),
    UNMASTERED_ONLY("仅未掌握"),
    ALL("全部错题")
}

/**
 * 批量导出 PDF 液态玻璃抽屉：选择导出范围、排版模式与包含内容。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfExportDialog(
    filteredQuestions: List<CxQuestion>,
    allQuestions: List<CxQuestion>,
    filterSummary: String,
    exporting: Boolean,
    onDismiss: () -> Unit,
    onSaveToUri: (List<CxQuestion>, WrongBookPdfOptions) -> Unit,
    onSharePdf: (List<CxQuestion>, WrongBookPdfOptions) -> Unit
) {
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    var scope by remember { mutableStateOf(PdfExportScope.CURRENT_FILTER) }
    var mode by remember { mutableStateOf(WrongBookPdfMode.FULL_SOLUTION) }
    var includeMyAnswer by remember { mutableStateOf(true) }
    var includeAiAnswer by remember { mutableStateOf(true) }
    var includeUserNote by remember { mutableStateOf(true) }

    val targetQuestions = remember(scope, filteredQuestions, allQuestions) {
        when (scope) {
            PdfExportScope.CURRENT_FILTER -> filteredQuestions
            PdfExportScope.UNMASTERED_ONLY -> allQuestions.filter { !it.mastered }
            PdfExportScope.ALL -> allQuestions
        }
    }

    fun buildOptions(): WrongBookPdfOptions {
        val sub = when (scope) {
            PdfExportScope.CURRENT_FILTER -> filterSummary.ifBlank { "当前筛选范围" }
            PdfExportScope.UNMASTERED_ONLY -> "仅导出仍需复习的未掌握错题"
            PdfExportScope.ALL -> "全部学习通错题汇总"
        }
        return WrongBookPdfOptions(
            title = "闽江校园通 · 学习通错题本",
            subtitle = sub,
            mode = mode,
            includeMyAnswer = includeMyAnswer,
            includeAiAnswer = includeAiAnswer,
            includeUserNote = includeUserNote
        )
    }

    GlassBottomSheet(
        onDismissRequest = { if (!exporting) onDismiss() },
        title = "批量导出错题 (.pdf)",
        subtitle = "生成标准 A4 矢量中文 PDF · 共 ${targetQuestions.size} 道题",
        showCloseButton = !exporting
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassSectionLabel("导出范围")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val unmasteredCount = allQuestions.count { !it.mastered }
                    GlassChip(
                        label = "${PdfExportScope.CURRENT_FILTER.label} (${filteredQuestions.size})",
                        selected = scope == PdfExportScope.CURRENT_FILTER,
                        onClick = { scope = PdfExportScope.CURRENT_FILTER }
                    )
                    GlassChip(
                        label = "${PdfExportScope.UNMASTERED_ONLY.label} ($unmasteredCount)",
                        selected = scope == PdfExportScope.UNMASTERED_ONLY,
                        onClick = { scope = PdfExportScope.UNMASTERED_ONLY }
                    )
                    GlassChip(
                        label = "${PdfExportScope.ALL.label} (${allQuestions.size})",
                        selected = scope == PdfExportScope.ALL,
                        onClick = { scope = PdfExportScope.ALL }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSectionLabel("排版模式")
                WrongBookPdfMode.entries.forEach { m ->
                    val selected = mode == m
                    GlassCard(
                        level = if (selected) GlassSurfaceLevel.HERO else GlassSurfaceLevel.SUBTLE,
                        shape = MjuRadius.smShape,
                        tint = if (selected) theme.accent else androidx.compose.ui.graphics.Color.Transparent,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        haptic = true,
                        onClick = { mode = m }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                m.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) theme.accent else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                m.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            GlassCard(
                level = GlassSurfaceLevel.SUBTLE,
                shape = MjuRadius.mdShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                PdfOptionSwitchRow("包含我的作答 / 历史误答", includeMyAnswer) { includeMyAnswer = it }
                PdfOptionSwitchRow("包含 AI 参考解答", includeAiAnswer) { includeAiAnswer = it }
                PdfOptionSwitchRow("包含个人笔记", includeUserNote) { includeUserNote = it }
            }

            if (targetQuestions.isEmpty()) {
                GlassBadge(
                    text = "当前所选范围内没有错题，请切换其他范围",
                    tone = GlassBadgeTone.WARNING
                )
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassButton(
                    text = "保存文件",
                    enabled = !exporting && targetQuestions.isNotEmpty(),
                    onClick = { onSaveToUri(targetQuestions, buildOptions()) },
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    icon = Icons.Outlined.FileDownload,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = if (exporting) "生成中…" else "生成并分享",
                    enabled = targetQuestions.isNotEmpty(),
                    loading = exporting,
                    onClick = { onSharePdf(targetQuestions, buildOptions()) },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    icon = if (exporting) null else Icons.Outlined.Share,
                    modifier = Modifier.weight(1.2f)
                )
            }
        }
    }
}

@Composable
private fun PdfOptionSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 单题个人笔记 / 补充标准答案液态玻璃弹窗。 */
@Composable
fun QuestionNoteDialog(
    question: CxQuestion,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var note by remember(question.id, question.userNote) { mutableStateOf(question.userNote) }
    GlassDialog(
        onDismissRequest = onDismiss,
        title = "个人笔记与补充答案",
        subtitle = question.title.lineSequence().firstOrNull().orEmpty().take(50),
        icon = Icons.Outlined.EditNote,
        actions = {
            GlassButton(
                text = "取消",
                onClick = onDismiss,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
            GlassButton(
                text = "保存笔记",
                onClick = { onSave(note) },
                variant = GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        GlassTextField(
            value = note,
            onValueChange = { note = it },
            label = "记录思路、口诀或补充正确结论",
            singleLine = false,
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
