package com.example.studyflow

import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/** 独立的复习规划：与学习计划分开保存，一门课程一份。 */
data class ReviewPlan(
    val id: String,
    val courseId: String,
    val goal: String,
    val minutes: Int,
    val days: Int,
    val start: Long
)

/** 复习规划中的每日任务；用 planId 关联复习规划，完成状态由用户在复习规划页标记。 */
data class ReviewSession(
    val id: String,
    val planId: String,
    val courseId: String,
    val topic: String,
    val date: Long,
    val minutes: Int,
    val reason: String,
    val completedAt: Long? = null
)

internal object ReviewPlanCodec {
    fun plan(v: ReviewPlan) = JSONObject().put("id", v.id).put("course", v.courseId).put("goal", v.goal)
        .put("minutes", v.minutes).put("days", v.days).put("start", v.start)
    fun plan(j: JSONObject) = ReviewPlan(j.getString("id"), j.getString("course"), j.optString("goal"),
        j.getInt("minutes"), j.getInt("days"), j.getLong("start"))
    fun session(v: ReviewSession) = JSONObject().put("id", v.id).put("plan", v.planId).put("course", v.courseId)
        .put("topic", v.topic).put("date", v.date).put("minutes", v.minutes).put("reason", v.reason)
        .put("completedAt", v.completedAt ?: JSONObject.NULL)
    fun session(j: JSONObject) = ReviewSession(j.getString("id"), j.getString("plan"), j.getString("course"),
        j.getString("topic"), j.getLong("date"), j.optInt("minutes", 10), j.optString("reason"),
        if (j.isNull("completedAt")) null else j.getLong("completedAt"))
}

/**
 * 复习规划排程：根据到期复习、错题、自评薄弱和章节重要度，为指定课程安排每天要复习的知识点。
 * 只生成计划与每日任务，不替用户作答；是否完成由用户在计划页确认。
 */
internal object ReviewPlanner {
    const val ITEM_MINUTES = 10
    const val MAX_ITEMS_PER_DAY = 6

    fun requireValid(goal: String, minutes: Int, days: Int) {
        require(goal.isNotBlank()) { "请填写复习目标。" }
        require(minutes in 10..120) { "每日复习时长需在 10–120 分钟之间。" }
        require(days in 1..28) { "计划天数需在 1–28 天之间。" }
    }

    fun build(data: StudyData, plan: ReviewPlan, today: LocalDate): List<ReviewSession> {
        requireValid(plan.goal, plan.minutes, plan.days)
        val topics = Review.topics(data, plan.courseId)
        val history = data.reviewSessions.filter { it.planId == plan.id }
        val preserved = history.filter { it.completedAt != null || it.date < today.toEpochDay() }
        val lastScheduled = preserved.filter { it.topic.isNotBlank() }
            .groupBy { Review.key(it.topic) }
            .mapValues { (_, items) -> items.maxOf(ReviewSession::date) }
            .toMutableMap()
        val evidence = topics.associateBy({ Review.key(it.name) }) { Review.mastery(data, it) }
        val preferences = data.topicPreferences.filter { it.courseId == plan.courseId }.associateBy { Review.key(it.topic) }
        val perDay = (plan.minutes / ITEM_MINUTES).coerceIn(1, MAX_ITEMS_PER_DAY)
        val zone = ZoneId.systemDefault()
        val firstDay = maxOf(today.toEpochDay(), plan.start)
        val deadline = plan.start + plan.days
        val sessions = preserved.toMutableList()
        for (day in firstDay until deadline) {
            var slots = perDay - sessions.count { it.date == day }
            if (slots <= 0) continue
            val endOfDay = LocalDate.ofEpochDay(day).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val ordered = topics.sortedWith(compareBy<Topic>(
                { topic ->
                    val last = lastScheduled[Review.key(topic.name)]
                    if (last != null && day - last < 2) 1 else 0
                },
                { topic ->
                    val due = evidence[Review.key(topic.name)]?.dueAt
                    if (due != null && due < endOfDay) 0 else 1
                },
                { topic -> -(evidence[Review.key(topic.name)]?.wrong ?: 0) },
                { topic -> -(preferences[Review.key(topic.name)]?.weakness ?: 0) },
                { topic -> -(preferences[Review.key(topic.name)]?.importance ?: 0) },
                { topic -> lastScheduled[Review.key(topic.name)] ?: Long.MIN_VALUE },
                { topic -> topic.name }
            ))
            for (topic in ordered) {
                if (slots <= 0) break
                val key = Review.key(topic.name)
                if (sessions.any { it.date == day && Review.key(it.topic) == key }) continue
                val mastery = evidence[key]
                val preference = preferences[key]
                val due = mastery?.dueAt
                val wrong = mastery?.wrong ?: 0
                val reason = when {
                    due != null && due < endOfDay -> "已到复习时间，独立再答一次"
                    wrong > 0 -> "错题待巩固（$wrong 条）"
                    (preference?.weakness ?: 0) >= 2 -> "自评需巩固"
                    (preference?.weakness ?: 0) == 1 -> "自评有疑问"
                    (preference?.importance ?: 0) >= 1 -> "章节重点回顾"
                    else -> "巩固练习，保持记忆"
                }
                sessions += ReviewSession(fingerprint("review:${plan.id}:$day:$key"), plan.id, plan.courseId,
                    topic.name, day, ITEM_MINUTES, reason)
                lastScheduled[key] = day
                slots--
            }
        }
        return sessions.sortedWith(compareBy<ReviewSession>({ it.date }, { it.topic }))
    }
}
