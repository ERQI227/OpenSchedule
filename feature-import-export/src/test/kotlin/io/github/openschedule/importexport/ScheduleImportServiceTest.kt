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

    @Test
    fun `detects and roundtrips ShiGuang full backup document with null fields and config`() {
        val fullBackupJson = """
            {
              "courses": [
                {
                  "id": "10ecd11c-ca8f-403b-9896-47df6a301d0c",
                  "name": "网页设计与制作",
                  "teacher": "马欢",
                  "position": "关山校区 软件开发实训室2（8605）",
                  "day": 1,
                  "startSection": 1,
                  "endSection": 2,
                  "color": 0,
                  "weeks": [6,7,8,9,10,11,12,13,14,15,16,17,18],
                  "isCustomTime": false,
                  "customStartTime": null,
                  "customEndTime": null,
                  "remark": null
                },
                {
                  "id": "0f77d492-6c75-455a-878b-1e412eed1ec7",
                  "name": "网页设计与制作",
                  "teacher": "马欢",
                  "position": "关山校区 软件开发实训室2（8605）",
                  "day": 1,
                  "startSection": 3,
                  "endSection": 4,
                  "color": 0,
                  "weeks": [6,7,8,9,10,11,12,13,14,15,16,17,18],
                  "isCustomTime": false,
                  "customStartTime": null,
                  "customEndTime": null,
                  "remark": null
                },
                {
                  "id": "2a0ea88b-76e3-430e-9831-f459baeaf2d3",
                  "name": "心理健康教育Ⅰ",
                  "teacher": "孟广娟",
                  "position": "关山校区 多教6107",
                  "day": 3,
                  "startSection": 7,
                  "endSection": 8,
                  "color": 8,
                  "weeks": [8,9,10,11],
                  "isCustomTime": false,
                  "customStartTime": null,
                  "customEndTime": null,
                  "remark": "26区块链1班;26软件1班;26软件2班"
                }
              ],
              "timeSlots": [
                {"number":1,"startTime":"08:00","endTime":"08:45"},
                {"number":2,"startTime":"08:55","endTime":"09:40"},
                {"number":3,"startTime":"10:00","endTime":"10:45"},
                {"number":4,"startTime":"10:55","endTime":"11:40"},
                {"number":5,"startTime":"14:00","endTime":"14:45"},
                {"number":6,"startTime":"14:55","endTime":"15:40"},
                {"number":7,"startTime":"16:00","endTime":"16:45"},
                {"number":8,"startTime":"16:55","endTime":"17:40"},
                {"number":9,"startTime":"18:30","endTime":"19:15"},
                {"number":10,"startTime":"19:25","endTime":"20:10"}
              ],
              "config": {
                "semesterStartDate": "2026-08-31",
                "semesterTotalWeeks": 20,
                "defaultClassDuration": 45,
                "defaultBreakDuration": 10,
                "firstDayOfWeek": 1
              }
            }
        """.trimIndent()

        val result = ScheduleImportService.parseAndValidate(fullBackupJson, fallback)
        assertTrue(result is ImportPreviewResult.ScheduleReady)
        val ready = result as ImportPreviewResult.ScheduleReady
        assertEquals(DetectedJsonFormat.SHIGUANG_BACKUP, ready.detectedFormat)
        assertTrue(ready.report.canImport)

        val bundle = ready.report.normalizedBundle
        assertEquals("2026-08-31", bundle.schedule.startDate)
        assertEquals(20, bundle.schedule.totalWeeks)
        assertEquals(10, bundle.schedule.maxNodesPerDay)
        assertEquals(10, bundle.timeSlots.size)
        assertEquals(2, bundle.courses.size)
        assertEquals(2, bundle.courses.first { it.name == "网页设计与制作" }.sessions.size)
        assertEquals("26区块链1班;26软件1班;26软件2班", bundle.courses.first { it.name == "心理健康教育Ⅰ" }.note)

        // 再导出为拾光完整备份包后应可再次识别通过
        val exported = ShiGuangAdapter.encodeBackupDocument(bundle)
        val roundtrip = ScheduleImportService.parseAndValidate(exported, fallback)
        assertTrue(roundtrip is ImportPreviewResult.ScheduleReady)
        assertEquals(DetectedJsonFormat.SHIGUANG_BACKUP, (roundtrip as ImportPreviewResult.ScheduleReady).detectedFormat)
    }

    @Test
    fun `roundtrips Native v1_1 json with adjustments and campus items`() {
        val original = io.github.openschedule.core.model.ScheduleBundle(
            schedule = ScheduleConfig(
                name = "2026年秋季完整备份",
                startDate = "2026-08-31",
                totalWeeks = 20,
                weekStartDay = 1,
                maxNodesPerDay = 12
            ),
            courses = emptyList(),
            adjustments = listOf(
                io.github.openschedule.core.model.ScheduleAdjustment(
                    date = "2026-10-01",
                    type = io.github.openschedule.core.model.AdjustmentType.HOLIDAY,
                    note = "国庆放假"
                ),
                io.github.openschedule.core.model.ScheduleAdjustment(
                    date = "2026-10-10",
                    type = io.github.openschedule.core.model.AdjustmentType.SWAP_DAY,
                    sourceDate = "2026-10-05",
                    sourceDayOfWeek = 1,
                    note = "国庆调休补周一"
                )
            ),
            campusItems = listOf(
                io.github.openschedule.core.model.CampusItem(
                    category = io.github.openschedule.core.model.CampusItemCategory.TODO,
                    courseName = "高等数学",
                    colorHex = "#99C8FF",
                    title = "提交第三章习题",
                    content = "学习通拍照上传",
                    dueAtMillis = 1796558400000L,
                    remindBeforeMinutes = 60,
                    isCompleted = false,
                    sourceText = "请同学们今晚20点前提交第三章习题"
                ),
                io.github.openschedule.core.model.CampusItem(
                    category = io.github.openschedule.core.model.CampusItemCategory.NOTICE,
                    title = "观影通知原文",
                    sourceText = "今晚19:30在8703教室观看影片"
                )
            ),
            courseOverrides = listOf(
                io.github.openschedule.core.model.CourseOverride(
                    date = "2026-10-12",
                    type = io.github.openschedule.core.model.CourseOverrideType.MODIFY_ONCE,
                    courseName = "高等数学",
                    targetStartNode = 1,
                    targetEndNode = 2,
                    newLocation = "教二楼305",
                    note = "临时换教室"
                )
            )
        )

        val encoded = NativeJsonCodec.encode(original)
        assertTrue(encoded.contains("\"schemaVersion\": \"1.2\""))
        assertTrue(encoded.contains("国庆调休补周一"))
        assertTrue(encoded.contains("提交第三章习题"))
        assertTrue(encoded.contains("教二楼305"))

        val parsed = ScheduleImportService.parseAndValidate(encoded, fallback)
        assertTrue(parsed is ImportPreviewResult.ScheduleReady)
        val ready = parsed as ImportPreviewResult.ScheduleReady
        assertTrue(ready.report.canImport)
        val restored = ready.report.normalizedBundle
        assertEquals(2, restored.adjustments.size)
        assertEquals("2026-10-10", restored.adjustments[1].date)
        assertEquals("2026-10-05", restored.adjustments[1].sourceDate)
        assertEquals(2, restored.campusItems.size)
        assertEquals("提交第三章习题", restored.campusItems[0].title)
        assertEquals(60, restored.campusItems[0].remindBeforeMinutes)
        assertEquals(io.github.openschedule.core.model.CampusItemCategory.NOTICE, restored.campusItems[1].category)
        assertEquals(1, restored.courseOverrides.size)
        assertEquals("教二楼305", restored.courseOverrides[0].newLocation)
    }
}
