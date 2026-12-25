package com.studyontv.tv

import android.content.Context
import org.json.JSONObject

/**
 * 在线安装状态的落盘与重启对账（#220 / #225）。
 *
 * 小米等电视在把安装包交给系统安装器后，会在几十毫秒内停掉本应用；如果状态只放在内存里，
 * 进程重启后面板就会看到 `installState=idle`，误以为从未安装过。这里只持久化
 * `installing` / `error` 两种需要跨进程恢复的状态，下载进度不写盘。
 */
internal object InstallStateStore {
    @Volatile private var appContextRef: Context? = null
    /** 最近一次主动放弃的会话 ID，供 UpdateInstallReceiver 忽略该会话滞后到达的中止回调。 */
    @Volatile var lastAbandonedSessionId: Int = -1
        private set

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
        .put("waitingUser", snap.waitingUser)
        .toString()

    private fun parse(raw: String): Updater.InstallSnapshot? = try {
        val o = JSONObject(raw)
        val state = o.optString("state", "").trim()
        if (state.isEmpty()) null else Updater.InstallSnapshot(
            state = state,
            progress = o.optInt("progress", 0).coerceIn(0, 100),
            message = o.optString("message", ""),
            version = o.optString("version", ""),
            updatedAtMs = o.optLong("updatedAtMs", 0L),
            waitingUser = o.optBoolean("waitingUser", false)
        )
    } catch (_: Exception) {
        null
    }

    fun load(ctx: Context): Updater.InstallSnapshot? = parse(Prefs.installSnapshot(ctx))

    /** 恢复状态和安装页探测共用本次会话 ID，避免历史残留会话被误判为仍在等待确认。 */
    fun hasActiveSession(ctx: Context): Boolean = ApkInstaller.hasPendingInstallSession(ctx)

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
        appContextRef?.let {
            Prefs.setInstallSnapshot(it, "")
            Prefs.setInstallSessionId(it, -1)
        }
    }

    /** 安装结果已经返回后，不再用这次会话证明仍在等待用户确认。 */
    fun clearSessionId() {
        appContextRef?.let { Prefs.setInstallSessionId(it, -1) }
    }

    /** 家长手动取消卡住的安装等待时，只放弃本次落盘的 sessionId，不碰其它历史会话（#232）。 */
    fun abandonTrackedSession(ctx: Context): Boolean {
        val id = Prefs.installSessionId(ctx)
        Prefs.setInstallSessionId(ctx, -1)
        if (id <= 0) return false
        lastAbandonedSessionId = id
        return try {
            ctx.packageManager.packageInstaller.abandonSession(id)
            Diag.info("Install", "abandoned tracked install session id=$id")
            true
        } catch (e: Exception) {
            Diag.warn("Install", "abandon tracked session id=$id skipped: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * 进程重启后把落盘的安装快照和当前版本对账（#220 / #225）：
     * - 目标版本已经装上（当前版本 >= 目标）→ 返回 null，调用方清掉状态和就绪包；
     * - 正在等待用户确认或系统仍有本应用活跃会话（15 分钟内）→ 保持 installing(waitingUser=true)，避免误报并防止重复提交会话；
     * - 刚提交会话就被 ROM 强停交接（3 分钟宽限内）→ 恢复等待确认，给确认页和回调留出时间；
     * - 超过等待窗口且无活跃会话 → 转成可见、可重试的 error；
     * - 非安装态的快照 → 返回 null，直接丢弃。
     */
    fun reconcile(
        saved: Updater.InstallSnapshot,
        currentVersion: String,
        nowMs: Long,
        hasActiveSession: Boolean = false
    ): Updater.InstallSnapshot? {
        if (saved.state != "installing" && saved.state != "error") return null
        if (saved.version.isNotBlank() && !Updater.isNewer(saved.version, currentVersion)) return null
        if (saved.state == "error") return saved

        val ageMs = if (saved.updatedAtMs > 0L) (nowMs - saved.updatedAtMs).coerceAtLeast(0L) else 0L
        if ((saved.waitingUser || hasActiveSession) && ageMs < Updater.CONFIRM_TTL_MS) {
            return saved.copy(
                state = "installing",
                progress = 100,
                message = "请在设备上点「继续更新」确认安装",
                waitingUser = true
            )
        }
        if (saved.updatedAtMs > 0L && ageMs < Updater.HANDOFF_RESTORE_GRACE_MS) {
            // 恢复后也必须使用确认窗口，否则查询状态会在 60 秒报失败，15 秒后又允许重复提交。
            return saved.copy(
                state = "installing",
                progress = 100,
                message = "安装包已交给系统安装器，请在设备上点「继续更新」确认安装",
                waitingUser = true
            )
        }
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
            updatedAtMs = nowMs,
            waitingUser = false
        )
    }
}
