package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TopicInsightTest {
    private val course = Course(id = "c1", name = "算法")
    private val topic = Topic("队列", "线性结构", course.id)
    private val material = Material(id = "m1", title = "队列", text = "队列先进先出。", courseId = course.id,
        chapter = "线性结构", knowledge = "队列")

    @Test fun evidenceSeparatesIndependentHintedAndFailedAttempts() {
        val card = LearningCard(id = "card", materialId = material.id, courseId = course.id, source = material.text,
            question = "队列有什么特点？", hint = "想想顺序", task = "解释队列",
            attempts = listOf(
                Attempt("a1", "supported", "f1", at = 1),
                Attempt("a2", "supported", "f2", at = 2, consultedAnswer = true),
                Attempt("a3", "retry", "f3", at = 3),
                Attempt("a4", "uncertain", "f4", at = 4)
            ))
        val practice = listOf(
            PracticeAttempt(courseId = course.id, topic = "队列", questionId = "q", answer = "p1",
                outcome = "supported", consulted = false, feedback = "f5", at = 5),
            PracticeAttempt(courseId = course.id, topic = "队列", questionId = "q", answer = "p2",
                outcome = "supported", consulted = true, feedback = "f6", at = 6),
            PracticeAttempt(courseId = course.id, topic = "队列", questionId = "q", answer = "p3",
                outcome = "retry", consulted = false, feedback = "f7", at = 7),
            PracticeAttempt(courseId = course.id, topic = "队列", questionId = "q", answer = "p4",
                outcome = "self_report", consulted = false, feedback = "f8", at = 8)
        )
        val data = StudyData(courses = listOf(course), materials = listOf(material), cards = listOf(card),
            practice = practice,
            mistakes = listOf(Mistake(id = "manual", courseId = course.id, topic = "队列", question = "队列是什么")),
            topicPreferences = listOf(TopicPreference("pref", course.id, "队列", checked = true)))
        val evidence = Review.evidence(data, topic)
        assertTrue(evidence.userChecked)
        assertEquals(2, evidence.independentPassed)
        assertEquals(2, evidence.hintedPassed)
        assertEquals(2, evidence.failed)
        assertEquals(1, evidence.uncertain)
        assertEquals(2, evidence.mistakes)
        assertEquals(false, evidence.latestPassIndependent)
        assertEquals("p3", evidence.latestAnswer)
        assertEquals("f7", evidence.latestFeedback)
    }

    @Test fun topicSourceUsesOnlyMatchingMaterialsAndTracksChanges() {
        val otherCourse = material.copy(id = "m2", courseId = "c2", text = "另一门课的队列")
        val otherTopic = material.copy(id = "m3", title = "树", text = "树的知识", knowledge = "树")
        val data = StudyData(courses = listOf(course), materials = listOf(material, otherCourse, otherTopic))
        val source = Review.topicSource(data, topic)
        assertTrue(source.contains("队列先进先出"))
        assertFalse(source.contains("另一门课"))
        assertFalse(source.contains("树的知识"))
        val updated = data.copy(materials = listOf(material.copy(text = "队列是先进先出的线性结构。"), otherCourse, otherTopic))
        assertNotEquals(fingerprint(source), fingerprint(Review.topicSource(updated, topic)))
    }

    @Test fun protocolParsesAndValidatesJudgment() {
        val judgment = TopicInsightProtocol.parse(JSONObject().put("familiar", true).put("reason", "有过独立验证")
            .put("summary", "队列先进先出。").put("detail", "队列只允许在队尾插入、队首删除。"))
        assertTrue(judgment.familiar)
        assertEquals("队列先进先出。", judgment.summary)
        assertThrows(IllegalArgumentException::class.java) {
            TopicInsightProtocol.parse(JSONObject().put("familiar", true).put("reason", "x").put("summary", " ").put("detail", "d"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TopicInsightProtocol.parse(JSONObject().put("familiar", false).put("reason", "x").put("summary", "s").put("detail", " "))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TopicInsightProtocol.parse(JSONObject().put("familiar", true).put("summary", "s").put("detail", "d"))
        }
    }

    @Test fun insightSurvivesStateAndAccountSync() {
        val insight = TopicInsight("insight-1", course.id, "队列", true, "有过独立验证", "队列先进先出。",
            "详细材料", "source-hash", 42)
        val data = StudyData(topicInsights = listOf(insight))
        assertEquals(data, StateCodec.decode(StateCodec.encode(data)))
        val operations = WorkspaceSync().prepare(data)
        val changes = JSONArray(operations.map {
            JSONObject().put("kind", it.key.kind).put("entity_id", it.key.id).put("version", 1)
                .put("deleted", false).put("value", it.local)
        })
        val received = WorkspaceSync().pull(StudyData(), JSONObject().put("cursor", changes.length()).put("changes", changes))
        assertEquals(data, received)
        val older = JSONObject(StateCodec.encode(data)).apply { remove("topicInsights") }
        assertTrue(StateCodec.decode(older.toString()).topicInsights.isEmpty())
    }
}
