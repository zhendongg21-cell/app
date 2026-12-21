package com.example.studyflow

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun ReviewPlanScreen(vm: StudyModel) {
    val data = vm.data
    val today = vm.learningDate
    val todayEpoch = today.toEpochDay()
    val courses = data.courses
    var selectedCourse by rememberSaveable { mutableStateOf("") }
    val available = remember(data) { courses.filter { Review.topics(data, it.id).isNotEmpty() } }
    val courseId = selectedCourse.takeIf { id -> courses.any { it.id == id } }
        ?: available.firstOrNull()?.id ?: courses.firstOrNull()?.id.orEmpty()
    val course = courses.firstOrNull { it.id == courseId }
    val topics = remember(data, courseId) { Review.topics(data, courseId) }
    val plan = data.reviewPlans.firstOrNull { it.id == courseId }
    var goal by remember(courseId) { mutableStateOf(plan?.goal ?: "巩固薄弱知识点") }
    var minutes by remember(courseId) { mutableStateOf((plan?.minutes ?: 20).toString()) }
    var days by remember(courseId) { mutableStateOf((plan?.days ?: 7).toString()) }
    val sessions = remember(data, courseId) {
        data.reviewSessions.filter { it.planId == courseId }.sortedWith(compareBy({ it.date }, { it.topic }))
    }
    val minuteValue = minutes.toIntOrNull()
    val dayValue = days.toIntOrNull()
    val canGenerate = courseId.isNotBlank() && topics.isNotEmpty() && goal.isNotBlank() &&
        minuteValue != null && minuteValue in 10..120 && dayValue != null && dayValue in 1..28
    val perDay = ((minuteValue ?: 20) / ReviewPlanner.ITEM_MINUTES).coerceIn(1, ReviewPlanner.MAX_ITEMS_PER_DAY)

    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (course == null) {
            item { Text("还没有课程。先添加课程资料，再制定复习规划。") }
            item { StudyButton(onClick = { vm.page = "我的课程" }) { Text("前往课程") } }
        } else {
            item {
                Text("按课程安排每天的复习重点：到期复习优先，其次错题、自评薄弱和章节重点。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Text("复习课程", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    courses.forEach { option ->
                        FilterChip(option.id == courseId, { selectedCourse = option.id }, { Text(option.name) })
                    }
                }
            }
            if (topics.isEmpty()) {
                item { Text("这门课程还没有可复习的知识点。先在课程资料中关联知识点，或添加错题。") }
            } else {
                item { StudyInfoCard(Modifier.fillMaxWidth()) {
                    OutlinedTextField(goal, { goal = it.take(80) }, label = { Text("复习目标") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, label = { Text("每日分钟数") },
                            modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(days, { days = it.filter(Char::isDigit).take(2) }, label = { Text("计划天数") },
                            modifier = Modifier.weight(1f), singleLine = true)
                    }
                    Text("每天最多安排 $perDay 个知识点，每个约 ${ReviewPlanner.ITEM_MINUTES} 分钟。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    StudyButton(enabled = canGenerate && vm.busy.isBlank(), onClick = {
                        vm.generateReviewPlan(courseId, goal, minuteValue ?: 0, dayValue ?: 0)
                    }) { Text(if (plan == null) "生成复习规划" else "更新复习规划") }
                } }
            }
            plan?.let { current ->
                val end = LocalDate.ofEpochDay(current.start).plusDays(current.days.toLong() - 1)
                val done = sessions.count { it.completedAt != null }
                item { StudyInfoCard(Modifier.fillMaxWidth()) {
                    Text("累计复习进度", style = MaterialTheme.typography.titleMedium)
                    Text("$done / ${sessions.size} 个复习任务已完成")
                    LinearProgressIndicator(progress = { if (sessions.isEmpty()) 0f else done.toFloat() / sessions.size },
                        modifier = Modifier.fillMaxWidth())
                    Text("目标日期 $end", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (today.isAfter(end)) Text("已超过目标日期，可以更新复习规划重新安排。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } }
                val overdue = sessions.filter { it.date < todayEpoch && it.completedAt == null }
                if (overdue.isNotEmpty()) {
                    item { Text("已逾期", style = MaterialTheme.typography.titleMedium) }
                    items(overdue, key = { "review-overdue-${it.id}" }) { session -> ReviewSessionCard(vm, session, todayEpoch) }
                }
                val upcoming = sessions.filter { it.date >= todayEpoch }
                item { Text("今日与后续安排", style = MaterialTheme.typography.titleMedium) }
                if (upcoming.isEmpty()) item { Text("计划时间内没有待复习任务，可以根据最新资料更新规划。") }
                upcoming.groupBy { it.date }.toSortedMap().forEach { (day, daySessions) ->
                    item(key = "review-day-$day") {
                        Text(dayTitle(day, todayEpoch), style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    items(daySessions, key = { "review-task-${it.id}" }) { session ->
                        ReviewSessionCard(vm, session, todayEpoch)
                    }
                }
            }
        }
    }
}

private fun dayTitle(day: Long, today: Long): String = when (day - today) {
    0L -> "今天"
    1L -> "明天"
    else -> LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("M月d日", Locale.CHINA))
}

@Composable
private fun ReviewSessionCard(vm: StudyModel, session: ReviewSession, todayEpoch: Long) {
    val completed = session.completedAt != null
    val overdue = session.date < todayEpoch && !completed
    ElevatedCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(session.topic, style = MaterialTheme.typography.titleMedium)
            Text(listOf(
                session.reason,
                "${session.minutes} 分钟",
                when {
                    completed -> "已完成"
                    overdue -> "已逾期"
                    else -> "待复习"
                }
            ).filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyOutlinedButton(onClick = { vm.openCourseReview(session.courseId, "复习出题") }) { Text("去复习") }
                StudyTextButton(enabled = completed || session.date <= todayEpoch, onClick = {
                    vm.setReviewSessionDone(session.id, !completed)
                }) { Text(if (completed) "撤销完成" else "标记完成") }
            }
        }
    }
}
