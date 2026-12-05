package io.github.openschedule.ocr.provider

import io.github.openschedule.core.model.SessionSource
import kotlinx.serialization.Serializable
import java.util.UUID

/** OCR 引擎运行模式 */
enum class OcrProviderMode {
    /** 默认：端侧纯本地离线识别，数据不出设备 */
    LOCAL_OFFLINE,
    /** 预留：用户自备 API Key（BYOK）的云端 OCR 或多模态大模型接口 */
    REMOTE_API_BYOK
}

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
    /** 清晰度评分（越高越清晰，供 UI 判断模糊预警） */
    val sharpnessScore: Float = 100f
)

/** 预留云端/VLM API 配置（由用户按需自行配置，默认为空且不联网） */
@Serializable
data class RemoteApiConfig(
    val enabled: Boolean = false,
    val endpointUrl: String = "",
    val apiKey: String = "",
    val modelName: String = "",
    val timeoutMs: Long = 15_000L
) {
    fun isReady(): Boolean = enabled && endpointUrl.isNotBlank() && apiKey.isNotBlank()
}

/** OCR 运行时上下文参数 */
data class OcrRuntimeConfig(
    val defaultTotalWeeks: Int = 16,
    val maxNodesPerDay: Int = 12,
    val remoteApiConfig: RemoteApiConfig = RemoteApiConfig()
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

/** OCR 引擎统一输出形态 */
sealed class OcrRawOutput {
    /** 原始文字与坐标框：交由本地 ScheduleTableReconstructor 还原表格 */
    data class TextBlocks(val blocks: List<OcrTextBlock>) : OcrRawOutput()

    /** 已结构化草稿：适用于未来云端 VLM 直接输出 JSON 课表 */
    data class StructuredDrafts(val drafts: List<ParsedSessionDraft>) : OcrRawOutput()
}

/** 可插拔 OCR 引擎接口 */
interface ScheduleOcrProvider {
    val id: String
    val displayName: String
    val mode: OcrProviderMode
    fun isConfigured(config: OcrRuntimeConfig): Boolean
    suspend fun recognize(image: PreprocessedImageInput, config: OcrRuntimeConfig): Result<OcrRawOutput>
}

/**
 * M1 本地离线 OCR 演示/占位 Provider：
 * - 返回贴近真实教务截图坐标的模拟文本块，用于 M1 完整跑通“裁剪 -> 表格还原 -> 可视化校对 -> 入库”闭环；
 * - M2 只需将本类替换为 RapidOCR (ONNX Runtime + PP-OCRv4 Mobile) 推理实现即可，上层零改动。
 */
class LocalOfflineDemoOcrProvider : ScheduleOcrProvider {
    override val id: String = "local_offline_demo_v1"
    override val displayName: String = "端侧离线 OCR（M1 演示引擎 / M2 接入 RapidOCR）"
    override val mode: OcrProviderMode = OcrProviderMode.LOCAL_OFFLINE

    override fun isConfigured(config: OcrRuntimeConfig): Boolean = true

    override suspend fun recognize(
        image: PreprocessedImageInput,
        config: OcrRuntimeConfig
    ): Result<OcrRawOutput> = Result.success(
        OcrRawOutput.TextBlocks(sampleAcademicTableBlocks())
    )

    companion object {
        /** 构造一组标准 7 列 × 8 节教务课表归一化坐标样本（含单双周、跨节、同格双课、低置信度项） */
        fun sampleAcademicTableBlocks(): List<OcrTextBlock> = listOf(
            // 表头
            OcrTextBlock("周一", NormalizedBox(0.12f, 0.02f, 0.24f, 0.08f), 0.99f),
            OcrTextBlock("周二", NormalizedBox(0.25f, 0.02f, 0.37f, 0.08f), 0.99f),
            OcrTextBlock("周三", NormalizedBox(0.38f, 0.02f, 0.50f, 0.08f), 0.99f),
            OcrTextBlock("周四", NormalizedBox(0.51f, 0.02f, 0.63f, 0.08f), 0.99f),
            OcrTextBlock("周五", NormalizedBox(0.64f, 0.02f, 0.76f, 0.08f), 0.99f),
            // 左侧节次
            OcrTextBlock("1", NormalizedBox(0.02f, 0.10f, 0.08f, 0.19f), 0.98f),
            OcrTextBlock("2", NormalizedBox(0.02f, 0.20f, 0.08f, 0.29f), 0.98f),
            OcrTextBlock("3", NormalizedBox(0.02f, 0.30f, 0.08f, 0.39f), 0.98f),
            OcrTextBlock("4", NormalizedBox(0.02f, 0.40f, 0.08f, 0.49f), 0.98f),
            OcrTextBlock("5", NormalizedBox(0.02f, 0.52f, 0.08f, 0.61f), 0.98f),
            OcrTextBlock("6", NormalizedBox(0.02f, 0.62f, 0.08f, 0.71f), 0.98f),
            OcrTextBlock("7", NormalizedBox(0.02f, 0.72f, 0.08f, 0.81f), 0.98f),
            OcrTextBlock("8", NormalizedBox(0.02f, 0.82f, 0.08f, 0.91f), 0.98f),
            // 周一 1-2 节：数据结构
            OcrTextBlock("数据结构与算法", NormalizedBox(0.13f, 0.11f, 0.23f, 0.16f), 0.96f),
            OcrTextBlock("1-16周 @明理楼B201", NormalizedBox(0.13f, 0.17f, 0.23f, 0.22f), 0.93f),
            OcrTextBlock("张伟老师", NormalizedBox(0.13f, 0.23f, 0.23f, 0.27f), 0.95f),
            // 周三 3-4 节：同格双课（单双周共存）
            OcrTextBlock("计算机网络\n1-15周(单) 信息楼302 王敏", NormalizedBox(0.39f, 0.31f, 0.49f, 0.40f), 0.91f),
            OcrTextBlock("网络实验\n2-16周(双) 机房405 李强", NormalizedBox(0.39f, 0.41f, 0.49f, 0.48f), 0.89f),
            // 周五 5-6 节：低置信度且缺周次（演示校对页黄标提示）
            OcrTextBlock("形势与政策", NormalizedBox(0.65f, 0.53f, 0.75f, 0.59f), 0.72f),
            OcrTextBlock("大礼堂101", NormalizedBox(0.65f, 0.61f, 0.75f, 0.68f), 0.76f)
        )
    }
}

/**
 * 预留云端/多模态大模型 API Provider（BYOK 模式）：
 * - 默认禁用且无任何网络调用，严守纯离线隐私默认原则；
 * - 后续接入 OkHttp/Ktor 客户端时，只需填充 callRemoteEndpoint() 即可返回 StructuredDrafts 或 TextBlocks。
 */
class RemoteApiOcrProviderSkeleton : ScheduleOcrProvider {
    override val id: String = "remote_api_byok"
    override val displayName: String = "自定义云端 OCR / VLM API（预留接口）"
    override val mode: OcrProviderMode = OcrProviderMode.REMOTE_API_BYOK

    override fun isConfigured(config: OcrRuntimeConfig): Boolean = config.remoteApiConfig.isReady()

    override suspend fun recognize(
        image: PreprocessedImageInput,
        config: OcrRuntimeConfig
    ): Result<OcrRawOutput> {
        if (!isConfigured(config)) {
            return Result.failure(
                IllegalStateException("尚未配置自定义 API Endpoint 与 API Key，请在设置页填写后启用，或切回本地离线 OCR")
            )
        }
        return Result.failure(
            UnsupportedOperationException(
                "已预留自定义 API 契约（Endpoint=${config.remoteApiConfig.endpointUrl}），HTTP 客户端适配器待按目标服务商协议接入"
            )
        )
    }
}
