package io.github.openschedule.core.database

import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException

/**
 * Room 数据库版本迁移自动化测试（基于真实 SQLite 引擎 + 导出 Schema JSON 逐表逐列逐索引断言）：
 * - 验证 MIGRATION_1_2（新增 schedule_adjustments 与唯一索引，保留旧课表且级联外键生效）
 * - 验证 MIGRATION_2_3（新增 campus_items 与查询索引，保留旧课表与调休）
 * - 验证 v1 -> v2 -> v3 连续跨版本无损升级与 3.json 结构 100% 一致
 */
class AppDatabaseMigrationTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun loadSchemaFile(version: Int): File {
        val candidates = listOf(
            File("schemas/io.github.openschedule.core.database.AppDatabase/$version.json"),
            File("core-database/schemas/io.github.openschedule.core.database.AppDatabase/$version.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("未找到 Room Schema 文件 $version.json，当前工作目录：${File(".").absolutePath}")
    }

    private fun openMemorySqlite(): Connection {
        val conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        conn.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
        return conn
    }

    private fun wrapAsSupportDb(conn: Connection): SupportSQLiteDatabase {
        return Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            when (method.name) {
                "execSQL" -> {
                    val sql = args[0] as String
                    conn.createStatement().use { it.execute(sql) }
                    null
                }
                "toString" -> "JdbcSupportSQLiteDatabaseProxy"
                else -> throw UnsupportedOperationException("迁移测试未实现方法: ${method.name}")
            }
        } as SupportSQLiteDatabase
    }

    /** 按 Room 导出的 N.json 建全量表与索引 */
    private fun applySchemaFromJson(conn: Connection, version: Int) {
        val root = json.parseToJsonElement(loadSchemaFile(version).readText()).jsonObject
        val entities = root.getValue("database").jsonObject.getValue("entities").jsonArray
        conn.createStatement().use { stmt ->
            for (entityEl in entities) {
                val entity = entityEl.jsonObject
                val tableName = entity.getValue("tableName").jsonPrimitive.content
                val createSql = entity.getValue("createSql").jsonPrimitive.content
                    .replace("\${TABLE_NAME}", tableName)
                stmt.execute(createSql)
                for (indexEl in entity.getValue("indices").jsonArray) {
                    val idxSql = indexEl.jsonObject.getValue("createSql").jsonPrimitive.content
                        .replace("\${TABLE_NAME}", tableName)
                    stmt.execute(idxSql)
                }
            }
        }
    }

    /** 校验当前 SQLite 库中的表、列定义（列名/类型/非空）与索引完全匹配目标版本 N.json */
    private fun assertDatabaseMatchesSchema(conn: Connection, targetVersion: Int) {
        val root = json.parseToJsonElement(loadSchemaFile(targetVersion).readText()).jsonObject
        val entities = root.getValue("database").jsonObject.getValue("entities").jsonArray

        val expectedTables = mutableSetOf<String>()
        for (entityEl in entities) {
            val entity = entityEl.jsonObject
            val tableName = entity.getValue("tableName").jsonPrimitive.content
            expectedTables += tableName

            // 1. 校验每个表的列定义（name, type, notnull）
            val actualColumns = mutableMapOf<String, Pair<String, Boolean>>()
            conn.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA table_info(`$tableName`)").use { rs ->
                    while (rs.next()) {
                        val colName = rs.getString("name")
                        val colType = rs.getString("type").uppercase()
                        val notNull = rs.getInt("notnull") == 1
                        actualColumns[colName] = colType to notNull
                    }
                }
            }

            val expectedFields = entity.getValue("fields").jsonArray
            assertEquals("表 $tableName 列数量与 v$targetVersion 不匹配", expectedFields.size, actualColumns.size)
            for (fieldEl in expectedFields) {
                val field = fieldEl.jsonObject
                val colName = field.getValue("columnName").jsonPrimitive.content
                val affinity = field.getValue("affinity").jsonPrimitive.content.uppercase()
                val notNull = field.getValue("notNull").jsonPrimitive.boolean
                val actual = actualColumns[colName]
                assertTrue("表 $tableName 缺少列 $colName", actual != null)
                assertEquals("表 $tableName.$colName 类型不匹配", affinity, actual!!.first)
                assertEquals("表 $tableName.$colName NOT NULL 约束不匹配", notNull, actual.second)
            }

            // 2. 校验每个表的显式索引名称、唯一性与列序
            val actualIndices = mutableMapOf<String, Pair<Boolean, List<String>>>()
            conn.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA index_list(`$tableName`)").use { rs ->
                    while (rs.next()) {
                        val idxName = rs.getString("name")
                        if (idxName.startsWith("sqlite_autoindex_")) continue
                        val unique = rs.getInt("unique") == 1
                        val cols = mutableListOf<String>()
                        conn.createStatement().use { colStmt ->
                            colStmt.executeQuery("PRAGMA index_info(`$idxName`)").use { crs ->
                                while (crs.next()) {
                                    cols += crs.getString("name")
                                }
                            }
                        }
                        actualIndices[idxName] = unique to cols
                    }
                }
            }

            val expectedIndices = entity.getValue("indices").jsonArray
            assertEquals("表 $tableName 索引数量不匹配", expectedIndices.size, actualIndices.size)
            for (idxEl in expectedIndices) {
                val idxObj = idxEl.jsonObject
                val idxName = idxObj.getValue("name").jsonPrimitive.content
                val expectedUnique = idxObj.getValue("unique").jsonPrimitive.boolean
                val expectedCols = idxObj.getValue("columnNames").jsonArray.map { it.jsonPrimitive.content }
                val actual = actualIndices[idxName]
                assertTrue("表 $tableName 缺少索引 $idxName", actual != null)
                assertEquals("索引 $idxName 唯一性不匹配", expectedUnique, actual!!.first)
                assertEquals("索引 $idxName 列列表不匹配", expectedCols, actual.second)
            }
        }

        // 校验不存在多余或缺失的业务表
        val actualTables = mutableSetOf<String>()
        conn.createStatement().use { stmt ->
            stmt.executeQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'").use { rs ->
                while (rs.next()) {
                    actualTables += rs.getString("name")
                }
            }
        }
        assertEquals("v$targetVersion 表清单不匹配", expectedTables, actualTables)
    }

    @Test
    fun `migration 1 to 2 creates adjustments table preserves legacy schedules and enforces constraints`() {
        openMemorySqlite().use { conn ->
            applySchemaFromJson(conn, version = 1)
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    INSERT INTO schedules (id, name, start_date, total_weeks, week_start_day, max_nodes_per_day, is_current, ui_config_json)
                    VALUES (1, '2026秋季课表', '2026-08-31', 20, 1, 12, 1, NULL)
                    """.trimIndent()
                )
            }

            AppDatabase.MIGRATION_1_2.migrate(wrapAsSupportDb(conn))
            assertDatabaseMatchesSchema(conn, targetVersion = 2)

            // 校验老课表完好无损
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT name, total_weeks FROM schedules WHERE id = 1").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("2026秋季课表", rs.getString(1))
                    assertEquals(20, rs.getInt(2))
                }
            }

            // 校验新表写入与 (schedule_id, date) 唯一约束
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    INSERT INTO schedule_adjustments (schedule_id, date, type, source_date, source_day_of_week, note)
                    VALUES (1, '2026-10-01', 'HOLIDAY', NULL, NULL, '国庆放假')
                    """.trimIndent()
                )
            }
            try {
                conn.createStatement().use { stmt ->
                    stmt.execute(
                        """
                        INSERT INTO schedule_adjustments (schedule_id, date, type, source_date, source_day_of_week, note)
                        VALUES (1, '2026-10-01', 'HOLIDAY', NULL, NULL, '重复日期应触发唯一索引异常')
                        """.trimIndent()
                    )
                }
                fail("同日重复调休记录理应触发 UNIQUE 约束异常")
            } catch (_: SQLException) {
                // 预期捕获唯一索引约束异常
            }

            // 校验外键 ON DELETE CASCADE
            conn.createStatement().use { stmt ->
                stmt.execute("DELETE FROM schedules WHERE id = 1")
                stmt.executeQuery("SELECT COUNT(*) FROM schedule_adjustments").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(0, rs.getInt(1))
                }
            }
        }
    }

    @Test
    fun `migration 2 to 3 creates campus_items table and preserves schedules and adjustments`() {
        openMemorySqlite().use { conn ->
            applySchemaFromJson(conn, version = 2)
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    INSERT INTO schedules (id, name, start_date, total_weeks, week_start_day, max_nodes_per_day, is_current, ui_config_json)
                    VALUES (1, '2026秋季课表', '2026-08-31', 20, 1, 12, 1, NULL)
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    INSERT INTO schedule_adjustments (schedule_id, date, type, source_date, source_day_of_week, note)
                    VALUES (1, '2026-10-10', 'SWAP_DAY', '2026-10-05', 1, '国庆调休')
                    """.trimIndent()
                )
            }

            AppDatabase.MIGRATION_2_3.migrate(wrapAsSupportDb(conn))
            assertDatabaseMatchesSchema(conn, targetVersion = 3)

            // 验证旧调休完好并可正常插入待办记录
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT note FROM schedule_adjustments WHERE date = '2026-10-10'").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("国庆调休", rs.getString(1))
                }
                stmt.execute(
                    """
                    INSERT INTO campus_items (category, course_name, color_hex, title, content, due_at_millis, remind_before_minutes, is_completed, completed_at_millis, source_text, created_at_millis)
                    VALUES ('TODO', '高等数学', '#99C8FF', '提交作业', '第三章习题', 1796558400000, 60, 0, NULL, '原文', 1796500000000)
                    """.trimIndent()
                )
                stmt.executeQuery("SELECT title, remind_before_minutes FROM campus_items").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("提交作业", rs.getString(1))
                    assertEquals(60, rs.getInt(2))
                }
            }
        }
    }

    @Test
    fun `full migration path 1 to 3 matches version 3 schema exactly`() {
        openMemorySqlite().use { conn ->
            applySchemaFromJson(conn, version = 1)
            val supportDb = wrapAsSupportDb(conn)
            AppDatabase.MIGRATION_1_2.migrate(supportDb)
            AppDatabase.MIGRATION_2_3.migrate(supportDb)
            assertDatabaseMatchesSchema(conn, targetVersion = 3)
        }
    }

    @Test
    fun `migration 3 to 4 creates course_overrides table with cascade FK and preserves existing data`() {
        openMemorySqlite().use { conn ->
            applySchemaFromJson(conn, version = 3)
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    INSERT INTO schedules (id, name, start_date, total_weeks, week_start_day, max_nodes_per_day, is_current, ui_config_json)
                    VALUES (1, '2026秋季课表', '2026-08-31', 20, 1, 12, 1, NULL)
                    """.trimIndent()
                )
            }

            AppDatabase.MIGRATION_3_4.migrate(wrapAsSupportDb(conn))
            assertDatabaseMatchesSchema(conn, targetVersion = 4)

            // 验证可正常写入单节临时微调，且删除课表时级联清空
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    INSERT INTO course_overrides (schedule_id, date, type, course_name, target_start_node, target_end_node, is_custom_time, new_start_node, new_end_node, custom_start_time, custom_end_time, new_location, new_teacher, color_hex, note)
                    VALUES (1, '2026-12-10', 'MODIFY_ONCE', '高等数学A', 1, 2, 0, 3, 4, NULL, NULL, '教二楼305', '张教授', '', '临时换教室')
                    """.trimIndent()
                )
                stmt.executeQuery("SELECT new_location FROM course_overrides WHERE schedule_id = 1").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("教二楼305", rs.getString(1))
                }
                stmt.execute("DELETE FROM schedules WHERE id = 1")
                stmt.executeQuery("SELECT COUNT(*) FROM course_overrides").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(0, rs.getInt(1))
                }
            }
        }
    }

    @Test
    fun `full migration path 1 to 4 matches version 4 schema exactly`() {
        openMemorySqlite().use { conn ->
            applySchemaFromJson(conn, version = 1)
            val supportDb = wrapAsSupportDb(conn)
            AppDatabase.MIGRATION_1_2.migrate(supportDb)
            AppDatabase.MIGRATION_2_3.migrate(supportDb)
            AppDatabase.MIGRATION_3_4.migrate(supportDb)
            assertDatabaseMatchesSchema(conn, targetVersion = 4)
        }
    }
}
