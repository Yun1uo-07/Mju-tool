package com.mju.campus.data.shower

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 金额强类型：内部统一以「厘」（1 元 = 1000 厘）整数存储，对外格式化为元。
 *
 * 趣智校园服务端不同接口同名字段 `consumeMoney` 单位相差 1000 倍：
 * - `/order/consumeOrder/result/query`：`consumeMoney` 为整数**厘**（如 936 = ¥0.936）
 * - `/order/query/account/bill/list`：`consumeMoney` 为字符串**元**（如 "0.936"）
 *
 * 所有转换点必须显式调用 [fromLi] 或 [fromYuan]，杜绝静默错 1000 倍。
 */
@JvmInline
value class Money private constructor(val milli: Long) : Comparable<Money> {

    val yuan: BigDecimal
        get() = BigDecimal.valueOf(milli).movePointLeft(3)

    /** 0.936 -> "0.936"，5.800 -> "5.80"，5.000 -> "5.00" */
    fun format(): String {
        val s = yuan.setScale(3, RoundingMode.DOWN).toPlainString()
        return if (s.endsWith("0")) s.dropLast(1) else s
    }

    fun withSymbol(): String = "¥" + format()

    fun plus(other: Money): Money = Money(milli + other.milli)
    fun minus(other: Money): Money = Money(milli - other.milli)
    fun isZero(): Boolean = milli == 0L
    fun isPositive(): Boolean = milli > 0L

    override fun compareTo(other: Money): Int = milli.compareTo(other.milli)
    override fun toString(): String = format()

    companion object {
        val ZERO = Money(0L)

        fun fromLi(v: Long): Money = Money(v)
        fun fromLi(v: Int): Money = Money(v.toLong())

        fun fromYuan(v: String): Money? =
            v.trim().toBigDecimalOrNull()?.let {
                Money(it.movePointRight(3).setScale(0, RoundingMode.HALF_UP).toLong())
            }

        fun fromYuan(v: Double): Money =
            if (!v.isFinite()) ZERO
            else Money(BigDecimal.valueOf(v).movePointRight(3).setScale(0, RoundingMode.HALF_UP).toLong())

        fun fromYuan(v: BigDecimal): Money =
            Money(v.movePointRight(3).setScale(0, RoundingMode.HALF_UP).toLong())
    }
}
