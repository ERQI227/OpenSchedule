package io.github.openschedule.importexport

import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleDateResolver
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 标准 RFC 5545 (.ics / iCalendar) 课表导出器：
 * - 按学期真实自然日展开全部课程，自动应用「放假停课」与「调休补课」规则；
 * - 兼容 Android 系统日历、iOS 日历、Google Calendar、Outlook 及手表同步；
 * - 支持附带课前 VALARM 提醒（分钟数 <= 0 时不附带闹钟）。
 */
object IcsExporter {

    private val dtLocalFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val dtUtcFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

    data class ExportResult(
        val content: String,
        val eventCount: Int
    )

    fun export(
        bundle: ScheduleBundle,
        alarmMinutesBefore: Int = 15,
        timeZoneId: String = "Asia/Shanghai",
        dtStampInstant: Instant = Instant.now()
    ): ExportResult {
        val totalWeeks = bundle.schedule.totalWeeks.coerceIn(1, 30)
        val firstDay = ScheduleDateResolver.dateForWeekAndDay(
            bundle.schedule.copy(weekStartDay = 1),
            week = 1,
            dayOfWeek = 1
        ) ?: LocalDate.now()
        val lastDay = firstDay.plusDays(totalWeeks * 7L - 1L)
        val dtStamp = dtUtcFmt.format(dtStampInstant)

        val sb = StringBuilder()
        fun line(text: String) {
            sb.append(text).append("\r\n")
        }

        line("BEGIN:VCALENDAR")
        line("VERSION:2.0")
        line("PRODID:-//OpenSchedule//简时课表//CN")
        line("CALSCALE:GREGORIAN")
        line("METHOD:PUBLISH")
        line("X-WR-CALNAME:${escapeText(bundle.schedule.name)}")
        line("X-WR-TIMEZONE:$timeZoneId")
        if (timeZoneId == "Asia/Shanghai") {
            line("BEGIN:VTIMEZONE")
            line("TZID:Asia/Shanghai")
            line("BEGIN:STANDARD")
            line("DTSTART:19700101T000000")
            line("TZOFFSETFROM:+0800")
            line("TZOFFSETTO:+0800")
            line("TZNAME:CST")
            line("END:STANDARD")
            line("END:VTIMEZONE")
        }

        var eventCount = 0
        var cursor = firstDay
        while (!cursor.isAfter(lastDay)) {
            val resolvedDay = ScheduleDateResolver.resolveDay(bundle, cursor)
            if (!resolvedDay.isHoliday) {
                val items = ScheduleDateResolver.activeSessionsForDate(bundle, cursor)
                items.forEachIndexed { idx, item ->
                    val startDt = LocalDateTime.of(cursor, item.startTime)
                    val endDt = if (item.endTime.isAfter(item.startTime)) {
                        LocalDateTime.of(cursor, item.endTime)
                    } else {
                        startDt.plusMinutes(45)
                    }

                    val uidSeed = "${bundle.schedule.id}-${cursor}-${item.course.id}-${item.session.id}-$idx"
                    val description = buildString {
                        append("节次：${item.session.timeLabel()}")
                        if (item.teacher.isNotBlank()) append("\n教师：${item.teacher}")
                        if (item.course.note.isNotBlank()) append("\n备注：${item.course.note}")
                        resolvedDay.detailLabel?.let { append("\n调休：$it") }
                    }

                    line("BEGIN:VEVENT")
                    line("UID:openschedule-$uidSeed@openschedule.local")
                    line("DTSTAMP:$dtStamp")
                    line("DTSTART;TZID=$timeZoneId:${startDt.format(dtLocalFmt)}")
                    line("DTEND;TZID=$timeZoneId:${endDt.format(dtLocalFmt)}")
                    line("SUMMARY:${escapeText(item.course.name)}")
                    if (item.location.isNotBlank()) {
                        line("LOCATION:${escapeText(item.location)}")
                    }
                    line("DESCRIPTION:${escapeText(description)}")
                    if (alarmMinutesBefore > 0) {
                        line("BEGIN:VALARM")
                        line("ACTION:DISPLAY")
                        line("DESCRIPTION:${escapeText("即将上课：${item.course.name}")}")
                        line("TRIGGER:-PT${alarmMinutesBefore}M")
                        line("END:VALARM")
                    }
                    line("END:VEVENT")
                    eventCount++
                }
            }
            cursor = cursor.plusDays(1)
        }

        line("END:VCALENDAR")
        return ExportResult(content = sb.toString(), eventCount = eventCount)
    }

    private fun escapeText(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace(",", "\\,")
        .replace(";", "\\;")
}
