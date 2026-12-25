package com.studyontv.tv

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
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 手机 / 平板受控端本机家长管理页的文件导出与快速分享器：
 * 仅在家长验证通过的 `ParentActivity` 桥接中开放，落盘至 `下载/StudyOnTV/` 并拉起系统分享面板，
 * 拉起前放行 `GateService` 系统页白名单避免管控遮挡分享弹窗。
 */
internal object DeviceFileExporter {
    const val ACTION_EXPORT_FILE = "exportFile"
    const val ACTION_EXPORT_START = "exportFileStart"
    const val ACTION_EXPORT_CHUNK = "exportFileChunk"
    const val ACTION_EXPORT_FINISH = "exportFileFinish"
    const val ACTION_EXPORT_CANCEL = "exportFileCancel"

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
        val tempFile: File,
        val createdAt: Long,
        var writtenBytes: Long = 0L
    )

    private val sessionsLock = Any()
    private val sessions = LinkedHashMap<String, ExportSession>()

    fun handleAction(activity: Activity, action: String, payloadJson: String): String {
        val payload = try {
            JSONObject(payloadJson.ifBlank { "{}" })
        } catch (_: Exception) {
            return errJson("invalid_json")
        }
        return when (action) {
            ACTION_EXPORT_FILE -> handleSingleShot(activity, payload)
            ACTION_EXPORT_START -> handleStart(activity, payload)
            ACTION_EXPORT_CHUNK -> handleChunk(payload)
            ACTION_EXPORT_FINISH -> handleFinish(activity, payload)
            ACTION_EXPORT_CANCEL -> handleCancel(payload)
            else -> errJson("unsupported_action")
        }
    }

    internal fun sanitizeFileName(raw: String): String {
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

    private fun resolveMediaStoreMime(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
        "zip" -> "application/zip"
        "json" -> "application/json"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    private fun resolveShareMime(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

    private fun handleSingleShot(activity: Activity, payload: JSONObject): String {
        val name = sanitizeFileName(payload.optString("filename"))
        val share = payload.optBoolean("share", true)
        val bytes = try {
            Base64.decode(payload.optString("base64"), Base64.DEFAULT)
        } catch (_: Exception) {
            return errJson("invalid_base64")
        }
        if (bytes.size.toLong() > MAX_EXPORT_BYTES) return errJson("file_too_large")
        val stagingDir = File(activity.cacheDir, STAGING_DIR).apply { mkdirs() }
        val tempFile = File(stagingDir, "single-${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}.part")
        return try {
            tempFile.writeBytes(bytes)
            saveAndShareFile(activity, name, tempFile, share).toString()
        } catch (e: Exception) {
            errJson(e.message ?: "export_failed")
        } finally {
            try { tempFile.delete() } catch (_: Throwable) { }
        }
    }

    private fun handleStart(context: Context, payload: JSONObject): String {
        val name = sanitizeFileName(payload.optString("filename"))
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val stagingDir = File(context.cacheDir, STAGING_DIR).apply { mkdirs() }
        val tempFile = File(stagingDir, "$id.part")
        synchronized(sessionsLock) {
            pruneStaleSessionsLocked()
            while (sessions.size >= MAX_CONCURRENT_SESSIONS) {
                val oldest = sessions.keys.firstOrNull() ?: break
                sessions.remove(oldest)?.tempFile?.delete()
            }
            sessions[id] = ExportSession(id, name, tempFile, System.currentTimeMillis())
        }
        return JSONObject().put("ok", true).put("handled", true).put("id", id).toString()
    }

    private fun handleChunk(payload: JSONObject): String {
        val id = payload.optString("id").trim()
        val bytes = try {
            Base64.decode(payload.optString("base64"), Base64.DEFAULT)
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

    private fun handleFinish(activity: Activity, payload: JSONObject): String {
        val id = payload.optString("id").trim()
        val share = payload.optBoolean("share", true)
        val session = synchronized(sessionsLock) { sessions.remove(id) } ?: return errJson("session_not_found")
        return try {
            if (!session.tempFile.isFile) return errJson("empty_file")
            saveAndShareFile(activity, session.fileName, session.tempFile, share).toString()
        } catch (e: Exception) {
            errJson(e.message ?: "export_failed")
        } finally {
            try { session.tempFile.delete() } catch (_: Throwable) { }
        }
    }

    private fun handleCancel(payload: JSONObject): String {
        val id = payload.optString("id").trim()
        synchronized(sessionsLock) { sessions.remove(id)?.tempFile?.delete() }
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

    private fun saveAndShareFile(activity: Activity, safeName: String, sourceFile: File, share: Boolean): JSONObject {
        val mediaUri = saveToDownloadsMediaStore(activity, safeName, sourceFile)
        val savedPath = if (mediaUri != null) "Download/StudyOnTV/$safeName" else ""
        val exportsDir = File(activity.cacheDir, ApkProvider.EXPORTS_DIR).apply { mkdirs() }
        pruneCachedExports(exportsDir)
        val cached = File(exportsDir, safeName)
        val providerUri = try {
            sourceFile.copyTo(cached, overwrite = true)
            ApkProvider.exportUriFor(activity, cached)
        } catch (_: Throwable) {
            null
        }
        val shareUri = providerUri ?: mediaUri
        if (share && shareUri != null) {
            AdminAuth.markVerified()
            try { GateService.openingSystemPage(parentAuthorized = true) } catch (_: Exception) { }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = resolveShareMime(safeName)
                putExtra(Intent.EXTRA_STREAM, shareUri)
                putExtra(Intent.EXTRA_SUBJECT, safeName)
                putExtra(Intent.EXTRA_TITLE, safeName)
                clipData = ClipData.newUri(activity.contentResolver, safeName, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, safeName).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val launched = runOnMainSync {
                try {
                    activity.startActivity(chooser)
                    true
                } catch (_: Throwable) {
                    false
                }
            }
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

    private fun errJson(code: String): String =
        JSONObject().put("ok", false).put("handled", false).put("error", code).toString()
}
