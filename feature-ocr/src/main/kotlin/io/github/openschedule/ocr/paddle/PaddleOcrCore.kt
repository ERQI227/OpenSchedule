package io.github.openschedule.ocr.paddle

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 纯 Kotlin、零 OpenCV 依赖的 PP-OCRv4 预处理/后处理与教务表格线精切核心算法。
 * 同时供 Android 端 [PaddleOcrOnnxProvider] 与 JVM 端到端单元测试共享，确保线上与实测完全一致。
 */
object PaddleOcrCore {

    data class DetectedGrid(
        val colBounds: List<Pair<Int, Int>>,
        val rowBounds: List<Pair<Int, Int>>,
        val isBigSectionRows: Boolean,
        val footerTopY: Int
    )

    data class IntBox(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val score: Float = 1f
    ) {
        val width: Int get() = (right - left).coerceAtLeast(1)
        val height: Int get() = (bottom - top).coerceAtLeast(1)
        val centerY: Float get() = (top + bottom) / 2f
    }

    data class RecDecodeResult(
        val text: String,
        val confidence: Float
    )

    // PP-OCRv4 检测网络标准归一化常数（BGR 顺序对应 RapidOCR/OpenCV 读取顺序）
    private val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    /** 1. 纯像素投影检测有框高校教务课表的横竖分割线 */
    fun detectTableGrid(pixels: IntArray, w: Int, h: Int): DetectedGrid? {
        if (w < 300 || h < 200) return null

        fun isDark(px: Int): Boolean {
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            val gray = (r * 30 + g * 59 + b * 11) / 100
            return gray < 195
        }

        val rawH = mutableListOf<Int>()
        val xStep = (w / 400).coerceAtLeast(1)
        val xSamples = (w + xStep - 1) / xStep
        for (y in 0 until h) {
            val rowOff = y * w
            var dark = 0
            var x = 0
            while (x < w) {
                if (isDark(pixels[rowOff + x])) dark++
                x += xStep
            }
            if (dark.toFloat() / xSamples >= 0.45f) rawH += y
        }
        val hLines = clusterCoords(rawH, maxGap = (h / 100).coerceIn(4, 12))
        if (hLines.size < 5) return null

        val allRowIntervals = hLines.zipWithNext { a, b -> a to b }.filter { (a, b) -> b - a >= 10 }
        if (allRowIntervals.size < 4) return null
        val sortedHeights = allRowIntervals.map { it.second - it.first }.sorted()
        val refHeight = sortedHeights[(sortedHeights.size * 0.65f).toInt().coerceIn(0, sortedHeights.lastIndex)]
        val bodyRows = allRowIntervals.filter { (a, b) ->
            val rh = b - a
            rh >= refHeight * 0.60f && rh <= refHeight * 1.65f
        }
        if (bodyRows.size < 4) return null

        val tableTopY = hLines.first()
        val tableBottomY = bodyRows.last().second
        val spanH = (tableBottomY - tableTopY).coerceAtLeast(1)

        val rawV = mutableListOf<Int>()
        val yStep = (spanH / 300).coerceAtLeast(1)
        val ySamples = (spanH + yStep - 1) / yStep
        for (x in 0 until w) {
            var dark = 0
            var y = tableTopY
            while (y <= tableBottomY && y < h) {
                if (isDark(pixels[y * w + x])) dark++
                y += yStep
            }
            if (dark.toFloat() / ySamples >= 0.45f) rawV += x
        }
        val vLines = clusterCoords(rawV, maxGap = (w / 120).coerceIn(4, 12))
        if (vLines.size < 6) return null

        val allColIntervals = vLines.zipWithNext { a, b -> a to b }.filter { (a, b) -> b - a >= 12 }
        if (allColIntervals.size < 5) return null
        val maxColWidth = allColIntervals.maxOf { it.second - it.first }
        val dayCols = allColIntervals.filter { (a, b) -> (b - a) >= maxColWidth * 0.65f }
        if (dayCols.size !in 5..7) return null

        return DetectedGrid(
            colBounds = dayCols,
            rowBounds = bodyRows,
            isBigSectionRows = bodyRows.size in 4..6,
            footerTopY = tableBottomY
        )
    }

    /** 快速判断单元格内是否有文字墨迹，直接跳过空白格以提速 */
    fun hasTextInk(pixels: IntArray, srcW: Int, left: Int, top: Int, width: Int, height: Int): Boolean {
        val stepX = (width / 32).coerceAtLeast(1)
        val stepY = (height / 24).coerceAtLeast(1)
        var darkCount = 0
        var total = 0
        var y = top
        while (y < top + height) {
            val rowOff = y * srcW
            var x = left
            while (x < left + width) {
                val px = pixels[rowOff + x]
                val gray = (((px shr 16) and 0xFF) * 30 + ((px shr 8) and 0xFF) * 59 + (px and 0xFF) * 11) / 100
                if (gray < 175) darkCount++
                total++
                x += stepX
            }
            y += stepY
        }
        return total > 0 && darkCount >= 6 && (darkCount.toFloat() / total) >= 0.008f
    }

    /** 仅擦除紧贴边缘 3px 内贯穿率 ≥ 80% 的纯黑框残线，绝不伤及贴边文字首笔画 */
    fun eraseResidualEdgeGridLines(pixels: IntArray, w: Int, h: Int) {
        if (w < 16 || h < 16) return
        fun isDark(px: Int): Boolean {
            val gray = (((px shr 16) and 0xFF) * 30 + ((px shr 8) and 0xFF) * 59 + (px and 0xFF) * 11) / 100
            return gray < 170
        }
        val white = -0x1
        val bandX = 3.coerceAtMost(w / 10)
        val bandY = 3.coerceAtMost(h / 10)

        val edgeCols = (0 until bandX) + ((w - bandX) until w)
        for (x in edgeCols) {
            var dark = 0
            for (y in 0 until h) if (isDark(pixels[y * w + x])) dark++
            if (dark.toFloat() / h >= 0.80f) {
                for (y in 0 until h) pixels[y * w + x] = white
            }
        }
        val edgeRows = (0 until bandY) + ((h - bandY) until h)
        for (y in edgeRows) {
            val rowOff = y * w
            var dark = 0
            for (x in 0 until w) if (isDark(pixels[rowOff + x])) dark++
            if (dark.toFloat() / w >= 0.80f) {
                for (x in 0 until w) pixels[rowOff + x] = white
            }
        }
    }

    /** 构造 PP-OCRv4 Det 模型输入张量 [1, 3, h, w]（h、w 须为 32 的倍数，BGR 通道顺序） */
    fun buildDetInputTensor(argbPixels: IntArray, w: Int, h: Int): FloatArray {
        val planeSize = w * h
        val out = FloatArray(3 * planeSize)
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            val px = argbPixels[i]
            val r = ((px shr 16) and 0xFF) * inv255
            val g = ((px shr 8) and 0xFF) * inv255
            val b = (px and 0xFF) * inv255
            out[i] = (b - DET_MEAN[0]) / DET_STD[0]
            out[planeSize + i] = (g - DET_MEAN[1]) / DET_STD[1]
            out[2 * planeSize + i] = (r - DET_MEAN[2]) / DET_STD[2]
        }
        return out
    }

    /** 计算对齐 32 倍数的检测目标尺寸 */
    fun computeDetTargetSize(origW: Int, origH: Int, maxSide: Int = 960): Pair<Int, Int> {
        val longSide = max(origW, origH).coerceAtLeast(1)
        val ratio = if (longSide > maxSide) maxSide.toFloat() / longSide else 1f
        val targetW = (((origW * ratio) / 32f).roundToInt().coerceAtLeast(1)) * 32
        val targetH = (((origH * ratio) / 32f).roundToInt().coerceAtLeast(1)) * 32
        return targetW to targetH
    }

    /**
     * 纯 Kotlin DBNet 概率图后处理：
     * 1. 4-邻域连通域扫描提取文本框及均值置信度；
     * 2. DBNet 面积/周长自适应 Unclip 外扩（水平方向适度多扩 12% 保护首尾汉字）；
     * 3. 可选合并同一行内的水平紧邻碎片框（单元格内识别时默认开启，全图模式按大间距切分）。
     */
    fun extractDetBoxes(
        probMap: FloatArray,
        mapW: Int,
        mapH: Int,
        origW: Int,
        origH: Int,
        thresh: Float = 0.28f,
        boxThresh: Float = 0.42f,
        unclipRatio: Float = 1.68f,
        mergeSameLineHorizontally: Boolean = true
    ): List<IntBox> {
        val total = mapW * mapH
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val scaleX = origW.toFloat() / mapW.coerceAtLeast(1)
        val scaleY = origH.toFloat() / mapH.coerceAtLeast(1)
        val rawBoxes = mutableListOf<IntBox>()

        for (idx in 0 until total) {
            if (visited[idx] || probMap[idx] <= thresh) continue
            var head = 0
            var tail = 0
            queue[tail++] = idx
            visited[idx] = true

            var minX = idx % mapW
            var maxX = minX
            var minY = idx / mapW
            var maxY = minY
            var sumScore = 0f
            var count = 0

            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % mapW
                val cy = cur / mapW
                sumScore += probMap[cur]
                count++
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy

                if (cx > 0) {
                    val n = cur - 1
                    if (!visited[n] && probMap[n] > thresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cx + 1 < mapW) {
                    val n = cur + 1
                    if (!visited[n] && probMap[n] > thresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cy > 0) {
                    val n = cur - mapW
                    if (!visited[n] && probMap[n] > thresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cy + 1 < mapH) {
                    val n = cur + mapW
                    if (!visited[n] && probMap[n] > thresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
            }

            if (count < 4) continue
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (bw < 3 || bh < 3) continue
            val meanScore = sumScore / count
            if (meanScore < boxThresh) continue

            // DBNet 矩形外扩距离 d = area * unclipRatio / perimeter，保证上下字头字脚完整保留
            val area = (bw * bh).toFloat()
            val perimeter = 2f * (bw + bh)
            val d = (area * unclipRatio / perimeter).coerceAtLeast(1.6f)
            val padY = d * 0.90f
            val padX = d * 1.15f

            val l = ((minX - padX) * scaleX).roundToInt().coerceIn(0, origW - 2)
            val t = ((minY - padY) * scaleY).roundToInt().coerceIn(0, origH - 2)
            val r = ((maxX + 1 + padX) * scaleX).roundToInt().coerceIn(l + 1, origW)
            val b = ((maxY + 1 + padY) * scaleY).roundToInt().coerceIn(t + 1, origH)
            if (r - l >= 6 && b - t >= 6) {
                rawBoxes += IntBox(l, t, r, b, meanScore)
            }
        }

        if (rawBoxes.isEmpty()) return emptyList()
        val sorted = rawBoxes.sortedWith(compareBy({ it.top }, { it.left }))
        if (!mergeSameLineHorizontally) return sorted

        // 单元格内同行碎片按垂直中心距离与重叠度归并为完整文字行
        val merged = mutableListOf<IntBox>()
        for (box in sorted) {
            val matchIdx = merged.indexOfFirst { existing ->
                val overlapY = min(existing.bottom, box.bottom) - max(existing.top, box.top)
                val minH = min(existing.height, box.height).coerceAtLeast(1)
                val sameRow = overlapY >= minH * 0.45f || abs(existing.centerY - box.centerY) <= minH * 0.40f
                val horizGap = max(box.left - existing.right, existing.left - box.right)
                sameRow && horizGap <= minH * 2.0f
            }
            if (matchIdx >= 0) {
                val e = merged[matchIdx]
                merged[matchIdx] = IntBox(
                    left = min(e.left, box.left),
                    top = min(e.top, box.top),
                    right = max(e.right, box.right),
                    bottom = max(e.bottom, box.bottom),
                    score = max(e.score, box.score)
                )
            } else {
                merged += box
            }
        }
        return merged.sortedWith(compareBy({ it.top }, { it.left }))
    }

    /** 构造 PP-OCRv4 Rec 模型输入张量 [1, 3, 48, w]（像素归一化至 [-1, 1]，BGR 通道顺序） */
    fun buildRecInputTensor(argbPixels: IntArray, w: Int, h: Int = 48): FloatArray {
        val planeSize = w * h
        val out = FloatArray(3 * planeSize)
        val inv1275 = 1f / 127.5f
        for (i in 0 until planeSize) {
            val px = argbPixels[i]
            val r = ((px shr 16) and 0xFF) * inv1275 - 1f
            val g = ((px shr 8) and 0xFF) * inv1275 - 1f
            val b = (px and 0xFF) * inv1275 - 1f
            out[i] = b
            out[planeSize + i] = g
            out[2 * planeSize + i] = r
        }
        return out
    }

    /**
     * PP-OCRv4 CTC Greedy 解码：
     * 索引 0 为 blank；索引 1..dict.size 对应 ppocr_keys_v1.txt 第 0..dict.size-1 行；
     * 末位（6624）为空格字符。
     */
    fun decodeCtcGreedy(
        probs: Array<FloatArray>,
        dictionary: List<String>
    ): RecDecodeResult {
        val sb = StringBuilder()
        var prevIdx = 0
        var confSum = 0f
        var charCount = 0
        val dictSize = dictionary.size

        for (step in probs) {
            var bestIdx = 0
            var bestVal = step[0]
            for (c in 1 until step.size) {
                val v = step[c]
                if (v > bestVal) {
                    bestVal = v
                    bestIdx = c
                }
            }
            if (bestIdx != 0 && bestIdx != prevIdx) {
                when {
                    bestIdx in 1..dictSize -> sb.append(dictionary[bestIdx - 1])
                    bestIdx == dictSize + 1 -> sb.append(' ')
                }
                confSum += bestVal.coerceIn(0f, 1f)
                charCount++
            }
            prevIdx = bestIdx
        }
        val avgConf = if (charCount > 0) confSum / charCount else 0f
        return RecDecodeResult(text = sb.toString().trim(), confidence = avgConf)
    }

    /** 纯 Kotlin 双线性缩放 ARGB 像素阵列（供 JVM 测试及平台无关调用） */
    fun bilinearResizeArgb(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int
    ): IntArray {
        if (srcW == dstW && srcH == dstH) return src.copyOf()
        val dst = IntArray(dstW * dstH)
        val xRatio = srcW.toFloat() / dstW.coerceAtLeast(1)
        val yRatio = srcH.toFloat() / dstH.coerceAtLeast(1)

        for (y in 0 until dstH) {
            val sy = ((y + 0.5f) * yRatio - 0.5f).coerceIn(0f, (srcH - 1).toFloat())
            val y0 = floor(sy).toInt()
            val y1 = min(y0 + 1, srcH - 1)
            val wy = sy - y0
            val wy0 = 1f - wy
            val row0 = y0 * srcW
            val row1 = y1 * srcW

            for (x in 0 until dstW) {
                val sx = ((x + 0.5f) * xRatio - 0.5f).coerceIn(0f, (srcW - 1).toFloat())
                val x0 = floor(sx).toInt()
                val x1 = min(x0 + 1, srcW - 1)
                val wx = sx - x0
                val wx0 = 1f - wx

                val p00 = src[row0 + x0]
                val p10 = src[row0 + x1]
                val p01 = src[row1 + x0]
                val p11 = src[row1 + x1]

                val w00 = wx0 * wy0
                val w10 = wx * wy0
                val w01 = wx0 * wy
                val w11 = wx * wy

                val r = (((p00 shr 16) and 0xFF) * w00 + ((p10 shr 16) and 0xFF) * w10 +
                    ((p01 shr 16) and 0xFF) * w01 + ((p11 shr 16) and 0xFF) * w11).roundToInt().coerceIn(0, 255)
                val g = (((p00 shr 8) and 0xFF) * w00 + ((p10 shr 8) and 0xFF) * w10 +
                    ((p01 shr 8) and 0xFF) * w01 + ((p11 shr 8) and 0xFF) * w11).roundToInt().coerceIn(0, 255)
                val b = ((p00 and 0xFF) * w00 + (p10 and 0xFF) * w10 +
                    (p01 and 0xFF) * w01 + (p11 and 0xFF) * w11).roundToInt().coerceIn(0, 255)

                dst[y * dstW + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return dst
    }

    /** 从整图裁剪指定区域并加白边后放大（供 JVM 测试复现与 Android 对齐） */
    fun cropPadAndResizeArgb(
        src: IntArray,
        srcW: Int,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        targetMinWidth: Int = 540,
        pad: Int = 24,
        stripEdgeLines: Boolean = true
    ): Triple<IntArray, Int, Int> {
        val crop = IntArray(width * height)
        for (y in 0 until height) {
            System.arraycopy(src, (top + y) * srcW + left, crop, y * width, width)
        }
        if (stripEdgeLines) {
            eraseResidualEdgeGridLines(crop, width, height)
        }
        val scale = (targetMinWidth.toFloat() / width.coerceAtLeast(1)).coerceIn(2.4f, 4.0f)
        val scaledW = (width * scale).roundToInt().coerceAtLeast(64)
        val scaledH = (height * scale).roundToInt().coerceAtLeast(48)
        val resized = bilinearResizeArgb(crop, width, height, scaledW, scaledH)

        val outW = scaledW + pad * 2
        val outH = scaledH + pad * 2
        val out = IntArray(outW * outH) { -0x1 }
        for (y in 0 until scaledH) {
            System.arraycopy(resized, y * scaledW, out, (y + pad) * outW + pad, scaledW)
        }
        return Triple(out, outW, outH)
    }

    private fun clusterCoords(sorted: List<Int>, maxGap: Int): List<Int> {
        if (sorted.isEmpty()) return emptyList()
        val res = mutableListOf<Int>()
        var sum = sorted.first()
        var count = 1
        var prev = sorted.first()
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur - prev <= maxGap) {
                sum += cur
                count++
            } else {
                res += (sum / count)
                sum = cur
                count = 1
            }
            prev = cur
        }
        res += (sum / count)
        return res
    }
}
