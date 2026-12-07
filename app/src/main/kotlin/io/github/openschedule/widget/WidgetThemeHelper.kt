package io.github.openschedule.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.R
import io.github.openschedule.data.WidgetAppearanceSettings
import io.github.openschedule.data.WidgetStyleMode

/** 桌面小组件解析后的完整视觉色板（统一服务于今日 4×2、今日 2×2 与下节课 2×2） */
internal data class ResolvedWidgetPalette(
    val bgTintColor: Int,
    val bgAlpha: Int,
    val isLightText: Boolean,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val badgeText: Int,
    val statusActiveText: Int,
    val statusNextText: Int,
    val itemBgRes: Int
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
        val bgTint = if (isLightText) Color.parseColor("#0F172A") else Color.parseColor("#FFFFFF")
        val alphaPct = settings.bgOpacityPercent.coerceIn(0, 100)
        val bgAlpha = (alphaPct * 255 / 100).coerceIn(0, 255)
        val isTransparentStyle = alphaPct <= 60 ||
            settings.styleMode == WidgetStyleMode.TRANSPARENT_DARK_TEXT ||
            settings.styleMode == WidgetStyleMode.TRANSPARENT_LIGHT_TEXT

        val itemBgRes = when {
            alphaPct == 0 -> android.R.color.transparent
            isTransparentStyle && isLightText -> R.drawable.widget_item_bg_glass_dark
            isTransparentStyle && !isLightText -> R.drawable.widget_item_bg_glass_light
            isLightText -> R.drawable.widget_item_bg_dark
            else -> R.drawable.widget_item_bg
        }

        return if (isLightText) {
            ResolvedWidgetPalette(
                bgTintColor = bgTint,
                bgAlpha = bgAlpha,
                isLightText = true,
                textPrimary = Color.parseColor("#F8FAFC"),
                textSecondary = Color.parseColor("#E2E8F0"),
                textMuted = Color.parseColor("#94A3B8"),
                badgeText = Color.parseColor("#93C5FD"),
                statusActiveText = Color.parseColor("#6EE7B7"),
                statusNextText = Color.parseColor("#93C5FD"),
                itemBgRes = itemBgRes
            )
        } else {
            ResolvedWidgetPalette(
                bgTintColor = bgTint,
                bgAlpha = bgAlpha,
                isLightText = false,
                textPrimary = Color.parseColor("#0F172A"),
                textSecondary = Color.parseColor("#334155"),
                textMuted = Color.parseColor("#64748B"),
                badgeText = Color.parseColor("#2563EB"),
                statusActiveText = Color.parseColor("#059669"),
                statusNextText = Color.parseColor("#2563EB"),
                itemBgRes = itemBgRes
            )
        }
    }
}
