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
    // 用于识别斜杠格式课程起始边界（非重叠消耗匹配，每门课严格命中一次），如 "网页设计与制作/(1-2节)"，兼容漏识"节"字
    private val slashCourseBoundaryRegex = Regex("""[^/\n]{2,32}/\s*[\(\[（]\s*\d{1,2}\s*[-~～]\s*\d{1,2}\s*节?""")
    private val missingRightBracketLeadingOneRegex = Regex("""[\(\[（]\s*\d{1,2}\s*[-~～]\s*\d{1,2}\s*节1(\d)\s*[-~～至]\s*(\d{1,2})\s*周""")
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

    /** 清洗单元格黑框线残留导致的竖线/噪点符号 */
    private fun sanitizeBorderArtifacts(raw: String): String =
        raw.replace(Regex("[|｜丨¦│]+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim('·', ' ')

    /** 当右括号 ")" 被 OCR 误识成 "/" 导致节次和周次被切到相邻两段时自动合回 */
    private fun normalizeBrokenSlashParts(parts: List<String>, maxWeek: Int): List<String> {
        if (parts.size < 4) return parts
        val p1 = parts[1]
        val p2 = parts[2]
        val p1HasNodeOnly = explicitNodeRegex.containsMatchIn(p1) &&
            WeekExpressionParser.parseFirst(explicitNodeRegex.replaceFirst(p1, " "), maxWeek) == null
        val p2WeekMatch = WeekExpressionParser.parseFirst(p2, maxWeek)
        val p2IsWeekSegment = p2.contains("周") &&
            p2WeekMatch != null &&
            p2WeekMatch.remainingText.trim().length <= 3
        return if (p1HasNodeOnly && p2IsWeekSegment) {
            listOf(parts[0], "$p1)$p2") + parts.drop(3)
        } else {
            parts
        }
    }

    /** 清理缺失右括号时紧贴在 "节" 后的伪右括号（如 I/l/|/}）或超界前导 1（如 110-18周 -> 10-18周、17-15周 -> 7-15周） */
    private fun stripFakeCloseBracketArtifact(afterNode: String, maxWeek: Int): String {
        var s = afterNode.trimStart('I', 'l', '|', '｜', '丨', '}', ']', ' ')
        val leadingOneRange = Regex("""^1(\d{1,2})\s*[-~～至]\s*(\d{1,2})(.*)""").find(s)
        if (leadingOneRange != null) {
            val tailStart = leadingOneRange.groupValues[1].toIntOrNull()
            val fullStart = ("1" + leadingOneRange.groupValues[1]).toIntOrNull()
            val end = leadingOneRange.groupValues[2].toIntOrNull()
            if (tailStart != null && fullStart != null && end != null &&
                tailStart in 1..end && end <= maxWeek &&
                (fullStart > maxWeek || fullStart > end)
            ) {
                return "${tailStart}-${end}${leadingOneRange.groupValues[3]}"
            }
        }
        val leadingOneSingle = Regex("""^1(\d{2})\s*周(.*)$""").find(s)
        if (leadingOneSingle != null) {
            val tail = leadingOneSingle.groupValues[1].toIntOrNull()
            if (tail != null && tail in 1..maxWeek) {
                return "${tail}周${leadingOneSingle.groupValues[2]}"
            }
        }
        return s
    }

    /**
     * 温和后置校验：若某条草稿原始文本出现 "(x-y节16-18周"（有左括号无右括号且紧跟 1），
     * 而本课表同名课程的其余正常节次恰好是去掉该 1 后的周次（如 6..18周），则安全还原。
     */
    private fun healBrokenBracketWeekMismatches(
        drafts: List<ParsedSessionDraft>,
        maxWeek: Int
    ): List<ParsedSessionDraft> {
        if (drafts.size < 2) return drafts
        val weeksByCourseName = drafts.groupBy { it.courseName.trim() }
        return drafts.map { draft ->
            val repairedRaw = WeekExpressionParser.repairLineBreaks(draft.rawText, maxWeek).replace("\n", "")
            val m = missingRightBracketLeadingOneRegex.find(repairedRaw) ?: return@map draft
            val altStart = m.groupValues[1].toIntOrNull() ?: return@map draft
            val end = m.groupValues[2].toIntOrNull() ?: return@map draft
            if (altStart !in 1..end || end > maxWeek) return@map draft
            val candidateWeeks = (altStart..end).toList()
            val peers = weeksByCourseName[draft.courseName.trim()].orEmpty()
            val hasMatchingPeer = peers.any { peer -> peer.draftId != draft.draftId && peer.weeks == candidateWeeks }
            if (hasMatchingPeer) {
                reEvaluateStatus(draft.copy(weeks = candidateWeeks))
            } else {
                draft
            }
        }
    }

    /**
     * 全表课程名与地点智能纠错：
     * 1. 修正高校课表常见宋体细笔画 OCR 误识（如 丢/要/更想道德与法治 -> 思想道德与法治、阿页设计与制作 -> 网页设计与制作）；
     * 2. 同表相似课程名自动聚类统一：若两门课名长度 ≥ 4、仅 1 字之差且授课教师一致（或一方为空），自动归并为高频标准名，
     *    既修正偶发单字错别字，又保证同门课合并为一课一色。
     */
    private fun normalizeCourseNamesAcrossTable(drafts: List<ParsedSessionDraft>): List<ParsedSessionDraft> {
        if (drafts.isEmpty()) return drafts

        val typoNormalized = drafts.map { d ->
            val fixedName = fixCommonCourseNameTypos(d.courseName)
            val fixedLocation = fixCommonLocationTypos(d.location)
            if (fixedName != d.courseName || fixedLocation != d.location) {
                d.copy(courseName = fixedName, location = fixedLocation)
            } else {
                d
            }
        }

        // 统计每个课程名的出现频次
        val freqByName = typoNormalized.groupingBy { it.courseName.trim() }.eachCount()
        val canonicalNames = freqByName.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key.length })
            .map { it.key }

        val representativeTeachers = typoNormalized
            .groupBy { it.courseName.trim() }
            .mapValues { (_, list) -> list.map { it.teacher.trim() }.filter { it.isNotBlank() }.toSet() }

        val mergedNameMap = mutableMapOf<String, String>()
        for (name in canonicalNames) {
            if (name.length < 4) {
                mergedNameMap[name] = name
                continue
            }
            val existingCanonical = mergedNameMap.values.distinct().firstOrNull { target ->
                target.length == name.length &&
                    hammingDistance(target, name) == 1 &&
                    teachersCompatible(
                        representativeTeachers[target].orEmpty(),
                        representativeTeachers[name].orEmpty()
                    )
            }
            mergedNameMap[name] = existingCanonical ?: name
        }

        val nameMerged = typoNormalized.map { d ->
            val resolvedName = mergedNameMap[d.courseName.trim()] ?: d.courseName
            if (resolvedName != d.courseName) d.copy(courseName = resolvedName) else d
        }

        // 同门课教师名聚类归一（如 "王後以" -> "王俊以"、"灿" -> "龚灿"）
        val teachersByCourse = nameMerged.groupBy { it.courseName.trim() }
        val teacherNormalized = nameMerged.map { d ->
            val t = d.teacher.trim()
            if (t.isEmpty()) return@map d
            val peerTeachers = teachersByCourse[d.courseName.trim()].orEmpty()
                .map { it.teacher.trim() }
                .filter { it.isNotBlank() }
            val resolvedTeacher = resolveCanonicalTeacher(t, peerTeachers)
            if (resolvedTeacher != t) d.copy(teacher = resolvedTeacher) else d
        }

        // 同门课地点缺失兜底：先尝试从 rawText 提取含校区/教室关键词的片段，若仍为空且同课同教师其余节次地点唯一则自动补全
        val locationsByCourseAndTeacher = teacherNormalized
            .filter { it.location.isNotBlank() }
            .groupBy { it.courseName.trim() to it.teacher.trim() }
            .mapValues { (_, list) -> list.map { it.location.trim() }.distinct() }

        return teacherNormalized.map { d ->
            if (d.location.isNotBlank()) return@map d
            val uniqueLocations = locationsByCourseAndTeacher[d.courseName.trim() to d.teacher.trim()].orEmpty()
            val extractedFromRaw = extractLocationFallbackFromRaw(d.rawText, d.teacher)
            val resolvedLoc = when {
                // 若同课同教师其余节次教室唯一，且原文捞出的片段含相同房间号或本身带噪点，直接复用干净标准地点
                uniqueLocations.size == 1 && (extractedFromRaw.isBlank() || sharesRoomDigits(extractedFromRaw, uniqueLocations.first())) ->
                    uniqueLocations.first()
                extractedFromRaw.isNotBlank() ->
                    fixCommonLocationTypos(extractedFromRaw)
                uniqueLocations.size == 1 ->
                    uniqueLocations.first()
                else -> ""
            }
            if (resolvedLoc.isNotBlank()) d.copy(location = resolvedLoc) else d
        }
    }

    private fun resolveCanonicalTeacher(current: String, peerTeachers: List<String>): String {
        if (peerTeachers.size <= 1) return current
        val freq = peerTeachers.groupingBy { it }.eachCount()
        // 0. 修复行首粘连导致的叠字姓氏（如 "刘刘海华" -> "刘海华"）
        if (current.length >= 3 && current[0] == current[1]) {
            val dedup = current.substring(1)
            if (freq.containsKey(dedup)) return dedup
        }
        // 1. 若当前教师名仅 1 字且同门课有 2~4 字完整姓名以其结尾（如 "灿" -> "龚灿"），优先补全为完整姓名
        if (current.length == 1) {
            val fullMatch = freq.entries
                .filter { it.key.length in 2..4 && (it.key.endsWith(current) || it.key.startsWith(current)) }
                .maxByOrNull { it.value }
                ?.key
            if (fullMatch != null) return fullMatch
        }
        // 2. 若同门课有长度相同、仅 1 字形近差异且频次不低于当前（或常见标准名）的教师名，统一归并（如 "王后以"/"粪灿" -> "王俊以"/"龚灿"）
        val similarCandidates = freq.entries
            .filter { it.key.length == current.length && hammingDistance(it.key, current) <= 1 }
        val preferred = similarCandidates
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenByDescending { if (it.key.any { ch -> ch in "后後習傅蘭粪莲" }) 0 else 1 }
                    .thenBy { it.key }
            )
            .firstOrNull()
            ?.key
        return preferred ?: current
    }

    private fun extractLocationFallbackFromRaw(rawText: String, teacher: String): String {
        val compact = ChineseTextNormalizer.toSimplified(rawText).replace("\n", "")
        val match = Regex("""[^\s/]*(?:校区|楼|教|室|厅|馆|操场|体育场|机房|实验|实训|讲堂|礼堂|阶梯)[^/]*""").find(compact)
            ?: return ""
        var loc = sanitizeBorderArtifacts(match.value)
        // 清理粘连在地点开头的残余周次数字（如 "10-18关山校区..."）
        loc = loc.replace(Regex("""^\d{1,2}\s*[-~～]\s*\d{1,2}\s*周?\s*"""), "")
        // 清理粘连在地点末尾的教师姓名或其后两字（如 "...(8605)海华"）
        val t = teacher.trim()
        if (t.length >= 2) {
            loc = loc.removeSuffix(t)
            if (t.length >= 3) {
                loc = loc.removeSuffix(t.takeLast(2))
            }
        }
        return loc.trim()
    }

    private fun sharesRoomDigits(a: String, b: String): Boolean {
        val digitsA = Regex("""\d{3,4}""").findAll(a).map { it.value }.toSet()
        if (digitsA.isEmpty()) return true
        val digitsB = Regex("""\d{3,4}""").findAll(b).map { it.value }.toSet()
        return digitsA.any { it in digitsB }
    }

    private fun fixCommonCourseNameTypos(raw: String): String =
        ChineseTextNormalizer.fixCommonCourseAndLocationTypos(raw)

    private fun fixCommonLocationTypos(raw: String): String =
        ChineseTextNormalizer.fixCommonCourseAndLocationTypos(raw)

    private fun hammingDistance(a: String, b: String): Int {
        if (a.length != b.length) return Int.MAX_VALUE
        var diff = 0
        for (i in a.indices) {
            if (a[i] != b[i]) diff++
        }
        return diff
    }

    private fun teachersCompatible(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return true
        return a.any { ta -> b.any { tb -> ta == tb || (ta.length >= 2 && tb.length >= 2 && ta.first() == tb.first()) } }
    }

    /** 同格多课切分：优先按斜杠课程起点 "(课程名)/(节次)" 拆分，再按独立周次行回退拆分 */
    private fun splitMultipleCoursesInCell(rawText: String, maxWeek: Int): List<String> {
        val repaired = WeekExpressionParser.repairLineBreaks(rawText)

        // 1. 检测斜杠格式内是否包含 2 门及以上课程（如周一第 3 大节 3 门课）
        val singleLineMerged = repaired.replace("\n", "")
        val slashMatches = slashCourseBoundaryRegex.findAll(singleLineMerged).toList()
        if (slashMatches.size >= 2) {
            // 若在行级有明确的 "/(节次)" 起点，优先按行拆分保留课程名完整性
            val lines = repaired.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val brokenNodeEndRegex = Regex("""/\s*[\(\[（]?\s*\d{1,2}\s*[-~～]?\s*$""")
            val brokenNodeContRegex = Regex("""^\d{0,2}\s*节[\)\]）]?""")
            val startLineIndices = lines.mapIndexedNotNull { idx, line ->
                val directMatch = line.contains("/") && explicitNodeRegex.containsMatchIn(line)
                val brokenAcrossLines = brokenNodeEndRegex.containsMatchIn(line) &&
                    idx + 1 < lines.size && brokenNodeContRegex.containsMatchIn(lines[idx + 1])
                if (directMatch || brokenAcrossLines) idx else null
            }
            if (startLineIndices.size >= 2) {
                val segs = mutableListOf<String>()
                for (i in startLineIndices.indices) {
                    val from = startLineIndices[i]
                    val to = startLineIndices.getOrElse(i + 1) { lines.size }
                    if (from < to) {
                        segs += lines.subList(from, to).joinToString("\n")
                    }
                }
                if (segs.size >= 2) return segs
            }

            // 退化为按正则边界切分（针对被压成一行时）
            val cutPoints = slashMatches.map { it.range.first }
            val segs = mutableListOf<String>()
            for (i in cutPoints.indices) {
                val from = cutPoints[i]
                val to = cutPoints.getOrElse(i + 1) { singleLineMerged.length }
                val chunk = singleLineMerged.substring(from, to).trim()
                if (chunk.isNotEmpty()) segs += chunk
            }
            if (segs.size >= 2) return segs
        }

        // 1.5 无斜杠显式节次多课切分（常见于教务网页 DOM 抓取：如 "思想道德与法治(1-2节)6-17周 ... 形势与政策Ⅰ(1-2节)18周 ..."）
        val explicitNodeMatches = explicitNodeRegex.findAll(repaired).toList()
        if (explicitNodeMatches.size >= 2) {
            val cutPoints = mutableListOf<Int>()
            for ((idx, m) in explicitNodeMatches.withIndex()) {
                if (idx == 0) {
                    cutPoints += 0
                } else {
                    val prevEnd = explicitNodeMatches[idx - 1].range.last + 1
                    val between = repaired.substring(prevEnd, m.range.first)
                    // 优先在换行或空格后寻找本门课程名的起点，若与上一门课教师名粘连则回溯取末尾中文课程名
                    val lastBreak = maxOf(between.lastIndexOf('\n'), between.lastIndexOf(' '), between.lastIndexOf('/'))
                    val afterBreak = if (lastBreak >= 0) between.substring(lastBreak + 1).trim() else ""
                    val afterBreakIsCleanCourseName = afterBreak.length in 2..24 &&
                        !Regex("""校区|楼|教|室|厅|馆|操场|体育场|机房|实验|实训|讲堂|礼堂|阶梯|\d{3,4}""").containsMatchIn(afterBreak)
                    val startOffset = if (lastBreak >= 0 && afterBreakIsCleanCourseName) {
                        prevEnd + lastBreak + 1
                    } else {
                        // 粘连如 "关山校区智慧教室6205龚灿形势与政策Ⅰ" 或 "刘海华劳动教育Ⅰ"：在紧邻节次前的纯汉字串中跳过前 2~3 字教师名
                        val tailName = Regex("""([\u4e00-\u9fa5A-Za-z0-9ⅠⅡⅢⅣⅤ]+)$""").find(between)
                        val pureTail = Regex("""([\u4e00-\u9fa5ⅠⅡⅢⅣⅤ]+)$""").find(between)
                        val chosenTail = if (pureTail != null && pureTail.value.length >= 5) pureTail else tailName
                        if (chosenTail != null && chosenTail.value.length >= 6) {
                            val skipTeacher = findCourseNameStartAfterGluedTeacher(chosenTail.value)
                            prevEnd + chosenTail.range.first + skipTeacher
                        } else if (chosenTail != null) {
                            prevEnd + chosenTail.range.first
                        } else {
                            m.range.first
                        }
                    }
                    if (startOffset > cutPoints.last() && startOffset < repaired.length) {
                        cutPoints += startOffset
                    }
                }
            }
            if (cutPoints.size >= 2) {
                val segs = mutableListOf<String>()
                for (i in cutPoints.indices) {
                    val from = cutPoints[i]
                    val to = cutPoints.getOrElse(i + 1) { repaired.length }
                    val chunk = repaired.substring(from, to).trim()
                    if (chunk.isNotEmpty()) segs += chunk
                }
                if (segs.size >= 2) return segs
            }
        }

        // 2. 通用换行格式：按独立周次行拆分（严防把上一门课尾行如 "(8606)/王俊以/26区块链1班" 错切给下一门课）
        val lines = repaired.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size <= 1) return listOf(repaired)

        val weekLineIndices = lines.mapIndexedNotNull { idx, line ->
            if (WeekExpressionParser.parseFirst(line, maxWeek.coerceAtLeast(25)) != null) idx else null
        }
        if (weekLineIndices.size <= 1) return listOf(repaired)

        val segments = mutableListOf<String>()
        var cursor = 0
        for (i in 1 until weekLineIndices.size) {
            val nextWeekLine = weekLineIndices[i]
            val lineText = lines[nextWeekLine]
            val prevLine = lines.getOrNull(nextWeekLine - 1).orEmpty()

            // 判断 nextWeekLine 本身是否已自带课程名（如 "思想道德与法治/(3-4节)8-9周" 或 "高等数学 1-16周"）
            val weekMatchOnLine = WeekExpressionParser.parseFirst(lineText, maxWeek.coerceAtLeast(25))
            val textBeforeWeek = if (weekMatchOnLine != null) {
                val idx = lineText.indexOf(weekMatchOnLine.matchedText)
                if (idx > 0) lineText.substring(0, idx) else ""
            } else {
                ""
            }
            val lineAlreadyHasCourseName =
                Regex("""[\u4e00-\u9fa5]{2,}""").containsMatchIn(textBeforeWeek.replace(Regex("""[\(\[（]?\d{1,2}[-~～]\d{1,2}节?[\)\]）]?"""), "")) ||
                    (lineText.contains("/") && Regex("""^[^/]*[\u4e00-\u9fa5]{2,}[^/]*/""").containsMatchIn(lineText))

            // 判断上一行是否明显是上一门课的收尾信息（含斜杠/教学班/教室/纯数字括号等），绝不能切给下一门课
            val prevLooksLikePreviousCourseTail =
                prevLine.contains("/") ||
                    prevLine.endsWith("班") ||
                    Regex("""校区|楼|教|室|厅|馆|操场|体育场|机房|实验|实训|讲堂|礼堂|阶梯""").containsMatchIn(prevLine) ||
                    Regex("""^[\(\[（]?\d{3,4}[\)\]）]?""").containsMatchIn(prevLine)

            val cutAt = if (lineAlreadyHasCourseName || prevLooksLikePreviousCourseTail) {
                nextWeekLine
            } else {
                (nextWeekLine - 1).coerceAtLeast(weekLineIndices[i - 1] + 1)
            }
            if (cutAt in (cursor + 1) until lines.size) {
                segments += lines.subList(cursor, cutAt).joinToString("\n")
                cursor = cutAt
            }
        }
        if (cursor < lines.size) {
            segments += lines.subList(cursor, lines.size).joinToString("\n")
        }
        return segments.ifEmpty { listOf(repaired) }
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

    /** 处理教务 DOM 无分隔符粘连（如 "龚灿形势与政策Ⅰ"、"刘海华劳动教育Ⅰ"）：定位紧跟 2~3 字教师名后的课程名起始偏移 */
    private fun findCourseNameStartAfterGluedTeacher(glued: String): Int {
        val knownPrefixes = listOf("形势与政策", "思想道德", "劳动教育", "生活美学", "程序设计", "计算机网络", "网页设计", "区块链", "职场通用", "大学体育", "心理健康", "职业发展", "高等数学", "大学英语")
        for (prefix in knownPrefixes) {
            val pos = glued.indexOf(prefix)
            if (pos in 2..4) return pos
        }
        // 兜底：若长度 >= 6，按常见 2~3 字中文姓名跳过（优先 3 字若剩余 >= 4）
        return if (glued.length >= 7) 3 else 2
    }
}
