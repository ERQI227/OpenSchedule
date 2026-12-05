package io.github.openschedule.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import io.github.openschedule.ocr.paddle.PaddleOcrCore
import io.github.openschedule.ocr.provider.NormalizedBox
import io.github.openschedule.ocr.provider.OcrRawOutput
import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import io.github.openschedule.ocr.provider.OcrTextBlock
import io.github.openschedule.ocr.provider.PreprocessedImageInput
import io.github.openschedule.ocr.provider.RecognizedGridCell
import io.github.openschedule.ocr.provider.ScheduleOcrProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/**
 * 端侧纯本地离线中文 OCR 引擎 v3（PaddleOCR PP-OCRv4 Mobile + ONNX Runtime）：
 * - 100% 离线推理、零 OpenCV 依赖、原生 6623 字简体中文专用模型，大幅提升密排小号宋体与生僻教师姓氏识别准确率；
 * - 有框教务课表自动通过像素投影精准切格（跳过空白格），格内使用 PP-OCRv4 Det + Rec 逐行识别；
 * - 无框彩色卡片课表自动回退为整图 PP-OCRv4 Det + Rec 识别。
 */
class PaddleOcrOnnxProvider(
    private val context: Context
) : ScheduleOcrProvider {
    override val id: String = "paddle_ppocrv4_onnx_offline"
    override val displayName: String = "端侧离线 OCR（PP-OCRv4 简体中文专用）"

    private data class LoadedModels(
        val env: OrtEnvironment,
        val detSession: OrtSession,
        val recSession: OrtSession,
        val detInputName: String,
        val recInputName: String,
        val dictionary: List<String>
    )

    @Volatile
    private var loadedModels: LoadedModels? = null

    private fun ensureLoaded(): LoadedModels {
        loadedModels?.let { return it }
        synchronized(this) {
            loadedModels?.let { return it }
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val detFile = ensureAssetCopied("ocr/ch_PP-OCRv4_det_mobile.onnx")
            val recFile = ensureAssetCopied("ocr/ch_PP-OCRv4_rec_mobile.onnx")
            val detSession = env.createSession(detFile.absolutePath, opts)
            val recSession = env.createSession(recFile.absolutePath, opts)
            val dictionary = context.assets.open("ocr/ppocr_keys_v1.txt").bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readLines().map { it.trimEnd('\r', '\n') }
            }
            val loaded = LoadedModels(
                env = env,
                detSession = detSession,
                recSession = recSession,
                detInputName = detSession.inputNames.first(),
                recInputName = recSession.inputNames.first(),
                dictionary = dictionary
            )
            loadedModels = loaded
            return loaded
        }
    }

    /** 将 assets 中的 ONNX 模型拷贝到 app 私有缓存目录，供 ONNX Runtime mmap 快速加载 */
    private fun ensureAssetCopied(assetPath: String): File {
        val outFile = File(context.noBackupFilesDir, assetPath)
        if (outFile.exists() && outFile.length() > 1024L) return outFile
        outFile.parentFile?.mkdirs()
        val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
        context.assets.open(assetPath).use { input ->
            tmpFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        if (outFile.exists()) outFile.delete()
        tmpFile.renameTo(outFile)
        return outFile
    }

    override suspend fun recognize(
        image: PreprocessedImageInput,
        config: OcrRuntimeConfig
    ): Result<OcrRawOutput> = withContext(Dispatchers.Default) {
        if (image.jpegBytes.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("请先选择一张清晰的课表截图"))
        }

        runCatching {
            val models = ensureLoaded()
            val decoded = BitmapFactory.decodeByteArray(image.jpegBytes, 0, image.jpegBytes.size)
                ?: error("无法解码所选图片，请更换清晰的 PNG/JPG 截图")

            try {
                val w = decoded.width
                val h = decoded.height
                val pixels = IntArray(w * h)
                decoded.getPixels(pixels, 0, w, 0, 0, w, h)

                val grid = PaddleOcrCore.detectTableGrid(pixels, w, h)
                if (grid != null) {
                    val gridOutput = recognizeByGridCells(models, decoded, pixels, grid)
                    if (gridOutput.cells.isNotEmpty()) {
                        return@runCatching gridOutput
                    }
                }
                recognizeFullImage(models, decoded)
            } finally {
                decoded.recycle()
            }
        }
    }

    /** 有框教务表：逐格裁剪放大 + PP-OCRv4 Det 切行 + PP-OCRv4 Rec 逐行识别 */
    private fun recognizeByGridCells(
        models: LoadedModels,
        src: Bitmap,
        srcPixels: IntArray,
        grid: PaddleOcrCore.DetectedGrid
    ): OcrRawOutput.GridCells {
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        val cells = mutableListOf<RecognizedGridCell>()

        for ((rowIdx, rowRange) in grid.rowBounds.withIndex()) {
            val (startNode, endNode) = if (grid.isBigSectionRows) {
                (rowIdx * 2 + 1) to (rowIdx * 2 + 2)
            } else {
                (rowIdx + 1) to (rowIdx + 1)
            }

            for ((colIdx, colRange) in grid.colBounds.withIndex()) {
                val inset = 3
                val left = (colRange.first + inset).coerceIn(0, src.width - 2)
                val right = (colRange.second - inset).coerceIn(left + 1, src.width)
                val top = (rowRange.first + inset).coerceIn(0, src.height - 2)
                val bottom = (rowRange.second - inset).coerceIn(top + 1, src.height)

                val cellW = right - left
                val cellH = bottom - top
                if (cellW < 20 || cellH < 16) continue
                if (!PaddleOcrCore.hasTextInk(srcPixels, src.width, left, top, cellW, cellH)) continue

                val prepared = cropPadAndUpscaleBitmap(
                    src = src,
                    left = left,
                    top = top,
                    width = cellW,
                    height = cellH,
                    targetMinWidth = 540,
                    pad = 24,
                    stripEdgeLines = true
                )
                val lines = try {
                    recognizeLinesInBitmap(models, prepared, mergeSameLineHorizontally = true, maxDetSide = 768)
                } finally {
                    prepared.recycle()
                }
                if (lines.isEmpty()) continue

                val text = lines.joinToString("\n") { it.first }.trim()
                if (text.isEmpty()) continue
                val avgConf = lines.map { it.second }.average().toFloat().coerceIn(0f, 1f)

                cells += RecognizedGridCell(
                    dayOfWeek = colIdx + 1,
                    startNode = startNode,
                    endNode = endNode,
                    text = text,
                    box = NormalizedBox(
                        left = (colRange.first / w).coerceIn(0f, 1f),
                        top = (rowRange.first / h).coerceIn(0f, 1f),
                        right = (colRange.second / w).coerceIn(0f, 1f),
                        bottom = (rowRange.second / h).coerceIn(0f, 1f)
                    ),
                    confidence = avgConf
                )
            }
        }

        // 顺带识别底部脚注区提取开学日期与总周数
        var footerText = ""
        val footerH = src.height - grid.footerTopY
        if (footerH >= 14) {
            val footerBmp = cropPadAndUpscaleBitmap(
                src = src,
                left = 0,
                top = grid.footerTopY.coerceIn(0, src.height - 2),
                width = src.width,
                height = footerH.coerceAtMost(src.height - grid.footerTopY),
                targetMinWidth = 1280,
                pad = 16,
                stripEdgeLines = false
            )
            footerText = try {
                recognizeLinesInBitmap(models, footerBmp, mergeSameLineHorizontally = false, maxDetSide = 1280)
                    .joinToString(" ") { it.first }
            } catch (_: Throwable) {
                ""
            } finally {
                footerBmp.recycle()
            }
        }

        return OcrRawOutput.GridCells(cells = cells, footerText = footerText)
    }

    /** 回退路径（无框彩色卡片课表）：整图运行 PP-OCRv4 Det + Rec */
    private fun recognizeFullImage(
        models: LoadedModels,
        decoded: Bitmap
    ): OcrRawOutput.TextBlocks {
        val w = decoded.width.toFloat().coerceAtLeast(1f)
        val h = decoded.height.toFloat().coerceAtLeast(1f)
        val boxes = runDet(models, decoded, maxSide = 1280, mergeSameLineHorizontally = false)
        val blocks = mutableListOf<OcrTextBlock>()
        for (box in boxes) {
            val rec = runRecOnBox(models, decoded, box)
            if (rec.text.isNotBlank() && rec.confidence >= 0.35f) {
                blocks += OcrTextBlock(
                    text = rec.text,
                    box = NormalizedBox(
                        left = (box.left / w).coerceIn(0f, 1f),
                        top = (box.top / h).coerceIn(0f, 1f),
                        right = (box.right / w).coerceIn(0f, 1f),
                        bottom = (box.bottom / h).coerceIn(0f, 1f)
                    ),
                    confidence = rec.confidence
                )
            }
        }
        require(blocks.isNotEmpty()) {
            "端侧离线 OCR 未检测到文字，请上传更清晰的课表截图"
        }
        return OcrRawOutput.TextBlocks(blocks)
    }

    private fun recognizeLinesInBitmap(
        models: LoadedModels,
        bmp: Bitmap,
        mergeSameLineHorizontally: Boolean,
        maxDetSide: Int
    ): List<Pair<String, Float>> {
        val boxes = runDet(models, bmp, maxSide = maxDetSide, mergeSameLineHorizontally = mergeSameLineHorizontally)
        val result = mutableListOf<Pair<String, Float>>()
        for (box in boxes) {
            val rec = runRecOnBox(models, bmp, box)
            if (rec.text.isNotBlank() && rec.confidence >= 0.35f) {
                result += rec.text to rec.confidence
            }
        }
        return result
    }

    private fun runDet(
        models: LoadedModels,
        bitmap: Bitmap,
        maxSide: Int,
        mergeSameLineHorizontally: Boolean
    ): List<PaddleOcrCore.IntBox> {
        val (targetW, targetH) = PaddleOcrCore.computeDetTargetSize(bitmap.width, bitmap.height, maxSide)
        val resized = if (bitmap.width == targetW && bitmap.height == targetH) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        }
        val pixels = IntArray(targetW * targetH)
        resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        if (resized !== bitmap) resized.recycle()

        val inputData = PaddleOcrCore.buildDetInputTensor(pixels, targetW, targetH)
        val shape = longArrayOf(1L, 3L, targetH.toLong(), targetW.toLong())

        OnnxTensor.createTensor(models.env, FloatBuffer.wrap(inputData), shape).use { inputTensor ->
            models.detSession.run(mapOf(models.detInputName to inputTensor)).use { output ->
                val raw = output[0].value
                val probMap = flattenDetOutput(raw, targetW, targetH)
                return PaddleOcrCore.extractDetBoxes(
                    probMap = probMap,
                    mapW = targetW,
                    mapH = targetH,
                    origW = bitmap.width,
                    origH = bitmap.height,
                    mergeSameLineHorizontally = mergeSameLineHorizontally
                )
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun flattenDetOutput(raw: Any, w: Int, h: Int): FloatArray {
        val grid = (raw as Array<Array<Array<FloatArray>>>)[0][0]
        val flat = FloatArray(w * h)
        for (y in 0 until h) {
            System.arraycopy(grid[y], 0, flat, y * w, w)
        }
        return flat
    }

    @Suppress("UNCHECKED_CAST")
    private fun runRecOnBox(
        models: LoadedModels,
        src: Bitmap,
        box: PaddleOcrCore.IntBox
    ): PaddleOcrCore.RecDecodeResult {
        val cropW = box.width.coerceIn(1, src.width - box.left)
        val cropH = box.height.coerceIn(1, src.height - box.top)
        val recH = 48
        val recW = (cropW.toFloat() * recH / cropH.coerceAtLeast(1)).roundToInt().coerceIn(48, 1280)

        val lineBmp = Bitmap.createBitmap(recW, recH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(lineBmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(
            src,
            Rect(box.left, box.top, box.left + cropW, box.top + cropH),
            Rect(0, 0, recW, recH),
            paint
        )

        val pixels = IntArray(recW * recH)
        lineBmp.getPixels(pixels, 0, recW, 0, 0, recW, recH)
        lineBmp.recycle()

        val inputData = PaddleOcrCore.buildRecInputTensor(pixels, recW, recH)
        val shape = longArrayOf(1L, 3L, recH.toLong(), recW.toLong())

        OnnxTensor.createTensor(models.env, FloatBuffer.wrap(inputData), shape).use { inputTensor ->
            models.recSession.run(mapOf(models.recInputName to inputTensor)).use { output ->
                val logits = (output[0].value as Array<Array<FloatArray>>)[0]
                return PaddleOcrCore.decodeCtcGreedy(logits, models.dictionary)
            }
        }
    }

    private fun cropPadAndUpscaleBitmap(
        src: Bitmap,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        targetMinWidth: Int,
        pad: Int,
        stripEdgeLines: Boolean
    ): Bitmap {
        val rawCrop = Bitmap.createBitmap(src, left, top, width, height)
        val cleanCrop = if (stripEdgeLines) {
            val mutable = rawCrop.copy(Bitmap.Config.ARGB_8888, true)
            rawCrop.recycle()
            val px = IntArray(width * height)
            mutable.getPixels(px, 0, width, 0, 0, width, height)
            PaddleOcrCore.eraseResidualEdgeGridLines(px, width, height)
            mutable.setPixels(px, 0, width, 0, 0, width, height)
            mutable
        } else {
            rawCrop
        }

        val scale = (targetMinWidth.toFloat() / width.coerceAtLeast(1)).coerceIn(2.4f, 4.0f)
        val scaledW = (width * scale).roundToInt().coerceAtLeast(64)
        val scaledH = (height * scale).roundToInt().coerceAtLeast(48)

        val out = Bitmap.createBitmap(scaledW + pad * 2, scaledH + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(
            cleanCrop,
            Rect(0, 0, width, height),
            Rect(pad, pad, pad + scaledW, pad + scaledH),
            paint
        )
        cleanCrop.recycle()
        return out
    }
}
