package com.mju.campus.data.leshuang

/** 所有写操作仅允许走个人账号，查空闲的配置不能发起订单。 */
internal interface LeshuangOrderPort {
    suspend fun account(): LeshuangConfig
    suspend fun latest(sn: Int): LeshuangMachine
    suspend fun currentBalance(): Double
    suspend fun create(machine: LeshuangMachine, tier: LeshuangPriceTier): String
    suspend fun start(orderId: String)
    suspend fun stop(orderId: String)
    suspend fun replaceOrder(expected: LeshuangActiveOrder?, new: LeshuangActiveOrder?)
}
