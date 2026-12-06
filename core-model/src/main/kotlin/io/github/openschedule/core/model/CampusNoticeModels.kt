package io.github.openschedule.core.model

import kotlinx.serialization.Serializable

/** 校园待办 / 通知分类 */
@Serializable
enum class CampusItemCategory(val label: String) {
    /** 作业、实验报告、测验与考试待办 */
    TODO("待办"),
    /** 调课、补课、停课、更换教室等课表异动 */
    SCHEDULE_CHANGE("课表异动"),
    /** 课程通知原文与备忘归档 */
    NOTICE("通知原文")
}

/** 校园待办 / 课表异动 / 通知条目（纯本地持久化） */
@Serializable
data class CampusItem(
    val id: Long = 0L,
    val category: CampusItemCategory = CampusItemCategory.TODO,
    /** 关联课程名（可为空，优先与当前课表课程同名以便自动继承颜色圆点） */
    val courseName: String = "",
    /** 课程色点颜色（HEX，如 #FFCC99） */
    val colorHex: String = "#FFCC99",
    /** 待办/异动/通知标题（如「第三章作业」「实验报告3」） */
    val title: String,
    /** 详细说明或教室/时间变更要点 */
    val content: String = "",
    /** 截止时间戳（毫秒，EpochMillis），为空表示无明确截止时间 */
    val dueAtMillis: Long? = null,
    /** 截止前提前提醒分钟数（<= 0 表示不开启截止提醒，常见 30 / 60 / 180 / 1440） */
    val remindBeforeMinutes: Int = 60,
    val isCompleted: Boolean = false,
    val completedAtMillis: Long? = null,
    /** 粘贴提取时的原始通知全文，方便随时回溯 */
    val sourceText: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)
