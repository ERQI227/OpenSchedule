package io.github.openschedule.ui.schedule

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import io.github.openschedule.core.model.AdjustmentType
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleDateResolver
import io.github.openschedule.widget.ScheduleWidgetData
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

/**
 * 离线高清课表长图渲染与导出工具：
 * - 纯 Android 原生 Canvas 离屏渲染，1440px 高清宽幅，支持浅色 / 深色双主题；
 * - 完整还原一课一色柔和马卡龙卡片、节次作息时间、调休/放假表头徽标与自动多行排版；
 * - 支持一键保存到系统相册（MediaStore，Android 10+ 零存储权限）及 FileProvider 分享。
 */
object ScheduleImageExporter {

    fun renderWeekBitmap(
        bundle: ScheduleBundle,
        week: Int,
        showWeekend: Boolean,
        darkMode: Boolean = false,
        showNonCurrentWeek: Boolean = true
    ): Bitmap {
        val visibleDays = buildList {
            if (bundle.schedule.weekStartDay == 7) {
                if (showWeekend) add(7)
                addAll(1..5)
                if (showWeekend) add(6)
            } else {
                addAll(1..5)
                if (showWeekend) {
                    add(6)
                    add(7)
                }
            }
        }
        val maxNodes = bundle.schedule.maxNodesPerDay.coerceIn(8, 16)
        val width = 1440
        val outerPad = 36f
        val headerHeight = 148f
        val weekHeaderHeight = 102f
        val nodeColWidth = 112f
        val cellHeight = 152f
        val footerHeight = 76f
        val height = (outerPad * 2 + headerHeight + weekHeaderHeight + cellHeight * maxNodes + footerHeight).toInt()

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 配色方案（与主界面 Theme.kt 保持一致）
        val bgColor = if (darkMode) Color.parseColor("#0F172A") else Color.parseColor("#F8FAFC")
        val cardSurface = if (darkMode) Color.parseColor("#1E293B") else Color.WHITE
        val gridLineColor = if (darkMode) Color.parseColor("#334155") else Color.parseColor("#E2E8F0")
        val titleColor = if (darkMode) Color.parseColor("#F8FAFC") else Color.parseColor("#0F172A")
        val subTextColor = if (darkMode) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")
        val coursePrimaryText = if (darkMode) Color.parseColor("#F1F5F9") else Color.parseColor("#1F2937")
        val courseSecondaryText = if (darkMode) Color.parseColor("#CBD5E1") else Color.parseColor("#374151")

        canvas.drawColor(bgColor)

        val panelRect = RectF(outerPad, outerPad, width - outerPad, height - outerPad)
        val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardSurface }
        canvas.drawRoundRect(panelRect, 32f, 32f, panelPaint)

        // 1. 顶部标题区（学期名 + 第 N 周 + 日期范围）
        val weekStartDate = ScheduleDateResolver.dateForWeekAndDay(
            bundle.schedule.copy(weekStartDay = 1),
            week = week,
            dayOfWeek = 1
        ) ?: LocalDate.now()
        val firstDate = visibleDays.first().let { d ->
            val off = if (bundle.schedule.weekStartDay == 7 && d == 7) -1L else (d - 1).toLong()
            weekStartDate.plusDays(off)
        }
        val lastDate = visibleDays.last().let { d ->
            val off = if (bundle.schedule.weekStartDay == 7 && d == 7) -1L else (d - 1).toLong()
            weekStartDate.plusDays(off)
        }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = titleColor
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subTextColor
            textSize = 28f
        }
        val headerTop = outerPad + 28f
        canvas.drawText(bundle.schedule.name, outerPad + 36f, headerTop + 52f, titlePaint)
        canvas.drawText(
            "第 $week 周 · ${firstDate.monthValue}月${firstDate.dayOfMonth}日 - ${lastDate.monthValue}月${lastDate.dayOfMonth}日",
            outerPad + 36f,
            headerTop + 98f,
            subPaint
        )

        val gridLeft = outerPad + 20f
        val gridRight = width - outerPad - 20f
        val gridTop = outerPad + headerHeight
        val dayColWidth = (gridRight - gridLeft - nodeColWidth) / visibleDays.size

        // 2. 星期表头（含调休/放假小徽标）
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gridLineColor
            strokeWidth = 1.6f
        }
        canvas.drawLine(gridLeft, gridTop, gridRight, gridTop, linePaint)

        val shortWeekNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        val yearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subTextColor
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            weekStartDate.year.toString(),
            gridLeft + nodeColWidth / 2f,
            gridTop + weekHeaderHeight / 2f + 8f,
            yearPaint
        )

        val dayTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = titleColor
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val dayDatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subTextColor
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        val resolvedByDay = visibleDays.associateWith { day ->
            val off = if (bundle.schedule.weekStartDay == 7 && day == 7) -1L else (day - 1).toLong()
            ScheduleDateResolver.resolveDay(bundle, weekStartDate.plusDays(off))
        }

        visibleDays.forEachIndexed { idx, day ->
            val colX = gridLeft + nodeColWidth + idx * dayColWidth
            val centerX = colX + dayColWidth / 2f
            val resolved = resolvedByDay.getValue(day)
            val date = resolved.date
            val dateStr = "${date.monthValue.toString().padStart(2, '0')}-${date.dayOfMonth.toString().padStart(2, '0')}"

            canvas.drawText(shortWeekNames[day - 1], centerX, gridTop + 36f, dayTitlePaint)
            canvas.drawText(dateStr, centerX, gridTop + 66f, dayDatePaint)

            resolved.badgeLabel?.let { badge ->
                val isHoliday = resolved.isHoliday
                badgePaint.color = if (isHoliday) {
                    if (darkMode) Color.parseColor("#450A0A") else Color.parseColor("#FEE2E2")
                } else {
                    if (darkMode) Color.parseColor("#172554") else Color.parseColor("#DBEAFE")
                }
                badgeTextPaint.color = if (isHoliday) {
                    if (darkMode) Color.parseColor("#FCA5A5") else Color.parseColor("#B91C1C")
                } else {
                    if (darkMode) Color.parseColor("#93C5FD") else Color.parseColor("#1D4ED8")
                }
                val bw = badgeTextPaint.measureText(badge) + 18f
                val badgeRect = RectF(centerX - bw / 2f, gridTop + 73f, centerX + bw / 2f, gridTop + 96f)
                canvas.drawRoundRect(badgeRect, 6f, 6f, badgePaint)
                canvas.drawText(badge, centerX, gridTop + 90f, badgeTextPaint)
            }
        }

        // 3. 网格线与左侧节次时间
        val bodyTop = gridTop + weekHeaderHeight
        val bodyBottom = bodyTop + cellHeight * maxNodes
        val nodeNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = titleColor
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val slotTimePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subTextColor
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }

        for (node in 0..maxNodes) {
            val y = bodyTop + node * cellHeight
            canvas.drawLine(gridLeft, y, gridRight, y, linePaint)
        }
        canvas.drawLine(gridLeft, gridTop, gridLeft, bodyBottom, linePaint)
        canvas.drawLine(gridLeft + nodeColWidth, gridTop, gridLeft + nodeColWidth, bodyBottom, linePaint)
        for (i in 1..visibleDays.size) {
            val x = gridLeft + nodeColWidth + i * dayColWidth
            canvas.drawLine(x, gridTop, x, bodyBottom, linePaint)
        }

        val slotByNode = bundle.timeSlots.associateBy { it.node }
        for (node in 1..maxNodes) {
            val yCenter = bodyTop + (node - 0.5f) * cellHeight
            val cx = gridLeft + nodeColWidth / 2f
            canvas.drawText(node.toString(), cx, yCenter - 16f, nodeNumPaint)
            val slot = slotByNode[node]
            if (slot != null) {
                canvas.drawText(slot.startTime, cx, yCenter + 16f, slotTimePaint)
                canvas.drawText(slot.endTime, cx, yCenter + 40f, slotTimePaint)
            }
        }

        // 4. 一课一色解析并绘制课程卡片
        val usedColors = mutableSetOf<String>()
        val colorByCourseId = bundle.courses.associate { c ->
            val normalized = c.colorHex.uppercase()
            val hex = if (
                CoursePalette.isValidHexColor(normalized) &&
                !CoursePalette.isLegacyColor(normalized) &&
                usedColors.add(normalized)
            ) {
                normalized
            } else {
                CoursePalette.pickDistinct(usedColors)
            }
            c.id to ScheduleWidgetData.parseColorIntSafe(hex)
        }

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val nameTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = coursePrimaryText
            textSize = 25f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val detailTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = courseSecondaryText
            textSize = 21f
        }
        val inactiveTagPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subTextColor
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        // 若本周所有可见天均无本周开课课程，但课表内存在未来课程，则自动兜底展示非本周课程，避免导出纯空白网格
        val hasAnyActiveInWeek = visibleDays.any { day ->
            val resolved = resolvedByDay.getValue(day)
            !resolved.isHoliday && bundle.courses.any { course ->
                course.sessions.any { s ->
                    s.dayOfWeek == resolved.effectiveDayOfWeek &&
                        s.isActiveInWeek(resolved.effectiveWeek)
                }
            }
        }
        val effectiveShowNonCurrent = showNonCurrentWeek || (!hasAnyActiveInWeek && bundle.courses.isNotEmpty())

        fun drawCourseCard(
            colLeft: Float,
            course: io.github.openschedule.core.model.Course,
            session: io.github.openschedule.core.model.CourseSession,
            isCurrentWeek: Boolean
        ) {
            val visualRange = ScheduleDateResolver.resolveVisualNodeRange(session, bundle.timeSlots, maxNodes)
            val startN = visualRange.first
            val endN = visualRange.last
            val span = (endN - startN + 1).coerceAtLeast(1)

            val cardRect = RectF(
                colLeft + 6f,
                bodyTop + (startN - 1) * cellHeight + 6f,
                colLeft + dayColWidth - 6f,
                bodyTop + (startN - 1 + span) * cellHeight - 6f
            )
            val rawInt = colorByCourseId[course.id] ?: Color.parseColor("#FFCC99")
            val baseInt = if (darkMode) darkenColorInt(rawInt) else rawInt
            cardPaint.color = if (isCurrentWeek) baseInt else blendColorInt(cardSurface, baseInt, 0.56f)
            canvas.drawRoundRect(cardRect, 18f, 18f, cardPaint)

            val innerW = (cardRect.width() - 20f).toInt().coerceAtLeast(24)
            val textX = cardRect.left + 10f
            var textY = cardRect.top + 12f
            val maxTextBottom = cardRect.bottom - 10f

            if (!isCurrentWeek) {
                val tag = if (session.isCustomTime) "[非本周·${session.timeLabel()}]" else "[非本周]"
                val tagLayout = StaticLayout.Builder
                    .obtain(tag, 0, tag.length, inactiveTagPaint, innerW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setMaxLines(1)
                    .build()
                canvas.save()
                canvas.clipRect(cardRect.left + 6f, cardRect.top + 6f, cardRect.right - 6f, maxTextBottom)
                canvas.translate(textX, textY)
                tagLayout.draw(canvas)
                canvas.restore()
                textY += tagLayout.height + 3f
            }

            nameTextPaint.alpha = if (isCurrentWeek) 255 else 185
            detailTextPaint.alpha = if (isCurrentWeek) 255 else 170

            val nameLayout = StaticLayout.Builder
                .obtain(course.name, 0, course.name.length, nameTextPaint, innerW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(if (span >= 3) 4 else 3)
                .setLineSpacing(2f, 1.05f)
                .build()

            canvas.save()
            canvas.clipRect(cardRect.left + 6f, cardRect.top + 6f, cardRect.right - 6f, maxTextBottom)
            canvas.translate(textX, textY)
            nameLayout.draw(canvas)
            canvas.restore()
            textY += nameLayout.height + 6f

            val teacher = session.teacherOverride.ifBlank { course.teacher }.trim()
            val detailBody = buildString {
                if (isCurrentWeek && session.isCustomTime) append(session.timeLabel())
                if (session.location.isNotBlank()) {
                    if (isNotEmpty()) append("\n")
                    append("@${session.location.trim()}")
                }
                if (teacher.isNotBlank()) {
                    if (isNotEmpty()) append("\n")
                    append(teacher)
                }
            }
            if (detailBody.isNotBlank() && textY < maxTextBottom - 16f) {
                val detailLayout = StaticLayout.Builder
                    .obtain(detailBody, 0, detailBody.length, detailTextPaint, innerW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setMaxLines(if (span >= 3) 6 else 4)
                    .setLineSpacing(2f, 1.05f)
                    .build()
                canvas.save()
                canvas.clipRect(cardRect.left + 6f, textY, cardRect.right - 6f, maxTextBottom)
                canvas.translate(textX, textY)
                detailLayout.draw(canvas)
                canvas.restore()
            }
        }

        visibleDays.forEachIndexed { idx, day ->
            val resolved = resolvedByDay.getValue(day)
            if (resolved.isHoliday) return@forEachIndexed

            val dayActiveCourses = bundle.courses.flatMap { course ->
                course.sessions
                    .filter { s ->
                        s.dayOfWeek == resolved.effectiveDayOfWeek &&
                            s.isActiveInWeek(resolved.effectiveWeek)
                    }
                    .map { s -> course to s }
            }

            // 同时间段重叠去重，防止长图文字重影
            val visibleActive = mutableListOf<Pair<io.github.openschedule.core.model.Course, io.github.openschedule.core.model.CourseSession>>()
            val sortedActive = dayActiveCourses.sortedWith(
                compareBy(
                    { (_, s) ->
                        val r = ScheduleDateResolver.resolveVisualNodeRange(s, bundle.timeSlots, maxNodes)
                        -(r.last - r.first)
                    },
                    { (c, _) -> c.name }
                )
            )
            for (entry in sortedActive) {
                val r = ScheduleDateResolver.resolveVisualNodeRange(entry.second, bundle.timeSlots, maxNodes)
                val overlaps = visibleActive.any { (_, other) ->
                    val or = ScheduleDateResolver.resolveVisualNodeRange(other, bundle.timeSlots, maxNodes)
                    or.first <= r.last && or.last >= r.first
                }
                if (!overlaps) visibleActive += entry
            }

            val visibleInactive = mutableListOf<Pair<io.github.openschedule.core.model.Course, io.github.openschedule.core.model.CourseSession>>()
            if (effectiveShowNonCurrent && resolved.adjustment == null) {
                val dayInactiveCourses = bundle.courses.flatMap { course ->
                    course.sessions
                        .filter { s ->
                            s.dayOfWeek == day &&
                                !s.isActiveInWeek(week) &&
                                s.weeks.any { w -> w > week }
                        }
                        .map { s -> course to s }
                }.sortedWith(
                    compareBy(
                        { (_, s) -> s.weeks.firstOrNull { it > week } ?: Int.MAX_VALUE },
                        { (_, s) ->
                            val r = ScheduleDateResolver.resolveVisualNodeRange(s, bundle.timeSlots, maxNodes)
                            -(r.last - r.first)
                        },
                        { (c, _) -> c.name }
                    )
                )
                for (entry in dayInactiveCourses) {
                    val r = ScheduleDateResolver.resolveVisualNodeRange(entry.second, bundle.timeSlots, maxNodes)
                    val coveredByActive = dayActiveCourses.any { (_, active) ->
                        val ar = ScheduleDateResolver.resolveVisualNodeRange(active, bundle.timeSlots, maxNodes)
                        ar.first <= r.first && ar.last >= r.last
                    }
                    if (coveredByActive) continue
                    val overlapsPicked = visibleInactive.any { (_, other) ->
                        val or = ScheduleDateResolver.resolveVisualNodeRange(other, bundle.timeSlots, maxNodes)
                        or.first <= r.last && or.last >= r.first
                    }
                    if (!overlapsPicked) visibleInactive += entry
                }
            }

            val colLeft = gridLeft + nodeColWidth + idx * dayColWidth
            visibleInactive.forEach { (course, session) ->
                drawCourseCard(colLeft, course, session, isCurrentWeek = false)
            }
            visibleActive.forEach { (course, session) ->
                drawCourseCard(colLeft, course, session, isCurrentWeek = true)
            }
        }

        // 5. 底部极简落款
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subTextColor
            textSize = 23f
            textAlign = Paint.Align.CENTER
        }
        val adjustmentNote = if (resolvedByDay.values.any { it.adjustment != null }) " · 已含本周调休规则" else ""
        canvas.drawText(
            "简时课表 OpenSchedule$adjustmentNote",
            width / 2f,
            bodyBottom + footerHeight / 2f + 10f,
            footerPaint
        )

        return bitmap
    }

    /** 保存高清课表 PNG 至系统相册（Pictures/OpenSchedule），Android 10+ 零权限直存 */
    fun saveToGallery(context: Context, bitmap: Bitmap, fileName: String): Result<String> = runCatching {
        val safeName = if (fileName.endsWith(".png")) fileName else "$fileName.png"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OpenSchedule")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("无法创建相册图片条目")
            resolver.openOutputStream(uri)?.use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG 压缩写入失败" }
            } ?: error("无法打开输出流")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "相册 Pictures/OpenSchedule/$safeName"
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "OpenSchedule").apply { mkdirs() }
            val outFile = File(dir, safeName)
            FileOutputStream(outFile).use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG 压缩写入失败" }
            }
            outFile.absolutePath
        }
    }

    /** 将高清课表 PNG 写入缓存目录并调起系统分享（微信/QQ/相册/设为壁纸） */
    fun shareImage(context: Context, bitmap: Bitmap, fileName: String): Result<Unit> = runCatching {
        val safeName = if (fileName.endsWith(".png")) fileName else "$fileName.png"
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, safeName)
        FileOutputStream(file).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG 导出失败" }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享高清课表长图"))
    }

    /** 将 .ics 日历文本写入缓存并调起系统分享，可直接用手机自带日历/手表导入 */
    fun shareIcsFile(context: Context, content: String, fileName: String): Result<Unit> = runCatching {
        val safeName = if (fileName.endsWith(".ics")) fileName else "$fileName.ics"
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, safeName)
        file.writeText(content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/calendar"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "用系统日历打开或分享 .ics"))
    }

    private fun blendColorInt(baseColor: Int, fgColor: Int, fgWeight: Float): Int {
        val w = fgWeight.coerceIn(0f, 1f)
        val inv = 1f - w
        val r = (Color.red(baseColor) * inv + Color.red(fgColor) * w).toInt().coerceIn(0, 255)
        val g = (Color.green(baseColor) * inv + Color.green(fgColor) * w).toInt().coerceIn(0, 255)
        val b = (Color.blue(baseColor) * inv + Color.blue(fgColor) * w).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun darkenColorInt(colorInt: Int): Int {
        val r = (Color.red(colorInt) * 0.42f + 16f).toInt().coerceIn(0, 255)
        val g = (Color.green(colorInt) * 0.42f + 18f).toInt().coerceIn(0, 255)
        val b = (Color.blue(colorInt) * 0.42f + 24f).toInt().coerceIn(0, 255)
        return Color.argb(255, r, g, b)
    }
}
