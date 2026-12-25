package com.studyontv.tv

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

class ApkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    internal enum class Kind { APK, CAMERA, EXPORT }

    internal fun resolveTarget(ctx: Context, uri: Uri): Pair<File, Kind>? {
        val segs = uri.pathSegments ?: return null
        if (segs.size == 2 && segs[0] == "camera" && CAMERA_NAME_RE.matches(segs[1])) {
            val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
            return containFile(dir, segs[1])?.let { it to Kind.CAMERA }
        }
        if (segs.size == 2 && segs[0] == EXPORTS_SEGMENT && isSafeExportFileName(segs[1])) {
            val dir = File(ctx.cacheDir, EXPORTS_DIR)
            return containFile(dir, segs[1])?.let { it to Kind.EXPORT }
        }
        val name = uri.lastPathSegment ?: return null
        if (segs.size != 1 || name.contains("..") || name.contains('/') || name.contains('\\')) return null
        val dir = File(ctx.cacheDir, "updates")
        return containFile(dir, name)?.let { it to Kind.APK }
    }

    private fun containFile(dir: File, name: String): File? = try {
        val base = dir.canonicalFile
        val target = File(base, name).canonicalFile
        if (target.parentFile == base) target else null
    } catch (_: Exception) {
        null
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("missing context")
        val (file, kind) = resolveTarget(ctx, uri) ?: throw FileNotFoundException("invalid uri")
        if (kind == Kind.CAMERA) {
            val flags = if (mode.contains("w")) {
                ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE
            } else {
                if (!file.exists()) throw FileNotFoundException(file.absolutePath)
                ParcelFileDescriptor.MODE_READ_ONLY
            }
            return ParcelFileDescriptor.open(file, flags)
        }
        if (!file.isFile) throw FileNotFoundException(file.absolutePath)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String {
        val segs = uri.pathSegments ?: return "application/vnd.android.package-archive"
        return when {
            segs.size == 2 && segs[0] == "camera" -> "image/jpeg"
            segs.size == 2 && segs[0] == EXPORTS_SEGMENT -> exportMimeType(segs[1])
            else -> "application/vnd.android.package-archive"
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val (file, kind) = resolveTarget(ctx, uri) ?: return null
        if (kind == Kind.APK) return null
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        val row = Array<Any?>(cols.size) { i ->
            when (cols[i]) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> if (file.exists()) file.length() else 0L
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    companion object {
        const val EXPORTS_DIR = "exports"
        const val EXPORTS_SEGMENT = "exports"
        private val CAMERA_NAME_RE = Regex("^capture_[0-9]+\\.jpg$")
        private val EXPORT_EXTS = setOf("zip", "json", "md", "txt", "jpg", "jpeg", "png")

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
            Uri.parse("content://" + context.packageName + ".apk/" + file.name)

        fun cameraUriFor(context: Context, file: File): Uri =
            Uri.parse("content://" + context.packageName + ".apk/camera/" + file.name)

        fun exportUriFor(context: Context, file: File): Uri =
            Uri.parse("content://" + context.packageName + ".apk/$EXPORTS_SEGMENT/${Uri.encode(file.name)}")
    }
}
