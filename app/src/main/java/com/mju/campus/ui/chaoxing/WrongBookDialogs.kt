package com.mju.campus.ui.chaoxing

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mju.campus.data.CxQuestion
import com.mju.campus.data.ai.AiProviderPresets
import com.mju.campus.data.ai.AiSolverConfig
import com.mju.campus.data.chaoxing.WrongBookPdfMode
import com.mju.campus.data.chaoxing.WrongBookPdfOptions
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors

/**
 * AI 解答配置弹窗：支持 OpenAI 兼容端点快捷预设 + 自定义 BaseURL / Model / API Key（Keystore 加密存储）。
 */
@Composable
fun AiConfigDialog(
    initial: AiSolverConfig,
    onDismiss: () -> Unit,
    onTest: (AiSolverConfig, String?, (Boolean, String) -> Unit) -> Unit,
    onSave: (AiSolverConfig, String?, Boolean) -> Unit
) {
    var providerId by remember(initial) { mutableStateOf(initial.providerId) }
    var baseUrl by remember(initial) { mutableStateOf(initial.baseUrl) }
    var model by remember(initial) { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var clearKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testOk by remember { mutableStateOf(false) }
    var testMsg by remember { mutableStateOf("") }

    val hasStoredKey = initial.hasApiKey && !clearKey

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "AI 错题解答配置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "使用 OpenAI 兼容协议直连你配置的大模型，API Key 经系统 Keystore 加密仅存本机，绝不上传或进云备份。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 厂商快捷预设
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; testMsg = "" },
                    label = { Text("接口地址 (Base URL)") },
                    placeholder = { Text("https://api.deepseek.com/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; testMsg = "" },
                    label = { Text("模型名称 (Model)") },
                    placeholder = { Text("deepseek-chat") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; clearKey = false; testMsg = "" },
                    label = { Text("API Key") },
                    placeholder = {
                        Text(if (hasStoredKey) "已加密保存（留空则沿用原 Key）" else "sk-...")
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showKey) "隐藏" else "显示"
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
                        Text(
                            "本机已加密保存 API Key",
                            style = MaterialTheme.typography.labelSmall,
                            color = LiquidColors.Mint
                        )
                        Text(
                            "清除 Key",
                            style = MaterialTheme.typography.labelSmall,
                            color = LiquidColors.Red,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { clearKey = true; testMsg = "" }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                // 连通性测试行
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassChip(
                        label = if (testing) "测试中..." else "测试连通",
                        selected = false,
                        onClick = {
                            if (testing) return@GlassChip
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
                        }
                    )
                    if (testing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
                if (testMsg.isNotBlank()) {
                    Text(
                        testMsg,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (testOk) LiquidColors.Mint else LiquidColors.Red
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = baseUrl.isNotBlank() && model.isNotBlank(),
                onClick = {
                    val next = AiSolverConfig(
                        providerId = providerId,
                        baseUrl = baseUrl,
                        model = model,
                        hasApiKey = hasStoredKey || apiKey.isNotBlank()
                    )
                    onSave(next, apiKey.takeIf { it.isNotBlank() }, clearKey)
                }
            ) { Text("保存配置") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

enum class PdfExportScope(val label: String) {
    CURRENT_FILTER("当前筛选"),
    UNMASTERED_ONLY("仅未掌握"),
    ALL("全部错题")
}

/**
 * 批量导出 PDF 弹窗：选择导出范围、排版模式与包含内容，支持「保存文件」或「生成并分享」。
 */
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

    AlertDialog(
        onDismissRequest = { if (!exporting) onDismiss() },
        title = {
            Text(
                "批量导出错题 (.pdf)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 导出范围
                Text("导出范围", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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

                // 排版样式
                Text("排版模式", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WrongBookPdfMode.entries.forEach { m ->
                        val selected = mode == m
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                )
                                .clickable { mode = m }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Column {
                                Text(
                                    m.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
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

                // 附加内容开关
                PdfOptionSwitchRow("包含我的作答 / 历史误答", includeMyAnswer) { includeMyAnswer = it }
                PdfOptionSwitchRow("包含 AI 参考解答", includeAiAnswer) { includeAiAnswer = it }
                PdfOptionSwitchRow("包含个人笔记", includeUserNote) { includeUserNote = it }

                if (targetQuestions.isEmpty()) {
                    Text(
                        "当前所选范围内没有错题，请切换其他范围。",
                        style = MaterialTheme.typography.labelSmall,
                        color = LiquidColors.Orange
                    )
                } else {
                    Text(
                        "将生成标准 A4 矢量中文 PDF，共 ${targetQuestions.size} 道题。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = !exporting && targetQuestions.isNotEmpty(),
                    onClick = { onSaveToUri(targetQuestions, buildOptions()) }
                ) { Text("保存文件") }
                TextButton(
                    enabled = !exporting && targetQuestions.isNotEmpty(),
                    onClick = { onSharePdf(targetQuestions, buildOptions()) }
                ) { Text(if (exporting) "生成中..." else "生成并分享") }
            }
        },
        dismissButton = {
            TextButton(enabled = !exporting, onClick = onDismiss) { Text("取消") }
        }
    )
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
        Text(label, style = MaterialTheme.typography.bodySmall)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 单题个人笔记 / 补充标准答案编辑弹窗。 */
@Composable
fun QuestionNoteDialog(
    question: CxQuestion,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var note by remember(question.id, question.userNote) { mutableStateOf(question.userNote) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "个人笔记与补充答案",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    question.title.lineSequence().firstOrNull().orEmpty().take(50),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("记录思路、口诀或补充正确结论") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(note) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
