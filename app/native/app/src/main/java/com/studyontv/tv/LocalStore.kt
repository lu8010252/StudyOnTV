package com.studyontv.tv

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class LocalStore(
    context: Context,
    databaseName: String = "studyontv.db",
    private val readBootCount: () -> Int = {
        try {
            android.provider.Settings.Global.getInt(context.contentResolver, "boot_count", -1)
        } catch (_: Exception) { -1 }
    },
    private val readClock: () -> DeviceClock.Reading = DeviceClock::read
) : SQLiteOpenHelper(context, databaseName, null, 13) {
    internal fun clockReading(): DeviceClock.Reading = readClock()
    internal fun bootCount(): Int = readBootCount()
    companion object {
        val DEFAULT_PRAISE = listOf("太棒了！", "答对啦！", "完全正确！", "真厉害！", "好样的，继续保持！", "漂亮！你越来越熟练了")
        val DEFAULT_ENCOURAGE = listOf("没关系，记住正确答案就好", "差一点点，下一题加油！", "错误也是学习的一部分", "别灰心，再接再厉！")
        /** 第一个孩子沿用旧版本的存储键（不带前缀），升级时不需要搬运任何数据 */
        const val DEFAULT_CHILD = ""
        /** 设备级共享的设置：不随当前孩子切换 */
        internal val SHARED_KEYS = setOf(
            "admin_token", "speech_settings", "grading_settings", "bank_automation", "bank_automation_status",
            "daily_report_settings", "daily_report_status",
            "children", "active_child", "parent_access", "onboarded", "bank_market_sources",
            "tv_sleep_seq", "tv_last_awake"
        )
        /** 备份导出时必须排除的含密钥 / 鉴权存储键 */
        internal val SECRET_KV_KEYS = setOf(
            "admin_token", "speech_settings", "grading_settings", "parent_access", "daily_report_settings"
        )
        /** 绑定本机单调时钟、重启计数或半途会话的瞬态存储键：导出与恢复一律跳过，避免换机污染 */
        internal val EPHEMERAL_KV_KEYS = setOf(
            "active_round", "last_answer", "feedback_result", "feedback_deadline",
            "review_feedback", "remote_override", "rest_deadline", "rest_watched_ms",
            "boot_quota_ms", "video_lesson", "daily_report_status",
            "tv_sleep_seq", "tv_last_awake"
        )
        const val MAX_CHILDREN = 8
        /** 多设备裁剪式同步允许的范围白名单 */
        val SYNC_SCOPES = setOf("config", "questions", "speech", "grading")

        /** 统一 SQL 范围过滤结果：全部值通过参数化占位符绑定，杜绝 SQL 注入。 */
        internal data class SqlFilter(val clause: String, val args: List<String>)

        internal fun isValidChildId(id: String): Boolean = isValidChildIdImpl(id)
        internal fun normalizeChildPin(raw: String?): String? = normalizeChildPinImpl(raw)
        internal fun generatePinSalt(): String = generatePinSaltImpl()
        internal fun hashChildPin(pin: String, salt: String): String = hashChildPinImpl(pin, salt)
        internal fun verifyPinHash(pin: String, salt: String, expectedHash: String): Boolean = verifyPinHashImpl(pin, salt, expectedHash)
        internal fun childSummaryJson(id: String, name: String, createdAt: Long, active: Boolean, hasPin: Boolean): JSONObject =
            childSummaryJsonImpl(id, name, createdAt, active, hasPin)

        internal fun isEphemeralKvKey(key: String): Boolean = isEphemeralKvKeyImpl(key)
        internal fun normalizeSyncScopes(scopes: Collection<String>): Set<String> = normalizeSyncScopesImpl(scopes)
        internal fun isConfigSyncKvKey(key: String): Boolean = isConfigSyncKvKeyImpl(key)
        internal fun buildScopedSyncPayload(source: JSONObject, scopes: Set<String>): JSONObject =
            buildScopedSyncPayloadImpl(source, scopes)
        internal fun sanitizeKvValueForLocalOnly(key: String, value: String, localOnly: Boolean = LocalOnlyGuard.enabled): String =
            sanitizeKvValueForLocalOnlyImpl(key, value, localOnly)
        internal fun sanitizeBankAutomationForLocalOnly(raw: JSONObject, localOnly: Boolean = LocalOnlyGuard.enabled): JSONObject =
            sanitizeBankAutomationForLocalOnlyImpl(raw, localOnly)

        internal fun inSpacedScope(wrongOnly: Boolean, lastCorrect: Int, answered: Int, correct: Int): Boolean =
            inSpacedScopeImpl(wrongOnly, lastCorrect, answered, correct)
        internal fun resolveTimeZone(rawZoneId: String): TimeZone = resolveTimeZoneImpl(rawZoneId)
        internal fun startOfDayMillis(nowMs: Long, zone: TimeZone): Long = startOfDayMillisImpl(nowMs, zone)

        internal fun parseExtraQueue(raw: String): List<String> = parseExtraQueueImpl(raw)
        internal fun mergeExtraQueue(existing: List<String>, additions: List<String>): Pair<List<String>, Int> =
            mergeExtraQueueImpl(existing, additions)

        internal fun normalizeGradeSubjects(raw: JSONObject?): JSONObject = normalizeGradeSubjectsImpl(raw)
        internal fun parseGradeSubjects(raw: JSONObject?): Map<String, List<String>> = parseGradeSubjectsImpl(raw)
        internal fun matchesGradeSubjects(
            level: String,
            subject: String,
            gradeSubjects: Map<String, List<String>>,
            selectedLevel: String = ""
        ): Boolean = matchesGradeSubjectsImpl(level, subject, gradeSubjects, selectedLevel)

        internal fun buildScopeFilter(
            subjects: List<String> = emptyList(),
            levels: List<String> = emptyList(),
            selectedLevel: String = "",
            banks: List<String> = emptyList(),
            gradeSubjects: Map<String, List<String>> = emptyMap(),
            explicitSubjectFilter: Boolean = false
        ): SqlFilter = buildScopeFilterImpl(subjects, levels, selectedLevel, banks, gradeSubjects, explicitSubjectFilter)
    }

    internal val appContext: Context = context.applicationContext ?: context

    /** 测试库使用独立目录，避免回归测试清理媒体时伤到家庭题库的图片。 */
    val mediaDir: File = File(
        appContext.filesDir,
        if (databaseName == "studyontv.db") "media"
        else "media_" + databaseName.replace(Regex("[^A-Za-z0-9_.-]"), "_")
    )

    /** 按孩子缓存归一化后的配置 JSON 字符串，避免每秒 tick 反复查库、跑正则和解析周计划。 */
    internal val configCache = ConcurrentHashMap<String, String>()
    @Volatile internal var cachedChild: String? = null
    internal val childLock = Any()
    /** 批改其他孩子的主观题时在当前线程临时绑定到该孩子，避免改动全局 active_child 影响电视前台。 */
    internal val childOverride = ThreadLocal<String?>()

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        try { db.enableWriteAheadLogging() } catch (_: Exception) { }
    }

    override fun onCreate(db: SQLiteDatabase) {
        // bank / type 原来只存在 details 这个 JSON 字段里，题库页筛选、覆盖率统计都得全表扫描再逐行解析。
        // 第 9 版起同时写成独立列，筛选和排序能走索引，details 仍是完整题目（导出格式不变）。
        db.execSQL("CREATE TABLE questions(id TEXT PRIMARY KEY, subject TEXT, level TEXT, difficulty INTEGER, stem TEXT NOT NULL, options TEXT NOT NULL, answer INTEGER NOT NULL, tip TEXT, enabled INTEGER DEFAULT 1, created_at INTEGER, details TEXT, bank TEXT NOT NULL DEFAULT '默认题库', type TEXT NOT NULL DEFAULT 'single')")
        createQuestionIndexes(db)
        db.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY, v TEXT)")
        db.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT, payload TEXT, ts INTEGER, child TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE INDEX idx_events_ts ON events(ts)")
        createReviews(db)
        createProgress(db)
        createPoints(db)
        createQuestionStats(db)
        createChildren(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE questions ADD COLUMN details TEXT")
        if (oldVersion < 3) createReviews(db)
        if (oldVersion < 4) createProgress(db)
        if (oldVersion < 5) createPoints(db)
        if (oldVersion < 6) compactUsage(db)
        if (oldVersion < 7) createQuestionStats(db)
        // 自动淘汰改用上游的“掌握后暂停”，之前被我们淘汰（enabled=2）的题放回题库
        if (oldVersion < 8) db.execSQL("UPDATE questions SET enabled=1 WHERE enabled=2")
        if (oldVersion < 9) {
            // 多孩子（#132）：历史 / 使用时长 / 艾宾浩斯进度都按孩子隔离，旧的记录归第一个孩子
            createChildren(db)
            addColumn(db, "events", "child", "TEXT NOT NULL DEFAULT ''")
            migrateProgressForChildren(db)
        }
        // 错题库（#136，上游在 v8 加的列；我们这边 v8/v9 已被占用，改在 v10 补，addColumn 已存在则跳过）
        if (oldVersion < 10) addColumn(db, "question_stats", "last_correct", "INTEGER NOT NULL DEFAULT -1")
        // 上游 v9：题库 / 题型提成独立列（我们这边顺延到 v11）
        if (oldVersion < 11) {
            // 题库 / 题型提成独立列并回填。回填用 Kotlin 解析 details，不依赖 JSON_EXTRACT
            // （Android 5–11 自带的 SQLite 没有这个函数）。
            addColumn(db, "questions", "bank", "TEXT NOT NULL DEFAULT '默认题库'")
            addColumn(db, "questions", "type", "TEXT NOT NULL DEFAULT 'single'")
            backfillQuestionColumns(db)
            createQuestionIndexes(db)
        }
        if (oldVersion < 12) {
            // 上游第 10 版（我们顺延到 12）：question_stats 改为按孩子隔离的 (qid, child) 复合主键；
            // 同时把历史题目配图与手写批改里的内联 Base64 迁出到本地媒体文件，避免撑爆 CursorWindow。
            migrateQuestionStatsForChildren(db)
            migrateInlineMedia(db)
        }
        if (oldVersion < 13) {
            // 上游第 11 版（我们顺延到 13）：多孩子独立切换密码（加盐 SHA-256 哈希，默认空串表示未设密码）
            addColumn(db, "children", "pin_hash", "TEXT NOT NULL DEFAULT ''")
            addColumn(db, "children", "pin_salt", "TEXT NOT NULL DEFAULT ''")
        }
    }


    override fun close() {
        super.close()
        configCache.clear()
        synchronized(childLock) { cachedChild = null }
    }

    private fun createQuestionIndexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_questions_bank ON questions(bank)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_questions_type ON questions(type)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_questions_enabled ON questions(enabled)")
    }

    /** 把老库里 details 的 bank / type 抄进新列；分批读，避免几万道题一次性塞进内存。 */
    private fun backfillQuestionColumns(db: SQLiteDatabase) {
        val statement = db.compileStatement("UPDATE questions SET bank=?,type=? WHERE id=?")
        try {
            var last = -1L
            while (true) {
                val rows = ArrayList<Triple<String, String, String>>()
                db.rawQuery("SELECT rowid,id,details FROM questions WHERE rowid>? ORDER BY rowid LIMIT 500", arrayOf(last.toString())).use { c ->
                    while (c.moveToNext()) {
                        last = c.getLong(0)
                        val details = try { JSONObject(c.getString(2)?.takeIf { it.isNotBlank() } ?: "{}") } catch (_: Exception) { JSONObject() }
                        rows.add(Triple(c.getString(1), details.optString("bank").ifBlank { "默认题库" }, details.optString("type").ifBlank { "single" }))
                    }
                }
                if (rows.isEmpty()) break
                rows.forEach { (id, bank, type) ->
                    statement.clearBindings()
                    statement.bindString(1, bank)
                    statement.bindString(2, type)
                    statement.bindString(3, id)
                    statement.executeUpdateDelete()
                }
            }
        } finally {
            statement.close()
        }
    }

    private fun addColumn(db: SQLiteDatabase, table: String, column: String, type: String) {
        val columns = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { while (it.moveToNext()) columns.add(it.getString(1)) }
        if (column !in columns) db.execSQL("ALTER TABLE $table ADD COLUMN $column $type")
    }

    private fun createChildren(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS children(id TEXT PRIMARY KEY, name TEXT NOT NULL, created_at INTEGER NOT NULL, pin_hash TEXT NOT NULL DEFAULT '', pin_salt TEXT NOT NULL DEFAULT '')")
    }

    /** 旧的 question_progress 以 qid 为主键，多孩子后必须变成 (qid, child) 复合主键 */
    private fun migrateProgressForChildren(db: SQLiteDatabase) {
        val columns = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info(question_progress)", null).use { while (it.moveToNext()) columns.add(it.getString(1)) }
        if ("child" in columns) return
        db.execSQL("ALTER TABLE question_progress RENAME TO question_progress_legacy")
        createProgress(db)
        db.execSQL("INSERT INTO question_progress(qid,child,repetitions,interval_days,ease,due_at,updated_at) " +
            "SELECT qid,'',repetitions,interval_days,ease,due_at,updated_at FROM question_progress_legacy")
        db.execSQL("DROP TABLE question_progress_legacy")
    }

    /** 旧的 question_stats 整机共用一份，二胎家庭两个孩子的错题与覆盖率会互相串改；升级为 (qid, child) 复合主键并把旧统计归到默认孩子名下。 */
    private fun migrateQuestionStatsForChildren(db: SQLiteDatabase) {
        val columns = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info(question_stats)", null).use { while (it.moveToNext()) columns.add(it.getString(1)) }
        if (columns.isEmpty()) {
            createQuestionStats(db)
            return
        }
        if ("child" in columns) return
        val lastCol = if ("last_correct" in columns) "last_correct" else "-1"
        db.execSQL("DROP TABLE IF EXISTS question_stats_legacy")
        db.execSQL("ALTER TABLE question_stats RENAME TO question_stats_legacy")
        createQuestionStats(db)
        db.execSQL(
            "INSERT OR REPLACE INTO question_stats(qid,child,presented,answered,correct,last_at,last_correct) " +
                "SELECT qid,'',presented,answered,correct,last_at,$lastCol FROM question_stats_legacy"
        )
        db.execSQL("DROP TABLE question_stats_legacy")
    }

    /**
     * 逐行迁移历史库里的内联 `data:image/`：
     * 用 `LIKE '%data:image/%'` 跳过绝大多数纯文字行，且每次 `LIMIT 1` 读取单行，避免多张大图同时进入 2MB CursorWindow。
     */
    private fun migrateInlineMedia(db: SQLiteDatabase) {
        val updateQ = db.compileStatement("UPDATE questions SET details=? WHERE id=?")
        try {
            var lastRow = -1L
            while (true) {
                var rowId = -1L
                var id = ""
                var raw = ""
                db.rawQuery(
                    "SELECT rowid,id,details FROM questions WHERE rowid>? AND details LIKE '%data:image%' ORDER BY rowid LIMIT 1",
                    arrayOf(lastRow.toString())
                ).use { c ->
                    if (c.moveToFirst()) {
                        rowId = c.getLong(0)
                        id = c.getString(1) ?: ""
                        raw = c.getString(2) ?: ""
                    }
                }
                if (rowId < 0) break
                lastRow = rowId
                val updated = migrateQuestionDetailsJson(raw)
                if (updated != null && updated != raw) {
                    updateQ.clearBindings()
                    updateQ.bindString(1, updated)
                    updateQ.bindString(2, id)
                    updateQ.executeUpdateDelete()
                }
            }
        } finally {
            updateQ.close()
        }

        val updateR = db.compileStatement("UPDATE reviews SET payload=? WHERE id=?")
        try {
            var lastRow = -1L
            while (true) {
                var rowId = -1L
                var id = ""
                var raw = ""
                db.rawQuery(
                    "SELECT rowid,id,payload FROM reviews WHERE rowid>? AND payload LIKE '%data:image%' ORDER BY rowid LIMIT 1",
                    arrayOf(lastRow.toString())
                ).use { c ->
                    if (c.moveToFirst()) {
                        rowId = c.getLong(0)
                        id = c.getString(1) ?: ""
                        raw = c.getString(2) ?: ""
                    }
                }
                if (rowId < 0) break
                lastRow = rowId
                val updated = migrateReviewPayloadJson(raw)
                if (updated != null && updated != raw) {
                    updateR.clearBindings()
                    updateR.bindString(1, updated)
                    updateR.bindString(2, id)
                    updateR.executeUpdateDelete()
                }
            }
        } finally {
            updateR.close()
        }
    }

    private fun migrateDataUrlField(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("data:image/", ignoreCase = true)) return raw
        return try {
            MediaStore.saveDataUrl(mediaDir, trimmed, 2_000_000)
        } catch (_: Exception) {
            // 历史脏数据无法解码时清空坏图引用，绝不让数据库升级抛异常卡死启动
            ""
        }
    }

    private fun migrateQuestionObjectMedia(obj: JSONObject): Boolean {
        var changed = false
        val image = obj.optString("image")
        if (image.startsWith("data:image/", ignoreCase = true)) {
            obj.put("image", migrateDataUrlField(image))
            changed = true
        }
        val images = obj.optJSONArray("images")
        if (images != null) {
            val next = JSONArray()
            var arrChanged = false
            for (i in 0 until images.length()) {
                val v = images.optString(i)
                val m = migrateDataUrlField(v)
                if (m != v) arrChanged = true
                if (m.isNotEmpty()) next.put(m)
            }
            if (arrChanged) {
                obj.put("images", next)
                changed = true
            }
        }
        val optImgs = obj.optJSONArray("optionImages")
        if (optImgs != null) {
            val next = JSONArray()
            var arrChanged = false
            for (i in 0 until optImgs.length()) {
                val v = optImgs.optString(i)
                val m = migrateDataUrlField(v)
                if (m != v) arrChanged = true
                next.put(m)
            }
            if (arrChanged) {
                obj.put("optionImages", next)
                changed = true
            }
        }
        return changed
    }

    private fun migrateQuestionDetailsJson(raw: String): String? = try {
        val obj = JSONObject(raw)
        if (migrateQuestionObjectMedia(obj)) obj.toString() else null
    } catch (_: Exception) { null }

    private fun migrateReviewPayloadJson(raw: String): String? = try {
        val obj = JSONObject(raw)
        var changed = false
        obj.optJSONObject("input")?.let { input ->
            val drawing = input.optString("drawing")
            if (drawing.startsWith("data:image/", ignoreCase = true)) {
                val migrated = migrateDataUrlField(drawing)
                if (migrated.isEmpty()) input.remove("drawing") else input.put("drawing", migrated)
                changed = true
            }
        }
        obj.optJSONObject("question")?.let { q ->
            if (migrateQuestionObjectMedia(q)) changed = true
        }
        if (changed) obj.toString() else null
    } catch (_: Exception) { null }

    /**
     * 旧版本每秒写一条 usage 事件，一天可达上万行，导致 /api/state、成长记录越来越慢（Issue #2：后台加载卡）。
     * 升级时按小时合并成一条。
     */
    private fun compactUsage(db: SQLiteDatabase) {
        val buckets = LinkedHashMap<Long, Long>()
        db.rawQuery("SELECT payload,ts FROM events WHERE type='usage'", null).use { c ->
            while (c.moveToNext()) {
                val ms = try { JSONObject(c.getString(0)).optLong("milliseconds") } catch (_: Exception) { 0L }
                val hour = c.getLong(1) / 3600000 * 3600000
                buckets[hour] = (buckets[hour] ?: 0L) + ms
            }
        }
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM events WHERE type='usage'")
            buckets.forEach { (hour, ms) ->
                if (ms > 0) db.execSQL("INSERT INTO events(type,payload,ts) VALUES(?,?,?)", arrayOf<Any>("usage", JSONObject().put("milliseconds", ms).toString(), hour))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun createQuestionStats(db: SQLiteDatabase) {
        // IF NOT EXISTS：升级过程被打断 / 重复升级时不能整库异常，否则 /api/state、题库都读不出来
        // last_correct：最近一次作答是否正确，-1 = 还没作答过（错题库用它判断是不是错题）
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS question_stats(" +
                "qid TEXT NOT NULL, " +
                "child TEXT NOT NULL DEFAULT '', " +
                "presented INTEGER NOT NULL DEFAULT 0, " +
                "answered INTEGER NOT NULL DEFAULT 0, " +
                "correct INTEGER NOT NULL DEFAULT 0, " +
                "last_at INTEGER NOT NULL DEFAULT 0, " +
                "last_correct INTEGER NOT NULL DEFAULT -1, " +
                "PRIMARY KEY(qid, child))"
        )
    }

    fun presented(id: String, child: String = activeChild()) {
        writableDatabase.execSQL("INSERT OR IGNORE INTO question_stats(qid,child) VALUES(?,?)", arrayOf(id, child))
        writableDatabase.execSQL(
            "UPDATE question_stats SET presented=presented+1,last_at=? WHERE qid=? AND child=?",
            arrayOf<Any>(clockReading().millis, id, child)
        )
    }

    fun answered(id: String, correct: Boolean, child: String = activeChild()) {
        val flag = if (correct) 1 else 0
        writableDatabase.execSQL("INSERT OR IGNORE INTO question_stats(qid,child) VALUES(?,?)", arrayOf(id, child))
        writableDatabase.execSQL(
            "UPDATE question_stats SET answered=answered+1,correct=correct+?,last_correct=?,last_at=? WHERE qid=? AND child=?",
            arrayOf<Any>(flag, flag, clockReading().millis, id, child)
        )
    }

    /** 题库里的题目 id：删除题库前先拿到，用来判断孩子手上那一轮是不是被删掉了。 */
    fun idsInBank(bank: String): List<String> {
        require(bank.isNotBlank()) { "请选择题库" }
        val ids = mutableListOf<String>()
        readableDatabase.rawQuery("SELECT id FROM questions WHERE bank=?", arrayOf(bank)).use { cursor ->
            while (cursor.moveToNext()) ids.add(cursor.getString(0))
        }
        return ids
    }

    fun deleteBank(bank: String): Int = deleteQuestions(idsInBank(bank))

    /** AI 出题查重只需要题干字符串，避免把整表 details 和统计全读出来。 */
    fun allStems(): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery("SELECT stem FROM questions", null).use { c ->
            while (c.moveToNext()) c.getString(0)?.let { out.add(it) }
        }
        return out
    }

    /** 出题 / 结算时校验题目是否还在：家长可能刚在管理页删掉这一题。 */
    fun questionExists(id: String): Boolean = readableDatabase.rawQuery("SELECT 1 FROM questions WHERE id=? LIMIT 1", arrayOf(id)).use {
        it.moveToFirst()
    }

    private fun createProgress(db: SQLiteDatabase) {
        // 每个孩子各自一套复习进度（#132）；旧库在 migrateProgressForChildren 里搬过来，child='' 是第一个孩子
        db.execSQL("CREATE TABLE IF NOT EXISTS question_progress(qid TEXT NOT NULL, child TEXT NOT NULL DEFAULT '', repetitions INTEGER NOT NULL, interval_days INTEGER NOT NULL, ease REAL NOT NULL, due_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY(qid, child))")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_question_due ON question_progress(due_at)")
    }

    // ---- 积分账本：id 同时作为星星屋的幂等键 extId，synced=0 表示还没同步到星星屋 ----
    private fun createPoints(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE points_ledger(id TEXT PRIMARY KEY, ts INTEGER NOT NULL, delta INTEGER NOT NULL, reason TEXT NOT NULL, synced INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX idx_points_ts ON points_ledger(ts)")
    }

    fun addPoints(delta: Int, reason: String): String {
        val id = UUID.randomUUID().toString()
        writableDatabase.insert("points_ledger", null, ContentValues().apply {
            put("id", id); put("ts", System.currentTimeMillis()); put("delta", delta); put("reason", reason.take(40)); put("synced", 0)
        })
        return id
    }

    fun pointsEarnedToday(): Int = readableDatabase.rawQuery(
        "SELECT COALESCE(SUM(delta),0) FROM points_ledger WHERE ts>=?", arrayOf(startOfToday().toString())
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun pendingPoints(limit: Int = 50): List<Triple<String, Int, String>> {
        val out = ArrayList<Triple<String, Int, String>>()
        readableDatabase.rawQuery("SELECT id,delta,reason FROM points_ledger WHERE synced=0 ORDER BY ts LIMIT ?", arrayOf(limit.toString())).use {
            while (it.moveToNext()) out.add(Triple(it.getString(0), it.getInt(1), it.getString(2)))
        }
        return out
    }

    fun pendingPointsCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM points_ledger WHERE synced=0", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    fun pendingPointsSum(): Int = readableDatabase.rawQuery("SELECT COALESCE(SUM(delta),0) FROM points_ledger WHERE synced=0", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    fun markPointsSynced(id: String) {
        writableDatabase.execSQL("UPDATE points_ledger SET synced=1 WHERE id=?", arrayOf(id))
    }

    fun recentPoints(limit: Int = 20): JSONArray {
        val out = JSONArray()
        readableDatabase.rawQuery("SELECT ts,delta,reason,synced FROM points_ledger ORDER BY ts DESC LIMIT ?", arrayOf(limit.toString())).use {
            while (it.moveToNext()) out.put(JSONObject().put("ts", it.getLong(0)).put("delta", it.getInt(1))
                .put("reason", it.getString(2)).put("synced", it.getInt(3) == 1))
        }
        return out
    }

    fun progressState(id: String, child: String = activeChild()): SpacedRepetition.State =
        readableDatabase.rawQuery(
            "SELECT repetitions,interval_days,ease FROM question_progress WHERE qid=? AND child=?",
            arrayOf(id, child)
        ).use {
            if (it.moveToFirst()) SpacedRepetition.State(it.getInt(0), it.getLong(1), it.getDouble(2))
            else SpacedRepetition.State()
        }

    fun previewIntervals(id: String, child: String = activeChild()): JSONObject =
        SpacedRepetition.previewLabels(progressState(id, child))

    fun recordProgress(id: String, quality: Int) {
        val child = activeChild()
        val current = progressState(id, child)
        val now = clockReading().millis
        val step = SpacedRepetition.next(current, quality, now)
        writableDatabase.insertWithOnConflict("question_progress", null, ContentValues().apply {
            put("qid", id); put("child", child); put("repetitions", step.repetitions)
            put("interval_days", step.intervalDays); put("ease", step.ease)
            put("due_at", step.dueAt); put("updated_at", now)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @JvmOverloads
    fun repetitionStats(child: String = activeChild()): JSONObject {
        val wrongOnly = config(child).optString("spacedScope") == "wrong_only"
        val nowStr = clockReading().millis.toString()
        val sql = if (wrongOnly) {
            "SELECT COUNT(*),COALESCE(SUM(CASE WHEN question_progress.due_at<=? AND (stats.last_correct=0 OR COALESCE(stats.answered,0)>COALESCE(stats.correct,0)) THEN 1 ELSE 0 END),0) " +
                "FROM question_progress JOIN questions ON questions.id=question_progress.qid " +
                "LEFT JOIN question_stats stats ON stats.qid=questions.id AND stats.child=question_progress.child " +
                "WHERE questions.enabled=1 AND question_progress.child=?"
        } else {
            "SELECT COUNT(*),COALESCE(SUM(CASE WHEN due_at<=? THEN 1 ELSE 0 END),0) " +
                "FROM question_progress JOIN questions ON questions.id=question_progress.qid " +
                "WHERE questions.enabled=1 AND question_progress.child=?"
        }
        return readableDatabase.rawQuery(sql, arrayOf(nowStr, child)).use {
            if (it.moveToFirst()) JSONObject().put("studied", it.getInt(0)).put("due", it.getInt(1))
            else JSONObject().put("studied", 0).put("due", 0)
        }
    }

    private fun createReviews(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE reviews(id TEXT PRIMARY KEY, nonce TEXT UNIQUE, state TEXT NOT NULL, payload TEXT NOT NULL, ts INTEGER NOT NULL)")
    }

    fun saveReview(value: JSONObject) {
        writableDatabase.insertWithOnConflict("reviews", null, ContentValues().apply {
            put("id", value.getString("id")); put("nonce", value.getJSONObject("input").getString("nonce"))
            put("state", value.optString("state", "pending")); put("payload", value.toString()); put("ts", value.getLong("ts"))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun noteReview(value: JSONObject) {
        writableDatabase.update("reviews", ContentValues().apply { put("payload", value.toString()) },
            "id=? AND state='pending'", arrayOf(value.getString("id")))
    }

    fun review(id: String): JSONObject? = readableDatabase.rawQuery("SELECT payload FROM reviews WHERE id=?", arrayOf(id)).use {
        if (it.moveToFirst()) JSONObject(it.getString(0)) else null
    }

    fun reviews(state: String, child: String? = null): JSONArray {
        val out = JSONArray()
        val filter = if (state == "all") "" else "WHERE state=?"
        readableDatabase.rawQuery("SELECT payload FROM reviews $filter ORDER BY ts DESC LIMIT 200", if (state == "all") null else arrayOf(state)).use {
            while (it.moveToNext()) {
                val obj = JSONObject(it.getString(0))
                if (child == null || obj.optString("child", DEFAULT_CHILD) == child) out.put(obj)
            }
        }
        return out
    }

    /** 当前孩子：默认孩子用空串，沿用旧版本的存储键，升级时不用搬运数据 */
    @Volatile internal var cachedChild: String? = null
    internal val childLock = Any()
    /** 批改其他孩子的主观题时在当前线程临时绑定到该孩子，避免改动全局 active_child 影响电视上前台正在学习的孩子。 */
    internal val childOverride = ThreadLocal<String?>()

    fun childExists(id: String): Boolean =
        id == DEFAULT_CHILD || readableDatabase.rawQuery("SELECT 1 FROM children WHERE id=? LIMIT 1", arrayOf(id)).use { it.moveToFirst() }

    fun <T> withChild(childId: String, block: () -> T): T {
        val prev = childOverride.get()
        childOverride.set(childId)
        return try {
            block()
        } finally {
            if (prev == null) childOverride.remove() else childOverride.set(prev)
        }
    }

    fun activeChild(): String {
        childOverride.get()?.let { return it }
        cachedChild?.let { return it }
        synchronized(childLock) {
            cachedChild?.let { return it }
            val stored = rawGet("active_child")
            val valid = when {
                stored.isEmpty() -> DEFAULT_CHILD
                readableDatabase.rawQuery("SELECT 1 FROM children WHERE id=? LIMIT 1", arrayOf(stored)).use { it.moveToFirst() } -> stored
                else -> { rawSet("active_child", DEFAULT_CHILD); DEFAULT_CHILD }
            }
            cachedChild = valid
            return valid
        }
    }

    /** 学习相关的键按孩子隔离；朗读 / 批改 / 远程题库这类设备设置仍共用一份 */
    internal fun scoped(key: String, child: String = activeChild()): String {
        if (key in SHARED_KEYS) return key
        return if (child == DEFAULT_CHILD) key else "child:$child:$key"
    }

    internal fun rawGet(key: String, default: String = ""): String =
        readableDatabase.rawQuery("SELECT v FROM kv WHERE k=?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) ?: default else default
        }

    internal fun rawSet(key: String, value: String) {
        writableDatabase.insertWithOnConflict("kv", null, ContentValues().apply {
            put("k", key); put("v", value)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        if (key == "config" || key.endsWith(":config")) {
            configCache.clear()
        }
    }

    fun get(key: String, default: String = ""): String = rawGet(scoped(key), default)
    fun set(key: String, value: String) = rawSet(scoped(key), value)

    fun <T> withChild(childId: String, block: () -> T): T = withChildImpl(childId, block)
    fun children(): JSONArray = childrenImpl()
    fun createChild(raw: String, pin: String? = null): JSONObject = createChildImpl(raw, pin)
    fun updateChild(id: String, raw: String, pin: String? = null): JSONObject = updateChildImpl(id, raw, pin)
    fun renameChild(id: String, raw: String): JSONObject = updateChild(id, raw, null)
    fun childHasPin(childId: String): Boolean = childHasPinImpl(childId)

    fun verifyChildPin(childId: String, pin: String): Boolean {
        ensureDefaultChild()
        val candidate = pin.trim()
        if (candidate.isEmpty()) return false
        return readableDatabase.rawQuery("SELECT pin_hash,pin_salt FROM children WHERE id=? LIMIT 1", arrayOf(childId)).use {
            if (!it.moveToFirst()) return false
            verifyPinHash(candidate, it.getString(1).orEmpty(), it.getString(0).orEmpty())
        }
    }

    /** 删除孩子档案：连同他的学习记录、错题统计、复习进度、主观题批改和孤儿手写图一起清掉，题目本身保留 */
    fun deleteChild(id: String): Boolean {
        require(id != DEFAULT_CHILD) { "第一个孩子不能删除，可以改名" }
        val db = writableDatabase
        // 统一锁顺序：永远先 childLock、再 SQLite 写事务，避免与 switchChild()/activeChild() 产生 AB-BA 死锁
        synchronized(childLock) {
            db.beginTransaction()
            try {
                db.delete("children", "id=?", arrayOf(id))
                db.delete("kv", "k LIKE ?", arrayOf("child:$id:%"))
                db.delete("events", "child=?", arrayOf(id))
                db.delete("question_progress", "child=?", arrayOf(id))
                db.delete("question_stats", "child=?", arrayOf(id))
                // Android 5+ 自带 SQLite 不支持 JSON_EXTRACT，在 Kotlin 层过滤属于该孩子的批改记录
                val reviewIds = ArrayList<String>()
                db.rawQuery("SELECT id,payload FROM reviews", null).use { c ->
                    while (c.moveToNext()) {
                        val rid = c.getString(0) ?: continue
                        val payload = c.getString(1) ?: continue
                        val owner = try { JSONObject(payload).optString("child", DEFAULT_CHILD) } catch (_: Exception) { DEFAULT_CHILD }
                        if (owner == id) reviewIds.add(rid)
                    }
                }
                for (rid in reviewIds) db.delete("reviews", "id=?", arrayOf(rid))
                configCache.remove(id)
                if (activeChild() == id) switchChild(DEFAULT_CHILD)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        if (!db.inTransaction()) pruneMedia()
        return true
    }

    fun switchChild(id: String) {
        synchronized(childLock) {
            ensureDefaultChild()
            val exists = readableDatabase.rawQuery("SELECT 1 FROM children WHERE id=? LIMIT 1", arrayOf(id)).use { it.moveToFirst() }
            require(exists) { "孩子档案不存在" }
            rawSet("active_child", id)
            cachedChild = id
        }
    }

    fun adminToken(): String = get("admin_token").ifEmpty {
        UUID.randomUUID().toString().also { set("admin_token", it) }
    }

    @JvmOverloads
    fun config(child: String = activeChild()): JSONObject {
        // 每次返回全新 JSONObject 副本，防止调用方原地修改返回对象污染缓存
        configCache[child]?.let { return JSONObject(it) }
        val defaults = JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0).put("sessionMinutes", 10)
            .put("questionsPerRound", 5).put("roundsPerDay", 3).put("passRatio", 0.6)
            .put("windowStart", "18:30").put("windowEnd", "20:00").put("allDay", true)
            .put("supervisionEnabled", true)
            .put("spacedRepetitionEnabled", false).put("memorizeFirst", false).put("spacedScope", "all")
            // 覆盖优先：没答对过的题先出，保证题库里的题都会被走到一次（家长面板可关）
            .put("coverageFirst", true)
            // 新题优先：一次都没出过的题排在前面（#230，默认关）
            .put("newFirst", false)
            .put("playMode", "round").put("extraEnabled", true).put("shuffleOptions", false).put("showCountdown", true)
            .put("wrongThreshold", 3).put("extraQuestions", 2)
            .put("difficultyRewardEnabled", false)
            .put("difficultyRewards", JSONObject().put("1", 1).put("2", 2).put("3", 3).put("4", 4).put("5", 5))
            .put("praisePhrases", JSONArray(DEFAULT_PRAISE)).put("encouragePhrases", JSONArray(DEFAULT_ENCOURAGE))
            .put("autoNextSeconds", 0).put("scheduleMode", "allow").put("blockSettingsDuringControl", true).put("theme", if (BuildConfig.FLAVOR == "tv") "dark" else "system")
            .put("holidayMode", "sunday")
            .put("bootFreeMinutes", 0).put("bootFreeIntervalMinutes", 0)
            .put("dailyLimitEnabled", true).put("roundsLimitEnabled", true)
            .put("restEnabled", false).put("restWatchMinutes", 40).put("restMinutes", 10)
            .put("wrongReviewSeconds", 0).put("fontScale", 100).put("childSelectLevel", false)
            .put("trafficAssistEnabled", false)
            // #122：部分固件（海信 VIDAA）会把普通应用的全屏悬浮窗压在硬件视频层下面，
            // 家长可强制改走全屏学习页；默认仍由 GateService 按可见性自动判断。
            .put("forceFullscreenGate", false)
            .put("watchWhitelist", JSONArray()).put("allowQuizUnlock", false)
            .put("learningContent", "quiz").put("educationalVideos", JSONArray()).put("videoMinutes", 1)
            .put("quizBanks", JSONArray())
            .put("quizSubjects", JSONArray()).put("quizLevels", JSONArray())
            .put("gradeSubjects", JSONObject())
            .put("timePoints", JSONArray()).put("exemptWindows", JSONArray())
            .put("timezone", "")
            .put("version", 1)
        val saved = try { JSONObject(rawGet(scoped("config", child), "{}")) } catch (_: Exception) { JSONObject() }
        saved.keys().forEach { defaults.put(it, saved.get(it)) }
        defaults.put("theme", when (defaults.optString("theme")) { "light", "daylight" -> "light"; "system" -> "system"; "dark", "midnight", "nord", "amber" -> "dark"; else -> if (BuildConfig.FLAVOR == "tv") "dark" else "system" })
        val timePattern = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")
        val validStart = timePattern.matches(defaults.optString("windowStart"))
        val validEnd = timePattern.matches(defaults.optString("windowEnd"))
        if (!validStart) defaults.put("windowStart", "18:30")
        if (!validEnd) defaults.put("windowEnd", "20:00")
        if (!saved.has("allDay") && validStart && validEnd && saved.optString("windowStart") == saved.optString("windowEnd")) defaults.put("allDay", true)
        val migrated = normalizeWeek(saved.optJSONArray("weekSlots"))
            ?: if (saved.has("allDay") || saved.has("windowStart") || saved.has("windowEnd")) {
                val oldDefault = !defaults.optBoolean("allDay") &&
                    defaults.optString("windowStart") == "18:30" && defaults.optString("windowEnd") == "20:00"
                if (oldDefault) { defaults.put("allDay", true); fullWeek() }
                else weekFromWindow(defaults.optBoolean("allDay"), defaults.optString("windowStart"), defaults.optString("windowEnd"))
            } else fullWeek()
        defaults.put("weekSlots", migrated)
        if (defaults.optString("holidayMode") !in listOf("sunday", "normal")) {
            defaults.put("holidayMode", "sunday")
        }
        if (defaults.optString("spacedScope") !in listOf("all", "wrong_only")) {
            defaults.put("spacedScope", "all")
        }
        defaults.put("gradeSubjects", normalizeGradeSubjects(defaults.optJSONObject("gradeSubjects")))
        val snapshot = defaults.toString()
        configCache[child] = snapshot
        return JSONObject(snapshot)
    }

    private fun weekFromWindow(allDay: Boolean, start: String, end: String): JSONArray {
        fun minutes(value: String): Int? = try { value.split(":").let { it[0].toInt() * 60 + it[1].toInt() } } catch (_: Exception) { null }
        val from = minutes(start) ?: 18 * 60 + 30
        val to = minutes(end) ?: 20 * 60
        val chars = CharArray(48) { index ->
            val minute = index * 30
            val on = allDay || if (from < to) minute in from until to else minute >= from || minute < to
            if (on) '1' else '0'
        }
        val day = String(chars)
        return JSONArray().apply { repeat(7) { put(day) } }
    }

    private fun fullWeek(): JSONArray = JSONArray().apply { repeat(7) { put("1".repeat(48)) } }

    private fun normalizeWeek(raw: JSONArray?): JSONArray? {
        if (raw == null || raw.length() != 7) return null
        val out = JSONArray()
        for (i in 0 until 7) {
            val day = raw.optString(i)
            if (day.length != 48 || day.any { it != '0' && it != '1' }) return null
            out.put(day)
        }
        return out
    }

    /**
     * 网课时段 / 大人豁免的校验（Issue #112）。时间精确到分钟，end < start 表示跨午夜。
     * days 用真实星期几：0 = 周一 … 6 = 周日，不受 holidayMode 影响。
     */
    private fun normalizeWindows(raw: JSONArray?, counted: Boolean, label: String): JSONArray {
        val out = JSONArray()
        val source = raw ?: return out
        require(source.length() <= 50) { "${label}最多 50 条" }
        val pattern = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")
        for (i in 0 until source.length()) {
            val item = source.optJSONObject(i) ?: throw IllegalArgumentException("${label}格式不正确")
            val name = item.optString("name").trim()
            require(name.isNotEmpty() && name.length <= 20) { "${label}名称需要 1–20 个字" }
            val start = item.optString("start")
            val end = item.optString("end")
            require(pattern.matches(start) && pattern.matches(end)) { "${label}需要有效的开始和结束时间（精确到分钟）" }
            require(start != end) { "${label}的开始与结束时间不能相同" }
            val days = JSONArray()
            val seen = mutableSetOf<Int>()
            val rawDays = item.optJSONArray("days") ?: JSONArray()
            for (d in 0 until rawDays.length()) {
                val day = rawDays.optInt(d, -1)
                require(day in 0..6) { "${label}的星期设置不正确" }
                if (seen.add(day)) days.put(day)
            }
            require(days.length() > 0) { "请为${label}选择星期" }
            val clean = JSONObject()
                .put("id", item.optString("id").trim().takeIf { it.isNotEmpty() && it.length <= 64 }
                    ?: ((if (counted) "tp_" else "ex_") + UUID.randomUUID()))
                .put("name", name).put("days", days).put("start", start).put("end", end)
            if (counted) {
                val mode = item.optString("mode", "free")
                require(mode in listOf("free", "counted")) { "${label}的用途需要为自由使用或计入限额" }
                clean.put("mode", mode)
                if (mode == "counted") {
                    val minutes = item.optInt("dailyMinutes", 0)
                    require(minutes in 1..480) { "计入限额的${label}需要 1–480 分钟" }
                    clean.put("dailyMinutes", minutes)
                }
            }
            out.put(clean)
        }
        return out
    }

    fun saveConfig(input: JSONObject): JSONObject {
        val next = config()
        val ranges = mapOf("dailyMinutes" to 1..480, "dailyFreeMinutes" to 0..120, "sessionMinutes" to 1..120,
            "questionsPerRound" to 1..100, "roundsPerDay" to 1..100,
            "wrongThreshold" to 1..100, "extraQuestions" to 1..100,
            "bootFreeMinutes" to 0..120, "bootFreeIntervalMinutes" to 0..1440,
            "restWatchMinutes" to 1..480, "restMinutes" to 1..120,
            "wrongReviewSeconds" to 0..300, "fontScale" to 75..200, "videoMinutes" to 1..30)
        ranges.forEach { (key, range) ->
            if (input.has(key)) {
                val value = input.getDouble(key)
                require(value.isFinite() && value == value.toInt().toDouble() && value.toInt() in range) { "$key 超出范围" }
                next.put(key, value.toInt())
            }
        }
        val wantsAllDay = if (input.has("allDay")) input.getBoolean("allDay") else next.optBoolean("allDay")
        listOf("windowStart", "windowEnd").forEach { key ->
            if (input.has(key)) {
                val valid = Regex("([01][0-9]|2[0-3]):[0-5][0-9]").matches(input.optString(key))
                require(wantsAllDay || valid) { "请输入有效的开始和结束时间" }
                if (valid) next.put(key, input.getString(key))
            }
        }
        if (input.has("timezone")) {
            val zone = input.optString("timezone").trim()
            require(zone in DeviceClock.ZONES) { "不支持的时区" }
            next.put("timezone", zone)
        }
        if (input.has("passRatio")) {
            val ratio = input.getDouble("passRatio")
            require(ratio.isFinite() && ratio > 0 && ratio <= 1) { "答对比例需要大于 0 且不超过 100%" }
            next.put("passRatio", ratio)
        }
        if (input.has("learningContent")) {
            require(input.getString("learningContent") in listOf("quiz", "video", "alternate")) { "未知学习内容模式" }
            next.put("learningContent", input.getString("learningContent"))
        }
        if (input.has("educationalVideos")) {
            val urls = input.getJSONArray("educationalVideos")
            require(urls.length() <= 50) { "最多 50 个公益视频" }
            for (i in 0 until urls.length()) {
                val url = urls.getString(i)
                require(url.length <= 2048 && (url.startsWith("https://") || url.startsWith("http://"))) { "请使用 HTTP/HTTPS 视频直链" }
                if (LocalOnlyGuard.enabled) {
                    require(LocalOnlyGuard.isLocalUrl(url)) { "仅本地隐私版（EU Local-Only）仅允许配置本机或局域网内的公益视频" }
                }
            }
            next.put("educationalVideos", urls)
        }
        if (input.has("watchWhitelist")) {
            val raw = input.optJSONArray("watchWhitelist") ?: throw IllegalArgumentException("白名单格式不正确")
            val clean = JSONArray()
            WatchWhitelist.normalize((0 until raw.length()).map { raw.optString(it) }).forEach { clean.put(it) }
            next.put("watchWhitelist", clean)
        }
        require(next.optString("learningContent", "quiz") == "quiz" || next.getJSONArray("educationalVideos").length() > 0) { "视频学习模式需要添加视频地址" }
        if (input.has("playMode")) {
            require(input.getString("playMode") in listOf("round", "streak", "practice", "count")) { "未知玩法" }
            next.put("playMode", input.getString("playMode"))
        }
        if (input.has("spacedScope")) {
            val scope = input.optString("spacedScope")
            require(scope in listOf("all", "wrong_only")) { "未知复习范围" }
            next.put("spacedScope", scope)
        }
        listOf(
            "supervisionEnabled", "memorizeFirst", "extraEnabled", "coverageFirst", "newFirst",
            "difficultyRewardEnabled", "allDay", "spacedRepetitionEnabled", "blockSettingsDuringControl",
            "shuffleOptions", "showCountdown", "dailyLimitEnabled", "roundsLimitEnabled", "restEnabled",
            "childSelectLevel", "trafficAssistEnabled", "forceFullscreenGate",
            "wrongFirst", "allowQuizUnlock"
        ).forEach {
            if (input.has(it)) next.put(it, input.getBoolean(it))
        }
        for (key in listOf("praisePhrases", "encouragePhrases")) if (input.has(key)) {
            val raw = input.getJSONArray(key)
            val clean = JSONArray()
            for (i in 0 until raw.length()) raw.optString(i).trim().takeIf { it.isNotEmpty() }?.let {
                require(it.length <= 40) { "每句鼓励语不超过 40 个字" }
                clean.put(it)
            }
            require(clean.length() <= 30) { "鼓励语最多 30 句" }
            next.put(key, if (clean.length() == 0) JSONArray(if (key == "praisePhrases") DEFAULT_PRAISE else DEFAULT_ENCOURAGE) else clean)
        }
        if (input.has("scheduleMode")) {
            require(input.getString("scheduleMode") in listOf("allow", "control")) { "未知的时段用途" }
            next.put("scheduleMode", input.getString("scheduleMode"))
        }
        for (key in listOf("quizSubjects", "quizLevels", "quizBanks")) if (input.has(key)) {
            val raw = input.optJSONArray(key) ?: JSONArray()
            val clean = JSONArray()
            for (i in 0 until minOf(raw.length(), 50)) raw.optString(i).trim().takeIf { it.isNotEmpty() && it.length <= (if (key.endsWith("Banks")) 64 else 32) }?.let { value ->
                if (!(0 until clean.length()).any { clean.optString(it) == value }) clean.put(value)
            }
            next.put(key, clean)
        }
        if (input.has("gradeSubjects")) {
            next.put("gradeSubjects", normalizeGradeSubjects(input.optJSONObject("gradeSubjects")))
        }
        if (input.has("weekSlots")) {
            val clean = normalizeWeek(input.optJSONArray("weekSlots")) ?: throw IllegalArgumentException("可用时段格式不正确")
            next.put("weekSlots", clean)
        }
        if (input.has("timePoints")) next.put("timePoints", normalizeWindows(input.optJSONArray("timePoints"), true, "网课时段"))
        if (input.has("exemptWindows")) next.put("exemptWindows", normalizeWindows(input.optJSONArray("exemptWindows"), false, "大人豁免时段"))
        if (input.has("holidayMode")) {
            require(input.getString("holidayMode") in listOf("sunday", "normal")) { "未知的节假日规则" }
            next.put("holidayMode", input.getString("holidayMode"))
        }
        if (input.has("theme")) {
            require(input.getString("theme") in listOf("dark", "light", "system")) { "外观需要为深色、浅色或跟随系统" }
            next.put("theme", input.getString("theme"))
        }
        if (input.has("autoNextSeconds")) {
            val value = input.getInt("autoNextSeconds")
            require(value in 0..30) { "自动下一题需要为 0–30 秒，0 表示手动" }
            next.put("autoNextSeconds", value)
        }
        if (input.has("difficultyRewards")) {
            val rewards = input.getJSONObject("difficultyRewards")
            for (star in 1..5) {
                val minutes = rewards.getDouble(star.toString())
                require(minutes.isFinite() && minutes in 0.1..120.0) { "每题奖励需要为 0.1–120 分钟" }
            }
            next.put("difficultyRewards", rewards)
        }
        next.put("version", next.optInt("version", 1) + 1)
        val snapshot = next.toString()
        set("config", snapshot)
        configCache[activeChild()] = snapshot
        return JSONObject(snapshot)
    }

    private fun placeholders(count: Int): String = List(count) { "?" }.joinToString(",")

    private fun appendScopeFilters(
        where: StringBuilder,
        args: MutableList<String>,
        subjects: List<String>,
        levels: List<String>,
        selectedLevel: String,
        banks: List<String>,
        gradeSubjects: Map<String, List<String>> = emptyMap(),
        explicitSubjectFilter: Boolean = false
    ) {
        val filter = buildScopeFilter(
            subjects = subjects,
            levels = levels,
            selectedLevel = selectedLevel,
            banks = banks,
            gradeSubjects = gradeSubjects,
            explicitSubjectFilter = explicitSubjectFilter
        )
        where.append(filter.clause)
        args.addAll(filter.args)
    }

    private fun buildQuestionOrder(
        spaced: Boolean,
        sortBy: String,
        wrongFirst: Boolean,
        coverageFirst: Boolean,
        newFirst: Boolean
    ): String {
        val base = if (spaced) {
            "CASE WHEN progress.due_at<=${clockReading().millis} THEN 0 WHEN progress.qid IS NULL THEN 1 ELSE 2 END, progress.due_at ASC, RANDOM()"
        } else when (sortBy) {
            "newest" -> "questions.created_at DESC, questions.rowid DESC"
            "oldest" -> "questions.created_at ASC, questions.rowid ASC"
            else -> "RANDOM()"
        }
        val tiers = mutableListOf<String>()
        if (wrongFirst) tiers.add("CASE WHEN stats.last_correct=0 THEN 0 ELSE 1 END")
        if (newFirst) tiers.add("CASE WHEN COALESCE(stats.presented,0)=0 THEN 0 ELSE 1 END")
        if (coverageFirst) tiers.add("CASE WHEN COALESCE(stats.correct,0)=0 THEN 0 ELSE 1 END, COALESCE(stats.presented,0) ASC")
        return (tiers + base).joinToString(", ")
    }

    /**
     * 出题单条查询：在 SQL 层完成范围筛选、排除上一题、错题筛选与排序，只读取命中的 1 道题，
     * 避免大题库每次换题都把几万行 JSON 扫进内存。
     */
    fun pickQuestion(
        subjects: List<String> = emptyList(),
        levels: List<String> = emptyList(),
        selectedLevel: String = "",
        banks: List<String> = emptyList(),
        spaced: Boolean = false,
        wrongFirst: Boolean = false,
        coverageFirst: Boolean = false,
        newFirst: Boolean = false,
        excludeId: String? = null,
        onlyWrong: Boolean = false,
        missedOnly: Boolean = false,
        minStar: Int = 1,
        excludeIds: Collection<String> = emptyList(),
        child: String = activeChild(),
        gradeSubjects: Map<String, List<String>> = emptyMap(),
        explicitSubjectFilter: Boolean = false
    ): JSONObject? {
        val items = pickDeck(
            count = 1, subjects = subjects, levels = levels, selectedLevel = selectedLevel,
            banks = banks, spaced = spaced, wrongFirst = wrongFirst, coverageFirst = coverageFirst,
            newFirst = newFirst, excludeId = excludeId, onlyWrong = onlyWrong, missedOnly = missedOnly,
            minStar = minStar, excludeIds = excludeIds, child = child,
            gradeSubjects = gradeSubjects, explicitSubjectFilter = explicitSubjectFilter
        )
        return if (items.length() > 0) items.getJSONObject(0) else null
    }

    fun pickDeck(
        count: Int,
        subjects: List<String> = emptyList(),
        levels: List<String> = emptyList(),
        selectedLevel: String = "",
        banks: List<String> = emptyList(),
        spaced: Boolean = false,
        wrongFirst: Boolean = false,
        coverageFirst: Boolean = false,
        newFirst: Boolean = false,
        excludeId: String? = null,
        onlyWrong: Boolean = false,
        missedOnly: Boolean = false,
        minStar: Int = 1,
        excludeIds: Collection<String> = emptyList(),
        child: String = activeChild(),
        gradeSubjects: Map<String, List<String>> = emptyMap(),
        explicitSubjectFilter: Boolean = false
    ): JSONArray {
        val where = StringBuilder("questions.enabled=1")
        val args = mutableListOf<String>()
        appendScopeFilters(where, args, subjects, levels, selectedLevel, banks, gradeSubjects, explicitSubjectFilter)
        // (二改) 最低星级 / 本轮已出过的题不再重复（调用方在挑不出题时会放宽）
        if (minStar > 1) { where.append(" AND questions.difficulty>=?"); args.add(minStar.toString()) }
        if (excludeIds.isNotEmpty()) {
            where.append(" AND questions.id NOT IN (${placeholders(excludeIds.size)})")
            args.addAll(excludeIds)
        }
        if (!excludeId.isNullOrEmpty()) {
            where.append(" AND questions.id!=?")
            args.add(excludeId)
        }
        if (onlyWrong) {
            where.append(" AND stats.last_correct=0")
        } else if (missedOnly) {
            where.append(" AND (stats.last_correct=0 OR COALESCE(stats.answered,0)>COALESCE(stats.correct,0))")
        }
        val joinArgs = mutableListOf<String>()
        val progressJoin = if (spaced) {
            joinArgs.add(child)
            " LEFT JOIN question_progress progress ON questions.id=progress.qid AND progress.child=?"
        } else ""
        joinArgs.add(child)
        val source = "questions$progressJoin LEFT JOIN question_stats stats ON questions.id=stats.qid AND stats.child=?"
        val order = buildQuestionOrder(spaced, "random", wrongFirst, coverageFirst, newFirst)
        return readQuestions(
            "SELECT questions.*,COALESCE(stats.presented,0) AS presented,COALESCE(stats.answered,0) AS answered_count," +
                "COALESCE(stats.correct,0) AS correct_count,COALESCE(stats.last_correct,-1) AS last_correct " +
                "FROM $source WHERE $where ORDER BY $order LIMIT ${count.coerceIn(1, 100)}",
            (joinArgs + args).toTypedArray()
        )
    }

    fun distinctLevels(
        allowedLevels: List<String> = emptyList(), subjects: List<String> = emptyList(),
        banks: List<String> = emptyList(), gradeSubjects: Map<String, List<String>> = emptyMap(),
        explicitSubjectFilter: Boolean = false
    ): List<String> = distinctLevelsImpl(allowedLevels, subjects, banks, gradeSubjects, explicitSubjectFilter)

    fun questionById(id: String, enabledOnly: Boolean = true, child: String = activeChild()): JSONObject? =
        questionByIdImpl(id, enabledOnly, child)

    fun extraQueue(child: String = activeChild()): List<String> = extraQueueImpl(child)
    fun addToExtraQueue(ids: List<String>, child: String = activeChild()): Int = addToExtraQueueImpl(ids, child)
    fun popExtraQueue(id: String, child: String = activeChild()): Boolean = popExtraQueueImpl(id, child)
    fun clearExtraQueue(child: String = activeChild()) = clearExtraQueueImpl(child)

    fun listWrongQuestions(
        subject: String? = null, level: String? = null, bank: String? = null,
        q: String? = null, child: String = activeChild()
    ): JSONObject = listWrongQuestionsImpl(subject, level, bank, q, child)

    fun markWrongMastered(ids: List<String> = emptyList(), all: Boolean = false, child: String = activeChild()): Int =
        markWrongMasteredImpl(ids, all, child)

    fun wrongQuestionsSample(subject: String? = null, limit: Int = 8, child: String = activeChild()): List<JSONObject> =
        wrongQuestionsSampleImpl(subject, limit, child)

    fun questions(
        subject: String? = null, level: String? = null, limit: Int = 200, spaced: Boolean = false,
        enabledOnly: Boolean = true, sortBy: String = "random", wrongFirst: Boolean = false,
        coverageFirst: Boolean = false, newFirst: Boolean = false, child: String = activeChild()
    ): JSONArray = questionsImpl(subject, level, limit, spaced, enabledOnly, sortBy, wrongFirst, coverageFirst, newFirst, child)

    /** 题目行的统一映射：出题、题库页、导出共用，保证返回字段口径一致。 */
    private fun readQuestions(sql: String, args: Array<String>): JSONArray {
        val out = JSONArray()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val details = c.getString(c.getColumnIndexOrThrow("details"))
                val item = if (details.isNullOrEmpty()) JSONObject() else JSONObject(details)
                item.put("id", c.getString(c.getColumnIndexOrThrow("id")))
                    .put("q", c.getString(c.getColumnIndexOrThrow("stem")))
                    .put("a", JSONArray(c.getString(c.getColumnIndexOrThrow("options"))))
                    .put("k", c.getInt(c.getColumnIndexOrThrow("answer")))
                    .put("difficulty", c.getInt(c.getColumnIndexOrThrow("difficulty")))
                    .put("tip", c.getString(c.getColumnIndexOrThrow("tip")) ?: "")
                    .put("subject", c.getString(c.getColumnIndexOrThrow("subject")) ?: "")
                    .put("level", c.getString(c.getColumnIndexOrThrow("level")) ?: "")
                    .put("bank", (c.getString(c.getColumnIndexOrThrow("bank")) ?: "").ifBlank { item.optString("bank").ifBlank { "默认题库" } })
                    .put("enabled", c.getInt(c.getColumnIndexOrThrow("enabled")) != 0)
                    .put("stats", JSONObject().put("presented", c.getInt(c.getColumnIndexOrThrow("presented")))
                        .put("answered", c.getInt(c.getColumnIndexOrThrow("answered_count")))
                        .put("correct", c.getInt(c.getColumnIndexOrThrow("correct_count")))
                        .put("lastCorrect", c.getInt(c.getColumnIndexOrThrow("last_correct")).let { if (it < 0) JSONObject.NULL else it == 1 }))
                if (!item.has("type")) item.put("type", (c.getString(c.getColumnIndexOrThrow("type")) ?: "").ifBlank { "single" })
                out.put(item)
            }
        }
        return out
    }

    private fun rowToItem(c: android.database.Cursor): JSONObject {
        val details = c.getString(c.getColumnIndexOrThrow("details"))
        val item = if (details.isNullOrEmpty()) JSONObject() else JSONObject(details)
        item.put("id", c.getString(c.getColumnIndexOrThrow("id")))
            .put("q", c.getString(c.getColumnIndexOrThrow("stem")))
            .put("a", JSONArray(c.getString(c.getColumnIndexOrThrow("options"))))
            .put("k", c.getInt(c.getColumnIndexOrThrow("answer")))
            .put("difficulty", c.getInt(c.getColumnIndexOrThrow("difficulty")))
            .put("tip", c.getString(c.getColumnIndexOrThrow("tip")) ?: "")
            .put("subject", c.getString(c.getColumnIndexOrThrow("subject")) ?: "")
            .put("level", c.getString(c.getColumnIndexOrThrow("level")) ?: "")
        if (!item.has("type")) item.put("type", "single")
        return item
    }

    /** 包含已淘汰的题；用来判断是否需要导入内置题库（淘汰完不能再重新导入一遍）。 */
    fun countAllQuestions(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM questions", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    /** LIKE 里的通配符要转义，否则家长搜索「100%」会当成通配符扫全库。 */
    private fun escapeLike(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    /**
     * 家长面板题库页用的分页查询：筛选、搜索、排序、分页全部在 SQL 里做，一次只取一页。
     * `inlineMedia = true` 用于导出题库 JSON 时将本地媒体路径还原为可跨设备导入的 Data URL。
     */
    fun questionPage(
        subject: String? = null, level: String? = null, bank: String? = null, search: String? = null,
        type: String? = null, difficulty: Int? = null, wrongOnly: Boolean = false, enabledOnly: Boolean = true,
        sortBy: String = "newest", limit: Int = 50, offset: Int = 0, inlineMedia: Boolean = false,
        child: String = activeChild()
    ): JSONObject = questionPageImpl(
        subject, level, bank, search, type, difficulty, wrongOnly, enabledOnly, sortBy, limit, offset, inlineMedia, child
    )

    fun questionMeta(child: String = activeChild()): JSONObject = questionMetaImpl(child)
    fun countQuestions(): Int = countQuestionsImpl()
    fun coverage(sample: Int = 20, child: String = activeChild(), gradeSubjects: Map<String, List<String>> = emptyMap()): JSONObject =
        coverageImpl(sample, child, gradeSubjects)
    fun studySummary(child: String = activeChild()): JSONObject = studySummaryImpl(child)
    fun learningAnalytics(days: Int = 14, child: String = activeChild()): JSONObject = learningAnalyticsImpl(days, child)

    fun upsertQuestion(item: JSONObject): String = upsertQuestionImpl(item)
    fun pruneMedia(): Int = pruneMediaImpl()
    fun importQuestions(items: JSONArray, skipDuplicates: Boolean = false): JSONObject = importQuestionsImpl(items, skipDuplicates)
    fun clearQuestions(): Int = clearQuestionsImpl()
    fun deleteQuestions(ids: List<String>): Int = deleteQuestionsImpl(ids)
    fun deleteQuestion(id: String): Boolean = deleteQuestions(listOf(id)) > 0
    fun setEnabled(ids: List<String>, enabled: Boolean): Int = setEnabledImpl(ids, enabled)

    fun exportBackup(includeQuestions: Boolean = true): JSONObject = exportBackupImpl(includeQuestions)
    fun exportScopedSync(scopes: Set<String>): JSONObject = exportScopedSyncImpl(scopes)
    fun applyScopedSync(payload: JSONObject, scopes: Set<String>, mode: String = "merge"): JSONObject =
        applyScopedSyncImpl(payload, scopes, mode)
    fun restoreBackup(backup: JSONObject, mode: String = "replace", scopes: Set<String>? = null): JSONObject =
        restoreBackupImpl(backup, mode, scopes)

    fun logEvent(type: String, payload: JSONObject) = logEventImpl(type, payload)
    fun recentEvents(limit: Int = 50): JSONArray = recentEventsImpl(limit)
    fun stats(start: Long, end: Long): JSONObject = statsFor(start, end, activeChild())
    fun todayStats(): JSONObject = todayStatsImpl()
    fun roundsDoneToday(): Int = roundsDoneTodayFor(activeChild())
    /** 事务内按已结算的 usage_day 统计组数（避免重复读库时读到中途状态） */
    fun roundsDoneToday(usageDayStart: Long): Int = roundsInDay(usageDayStart, activeChild())
    internal fun roundsInDay(dayStart: Long, child: String = activeChild()): Int = roundsInDayImpl(dayStart, child)
    fun historyDays(days: Int = 7): JSONArray = historyDaysImpl(days)
    fun timeZoneFor(child: String = activeChild()): TimeZone = timeZoneForImpl(child)
    fun calendarFor(child: String = activeChild()): Calendar = calendarForImpl(child)
    @JvmOverloads fun startOfToday(child: String = activeChild()): Long = startOfTodayAt(clockReading().millis, child)
    internal fun startOfTodayAt(millis: Long, child: String = activeChild()): Long = startOfDayMillis(millis, timeZoneFor(child))
}
