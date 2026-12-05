package io.github.openschedule.ocr.provider

import io.github.openschedule.core.model.SessionSource
import kotlinx.serialization.Serializable
import java.util.UUID

/** 归一化矩形坐标（0.0 ~ 1.0），用于原图任意缩放时的精准高亮定位 */
@Serializable
data class NormalizedBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val width: Float get() = (right - left).coerceAtLeast(0f)

    fun union(other: NormalizedBox): NormalizedBox = NormalizedBox(
        left = minOf(left, other.left),
        top = minOf(top, other.top),
        right = maxOf(right, other.right),
        bottom = maxOf(bottom, other.bottom)
    )
}

/** 单条 OCR 识别文本块 */
@Serializable
data class OcrTextBlock(
    val text: String,
    val box: NormalizedBox,
    val confidence: Float = 0.95f
)

/** 预处理后的图像输入载体（与 Android Bitmap 解耦，便于单元测试与跨模块复用） */
data class PreprocessedImageInput(
    val width: Int,
    val height: Int,
    val jpegBytes: ByteArray = ByteArray(0),
    val sharpnessScore: Float = 100f
)

/** OCR 运行时上下文参数 */
data class OcrRuntimeConfig(
    val defaultTotalWeeks: Int = 20,
    val maxNodesPerDay: Int = 12
)

/** 校对条目状态分级 */
enum class DraftStatus {
    /** 高置信度且通过校验 */
    OK,
    /** 黄色警示：低置信度、默认补全周次、无表头估算或同格拆课 */
    WARNING,
    /** 红色阻断：缺课程名、节次越界或空周次，修正前不可入库 */
    ERROR
}

/** 进入可视化校对页的单条排课草稿 */
data class ParsedSessionDraft(
    val draftId: String = UUID.randomUUID().toString(),
    val courseName: String,
    val teacher: String = "",
    val location: String = "",
    val dayOfWeek: Int,
    val startNode: Int,
    val endNode: Int,
    val weeks: List<Int>,
    val sourceBox: NormalizedBox? = null,
    val confidence: Float = 1.0f,
    val status: DraftStatus = DraftStatus.OK,
    val rawText: String = "",
    val notes: List<String> = emptyList(),
    val source: SessionSource = SessionSource.OCR_LOCAL
)

/** 已按表格线精确切分并独立识别的单个单元格数据 */
@Serializable
data class RecognizedGridCell(
    val dayOfWeek: Int,
    val startNode: Int,
    val endNode: Int,
    val text: String,
    val box: NormalizedBox,
    val confidence: Float = 0.92f
)

/** OCR 引擎统一输出形态 */
sealed class OcrRawOutput {
    /** 原始文字与坐标框：交由本地 ScheduleTableReconstructor 还原表格 */
    data class TextBlocks(val blocks: List<OcrTextBlock>) : OcrRawOutput()

    /** 表格线精准切割后的逐格识别结果：直接按行列解析，彻底杜绝跨列粘连 */
    data class GridCells(
        val cells: List<RecognizedGridCell>,
        val footerText: String = ""
    ) : OcrRawOutput()
}

/** 纯本地端侧 OCR 引擎统一接口 */
interface ScheduleOcrProvider {
    val id: String
    val displayName: String
    suspend fun recognize(image: PreprocessedImageInput, config: OcrRuntimeConfig): Result<OcrRawOutput>
}
