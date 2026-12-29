package com.mju.campus.feature.water

import com.mju.campus.data.AppRepository
import com.mju.campus.data.water.WaterClient
import com.mju.campus.data.water.WaterConfig
import com.mju.campus.data.water.WaterUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WaterFeature(
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val waterConfig: StateFlow<WaterConfig> =
        repo.waterConfig.stateIn(scope, SharingStarted.WhileSubscribed(5_000), WaterConfig())

    val rechargeUrl get() = WaterClient.officialRechargeUrl
    fun newAccount(owner: CoroutineScope) = WaterAccount(port, owner)

    private val port = object : WaterPort {
        override suspend fun history(uid: Int, page: Int, filter: Int?) = withContext(Dispatchers.IO) {
            WaterClient.queryWalletLogs(uid = uid, page = page, pageSize = 15, typeFilter = filter)
        }
        override suspend fun lookup(text: String, progress: (String) -> Unit) = withContext(Dispatchers.IO) {
            WaterClient.search(text, progress)
        }
        override suspend fun refresh(config: WaterConfig) = withContext(Dispatchers.IO) {
            WaterClient.refreshBound(config)
        }
        override suspend fun update(user: WaterUser, edit: WaterEdit) = withContext(Dispatchers.IO) {
            WaterClient.updateProfile(user.id, edit.mobile, edit.schoolId, edit.clazz, edit.sex, edit.identify)
        }
        override fun persist(user: WaterUser?) {
            scope.launch {
                if (user == null) repo.clearBoundWaterAccount() else repo.saveBoundWaterAccount(user)
            }
        }
    }
}
