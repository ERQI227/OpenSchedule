package io.github.openschedule.ocr.layout

import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.SessionSource
import io.github.openschedule.ocr.parser.ChineseTextNormalizer
import io.github.openschedule.ocr.parser.WeekExpressionParser
import io.github.openschedule.ocr.provider.DraftStatus
import io.github.openschedule.ocr.provider.NormalizedBox
import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import io.github.openschedule.ocr.provider.OcrTextBlock
import io.github.openschedule.ocr.provider.ParsedSessionDraft
import io.github.openschedule.ocr.provider.RecognizedGridCell
import java.util.UUID
import kotlin.math.abs

/**
 * 纯离线二维课表网格还原与语义抽取引擎（v2）：
 * 1. 自动过滤顶部标题/专业行与底部“实践课程 / 注- / 打印时间”脚注，并提取底部学期开学日期与总周数
 * 2. 表头星期列锚定（支持周一..周日 / 星期一..星期日 / Mon..Sun，缺表头自动等分兜底）
 * 3. 左侧节次轴锚定：同时支持数字节次（1..12）与中文大节序号（一~六 -> 1-2 ~ 11-12 节）
 * 4. 兼容斜杠五段式高校教务格式（课程/(节次)周次/地点/教师/教学班）与自由换行格式
 * 5. 强健的同格多课拆分（支持同一单元格内 2~3 门课紧邻排布与跨行断词）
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

    private val chineseBigSectionMap: Map<String, Pair<Int, Int>> = mapOf(
        "一" to (1 to 2),
        "二" to (3 to 4),
        "三" to (5 to 6),
        "四" to (7 to 8),
        "五" to (9 to 10),
        "六" to (11 to 12),
        "七" to (13 to 14)
    )

    private val footerKeywords = listOf("实践课程", "注-", "注：", "注:", "打印时间", "内容顺序为", "本学期")
    private val semesterStartRegex = Regex("""(\d{4}-\d{2}-\d{2})""")
    private val semesterWeeksRegex = Regex("""共\s*(\d{1,2})\s*周""")

    private val explicitNodeRegex = Regex("""([\(\[（])?\s*第?\s*(\d{1,2})\s*[-~～]\s*(\d{1,2})\s*节\s*([\]\)）])?""")
    private val looseBracketNodeRegex = Regex("""^[\(\[（]\s*(\d{1,2})\s*[-~～]\s*(\d{1,2})\s*[\)\]）](?=\s*\d)""")
    private val singleNodeRegex = Regex("""[\(\[（]\s*第?\s*(\d{1,2})\s*节\s*[\)\]）]""")
    private val locationHintRegex = Regex("""(@[^\s@]+|[A-Za-z]?\d{1,2}[-#]?\d{2,4}|[^\s@]*(?:校区|楼|教|室|厅|馆|操场|体育场|机房|实验|实训|讲堂|礼堂|阶梯)[^\s@]*)""")
    private val teacherSuffixRegex = Regex("""([\u4e00-\u9fa5]{2,4})(?:老师|教师|教授|副教授|讲师)""")

    data class ReconstructionResult(
        val drafts: List<ParsedSessionDraft>,
        val headerDetected: Boolean,
        val nodeAxisDetected: Boolean,
        val globalWarnings: List<String>,
        val detectedStartDate: String? = null,
        val detectedTotalWeeks: Int? = null
    )

    private data class ColumnSlot(val dayOfWeek: Int, val minX: Float, val maxX: Float)
    private data class RowAnchor(val startNode: Int, val endNode: Int, val topY: Float, val bottomY: Float)

    /**
     * 针对已通过像素表格线精准切割并逐格识别的单元格列表进行解析：
     * 彻底避免跨列合并与行飘移误差，直接复用斜杠五段式/自由格式与同格多课拆解逻辑。
     */
    fun reconstructFromGridCells(
        cells: List<RecognizedGridCell>,
        footerText: String = "",
        config: OcrRuntimeConfig = OcrRuntimeConfig()
    ): ReconstructionResult {
        if (cells.isEmpty()) {
            return ReconstructionResult(
                drafts = emptyList(),
                headerDetected = true,
                nodeAxisDetected = true,
                globalWarnings = listOf("已定位课表网格，但未在单元格内识别出有效课程文字")
            )
        }

        val normalizedFooter = ChineseTextNormalizer.toSimplified(footerText)
        val detectedStartDate = semesterStartRegex.find(normalizedFooter)?.groupValues?.get(1)
        val detectedTotalWeeks = semesterWeeksRegex.find(normalizedFooter)?.groupValues?.get(1)?.toIntOrNull()
        val effectiveTotalWeeks = detectedTotalWeeks?.coerceIn(1, 30) ?: config.defaultTotalWeeks
        val effectiveConfig = config.copy(defaultTotalWeeks = effectiveTotalWeeks)

        val drafts = mutableListOf<ParsedSessionDraft>()
        for (cell in cells) {
            val cleaned = ChineseTextNormalizer.toSimplified(cell.text).trim()
            if (cleaned.isEmpty()) continue
            val subSegments = splitMultipleCoursesInCell(cleaned, effectiveTotalWeeks)
            val multiSplitNote = if (subSegments.size > 1) "同格检测到 ${subSegments.size} 门课程已自动拆分，请核对" else null

            for (segment in subSegments) {
                val draft = parseSegmentToDraft(
                    segmentText = segment,
                    dayOfWeek = cell.dayOfWeek.coerceIn(1, 7),
                    estimatedStart = cell.startNode.coerceIn(1, effectiveConfig.maxNodesPerDay),
                    estimatedEnd = cell.endNode.coerceIn(cell.startNode.coerceIn(1, effectiveConfig.maxNodesPerDay), effectiveConfig.maxNodesPerDay),
                    sourceBox = cell.box,
                    ocrConfidence = cell.confidence,
                    config = effectiveConfig,
                    headerDetected = true,
                    extraNote = multiSplitNote
                )
                if (draft.courseName.isNotBlank() || draft.location.isNotBlank()) {
                    drafts += draft
                }
            }
        }

        val healedDrafts = normalizeCourseNamesAcrossTable(
            healBrokenBracketWeekMismatches(drafts, effectiveTotalWeeks)
        )
        return ReconstructionResult(
            drafts = healedDrafts.sortedWith(compareBy({ it.dayOfWeek }, { it.startNode }, { it.weeks.firstOrNull() ?: 99 })),
            headerDetected = true,
            nodeAxisDetected = true,
            globalWarnings = emptyList(),
            detectedStartDate = detectedStartDate,
            detectedTotalWeeks = detectedTotalWeeks
        )
    }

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

        val normalizedBlocks = blocks.map { b ->
            val simp = ChineseTextNormalizer.toSimplified(b.text)
            if (simp != b.text) b.copy(text = simp) else b
        }
        val globalWarnings = mutableListOf<String>()

        // 0. 探测底部脚注区域（如“实践课程”“注-”“打印时间”），防止误识别为课程，同时提取学期元数据
        val footerBlocks = normalizedBlocks.filter { b ->
            b.box.top >= 0.78f && footerKeywords.any { kw -> b.text.contains(kw) }
        }
        val footerTopY = footerBlocks.minOfOrNull { it.box.top } ?: 1.01f
        val footerAllText = normalizedBlocks.filter { it.box.top >= footerTopY - 0.01f }.joinToString(" ") { it.text }
        val detectedStartDate = semesterStartRegex.find(footerAllText)?.groupValues?.get(1)
        val detectedTotalWeeks = semesterWeeksRegex.find(footerAllText)?.groupValues?.get(1)?.toIntOrNull()
        val effectiveTotalWeeks = detectedTotalWeeks?.coerceIn(1, 30) ?: config.defaultTotalWeeks
        val effectiveConfig = config.copy(defaultTotalWeeks = effectiveTotalWeeks)

        val mainBlocks = normalizedBlocks.filter { it.box.centerY < footerTopY - 0.005f }

        // 1. 识别顶部星期表头（放宽到顶部 25%，适配带有大标题/学期名的横版教务表）
        val headerBlocks = mutableListOf<Pair<Int, OcrTextBlock>>()
        val usedAsAxis = mutableSetOf<OcrTextBlock>()
        for (block in mainBlocks) {
            if (block.box.centerY <= 0.25f) {
                val day = matchWeekday(block.text)
                if (day != null) {
                    headerBlocks += day to block
                    usedAsAxis += block
                }
            }
        }
        val headerBottomY = headerBlocks.maxOfOrNull { it.second.box.bottom } ?: 0.08f
        val headerDetected = headerBlocks.size >= 3

        // 2. 识别左侧节次轴（支持数字 1..12 及中文大节 一..六）
        val rowAnchors = mutableListOf<RowAnchor>()
        var isBigSectionTable = false
        for (block in mainBlocks) {
            if (block in usedAsAxis) continue
            if (block.box.centerX <= 0.14f && block.box.top >= headerBottomY - 0.02f) {
                val cleaned = block.text.trim().removePrefix("第").removeSuffix("节").removeSuffix("大节").trim()
                val numeric = cleaned.toIntOrNull()
                val chinesePair = chineseBigSectionMap[cleaned]
                when {
                    numeric != null && numeric in 1..effectiveConfig.maxNodesPerDay -> {
                        rowAnchors += RowAnchor(numeric, numeric, block.box.top, block.box.bottom)
                        usedAsAxis += block
                    }
                    chinesePair != null -> {
                        isBigSectionTable = true
                        rowAnchors += RowAnchor(chinesePair.first, chinesePair.second, block.box.top, block.box.bottom)
                        usedAsAxis += block
                    }
                    cleaned in listOf("上午", "下午", "晚上", "节次", "午休", "上", "午", "下", "晚") -> {
                        usedAsAxis += block
                    }
                }
            }
        }
        val sortedRows = rowAnchors.distinctBy { it.startNode }.sortedBy { it.startNode }
        val nodeAxisDetected = sortedRows.size >= 3
        val contentMinX = (usedAsAxis
            .filter { it.box.centerY > headerBottomY && it.box.right < 0.16f }
            .maxOfOrNull { it.box.right } ?: 0.04f).coerceAtMost(0.14f)

        // 构造星期列边界
        val columns: List<ColumnSlot> = if (headerDetected) {
            buildColumnsFromHeaders(
                headers = headerBlocks.distinctBy { it.first }.sortedBy { it.second.box.centerX },
                leftBound = contentMinX
            )
        } else {
            globalWarnings += "未检测到完整星期表头，已按 5 列等分估算（可在校对页一键平移列）"
            buildFallbackColumns(contentMinX, 5)
        }

        // 构造单行/单大节基准高度
        val tableHeight = (footerTopY.coerceAtMost(1f) - headerBottomY).coerceAtLeast(0.4f)
        val unitRowHeight = if (sortedRows.size >= 2) {
            sortedRows.zipWithNext { a, b ->
                val step = if (isBigSectionTable) 1 else (b.startNode - a.startNode).coerceAtLeast(1)
                (b.topY - a.topY) / step
            }.filter { it > 0.02f }
                .average()
                .toFloat()
                .takeIf { !it.isNaN() && it > 0.02f } ?: (tableHeight / effectiveConfig.maxNodesPerDay)
        } else {
            globalWarnings += "未检测到完整左侧节次轴，节次已按纵向位置估算"
            tableHeight / effectiveConfig.maxNodesPerDay
        }

        // 3. 过滤正文课程区文本块并按星期列归属
        val contentBlocks = mainBlocks.filter { b ->
            b !in usedAsAxis &&
                b.box.centerY > headerBottomY &&
                b.box.centerX >= contentMinX &&
                b.text.trim().isNotEmpty()
        }

        val drafts = mutableListOf<ParsedSessionDraft>()

        for (col in columns) {
            val colBlocks = contentBlocks
                .filter { it.box.centerX in col.minX..col.maxX }
                .sortedWith(compareBy({ it.box.top }, { it.box.left }))

            if (colBlocks.isEmpty()) continue

            // 大节表格先按紧凑行距成组（防止多课单元格尾行漂移到下一大节），再按组中心归属大节行
            val cellClusters: List<Pair<RowAnchor?, List<OcrTextBlock>>> = if (isBigSectionTable && sortedRows.size >= 3) {
                val tightGroups = clusterVertically(colBlocks, gapThreshold = unitRowHeight * 0.16f)
                groupTightClustersByRowAnchors(tightGroups, sortedRows)
            } else {
                clusterVertically(colBlocks, gapThreshold = unitRowHeight * 0.42f).map { null to it }
            }

            for ((rowAnchor, cluster) in cellClusters) {
                if (cluster.isEmpty()) continue
                val mergedBox = cluster.map { it.box }.reduce(NormalizedBox::union)
                val minConfidence = cluster.minOf { it.confidence }
                val combinedText = mergeBlocksInReadingOrder(cluster)

                val (estStart, estEnd) = if (rowAnchor != null) {
                    rowAnchor.startNode to rowAnchor.endNode
                } else {
                    estimateNodeRange(
                        box = mergedBox,
                        rows = sortedRows,
                        headerBottomY = headerBottomY,
                        unitRowHeight = unitRowHeight,
                        maxNodes = effectiveConfig.maxNodesPerDay
                    )
                }

                // 拆分同一格内的多门课程（同时支持斜杠多课与普通换行多课）
                val subSegments = splitMultipleCoursesInCell(combinedText, effectiveTotalWeeks)
                val multiSplitNote = if (subSegments.size > 1) "同格检测到 ${subSegments.size} 门课程已自动拆分，请核对" else null

                for (segment in subSegments) {
                    val draft = parseSegmentToDraft(
                        segmentText = segment,
                        dayOfWeek = col.dayOfWeek,
                        estimatedStart = estStart,
                        estimatedEnd = estEnd,
                        sourceBox = mergedBox,
                        ocrConfidence = minConfidence,
                        config = effectiveConfig,
                        headerDetected = headerDetected,
                        extraNote = multiSplitNote
                    )
                    // 跳过完全无意义的表头噪点碎片
                    if (draft.courseName.isNotBlank() || draft.location.isNotBlank()) {
                        drafts += draft
                    }
                }
            }
        }

        val healedDrafts = normalizeCourseNamesAcrossTable(
            healBrokenBracketWeekMismatches(drafts, effectiveTotalWeeks)
        )
        return ReconstructionResult(
            drafts = healedDrafts.sortedWith(compareBy({ it.dayOfWeek }, { it.startNode }, { it.weeks.firstOrNull() ?: 99 })),
            headerDetected = headerDetected,
            nodeAxisDetected = nodeAxisDetected,
            globalWarnings = globalWarnings,
            detectedStartDate = detectedStartDate,
            detectedTotalWeeks = detectedTotalWeeks
        )
    }

    /** 校对页快捷工具：整体左/右偏移星期列（循环 1..7） */
    fun shiftAllDays(drafts: List<ParsedSessionDraft>, delta: Int): List<ParsedSessionDraft> =
        drafts.map { d ->
            val shifted = ((d.dayOfWeek - 1 + delta) % 7 + 7) % 7 + 1
            reEvaluateStatus(d.copy(dayOfWeek = shifted))
        }

    /** 校对页快捷工具：为所有草稿统一应用默认周次 */
    fun applyDefaultWeeksToAll(drafts: List<ParsedSessionDraft>, weeks: List<Int>): List<ParsedSessionDraft> {
        val clean = weeks.distinct().sorted()
        return drafts.map { d -> reEvaluateStatus(d.copy(weeks = clean)) }
    }

    /** 校对页快捷工具：一键将一条草稿拆分为两条 */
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
        val usedColors = mutableSetOf<String>()
        val courses = grouped.map { (name, items) ->
            val teachers = items.map { it.teacher.trim() }.filter { it.isNotBlank() }.distinct()
            val commonTeacher = if (teachers.size == 1) teachers.first() else ""
            Course(
                name = name,
                teacher = commonTeacher,
                colorHex = CoursePalette.pickDistinct(usedColors),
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

    /** 将同一行内的碎片文本块按阅读顺序拼合（同行相连，跨行加换行） */
    private fun mergeBlocksInReadingOrder(blocks: List<OcrTextBlock>): String {
        if (blocks.size == 1) return blocks.first().text.trim()
        val sorted = blocks.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        val lines = mutableListOf<MutableList<OcrTextBlock>>()
        for (b in sorted) {
            val lastLine = lines.lastOrNull()
            if (lastLine != null) {
                val ref = lastLine.first()
                val sameLineTol = maxOf(ref.box.height, b.box.height) * 0.55f
                if (abs(b.box.centerY - ref.box.centerY) <= sameLineTol) {
                    lastLine += b
                    continue
                }
            }
            lines += mutableListOf(b)
        }
        return lines.joinToString("\n") { line ->
            line.sortedBy { it.box.left }.joinToString(" ") { it.text.trim() }
        }
    }

    /** 大节行归属：以紧凑文本组的整体中心 Y 匹配最近大节行，同一大节内的多组再合并为一个单元格 */
    private fun groupTightClustersByRowAnchors(
        groups: List<List<OcrTextBlock>>,
        rows: List<RowAnchor>
    ): List<Pair<RowAnchor?, List<OcrTextBlock>>> {
        val buckets = LinkedHashMap<RowAnchor, MutableList<OcrTextBlock>>()
        rows.forEach { buckets[it] = mutableListOf() }

        val rowCenters = rows.map { (it.topY + it.bottomY) / 2f }
        for (group in groups) {
            val groupBox = group.map { it.box }.reduce(NormalizedBox::union)
            val cy = groupBox.centerY
            var targetIdx = 0
            var bestDist = Float.MAX_VALUE
            for (i in rowCenters.indices) {
                val d = abs(cy - rowCenters[i])
                if (d < bestDist) {
                    bestDist = d
                    targetIdx = i
                }
            }
            buckets[rows[targetIdx]]?.addAll(group)
        }
        return buckets.entries.filter { it.value.isNotEmpty() }.map { it.key to it.value }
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
        val repaired = WeekExpressionParser.repairLineBreaks(segmentText, config.defaultTotalWeeks.coerceAtLeast(25))
        val rawSlashParts = repaired.split("/").map { it.replace("\n", "").trim() }.filter { it.isNotEmpty() }
        // 若右括号 ")" 被误识为 "/"（如 "程序设计基础/(3-4节/10-18周/关山校区/王俊以"），自动把节次段与周次段合并回 parts[1]
        val slashParts = normalizeBrokenSlashParts(rawSlashParts, config.defaultTotalWeeks.coerceAtLeast(25))

        // 优先识别高校斜杠五段式：课程名 / (节次)周次 / 地点 / 教师 / 教学班
        if (slashParts.size >= 3 && (
                explicitNodeRegex.containsMatchIn(slashParts[1]) ||
                    looseBracketNodeRegex.containsMatchIn(slashParts[1]) ||
                    WeekExpressionParser.parseFirst(slashParts[1], config.defaultTotalWeeks.coerceAtLeast(25)) != null
                )
        ) {
            return parseSlashFormattedSegment(
                parts = slashParts,
                rawText = segmentText,
                dayOfWeek = dayOfWeek,
                estimatedStart = estimatedStart,
                estimatedEnd = estimatedEnd,
                sourceBox = sourceBox,
                ocrConfidence = ocrConfidence,
                config = config,
                headerDetected = headerDetected,
                extraNote = extraNote
            )
        }

        // 通用自由格式解析
        val notes = mutableListOf<String>()
        if (extraNote != null) notes += extraNote
        if (!headerDetected) notes += "星期列由坐标估算，请确认"
        if (ocrConfidence < LOW_CONFIDENCE_THRESHOLD) {
            notes += "文字识别置信度较低(${(ocrConfidence * 100).toInt()}%)，建议对照原图核对"
        }

        var working = repaired

        // 1. 提取周次
        val weekMatch = WeekExpressionParser.parseFirst(working, maxWeek = config.defaultTotalWeeks.coerceAtLeast(25))
        val weeks: List<Int> = if (weekMatch != null) {
            working = weekMatch.remainingText
            weekMatch.weeks
        } else {
            notes += "未识别到周次，已默认填充 1-${config.defaultTotalWeeks}周"
            (1..config.defaultTotalWeeks).toList()
        }

        // 2. 显式节次覆盖坐标估算
        var startNode = estimatedStart
        var endNode = estimatedEnd
        val nodeMatch = explicitNodeRegex.find(working)
        if (nodeMatch != null) {
            val s = nodeMatch.groupValues[2].toIntOrNull()
            val e = nodeMatch.groupValues[3].toIntOrNull()
            if (s != null && e != null && s in 1..config.maxNodesPerDay && e in s..config.maxNodesPerDay) {
                startNode = s
                endNode = e
                working = working.replaceRange(nodeMatch.range, " ").trim()
            }
        } else {
            singleNodeRegex.find(working)?.let { m ->
                val n = m.groupValues[1].toIntOrNull()
                if (n != null && n in 1..config.maxNodesPerDay) {
                    startNode = n
                    endNode = n
                    working = working.replaceRange(m.range, " ").trim()
                }
            }
        }

        // 3. 提取教师
        var teacher = ""
        val teacherMatch = teacherSuffixRegex.find(working)
        if (teacherMatch != null) {
            teacher = teacherMatch.groupValues[1].trim()
            working = working.replaceRange(teacherMatch.range, " ").trim()
        }

        // 4. 提取教室/地点（同时分离末尾紧贴的 2~3 字教师姓名，如 "8405张根"、"(8605)马欢"）
        var location = ""
        val locMatch = locationHintRegex.find(working)
        if (locMatch != null) {
            var rawLoc = sanitizeBorderArtifacts(locMatch.value.trim().removePrefix("@"))
            if (teacher.isEmpty()) {
                val tailTeacherMatch = Regex("""^(.*?(?:\d{3,4}|[\)）]))([\u4e00-\u9fa5]{2,3})$""").find(rawLoc)
                if (tailTeacherMatch != null) {
                    val candidate = tailTeacherMatch.groupValues[2]
                    if (!Regex("""校区|教室|实训|实验|讲堂|礼堂|体育|机房|教学|大楼|学院""").containsMatchIn(candidate)) {
                        rawLoc = tailTeacherMatch.groupValues[1].trim()
                        teacher = candidate
                    }
                }
            }
            location = rawLoc
            working = working.replaceRange(locMatch.range, " ").trim()
        }

        // 5. 剩余词元归为课程名与候选教师
        val tokens = working
            .split(Regex("[\n\\s/|,，]+"))
            .map { sanitizeBorderArtifacts(it).trim('(', ')', '（', '）', '[', ']', '·', '-', ' ') }
            .filter { it.isNotEmpty() }

        val courseName = tokens.firstOrNull().orEmpty()
        if (teacher.isEmpty() && tokens.size >= 2) {
            val candidateTeacher = tokens.last()
            if (Regex("^[\u4e00-\u9fa5]{2,4}$").matches(candidateTeacher) &&
                !candidateTeacher.endsWith("班") &&
                !Regex("""校区|教室|实训|实验|讲堂|礼堂|体育|机房""").containsMatchIn(candidateTeacher)
            ) {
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

    /** 专门解析斜杠分隔高校格式：课程名 / (节次)周次 / 校区与地点 / 教师 / 教学班 */
    private fun parseSlashFormattedSegment(
        parts: List<String>,
        rawText: String,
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

        val courseName = sanitizeBorderArtifacts(parts[0])
        val timeAndWeekPart = parts[1]
        val maxWeek = config.defaultTotalWeeks.coerceAtLeast(25)

        var startNode = estimatedStart
        var endNode = estimatedEnd
        var afterNode = timeAndWeekPart
        val nodeMatch = explicitNodeRegex.find(timeAndWeekPart)
        if (nodeMatch != null) {
            val hasOpenBracket = nodeMatch.groupValues[1].isNotEmpty()
            val s = nodeMatch.groupValues[2].toIntOrNull()
            val e = nodeMatch.groupValues[3].toIntOrNull()
            val hasCloseBracket = nodeMatch.groupValues[4].isNotEmpty()
            if (s != null && e != null && s in 1..config.maxNodesPerDay && e in s..config.maxNodesPerDay) {
                startNode = s
                endNode = e
                afterNode = timeAndWeekPart.replaceRange(nodeMatch.range, " ").trim()
                // 若有左括号但缺失右括号，清理紧跟节次后的伪右括号字符（如 I/l/|/}）或超界前导 1（如 110-18周、17-15周、118周）
                if (hasOpenBracket && !hasCloseBracket) {
                    afterNode = stripFakeCloseBracketArtifact(afterNode, maxWeek)
                }
            }
        } else {
            val looseMatch = looseBracketNodeRegex.find(timeAndWeekPart)
            if (looseMatch != null) {
                val s = looseMatch.groupValues[1].toIntOrNull()
                val e = looseMatch.groupValues[2].toIntOrNull()
                if (s != null && e != null && s in 1..config.maxNodesPerDay && e in s..config.maxNodesPerDay) {
                    startNode = s
                    endNode = e
                    afterNode = timeAndWeekPart.replaceRange(looseMatch.range, " ").trim()
                }
            }
        }

        val weekMatch = WeekExpressionParser.parseFirst(afterNode, maxWeek = maxWeek)
            ?: WeekExpressionParser.parseFirst(afterNode.trim() + "周", maxWeek = maxWeek)
        val weeks = if (weekMatch != null) {
            weekMatch.weeks
        } else {
            notes += "未识别到周次，已默认填充 1-${config.defaultTotalWeeks}周"
            (1..config.defaultTotalWeeks).toList()
        }

        var location = sanitizeBorderArtifacts(parts.getOrNull(2).orEmpty())
        var teacher = sanitizeBorderArtifacts(parts.getOrNull(3).orEmpty()).removeSuffix("老师").removeSuffix("教师")
        // 若地点段误落成了教学班（如漏识 "/" 导致出现 "26区块链1班"），且无任何地点关键词，则清空以免污染地点栏
        val classOnlyRegex = Regex("""^\d{0,2}[\u4e00-\u9fa5A-Za-z0-9]+班$""")
        val hasLocationKeyword = Regex("""校区|楼|教|室|厅|馆|操场|体育场|机房|实验|实训|讲堂|礼堂|阶梯""").containsMatchIn(location)
        if (classOnlyRegex.matches(location) && !hasLocationKeyword) {
            location = ""
        }
        // 若教师栏误落成教学班且前面某段其实是教师名，清空教学班避免显示在教师栏
        if (classOnlyRegex.matches(teacher)) {
            teacher = ""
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
            rawText = rawText,
            notes = notes,
            source = SessionSource.OCR_LOCAL
        )
        return reEvaluateStatus(draft, maxNodes = config.maxNodesPerDay)
    }

    private fun sanitizeBorderArtifacts(raw: String): String =
        ScheduleTableTextHeuristics.sanitizeBorderArtifacts(raw)

    private fun normalizeBrokenSlashParts(parts: List<String>, maxWeek: Int): List<String> =
        ScheduleTableTextHeuristics.normalizeBrokenSlashParts(parts, maxWeek)

    private fun stripFakeCloseBracketArtifact(afterNode: String, maxWeek: Int): String =
        ScheduleTableTextHeuristics.stripFakeCloseBracketArtifact(afterNode, maxWeek)

    private fun healBrokenBracketWeekMismatches(
        drafts: List<ParsedSessionDraft>,
        maxWeek: Int
    ): List<ParsedSessionDraft> =
        ScheduleTableTextHeuristics.healBrokenBracketWeekMismatches(drafts, maxWeek) {
            reEvaluateStatus(it)
        }

    private fun normalizeCourseNamesAcrossTable(drafts: List<ParsedSessionDraft>): List<ParsedSessionDraft> =
        ScheduleTableTextHeuristics.normalizeCourseNamesAcrossTable(drafts)

    private fun splitMultipleCoursesInCell(rawText: String, maxWeek: Int): List<String> =
        ScheduleTableTextHeuristics.splitMultipleCoursesInCell(rawText, maxWeek)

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
            val startRow = rows.minByOrNull { abs(it.topY - box.top) }?.startNode ?: 1
            val endRow = rows.minByOrNull { abs(it.bottomY - box.bottom) }?.endNode ?: startRow
            val safeStart = startRow.coerceIn(1, maxNodes)
            val safeEnd = maxOf(safeStart, endRow).coerceIn(safeStart, maxNodes)
            return safeStart to safeEnd
        }
        val start = (((box.top - headerBottomY) / unitRowHeight).toInt() + 1).coerceIn(1, maxNodes)
        val span = ((box.height / unitRowHeight).toInt()).coerceAtLeast(1)
        val end = (start + span - 1).coerceIn(start, maxNodes)
        return start to end
    }

    private fun buildColumnsFromHeaders(
        headers: List<Pair<Int, OcrTextBlock>>,
        leftBound: Float
    ): List<ColumnSlot> {
        val centers = headers.map { it.first to it.second.box.centerX }
        return centers.mapIndexed { idx, (day, cx) ->
            val minX = if (idx == 0) leftBound else (centers[idx - 1].second + cx) / 2f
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
