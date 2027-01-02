package com.mju.sdk.chaoxing

import kotlinx.serialization.Serializable
import java.util.UUID

/** 学习通一条签到任务。 */
@Serializable
data class SignTask(
    val id: String = "",
    val activeId: String = "",
    val courseId: String = "",
    val classId: String = "",
    val courseName: String = "",
    val title: String = "",
    val teacher: String = "",
    /** 0=未签到 1=已签到 2=已过期 */
    val state: Int = 0,
    /** 签到方式：normal=普通 / location=定位 / gesture=手势 / code=签到码 / qr=扫码 / photo=拍照 */
    val signType: String = "normal",
    val signTypeLabel: String = "普通签到",
    val startTime: String = "",
    val endTime: String = "",
    /** 该签到活动的精确详情地址。 */
    val url: String = "",
    /** 服务端下发的 enc，定位 / 扫码签到时必须原样带回。 */
    val enc: String = "",
    /** 原始 activeType，出问题时用来对协议。 */
    val activeType: String = "",
    val raw: String = ""
) {
    val stateLabel: String
        get() = when (state) {
            1 -> "已签到"
            2 -> "已过期"
            else -> "待签到"
        }

    /** 能否纯接口直签（普通 / 签到码 / 定位）。 */
    val canDirectSign: Boolean get() = signType == "normal" || signType == "code" || signType == "location"
}

/** 学习通课程（`backclazzdata` 解析结果），是作业/错题链路的入口。 */
@Serializable
data class CxCourse(
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val name: String = "",
    val teacher: String = "",
    val image: String = ""
) {
    /** 课程上下文唯一键，用于缓存与筛选。 */
    val key: String get() = "$courseId|$classId|$cpi"
}

/** 一门课的上下文令牌（`stucoursemiddle` 隐藏表单里提取）。 */
@Serializable
data class CxCourseToken(
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val userId: String = "",
    val openc: String = "",
    val enc: String = "",
    val enc2: String = "",
    val workEnc: String = "",
    val examEnc: String = "",
    val t: String = ""
)

/** 课程作业。 */
@Serializable
data class CxWork(
    val id: String = "",
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val courseName: String = "",
    val title: String = "",
    /** 0=未完成 1=已完成 2=待批阅 3=已过期/未知 */
    val state: Int = 0,
    val statusText: String = "",
    val deadline: String = "",
    val url: String = ""
) {
    val done: Boolean get() = state == 1 || state == 2
    val stateLabel: String
        get() = statusText.ifBlank {
            when (state) {
                1 -> "已完成"
                2 -> "待批阅"
                3 -> "已过期"
                else -> "未完成"
            }
        }
}

/** 课程考试。 */
@Serializable
data class CxExam(
    val id: String = "",
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val courseName: String = "",
    val title: String = "",
    /** 0=未开始/进行中 1=已完成 2=待批阅 3=已结束 */
    val state: Int = 0,
    val statusText: String = "",
    val timeText: String = "",
    /** 考试得分。 */
    val score: String = "",
    val url: String = ""
) {
    val done: Boolean get() = state == 1 || state == 2
    val ended: Boolean get() = state == 3
    val stateLabel: String
        get() = statusText.ifBlank {
            when (state) {
                1 -> "已完成"
                2 -> "待批阅"
                3 -> "已结束"
                else -> "未开始"
            }
        }
}

/** 错题 / 答卷复盘里的一道题。 */
@Serializable
data class CxQuestion(
    val id: String = "",
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val courseName: String = "",
    val num: Int = 0,
    val score: String = "",
    val typeLabel: String = "",
    val title: String = "",
    val options: List<String> = emptyList(),
    val myAnswer: String = "",
    val rightAnswer: String = "",
    val analysis: String = "",
    /** wrong=官方错题集 / paper=已批答卷 */
    val source: String = "wrong",
    val sourceTitle: String = "",
    /** work / exam / "" */
    val sourceKind: String = "",
    val sourceTime: String = "",
    /** 对错：null=未知 true=对 false=错 */
    val correct: Boolean? = null,
    val earnedScore: String = "",
    val partialCorrect: Boolean = false,
    val aiAnswer: String = "",
    val aiModel: String = "",
    val userNote: String = "",
    val mastered: Boolean = false
) {
    val hasStandardAnswer: Boolean
        get() = rightAnswer.isNotBlank()

    val isWrongOrDeducted: Boolean
        get() = source == "wrong" || correct == false || partialCorrect

    val sourceLabel: String
        get() = when {
            sourceTitle.isNotBlank() && sourceKind == "exam" -> "考试 · $sourceTitle"
            sourceTitle.isNotBlank() && sourceKind == "work" -> "作业 · $sourceTitle"
            sourceTitle.isNotBlank() -> sourceTitle
            source == "paper" -> "已批答卷"
            else -> "官方错题集"
        }
}

/** 学习通一条通知（作业/考试/签到/公告）。 */
@Serializable
data class ChaoxingNotice(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val kind: String = "notice",     // work / exam / sign / notice
    val kindLabel: String = "通知",   // 作业 / 考试 / 签到 / 通知
    val sender: String = "",
    val time: String = "",
    val url: String = "",
    val read: Boolean = false,
    val done: Boolean = false
) {
    val pending: Boolean get() = !read && !done
}
