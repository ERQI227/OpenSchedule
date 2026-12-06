package io.github.openschedule.ui.schedule

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.WeekUtils

/** 全局课程管理页 */
@Composable
fun CourseListScreen(
    bundle: ScheduleBundle?,
    onSaveCourse: (Course) -> Unit,
    onDeleteCourse: (Long) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var editingCourse by remember { mutableStateOf<Course?>(null) }

    val courses = remember(bundle, query) {
        bundle?.courses.orEmpty().filter {
            query.isBlank() || it.name.contains(query, ignoreCase = true) || it.teacher.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("搜索课程名或教师") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "共 ${courses.size} 门课程",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(courses, key = { it.id }) { course ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingCourse = course }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(course.name, fontWeight = FontWeight.Bold)
                            val summary = course.sessions.joinToString(" | ") { s ->
                                "${WeekUtils.dayOfWeekName(s.dayOfWeek)} ${s.timeLabel()} ${WeekUtils.formatWeeks(s.weeks)}"
                            }
                            Text(
                                text = summary.ifBlank { "无排课时间" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteCourse(course.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "删除课程")
                        }
                    }
                }
            }
        }
    }

    editingCourse?.let { target ->
        CourseEditFullScreenDialog(
            initial = target,
            defaultColorHex = target.colorHex,
            totalWeeks = bundle?.schedule?.totalWeeks ?: 20,
            maxNodes = bundle?.schedule?.maxNodesPerDay ?: 12,
            onDismiss = { editingCourse = null },
            onSave = {
                onSaveCourse(it)
                editingCourse = null
            },
            onDelete = {
                onDeleteCourse(target.id)
                editingCourse = null
            }
        )
    }
}

internal fun parseColorSafe(hex: String): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(Color(0xFFFFCC99))
}

internal fun darkenForDarkMode(color: Color): Color {
    return Color(
        red = (color.red * 0.42f).coerceIn(0f, 1f),
        green = (color.green * 0.42f).coerceIn(0f, 1f),
        blue = (color.blue * 0.42f).coerceIn(0f, 1f),
        alpha = 0.94f
    )
}
