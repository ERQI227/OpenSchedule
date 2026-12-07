package io.github.openschedule.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.widget.RemoteViews
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.R
import io.github.openschedule.data.WidgetAppearanceSettings
import io.github.openschedule.data.WidgetStyleMode

/** 桌面小组件解析后的完整视觉色板（统一服务于今日 4×2、今日 2×2 与下节课 2×2） */
internal data class ResolvedWidgetPalette(
    val bgRed: Int,
    val bgGreen: Int,
    val bgBlue: Int,
    val bgAlpha: Int,
    val isLightText: Boolean,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val badgeText: Int,
    val statusActiveText: Int,
    val statusNextText: Int,
    val itemBgRes: Int,
    val badgeBgRes: Int
)

internal object WidgetThemeHelper {

    fun resolve(context: Context): ResolvedWidgetPalette {
        val app = context.applicationContext as? OpenScheduleApplication
        val settings = app?.appPreferences?.readWidgetAppearanceOnce() ?: WidgetAppearanceSettings()
        val sysNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val isLightText = when (settings.styleMode) {
            WidgetStyleMode.DARK, WidgetStyleMode.TRANSPARENT_LIGHT_TEXT -> true
            WidgetStyleMode.LIGHT, WidgetStyleMode.TRANSPARENT_DARK_TEXT -> false
            WidgetStyleMode.FOLLOW_SYSTEM -> sysNight
        }
        val (r, g, b) = if (isLightText) Triple(15, 23, 42) else Triple(255, 255, 255)
        val alphaPct = settings.bgOpacityPercent.coerceIn(0, 100)
        val bgAlpha = (alphaPct * 255 / 100).coerceIn(0, 255)
        val isTransparentStyle = alphaPct <= 70 ||
            settings.styleMode == WidgetStyleMode.TRANSPARENT_DARK_TEXT ||
            settings.styleMode == WidgetStyleMode.TRANSPARENT_LIGHT_TEXT

        val itemBgRes = when {
            alphaPct == 0 -> android.R.color.transparent
            isTransparentStyle && isLightText -> R.drawable.widget_item_bg_glass_dark
            isTransparentStyle && !isLightText -> R.drawable.widget_item_bg_glass_light
            isLightText -> R.drawable.widget_item_bg_dark
            else -> R.drawable.widget_item_bg
        }

        val badgeBgRes = when {
            alphaPct == 0 -> android.R.color.transparent
            isTransparentStyle && isLightText -> R.drawable.widget_badge_bg_glass_dark
            isTransparentStyle && !isLightText -> R.drawable.widget_badge_bg_glass_light
            else -> R.drawable.widget_badge_bg
        }

        return if (isLightText) {
            ResolvedWidgetPalette(
                bgRed = r,
                bgGreen = g,
                bgBlue = b,
                bgAlpha = bgAlpha,
                isLightText = true,
                textPrimary = Color.parseColor("#F8FAFC"),
                textSecondary = Color.parseColor("#E2E8F0"),
                textMuted = Color.parseColor("#CBD5E1"),
                badgeText = Color.parseColor("#93C5FD"),
                statusActiveText = Color.parseColor("#6EE7B7"),
                statusNextText = Color.parseColor("#93C5FD"),
                itemBgRes = itemBgRes,
                badgeBgRes = badgeBgRes
            )
        } else {
            ResolvedWidgetPalette(
                bgRed = r,
                bgGreen = g,
                bgBlue = b,
                bgAlpha = bgAlpha,
                isLightText = false,
                textPrimary = Color.parseColor("#0F172A"),
                textSecondary = Color.parseColor("#334155"),
                textMuted = Color.parseColor("#64748B"),
                badgeText = Color.parseColor("#2563EB"),
                statusActiveText = Color.parseColor("#059669"),
                statusNextText = Color.parseColor("#2563EB"),
                itemBgRes = itemBgRes,
                badgeBgRes = badgeBgRes
            )
        }
    }

    /**
     * 为小组件底图渲染真实 ARGB 透明通道圆角背景：
     * - 0% 全透明直接隐藏底图 View.GONE，100% 杜绝国产桌面忽略 setImageAlpha 的问题；
     * - 1%~100% 通过 ARGB_8888 Bitmap 绘制精确透明圆角底片与柔和玻璃描边，全机型 Android 8~16 均稳定生效。
     */
    fun applyCardBackground(
        views: RemoteViews,
        bgViewId: Int,
        palette: ResolvedWidgetPalette,
        widthPx: Int = 360,
        heightPx: Int = 220,
        cornerRadiusPx: Float = 36f
    ) {
        if (palette.bgAlpha <= 0) {
            views.setViewVisibility(bgViewId, View.GONE)
            return
        }
        views.setViewVisibility(bgViewId, View.VISIBLE)
        val bmp = createRoundedBackgroundBitmap(
            widthPx = widthPx,
            heightPx = heightPx,
            cornerRadiusPx = cornerRadiusPx,
            fillColor = Color.argb(palette.bgAlpha, palette.bgRed, palette.bgGreen, palette.bgBlue),
            strokeColor = if (palette.bgAlpha < 235) {
                if (palette.isLightText) Color.argb(56, 255, 255, 255) else Color.argb(80, 255, 255, 255)
            } else {
                0
            }
        )
        views.setImageViewBitmap(bgViewId, bmp)
    }

    private fun createRoundedBackgroundBitmap(
        widthPx: Int,
        heightPx: Int,
        cornerRadiusPx: Float,
        fillColor: Int,
        strokeColor: Int
    ): Bitmap {
        val w = widthPx.coerceAtLeast(64)
        val h = heightPx.coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val inset = if (strokeColor != 0) 1.5f else 0f
        val rect = RectF(inset, inset, w - inset, h - inset)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        }
        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, fillPaint)

        if (strokeColor != 0) {
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = strokeColor
            }
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, strokePaint)
        }
        return bmp
    }
}
