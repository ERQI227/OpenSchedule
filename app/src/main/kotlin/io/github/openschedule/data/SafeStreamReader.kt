package io.github.openschedule.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream

/**
 * 安全的本地流读取与图片降采样工具（兼容 minSdk 26）：
 * - 强制体积上限，避免超大外部分享/选文件引发 OOM；
 * - 支持限制仅读取 content:// URI，防范恶意 file:// 越权访问；
 * - 两阶段 inSampleSize 降采样解码，避免高清长截图直接撑爆内存。
 */
object SafeStreamReader {

    const val DEFAULT_MAX_TEXT_BYTES = 5 * 1024 * 1024

    fun readUtf8WithLimit(
        context: Context,
        uri: Uri,
        maxBytes: Int = DEFAULT_MAX_TEXT_BYTES,
        requireContentScheme: Boolean = false
    ): Result<String> = runCatching {
        if (requireContentScheme && !uri.scheme.equals("content", ignoreCase = true)) {
            error("仅支持从系统安全内容通道读取文件")
        }
        val stream = context.contentResolver.openInputStream(uri)
            ?: error("无法打开所选文件")
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    val maxMb = (maxBytes / (1024 * 1024)).coerceAtLeast(1)
                    error("文件大小超过 $maxMb MB 上限")
                }
                out.write(buffer, 0, n)
            }
            out.toString(Charsets.UTF_8.name())
        }
    }

    fun decodeSampledBitmap(
        context: Context,
        uri: Uri,
        maxSidePx: Int = 2400,
        requireContentScheme: Boolean = false
    ): Bitmap? = runCatching {
        if (requireContentScheme && !uri.scheme.equals("content", ignoreCase = true)) {
            return@runCatching null
        }
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return@runCatching null

        var sample = 1
        while (rawW / sample > maxSidePx || rawH / sample > maxSidePx) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        }
    }.getOrNull()
}
