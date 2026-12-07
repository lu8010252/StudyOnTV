package com.studyontv.tv

import android.annotation.TargetApi
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * 把安装包发布到系统「下载」目录，得到一个不依赖本进程存活的 content:// URI（#206）。
 *
 * `ACTION_VIEW` 交给系统安装器时，`content://<包名>.apk/...` 依赖
 * `FLAG_GRANT_READ_URI_PERMISSION` 的临时授权，而这份授权挂在授权方（本应用）的 UID 上。
 * 实测小米电视 MiTV-MFTR0 / Android 14 会在 `startActivity` 之后几十毫秒内强制停止本应用，
 * system_server 随即撤销该 UID 的全部临时授权，安装器读 URI 时抛 SecurityException 直接崩溃，
 * 用户看到的就是「检测安装包失败」。
 *
 * 写入 `MediaStore.Downloads` 之后，URI 属于 MediaProvider：系统安装器天生可读，
 * 本进程被杀也不影响，这条失败链路从根上断掉。同时文件落在公共「下载」目录，
 * 万一某个 ROM 连这个 URI 都不认，用户还能用文件管理手动安装。
 */
object ApkExporter {

    const val MIME_APK = "application/vnd.android.package-archive"

    /**
     * Android 10 起写 MediaStore.Downloads 免存储权限；更老的系统返回 false，
     * 调用方改用 PackageInstaller 会话（见 [ApkInstaller.usesSessionInstall]）。
     */
    internal fun supportsPublicDownloads(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= Build.VERSION_CODES.Q

    /**
     * 「下载」目录里的文件名，带版本号，方便用户在文件管理里认出是哪一版。
     * 版本号里的非法字符统一换成 `-`，避免 MediaStore 拒绝或生成奇怪的名字。
     */
    internal fun downloadDisplayName(versionName: String): String {
        val clean = versionName.trim().ifEmpty { "unknown" }.replace(Regex("[^0-9A-Za-z._-]"), "-")
        return "StudyOnTV-$clean.apk"
    }

    /**
     * 复制到公共「下载」目录并返回 media URI；任何一步失败都返回 null，
     * 调用方据此退回 `content://<包名>.apk/...` 的老路径。
     */
    fun publishToDownloads(ctx: Context, file: File, versionName: String): Uri? {
        if (!supportsPublicDownloads()) return null
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        return try {
            insert(ctx, file, downloadDisplayName(versionName))
        } catch (e: Exception) {
            Diag.warn("Install", "publish to Downloads failed: ${e.javaClass.simpleName} ${e.message}")
            null
        }
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private fun insert(ctx: Context, file: File, displayName: String): Uri? {
        val resolver = ctx.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        // 同名旧条目先清掉，否则每次更新都会在「下载」里堆一份。
        // 非本应用插入的条目删不掉会抛异常，忽略即可 —— MediaStore 会给新条目自动改名。
        runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=?",
                arrayOf(displayName),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    runCatching {
                        resolver.delete(android.content.ContentUris.withAppendedId(collection, id), null, null)
                    }
                }
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_APK)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            // IS_PENDING=1 期间其他应用看不到这个条目，写完再置 0，避免安装器读到半个文件
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: return null
        val written = runCatching {
            resolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output, 64 * 1024) }
            } ?: error("openOutputStream returned null")
        }.isSuccess
        if (!written) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        val publish = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        runCatching { resolver.update(uri, publish, null, null) }
        Diag.info("Install", "apk published to Downloads: $displayName")
        return uri
    }
}
