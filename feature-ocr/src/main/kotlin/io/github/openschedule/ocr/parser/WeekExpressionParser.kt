package io.github.openschedule.ocr.parser

/**
 * 高校课表常见周次文本解析器：
 * 支持 "1-16周"、"1-15周(单)"、"2-16(双)"、"[1-8]单"、"1,3,5-9周"、"第2-14周(双周)" 等格式。
 */
object WeekExpressionParser {

    data class WeekParseResult(
        val weeks: List<Int>,
        val matchedText: String,
        val remainingText: String
    )

    private val weekPattern = Regex(
        """第?\s*[\[\(（]?\s*((?<!\d)\d{1,2}(?!\d)(?:\s*[-~～至]\s*(?<!\d)\d{1,2}(?!\d))?(?:\s*[,，、]\s*(?<!\d)\d{1,2}(?!\d)(?:\s*[-~～至]\s*(?<!\d)\d{1,2}(?!\d))?)*)\s*[\]\)）]?\s*周?\s*([\(（\[]?\s*[单双]周?\s*[\)）\]]?)?"""
    )

    /** 要求命中文本中至少带有 "周"、"单"、"双" 或连字符 "-" 区间（避免把教室号如 302 误判为周次） */
    fun extractAll(text: String, maxWeek: Int = 30): List<WeekParseResult> {
        val results = mutableListOf<WeekParseResult>()
        for (match in weekPattern.findAll(text)) {
            val full = match.value.trim()
            val numExpr = match.groupValues[1]
            val parityExpr = match.groupValues[2]

            val hasWeekCue = full.contains("周") || parityExpr.contains("单") || parityExpr.contains("双")
            val hasRangeCue = numExpr.contains("-") || numExpr.contains("~") || numExpr.contains("～") || numExpr.contains("至")
            if (!hasWeekCue && !hasRangeCue) continue
            // 排除诸如 "1-2节" 或 "教1-203"
            val nextIdx = match.range.last + 1
            if (nextIdx < text.length && text[nextIdx] == '节') continue
            if (match.range.first > 0 && text[match.range.first - 1] in listOf('教', '楼', '室', 'A', 'B', 'C', 'D')) {
                continue
            }

            val expanded = expandNumberExpression(numExpr, parityExpr, maxWeek)
            if (expanded.isNotEmpty()) {
                val remaining = text.replaceRange(match.range, " ").trim()
                results += WeekParseResult(
                    weeks = expanded,
                    matchedText = full,
                    remainingText = remaining
                )
            }
        }
        return results
    }

    fun parseFirst(text: String, maxWeek: Int = 30): WeekParseResult? =
        extractAll(text, maxWeek).firstOrNull()

    private fun expandNumberExpression(numExpr: String, parityExpr: String, maxWeek: Int): List<Int> {
        val rawSet = linkedSetOf<Int>()
        val parts = numExpr.split(Regex("[,，、]"))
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
