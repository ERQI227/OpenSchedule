package io.github.openschedule.core.database

import androidx.room.withTransaction
import io.github.openschedule.core.database.entity.CampusItemEntity
import io.github.openschedule.core.database.entity.CourseEntity
import io.github.openschedule.core.database.entity.CourseOverrideEntity
import io.github.openschedule.core.database.entity.CourseSessionEntity
import io.github.openschedule.core.database.entity.ScheduleAdjustmentEntity
import io.github.openschedule.core.database.entity.ScheduleEntity
import io.github.openschedule.core.database.entity.ScheduleWithDetailsRelation
import io.github.openschedule.core.database.entity.TimeSlotEntity
import io.github.openschedule.core.model.AdjustmentType
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.CampusItemCategory
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseOverride
import io.github.openschedule.core.model.CourseOverrideType
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.DefaultTimeSlots
import io.github.openschedule.core.model.ImportStrategy
import io.github.openschedule.core.model.ScheduleAdjustment
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.ScheduleValidator
import io.github.openschedule.core.model.SessionSource
import io.github.openschedule.core.model.TimeSlot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/** 课表本地仓库：统一封装事务导入、单课维护与实体映射 */
class ScheduleRepository(private val database: AppDatabase) {
    private val dao = database.scheduleDao()
    private val campusItemDao = database.campusItemDao()
    private val json = Json { ignoreUnknownKeys = true }

    fun observeAllSchedules(): Flow<List<ScheduleConfig>> =
        dao.observeAllSchedules().map { list -> list.map { it.toDomain() } }

    fun observeCurrentScheduleBundle(): Flow<ScheduleBundle?> =
        dao.observeCurrentScheduleDetails().map { it?.toDomain() }

    /** 实时观察全部校园待办、课表异动与通知记录 */
    fun observeCampusItems(): Flow<List<CampusItem>> =
        campusItemDao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun getAllCampusItemsOnce(): List<CampusItem> =
        campusItemDao.getAllOnce().map { it.toDomain() }

    suspend fun getActiveRemindableCampusItemsOnce(): List<CampusItem> =
        campusItemDao.getActiveRemindableOnce().map { it.toDomain() }

    suspend fun upsertCampusItem(item: CampusItem): Long {
        val entity = item.toEntity()
        return if (entity.id > 0L) {
            campusItemDao.update(entity)
            entity.id
        } else {
            campusItemDao.insert(entity)
        }
    }

    suspend fun setCampusItemCompleted(id: Long, completed: Boolean) {
        campusItemDao.setCompleted(
            id = id,
            completed = completed,
            completedAt = if (completed) System.currentTimeMillis() else null
        )
    }

    suspend fun deleteCampusItem(id: Long) {
        campusItemDao.deleteById(id)
    }

    suspend fun clearCompletedCampusItems() {
        campusItemDao.deleteAllCompleted()
    }

    /** 首次启动确保存在一个默认课表 */
    suspend fun ensureDefaultSchedule() {
        if (dao.countSchedules() > 0) return
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val initialBundle = ScheduleBundle(
            schedule = ScheduleConfig(
                name = "默认学期课表",
                startDate = monday.toString(),
                totalWeeks = 20,
                weekStartDay = 1,
                maxNodesPerDay = 12,
                isCurrent = true
            ),
            timeSlots = DefaultTimeSlots.standard12(),
            courses = emptyList()
        )
        importBundle(initialBundle, ImportStrategy.NEW_SCHEDULE)
    }

    suspend fun switchSchedule(scheduleId: Long) {
        dao.switchCurrentSchedule(scheduleId)
    }

    /** 新建空白课表并可选择立即切换为当前课表 */
    suspend fun createEmptySchedule(
        name: String,
        startDate: String,
        totalWeeks: Int = 20,
        weekStartDay: Int = 1,
        maxNodesPerDay: Int = 12,
        switchToNew: Boolean = true
    ): Long {
        val trimmedName = name.trim().ifBlank { "未命名课表" }
        return database.withTransaction {
            if (switchToNew) {
                dao.clearCurrentFlags()
            }
            val newId = dao.insertSchedule(
                ScheduleEntity(
                    name = trimmedName,
                    startDate = startDate,
                    totalWeeks = totalWeeks.coerceIn(1, 30),
                    weekStartDay = if (weekStartDay == 7) 7 else 1,
                    maxNodesPerDay = maxNodesPerDay.coerceIn(8, 24),
                    isCurrent = switchToNew
                )
            )
            dao.insertTimeSlots(
                DefaultTimeSlots.standard12().map {
                    TimeSlotEntity(
                        scheduleId = newId,
                        node = it.node,
                        startTime = it.startTime,
                        endTime = it.endTime
                    )
                }
            )
            newId
        }
    }

    /** 删除指定课表（至少保留 1 份；删除当前课表时自动切换到剩余第一份） */
    suspend fun deleteSchedule(scheduleId: Long): Boolean {
        return database.withTransaction {
            val all = dao.getAllSchedulesOnce()
            if (all.size <= 1) return@withTransaction false
            val target = all.firstOrNull { it.id == scheduleId } ?: return@withTransaction false
            dao.deleteSchedule(scheduleId)
            if (target.isCurrent) {
                val fallback = all.firstOrNull { it.id != scheduleId }
                if (fallback != null) {
                    dao.markCurrentSchedule(fallback.id)
                }
            }
            true
        }
    }

    suspend fun updateScheduleConfig(config: ScheduleConfig) {
        dao.updateSchedule(
            ScheduleEntity(
                id = config.id,
                name = config.name,
                startDate = config.startDate,
                totalWeeks = config.totalWeeks,
                weekStartDay = config.weekStartDay,
                maxNodesPerDay = config.maxNodesPerDay,
                isCurrent = config.isCurrent
            )
        )
    }

    suspend fun updateTimeSlots(scheduleId: Long, slots: List<TimeSlot>) {
        database.withTransaction {
            dao.deleteTimeSlotsBySchedule(scheduleId)
            dao.insertTimeSlots(
                slots.map {
                    TimeSlotEntity(
                        scheduleId = scheduleId,
                        node = it.node,
                        startTime = it.startTime,
                        endTime = it.endTime
                    )
                }
            )
        }
    }

    suspend fun upsertCourse(scheduleId: Long, course: Course): Long {
        return database.withTransaction {
            val uid = course.courseId.ifBlank { UUID.randomUUID().toString() }
            val color = if (CoursePalette.isValidHexColor(course.colorHex)) {
                course.colorHex
            } else {
                CoursePalette.pickForName(course.name)
            }
            val courseId = if (course.id > 0L) {
                dao.updateCourse(
                    CourseEntity(
                        id = course.id,
                        scheduleId = scheduleId,
                        courseUid = uid,
                        name = course.name.trim(),
                        defaultTeacher = course.teacher.trim(),
                        colorHex = color,
                        credit = course.credit,
                        note = course.note.trim()
                    )
                )
                dao.deleteSessionsByCourse(course.id)
                course.id
            } else {
                dao.insertCourse(
                    CourseEntity(
                        scheduleId = scheduleId,
                        courseUid = uid,
                        name = course.name.trim(),
                        defaultTeacher = course.teacher.trim(),
                        colorHex = color,
                        credit = course.credit,
                        note = course.note.trim()
                    )
                )
            }
            dao.insertSessions(course.sessions.map { it.toEntity(courseId) })
            courseId
        }
    }

    suspend fun deleteCourse(courseId: Long) {
        dao.deleteCourse(courseId)
    }

    /** 新增或覆盖指定日期的放假/调休规则 */
    suspend fun upsertAdjustment(scheduleId: Long, adjustment: ScheduleAdjustment): Long {
        return dao.upsertAdjustment(adjustment.toEntity(scheduleId))
    }

    /** 删除单条放假/调休规则 */
    suspend fun deleteAdjustment(adjustmentId: Long) {
        dao.deleteAdjustment(adjustmentId)
    }

    /** 新增或修改单节课程临时微调记录（仅当日停课 / 换教室 / 临时加课） */
    suspend fun upsertCourseOverride(scheduleId: Long, override: CourseOverride): Long {
        return dao.upsertCourseOverride(override.toEntity(scheduleId))
    }

    /** 删除单条单节临时微调记录（恢复该日原样） */
    suspend fun deleteCourseOverride(overrideId: Long) {
        dao.deleteCourseOverride(overrideId)
    }

    suspend fun getCurrentScheduleBundleOnce(): ScheduleBundle? =
        dao.getCurrentScheduleDetails()?.toDomain()

    /**
     * 事务化导入课表：任意写入失败自动回滚
     * @param replaceTimeSlots 覆盖当前课表时是否一并覆写作息时间表（拾光纯课程表 / OCR / 网页导入不含作息时传 false，避免抹掉用户自定义作息）
     * @return 最终生效的 scheduleId 以及合并时跳过的重复排课数
     */
    suspend fun importBundle(
        bundle: ScheduleBundle,
        strategy: ImportStrategy,
        replaceTimeSlots: Boolean = true
    ): Pair<Long, Int> {
        return database.withTransaction {
            val result = when (strategy) {
                ImportStrategy.NEW_SCHEDULE -> {
                    dao.clearCurrentFlags()
                    val slotsToInsert = bundle.timeSlots.ifEmpty {
                        DefaultTimeSlots.standard12().take(bundle.schedule.maxNodesPerDay.coerceIn(1, 12))
                    }
                    val newId = dao.insertSchedule(
                        ScheduleEntity(
                            name = bundle.schedule.name,
                            startDate = bundle.schedule.startDate,
                            totalWeeks = bundle.schedule.totalWeeks,
                            weekStartDay = bundle.schedule.weekStartDay,
                            maxNodesPerDay = maxOf(bundle.schedule.maxNodesPerDay, slotsToInsert.size).coerceIn(1, 24),
                            isCurrent = true
                        )
                    )
                    dao.insertTimeSlots(
                        slotsToInsert.map {
                            TimeSlotEntity(
                                scheduleId = newId,
                                node = it.node,
                                startTime = it.startTime,
                                endTime = it.endTime
                            )
                        }
                    )
                    insertCoursesWithSessions(newId, bundle.courses)
                    if (bundle.adjustments.isNotEmpty()) {
                        // 导入调休必须归零主键，避免按原 id 覆盖/误删其他课表的调休记录
                        dao.upsertAdjustments(bundle.adjustments.map { it.copy(id = 0L).toEntity(newId) })
                    }
                    if (bundle.courseOverrides.isNotEmpty()) {
                        dao.upsertCourseOverrides(bundle.courseOverrides.map { it.copy(id = 0L).toEntity(newId) })
                    }
                    newId to 0
                }

                ImportStrategy.REPLACE_CURRENT -> {
                    val current = dao.getCurrentScheduleDetails()
                    if (current == null) {
                        return@withTransaction importBundle(bundle, ImportStrategy.NEW_SCHEDULE, replaceTimeSlots)
                    }
                    val targetId = current.schedule.id
                    dao.deleteCoursesBySchedule(targetId)
                    val shouldReplaceSlots = replaceTimeSlots && bundle.timeSlots.isNotEmpty()
                    if (shouldReplaceSlots) {
                        dao.deleteTimeSlotsBySchedule(targetId)
                        dao.insertTimeSlots(
                            bundle.timeSlots.map {
                                TimeSlotEntity(
                                    scheduleId = targetId,
                                    node = it.node,
                                    startTime = it.startTime,
                                    endTime = it.endTime
                                )
                            }
                        )
                    }
                    val effectiveMaxNodes = if (shouldReplaceSlots) {
                        maxOf(bundle.schedule.maxNodesPerDay, bundle.timeSlots.size).coerceIn(1, 24)
                    } else {
                        maxOf(current.schedule.maxNodesPerDay, current.timeSlots.size, bundle.schedule.maxNodesPerDay).coerceIn(1, 24)
                    }
                    // 同步更新学期开学日、总周数、周起始日与每日节数，避免覆盖导入后学期配置仍停留在旧值
                    dao.updateSchedule(
                        current.schedule.copy(
                            startDate = bundle.schedule.startDate.ifBlank { current.schedule.startDate },
                            totalWeeks = bundle.schedule.totalWeeks.coerceIn(1, 30),
                            weekStartDay = if (bundle.schedule.weekStartDay == 7) 7 else 1,
                            maxNodesPerDay = effectiveMaxNodes
                        )
                    )
                    insertCoursesWithSessions(targetId, bundle.courses)
                    dao.deleteAdjustmentsBySchedule(targetId)
                    if (bundle.adjustments.isNotEmpty()) {
                        dao.upsertAdjustments(bundle.adjustments.map { it.copy(id = 0L).toEntity(targetId) })
                    }
                    dao.deleteCourseOverridesBySchedule(targetId)
                    if (bundle.courseOverrides.isNotEmpty()) {
                        dao.upsertCourseOverrides(bundle.courseOverrides.map { it.copy(id = 0L).toEntity(targetId) })
                    }
                    targetId to 0
                }

                ImportStrategy.MERGE_CURRENT -> {
                    val current = dao.getCurrentScheduleDetails()
                    if (current == null) {
                        return@withTransaction importBundle(bundle, ImportStrategy.NEW_SCHEDULE, replaceTimeSlots)
                    }
                    val targetId = current.schedule.id
                    val existingBundle = current.toDomain()
                    val existingFingerprints = existingBundle.courses
                        .flatMap { c -> c.sessions.map { s -> ScheduleValidator.sessionFingerprint(c.name, s) } }
                        .toMutableSet()
                    // 使用可变映射表，防止同一次导入包含多条同名课程时重复新建多门同名课
                    val existingCourseIdByName = current.courses
                        .associate { it.course.name.trim() to it.course.id }
                        .toMutableMap()

                    var skipped = 0
                    for (incoming in bundle.courses) {
                        val freshSessions = incoming.sessions.filter { session ->
                            val fp = ScheduleValidator.sessionFingerprint(incoming.name, session)
                            val isNew = existingFingerprints.add(fp)
                            if (!isNew) skipped++
                            isNew
                        }
                        if (freshSessions.isEmpty()) continue

                        val cleanName = incoming.name.trim()
                        val matchedCourseId = existingCourseIdByName[cleanName]
                        if (matchedCourseId != null) {
                            dao.insertSessions(freshSessions.map { it.toEntity(matchedCourseId) })
                        } else {
                            val newCourseId = dao.insertCourse(
                                CourseEntity(
                                    scheduleId = targetId,
                                    courseUid = incoming.courseId.ifBlank { UUID.randomUUID().toString() },
                                    name = cleanName,
                                    defaultTeacher = incoming.teacher.trim(),
                                    colorHex = incoming.colorHex,
                                    credit = incoming.credit,
                                    note = incoming.note.trim()
                                )
                            )
                            existingCourseIdByName[cleanName] = newCourseId
                            dao.insertSessions(freshSessions.map { it.toEntity(newCourseId) })
                        }
                    }
                    // 合并缺失日期的调休规则（保留已有同日规则，且强制归零主键）
                    if (bundle.adjustments.isNotEmpty()) {
                        val existingAdjDates = existingBundle.adjustments.map { it.date.trim() }.toSet()
                        val freshAdjustments = bundle.adjustments
                            .filterNot { it.date.trim() in existingAdjDates }
                            .map { it.copy(id = 0L).toEntity(targetId) }
                        if (freshAdjustments.isNotEmpty()) {
                            dao.upsertAdjustments(freshAdjustments)
                        }
                    }
                    // 合并缺失的单节临时微调记录（按内容指纹去重）
                    if (bundle.courseOverrides.isNotEmpty()) {
                        val existingOverrideKeys = existingBundle.courseOverrides
                            .map { courseOverrideFingerprint(it) }
                            .toMutableSet()
                        val freshOverrides = bundle.courseOverrides
                            .filter { existingOverrideKeys.add(courseOverrideFingerprint(it)) }
                            .map { it.copy(id = 0L).toEntity(targetId) }
                        if (freshOverrides.isNotEmpty()) {
                            dao.upsertCourseOverrides(freshOverrides)
                        }
                    }
                    targetId to skipped
                }
            }

            // 同步恢复备份中的待办/课表异动/通知原文（按内容指纹无损去重，绝不删除现有记录）
            if (bundle.campusItems.isNotEmpty()) {
                val existingItemFingerprints = campusItemDao.getAllOnce()
                    .map { campusItemFingerprint(it.toDomain()) }
                    .toMutableSet()
                val freshItems = bundle.campusItems.filter { incoming ->
                    existingItemFingerprints.add(campusItemFingerprint(incoming))
                }.map { it.copy(id = 0L).toEntity() }
                if (freshItems.isNotEmpty()) {
                    campusItemDao.insertAll(freshItems)
                }
            }

            result
        }
    }

    private fun campusItemFingerprint(item: CampusItem): String {
        return "${item.category.name}|${item.title.trim()}|${item.courseName.trim()}|${item.dueAtMillis ?: -1L}|${item.content.trim()}"
    }

    private suspend fun insertCoursesWithSessions(scheduleId: Long, courses: List<Course>) {
        for (course in courses) {
            val courseId = dao.insertCourse(
                CourseEntity(
                    scheduleId = scheduleId,
                    courseUid = course.courseId.ifBlank { UUID.randomUUID().toString() },
                    name = course.name.trim(),
                    defaultTeacher = course.teacher.trim(),
                    colorHex = course.colorHex,
                    credit = course.credit,
                    note = course.note.trim()
                )
            )
            dao.insertSessions(course.sessions.map { it.toEntity(courseId) })
        }
    }

    private fun ScheduleEntity.toDomain() = ScheduleConfig(
        id = id,
        name = name,
        startDate = startDate,
        totalWeeks = totalWeeks,
        weekStartDay = weekStartDay,
        maxNodesPerDay = maxNodesPerDay,
        isCurrent = isCurrent
    )

    private fun ScheduleWithDetailsRelation.toDomain(): ScheduleBundle {
        val slots = timeSlots
            .sortedBy { it.node }
            .map { TimeSlot(it.node, it.startTime, it.endTime) }
        val domainCourses = courses.map { rel ->
            Course(
                id = rel.course.id,
                courseId = rel.course.courseUid,
                name = rel.course.name,
                teacher = rel.course.defaultTeacher,
                colorHex = rel.course.colorHex,
                credit = rel.course.credit,
                note = rel.course.note,
                sessions = rel.sessions.map { s ->
                    val weeks = runCatching { json.decodeFromString<List<Int>>(s.weeksJson) }.getOrDefault(emptyList())
                    CourseSession(
                        id = s.id,
                        dayOfWeek = s.dayOfWeek,
                        isCustomTime = s.isCustomTime,
                        startNode = s.startNode,
                        endNode = s.endNode,
                        customStartTime = s.customStartTime,
                        customEndTime = s.customEndTime,
                        weeks = weeks,
                        location = s.location,
                        teacherOverride = s.teacherOverride,
                        source = runCatching { SessionSource.valueOf(s.sourceType) }.getOrDefault(SessionSource.MANUAL)
                    )
                }
            )
        }
        val domainAdjustments = adjustments
            .sortedBy { it.date }
            .map { a ->
                ScheduleAdjustment(
                    id = a.id,
                    date = a.date,
                    type = runCatching { AdjustmentType.valueOf(a.type) }.getOrDefault(AdjustmentType.HOLIDAY),
                    sourceDate = a.sourceDate,
                    sourceDayOfWeek = a.sourceDayOfWeek,
                    note = a.note
                )
            }
        val domainOverrides = courseOverrides
            .sortedWith(compareBy<CourseOverrideEntity> { it.date }.thenBy { it.id })
            .map { o ->
                CourseOverride(
                    id = o.id,
                    date = o.date,
                    type = runCatching { CourseOverrideType.valueOf(o.type) }.getOrDefault(CourseOverrideType.MODIFY_ONCE),
                    courseName = o.courseName,
                    targetStartNode = o.targetStartNode,
                    targetEndNode = o.targetEndNode,
                    isCustomTime = o.isCustomTime,
                    newStartNode = o.newStartNode,
                    newEndNode = o.newEndNode,
                    customStartTime = o.customStartTime,
                    customEndTime = o.customEndTime,
                    newLocation = o.newLocation,
                    newTeacher = o.newTeacher,
                    colorHex = o.colorHex,
                    note = o.note
                )
            }
        return ScheduleBundle(
            schedule = schedule.toDomain(),
            timeSlots = slots,
            courses = domainCourses,
            adjustments = domainAdjustments,
            courseOverrides = domainOverrides
        )
    }

    private fun courseOverrideFingerprint(o: CourseOverride): String =
        "${o.date.trim()}|${o.type.name}|${o.courseName.trim()}|${o.targetStartNode}|${o.newStartNode}|${o.newLocation.trim()}"

    private fun CourseOverride.toEntity(scheduleId: Long) = CourseOverrideEntity(
        id = id,
        scheduleId = scheduleId,
        date = date.trim(),
        type = type.name,
        courseName = courseName.trim(),
        targetStartNode = targetStartNode,
        targetEndNode = targetEndNode,
        isCustomTime = isCustomTime,
        newStartNode = newStartNode,
        newEndNode = newEndNode,
        customStartTime = customStartTime?.trim()?.takeIf { it.isNotBlank() },
        customEndTime = customEndTime?.trim()?.takeIf { it.isNotBlank() },
        newLocation = newLocation.trim(),
        newTeacher = newTeacher.trim(),
        colorHex = colorHex.trim(),
        note = note.trim()
    )

    private fun ScheduleAdjustment.toEntity(scheduleId: Long) = ScheduleAdjustmentEntity(
        id = id,
        scheduleId = scheduleId,
        date = date.trim(),
        type = type.name,
        sourceDate = sourceDate?.trim()?.takeIf { it.isNotBlank() },
        sourceDayOfWeek = sourceDayOfWeek?.coerceIn(1, 7),
        note = note.trim()
    )

    private fun CourseSession.toEntity(courseId: Long) = CourseSessionEntity(
        courseId = courseId,
        dayOfWeek = dayOfWeek,
        isCustomTime = isCustomTime,
        startNode = startNode,
        endNode = endNode,
        customStartTime = customStartTime,
        customEndTime = customEndTime,
        weeksJson = json.encodeToString(weeks.distinct().sorted()),
        location = location.trim(),
        teacherOverride = teacherOverride.trim(),
        sourceType = source.name
    )

    private fun CampusItemEntity.toDomain() = CampusItem(
        id = id,
        category = runCatching { CampusItemCategory.valueOf(category) }.getOrDefault(CampusItemCategory.TODO),
        courseName = courseName,
        colorHex = colorHex,
        title = title,
        content = content,
        dueAtMillis = dueAtMillis,
        remindBeforeMinutes = remindBeforeMinutes,
        isCompleted = isCompleted,
        completedAtMillis = completedAtMillis,
        sourceText = sourceText,
        createdAtMillis = createdAtMillis
    )

    private fun CampusItem.toEntity() = CampusItemEntity(
        id = id,
        category = category.name,
        courseName = courseName.trim(),
        colorHex = if (CoursePalette.isValidHexColor(colorHex)) colorHex else "#FFCC99",
        title = title.trim(),
        content = content.trim(),
        dueAtMillis = dueAtMillis,
        remindBeforeMinutes = remindBeforeMinutes.coerceAtLeast(0),
        isCompleted = isCompleted,
        completedAtMillis = completedAtMillis,
        sourceText = sourceText.trim(),
        createdAtMillis = createdAtMillis
    )
}
