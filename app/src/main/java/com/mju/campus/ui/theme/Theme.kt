package com.mju.campus.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.mju.campus.appearanceFlow
import com.mju.design.theme.AppAppearanceConfig
import com.mju.design.theme.LiquidDesignTheme

/**
 * `:app` 壳层主题入口：从本地仓库读取用户外观偏好并喂给 `:core:design` 的无状态 [LiquidDesignTheme]。
 */
@Composable
fun MjuCampusTheme(
    darkTheme: Boolean? = null,
    appearanceOverride: AppAppearanceConfig? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val appearance = if (appearanceOverride == null) {
        val flow = remember(context.applicationContext) { appearanceFlow(context) }
        val state by flow.collectAsState(initial = AppAppearanceConfig())
        state
    } else {
        appearanceOverride
    }

    LiquidDesignTheme(
        appearance = appearance,
        darkTheme = darkTheme,
        content = content
    )
}
