package io.github.openschedule.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import io.github.openschedule.ocr.layout.ScheduleTableReconstructor
import io.github.openschedule.ocr.paddle.PaddleOcrCore
import io.github.openschedule.ocr.provider.NormalizedBox
import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import io.github.openschedule.ocr.provider.RecognizedGridCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.FloatBuffer
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/**
 * 本地 JVM 端到端真图验证：直接加载真实 PP-OCRv4 ONNX 模型验证教务课表图识别精度。
 * 若运行环境缺少外部样本图路径则自动跳过，不影响开源仓库 CI。
 */
class PaddleOcrEndToEndTest {

    @Test
    fun `real timetable image recognized accurately by PP-OCRv4`() {
        val samplePath = System.getenv("OPENSCHEDULE_OCR_SAMPLE_IMAGE").orEmpty()
        val sampleImage = File(samplePath)
        val assetsDir = File("../app/src/main/assets/ocr")
        val detModel = File(assetsDir, "ch_PP-OCRv4_det_mobile.onnx")
        val recModel = File(assetsDir, "ch_PP-OCRv4_rec_mobile.onnx")
        val dictFile = File(assetsDir, "ppocr_keys_v1.txt")

        assumeTrue(
            "Skip when OPENSCHEDULE_OCR_SAMPLE_IMAGE or models absent",
            samplePath.isNotBlank() && sampleImage.exists() && detModel.exists() && recModel.exists() && dictFile.exists()
        )

        val img = ImageIO.read(sampleImage)
        val w = img.width
        val h = img.height
        val pixels = IntArray(w * h)
        img.getRGB(0, 0, w, h, pixels, 0, w)

        val grid = PaddleOcrCore.detectTableGrid(pixels, w, h)
        assertTrue("Expected table grid detected", grid != null)
        grid!!

        val dict = dictFile.readLines(Charsets.UTF_8).map { it.trimEnd('\r', '\n') }
        val env = OrtEnvironment.getEnvironment()
        val detSession = env.createSession(detModel.absolutePath, OrtSession.SessionOptions())
        val recSession = env.createSession(recModel.absolutePath, OrtSession.SessionOptions())

        try {
            val detInputName = detSession.inputNames.first()
            val recInputName = recSession.inputNames.first()

            fun runDet(px: IntArray, iw: Int, ih: Int, maxSide: Int, mergeSameLine: Boolean): List<PaddleOcrCore.IntBox> {
                val (tw, th) = PaddleOcrCore.computeDetTargetSize(iw, ih, maxSide)
                val resized = PaddleOcrCore.bilinearResizeArgb(px, iw, ih, tw, th)
                val inputData = PaddleOcrCore.buildDetInputTensor(resized, tw, th)
                OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), longArrayOf(1, 3, th.toLong(), tw.toLong())).use { tensor ->
                    detSession.run(mapOf(detInputName to tensor)).use { output ->
                        @Suppress("UNCHECKED_CAST")
                        val raw = (output[0].value as Array<Array<Array<FloatArray>>>)[0][0]
                        val flat = FloatArray(tw * th)
                        for (y in 0 until th) System.arraycopy(raw[y], 0, flat, y * tw, tw)
                        return PaddleOcrCore.extractDetBoxes(flat, tw, th, iw, ih, mergeSameLineHorizontally = mergeSameLine)
                    }
                }
            }

            fun runRec(px: IntArray, iw: Int, ih: Int, box: PaddleOcrCore.IntBox): PaddleOcrCore.RecDecodeResult {
                val cw = box.width.coerceIn(1, iw - box.left)
                val ch = box.height.coerceIn(1, ih - box.top)
                val crop = IntArray(cw * ch)
                for (y in 0 until ch) System.arraycopy(px, (box.top + y) * iw + box.left, crop, y * cw, cw)
                val recH = 48
                val recW = (cw.toFloat() * recH / ch.coerceAtLeast(1)).roundToInt().coerceIn(48, 1280)
                val resized = PaddleOcrCore.bilinearResizeArgb(crop, cw, ch, recW, recH)
                val inputData = PaddleOcrCore.buildRecInputTensor(resized, recW, recH)
                OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), longArrayOf(1, 3, recH.toLong(), recW.toLong())).use { tensor ->
                    recSession.run(mapOf(recInputName to tensor)).use { output ->
                        @Suppress("UNCHECKED_CAST")
                        val logits = (output[0].value as Array<Array<FloatArray>>)[0]
                        return PaddleOcrCore.decodeCtcGreedy(logits, dict)
                    }
                }
            }

            val cells = mutableListOf<RecognizedGridCell>()
            for ((rowIdx, rowRange) in grid.rowBounds.withIndex()) {
                val startNode = rowIdx * 2 + 1
                val endNode = rowIdx * 2 + 2
                for ((colIdx, colRange) in grid.colBounds.withIndex()) {
                    val left = (colRange.first + 3).coerceIn(0, w - 2)
                    val right = (colRange.second - 3).coerceIn(left + 1, w)
                    val top = (rowRange.first + 3).coerceIn(0, h - 2)
                    val bottom = (rowRange.second - 3).coerceIn(top + 1, h)
                    val cw = right - left
                    val ch = bottom - top
                    if (cw < 20 || ch < 16 || !PaddleOcrCore.hasTextInk(pixels, w, left, top, cw, ch)) continue

                    val (prepPx, pw, ph) = PaddleOcrCore.cropPadAndResizeArgb(pixels, w, left, top, cw, ch)
                    val boxes = runDet(prepPx, pw, ph, maxSide = 768, mergeSameLine = true)
                    val lines = boxes.map { runRec(prepPx, pw, ph, it) }.filter { it.text.isNotBlank() && it.confidence >= 0.35f }
                    val text = lines.joinToString("\n") { it.text }.trim()
                    if (text.isEmpty()) continue
                    val conf = lines.map { it.confidence }.average().toFloat()
                    cells += RecognizedGridCell(
                        dayOfWeek = colIdx + 1,
                        startNode = startNode,
                        endNode = endNode,
                        text = text,
                        box = NormalizedBox(colRange.first / w.toFloat(), rowRange.first / h.toFloat(), colRange.second / w.toFloat(), rowRange.second / h.toFloat()),
                        confidence = conf
                    )
                }
            }

            val footerH = h - grid.footerTopY
            val (fPx, fw, fh) = PaddleOcrCore.cropPadAndResizeArgb(pixels, w, 0, grid.footerTopY, w, footerH, targetMinWidth = 1280, pad = 16, stripEdgeLines = false)
            val footerText = runDet(fPx, fw, fh, maxSide = 1280, mergeSameLine = false)
                .map { runRec(fPx, fw, fh, it) }
                .filter { it.text.isNotBlank() }
                .joinToString(" ") { it.text }

            val result = ScheduleTableReconstructor.reconstructFromGridCells(
                cells = cells,
                footerText = footerText,
                config = OcrRuntimeConfig(defaultTotalWeeks = 20, maxNodesPerDay = 10)
            )

            println("=== PP-OCRv4 Footer: $footerText ===")
            println("=== PP-OCRv4 Drafts (${result.drafts.size}) ===")
            result.drafts.forEach { d ->
                println("D${d.dayOfWeek} [${d.startNode}-${d.endNode}] ${d.courseName} | 师:${d.teacher} | 地:${d.location} | 周:${d.weeks.firstOrNull()}-${d.weeks.lastOrNull()}(${d.weeks.size}) | conf=${"%.2f".format(d.confidence)}")
            }

            assertEquals("2026-08-31", result.detectedStartDate)
            assertEquals(20, result.detectedTotalWeeks)
            assertTrue("Expected >= 20 sessions", result.drafts.size >= 20)
            assertTrue("Expected 龚灿 recognized", result.drafts.any { it.teacher == "龚灿" })
            assertTrue("Expected 思想道德与法治 recognized", result.drafts.any { it.courseName == "思想道德与法治" })
        } finally {
            detSession.close()
            recSession.close()
        }
    }
}
