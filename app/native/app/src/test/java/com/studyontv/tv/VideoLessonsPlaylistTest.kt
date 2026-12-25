package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class VideoLessonsPlaylistTest {

    @Test
    fun sequenceOrderCyclesThroughAllClipsWithoutStalling() {
        assertEquals(0, VideoLessons.pickNextIndex(1, 0, VideoLessons.ORDER_SEQUENCE, setOf(0)))
        assertEquals(1, VideoLessons.pickNextIndex(3, 0, VideoLessons.ORDER_SEQUENCE, setOf(0)))
        assertEquals(2, VideoLessons.pickNextIndex(3, 1, VideoLessons.ORDER_SEQUENCE, setOf(0, 1)))
        assertEquals(0, VideoLessons.pickNextIndex(3, 2, VideoLessons.ORDER_SEQUENCE, setOf(0, 1, 2)))
    }

    @Test
    fun randomOrderVisitsEveryClipOnceBeforeRepeatingAndNeverRepeatsBackToBack() {
        val rng = Random(42L)
        val total = 4
        var cur = 0
        val played = LinkedHashSet<Int>().apply { add(cur) }
        repeat(total - 1) {
            val next = VideoLessons.pickNextIndex(total, cur, VideoLessons.ORDER_RANDOM, played, rng)
            assertNotEquals("随机播放不应连续播同一条", cur, next)
            assertTrue("一轮未播完前不应提前重复已播视频", next !in played)
            played.add(next)
            cur = next
        }
        assertEquals(total, played.size)

        // 一轮全部播完后继续抽下一条，仍不能和刚播完的最后一条撞车
        val afterRound = VideoLessons.pickNextIndex(total, cur, VideoLessons.ORDER_RANDOM, played, rng)
        assertNotEquals(cur, afterRound)

        // 新一轮起播优先避开上一轮刚看过的地址
        val urls = listOf("https://a.test/1.mp4", "https://a.test/2.mp4")
        repeat(20) {
            val initIdx = VideoLessons.pickInitialIndex(urls, VideoLessons.ORDER_RANDOM, 0, urls[0], rng)
            assertEquals(1, initIdx)
        }
    }

    @Test
    fun formatChildWrongAnswerCoversAllQuestionTypes() {
        val singleQ = JSONObject().put("type", "single").put("a", JSONArray(listOf("12", "18", "24")))
        assertEquals("B. 18", formatChildWrongAnswer(singleQ, JSONObject().put("selections", JSONArray(listOf(1)))))

        val multiQ = JSONObject().put("type", "multiple").put("a", JSONArray(listOf("春", "夏", "秋")))
        assertEquals("A. 春 / C. 秋", formatChildWrongAnswer(multiQ, JSONObject().put("selections", JSONArray(listOf(0, 2, 0)))))

        val boolQ = JSONObject().put("type", "boolean").put("a", JSONArray(listOf("正确", "错误")))
        assertEquals("错误", formatChildWrongAnswer(boolQ, JSONObject().put("selections", JSONArray(listOf(1)))))

        val textQ = JSONObject().put("type", "text")
        assertEquals("aple", formatChildWrongAnswer(textQ, JSONObject().put("text", "  aple  ")))

        val subjQ = JSONObject().put("type", "subjective")
        assertEquals("[手写/拍照作答]", formatChildWrongAnswer(subjQ, JSONObject().put("drawing", "/api/media/abc.png")))
    }
}
