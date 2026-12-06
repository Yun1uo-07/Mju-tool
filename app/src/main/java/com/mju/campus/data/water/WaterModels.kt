package com.mju.campus.data.water

/**
 * 亚都直饮水个人账号详情。
 *
 * - [source] = [WaterSource.WASHER] 时，[id] 为水卡/洗浴档案编号，[uid] 为关联的直饮水用户 ID；
 * - [source] = [WaterSource.MEMBERS] 时，[id] 与 [uid] 均为直饮水用户 ID（无独立档案记录）。
 */
data class WaterUser(
    val id: Int,
    val uid: Int? = null,
    val name: String? = null,
    val mobile: String? = null,
    /** 1=男，2=女 */
    val sex: Int? = null,
    /** 1=学生，2=老师，3=工作人员 */
    val identify: Int? = null,
    val schoolId: Int? = null,
    val school: String? = null,
    val clazz: String? = null,
    val balance: Double? = null,
    val money: Double? = null,
    val give: Double? = null,
    /** 0=未绑卡，1=云卡，2=脱机水卡 */
    val cardType: Int? = null,
    val cardId: String? = null,
    val klCard: String? = null,
    val klCardStatus: String? = null,
    val klBigWallet: Double? = null,
    val klNotGet: Double? = null,
    /** 数据来源：水卡档案或纯直饮水用户 ID。 */
    val source: WaterSource = WaterSource.WASHER,
    /** 余额取数口径。 */
    val balanceSource: WaterBalanceSource = WaterBalanceSource.WALLET,
    /** 1=新版钱包，其他=旧版钱包。 */
    val isNew: Int? = null,
    /** 检索或刷新过程的补充提示。 */
    val note: String? = null
) {
    /** 流水查询使用的直饮水用户 ID。 */
    val lookupUid: Int get() = uid?.takeIf { it > 0 } ?: if (source == WaterSource.MEMBERS) id else 0

    val displayName: String
        get() = name?.takeIf { it.isNotBlank() }
            ?: if (lookupUid > 0) "直饮水用户 #$lookupUid" else "未命名用户"

    val displayMobile: String get() = mobile?.takeIf { it.isNotBlank() } ?: "未绑定手机号"
    val displaySchool: String get() = school?.takeIf { it.isNotBlank() } ?: "未设置学校"

    val sexLabel: String
        get() = when (sex) {
            1 -> "男"
            2 -> "女"
            else -> "未设置"
        }

    val identifyLabel: String
        get() = when (identify) {
            1 -> "学生"
            2 -> "老师"
            3 -> "工作人员"
            else -> "未设置"
        }

    val cardTypeLabel: String
        get() = when (cardType) {
            1 -> "辛纳云卡"
            2 -> "凯路脱机水卡"
            else -> "未绑实体卡"
        }

    val sourceLabel: String
        get() = when (source) {
            WaterSource.WASHER -> if (isNew == 1) "水卡档案 · 新版钱包" else "水卡档案 · 旧版钱包"
            WaterSource.MEMBERS -> "直饮水用户 ID"
        }

    val balanceNote: String
        get() = when (balanceSource) {
            WaterBalanceSource.WALLET -> "实时余额（本金 + 赠送）"
            WaterBalanceSource.LOG_SNAPSHOT -> "最近一笔账单余额快照"
            WaterBalanceSource.LEGACY_WALLET -> "旧版钱包余额"
            WaterBalanceSource.UNKNOWN -> "暂无可用余额记录"
        }

    /** 仅已建档水卡账号支持在线更新资料。 */
    val editable: Boolean get() = source == WaterSource.WASHER

    /** 待补齐的资料字段列表。 */
    val missingFields: List<String>
        get() = buildList {
            if (mobile.isNullOrBlank()) add("mobile")
            if (schoolId == null && school.isNullOrBlank()) add("school")
            if (clazz.isNullOrBlank()) add("class")
            if (sex == null || sex == 0) add("sex")
            if (identify == null || identify == 0) add("identify")
        }
}

/** 账号来源类型。 */
enum class WaterSource {
    /** 水卡/洗浴档案账号。 */
    WASHER,

    /** 仅通过直饮水用户 ID 识别的账号。 */
    MEMBERS
}

/** 余额来源口径。 */
enum class WaterBalanceSource {
    /** 新版钱包实时余额（本金 + 赠送）。 */
    WALLET,

    /** 最近一笔账单流水的余额快照。 */
    LOG_SNAPSHOT,

    /** 旧版钱包余额。 */
    LEGACY_WALLET,

    /** 无余额记录。 */
    UNKNOWN
}

/** 钱包流水记录。 */
data class WaterWalletLog(
    val id: Int,
    val typeTitle: String,
    val sign: String,
    val money: Double,
    val balance: Double?,
    val orderSn: String,
    val addTime: String,
    val remark: String? = null
) {
    val isIncome: Boolean get() = sign == "+"

    val category: WaterLogCategory
        get() = when {
            typeTitle.contains("转账") -> WaterLogCategory.TRANSFER
            typeTitle.contains("退款") -> WaterLogCategory.REFUND
            typeTitle.contains("绑卡") -> WaterLogCategory.BIND
            typeTitle.contains("洗浴") -> WaterLogCategory.BATH
            typeTitle.contains("洗衣") -> WaterLogCategory.LAUNDRY
            typeTitle.contains("充值") -> WaterLogCategory.RECHARGE
            typeTitle.contains("消费") || typeTitle.contains("用水") -> WaterLogCategory.CONSUME
            else -> WaterLogCategory.OTHER
        }
}

enum class WaterLogCategory {
    RECHARGE, CONSUME, REFUND, BIND, BATH, LAUNDRY, TRANSFER, OTHER
}

/** 分页流水返回。 */
data class WaterWalletLogPage(
    val logs: List<WaterWalletLog>,
    val page: Int,
    val total: Int,
    val totalPage: Int
)

/** 检索结果：候选账号列表与提示说明。 */
data class WaterSearchOutcome(
    val users: List<WaterUser>,
    val query: String,
    val kind: WaterQueryKind,
    val diagnostics: List<String> = emptyList(),
    val usedMembersFallback: Boolean = false
) {
    val isEmpty: Boolean get() = users.isEmpty()
}

enum class WaterQueryKind { PHONE, ID, NAME }

/** 本地持久化绑定的个人直饮水账号配置（打开页面自动刷新并在「我的」页展示余额）。 */
data class WaterConfig(
    val userId: Int = 0,
    val uid: Int = 0,
    val name: String = "",
    val mobile: String = "",
    val school: String = "",
    val lastBalance: Double? = null,
    val lastCheck: Long = 0L,
    /** 是否以纯直饮水用户 ID 方式绑定（无独立水卡档案）。 */
    val membersOnly: Boolean = false
) {
    val isBound: Boolean get() = userId > 0 || uid > 0
    val displayUid: Int get() = uid.takeIf { it > 0 } ?: userId
    val displayTitle: String
        get() = when {
            name.isNotBlank() -> name
            mobile.isNotBlank() -> mobile
            displayUid > 0 -> "UID $displayUid"
            else -> "未绑定账号"
        }
}
