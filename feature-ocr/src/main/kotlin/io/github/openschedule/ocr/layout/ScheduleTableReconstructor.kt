package io.github.openschedule.ocr.layout

import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.SessionSource
import io.github.openschedule.ocr.parser.WeekExpressionParser
import io.github.openschedule.ocr.provider.DraftStatus
import io.github.openschedule.ocr.provider.NormalizedBox
import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import io.github.openschedule.ocr.provider.OcrTextBlock
import io.github.openschedule.ocr.provider.ParsedSessionDraft
import java.util.UUID
import kotlin.math.abs

/**
 * 纯离线二维课表网格还原与语义抽取引擎：
 * 1. 表头星期列锚定（缺表头自动等分兜底并标记黄标）
 * 2. 左侧节次行锚定与单位行高推算
 * 3. 列内纵向聚类形成单元格块 + 跨节次映射
 * 4. 同格多课拆解 + 周次/节次/地点/教师/课程名语义抽取
 * 5. 提供校对页批量纠偏工具方法
 */
object ScheduleTableReconstructor {

    private const val LOW_CONFIDENCE_THRESHOLD = 0.85f

    private val weekdayAliases: Map<Int, List<String>> = mapOf(
        1 to listOf("周一", "星期一", "礼拜一", "mon", "monday"),
        2 to listOf("周二", "星期二", "礼拜二", "tue", "tuesday"),
        3 to listOf("周三", "星期三", "礼拜三", "wed", "wednesday"),
        4 to listOf("周四", "星期四", "礼拜四", "thu", "thursday"),
        5 to listOf("周五", "星期五", "礼拜五", "fri", "friday"),
        6 to listOf("周六", "星期六", "礼拜六", "sat", "saturday"),
        7 to listOf("周日", "星期日", "星期天", "周天", "sun", "sunday")
    )

    private val explicitNodeRegex = Regex("""[\(\[（]?\s*第?\s*(\d{1,2})\s*[-~～]\s*(\d{1,2})\s*节\s*[\)\]）]?""")
    private val locationHintRegex = Regex("""(@[^\s@]+|[A-Za-z]?\d{1,2}[-#]?\d{2,4}|[^\s@]*(?:楼|教|室|厅|馆|操场|机房|实验|礼堂|阶梯)[^\s@]*)""")
    private val teacherSuffixRegex = Regex("""([\u4e00-\u9fa5]{2,4})(?:老师|教师|教授|副教授|讲师)""")

    data class ReconstructionResult(
        val drafts: List<ParsedSessionDraft>,
        val headerDetected: Boolean,
        val nodeAxisDetected: Boolean,
        val globalWarnings: List<String>
    )

    private data class ColumnSlot(val dayOfWeek: Int, val minX: Float, val maxX: Float)
    private data class RowAnchor(val node: Int, val topY: Float, val bottomY: Float)

    fun reconstruct(
        blocks: List<OcrTextBlock>,
        config: OcrRuntimeConfig = OcrRuntimeConfig()
    ): ReconstructionResult {
        if (blocks.isEmpty()) {
            return ReconstructionResult(
                drafts = emptyList(),
                headerDetected = false,
                nodeAxisDetected = false,
                globalWarnings = listOf("未识别到任何文字，请重新裁剪清晰课表图片")
            )
        }

        val globalWarnings = mutableListOf<String>()

        // 1. 识别顶部星期表头
        val headerBlocks = mutableListOf<Pair<Int, OcrTextBlock>>()
        val usedAsAxis = mutableSetOf<OcrTextBlock>()
        for (block in blocks) {
            if (block.box.centerY <= 0.18f) {
                val day = matchWeekday(block.text)
                if (day != null) {
                    headerBlocks += day to block
                    usedAsAxis += block
                }
            }
        }
        val headerBottomY = headerBlocks.maxOfOrNull { it.second.box.bottom } ?: 0.08f
        val headerDetected = headerBlocks.size >= 3

        // 2. 识别左侧节次轴
        val rowAnchors = mutableListOf<RowAnchor>()
        for (block in blocks) {
            if (block in usedAsAxis) continue
            if (block.box.centerX <= 0.14f && block.box.top >= headerBottomY - 0.02f) {
                val node = block.text.trim().removePrefix("第").removeSuffix("节").toIntOrNull()
                if (node != null && node in 1..config.maxNodesPerDay) {
                    rowAnchors += RowAnchor(node, block.box.top, block.box.bottom)
                    usedAsAxis += block
                }
            }
        }
        val sortedRows = rowAnchors.distinctBy { it.node }.sortedBy { it.node }
        val nodeAxisDetected = sortedRows.size >= 3
        val contentMinX = (sortedRows.maxOfOrNull { 0.10f } ?: 0.08f)

        // 构造列边界
        val columns: List<ColumnSlot> = if (headerDetected) {
            buildColumnsFromHeaders(headerBlocks.distinctBy { it.first }.sortedBy { it.second.box.centerX })
        } else {
            globalWarnings += "未检测到完整星期表头，已按 5 列等分估算（可在校对页一键平移列）"
            buildFallbackColumns(contentMinX, 5)
        }

        // 构造行单位高度
        val unitRowHeight = if (sortedRows.size >= 2) {
            sortedRows.zipWithNext { a, b -> (b.topY - a.topY) / (b.node - a.node).coerceAtLeast(1) }
                .filter { it > 0.02f }
                .average()
                .toFloat()
                .takeIf { !it.isNaN() && it > 0.02f } ?: ((1f - headerBottomY) / config.maxNodesPerDay)
        } else {
            globalWarnings += "未检测到完整左侧节次轴，节次已按纵向位置估算"
            (1f - headerBottomY) / config.maxNodesPerDay
        }

        // 3. 过滤正文课程区文本块并按星期列归属
        val contentBlocks = blocks.filter { b ->
            b !in usedAsAxis && b.box.top >= headerBottomY - 0.01f && b.box.centerX >= contentMinX
        }

        val drafts = mutableListOf<ParsedSessionDraft>()

        for (col in columns) {
            val colBlocks = contentBlocks
                .filter { it.box.centerX in col.minX..col.maxX }
                .sortedBy { it.box.top }

            // 纵向邻近聚类为单元格块
            val clusters = clusterVertically(colBlocks, gapThreshold = unitRowHeight * 0.42f)

            for (cluster in clusters) {
                val mergedBox = cluster.map { it.box }.reduce(NormalizedBox::union)
                val minConfidence = cluster.minOf { it.confidence }
                val combinedText = cluster.joinToString("\n") { it.text.trim() }

                val (estStart, estEnd) = estimateNodeRange(
                    box = mergedBox,
                    rows = sortedRows,
                    headerBottomY = headerBottomY,
                    unitRowHeight = unitRowHeight,
                    maxNodes = config.maxNodesPerDay
                )

                // 检测同格多课（按独立周次分段）
                val subSegments = splitMultipleCoursesInCell(combinedText, config.defaultTotalWeeks)
                val multiSplitNote = if (subSegments.size > 1) "同格检测到多门课程已自动拆分，请核对" else null

                for (segment in subSegments) {
                    drafts += parseSegmentToDraft(
                        segmentText = segment,
                        dayOfWeek = col.dayOfWeek,
                        estimatedStart = estStart,
                        estimatedEnd = estEnd,
                        sourceBox = mergedBox,
                        ocrConfidence = minConfidence,
                        config = config,
                        headerDetected = headerDetected,
                        extraNote = multiSplitNote
                    )
                }
            }
        }

        return ReconstructionResult(
            drafts = drafts.sortedWith(compareBy({ it.dayOfWeek }, { it.startNode })),
            headerDetected = headerDetected,
            nodeAxisDetected = nodeAxisDetected,
            globalWarnings = globalWarnings
        )
    }

    /** 校对页快捷工具：整体左/右偏移星期列（循环 1..7） */
    fun shiftAllDays(drafts: List<ParsedSessionDraft>, delta: Int): List<ParsedSessionDraft> =
        drafts.map { d ->
            val shifted = ((d.dayOfWeek - 1 + delta) % 7 + 7) % 7 + 1
            reEvaluateStatus(d.copy(dayOfWeek = shifted))
        }

    /** 校对页快捷工具：为所有草稿或缺失项统一应用默认周次 */
    fun applyDefaultWeeksToAll(drafts: List<ParsedSessionDraft>, weeks: List<Int>): List<ParsedSessionDraft> {
        val clean = weeks.distinct().sorted()
        return drafts.map { d -> reEvaluateStatus(d.copy(weeks = clean)) }
    }

    /** 校对页快捷工具：一键将一条草稿拆分为两条（便于修正同格双课误合并） */
    fun splitDraftIntoTwo(draft: ParsedSessionDraft): Pair<ParsedSessionDraft, ParsedSessionDraft> {
        val lines = draft.rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val mid = (lines.size / 2).coerceAtLeast(1)
        val firstName = lines.firstOrNull() ?: draft.courseName
        val secondName = lines.getOrNull(mid) ?: "${draft.courseName}(拆分)"
        val first = reEvaluateStatus(
            draft.copy(
                courseName = firstName,
                notes = (draft.notes + "已手动拆分，请核对两门课的周次与教室").distinct()
            )
        )
        val second = reEvaluateStatus(
            draft.copy(
                draftId = UUID.randomUUID().toString(),
                courseName = secondName,
                notes = listOf("由原单元格手动拆分，请核对周次与教室")
            )
        )
        return first to second
    }

    /** 重新评估草稿红/黄/绿状态 */
    fun reEvaluateStatus(draft: ParsedSessionDraft, maxNodes: Int = 24): ParsedSessionDraft {
        val errorNotes = mutableListOf<String>()
        if (draft.courseName.isBlank()) errorNotes += "课程名称不能为空"
        if (draft.dayOfWeek !in 1..7) errorNotes += "星期必须在 1~7 之间"
        if (draft.startNode !in 1..maxNodes || draft.endNode !in draft.startNode..maxNodes) {
            errorNotes += "节次范围非法(${draft.startNode}-${draft.endNode})"
        }
        if (draft.weeks.isEmpty()) errorNotes += "缺少上课周次"

        val status = when {
            errorNotes.isNotEmpty() -> DraftStatus.ERROR
            draft.confidence < LOW_CONFIDENCE_THRESHOLD || draft.notes.isNotEmpty() -> DraftStatus.WARNING
            else -> DraftStatus.OK
        }
        return draft.copy(
            status = status,
            notes = if (errorNotes.isNotEmpty()) errorNotes else draft.notes
        )
    }

    /** 将校对通过的草稿列表聚合转换为标准 ScheduleBundle，准备入库 */
    fun toScheduleBundle(
        drafts: List<ParsedSessionDraft>,
        baseSchedule: ScheduleConfig
    ): ScheduleBundle {
        val grouped = drafts.groupBy { it.courseName.trim() }
        val courses = grouped.map { (name, items) ->
            val teachers = items.map { it.teacher.trim() }.filter { it.isNotBlank() }.distinct()
            val commonTeacher = if (teachers.size == 1) teachers.first() else ""
            Course(
                name = name,
                teacher = commonTeacher,
                colorHex = CoursePalette.pickForName(name),
                sessions = items.map { d ->
                    CourseSession(
                        dayOfWeek = d.dayOfWeek,
                        isCustomTime = false,
                        startNode = d.startNode,
                        endNode = d.endNode,
                        weeks = d.weeks.distinct().sorted(),
                        location = d.location.trim(),
                        teacherOverride = if (commonTeacher.isEmpty()) d.teacher.trim() else "",
                        source = d.source
                    )
                }
            )
        }
        return ScheduleBundle(schedule = baseSchedule, courses = courses)
    }

    private fun parseSegmentToDraft(
        segmentText: String,
        dayOfWeek: Int,
        estimatedStart: Int,
        estimatedEnd: Int,
        sourceBox: NormalizedBox,
        ocrConfidence: Float,
        config: OcrRuntimeConfig,
        headerDetected: Boolean,
        extraNote: String?
    ): ParsedSessionDraft {
        val notes = mutableListOf<String>()
        if (extraNote != null) notes += extraNote
        if (!headerDetected) notes += "星期列由坐标估算，请确认"
        if (ocrConfidence < LOW_CONFIDENCE_THRESHOLD) {
            notes += "文字识别置信度较低(${(ocrConfidence * 100).toInt()}%)，建议对照原图核对"
        }

        var working = segmentText

        // 1. 提取周次
        val weekMatch = WeekExpressionParser.parseFirst(working, maxWeek = config.defaultTotalWeeks.coerceAtLeast(25))
        val weeks: List<Int> = if (weekMatch != null) {
            working = weekMatch.remainingText
            weekMatch.weeks
        } else {
            notes += "未识别到周次，已默认填充 1-${config.defaultTotalWeeks}周"
            (1..config.defaultTotalWeeks).toList()
        }

        // 2. 若单元格内包含显式 "(1-2节)"，以文本覆盖坐标估算节次
        var startNode = estimatedStart
        var endNode = estimatedEnd
        val nodeMatch = explicitNodeRegex.find(working)
        if (nodeMatch != null) {
            val s = nodeMatch.groupValues[1].toIntOrNull()
            val e = nodeMatch.groupValues[2].toIntOrNull()
            if (s != null && e != null && s in 1..config.maxNodesPerDay && e in s..config.maxNodesPerDay) {
                startNode = s
                endNode = e
                working = working.replaceRange(nodeMatch.range, " ").trim()
            }
        }

        // 3. 提取教师
        var teacher = ""
        val teacherMatch = teacherSuffixRegex.find(working)
        if (teacherMatch != null) {
            teacher = teacherMatch.groupValues[1].trim()
            working = working.replaceRange(teacherMatch.range, " ").trim()
        }

        // 4. 提取教室/地点
        var location = ""
        val locMatch = locationHintRegex.find(working)
        if (locMatch != null) {
            location = locMatch.value.trim().removePrefix("@")
            working = working.replaceRange(locMatch.range, " ").trim()
        }

        // 5. 剩余词元切分：首段作为课程名，若还有 2-4 字中文人名且 teacher 为空则归为教师
        val tokens = working
            .split(Regex("[\n\\s/|,，]+"))
            .map { it.trim('(', ')', '（', '）', '[', ']', '·', '-', ' ') }
            .filter { it.isNotEmpty() }

        val courseName = tokens.firstOrNull().orEmpty()
        if (teacher.isEmpty() && tokens.size >= 2) {
            val candidateTeacher = tokens.last()
            if (Regex("^[\u4e00-\u9fa5]{2,4}$").matches(candidateTeacher)) {
                teacher = candidateTeacher
            }
        }

        val draft = ParsedSessionDraft(
            courseName = courseName,
            teacher = teacher,
            location = location,
            dayOfWeek = dayOfWeek,
            startNode = startNode,
            endNode = endNode,
            weeks = weeks,
            sourceBox = sourceBox,
            confidence = ocrConfidence,
            rawText = segmentText,
            notes = notes,
            source = SessionSource.OCR_LOCAL
        )
        return reEvaluateStatus(draft, maxNodes = config.maxNodesPerDay)
    }

    /** 同格多课切分：当单单元格含 ≥ 2 组独立周次时，在每组周次的前一行（通常为第二门课的课名行）处切段 */
    private fun splitMultipleCoursesInCell(text: String, maxWeek: Int): List<String> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size <= 1) return listOf(text)

        val weekLineIndices = lines.mapIndexedNotNull { idx, line ->
            if (WeekExpressionParser.parseFirst(line, maxWeek.coerceAtLeast(25)) != null) idx else null
        }
        if (weekLineIndices.size <= 1) return listOf(text)

        val segments = mutableListOf<String>()
        var cursor = 0
        for (i in 1 until weekLineIndices.size) {
            val nextWeekLine = weekLineIndices[i]
            // 通常周次行的上一行是该课程的课程名；确保不与上一组周次行重叠
            val cutAt = (nextWeekLine - 1).coerceAtLeast(weekLineIndices[i - 1] + 1)
            if (cutAt in (cursor + 1) until lines.size) {
                segments += lines.subList(cursor, cutAt).joinToString("\n")
                cursor = cutAt
            }
        }
        if (cursor < lines.size) {
            segments += lines.subList(cursor, lines.size).joinToString("\n")
        }
        return segments.ifEmpty { listOf(text) }
    }

    private fun clusterVertically(
        sortedBlocks: List<OcrTextBlock>,
        gapThreshold: Float
    ): List<List<OcrTextBlock>> {
        if (sortedBlocks.isEmpty()) return emptyList()
        val clusters = mutableListOf<MutableList<OcrTextBlock>>()
        var current = mutableListOf(sortedBlocks.first())
        var currentBottom = sortedBlocks.first().box.bottom

        for (i in 1 until sortedBlocks.size) {
            val next = sortedBlocks[i]
            val gap = next.box.top - currentBottom
            if (gap <= gapThreshold) {
                current += next
                currentBottom = maxOf(currentBottom, next.box.bottom)
            } else {
                clusters += current
                current = mutableListOf(next)
                currentBottom = next.box.bottom
            }
        }
        clusters += current
        return clusters
    }

    private fun estimateNodeRange(
        box: NormalizedBox,
        rows: List<RowAnchor>,
        headerBottomY: Float,
        unitRowHeight: Float,
        maxNodes: Int
    ): Pair<Int, Int> {
        if (rows.size >= 2) {
            val startRow = rows.minByOrNull { abs(it.topY - box.top) }?.node ?: 1
            val endRow = rows.minByOrNull { abs(it.bottomY - box.bottom) }?.node ?: startRow
            val safeStart = startRow.coerceIn(1, maxNodes)
            val safeEnd = maxOf(safeStart, endRow).coerceIn(safeStart, maxNodes)
            return safeStart to safeEnd
        }
        val start = (((box.top - headerBottomY) / unitRowHeight).toInt() + 1).coerceIn(1, maxNodes)
        val span = ((box.height / unitRowHeight).toInt()).coerceAtLeast(1)
        val end = (start + span - 1).coerceIn(start, maxNodes)
        return start to end
    }

    private fun buildColumnsFromHeaders(headers: List<Pair<Int, OcrTextBlock>>): List<ColumnSlot> {
        val centers = headers.map { it.first to it.second.box.centerX }
        return centers.mapIndexed { idx, (day, cx) ->
            val minX = if (idx == 0) 0.08f else (centers[idx - 1].second + cx) / 2f
            val maxX = if (idx == centers.lastIndex) 1.0f else (cx + centers[idx + 1].second) / 2f
            ColumnSlot(day, minX, maxX)
        }
    }

    private fun buildFallbackColumns(minX: Float, colCount: Int): List<ColumnSlot> {
        val width = (1f - minX) / colCount
        return (1..colCount).map { day ->
            ColumnSlot(day, minX + (day - 1) * width, minX + day * width)
        }
    }

    private fun matchWeekday(raw: String): Int? {
        val normalized = raw.trim().lowercase()
        for ((day, aliases) in weekdayAliases) {
            if (aliases.any { normalized == it || normalized.startsWith(it) }) {
                return day
            }
        }
        return null
    }
}
