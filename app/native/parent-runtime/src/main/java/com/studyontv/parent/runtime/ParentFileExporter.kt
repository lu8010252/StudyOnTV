package com.studyontv.parent.runtime

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 家长端文件导出与快速分享器：
 * - 支持 WebView 分片或单次经 JS 桥写入文件（解决 Android WebView 吞掉 blob:/data: 下载的问题）；
 * - Android 10+ 零权限落盘至 `下载/StudyOnTV/`，同时拉起系统分享面板直达微信/QQ/文件管理；
 * - 优先走宿主 `ParentApkProvider` 的 `/exports/` URI，旧宿主自动回退 `MediaStore.Downloads` URI，无需升级 APK 即可热更生效。
 */
object ParentFileExporter {
    const val ACTION_EXPORT_FILE = "exportFile"
    const val ACTION_EXPORT_START = "exportFileStart"
    const val ACTION_EXPORT_CHUNK = "exportFileChunk"
    const val ACTION_EXPORT_FINISH = "exportFileFinish"
    const val ACTION_EXPORT_CANCEL = "exportFileCancel"

    internal const val EXPORTS_CACHE_DIR = "exports"
    private const val STAGING_DIR = "exports-staging"
    private const val MAX_EXPORT_BYTES = 64L * 1024L * 1024L
    private const val MAX_CONCURRENT_SESSIONS = 4
    private const val SESSION_TTL_MS = 10L * 60L * 1000L
    private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val MAX_CACHED_FILES = 16

    private val ALLOWED_EXTENSIONS = setOf("zip", "json", "md", "txt", "jpg", "jpeg", "png")
    private val INVALID_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

    private data class ExportSession(
        val id: String,
        val fileName: String,
        val mimeType: String,
        val tempFile: File,
        val createdAt: Long,
        var writtenBytes: Long = 0L
    )

    private val sessionsLock = Any()
    private val sessions = LinkedHashMap<String, ExportSession>()

    fun isExportAction(action: String): Boolean = action == ACTION_EXPORT_FILE ||
        action == ACTION_EXPORT_START ||
        action == ACTION_EXPORT_CHUNK ||
        action == ACTION_EXPORT_FINISH ||
        action == ACTION_EXPORT_CANCEL

    fun handleAction(context: Context, action: String, payloadJson: String): String {
        val payload = try {
            JSONObject(payloadJson.ifBlank { "{}" })
        } catch (_: Exception) {
            return errJson("invalid_json")
        }
        return when (action) {
            ACTION_EXPORT_FILE -> handleSingleShot(context, payload)
            ACTION_EXPORT_START -> handleStart(context, payload)
            ACTION_EXPORT_CHUNK -> handleChunk(payload)
            ACTION_EXPORT_FINISH -> handleFinish(context, payload)
            ACTION_EXPORT_CANCEL -> handleCancel(payload)
            else -> errJson("unsupported_action")
        }
    }

    /** 供 WebView DownloadListener 兜底使用：携带 Bearer Token 拉取设备文件并落盘分享。 */
    fun downloadHttpAndShare(
        context: Context,
        downloadUrl: String,
        token: String,
        fallbackFileName: String,
        userAgent: String? = null,
        isPrivateLan: Boolean = true
    ): Boolean {
        val stagingDir = File(context.cacheDir, STAGING_DIR).apply { mkdirs() }
        val tempFile = File(stagingDir, "http-${System.currentTimeMillis()}.part")
        var conn: HttpURLConnection? = null
        return try {
            val parsedUrl = URL(downloadUrl)
            val rawConn = if (isPrivateLan) parsedUrl.openConnection(Proxy.NO_PROXY) else parsedUrl.openConnection()
            val cookie = try { CookieManager.getInstance().getCookie(downloadUrl) } catch (_: Throwable) { null }
            conn = (rawConn as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
            }
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            val disposition = conn.getHeaderField("Content-Disposition")
            val contentType = conn.contentType?.substringBefore(';')?.trim().orEmpty()
            val guessed = URLUtil.guessFileName(downloadUrl, disposition, contentType.ifBlank { null })
            val name = sanitizeFileName(guessed.ifBlank { fallbackFileName })
            var total = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_EXPORT_BYTES) throw IllegalStateException("文件过大")
                        output.write(buf, 0, n)
                    }
                }
            }
            val res = saveAndShareFile(context, name, contentType, tempFile, share = true)
            if (res.optBoolean("ok") && res.optString("mode") == "saved") {
                showToast(context, "已保存到 ${res.optString("savedPath", "下载/StudyOnTV")}")
            }
            res.optBoolean("ok")
        } catch (e: Exception) {
            showToast(context, "导出失败：${e.message ?: "请重试"}")
            false
        } finally {
            conn?.disconnect()
            try { tempFile.delete() } catch (_: Throwable) { }
        }
    }

    fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val stripped = INVALID_NAME_CHARS.replace(base, "-")
            .replace("..", "_")
            .trim('.', ' ', '-')
        val dotIdx = stripped.lastIndexOf('.')
        val rawStem = if (dotIdx > 0) stripped.substring(0, dotIdx) else stripped
        val rawExt = if (dotIdx > 0 && dotIdx < stripped.length - 1) {
            stripped.substring(dotIdx + 1).lowercase(Locale.US)
        } else {
            ""
        }
        val ext = if (rawExt in ALLOWED_EXTENSIONS) rawExt else "txt"
        val cleanStem = rawStem.trim('.', ' ', '-').ifEmpty { "studyontv-export" }
        val maxStemLen = (96 - ext.length - 1).coerceAtLeast(8)
        val stem = if (cleanStem.length > maxStemLen) cleanStem.substring(0, maxStemLen) else cleanStem
        return "$stem.$ext"
    }

    fun resolveMediaStoreMime(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
        "zip" -> "application/zip"
        "json" -> "application/json"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "txt" -> "text/plain"
        // MediaStore 对 text/plain 之外的 Markdown 易自动拼 .txt，使用通用二进制 MIME 保留原 .md 扩展名
        else -> "application/octet-stream"
    }

    fun resolveShareMime(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "zip" -> "application/zip"
        // 微信对 text/plain 常按纯文本而非文件附件处理，.json / .md / .txt 统一用 application/octet-stream 走文件发送
        else -> "application/octet-stream"
    }

    private fun handleSingleShot(context: Context, payload: JSONObject): String {
        val name = sanitizeFileName(payload.optString("filename"))
        val mime = payload.optString("mimeType")
        val share = payload.optBoolean("share", true)
        val b64 = payload.optString("base64")
        val bytes = try {
            Base64.decode(b64, Base64.DEFAULT)
        } catch (_: Exception) {
            return errJson("invalid_base64")
        }
        if (bytes.size.toLong() > MAX_EXPORT_BYTES) return errJson("file_too_large")
        val stagingDir = File(context.cacheDir, STAGING_DIR).apply { mkdirs() }
        val tempFile = File(stagingDir, "single-${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}.part")
        return try {
            tempFile.writeBytes(bytes)
            saveAndShareFile(context, name, mime, tempFile, share).toString()
        } catch (e: Exception) {
            errJson(e.message ?: "export_failed")
        } finally {
            try { tempFile.delete() } catch (_: Throwable) { }
        }
    }

    private fun handleStart(context: Context, payload: JSONObject): String {
        val name = sanitizeFileName(payload.optString("filename"))
        val mime = payload.optString("mimeType")
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val stagingDir = File(context.cacheDir, STAGING_DIR).apply { mkdirs() }
        val tempFile = File(stagingDir, "$id.part")
        synchronized(sessionsLock) {
            pruneStaleSessionsLocked()
            while (sessions.size >= MAX_CONCURRENT_SESSIONS) {
                val oldestKey = sessions.keys.firstOrNull() ?: break
                sessions.remove(oldestKey)?.tempFile?.delete()
            }
            sessions[id] = ExportSession(id, name, mime, tempFile, System.currentTimeMillis())
        }
        return JSONObject()
            .put("ok", true)
            .put("handled", true)
            .put("id", id)
            .toString()
    }

    private fun handleChunk(payload: JSONObject): String {
        val id = payload.optString("id").trim()
        val b64 = payload.optString("base64")
        val session = synchronized(sessionsLock) { sessions[id] } ?: return errJson("session_not_found")
        val bytes = try {
            Base64.decode(b64, Base64.DEFAULT)
        } catch (_: Exception) {
            return errJson("invalid_base64")
        }
        synchronized(sessionsLock) {
            val active = sessions[id] ?: return errJson("session_not_found")
            if (active.writtenBytes + bytes.size > MAX_EXPORT_BYTES) {
                sessions.remove(id)?.tempFile?.delete()
                return errJson("file_too_large")
            }
            FileOutputStream(active.tempFile, true).use { it.write(bytes) }
            active.writtenBytes += bytes.size
        }
        return JSONObject().put("ok", true).put("handled", true).toString()
    }

    private fun handleFinish(context: Context, payload: JSONObject): String {
        val id = payload.optString("id").trim()
        val share = payload.optBoolean("share", true)
        val session = synchronized(sessionsLock) { sessions.remove(id) } ?: return errJson("session_not_found")
        return try {
            if (!session.tempFile.isFile) return errJson("empty_file")
            saveAndShareFile(context, session.fileName, session.mimeType, session.tempFile, share).toString()
        } catch (e: Exception) {
            errJson(e.message ?: "export_failed")
        } finally {
            try { session.tempFile.delete() } catch (_: Throwable) { }
        }
    }

    private fun handleCancel(payload: JSONObject): String {
        val id = payload.optString("id").trim()
        synchronized(sessionsLock) {
            sessions.remove(id)?.tempFile?.delete()
        }
        return JSONObject().put("ok", true).put("handled", true).toString()
    }

    private fun pruneStaleSessionsLocked() {
        val now = System.currentTimeMillis()
        val it = sessions.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (now - entry.value.createdAt > SESSION_TTL_MS) {
                try { entry.value.tempFile.delete() } catch (_: Throwable) { }
                it.remove()
            }
        }
    }

    private fun saveAndShareFile(
        context: Context,
        safeName: String,
        rawMime: String,
        sourceFile: File,
        share: Boolean
    ): JSONObject {
        val mediaUri = saveToDownloadsMediaStore(context, safeName, sourceFile)
        val savedPath = if (mediaUri != null) "Download/StudyOnTV/$safeName" else ""
        val providerUri = writeProviderCacheIfSupported(context, safeName, sourceFile)
        val shareUri = providerUri ?: mediaUri
        if (share && shareUri != null) {
            val launched = launchShareChooser(context, safeName, shareUri)
            if (launched) {
                return JSONObject()
                    .put("ok", true)
                    .put("handled", true)
                    .put("mode", "shared")
                    .put("saved", mediaUri != null)
                    .put("savedPath", savedPath)
                    .put("filename", safeName)
            }
        }
        if (mediaUri != null) {
            return JSONObject()
                .put("ok", true)
                .put("handled", true)
                .put("mode", "saved")
                .put("saved", true)
                .put("savedPath", savedPath)
                .put("filename", safeName)
        }
        return JSONObject()
            .put("ok", false)
            .put("handled", false)
            .put("error", "storage_unavailable")
    }

    private fun saveToDownloadsMediaStore(context: Context, safeName: String, sourceFile: File): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
            put(MediaStore.MediaColumns.MIME_TYPE, resolveMediaStoreMime(safeName))
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/StudyOnTV")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } catch (_: Throwable) {
            null
        } ?: return null
        return try {
            val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("openOutputStream null")
            sourceFile.inputStream().use { input -> out.use { output -> input.copyTo(output) } }
            val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, ready, null, null)
            uri
        } catch (_: Throwable) {
            try { resolver.delete(uri, null, null) } catch (_: Throwable) { }
            null
        }
    }

    private fun writeProviderCacheIfSupported(context: Context, safeName: String, sourceFile: File): Uri? {
        val exportsDir = File(context.cacheDir, EXPORTS_CACHE_DIR).apply { mkdirs() }
        pruneCachedExports(exportsDir)
        val cached = File(exportsDir, safeName)
        return try {
            sourceFile.copyTo(cached, overwrite = true)
            val uri = Uri.parse("content://${context.packageName}.apk/exports/${Uri.encode(safeName)}")
            val supported = try {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
            } catch (_: Throwable) {
                false
            }
            if (supported) uri else {
                try { cached.delete() } catch (_: Throwable) { }
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun pruneCachedExports(dir: File) {
        val now = System.currentTimeMillis()
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        val kept = ArrayList<File>()
        for (f in files) {
            if (now - f.lastModified() > CACHE_TTL_MS) {
                try { f.delete() } catch (_: Throwable) { }
            } else {
                kept.add(f)
            }
        }
        if (kept.size > MAX_CACHED_FILES) {
            kept.sortBy { it.lastModified() }
            for (i in 0 until kept.size - MAX_CACHED_FILES) {
                try { kept[i].delete() } catch (_: Throwable) { }
            }
        }
    }

    private fun launchShareChooser(context: Context, safeName: String, shareUri: Uri): Boolean {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = resolveShareMime(safeName)
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_SUBJECT, safeName)
            putExtra(Intent.EXTRA_TITLE, safeName)
            clipData = ClipData.newUri(context.contentResolver, safeName, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, safeName).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runOnMainSync {
            try {
                context.startActivity(chooser)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun runOnMainSync(block: () -> Boolean): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val ok = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                ok.set(block())
            } finally {
                latch.countDown()
            }
        }
        latch.await(3, TimeUnit.SECONDS)
        return ok.get()
    }

    private fun showToast(context: Context, message: String) {
        Handler(Looper.getMainLooper()).post {
            try { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() } catch (_: Throwable) { }
        }
    }

    private fun errJson(code: String): String =
        JSONObject().put("ok", false).put("handled", false).put("error", code).toString()
}
