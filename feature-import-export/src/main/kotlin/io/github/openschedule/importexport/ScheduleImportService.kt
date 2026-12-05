package io.github.openschedule.importexport

import io.github.openschedule.core.model.IssueSeverity
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.ScheduleValidator
import io.github.openschedule.core.model.TimeSlot
import io.github.openschedule.core.model.ValidationIssue
import io.github.openschedule.core.model.ValidationReport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** 自动识别的 JSON 文件格式 */
enum class DetectedJsonFormat(val displayName: String) {
    NATIVE_V1("简时课表标准格式 (v1.0)"),
    SHIGUANG_BACKUP("拾光课程表完整备份格式"),
    SHIGUANG_COURSES("拾光课程表兼容格式 (课程列表)"),
    SHIGUANG_TIME_SLOTS("拾光课程表兼容格式 (作息时间表)"),
    UNKNOWN("未识别格式")
}

/** 导入预检结果（驱动预览界面展示摘要、警告、冲突与阻断错误） */
sealed class ImportPreviewResult {
    data class ScheduleReady(
        val detectedFormat: DetectedJsonFormat,
        val report: ValidationReport
    ) : ImportPreviewResult()

    data class TimeSlotsReady(
        val detectedFormat: DetectedJsonFormat,
        val timeSlots: List<TimeSlot>
    ) : ImportPreviewResult()

    data class Failed(
        val detectedFormat: DetectedJsonFormat,
        val issues: List<ValidationIssue>
    ) : ImportPreviewResult()
}

/** 统一 JSON 导入探测与校验服务 */
object ScheduleImportService {
    private const val MAX_BYTES = 5 * 1024 * 1024 // 5MB 上限
    private val parser = Json { ignoreUnknownKeys = true }

    fun parseAndValidate(
        rawText: String,
        fallbackSchedule: ScheduleConfig
    ): ImportPreviewResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return ImportPreviewResult.Failed(
                DetectedJsonFormat.UNKNOWN,
                listOf(ValidationIssue(IssueSeverity.BLOCKER, "$", "导入内容为空，请选择有效 JSON 文件或粘贴文本"))
            )
        }
        if (trimmed.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            return ImportPreviewResult.Failed(
                DetectedJsonFormat.UNKNOWN,
                listOf(ValidationIssue(IssueSeverity.BLOCKER, "$", "文件体积超过 5MB 上限，已拒绝解析"))
            )
        }

        val rootElement: JsonElement = runCatching { parser.parseToJsonElement(trimmed) }.getOrElse { err ->
            return ImportPreviewResult.Failed(
                DetectedJsonFormat.UNKNOWN,
                listOf(
                    ValidationIssue(
                        IssueSeverity.BLOCKER,
                        "$",
                        "JSON 语法解析失败（请检查引号、逗号或括号匹配）：${err.message.orEmpty()}"
                    )
                )
            )
        }

        val format = detectFormat(rootElement)
        return when (format) {
            DetectedJsonFormat.NATIVE_V1 -> {
                NativeJsonCodec.decode(trimmed).fold(
                    onSuccess = { bundle ->
                        ImportPreviewResult.ScheduleReady(format, ScheduleValidator.validate(bundle))
                    },
                    onFailure = { err ->
                        ImportPreviewResult.Failed(
                            format,
                            listOf(ValidationIssue(IssueSeverity.BLOCKER, "$", err.message ?: "标准格式字段校验失败"))
                        )
                    }
                )
            }

            DetectedJsonFormat.SHIGUANG_BACKUP -> {
                ShiGuangAdapter.decodeBackupDocument(trimmed, fallbackSchedule).fold(
                    onSuccess = { bundle ->
                        ImportPreviewResult.ScheduleReady(format, ScheduleValidator.validate(bundle))
                    },
                    onFailure = { err ->
                        ImportPreviewResult.Failed(
                            format,
                            listOf(ValidationIssue(IssueSeverity.BLOCKER, "$", "拾光完整备份解析失败：${err.message.orEmpty()}"))
                        )
                    }
                )
            }

            DetectedJsonFormat.SHIGUANG_COURSES -> {
                ShiGuangAdapter.decodeCourses(trimmed, fallbackSchedule).fold(
                    onSuccess = { bundle ->
                        ImportPreviewResult.ScheduleReady(format, ScheduleValidator.validate(bundle))
                    },
                    onFailure = { err ->
                        ImportPreviewResult.Failed(
                            format,
                            listOf(ValidationIssue(IssueSeverity.BLOCKER, "$", "拾光课程格式解析失败：${err.message.orEmpty()}"))
                        )
                    }
                )
            }

            DetectedJsonFormat.SHIGUANG_TIME_SLOTS -> {
                ShiGuangAdapter.decodeTimeSlots(trimmed).fold(
                    onSuccess = { slots ->
                        if (slots.isEmpty()) {
                            ImportPreviewResult.Failed(
                                format,
                                listOf(ValidationIssue(IssueSeverity.BLOCKER, "$", "作息时间列表为空"))
                            )
                        } else {
                            ImportPreviewResult.TimeSlotsReady(format, slots)
                        }
                    },
                    onFailure = { err ->
                        ImportPreviewResult.Failed(
                            format,
                            listOf(ValidationIssue(IssueSeverity.BLOCKER, "$", "拾光作息时间解析失败：${err.message.orEmpty()}"))
                        )
                    }
                )
            }

            DetectedJsonFormat.UNKNOWN -> ImportPreviewResult.Failed(
                DetectedJsonFormat.UNKNOWN,
                listOf(
                    ValidationIssue(
                        IssueSeverity.BLOCKER,
                        "$",
                        "无法识别该 JSON 结构：支持「简时课表标准格式 v1.0」及「拾光课程表完整备份 / 课程数组 / 作息时间表」"
                    )
                )
            )
        }
    }

    fun detectFormat(root: JsonElement): DetectedJsonFormat {
        return when (root) {
            is JsonObject -> {
                when {
                    "schemaVersion" in root && "schedule" in root && "courses" in root ->
                        DetectedJsonFormat.NATIVE_V1

                    "courses" in root && (
                        "config" in root ||
                            "timeSlots" in root ||
                            isShiGuangCourseArray(root["courses"])
                        ) ->
                        DetectedJsonFormat.SHIGUANG_BACKUP

                    else -> DetectedJsonFormat.UNKNOWN
                }
            }

            is JsonArray -> {
                val firstObj = root.firstOrNull() as? JsonObject ?: return DetectedJsonFormat.UNKNOWN
                when {
                    "name" in firstObj && "day" in firstObj -> DetectedJsonFormat.SHIGUANG_COURSES
                    "number" in firstObj && "startTime" in firstObj && "endTime" in firstObj -> DetectedJsonFormat.SHIGUANG_TIME_SLOTS
                    else -> DetectedJsonFormat.UNKNOWN
                }
            }

            else -> DetectedJsonFormat.UNKNOWN
        }
    }

    private fun isShiGuangCourseArray(element: JsonElement?): Boolean {
        val arr = element as? JsonArray ?: return false
        val first = arr.firstOrNull() as? JsonObject ?: return false
        return "name" in first && "day" in first
    }
}
