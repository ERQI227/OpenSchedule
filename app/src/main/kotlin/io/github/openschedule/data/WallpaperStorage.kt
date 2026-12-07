package io.github.openschedule.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * 课表自定义背景壁纸本地存储工具（100% 私有目录离线保存，不受系统相册删图影响）：
 * - 选图时降采样至最大边 1920px 并压缩为 JPEG(88%)，避免大图 OOM；
 * - 每次更换使用带时间戳的新文件名，确保 Compose remember(path) 自动刷新图片并清理旧文件。
 */
object WallpaperStorage {

    private const val DIR_NAME = "wallpaper"

    fun saveFromUri(context: Context, uri: Uri): Result<String> = runCatching {
        val bitmap = SafeStreamReader.decodeSampledBitmap(context, uri, maxSidePx = 1920)
            ?: error("无法解码所选图片，请更换其他图片")
        try {
            val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
            // 清理旧壁纸文件，防止私有目录堆积
            dir.listFiles()?.forEach { it.delete() }
            val outFile = File(dir, "schedule_bg_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, fos)) {
                    error("保存壁纸失败")
                }
            }
            outFile.absolutePath
        } finally {
            bitmap.recycle()
        }
    }

    fun loadBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    fun clearAll(context: Context) {
        runCatching {
            val dir = File(context.filesDir, DIR_NAME)
            dir.listFiles()?.forEach { it.delete() }
        }
    }
}
