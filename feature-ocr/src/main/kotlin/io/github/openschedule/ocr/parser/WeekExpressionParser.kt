package io.github.openschedule.ocr.parser

/**
 * 高校课表周次文本解析器（v2）：
 * 支持：
 * - 连续周："1-16周"、"6-18周"
 * - 单周："18周"、"第6周"
 * - 分段带多个“周”字："6-8周,11-17周"、"6-8周、11-17周"
 * - 单双周："1-15周(单)"、"2-16(双)"、"[1-8]单"
 * - 离散混合周："1,3,5-9周"
 * - 兼容 OCR 换行断词："6-\n18周"、"6-8\n周,11-17周"
 */
object WeekExpressionParser {

    data class WeekParseResult(
        val weeks: List<Int>,
        val matchedText: String,
        val remainingText: String
    )

    // 先修复被换行折断或被中文 OCR 误识为全角/破折号/汉字"一"/点/下划线/空格缺失连字符的区间
    private val ocrDashBetweenDigitsRegex = Regex("""(\d)\s*[—–－一_·=]\s*(\d)""")
    private val ocrDotDashBeforeWeekRegex = Regex("""(?<!\d)([1-2]?\d)\s*[.:'\"`]\s*([1-2]?\d)\s*周""")
    private val brokenHyphenAfterDigitRegex = Regex("""(\d)\s*[-~～至—–－_·]\s*\n+\s*(\d)""")
    private val brokenHyphenBeforeDigitRegex = Regex("""(\d)\s*\n+\s*[-~～至—–－_·]\s*(\d)""")
    private val missingDashBeforeWeekRegex = Regex("""(?<!\d)([1-2]?\d)\s+([1-2]?\d)\s*周""")
    private val bracketOnePrefixRangeRegex = Regex("""(?<!\d)1([1-2]\d)\s*[-~～至]\s*([1-2]?\d)\s*周""")
    private val gluedRangeBeforeWeekRegex = Regex("""(?<!\d)(\d{2,4})\s*周""")
    private val brokenUnitRegex = Regex("""(\d)\s*\n+\s*([周节])""")
    private val brokenCommaWeekRegex = Regex("""周\s*[,，、]\s*\n+\s*(\d)""")

    // 支持 "6-8周,11-17周"、"18周"、"1-15周(单)"、"[2-8]双"、"1,3,5-7周"
    private val weekPattern = Regex(
        """第?\s*[\[\(（]?\s*((?<!\d)\d{1,2}(?!\d)(?:\s*[-~～至]\s*(?<!\d)\d{1,2}(?!\d))?(?:\s*周?\s*[,，、]\s*(?<!\d)\d{1,2}(?!\d)(?:\s*[-~～至]\s*(?<!\d)\d{1,2}(?!\d))?)*)\s*[\]\)）]?\s*周?\s*([\(（\[]?\s*[单双]周?\s*[\)）\]]?)?"""
    )

    /** 预处理折断换行与 OCR 误识连字符，方便后续正则稳定匹配 */
    fun repairLineBreaks(text: String, maxWeek: Int = 30): String {
        var s = text.replace("\r\n", "\n")
        s = brokenHyphenAfterDigitRegex.replace(s, "$1-$2")
        s = brokenHyphenBeforeDigitRegex.replace(s, "$1-$2")
        s = ocrDashBetweenDigitsRegex.replace(s, "$1-$2")
        s = ocrDotDashBeforeWeekRegex.replace(s) { m ->
            val a = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            val b = m.groupValues[2].toIntOrNull() ?: return@replace m.value
            if (a in 1..maxWeek && b in (a + 1)..maxWeek) "$a-${b}周" else m.value
        }
        s = missingDashBeforeWeekRegex.replace(s) { m ->
            val a = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            val b = m.groupValues[2].toIntOrNull() ?: return@replace m.value
            if (a in 1..maxWeek && b in (a + 1)..maxWeek) "$a-${b}周" else m.value
        }
        // 修复右括号 ")" 被误识成 "1" 导致的 3 位起始周（如 110-18周 -> 10-18周）
        s = bracketOnePrefixRangeRegex.replace(s) { m ->
            val a = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            val b = m.groupValues[2].toIntOrNull() ?: return@replace m.value
            if (a in 1..maxWeek && b in a..maxWeek) "$a-${b}周" else m.value
        }
        // 修复连字符完全消失导致的粘连周次（仅当整串 > maxWeek，如 1018周 -> 10-18周、618周 -> 6-18周、89周 -> 8-9周）
        s = gluedRangeBeforeWeekRegex.replace(s) { m ->
            val digits = m.groupValues[1]
            val whole = digits.toIntOrNull() ?: return@replace m.value
            if (whole <= maxWeek) return@replace m.value
            val splitRange = trySplitGluedWeekRange(digits, maxWeek)
            if (splitRange != null) {
                "${splitRange.first}-${splitRange.second}周"
            } else if (digits.length == 3 && digits.startsWith("1")) {
                // 如右括号 ")" 粘连误识成 "1" 导致 "118周" -> "18周"
                val tail = digits.substring(1).toIntOrNull()
                if (tail != null && tail in 1..maxWeek) "${tail}周" else m.value
            } else {
                m.value
            }
        }
        s = brokenUnitRegex.replace(s, "$1$2")
        s = brokenCommaWeekRegex.replace(s, "周,$1")
        return s
    }

    /** 将连字符被 OCR 吞掉的超界数字串（如 1018、618、89、715）安全拆分为合法周次区间 */
    private fun trySplitGluedWeekRange(digits: String, maxWeek: Int): Pair<Int, Int>? {
        val candidates = mutableListOf<Pair<Int, Int>>()
        for (cut in 1 until digits.length) {
            val leftStr = digits.substring(0, cut)
            val rightStr = digits.substring(cut)
            if (leftStr.length > 2 || rightStr.length > 2) continue
            if (leftStr.startsWith("0") || rightStr.startsWith("0")) continue
            val a = leftStr.toIntOrNull() ?: continue
            val b = rightStr.toIntOrNull() ?: continue
            if (a in 1..maxWeek && b in (a + 1)..maxWeek) {
                candidates += a to b
            }
        }
        if (candidates.isEmpty()) return null
        // 3 位数如 "118" 容易与 ")18" 混淆：只有当存在明确非 1 开头的合理切分或跨度合理时才作为区间
        if (digits.length == 3 && digits.startsWith("1") && digits.substring(1).toIntOrNull() in 10..maxWeek) {
            // 例如 "117" -> 可能是 "11-7"(非法) 或 "1-17" 或 ")17"；如果只有 1-17 且无其他线索，优先看 2+1 不成立
            // 对于 "618"、"715"、"811"、"910" 等不以 1 开头的 3 位数，可直接精准命中唯一解
            return null
        }
        return candidates.maxByOrNull { it.second - it.first }
    }

    fun extractAll(rawText: String, maxWeek: Int = 30): List<WeekParseResult> {
        val text = repairLineBreaks(rawText, maxWeek)
        val strongResults = mutableListOf<WeekParseResult>()
        val weakResults = mutableListOf<WeekParseResult>()
        for (match in weekPattern.findAll(text)) {
            val full = match.value.trim()
            val numExpr = match.groupValues[1]
            val parityExpr = match.groupValues[2]

            val hasWeekCue = full.contains("周") || parityExpr.contains("单") || parityExpr.contains("双")
            val hasRangeCue = numExpr.contains("-") || numExpr.contains("~") || numExpr.contains("～") || numExpr.contains("至")
            if (!hasWeekCue && !hasRangeCue) continue

            // 排除诸如 "(1-2节)"、"3-4节"
            val nextIdx = match.range.last + 1
            if (nextIdx < text.length && text[nextIdx] == '节') continue
            // 排除诸如 "教1-203"、"8605"、"2026-2027"
            if (match.range.first > 0 && text[match.range.first - 1] in listOf('教', '楼', '室', 'A', 'B', 'C', 'D')) {
                continue
            }
            // 若紧邻左侧是 "(" 且右侧紧跟 "节)"，跳过
            val afterSnippet = text.substring(nextIdx.coerceAtMost(text.length), (nextIdx + 2).coerceAtMost(text.length))
            if (afterSnippet.startsWith("节")) continue

            val expanded = expandNumberExpression(numExpr, parityExpr, maxWeek)
            if (expanded.isNotEmpty()) {
                val remaining = text.replaceRange(match.range, " ").trim()
                val item = WeekParseResult(
                    weeks = expanded,
                    matchedText = full,
                    remainingText = remaining
                )
                if (hasWeekCue) strongResults += item else weakResults += item
            }
        }
        // 明确带有「周/单/双」标记的匹配永远优先，避免 "(1-2)6-18周" 漏识"节"字时误把 (1-2) 当周次
        return strongResults + weakResults
    }

    fun parseFirst(text: String, maxWeek: Int = 30): WeekParseResult? =
        extractAll(text, maxWeek).firstOrNull()

    private fun expandNumberExpression(numExpr: String, parityExpr: String, maxWeek: Int): List<Int> {
        val rawSet = linkedSetOf<Int>()
        val normalized = numExpr.replace("周", "")
        val parts = normalized.split(Regex("[,，、]"))
        for (part in parts) {
            val cleaned = part.trim()
            if (cleaned.isEmpty()) continue
            val rangeParts = cleaned.split(Regex("[-~～至]"))
            if (rangeParts.size == 2) {
                val start = rangeParts[0].trim().toIntOrNull() ?: continue
                val end = rangeParts[1].trim().toIntOrNull() ?: continue
                if (start in 1..maxWeek && end in start..maxWeek) {
                    for (w in start..end) rawSet += w
                }
            } else if (rangeParts.size == 1) {
                val single = cleaned.toIntOrNull() ?: continue
                if (single in 1..maxWeek) rawSet += single
            }
        }
        return when {
            parityExpr.contains("单") -> rawSet.filter { it % 2 == 1 }.sorted()
            parityExpr.contains("双") -> rawSet.filter { it % 2 == 0 }.sorted()
            else -> rawSet.sorted()
        }
    }
}
