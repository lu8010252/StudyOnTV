package com.studyontv.tv

import android.content.Context
import org.json.JSONObject

/**
 * 在线安装状态的落盘与重启对账（#220）。
 *
 * 小米等电视在把安装包交给系统安装器后，会在几十毫秒内停掉本应用；如果状态只放在内存里，
 * 进程重启后面板就会看到 `installState=idle`，误以为从未安装过。这里只持久化
 * `installing` / `error` 两种需要跨进程恢复的状态，下载进度不写盘。
 */
internal object InstallStateStore {
    @Volatile private var appContextRef: Context? = null

    /** 由 DeviceRuntime / UpdateActivity 在进程启动时注入 applicationContext。 */
    fun attach(ctx: Context) {
        appContextRef = ctx.applicationContext ?: ctx
    }

    private fun toJson(snap: Updater.InstallSnapshot): String = JSONObject()
        .put("state", snap.state)
        .put("progress", snap.progress)
        .put("message", snap.message)
        .put("version", snap.version)
        .put("updatedAtMs", snap.updatedAtMs)
        .toString()

    private fun parse(raw: String): Updater.InstallSnapshot? = try {
        val o = JSONObject(raw)
        val state = o.optString("state", "").trim()
        if (state.isEmpty()) null else Updater.InstallSnapshot(
            state = state,
            progress = o.optInt("progress", 0).coerceIn(0, 100),
            message = o.optString("message", ""),
            version = o.optString("version", ""),
            updatedAtMs = o.optLong("updatedAtMs", 0L)
        )
    } catch (_: Exception) {
        null
    }

    fun load(ctx: Context): Updater.InstallSnapshot? = parse(Prefs.installSnapshot(ctx))

    /** 只持久化交接态/失败态；其它状态不写盘，避免下载进度每秒刷盘。 */
    fun persist(snap: Updater.InstallSnapshot) {
        val ctx = appContextRef ?: return
        when (snap.state) {
            "installing", "error" -> Prefs.setInstallSnapshot(ctx, toJson(snap))
            "idle" -> Prefs.setInstallSnapshot(ctx, "")
            else -> Unit
        }
    }

    fun clear() {
        appContextRef?.let { Prefs.setInstallSnapshot(it, "") }
    }

    /**
     * 进程重启后把落盘的安装快照和当前版本对账：
     * - 目标版本已经装上（当前版本 >= 目标）→ 返回 null，调用方清掉状态和就绪包；
     * - 目标仍比当前新 → 说明这次安装没有完成，转成可见的 error，让面板继续提示并可重试；
     * - 非安装态的快照 → 返回 null，直接丢弃。
     */
    fun reconcile(
        saved: Updater.InstallSnapshot,
        currentVersion: String,
        nowMs: Long
    ): Updater.InstallSnapshot? {
        if (saved.state != "installing" && saved.state != "error") return null
        if (saved.version.isNotBlank() && !Updater.isNewer(saved.version, currentVersion)) return null
        if (saved.state == "error") return saved
        val target = saved.version.trim()
        val message = if (target.isEmpty()) {
            "上次安装未完成：电视在安装过程中重启了。请在电视上确认安装，或点「重试更新」。"
        } else {
            "上次安装未完成：电视在安装 v$target 时重启，未检测到新版本。请在电视上确认安装，或点「重试更新」。"
        }
        return Updater.InstallSnapshot(
            state = "error",
            progress = 100,
            message = message,
            version = saved.version,
            updatedAtMs = nowMs
        )
    }
}
