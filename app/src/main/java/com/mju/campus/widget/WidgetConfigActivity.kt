package com.mju.campus.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.mju.campus.data.AppRepository
import com.mju.campus.data.WidgetStyleStore
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.MjuCampusTheme
import com.mju.campus.ui.widget.WidgetStudioEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 桌面长按小组件 ->「设置/配置」进入的单组件独立装扮页。
 *
 * 配合 `widgetFeatures="reconfigurable|configuration_optional"`：
 * - 初次拖放到桌面时不会弹窗打断用户；
 * - 想给某一个特定小组件单独换玻璃颜色/透明度/相册底图时，长按它即可直接改！
 */
class WidgetConfigActivity : ComponentActivity() {

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        val resultIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        setResult(Activity.RESULT_CANCELED, resultIntent)

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val repo = AppRepository.get(this)
        val kind = NextClassWidget.kindOf(this, appWidgetId)

        setContent {
            MjuCampusTheme {
                LiquidBackground(Modifier.fillMaxSize()) {
                    val store by repo.widgetStyleStore.collectAsState(initial = WidgetStyleStore())
                    val initialStyle = remember(store, appWidgetId) { store.resolve(appWidgetId) }
                    val scope = rememberCoroutineScope()

                    WidgetStudioEditor(
                        title = "装扮「${kind.displayName}」",
                        subtitle = "${kind.sizeLabel} · 仅修改当前桌面组件",
                        initialStyle = initialStyle,
                        styleKey = appWidgetId,
                        previewKind = kind,
                        onPreviewKindChange = {},
                        allowKindSwitch = false,
                        isSingleWidgetMode = true,
                        hasOverrideForSingle = store.hasOverride(appWidgetId),
                        selectedWidgetId = appWidgetId,
                        onBack = { finish() },
                        onSavePrimary = { draft ->
                            scope.launch {
                                repo.saveWidgetOverride(appWidgetId, draft)
                                withContext(Dispatchers.IO) {
                                    NextClassWidget.refreshSingle(applicationContext, appWidgetId)
                                }
                                setResult(Activity.RESULT_OK, resultIntent)
                                Toast.makeText(this@WidgetConfigActivity, "小组件样式已生效", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                        },
                        onSecondaryAction = {
                            scope.launch {
                                repo.clearWidgetOverride(appWidgetId)
                                withContext(Dispatchers.IO) {
                                    NextClassWidget.refreshSingle(applicationContext, appWidgetId)
                                }
                                setResult(Activity.RESULT_OK, resultIntent)
                                Toast.makeText(this@WidgetConfigActivity, "已恢复跟随全局样式", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                        }
                    )
                }
            }
        }
    }
}
