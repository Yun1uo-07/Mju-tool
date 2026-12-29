package com.mju.campus.feature.washer

import com.mju.campus.data.washer.WasherBleController
import com.mju.campus.data.washer.WasherConfig
import com.mju.campus.data.washer.WasherDevice
import com.mju.campus.data.washer.WasherHttpClient
import com.mju.campus.data.washer.WasherTcpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Account credentials stay in the adapter, never in the view state. */
internal class WasherRemote(
    private val phone: String,
    private val token: String
) : WasherQueries {
    override fun status(name: String) = WasherTcpClient.queryDeviceStatus(token, name)
    override fun detail(name: String) = WasherHttpClient.getDevice(phone, token, name)
    override fun devices() = WasherTcpClient.fetchDevices(token)
    override fun balance(area: String, device: WasherDevice?) = WasherHttpClient.getUserInfo(phone, token, area, device)
    override fun prices(name: String) = WasherHttpClient.getStrategy(phone, token, name)
    override fun records() = WasherHttpClient.getHistory(phone, token, page = 1, size = 15)

    suspend fun read(config: WasherConfig, name: String?) = withContext(Dispatchers.IO) {
        snapshot(config, name)
    }

    suspend fun online(device: WasherDevice, confirmation: StartConfirmation) = withContext(Dispatchers.IO) {
        dispatchOnline(
            catOne = device.isCatOne,
            tcp = {
                WasherTcpClient.sendOnlineControl(token, device, confirmation.mode, confirmation.level)
                val method = if (device.remainDays > 0) "包月卡" else "余额/次卡"
                "联网启动指令已下发（$method），请留意洗衣机响应"
            },
            http = {
                WasherHttpClient.controlOnline(phone, token, device.name, confirmation.mode, confirmation.level)
            }
        )
    }

    fun startNearby(link: WasherBleController, confirmation: StartConfirmation) {
        link.connectAndStartWithCloudAuth(
            WasherBleController.CloudStartRequest(
                phone = phone, token = token, deviceName = confirmation.deviceName,
                washingMode = confirmation.mode, waterLevel = confirmation.level
            )
        )
    }
}
