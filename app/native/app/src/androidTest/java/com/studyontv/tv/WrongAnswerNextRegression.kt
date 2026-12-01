package com.studyontv.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 真实答题状态机与持久化回归，使用独立数据库，不接触家庭题库。 */
object WrongAnswerNextRegression {
    fun run(context: Context) {
        val name = "wrong-answer-next-regression.db"
        context.deleteDatabase(name)
        var now = DeviceClock.read().millis
        var boot = 71
        fun openStore() = LocalStore(context, name, readBootCount = { boot },
            readClock = { DeviceClock.Reading(now, DeviceClock.Source.NETWORK) })
        var store = openStore()
        var engine = LearningEngine(store)
        fun answer(round: JSONObject, correct: Boolean) = engine.answer(JSONObject()
            .put("roundId", round.getString("id")).put("nonce", round.getString("nonce"))
            .put("selections", JSONArray().put(if (correct) 0 else 1)))
        fun expire() {
            store.set("feedback_deadline", JSONObject().put("boot", -2).put("atElapsed", 0)
                .put("untilElapsed", 0).put("until", 0).toString())
            engine.continueFeedback()
        }
        fun reset() {
            for (key in listOf("active_round", "last_answer", "feedback_result", "feedback_deadline", "credit_ms", "extra_pool", "wrong_progress")) store.set(key, "")
        }
        try {
            engine.saveConfig(JSONObject().put("playMode", "count").put("questionsPerRound", 2)
                .put("sessionMinutes", 10).put("dailyLimitEnabled", false).put("roundsLimitEnabled", false)
                .put("allDay", true).put("dailyFreeMinutes", 0).put("bootFreeMinutes", 0)
                .put("wrongReviewSeconds", 60).put("wrongFirst", true).put("spacedRepetitionEnabled", true)
                .put("spacedScope", "wrong_only").put("quizBanks", JSONArray().put("allowed"))
                .put("quizLevels", JSONArray().put("一年级"))
                .put("gradeSubjects", JSONObject().put("一年级", JSONArray().put("数学"))))
            for (id in listOf("a", "b", "c", "other-bank", "other-grade", "other-subject", "disabled")) {
                store.upsertQuestion(JSONObject().put("id", id).put("q", id).put("a", JSONArray().put("对").put("错")).put("k", 0)
                    .put("bank", if (id == "other-bank") "excluded" else "allowed")
                    .put("level", if (id == "other-grade") "二年级" else "一年级")
                    .put("subject", if (id == "other-subject") "语文" else "数学")
                    .put("enabled", id != "disabled"))
            }
            val excluded = (0..1100).map { "missing-$it" }.toSet() + setOf("a", "b", "c", "quoted' OR 1=1 --")
            check(store.pickQuestion(banks = listOf("allowed"), levels = listOf("一年级"), subjects = listOf("数学"), excludeIds = excluded) == null) {
                "大范围去重不能超过旧 SQLite 参数上限，含引号的 ID 不能改变查询"
            }
            val legacy = engine.start()
            val legacyWrong = answer(legacy, false)
            check(!legacyWrong.getJSONObject("status").optBoolean("autoFeedbackPending"))
            check(legacyWrong.getJSONObject("next").getJSONObject("question").getString("id") == legacy.getJSONObject("question").getString("id")) {
                "旧配置必须保持 count 模式原题重练"
            }
            expire(); reset()
            engine.saveConfig(JSONObject().put("wrongAnswerNext", true))
            val start = engine.start()
            val firstId = start.getJSONObject("question").getString("id")
            val wrong = answer(start, false)
            val second = wrong.getJSONObject("next")
            val secondId = second.getJSONObject("question").getString("id")
            check(firstId != secondId) { "启用后答错必须换题，错题/复习优先不得选回原题" }
            check(wrong.getBoolean("wrongAnswerNext"))
            check(second.getInt("answered") == 1 && second.getInt("correct") == 0)
            check((store.get("credit_ms", "0").toLongOrNull() ?: 0L) == 0L)
            check(wrong.getJSONObject("status").getLong("extraPool") == 0L) { "count 模式仍不叠加加练池" }
            val nonce = second.getString("nonce")
            check(answer(start, false).getJSONObject("next").getString("nonce") == nonce) { "重试同次请求不能重复结算" }
            try { engine.continueFeedback(); error("解析期限前不能推进") } catch (_: IllegalArgumentException) { }
            val deadline = store.get("feedback_deadline")
            // 模拟重启后按持久化时刻恢复，直接推进可控时钟，不等待真实时间。
            boot++; now += 17_000
            store.close(); store = openStore(); engine = LearningEngine(store)
            val held = engine.start()
            check(held.getBoolean("heldFeedback") && held.getJSONObject("result").getBoolean("wrongAnswerNext"))
            check(held.getJSONObject("result").getJSONObject("next").getString("nonce") == nonce)
            check(!held.getJSONObject("question").has("k"))
            check(store.get("feedback_deadline") == deadline) { "重建不能重置解析期限" }
            check(held.getJSONObject("status").getLong("feedbackSeconds") == 43L)
            now += 42_000
            check(engine.status().getLong("feedbackSeconds") == 1L)
            try { engine.continueFeedback(); error("剩余一秒仍不能推进") } catch (_: IllegalArgumentException) { }
            now += 1_000
            check(engine.status().getLong("feedbackSeconds") == 0L)
            // 进行中的轮次使用开始时的开关，家长修改只影响新轮次。
            engine.saveConfig(JSONObject().put("wrongAnswerNext", false).put("wrongReviewSeconds", 0))
            expire()
            val third = answer(second, false).getJSONObject("next")
            val thirdId = third.getJSONObject("question").getString("id")
            check(setOf(firstId, secondId, thirdId) == setOf("a", "b", "c")) { "优先本轮未出现题，不能越过题库/年级/科目/启用范围" }
            expire()
            val cycled = answer(third, false).getJSONObject("next")
            check(cycled.getJSONObject("question").getString("id") != thirdId) { "范围耗尽允许循环，但不能连续同题" }
            expire()
            val right = answer(cycled, true)
            check(!right.getBoolean("finished") && right.getJSONObject("next").getInt("correct") == 1)
            val done = answer(right.getJSONObject("next"), true)
            check(done.getBoolean("finished") && done.getDouble("rewardMinutes") == 10.0) { "换题不影响累计正确数与最终奖励" }
            check(store.get("active_round").isEmpty())

            reset()
            engine.saveConfig(JSONObject().put("wrongAnswerNext", true).put("wrongReviewSeconds", 0))
            for (id in listOf("b", "c")) store.setEnabled(listOf(id), false)
            val only = answer(engine.start(), false)
            check(only.getJSONObject("next").getJSONObject("question").getString("id") == "a")
            check(only.getBoolean("repeatedQuestion")) { "只有一道可用题时明确告知继续原题" }
            check(only.getJSONObject("status").getLong("feedbackSeconds") == 0L)
            engine.continueFeedback()
            val sibling = store.createChild("另一个孩子").getString("id")
            engine.switchChild(sibling)
            engine.saveConfig(JSONObject().put("wrongAnswerNext", false))
            store.close(); store = openStore(); engine = LearningEngine(store)
            check(!store.config().getBoolean("wrongAnswerNext"))
            engine.switchChild(LocalStore.DEFAULT_CHILD)
            check(store.config().getBoolean("wrongAnswerNext")) { "配置必须按孩子持久化" }

            reset()
            engine.saveConfig(JSONObject().put("playMode", "round").put("questionsPerRound", 1)
                .put("extraEnabled", false).put("wrongReviewSeconds", 0))
            val failed = answer(engine.start(), false)
            check(failed.getBoolean("finished") && !failed.getBoolean("passed") && !failed.has("next"))
            check(failed.getBoolean("wrongAnswerNext")) { "最后一题答错仍应自动进入结算页" }

            reset()
            engine.saveConfig(JSONObject().put("playMode", "round").put("questionsPerRound", 1)
                .put("extraEnabled", true).put("wrongThreshold", 1).put("extraQuestions", 2))
            val extraWrong = answer(engine.start(), false)
            check(extraWrong.getJSONObject("status").getLong("extraPool") == 2L)
            reset()
            engine.saveConfig(JSONObject().put("playMode", "streak"))
            val streakWrong = answer(engine.start(), false)
            check(streakWrong.getJSONObject("next").getInt("streak") == 0)
            val extraStart = answer(streakWrong.getJSONObject("next"), true).getJSONObject("next")
            check(extraStart.getBoolean("extra"))
            val extraNext = answer(extraStart, true)
            check(extraNext.getJSONObject("status").getLong("extraPool") == 1L) { "加练答对仍只扣一道" }

            store.setEnabled(listOf("a", "b", "c"), false)
            store.upsertQuestion(JSONObject().put("id", "subjective").put("q", "请说明原因")
                .put("type", "subjective").put("modelAnswer", "参考答案").put("tip", "原始解析")
                .put("bank", "allowed").put("level", "一年级").put("subject", "数学"))
            for (seconds in listOf(0, 60)) {
                reset()
                store.setEnabled(listOf("b"), false)
                engine.saveConfig(JSONObject().put("playMode", "count").put("questionsPerRound", 2)
                    .put("extraEnabled", false).put("wrongReviewSeconds", seconds).put("supervisionEnabled", seconds > 0))
                val subjectRound = engine.start(JSONObject().put("forceStart", true))
                val pending = engine.answer(JSONObject().put("roundId", subjectRound.getString("id"))
                    .put("nonce", subjectRound.getString("nonce")).put("text", "孩子作答"))
                val reviewId = pending.getString("reviewId")
                store.setEnabled(listOf("b"), true)
                engine.grade(reviewId, 20.0, "请补充计算过程", "parent")
                store.close(); store = openStore(); engine = LearningEngine(store)
                check(engine.status().getBoolean("autoFeedbackPending")) { "批改完成后必须向纯学习页标记待自动反馈" }
                val savedFeedback = store.get("feedback_result")
                val savedDeadline = store.get("feedback_deadline")
                store.set("feedback_result", if (seconds == 0) "{}" else JSONObject(savedFeedback).put("question", JSONObject.NULL).toString())
                check(!engine.status().getBoolean("autoFeedbackPending"))
                val recoveredReview = engine.start(JSONObject().put("forceStart", true))
                check(recoveredReview.getBoolean("reviewed") && recoveredReview.getString("reviewId") == reviewId) {
                    "解析快照缺失必须回落批改结果，不递归重入或丢失批改记录"
                }
                check(store.review(reviewId)?.getString("state") == "graded")
                store.set("feedback_result", savedFeedback); store.set("feedback_deadline", savedDeadline)
                val reviewedWrong = engine.start()
                check(reviewedWrong.optBoolean("heldFeedback")) { "批改判错也必须进入自动解析流程，包含 0 秒" }
                val feedback = reviewedWrong.getJSONObject("result")
                check(feedback.getBoolean("wrongAnswerNext") && feedback.getString("reviewId") == reviewId)
                check(feedback.getString("tip").contains("请补充计算过程") && feedback.getString("tip").contains("原始解析"))
                check(feedback.getJSONObject("next").getJSONObject("question").getString("id") == "b")
                if (seconds > 0) {
                    try { engine.continueFeedback(); error("批改解析期限前不能推进") } catch (_: IllegalArgumentException) { }
                    boot++; now += 60_000
                    check(engine.start().getBoolean("heldFeedback")) { "批改通知在期限结束后仍需正确确认" }
                }
                engine.continueFeedback()
                check(store.get("review_feedback").isEmpty()) { "自动推进后不能再次弹出同一批改反馈" }
                check(!engine.status().getBoolean("autoFeedbackPending"))
                check(engine.start(JSONObject().put("forceStart", true)).getJSONObject("question").getString("id") == "b")
            }

            store.setEnabled(listOf("subjective"), false)
            store.setEnabled(listOf("a", "b"), true)
            for (freeOverride in listOf(false, true)) {
                reset()
                engine.saveConfig(JSONObject().put("supervisionEnabled", freeOverride).put("wrongReviewSeconds", 60))
                if (freeOverride) engine.remote("indefinite", 0, "test")
                val ordinary = answer(engine.start(JSONObject().put("forceStart", true)), false)
                check(ordinary.getJSONObject("status").getBoolean("autoFeedbackPending")) {
                    "普通题的自动解析也必须标记待恢复，不能被纯学习/自由模式首页吞掉"
                }
                store.close(); store = openStore(); engine = LearningEngine(store)
                val restored = engine.start()
                check(restored.getBoolean("heldFeedback"))
                check(restored.getJSONObject("result").getJSONObject("next").getString("nonce") == ordinary.getJSONObject("next").getString("nonce"))
                expire()
                check(!engine.status().getBoolean("autoFeedbackPending"))
            }
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }
}
