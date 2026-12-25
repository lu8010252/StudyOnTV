package com.studyontv.tv

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Random
import java.util.UUID

/** 只累计播放器实际报告播放期间的单调时间；跳转播放位置不能直接兑换奖励。 */
class VideoLessons(private val store: LocalStore, private val random: Random = Random()) {
    companion object {
        const val ORDER_SEQUENCE = "sequence"
        const val ORDER_RANDOM = "random"
        val VALID_ORDERS = setOf(ORDER_SEQUENCE, ORDER_RANDOM)

        /**
         * 多条视频播放完一条且时长未满时挑选下一条索引：
         * - sequence：按列表顺序循环切下一条；
         * - random：优先从未播过的条目中随机抽取，播完一轮后重新洗牌，且两条以上绝不连播同一条。
         */
        internal fun pickNextIndex(
            total: Int,
            currentIndex: Int,
            playOrder: String,
            playedIndices: Set<Int>,
            random: Random = Random()
        ): Int {
            if (total <= 1) return 0
            val cur = currentIndex.coerceIn(0, total - 1)
            if (playOrder != ORDER_RANDOM) return (cur + 1) % total
            val unplayed = (0 until total).filter { it != cur && it !in playedIndices }
            val candidates = if (unplayed.isNotEmpty()) unplayed else (0 until total).filter { it != cur }
            return candidates[random.nextInt(candidates.size)]
        }

        internal fun pickInitialIndex(
            urls: List<String>,
            playOrder: String,
            sequence: Int,
            lastUrl: String,
            random: Random = Random()
        ): Int {
            if (urls.size <= 1) return 0
            if (playOrder != ORDER_RANDOM) return Math.floorMod(sequence, urls.size)
            val candidates = urls.indices.filter { urls[it] != lastUrl }.ifEmpty { urls.indices.toList() }
            return candidates[random.nextInt(candidates.size)]
        }

        fun open(context: android.content.Context) {
            try {
                val lesson = DeviceRuntime.learning.start().optJSONObject("videoLesson") ?: return
                val rawUrls = lesson.optJSONArray("urls")
                val urlList = ArrayList<String>()
                if (rawUrls != null) {
                    for (i in 0 until rawUrls.length()) {
                        val u = rawUrls.optString(i).trim()
                        if (u.isNotEmpty()) urlList.add(u)
                    }
                }
                val startUrl = lesson.getString("url")
                if (urlList.isEmpty()) urlList.add(startUrl)
                context.startActivity(
                    android.content.Intent(context, EducationalVideoActivity::class.java)
                        .putExtra("lessonId", lesson.getString("id"))
                        .putExtra("url", startUrl)
                        .putStringArrayListExtra("urls", urlList)
                        .putExtra("playOrder", lesson.optString("playOrder", ORDER_SEQUENCE))
                        .apply { if (context !is android.app.Activity) addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                )
            } catch (e: Exception) {
                android.widget.Toast.makeText(context, e.message ?: "无法打开视频", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun wanted(config: JSONObject): Boolean = config.optString("learningContent", "quiz") == "video" ||
        (config.optString("learningContent") == "alternate" && store.roundsDoneToday() % 2 == 0)

    private fun extractUrls(config: JSONObject): List<String> {
        val raw = config.optJSONArray("educationalVideos") ?: JSONArray()
        val out = ArrayList<String>(raw.length())
        for (i in 0 until raw.length()) {
            val u = raw.optString(i).trim()
            if (u.isNotEmpty()) out.add(u)
        }
        return out
    }

    fun start(config: JSONObject): JSONObject {
        val requiredMs = config.optLong("videoMinutes", 1).coerceIn(1, 30) * 60000L
        val urls = extractUrls(config)
        require(urls.isNotEmpty()) { "请先由家长添加公益视频地址" }
        val playOrder = config.optString("videoPlayOrder", ORDER_SEQUENCE).takeIf { it in VALID_ORDERS } ?: ORDER_SEQUENCE
        val existing = store.get("video_lesson")
        if (existing.isNotBlank()) {
            val lesson = try { JSONObject(existing) } catch (_: Exception) { null }
            // 只有「同一天 + 地址还在家长填写的列表里」才复用旧任务。
            // 家长改「每次视频学习分钟」必须立刻生效；已观看部分按新时长截断后保留。
            if (lesson != null && lesson.optLong("day") == store.startOfToday() && lesson.optString("url") in urls) {
                lesson.put("requiredMs", requiredMs).put("watchedMs", lesson.optLong("watchedMs").coerceIn(0, requiredMs))
                    .put("playing", false).put("tick", SystemClock.elapsedRealtime())
                store.set("video_lesson", lesson.toString())
                return public(lesson, urls, playOrder)
            }
            store.set("video_lesson", "")
        }
        val seq = store.get("video_sequence", "0").toIntOrNull() ?: 0
        val lastUrl = store.get("last_video_url")
        val idx = pickInitialIndex(urls, playOrder, seq, lastUrl, random)
        val pickedUrl = urls[idx]
        val lesson = JSONObject().put("id", UUID.randomUUID().toString()).put("url", pickedUrl)
            .put("requiredMs", requiredMs).put("watchedMs", 0)
            .put("playing", false).put("tick", SystemClock.elapsedRealtime()).put("day", store.startOfToday())
        store.set("video_lesson", lesson.toString())
        store.set("last_video_url", pickedUrl)
        return public(lesson, urls, playOrder)
    }

    /** 播放页切到下一条视频时同步记录当前进度地址，退出重进直接续播新一条并推进轮播序号。 */
    fun advanceUrl(id: String, nextUrl: String, playOrder: String = ORDER_SEQUENCE) {
        val clean = nextUrl.trim()
        if (clean.isEmpty()) return
        val raw = store.get("video_lesson")
        val lesson = if (raw.isBlank()) null else try { JSONObject(raw) } catch (_: Exception) { null }
        if (lesson == null || lesson.optString("id") != id || lesson.optLong("day") != store.startOfToday()) return
        if (lesson.optString("url") != clean) {
            lesson.put("url", clean)
            store.set("video_lesson", lesson.toString())
            store.set("last_video_url", clean)
            if (playOrder != ORDER_RANDOM) {
                store.set("video_sequence", ((store.get("video_sequence", "0").toIntOrNull() ?: 0) + 1).toString())
            }
        }
    }

    fun progress(id: String, playing: Boolean): JSONObject {
        val raw = store.get("video_lesson")
        val lesson = if (raw.isBlank()) null else try { JSONObject(raw) } catch (_: Exception) { null }
        if (lesson == null || lesson.optString("id") != id || lesson.optLong("day") != store.startOfToday()) return expired()
        val now = SystemClock.elapsedRealtime()
        val elapsed = (now - lesson.optLong("tick")).coerceIn(0, 2500)
        if (lesson.optBoolean("playing")) lesson.put("watchedMs", minOf(lesson.optLong("requiredMs"), lesson.optLong("watchedMs") + elapsed))
        lesson.put("playing", playing).put("tick", now)
        store.set("video_lesson", lesson.toString())
        return public(lesson)
    }

    fun complete(id: String) {
        val result = progress(id, false)
        require(!result.optBoolean("expired")) { "视频任务已更新，请重新开始" }
        require(result.optLong("remainingSeconds") == 0L) { "请先完成视频学习时长" }
        store.set("video_lesson", "")
        store.set("video_sequence", ((store.get("video_sequence", "0").toIntOrNull() ?: 0) + 1).toString())
    }

    private fun public(lesson: JSONObject, urls: List<String>? = null, playOrder: String? = null): JSONObject {
        val out = JSONObject().put("id", lesson.getString("id")).put("url", lesson.getString("url"))
            .put("requiredSeconds", (lesson.optLong("requiredMs") + 999) / 1000)
            .put("remainingSeconds", (lesson.optLong("requiredMs") - lesson.optLong("watchedMs") + 999) / 1000)
        if (urls != null) out.put("urls", JSONArray(urls))
        if (playOrder != null) out.put("playOrder", playOrder)
        return out
    }

    /** 过期任务：不带 remainingSeconds，避免被当成「已完成」而发放奖励 */
    private fun expired(): JSONObject = JSONObject().put("expired", true)
}
