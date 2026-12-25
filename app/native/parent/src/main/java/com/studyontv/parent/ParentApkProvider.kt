package com.studyontv.parent

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

/**
 * 家长端零三方依赖文件提供器：
 * - 单段 `/<name>.apk`：只读暴露 `cacheDir/parent-updates/` 下的校验后 APK；
 * - 双段 `/exports/<safeName>`：只读暴露 `cacheDir/exports/` 下的日志包、备份、题库、错题与截屏，供系统分享到微信等应用。
 */
class ParentApkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    internal fun resolveApkFile(ctx: Context, uri: Uri): File? {
        val segs = uri.pathSegments ?: return null
        if (segs.size != 1) return null
        val name = segs[0]
        if (!isSafeApkFileName(name)) return null
        val dir = File(ctx.cacheDir, CACHE_DIR)
        return containFile(dir, name)
    }

    internal fun resolveExportFile(ctx: Context, uri: Uri): File? {
        val segs = uri.pathSegments ?: return null
        if (segs.size != 2 || segs[0] != EXPORTS_SEGMENT) return null
        val name = segs[1]
        if (!isSafeExportFileName(name)) return null
        val dir = File(ctx.cacheDir, EXPORTS_DIR)
        return containFile(dir, name)
    }

    private fun resolveTarget(ctx: Context, uri: Uri): File? =
        resolveExportFile(ctx, uri) ?: resolveApkFile(ctx, uri)

    private fun containFile(dir: File, name: String): File? = try {
        val base = dir.canonicalFile
        val target = File(base, name).canonicalFile
        if (target.parentFile == base) target else null
    } catch (_: Exception) {
        null
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("missing context")
        val file = resolveTarget(ctx, uri) ?: throw FileNotFoundException("invalid uri")
        if (!file.isFile) throw FileNotFoundException(file.name)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String {
        val segs = uri.pathSegments ?: return MIME_APK
        if (segs.size == 2 && segs[0] == EXPORTS_SEGMENT) {
            return exportMimeType(segs[1])
        }
        return MIME_APK
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val file = resolveTarget(ctx, uri) ?: return null
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        val row = Array<Any?>(cols.size) { i ->
            when (cols[i]) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> if (file.isFile) file.length() else 0L
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val CACHE_DIR = "parent-updates"
        const val EXPORTS_DIR = "exports"
        const val EXPORTS_SEGMENT = "exports"
        const val MIME_APK = "application/vnd.android.package-archive"
        private val SAFE_NAME_RE = Regex("^[A-Za-z0-9._-]+\\.apk$")
        private val EXPORT_EXTS = setOf("zip", "json", "md", "txt", "jpg", "jpeg", "png")

        internal fun isSafeApkFileName(name: String): Boolean =
            name.isNotEmpty() &&
                name.length <= 96 &&
                !name.contains("..") &&
                !name.contains('/') &&
                !name.contains('\\') &&
                SAFE_NAME_RE.matches(name)

        internal fun isSafeExportFileName(name: String): Boolean {
            if (name.isEmpty() || name.length > 120) return false
            if (name.startsWith('.') || name.contains("..") || name.contains('/') || name.contains('\\')) return false
            if (name.any { it.code < 0x20 || it.code == 0x7F }) return false
            val dotIdx = name.lastIndexOf('.')
            if (dotIdx <= 0 || dotIdx >= name.length - 1) return false
            val ext = name.substring(dotIdx + 1).lowercase(Locale.US)
            return ext in EXPORT_EXTS
        }

        internal fun exportMimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
            "zip" -> "application/zip"
            "json" -> "application/json"
            "md" -> "text/markdown"
            "txt" -> "text/plain"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }

        fun uriFor(context: Context, file: File): Uri =
            Uri.parse("content://${context.packageName}.apk/${file.name}")

        fun exportUriFor(context: Context, file: File): Uri =
            Uri.parse("content://${context.packageName}.apk/$EXPORTS_SEGMENT/${Uri.encode(file.name)}")
    }
}
