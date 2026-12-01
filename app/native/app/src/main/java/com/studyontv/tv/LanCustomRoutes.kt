package com.studyontv.tv

import org.json.JSONObject

/** 二改专属路由：一键授权、星星屋积分同步、保活调参。 */
internal fun LanServer.registerCustomRoutes() {
    router.get("/api/grant") { ctx -> json(ctx, 200, SelfGrant.status(context)) }
    router.post("/api/grant/run") { ctx -> SelfGrant.runAsync(context); json(ctx, 200, SelfGrant.status(context)) }
    router.get("/api/points") { ctx -> json(ctx, 200, PointsSync.summary(store)) }
    router.put("/api/points/settings") { ctx ->
        try { json(ctx, 200, PointsSync.save(store, JSONObject(ctx.body))) }
        catch (e: IllegalArgumentException) { json(ctx, 200, JSONObject().put("error", "bad_settings").put("message", e.message ?: "")) }
        catch (e: java.io.IOException) { json(ctx, 200, JSONObject().put("error", "network").put("message", "连不上星星屋：" + (e.message ?: ""))) }
    }
    router.post("/api/points/children") { ctx ->
        try { json(ctx, 200, PointsSync.listChildren(store, JSONObject(ctx.body))) }
        catch (e: IllegalArgumentException) { json(ctx, 200, JSONObject().put("error", "bad_settings").put("message", e.message ?: "")) }
        catch (e: java.io.IOException) { json(ctx, 200, JSONObject().put("error", "network").put("message", "连不上星星屋：" + (e.message ?: ""))) }
    }
    router.post("/api/points/sync") { ctx -> PointsSync.syncNow(store); json(ctx, 200, PointsSync.summary(store)) }
    router.get("/api/tune") { ctx -> json(ctx, 200, Tune.summary(store)) }
    router.put("/api/tune/settings") { ctx -> json(ctx, 200, Tune.save(store, JSONObject(ctx.body))) }
}
