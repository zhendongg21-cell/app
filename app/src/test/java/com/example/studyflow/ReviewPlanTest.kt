package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ReviewPlanTest {
    private val today = LocalDate.of(2026, 12, 21)
    private val course = Course(id = "algorithms", name = "算法")
    private val materials = listOf(
        Material(id = "queue", title = "队列", text = "队列先进先出。", courseId = course.id, chapter = "线性结构", knowledge = "队列"),
        Material(id = "tree", title = "树", text = "根节点没有父节点。", courseId = course.id, chapter = "树形结构", knowledge = "树"),
        Material(id = "graph", title = "图", text = "图由顶点和边组成。", courseId = course.id, chapter = "图论", knowledge = "图"),
        Material(id = "stack", title = "栈", text = "栈后进先出。", courseId = course.id, chapter = "线性结构", knowledge = "栈")
    )
    private val data = StudyData(courses = listOf(course), materials = materials,
        mistakes = listOf(Mistake(id = "mistake", courseId = course.id, topic = "队列", question = "队列是什么？")),
        topicPreferences = listOf(
            TopicPreference("pref-tree", course.id, "树", weakness = 2),
            TopicPreference("pref-graph", course.id, "图", importance = 2)
        ))
    private val plan = ReviewPlan(course.id, course.id, "查漏补缺", 20, 2, today.toEpochDay())

    @Test fun planSchedulesPrioritiesWithinDailyBudget() {
        val sessions = ReviewPlanner.build(data, plan, today)
        assertEquals(4, sessions.size)
        val first = sessions.filter { it.date == today.toEpochDay() }
        val second = sessions.filter { it.date == today.plusDays(1).toEpochDay() }
        assertEquals(setOf("队列", "树"), first.map { it.topic }.toSet())
        assertEquals(setOf("图", "栈"), second.map { it.topic }.toSet())
        assertTrue(first.first { it.topic == "队列" }.reason.contains("错题待巩固"))
        assertTrue(first.first { it.topic == "树" }.reason.contains("自评需巩固"))
        assertTrue(second.first { it.topic == "图" }.reason.contains("章节重点回顾"))
        assertTrue(second.first { it.topic == "栈" }.reason.contains("巩固练习"))
        assertEquals(sessions.size, sessions.map { it.id }.toSet().size)
        assertTrue(sessions.all { it.minutes == ReviewPlanner.ITEM_MINUTES })
    }

    @Test fun regenerationKeepsCompletedAndPastSessionsAndCountsThemTowardTheDay() {
        val done = ReviewSession("done", plan.id, course.id, "树", today.toEpochDay(), 10, "上次复习", completedAt = 1L)
        val old = ReviewSession("old", plan.id, course.id, "栈", today.minusDays(2).toEpochDay(), 10, "未完成的历史任务")
        val sessions = ReviewPlanner.build(data.copy(reviewSessions = listOf(done, old)), plan, today)
        assertTrue(sessions.any { it.id == "done" && it.completedAt == 1L })
        assertTrue(sessions.any { it.id == "old" && it.completedAt == null })
        assertEquals(2, sessions.count { it.date == today.toEpochDay() })
        assertEquals(setOf("树", "队列"), sessions.filter { it.date == today.toEpochDay() }.map { it.topic }.toSet())
    }

    @Test fun invalidPlanIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { ReviewPlanner.build(data, plan.copy(goal = " "), today) }
        assertThrows(IllegalArgumentException::class.java) { ReviewPlanner.build(data, plan.copy(minutes = 5), today) }
        assertThrows(IllegalArgumentException::class.java) { ReviewPlanner.build(data, plan.copy(days = 29), today) }
    }

    @Test fun reviewPlanAndSessionsSurviveStateAndAccountSync() {
        val session = ReviewSession("s1", course.id, course.id, "队列", today.toEpochDay(), 10, "巩固练习", 123L)
        val saved = data.copy(reviewPlans = listOf(plan), reviewSessions = listOf(session))
        assertEquals(saved, StateCodec.decode(StateCodec.encode(saved)))
        val synced = StudyData(reviewPlans = listOf(plan), reviewSessions = listOf(session))
        val operations = WorkspaceSync().prepare(synced)
        assertEquals(2, operations.size)
        val changes = JSONArray(operations.map {
            JSONObject().put("kind", it.key.kind).put("entity_id", it.key.id).put("version", 1)
                .put("deleted", false).put("value", it.local)
        })
        val received = WorkspaceSync().pull(StudyData(), JSONObject().put("cursor", changes.length()).put("changes", changes))
        assertEquals(synced, received)

        val older = JSONObject(StateCodec.encode(saved)).apply { remove("reviewPlans"); remove("reviewSessions") }
        val loaded = StateCodec.decode(older.toString())
        assertTrue(loaded.reviewPlans.isEmpty())
        assertTrue(loaded.reviewSessions.isEmpty())
    }
}
