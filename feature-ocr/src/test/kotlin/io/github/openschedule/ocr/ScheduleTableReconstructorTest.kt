package io.github.openschedule.ocr

import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.ocr.layout.ScheduleTableReconstructor
import io.github.openschedule.ocr.parser.WeekExpressionParser
import io.github.openschedule.ocr.provider.DraftStatus
import io.github.openschedule.ocr.provider.LocalOfflineDemoOcrProvider
import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTableReconstructorTest {

    @Test
    fun `week parser handles range odd even and discrete expressions`() {
        val odd = WeekExpressionParser.parseFirst("1-7周(单) 教1-203")
        assertEquals(listOf(1, 3, 5, 7), odd?.weeks)

        val even = WeekExpressionParser.parseFirst("[2-8]双 机房402")
        assertEquals(listOf(2, 4, 6, 8), even?.weeks)

        val mixed = WeekExpressionParser.parseFirst("1,3,5-7周 明理楼")
        assertEquals(listOf(1, 3, 5, 6, 7), mixed?.weeks)
    }

    @Test
    fun `reconstructor restores columns rows multi-course cell and low confidence warning`() {
        val blocks = LocalOfflineDemoOcrProvider.sampleAcademicTableBlocks()
        val result = ScheduleTableReconstructor.reconstruct(blocks, OcrRuntimeConfig(defaultTotalWeeks = 16))

        assertTrue(result.headerDetected)
        assertTrue(result.nodeAxisDetected)
        // 1 门周一 + 2 门周三同格拆解 + 1 门周五低置信度 = 4 条排课草稿
        assertEquals(4, result.drafts.size)

        val monday = result.drafts.first { it.dayOfWeek == 1 }
        assertEquals("数据结构与算法", monday.courseName)
        assertEquals(1, monday.startNode)
        assertEquals(2, monday.endNode)
        assertEquals("明理楼B201", monday.location)
        assertEquals("张伟", monday.teacher)
        assertEquals(DraftStatus.OK, monday.status)

        val wednesday = result.drafts.filter { it.dayOfWeek == 3 }
        assertEquals(2, wednesday.size)
        assertTrue(wednesday.any { it.weeks == listOf(1, 3, 5, 7, 9, 11, 13, 15) })
        assertTrue(wednesday.any { it.weeks == listOf(2, 4, 6, 8, 10, 12, 14, 16) })

        val friday = result.drafts.first { it.dayOfWeek == 5 }
        assertEquals(DraftStatus.WARNING, friday.status)
        assertEquals((1..16).toList(), friday.weeks)

        // 验证整体平移星期列
        val shifted = ScheduleTableReconstructor.shiftAllDays(result.drafts, +1)
        assertTrue(shifted.any { it.dayOfWeek == 2 && it.courseName == "数据结构与算法" })

        // 验证转为标准 ScheduleBundle
        val bundle = ScheduleTableReconstructor.toScheduleBundle(
            result.drafts,
            ScheduleConfig(name = "OCR导入课表", startDate = "2026-09-07", totalWeeks = 16)
        )
        assertEquals(4, bundle.courses.size)
    }
}
