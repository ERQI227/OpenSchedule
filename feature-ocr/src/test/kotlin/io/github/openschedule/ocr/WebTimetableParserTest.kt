package io.github.openschedule.ocr

import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import io.github.openschedule.ocr.web.WebTimetableParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTimetableParserTest {

    @Test
    fun `parseFromDomJson parses escaped WebView payload with zero typos`() {
        val rawPayload = """
            "{\"cells\":[{\"dayOfWeek\":1,\"startNode\":5,\"endNode\":6,\"text\":\"思想道德与法治/(5-6节)6-8周,11-17周/关山校区 思政讲堂2201/龚灿/26区块链1班\\n形势与政策Ⅰ/(5-6节)18周/关山校区 思政讲堂2201/龚灿/26区块链1班\"},{\"dayOfWeek\":2,\"startNode\":1,\"endNode\":2,\"text\":\"程序设计基础/(1-2节)10-18周/关山校区 软件开发实训室3(8606)/王俊以/26区块链1班\"}],\"footerText\":\"本学期2026-08-31正式上课至2027-01-17结束，共20周。\",\"pageTitle\":\"学生个人课表\"}"
        """.trimIndent()

        val result = WebTimetableParser.parseFromDomJson(
            rawJsResult = rawPayload,
            config = OcrRuntimeConfig(defaultTotalWeeks = 20, maxNodesPerDay = 10)
        )
        assertTrue(result.isSuccess)
        val reconstructed = result.getOrThrow()
        assertEquals("2026-08-31", reconstructed.detectedStartDate)
        assertEquals(20, reconstructed.detectedTotalWeeks)
        assertEquals(3, reconstructed.drafts.size)

        val ethics = reconstructed.drafts.first { it.courseName == "思想道德与法治" }
        assertEquals("龚灿", ethics.teacher)
        assertEquals("关山校区 思政讲堂2201", ethics.location)
        assertEquals(listOf(6, 7, 8, 11, 12, 13, 14, 15, 16, 17), ethics.weeks)

        val prog = reconstructed.drafts.first { it.courseName == "程序设计基础" }
        assertEquals("王俊以", prog.teacher)
        assertEquals((10..18).toList(), prog.weeks)
    }

    @Test
    fun `parseFromDomJson surfaces friendly error when no timetable found`() {
        val errPayload = """"{\"cells\":[],\"error\":\"当前页面未找到包含星期表头的课程表\"}""""
        val result = WebTimetableParser.parseFromDomJson(errPayload)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("未找到") == true)
    }

    @Test
    fun `parseFromDomJson splits slashless multi-course cell and separates glued teacher name`() {
        val rawPayload = """
            "{\"cells\":[{\"dayOfWeek\":4,\"startNode\":1,\"endNode\":2,\"text\":\"思想道德与法治(1-2节)6-17周 关山校区智慧教室6205龚灿形势与政策Ⅰ(1-2节)18周 关山校区智慧教室6205龚灿\"},{\"dayOfWeek\":3,\"startNode\":5,\"endNode\":6,\"text\":\"职场通用英语Ⅰ(5-6节)6-18周 关山校区多教6107吴漫\"}],\"footerText\":\"本学期2026-08-31正式上课，共20周\"}"
        """.trimIndent()

        val result = WebTimetableParser.parseFromDomJson(
            rawJsResult = rawPayload,
            config = OcrRuntimeConfig(defaultTotalWeeks = 20, maxNodesPerDay = 10)
        )
        assertTrue(result.isSuccess)
        val drafts = result.getOrThrow().drafts
        assertEquals(3, drafts.size)

        val ethics = drafts.first { it.courseName == "思想道德与法治" }
        assertEquals("龚灿", ethics.teacher)
        assertEquals("关山校区智慧教室6205", ethics.location)

        val policy = drafts.first { it.courseName == "形势与政策Ⅰ" }
        assertEquals(listOf(18), policy.weeks)
        assertEquals("龚灿", policy.teacher)

        val eng = drafts.first { it.courseName == "职场通用英语Ⅰ" }
        assertEquals("吴漫", eng.teacher)
        assertEquals("关山校区多教6107", eng.location)
    }
}
