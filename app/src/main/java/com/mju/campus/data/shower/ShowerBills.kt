package com.mju.campus.data.shower

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * 趣智校园账单分类（消费 / 充值 / 退款 / 月卡 / 洗衣）。
 */
enum class ShowerBillKind(val label: String, val isIncome: Boolean) {
    CONSUME("消费", false),
    RECHARGE("充值", true),
    REFUND("退款", true),
    MONTH_CARD("月卡", false),
    LAUNDRY("洗衣", false)
}

/**
 * 统一规范化后的洗浴系统账单记录。
 * 所有金额均已按接口实际口径转换为 [Money]（`/order/query/account/bill/list` 中交易金额均为「元」字符串，
 * 而 `preDeductMoney` 为「厘」字符串，严禁混用）。
 */
data class ShowerBillRecord(
    val id: String,
    val kind: ShowerBillKind,
    val title: String,
    val subtitle: String,
    val timeText: String,
    val amount: Money,
    val givenAmount: Money = Money.ZERO,
    val preDeduct: Money? = null,
    val orderNo: String? = null,
    val orderId: String? = null,
    val statusText: String? = null,
    val sortTimestamp: Long = 0L
) {
    val signedAmountText: String
        get() = (if (kind.isIncome) "+" else "-") + amount.withSymbol()
}

/**
 * 趣智校园 `/order/query/account/bill/list` 全类型账单解析器（纯函数，便于单元测试）。
 */
object ShowerBillParser {

    fun parseBillList(array: JsonArray): List<ShowerBillRecord> {
        val out = ArrayList<ShowerBillRecord>(array.size)
        val seenKeys = HashSet<String>(array.size)
        for ((index, el) in array.withIndex()) {
            val row = el as? JsonObject ?: continue
            val record = parseRow(row, index) ?: continue
            val dedupKey = "${record.kind.name}|${record.orderNo ?: record.orderId ?: ""}|${record.timeText}|${record.amount.milli}"
            if (seenKeys.add(dedupKey)) {
                out.add(record)
            }
        }
        return out.sortedWith(
            compareByDescending<ShowerBillRecord> { it.sortTimestamp }
                .thenByDescending { it.timeText }
        )
    }

    private fun parseRow(row: JsonObject, index: Int): ShowerBillRecord? {
        val sortTs = row["sortTimestamp"].asLong() ?: 0L
        val recharge = row["rechargeBillDTO"].asObj()
        val refund = row["refundBillDTO"].asObj()
        val monthCard = row["monthCardBillDTO"].asObj()
        val laundry = row["laundryBillDTO"].asObj()
        val consume = row["consumeBillDTO"].asObj()

        return when {
            recharge != null -> parseRecharge(recharge, sortTs, index)
            refund != null -> parseRefund(refund, consume, sortTs, index)
            monthCard != null -> parseMonthCard(monthCard, sortTs, index)
            laundry != null -> parseLaundry(laundry, sortTs, index)
            consume != null -> parseConsume(consume, sortTs, index)
            else -> null
        }
    }

    private fun parseRecharge(obj: JsonObject, sortTs: Long, index: Int): ShowerBillRecord {
        val orderId = obj["orderId"].asStr()
        val orderNo = obj["orderNo"].asStr()
        val amount = parseYuanMoney(obj["rechargeMoney"], obj["dealMoney"], obj["money"], obj["amount"])
        val given = parseYuanMoney(obj["givenMoney"], obj["rechargeGivenMoney"])
        val time = firstNonBlank(obj["createTime"].asStr(), obj["dealDate"].asStr(), obj["rechargeDate"].asStr())
        val payLabel = when (obj["payType"].asInt()) {
            1 -> "微信充值"
            2 -> "支付宝充值"
            3 -> "一卡通充值"
            4 -> "银行卡充值"
            5 -> "余额充值"
            else -> "账户充值"
        }
        val desc = firstNonBlank(obj["description"].asStr(), obj["remark"].asStr())
        val title = if (desc.isNotBlank() && desc != payLabel) desc else payLabel
        val subParts = buildList {
            if (payLabel != title) add(payLabel)
            if (given.isPositive()) add("含赠送 ${given.withSymbol()}")
            if (!orderNo.isNullOrBlank()) add("单号 ${orderNo.takeLast(8)}")
            else if (!orderId.isNullOrBlank()) add("账单 #$orderId")
        }
        return ShowerBillRecord(
            id = "recharge_${orderId ?: orderNo ?: index}_${sortTs}",
            kind = ShowerBillKind.RECHARGE,
            title = title,
            subtitle = subParts.joinToString(" · "),
            timeText = time,
            amount = amount,
            givenAmount = given,
            orderNo = orderNo,
            orderId = orderId,
            statusText = obj["statusDesc"].asStr() ?: "已到账",
            sortTimestamp = sortTs
        )
    }

    private fun parseRefund(
        obj: JsonObject,
        consume: JsonObject?,
        sortTs: Long,
        index: Int
    ): ShowerBillRecord {
        val orderId = obj["orderId"].asStr() ?: consume?.get("orderId").asStr()
        val orderNo = obj["orderNo"].asStr() ?: consume?.get("orderNo").asStr()
        val amount = parseYuanMoney(
            obj["refundMoney"],
            obj["refundAmount"],
            obj["money"],
            obj["dealMoney"],
            consume?.get("consumeMoney")
        )
        val time = firstNonBlank(
            obj["refundTime"].asStr(),
            obj["createTime"].asStr(),
            obj["dealDate"].asStr(),
            consume?.get("consumeDate").asStr()
        )
        val rawTitle = firstNonBlank(
            obj["description"].asStr(),
            obj["refundReason"].asStr(),
            consume?.get("deviceDescription").asStr(),
            consume?.get("description").asStr()
        )
        val title = if (rawTitle.isNotBlank()) "退款 · ${formatShowerDeviceName(rawTitle)}" else "账户退款"
        val status = firstNonBlank(obj["refundStateDesc"].asStr(), obj["statusDesc"].asStr(), "已退款")
        val subParts = buildList {
            add(status)
            if (!orderNo.isNullOrBlank()) add("单号 ${orderNo.takeLast(8)}")
            else if (!orderId.isNullOrBlank()) add("账单 #$orderId")
        }
        return ShowerBillRecord(
            id = "refund_${orderId ?: orderNo ?: index}_${sortTs}",
            kind = ShowerBillKind.REFUND,
            title = title,
            subtitle = subParts.joinToString(" · "),
            timeText = time,
            amount = amount,
            orderNo = orderNo,
            orderId = orderId,
            statusText = status,
            sortTimestamp = sortTs
        )
    }

    private fun parseMonthCard(obj: JsonObject, sortTs: Long, index: Int): ShowerBillRecord {
        val orderId = obj["orderId"].asStr()
        val orderNo = obj["orderNo"].asStr()
        val amount = parseYuanMoney(
            obj["payMoney"],
            obj["cardMoney"],
            obj["consumeMoney"],
            obj["dealMoney"],
            obj["money"]
        )
        val time = firstNonBlank(
            obj["createTime"].asStr(),
            obj["buyTime"].asStr(),
            obj["dealDate"].asStr()
        )
        val title = firstNonBlank(
            obj["cardName"].asStr(),
            obj["monthCardName"].asStr(),
            obj["description"].asStr(),
            "月卡套餐"
        )
        return ShowerBillRecord(
            id = "card_${orderId ?: orderNo ?: index}_${sortTs}",
            kind = ShowerBillKind.MONTH_CARD,
            title = title,
            subtitle = firstNonBlank(obj["remark"].asStr(), "套餐购买"),
            timeText = time,
            amount = amount,
            orderNo = orderNo,
            orderId = orderId,
            statusText = obj["statusDesc"].asStr(),
            sortTimestamp = sortTs
        )
    }

    private fun parseLaundry(obj: JsonObject, sortTs: Long, index: Int): ShowerBillRecord {
        val orderId = obj["orderId"].asStr()
        val orderNo = obj["orderNo"].asStr()
        val amount = parseYuanMoney(
            obj["consumeMoney"],
            obj["payMoney"],
            obj["dealMoney"],
            obj["money"]
        )
        val time = firstNonBlank(
            obj["consumeDate"].asStr(),
            obj["createTime"].asStr(),
            obj["dealDate"].asStr()
        )
        val rawTitle = firstNonBlank(
            obj["deviceDescription"].asStr(),
            obj["description"].asStr(),
            "校园洗衣"
        )
        return ShowerBillRecord(
            id = "laundry_${orderId ?: orderNo ?: index}_${sortTs}",
            kind = ShowerBillKind.LAUNDRY,
            title = formatShowerDeviceName(rawTitle),
            subtitle = firstNonBlank(obj["consumeType"].asStr(), "洗衣消费"),
            timeText = time,
            amount = amount,
            orderNo = orderNo,
            orderId = orderId,
            statusText = obj["statusDesc"].asStr(),
            sortTimestamp = sortTs
        )
    }

    private fun parseConsume(obj: JsonObject, sortTs: Long, index: Int): ShowerBillRecord {
        val orderId = obj["orderId"].asStr()
        val orderNo = obj["orderNo"].asStr()
        val amount = parseYuanMoney(
            obj["consumeMoney"],
            obj["dealMoney"],
            obj["consumeMoneyReal"]
        )
        val preDeductLi = obj["preDeductMoney"].asStr()?.trim()?.toLongOrNull()
        val preDeduct = preDeductLi?.takeIf { it > 0L }?.let { Money.fromLi(it) }
        val time = firstNonBlank(obj["consumeDate"].asStr(), obj["dealDate"].asStr())
        val uploadDate = obj["uploadDate"].asStr().orEmpty()
        val rawTitle = firstNonBlank(
            obj["deviceDescription"].asStr(),
            obj["description"].asStr(),
            obj["deviceTypeName"].asStr(),
            "淋浴用水"
        )
        val consumeType = obj["consumeType"].asStr().orEmpty()
        val pendingSettlement = uploadDate.isBlank() && !amount.isPositive()
        val statusText = when {
            pendingSettlement -> "待结算"
            obj["tradeSettlement"].asInt() == 0 && uploadDate.isBlank() -> "处理中"
            else -> "已结算"
        }
        val subParts = buildList {
            if (consumeType.isNotBlank() && consumeType != rawTitle) add(consumeType)
            if (pendingSettlement) add("待服务端出账")
            else if (preDeduct != null) add("预扣 ${preDeduct.withSymbol()}")
            if (!orderNo.isNullOrBlank()) add("单号 ${orderNo.takeLast(8)}")
            else if (!orderId.isNullOrBlank()) add("账单 #$orderId")
        }
        return ShowerBillRecord(
            id = "consume_${orderId ?: orderNo ?: index}_${sortTs}",
            kind = ShowerBillKind.CONSUME,
            title = formatShowerDeviceName(rawTitle),
            subtitle = subParts.joinToString(" · "),
            timeText = time,
            amount = amount,
            preDeduct = preDeduct,
            orderNo = orderNo,
            orderId = orderId,
            statusText = statusText,
            sortTimestamp = sortTs
        )
    }

    private fun parseYuanMoney(vararg candidates: JsonElement?): Money {
        for (el in candidates) {
            val raw = el.asStr()?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val parsed = Money.fromYuan(raw)
            if (parsed != null) return parsed
        }
        return Money.ZERO
    }

    private fun firstNonBlank(vararg values: String?): String {
        for (v in values) {
            val clean = v?.trim()
            if (!clean.isNullOrEmpty()) return clean
        }
        return ""
    }

    private fun JsonElement?.asObj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.asStr(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.asInt(): Int? = (this as? JsonPrimitive)?.intOrNull
    private fun JsonElement?.asLong(): Long? = (this as? JsonPrimitive)?.longOrNull
}
