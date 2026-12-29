package com.mju.campus.feature.shower

import android.app.Application
import com.mju.campus.data.AppRepository
import com.mju.campus.data.shower.ShowerConfig
import com.mju.campus.data.shower.ShowerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class ShowerFeature(
    private val app: Application,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val showerConfig: StateFlow<ShowerConfig> =
        repo.showerConfig.stateIn(scope, SharingStarted.WhileSubscribed(5_000), ShowerConfig())

    private val engine = lazy {
        ShowerController(app, repo, scope)
    }

    val showerController: ShowerController by engine

    fun release() {
        if (engine.isInitialized()) engine.value.release()
    }
}
