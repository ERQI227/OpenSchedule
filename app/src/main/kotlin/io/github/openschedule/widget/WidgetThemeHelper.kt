package io.github.openschedule.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.R
import io.github.openschedule.data.WidgetAppearanceSettings
import io.github.openschedule.data.WidgetStyleMode

/** 桌面小组件解析后的完整视觉色板（100% 静态资源映射，0 反射、0 大 Bitmap，全桌面稳定兼容） */
internal data class ResolvedWidgetPalette(
    /** 0 表示 0% 全透明（直接隐藏背景 ImageView），非 0 为对应 10%..100% 静态圆角 shape 资源 */
    val bgDrawableRes: Int,
    val isLightText: Boolean,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val badgeText: Int,
    val statusActiveText: Int,
    val statusNextText: Int,
    val todayItemLayoutRes: Int,
    val compactItemLayoutRes: Int,
    /** 样式指纹：用于拼接 RemoteCollectionItems 稳定 itemId，确保切透明度/配色时桌面强制重绘行项 */
    val styleSignature: Int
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
        val alphaPct = settings.bgOpacityPercent.coerceIn(0, 100)
        // 四舍五入到 10% 档位（1..4 归 0%，5..14 归 10% ... 95..100 归 100%）
        val bucket = ((alphaPct + 5) / 10) * 10

        val bgDrawableRes = when {
            bucket <= 0 -> 0
            isLightText -> when (bucket) {
                10 -> R.drawable.widget_bg_dark_10
                20 -> R.drawable.widget_bg_dark_20
                30 -> R.drawable.widget_bg_dark_30
                40 -> R.drawable.widget_bg_dark_40
                50 -> R.drawable.widget_bg_dark_50
                60 -> R.drawable.widget_bg_dark_60
                70 -> R.drawable.widget_bg_dark_70
                80 -> R.drawable.widget_bg_dark_80
                90 -> R.drawable.widget_bg_dark_90
                else -> R.drawable.widget_bg_dark_100
            }
            else -> when (bucket) {
                10 -> R.drawable.widget_bg_light_10
                20 -> R.drawable.widget_bg_light_20
                30 -> R.drawable.widget_bg_light_30
                40 -> R.drawable.widget_bg_light_40
                50 -> R.drawable.widget_bg_light_50
                60 -> R.drawable.widget_bg_light_60
                70 -> R.drawable.widget_bg_light_70
                80 -> R.drawable.widget_bg_light_80
                90 -> R.drawable.widget_bg_light_90
                else -> R.drawable.widget_bg_light_100
            }
        }

        val isTransparentStyle = bucket <= 70 ||
            settings.styleMode == WidgetStyleMode.TRANSPARENT_DARK_TEXT ||
            settings.styleMode == WidgetStyleMode.TRANSPARENT_LIGHT_TEXT

        val todayItemLayoutRes = when {
            bucket <= 0 -> R.layout.widget_today_course_item_clear
            isTransparentStyle && isLightText -> R.layout.widget_today_course_item_glass_dark
            isTransparentStyle && !isLightText -> R.layout.widget_today_course_item_glass_light
            isLightText -> R.layout.widget_today_course_item_dark
            else -> R.layout.widget_today_course_item
        }

        val compactItemLayoutRes = when {
            bucket <= 0 -> R.layout.widget_today_compact_item_clear
            isTransparentStyle && isLightText -> R.layout.widget_today_compact_item_glass_dark
            isTransparentStyle && !isLightText -> R.layout.widget_today_compact_item_glass_light
            isLightText -> R.layout.widget_today_compact_item_dark
            else -> R.layout.widget_today_compact_item
        }

        val signature = (if (isLightText) 1 else 0) * 1000 + bucket

        return if (isLightText) {
            ResolvedWidgetPalette(
                bgDrawableRes = bgDrawableRes,
                isLightText = true,
                textPrimary = Color.parseColor("#F8FAFC"),
                textSecondary = Color.parseColor("#E2E8F0"),
                textMuted = Color.parseColor("#CBD5E1"),
                badgeText = Color.parseColor("#93C5FD"),
                statusActiveText = Color.parseColor("#6EE7B7"),
                statusNextText = Color.parseColor("#93C5FD"),
                todayItemLayoutRes = todayItemLayoutRes,
                compactItemLayoutRes = compactItemLayoutRes,
                styleSignature = signature
            )
        } else {
            ResolvedWidgetPalette(
                bgDrawableRes = bgDrawableRes,
                isLightText = false,
                textPrimary = Color.parseColor("#0F172A"),
                textSecondary = Color.parseColor("#334155"),
                textMuted = Color.parseColor("#64748B"),
                badgeText = Color.parseColor("#2563EB"),
                statusActiveText = Color.parseColor("#059669"),
                statusNextText = Color.parseColor("#2563EB"),
                todayItemLayoutRes = todayItemLayoutRes,
                compactItemLayoutRes = compactItemLayoutRes,
                styleSignature = signature
            )
        }
    }

    /**
     * 使用 RemoteViews 最原生且零 Binder 体积开销的官方方法设置透明/毛玻璃背景：
     * - 0% 全透明直接隐藏底图（View.GONE）；
     * - 10%~100% 通过 setImageViewResource 绑定对应静态透明圆角 shape，绝不触发 Bitmap 体积上限或反射拦截。
     */
    fun applyCardBackground(
        views: RemoteViews,
        bgViewId: Int,
        palette: ResolvedWidgetPalette
    ) {
        if (palette.bgDrawableRes == 0) {
            views.setViewVisibility(bgViewId, View.GONE)
        } else {
            views.setViewVisibility(bgViewId, View.VISIBLE)
            views.setImageViewResource(bgViewId, palette.bgDrawableRes)
        }
    }
}
