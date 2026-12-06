package io.github.openschedule.ocr.layout

import io.github.openschedule.ocr.parser.ChineseTextNormalizer
import io.github.openschedule.ocr.parser.WeekExpressionParser
import io.github.openschedule.ocr.provider.ParsedSessionDraft

/**
 * 课表 OCR 文本清洗、全表课程名/教师/地点智能纠错与同格多课拆分启发式引擎（从 ScheduleTableReconstructor 拆出）
 */
internal object ScheduleTableTextHeuristics {

    private val explicitNodeRegex = Regex("""([\(\[（])?\s*第?\s*(\d{1,2})\s*[-~～]\s*(\d{1,2})\s*节\s*([\]\)）])?""")
    private val slashCourseBoundaryRegex = Regex("""[^/\n]{2,32}/\s*[\(\[（]\s*\d{1,2}\s*[-~～]\s*\d{1,2}\s*节?""")
    private val missingRightBracketLeadingOneRegex = Regex("""[\(\[（]\s*\d{1,2}\s*[-~～]\s*\d{1,2}\s*节1(\d)\s*[-~～至]\s*(\d{1,2})\s*周""")

    /** 清洗单元格黑框线残留导致的竖线/噪点符号 */
    fun sanitizeBorderArtifacts(raw: String): String =
        raw.replace(Regex("[|｜丨¦│]+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim('·', ' ')

    /** 当右括号 ")" 被 OCR 误识成 "/" 导致节次和周次被切到相邻两段时自动合回 */
    fun normalizeBrokenSlashParts(parts: List<String>, maxWeek: Int): List<String> {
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
    fun stripFakeCloseBracketArtifact(afterNode: String, maxWeek: Int): String {
        val s = afterNode.trimStart('I', 'l', '|', '｜', '丨', '}', ']', ' ')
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
    fun healBrokenBracketWeekMismatches(
        drafts: List<ParsedSessionDraft>,
        maxWeek: Int,
        reEvaluate: (ParsedSessionDraft) -> ParsedSessionDraft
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
                reEvaluate(draft.copy(weeks = candidateWeeks))
            } else {
                draft
            }
        }
    }

    /**
     * 全表课程名与地点智能纠错：
     * 1. 修正高校课表常见宋体细笔画 OCR 误识；
     * 2. 同表相似课程名自动聚类统一（长度 ≥ 4、1 字之差且教师兼容 -> 归并为高频标准名）；
     * 3. 同门课教师名聚类归一与地点缺失自动兜底补全。
     */
    fun normalizeCourseNamesAcrossTable(drafts: List<ParsedSessionDraft>): List<ParsedSessionDraft> {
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

        val locationsByCourseAndTeacher = teacherNormalized
            .filter { it.location.isNotBlank() }
            .groupBy { it.courseName.trim() to it.teacher.trim() }
            .mapValues { (_, list) -> list.map { it.location.trim() }.distinct() }

        return teacherNormalized.map { d ->
            if (d.location.isNotBlank()) return@map d
            val uniqueLocations = locationsByCourseAndTeacher[d.courseName.trim() to d.teacher.trim()].orEmpty()
            val extractedFromRaw = extractLocationFallbackFromRaw(d.rawText, d.teacher)
            val resolvedLoc = when {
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

    /** 同格多课切分：优先按斜杠课程起点 "(课程名)/(节次)" 拆分，再按独立周次行回退拆分 */
    fun splitMultipleCoursesInCell(rawText: String, maxWeek: Int): List<String> {
        val repaired = WeekExpressionParser.repairLineBreaks(rawText)

        // 1. 检测斜杠格式内是否包含 2 门及以上课程
        val singleLineMerged = repaired.replace("\n", "")
        val slashMatches = slashCourseBoundaryRegex.findAll(singleLineMerged).toList()
        if (slashMatches.size >= 2) {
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

        // 1.5 无斜杠显式节次多课切分（常见于教务网页 DOM 抓取）
        val explicitNodeMatches = explicitNodeRegex.findAll(repaired).toList()
        if (explicitNodeMatches.size >= 2) {
            val cutPoints = mutableListOf<Int>()
            for ((idx, m) in explicitNodeMatches.withIndex()) {
                if (idx == 0) {
                    cutPoints += 0
                } else {
                    val prevEnd = explicitNodeMatches[idx - 1].range.last + 1
                    val between = repaired.substring(prevEnd, m.range.first)
                    val lastBreak = maxOf(between.lastIndexOf('\n'), between.lastIndexOf(' '), between.lastIndexOf('/'))
                    val afterBreak = if (lastBreak >= 0) between.substring(lastBreak + 1).trim() else ""
                    val afterBreakIsCleanCourseName = afterBreak.length in 2..24 &&
                        !Regex("""校区|楼|教|室|厅|馆|操场|体育场|机房|实验|实训|讲堂|礼堂|阶梯|\d{3,4}""").containsMatchIn(afterBreak)
                    val startOffset = if (lastBreak >= 0 && afterBreakIsCleanCourseName) {
                        prevEnd + lastBreak + 1
                    } else {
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

        // 2. 通用换行格式：按独立周次行拆分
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

    private fun resolveCanonicalTeacher(current: String, peerTeachers: List<String>): String {
        if (peerTeachers.size <= 1) return current
        val freq = peerTeachers.groupingBy { it }.eachCount()
        if (current.length >= 3 && current[0] == current[1]) {
            val dedup = current.substring(1)
            if (freq.containsKey(dedup)) return dedup
        }
        if (current.length == 1) {
            val fullMatch = freq.entries
                .filter { it.key.length in 2..4 && (it.key.endsWith(current) || it.key.startsWith(current)) }
                .maxByOrNull { it.value }
                ?.key
            if (fullMatch != null) return fullMatch
        }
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
        loc = loc.replace(Regex("""^\d{1,2}\s*[-~～]\s*\d{1,2}\s*周?\s*"""), "")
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

    /** 处理教务 DOM 无分隔符粘连：定位紧跟 2~3 字教师名后的课程名起始偏移 */
    private fun findCourseNameStartAfterGluedTeacher(glued: String): Int {
        val knownPrefixes = listOf(
            "形势与政策", "思想道德", "劳动教育", "生活美学", "程序设计",
            "计算机网络", "网页设计", "区块链", "职场通用", "大学体育",
            "心理健康", "职业发展", "高等数学", "大学英语"
        )
        for (prefix in knownPrefixes) {
            val pos = glued.indexOf(prefix)
            if (pos in 2..4) return pos
        }
        return if (glued.length >= 7) 3 else 2
    }
}
