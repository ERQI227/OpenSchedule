package io.github.openschedule.importexport

import io.github.openschedule.core.model.ScheduleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleImportServiceTest {

    private val fallback = ScheduleConfig(
        name = "拾光导入课表",
        startDate = "2026-09-07",
        totalWeeks = 18,
        maxNodesPerDay = 12
    )

    @Test
    fun `detects and roundtrips ShiGuang courses with aggregation and custom time`() {
        val shiguangJson = """
            [
              {
                "name": "数据结构与算法",
                "teacher": "张伟",
                "position": "明理楼B201",
                "day": 1,
                "startSection": 1,
                "endSection": 2,
                "weeks": [1, 2, 3, 4, 5, 6, 7, 8],
                "isCustomTime": false
              },
              {
                "name": "数据结构与算法",
                "teacher": "李明",
                "position": "信息机房402",
                "day": 3,
                "weeks": [2, 4, 6, 8],
                "isCustomTime": true,
                "customStartTime": "18:30",
                "customEndTime": "20:15"
              }
            ]
        """.trimIndent()

        val result = ScheduleImportService.parseAndValidate(shiguangJson, fallback)
        assertTrue(result is ImportPreviewResult.ScheduleReady)
        val ready = result as ImportPreviewResult.ScheduleReady
        assertEquals(DetectedJsonFormat.SHIGUANG_COURSES, ready.detectedFormat)
        assertTrue(ready.report.canImport)

        val bundle = ready.report.normalizedBundle
        assertEquals(1, bundle.courses.size)
        assertEquals(2, bundle.courses.first().sessions.size)
        assertTrue(bundle.courses.first().sessions[1].isCustomTime)
        assertEquals("18:30", bundle.courses.first().sessions[1].customStartTime)

        // 再导出为拾光格式后可再次无损解析
        val exported = ShiGuangAdapter.encodeCourses(bundle)
        val roundtrip = ScheduleImportService.parseAndValidate(exported, fallback)
        assertTrue(roundtrip is ImportPreviewResult.ScheduleReady)
        assertEquals(2, (roundtrip as ImportPreviewResult.ScheduleReady).report.normalizedBundle.courses.first().sessions.size)
    }

    @Test
    fun `detects and roundtrips Native v1 json`() {
        val nativeJson = """
            {
              "schemaVersion": "1.0",
              "schedule": {
                "name": "2026年秋季学期",
                "startDate": "2026-09-07",
                "totalWeeks": 18,
                "weekStartDay": 1,
                "maxNodesPerDay": 12
              },
              "timeSlots": [
                { "node": 1, "startTime": "08:00", "endTime": "08:45" },
                { "node": 2, "startTime": "08:55", "endTime": "09:40" }
              ],
              "courses": [
                {
                  "courseId": "cs-101",
                  "name": "操作系统",
                  "teacher": "王教授",
                  "color": "#3B82F6",
                  "sessions": [
                    {
                      "dayOfWeek": 2,
                      "startNode": 1,
                      "endNode": 2,
                      "weeks": [1, 3, 5, 7],
                      "location": "教1-305"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = ScheduleImportService.parseAndValidate(nativeJson, fallback)
        assertTrue(parsed is ImportPreviewResult.ScheduleReady)
        val ready = parsed as ImportPreviewResult.ScheduleReady
        assertEquals(DetectedJsonFormat.NATIVE_V1, ready.detectedFormat)
        assertTrue(ready.report.canImport)

        val reEncoded = NativeJsonCodec.encode(ready.report.normalizedBundle)
        val secondPass = ScheduleImportService.parseAndValidate(reEncoded, fallback)
        assertTrue(secondPass is ImportPreviewResult.ScheduleReady)
    }

    @Test
    fun `rejects unsupported major version and syntax error`() {
        val higherVersion = """
            {
              "schemaVersion": "2.0",
              "schedule": { "name": "未来版本", "startDate": "2026-09-07", "totalWeeks": 16, "maxNodesPerDay": 12 },
              "courses": []
            }
        """.trimIndent()
        val failedVersion = ScheduleImportService.parseAndValidate(higherVersion, fallback)
        assertTrue(failedVersion is ImportPreviewResult.Failed)

        val brokenSyntax = "{ broken json"
        val failedSyntax = ScheduleImportService.parseAndValidate(brokenSyntax, fallback)
        assertTrue(failedSyntax is ImportPreviewResult.Failed)
    }

    @Test
    fun `detects ShiGuang time slots array`() {
        val slotsJson = """
            [
              { "number": 1, "startTime": "08:00", "endTime": "08:45" },
              { "number": 2, "startTime": "08:55", "endTime": "09:40" }
            ]
        """.trimIndent()
        val parsed = ScheduleImportService.parseAndValidate(slotsJson, fallback)
        assertTrue(parsed is ImportPreviewResult.TimeSlotsReady)
        assertEquals(2, (parsed as ImportPreviewResult.TimeSlotsReady).timeSlots.size)
    }
}
