package com.studyontv.tv

import org.json.JSONObject

/**
 * 电视遥控器局域网接口（仅家长会话可调用，统一受 LanServer.checkApiAccess 拦截）：
 * 所有指令均由设备端回环 ADB（127.0.0.1）执行，网页端与家长端 App 均可直接使用。
 */
internal fun LanServer.registerTvRemoteRoutes() {
    router.get("/api/tv-remote/status") { ctx ->
        val tryConnect = ctx.query["connect"] != "0"
        json(ctx, 200, TvRemoteService.status(context, store, tryConnect))
    }

    router.post("/api/tv-remote/connect") { ctx ->
        val input = if (ctx.body.isBlank()) JSONObject() else JSONObject(ctx.body)
        val port = if (input.has("port") && !input.isNull("port")) input.optInt("port", -1) else null
        json(ctx, 200, TvRemoteService.connect(context, store, port))
    }

    router.post("/api/tv-remote/key") { ctx ->
        val input = JSONObject(ctx.body)
        val keyCode = input.optInt("keyCode", -1)
        UsageTelemetrySummary.record(store, "tv_remote_use")
        json(ctx, 200, TvRemoteService.sendKey(context, store, keyCode))
    }

    router.post("/api/tv-remote/tap") { ctx ->
        val input = JSONObject(ctx.body)
        val x = input.optDouble("x", -1.0)
        val y = input.optDouble("y", -1.0)
        json(ctx, 200, TvRemoteService.tap(context, store, x, y))
    }

    router.post("/api/tv-remote/swipe") { ctx ->
        val input = JSONObject(ctx.body)
        val x1 = input.optDouble("x1", -1.0)
        val y1 = input.optDouble("y1", -1.0)
        val x2 = input.optDouble("x2", -1.0)
        val y2 = input.optDouble("y2", -1.0)
        val durationMs = input.optInt("durationMs", 240)
        json(ctx, 200, TvRemoteService.swipe(context, store, x1, y1, x2, y2, durationMs))
    }

    router.post("/api/tv-remote/text") { ctx ->
        val input = JSONObject(ctx.body)
        val text = input.optString("text", "")
        val submit = input.optBoolean("submit", false)
        json(ctx, 200, TvRemoteService.sendText(context, store, text, submit))
    }

    router.post("/api/tv-remote/action") { ctx ->
        val input = JSONObject(ctx.body)
        val action = input.optString("action", "")
        val pkg = input.optString("packageName", "")
        json(ctx, 200, TvRemoteService.runAction(context, store, action, pkg))
    }

    router.get("/api/tv-remote/screenshot") { ctx ->
        json(ctx, 200, TvRemoteService.captureScreenshot(context, store))
    }
}
