package io.github.openschedule.ocr

import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.ocr.layout.ScheduleTableReconstructor
import io.github.openschedule.ocr.parser.WeekExpressionParser
import io.github.openschedule.ocr.provider.DraftStatus
import io.github.openschedule.ocr.provider.NormalizedBox
import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import io.github.openschedule.ocr.provider.OcrTextBlock
import io.github.openschedule.ocr.provider.RecognizedGridCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTableReconstructorTest {

    @Test
    fun `week parser handles range odd even single segmented line-broken and ocr mistakes`() {
        val odd = WeekExpressionParser.parseFirst("1-7周(单) 教1-203")
        assertEquals(listOf(1, 3, 5, 7), odd?.weeks)

        val even = WeekExpressionParser.parseFirst("[2-8]双 机房402")
        assertEquals(listOf(2, 4, 6, 8), even?.weeks)

        val mixed = WeekExpressionParser.parseFirst("1,3,5-7周 明理楼")
        assertEquals(listOf(1, 3, 5, 6, 7), mixed?.weeks)

        val singleWeek = WeekExpressionParser.parseFirst("(5-6节)18周")
        assertEquals(listOf(18), singleWeek?.weeks)

        val segmented = WeekExpressionParser.parseFirst("(5-6节)6-8周,11-17周")
        assertEquals(listOf(6, 7, 8, 11, 12, 13, 14, 15, 16, 17), segmented?.weeks)

        val brokenLine = WeekExpressionParser.parseFirst("(1-\n2节)6-\n10周")
        assertEquals(listOf(6, 7, 8, 9, 10), brokenLine?.weeks)

        val ocrDashMistake = WeekExpressionParser.parseFirst("(1-2节)6一10周")
        assertEquals(listOf(6, 7, 8, 9, 10), ocrDashMistake?.weeks)

        val missingDashSpace = WeekExpressionParser.parseFirst("(3-4节)10 18周")
        assertEquals((10..18).toList(), missingDashSpace?.weeks)

        val emDash = WeekExpressionParser.parseFirst("10—14周")
        assertEquals(listOf(10, 11, 12, 13, 14), emDash?.weeks)

        val brokenDashNextLine = WeekExpressionParser.parseFirst("(1-2节)6\n-18周")
        assertEquals((6..18).toList(), brokenDashNextLine?.weeks)

        val gluedFourDigits = WeekExpressionParser.parseFirst("(3-4节)1018周")
        assertEquals((10..18).toList(), gluedFourDigits?.weeks)

        val gluedThreeDigits = WeekExpressionParser.parseFirst("(1-2节)618周")
        assertEquals((6..18).toList(), gluedThreeDigits?.weeks)

        val gluedTwoDigits = WeekExpressionParser.parseFirst("(3-4节)89周")
        assertEquals(listOf(8, 9), gluedTwoDigits?.weeks)

        val bracketMistakenAsOne = WeekExpressionParser.parseFirst("(3-4节110-18周")
        assertEquals((10..18).toList(), bracketMistakenAsOne?.weeks)

        val missingNodeCharPreferWeekCue = WeekExpressionParser.parseFirst("(7-8)10-18周")
        assertEquals((10..18).toList(), missingNodeCharPreferWeekCue?.weeks)
    }

    @Test
    fun `reconstructor restores columns rows multi-course cell and low confidence warning`() {
        val blocks = listOf(
            OcrTextBlock("周一", NormalizedBox(0.12f, 0.02f, 0.24f, 0.08f), 0.99f),
            OcrTextBlock("周二", NormalizedBox(0.25f, 0.02f, 0.37f, 0.08f), 0.99f),
            OcrTextBlock("周三", NormalizedBox(0.38f, 0.02f, 0.50f, 0.08f), 0.99f),
            OcrTextBlock("周四", NormalizedBox(0.51f, 0.02f, 0.63f, 0.08f), 0.99f),
            OcrTextBlock("周五", NormalizedBox(0.64f, 0.02f, 0.76f, 0.08f), 0.99f),
            OcrTextBlock("1", NormalizedBox(0.02f, 0.10f, 0.08f, 0.19f), 0.98f),
            OcrTextBlock("2", NormalizedBox(0.02f, 0.20f, 0.08f, 0.29f), 0.98f),
            OcrTextBlock("3", NormalizedBox(0.02f, 0.30f, 0.08f, 0.39f), 0.98f),
            OcrTextBlock("4", NormalizedBox(0.02f, 0.40f, 0.08f, 0.49f), 0.98f),
            OcrTextBlock("5", NormalizedBox(0.02f, 0.52f, 0.08f, 0.61f), 0.98f),
            OcrTextBlock("6", NormalizedBox(0.02f, 0.62f, 0.08f, 0.71f), 0.98f),
            OcrTextBlock("数据结构与算法", NormalizedBox(0.13f, 0.11f, 0.23f, 0.16f), 0.96f),
            OcrTextBlock("1-16周 @明理楼B201", NormalizedBox(0.13f, 0.17f, 0.23f, 0.22f), 0.93f),
            OcrTextBlock("张伟老师", NormalizedBox(0.13f, 0.23f, 0.23f, 0.27f), 0.95f),
            OcrTextBlock("计算机网络\n1-15周(单) 信息楼302 王敏", NormalizedBox(0.39f, 0.31f, 0.49f, 0.40f), 0.91f),
            OcrTextBlock("网络实验\n2-16周(双) 机房405 李强", NormalizedBox(0.39f, 0.41f, 0.49f, 0.48f), 0.89f),
            OcrTextBlock("形势与政策", NormalizedBox(0.65f, 0.53f, 0.75f, 0.59f), 0.72f),
            OcrTextBlock("大礼堂101", NormalizedBox(0.65f, 0.61f, 0.75f, 0.68f), 0.76f)
        )
        val result = ScheduleTableReconstructor.reconstruct(blocks, OcrRuntimeConfig(defaultTotalWeeks = 16))

        assertTrue(result.headerDetected)
        assertTrue(result.nodeAxisDetected)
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

        val shifted = ScheduleTableReconstructor.shiftAllDays(result.drafts, +1)
        assertTrue(shifted.any { it.dayOfWeek == 2 && it.courseName == "数据结构与算法" })

        val bundle = ScheduleTableReconstructor.toScheduleBundle(
            result.drafts,
            ScheduleConfig(name = "OCR导入课表", startDate = "2026-09-07", totalWeeks = 16)
        )
        assertEquals(4, bundle.courses.size)
    }

    @Test
    fun `reconstructFromGridCells parses sliced cells strips border pipes and reads footer`() {
        val cells = listOf(
            RecognizedGridCell(
                dayOfWeek = 1,
                startNode = 1,
                endNode = 2,
                text = "|网页设计与制作/(1-2\n节)6-18周/关山校区|软件开发实训室2\n(8605)/马欢/26区块\n链1班",
                box = NormalizedBox(0.036f, 0.064f, 0.173f, 0.237f)
            ),
            RecognizedGridCell(
                dayOfWeek = 1,
                startNode = 5,
                endNode = 6,
                text = "思想道德与法治/(5-6节)6-8周,11-17周/关山校区 思政讲堂2201/龚灿/26区块链1班\n" +
                    "生活美学创意与应用/(5-6节)9-10周/关山校区 智慧教室6301/桂道乐/26区块链1班\n" +
                    "形势与政策Ⅰ/(5-6节)18周/关山校区 思政讲堂2201/龚灿/26区块链1班",
                box = NormalizedBox(0.036f, 0.408f, 0.173f, 0.581f)
            )
        )
        val result = ScheduleTableReconstructor.reconstructFromGridCells(
            cells = cells,
            footerText = "本学期2026-08-31正式上课至2027-01-17结束，共20周。",
            config = OcrRuntimeConfig(defaultTotalWeeks = 20, maxNodesPerDay = 10)
        )
        assertEquals("2026-08-31", result.detectedStartDate)
        assertEquals(20, result.detectedTotalWeeks)
        assertEquals(4, result.drafts.size)
        val web = result.drafts.first { it.courseName == "网页设计与制作" }
        assertEquals("马欢", web.teacher)
        assertTrue(!web.location.contains("|"))
        assertEquals(listOf(18), result.drafts.first { it.courseName == "形势与政策Ⅰ" }.weeks)
    }

    @Test
    fun `reconstructFromGridCells heals broken bracket artifacts slash split and glued weeks`() {
        val cells = listOf(
            // 右括号被误识为 "/"
            RecognizedGridCell(
                dayOfWeek = 2,
                startNode = 3,
                endNode = 4,
                text = "程序设计基础/(3-4节/10-18周/关山校区 软件开发实训室3(8606)/王俊以/26区块链1班",
                box = NormalizedBox(0.17f, 0.24f, 0.31f, 0.41f)
            ),
            // 右括号缺失并误识成前导 1（与同行同名课 6-18周 交叉校验自动修复）
            RecognizedGridCell(
                dayOfWeek = 3,
                startNode = 1,
                endNode = 2,
                text = "区块链基础/(1-2节16-18周/关山校区 区块链应用实训室8405/张根/26区块链1班",
                box = NormalizedBox(0.31f, 0.06f, 0.45f, 0.24f)
            ),
            RecognizedGridCell(
                dayOfWeek = 3,
                startNode = 3,
                endNode = 4,
                text = "区块链基础/(3-4节)6-18周/关山校区 区块链应用实训室8405/张根/26区块链1班",
                box = NormalizedBox(0.31f, 0.24f, 0.45f, 0.41f)
            ),
            // 节次缺 "节" 字 + 连字符消失成 1018周 + 左侧边框竖线残留
            RecognizedGridCell(
                dayOfWeek = 5,
                startNode = 7,
                endNode = 8,
                text = "|程序设计基础/(7-8)1018周/关山校区 Android技能实训室8404/王俊以/26区块链1班",
                box = NormalizedBox(0.59f, 0.58f, 0.73f, 0.75f)
            )
        )
        val result = ScheduleTableReconstructor.reconstructFromGridCells(
            cells = cells,
            footerText = "本学期2026-08-31正式上课至2027-01-17结束，共20周。",
            config = OcrRuntimeConfig(defaultTotalWeeks = 20, maxNodesPerDay = 10)
        )
        assertEquals(4, result.drafts.size)

        val tueProg = result.drafts.first { it.dayOfWeek == 2 && it.startNode == 3 }
        assertEquals((10..18).toList(), tueProg.weeks)
        assertEquals("关山校区 软件开发实训室3(8606)", tueProg.location)
        assertEquals("王俊以", tueProg.teacher)

        val wedBlock1 = result.drafts.first { it.dayOfWeek == 3 && it.startNode == 1 }
        assertEquals((6..18).toList(), wedBlock1.weeks)

        val friProg = result.drafts.first { it.dayOfWeek == 5 && it.startNode == 7 }
        assertEquals("程序设计基础", friProg.courseName)
        assertEquals((10..18).toList(), friProg.weeks)
    }

    @Test
    fun `reconstructFromGridCells normalizes single-char ocr typos across table and guards class-as-location`() {
        val cells = listOf(
            RecognizedGridCell(
                dayOfWeek = 1,
                startNode = 1,
                endNode = 2,
                text = "阿页设计与制作/(1-2节)6-18周/关山校区 软件开发实训室2(8605)/马欢/26区块链1班",
                box = NormalizedBox(0.04f, 0.06f, 0.17f, 0.24f)
            ),
            RecognizedGridCell(
                dayOfWeek = 1,
                startNode = 3,
                endNode = 4,
                text = "网页设计与制作/(3-4节)6-18周/关山校区 软件开发实训室2(8605)/马欢/26区块链1班",
                box = NormalizedBox(0.04f, 0.24f, 0.17f, 0.41f)
            ),
            RecognizedGridCell(
                dayOfWeek = 1,
                startNode = 5,
                endNode = 6,
                text = "丢想道德与法治/(5-6节)6-8周,11-17周/关山校区 思政讲堂2201/龚灿/26区块链1班",
                box = NormalizedBox(0.04f, 0.41f, 0.17f, 0.58f)
            ),
            RecognizedGridCell(
                dayOfWeek = 4,
                startNode = 1,
                endNode = 2,
                text = "要想道德与法治/(1-2节)6-17周/关山校区 智慧教室6205/龚灿/26区块链1班",
                box = NormalizedBox(0.45f, 0.06f, 0.59f, 0.24f)
            ),
            RecognizedGridCell(
                dayOfWeek = 5,
                startNode = 3,
                endNode = 4,
                text = "计算机网络基础/(3-4节)10-18周/26区块链1班/刘海华",
                box = NormalizedBox(0.59f, 0.24f, 0.73f, 0.41f)
            )
        )
        val result = ScheduleTableReconstructor.reconstructFromGridCells(
            cells = cells,
            config = OcrRuntimeConfig(defaultTotalWeeks = 20, maxNodesPerDay = 10)
        )
        assertEquals(2, result.drafts.count { it.courseName == "网页设计与制作" })
        assertEquals(2, result.drafts.count { it.courseName == "思想道德与法治" })
        val friNet = result.drafts.first { it.dayOfWeek == 5 && it.startNode == 3 }
        assertEquals("", friNet.location)
    }

    @Test
    fun `splitMultipleCoursesInCell never steals previous course teacher tail line into next course`() {
        // 复现真实场景：第2门课斜杠缺失导致走按周次行回退拆分，严禁把上一门课尾行 "(8606)/王俊以/26区块链1班" 错切给第2门课
        val cell = RecognizedGridCell(
            dayOfWeek = 2,
            startNode = 3,
            endNode = 4,
            text = "程序设计基础/(3-4节)10-18周/\n" +
                "关山校区 软件开发实训室3\n" +
                "(8606)/王俊以/26区块链1班\n" +
                "思想道德与法治(3-4节)8-9周\n" +
                "关山校区 多教6107 龚灿",
            box = NormalizedBox(0.17f, 0.24f, 0.31f, 0.41f)
        )
        val result = ScheduleTableReconstructor.reconstructFromGridCells(
            cells = listOf(cell),
            config = OcrRuntimeConfig(defaultTotalWeeks = 20, maxNodesPerDay = 10)
        )
        assertEquals(2, result.drafts.size)
        assertTrue(result.drafts.none { it.courseName == "王俊以" })
        val prog = result.drafts.first { it.courseName == "程序设计基础" }
        assertEquals("王俊以", prog.teacher)
        assertEquals((10..18).toList(), prog.weeks)
        val ethics = result.drafts.first { it.courseName == "思想道德与法治" }
        assertEquals(listOf(8, 9), ethics.weeks)
    }

    @Test
    fun `reconstructFromGridCells fixes traditional typos unifies teachers and backfills missing unique location`() {
        val cells = listOf(
            RecognizedGridCell(
                dayOfWeek = 1,
                startNode = 5,
                endNode = 6,
                text = "思想道傅与法治/(5-6节)6-8周,11-17周/关山校区 思政讲堂2201/龚灿/26区块链1班",
                box = NormalizedBox(0.04f, 0.41f, 0.17f, 0.58f)
            ),
            RecognizedGridCell(
                dayOfWeek = 4,
                startNode = 1,
                endNode = 2,
                text = "思想道傳与法治/(1-2节)6-17周/关山校区 習慧教室6205/灿/26区块链1班",
                box = NormalizedBox(0.45f, 0.06f, 0.59f, 0.24f)
            ),
            RecognizedGridCell(
                dayOfWeek = 2,
                startNode = 1,
                endNode = 2,
                text = "程序设计基础/(1-2节)10-18周/关山校区 软件开发实兰室3(8606)/王俊以/26区块链1班",
                box = NormalizedBox(0.17f, 0.06f, 0.31f, 0.24f)
            ),
            RecognizedGridCell(
                dayOfWeek = 5,
                startNode = 5,
                endNode = 6,
                text = "程序设计基础/(5-6节)10-18周/关山校区 Android技能实训室8404/王後以/26区块链1班",
                box = NormalizedBox(0.59f, 0.41f, 0.73f, 0.58f)
            ),
            RecognizedGridCell(
                dayOfWeek = 4,
                startNode = 3,
                endNode = 4,
                text = "计算机网络基础/(3-4节)10-18周/关山校区 软件开发实训室2(8605)/刘海华/26区块链1班",
                box = NormalizedBox(0.45f, 0.24f, 0.59f, 0.41f)
            ),
            RecognizedGridCell(
                dayOfWeek = 5,
                startNode = 3,
                endNode = 4,
                text = "计算机网络基础/(3-4节)10-18周/26区块链1班/刘海华",
                box = NormalizedBox(0.59f, 0.24f, 0.73f, 0.41f)
            )
        )
        val result = ScheduleTableReconstructor.reconstructFromGridCells(
            cells = cells,
            config = OcrRuntimeConfig(defaultTotalWeeks = 20, maxNodesPerDay = 10)
        )
        val thuEthics = result.drafts.first { it.dayOfWeek == 4 && it.startNode == 1 }
        assertEquals("思想道德与法治", thuEthics.courseName)
        assertEquals("关山校区 智慧教室6205", thuEthics.location)
        assertEquals("龚灿", thuEthics.teacher)

        val tueProg = result.drafts.first { it.dayOfWeek == 2 && it.startNode == 1 }
        assertEquals("关山校区 软件开发实训室3(8606)", tueProg.location)

        val friProg = result.drafts.first { it.dayOfWeek == 5 && it.startNode == 5 }
        assertEquals("王俊以", friProg.teacher)

        val friNet = result.drafts.first { it.dayOfWeek == 5 && it.startNode == 3 }
        assertEquals("关山校区 软件开发实训室2(8605)", friNet.location)
    }

    @Test
    fun `reconstructFromGridCells converts traditional chinese to simplified and fixes tiyu typo`() {
        val cells = listOf(
            RecognizedGridCell(
                dayOfWeek = 2,
                startNode = 7,
                endNode = 8,
                text = "大學休育Ⅰ/(7-8節)7-15週/關山校區 休育場(調度)/吳鵬/26區塊鏈1班",
                box = NormalizedBox(0.17f, 0.58f, 0.31f, 0.75f)
            ),
            RecognizedGridCell(
                dayOfWeek = 3,
                startNode = 5,
                endNode = 6,
                text = "職場通用英語Ⅰ/(5-6節)6-18週/關山校區 多教6107/吳漫/26區塊鏈1班",
                box = NormalizedBox(0.31f, 0.41f, 0.45f, 0.58f)
            )
        )
        val result = ScheduleTableReconstructor.reconstructFromGridCells(
            cells = cells,
            footerText = "本學期2026-08-31正式上課至2027-01-17結束，共20週。",
            config = OcrRuntimeConfig(defaultTotalWeeks = 20, maxNodesPerDay = 10)
        )
        assertEquals("2026-08-31", result.detectedStartDate)
        assertEquals(20, result.detectedTotalWeeks)
        val pe = result.drafts.first { it.dayOfWeek == 2 }
        assertEquals("大学体育Ⅰ", pe.courseName)
        assertEquals("关山校区 体育场(调度)", pe.location)
        assertEquals("吴鹏", pe.teacher)
        assertEquals((7..15).toList(), pe.weeks)

        val eng = result.drafts.first { it.dayOfWeek == 3 }
        assertEquals("职场通用英语Ⅰ", eng.courseName)
        assertEquals("吴漫", eng.teacher)
    }
}
