package com.studyontv.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.io.File
import java.net.HttpURLConnection
import java.net.URL





object ApkInstaller {

    private fun dir(ctx: Context): File = File(ctx.cacheDir, "updates").apply { mkdirs() }

    fun apkFile(ctx: Context): File = File(dir(ctx), "update.apk")

    
    @Volatile var lastError = ""
        private set

    @Volatile var lastDownloadSha256 = ""
        private set

    /**
     * 最近一次发布到公共「下载」目录的 media URI（#206）。
     *
     * 非空时 [installView] 优先用它，因为它的生命周期属于 MediaProvider，
     * 不随本进程被杀而失效；为空表示当前系统不支持或发布失败，退回私有 provider。
     */
    @Volatile var lastPublicUri: Uri? = null
        private set

    /**
     * 最近一次 [install] 是否真的通过 `PackageInstaller` 会话交付成功。
     *
     * 会话路径有系统结果回调（[UpdateInstallReceiver]），不需要再靠轮询 versionCode 的
     * `armInstallProbe` 兜底；否则安装稍慢时会在 25 秒后误判失败并重复提交会话。
     */
    @Volatile var lastInstallUsedSession = false
        private set

    /**
     * 取一个 PackageInfo 里所有能读到的证书指纹。
     *
     * 部分电视 ROM（实测小米 MiTV / Android 9）对 `getPackageArchiveInfo` 只填 `signingInfo`、
     * 不填 `signatures`，而某些系统版本/签名方案下 `signingCertificateHistory` 也可能为空；
     * 只取其中一个字段会把同签名的安装包误判成「签名不一致」。这里把两侧字段全部合并。
     */
    @Suppress("DEPRECATION")
    private fun signatures(info: android.content.pm.PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val out = LinkedHashSet<String>()
        fun add(sigs: Array<android.content.pm.Signature>?) {
            sigs?.forEach { sig ->
                out += java.security.MessageDigest.getInstance("SHA-256")
                    .digest(sig.toByteArray()).joinToString("") { b -> "%02x".format(b) }
            }
        }
        add(info.signatures)
        if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.let { signing ->
                add(signing.apkContentsSigners)
                if (!signing.hasMultipleSigners()) add(signing.signingCertificateHistory)
            }
        }
        return out
    }

    /** 当部分 Android 9/10 ROM 的 getPackageArchiveInfo 未填充签名时，直接从 APK JAR 条目读取证书兜底 */
    private fun jarSignatures(file: File): Set<String> {
        return try {
            java.util.jar.JarFile(file, true).use { jar ->
                val entry = jar.getJarEntry("AndroidManifest.xml") ?: return emptySet()
                jar.getInputStream(entry).use { stream ->
                    val buf = ByteArray(8192)
                    while (stream.read(buf) > 0) { /* 必须读完流 JarEntry.certificates 才会填充 */ }
                }
                val certs = entry.certificates ?: return emptySet()
                val md = java.security.MessageDigest.getInstance("SHA-256")
                certs.map { c -> md.digest(c.encoded).joinToString("") { b -> "%02x".format(b) } }.toSet()
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    /**
     * 只做「能读到且确实不同」的提前拒绝。
     *
     * 读不到证书时不能挡住更新：真正的签名校验由系统安装器完成，
     * 误报会让所有合法更新都装不上（见 #189）。
     */
    internal fun signatureVerdict(mine: Set<String>, theirs: Set<String>): String? {
        if (mine.isEmpty() || theirs.isEmpty()) return null
        return if (mine.intersect(theirs).isEmpty()) "安装包签名与当前版本不一致，已拒绝" else null
    }

    internal fun validateSignatureSets(mine: Set<String>, theirs: Set<String>): String? =
        signatureVerdict(mine, theirs)

    internal fun checkLocalOnlyBlocked(localOnly: Boolean = LocalOnlyGuard.enabled): String? =
        if (localOnly) "仅本地隐私版（EU Local-Only）已禁用应用内下载与安装" else null

    internal fun validateDownloadedSize(done: Long, contentLength: Long): String? = when {
        done <= 0L -> "下载内容为空，请重试"
        contentLength > 0L && done != contentLength -> "下载不完整（已接收 $done / $contentLength 字节），请重试"
        else -> null
    }

    internal fun packageMismatchError(currentPkg: String, archivePkg: String): String? {
        if (archivePkg == currentPkg) return null
        if (currentPkg.endsWith(".debug") && archivePkg == currentPkg.removeSuffix(".debug")) {
            return "当前为开发调试版（$currentPkg），无法直接用正式版（$archivePkg）在线覆盖升级，请直接安装正式版 APK"
        }
        return "安装包与本应用不符（当前 $currentPkg，安装包 $archivePkg）"
    }

    /** 包名一致、版本更高、签名与当前安装的版本一致（无副作用，返回错误文案，null 表示通过） */
    @Suppress("DEPRECATION")
    private fun validateArchive(ctx: Context, file: File): String? {
        val flags = if (Build.VERSION.SDK_INT >= 28) {
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES or android.content.pm.PackageManager.GET_SIGNATURES
        } else {
            android.content.pm.PackageManager.GET_SIGNATURES
        }
        val archive = ctx.packageManager.getPackageArchiveInfo(file.absolutePath, flags) ?: return "安装包损坏或不完整"
        archive.applicationInfo?.let { it.sourceDir = file.absolutePath; it.publicSourceDir = file.absolutePath }
        val current = ctx.packageManager.getPackageInfo(ctx.packageName, flags)
        packageMismatchError(ctx.packageName, archive.packageName.orEmpty())?.let { return it }
        if (archive.versionCode <= current.versionCode) return "安装包版本不比当前新"
        val mine = signatures(current)
        val theirs = signatures(archive).ifEmpty { jarSignatures(file) }
        if (mine.isEmpty() || theirs.isEmpty()) {
            Diag.warn("Update", "signature info unavailable (installed=${mine.size}, archive=${theirs.size}, sdk=${Build.VERSION.SDK_INT}); deferring to system installer")
        }
        return signatureVerdict(mine, theirs)
    }

    fun alreadyDownloaded(ctx: Context, sizeHint: Long): Boolean {
        val f = apkFile(ctx)
        return f.exists() && (sizeHint <= 0 || f.length() == sizeHint) && validateArchive(ctx, f) == null
    }

    /**
     * 校验缓存 APK 文件是否与目标版本 SHA-256 摘要一致。
     * expectedSha256 为空时不强制比对；非空时忽略大小写比对，不匹配或不可读时按需清理过期缓存。
     */
    fun isCachedApkMatching(file: File, expectedSha256: String, deleteOnMismatch: Boolean = true): Boolean {
        if (!file.exists() || !file.isFile) return false
        val expected = expectedSha256.trim()
        if (expected.isEmpty()) return true
        val actual = try {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            ""
        }
        val matched = actual.isNotEmpty() && actual.equals(expected, ignoreCase = true)
        if (!matched && deleteOnMismatch) {
            try { file.delete() } catch (_: Exception) { }
        }
        return matched
    }

    /** 依次尝试直连和各个加速镜像，任一线路成功即返回；若蒲公英签名链接过期返回 HTML，自动刷新一次下载地址重试 */
    fun download(ctx: Context, url: String, sha256: String, onSource: (String) -> Unit, onProgress: (Int) -> Unit): File? {
        checkLocalOnlyBlocked()?.let { lastError = it; return null }
        lastError = ""
        for ((name, candidate) in Updater.downloadCandidates(ctx, url)) {
            onSource(name)
            val file = downloadFrom(ctx, candidate, sha256, onProgress)
            if (file != null) { Prefs.setUpdateLastSource(ctx, name); return file }
            if (lastError.contains("签名") || lastError.contains("校验")) android.util.Log.w("StudyOnTV", "Rejected update from $name: $lastError")
        }
        // #183：蒲公英 downloadURL 带有时效签名（?sig=...），缓存过期后会返回 HTML 网页；自动重新检查一次拿到新直链再试
        if (url.contains("pgyer.com/", ignoreCase = true) && !lastError.contains("签名与当前版本不一致")) {
            val refreshed = try { Updater.checkNow(ctx).first } catch (_: Exception) { null }
            val freshUrl = refreshed?.url.orEmpty()
            if (freshUrl.isNotEmpty() && freshUrl != url) {
                Diag.info("Update", "Pgyer download url refreshed after failure ($lastError), retrying")
                lastError = ""
                onSource("蒲公英（已刷新）")
                val retryFile = downloadFrom(ctx, freshUrl, refreshed?.sha256.orEmpty().ifEmpty { sha256 }, onProgress)
                if (retryFile != null) { Prefs.setUpdateLastSource(ctx, "蒲公英"); return retryFile }
            }
        }
        return null
    }

    private fun downloadFrom(ctx: Context, url: String, sha256: String, onProgress: (Int) -> Unit): File? {
        val target = apkFile(ctx)
        val partial = File(dir(ctx), "update.pending.${java.util.UUID.randomUUID()}.apk")
        var conn: HttpURLConnection? = null
        try {
            var currentUrl = URL(url)
            val cookies = LinkedHashMap<String, String>()
            var redirectCode = 0
            var redirectCount = 0
            while (true) {
                conn?.disconnect()
                conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 60000   // 蒲公英 APK 文件大，慢网需要更长时间
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", Pgyer.USER_AGENT)
                    setRequestProperty("Accept", "*/*")
                    if (cookies.isNotEmpty() && currentUrl.host.endsWith("pgyer.com", ignoreCase = true)) {
                        setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
                    }
                }
                redirectCode = conn!!.responseCode
                // 记录同域跳转的 Cookie（如蒲公英 WAF / 会话 Cookie）
                conn!!.headerFields["Set-Cookie"]?.forEach { raw ->
                    val pair = raw.substringBefore(';').trim()
                    val eq = pair.indexOf('=')
                    if (eq > 0) cookies[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
                }
                if (redirectCode in listOf(301, 302, 303, 307, 308) && redirectCount++ < 6) {
                    val loc = conn!!.getHeaderField("Location") ?: break
                    val nextUrl = URL(currentUrl, loc)
                    if (nextUrl.protocol !in listOf("http", "https")) {
                        lastError = "不支持的重定向协议：${nextUrl.protocol}"
                        return null
                    }
                    currentUrl = nextUrl
                    continue
                }
                break
            }
            if (redirectCode !in 200..299) { lastError = "下载失败（HTTP $redirectCode）"; return null }
            val contentType = conn!!.contentType.orEmpty().lowercase(java.util.Locale.US)
            if (contentType.startsWith("text/html") || contentType.startsWith("application/json")) {
                lastError = "下载链接已过期或返回了网页（$contentType），请重试"
                Diag.warn("Update", "download rejected non-apk content-type=$contentType url=${currentUrl.host}")
                return null
            }
            val total = conn!!.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            var done = 0L
            conn!!.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    var shown = -1
                    var checkedMagic = false
                    while (input.read(buf).also { read = it } > 0) {
                        if (!checkedMagic) {
                            checkedMagic = true
                            // APK 必然以 ZIP 魔数 PK (0x50 0x4B) 开头，若返回 HTML 立即中止
                            if (read < 2 || buf[0] != 0x50.toByte() || buf[1] != 0x4B.toByte()) {
                                lastError = "下载内容不是有效的 APK 安装包（可能链接已过期）"
                                Diag.warn("Update", "download rejected non-zip magic from ${currentUrl.host}")
                                return null
                            }
                        }
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        done += read
                        val percent = if (total > 0) ((done * 100) / total).toInt() else -1
                        if (percent != shown) { shown = percent; onProgress(percent) }
                    }
                    output.flush()
                }
            }
            validateDownloadedSize(done, total)?.let { lastError = it; return null }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (sha256.isNotEmpty() && !actual.equals(sha256, true)) { lastError = "安装包校验失败（SHA-256 不一致）"; return null }
            validateArchive(ctx, partial)?.let { lastError = it; return null }
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) { lastError = "无法保存安装包"; return null }
            lastDownloadSha256 = actual
            onProgress(100)
            return target
        } catch (e: Exception) {
            lastError = "下载中断：" + (e.message ?: e.javaClass.simpleName).take(80)
            return null
        } finally {
            partial.delete()
            conn?.disconnect()
        }
    }

    fun install(ctx: Context, file: File): Boolean {
        checkLocalOnlyBlocked()?.let { lastError = it; return false }
        lastError = ""
        lastInstallUsedSession = false
        Prefs.setUpdateInstallError(ctx, "")
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            lastError = "安装包不存在或已损坏，请重新下载"
            return false
        }
        if (!canInstall(ctx)) {
            // Android 8 起「安装未知应用」是按应用授权的，没开的话调起安装器只会失败，先把话说清楚
            lastError = "系统还没允许「题了个题」安装应用"
            Diag.warn("Install", "canRequestPackageInstalls=false, install not started")
            return false
        }
        GateService.allowInstallPage()
        // #206：交付前先把包发布到公共「下载」目录，拿到不依赖本进程存活的 URI。
        // 小米电视会在 startActivity 之后几十毫秒内停掉本应用，挂在 UID 上的临时 URI 授权
        // 会被 system_server 同步撤销，安装器读不到文件就崩溃 —— 用户看到「检测安装包失败」。
        // 这一步失败不算错，后面仍可退回私有 provider，只是失去这层保护。
        lastPublicUri = if (ApkExporter.supportsPublicDownloads()) {
            ApkExporter.publishToDownloads(ctx, file, archiveVersionName(ctx, file))
        } else null
        // Android 9 及以下没有公共「下载」目录（写那里要 WRITE_EXTERNAL_STORAGE），只能退回私有
        // provider；而 provider 的临时 URI 授权挂在授权方 UID 上，小米电视会在 startActivity 后
        // 立刻清掉本应用，system_server 随即撤销授权，安装器读包时抛 SecurityException（#220）。
        // PackageInstaller 会话会把 APK 复制进系统自己的暂存目录：确认页和安装过程读的都是系统
        // 暂存文件，不再依赖本进程的 URI 授权，进程被杀也不会让安装失败；也不需要存储权限。
        if (usesSessionInstall()) {
            if (installSession(ctx, file)) { lastInstallUsedSession = true; return true }
            return installView(ctx, file)
        }
        if (confirmInstallActivityAvailable(ctx) && installSession(ctx, file)) {
            lastInstallUsedSession = true
            return true
        }
        return installView(ctx, file)
    }

    /**
     * Android 9 及以下是否优先走 PackageInstaller 会话。
     *
     * 这些系统没有 `MediaStore.Downloads`（要 WRITE_EXTERNAL_STORAGE），私有 provider 的 URI
     * 授权又会被系统清理进程时撤销。会话安装把包写进系统暂存目录，确认页/安装都不再依赖本进程
     * 存活，也不需要额外权限。部分 ROM 仍会返回 `STATUS_PENDING_USER_ACTION` 要求用户确认，
     * 由 [UpdateInstallReceiver] 拉起系统确认页即可。
     */
    internal fun usesSessionInstall(sdk: Int = Build.VERSION.SDK_INT): Boolean =
        !ApkExporter.supportsPublicDownloads(sdk)

    /**
     * 本次安装提交的系统会话是否仍在系统里等待确认。
     *
     * 小米等 ROM 在会话 commit、确认页出现后会立刻杀掉本进程；进程重启时确认页通常还开着。
     * 不能简单判断「本应用还有没有 active 会话」：早期失败/取消的会话可能长期残留，
     * 会把新一次安装失败也误判成「仍在等待用户确认」。这里只认 commit 前落盘的那个 sessionId。
     */
    fun hasPendingInstallSession(ctx: Context): Boolean {
        val expected = Prefs.installSessionId(ctx)
        if (expected <= 0) return false
        return try {
            val sessions = ctx.packageManager.packageInstaller.mySessions
            Diag.info(
                "Install",
                "pending session check id=$expected sessions=" +
                    sessions.joinToString(",") { "${it.sessionId}:${it.isActive}" }
            )
            // 注意：API 28 上 commit/seal 之后 SessionInfo.isActive 会变成 false，
            // 但会话仍留在 mySessions 里等待用户确认。这里只按 sessionId 判断，
            // 会话完成或失败后会被系统从 mySessions 移除。
            sessions.any { it.sessionId == expected }
        } catch (e: Exception) {
            Diag.warn("Install", "mySessions failed: ${e.javaClass.simpleName} ${e.message}")
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun archiveVersionName(ctx: Context, file: File): String =
        try {
            ctx.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.versionName.orEmpty()
                .ifEmpty { Updater.currentVersion(ctx) }
        } catch (_: Exception) {
            ""
        }

    /**
     * 会话 commit 会让系统 force-stop 当前应用；ROM 缺少 CONFIRM_INSTALL 确认页时，
     * 事后再退回 ACTION_VIEW，provider 的临时授权已经随 force-stop 清空（#201）。
     * 因此 commit 前先确认系统能展示确认页；探测异常时直接走 ACTION_VIEW，至少不会先提交会话。
     */
    internal fun confirmProbeResult(resolve: () -> Boolean): Boolean = try {
        resolve()
    } catch (_: Exception) {
        false
    }

    private fun confirmInstallActivityAvailable(ctx: Context): Boolean = confirmProbeResult {
        ctx.packageManager.resolveActivity(Intent(ACTION_CONFIRM_INSTALL), android.content.pm.PackageManager.MATCH_SYSTEM_ONLY) != null
    }

    /** Android 8+ 需要「允许安装未知应用」；Device Owner 或更老的版本直接放行 */
    fun canInstall(ctx: Context): Boolean = try {
        UninstallGuard.owner(ctx) || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls()
    } catch (_: Exception) { true }

    /** 「允许安装未知应用」的系统设置页；各家电视入口不同，失败就退到本应用详情页 */
    fun permissionIntent(ctx: Context): Intent {
        val direct = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData(Uri.parse("package:" + ctx.packageName))
        if (ctx.packageManager.resolveActivity(direct, 0) != null) return direct
        return Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:" + ctx.packageName))
    }

    /**
     * 优先走 PackageInstaller 会话：安装结果会回调到 [UpdateInstallReceiver]，失败原因能落到日志和面板里。
     * 少数定制电视的 PackageInstaller 有问题（创建会话抛异常），这时退回 ACTION_VIEW 交给系统安装器。
     */
    private fun installSession(ctx: Context, file: File): Boolean {
        var sessionId = -1
        val installer = ctx.packageManager.packageInstaller
        try {
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            params.setSize(file.length())
            if (Build.VERSION.SDK_INT >= 31) {
                params.setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            sessionId = installer.createSession(params)
            // 在 commit 之前同步落盘：ROM 可能在 session.commit() 后立刻杀进程，重启时靠这个 ID
            // 识别「系统里仍在等待确认的是本次安装」，而不是历史遗留会话。
            Prefs.setInstallSessionId(ctx, sessionId)
            installer.openSession(sessionId).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("base.apk", 0, file.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        session.fsync(output)
                    }
                }
                val intent = Intent(ctx, UpdateInstallReceiver::class.java)
                    .setAction(ACTION_INSTALL_RESULT)
                val flags = if (Build.VERSION.SDK_INT >= 31)
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
                else android.app.PendingIntent.FLAG_UPDATE_CURRENT
                val pending = android.app.PendingIntent.getBroadcast(ctx, sessionId, intent, flags)
                session.commit(pending.intentSender)
            }
            Diag.info("Install", "install session committed size=${file.length()} api=${Build.VERSION.SDK_INT}")
            return true
        } catch (e: Exception) {
            if (sessionId >= 0) try { installer.abandonSession(sessionId) } catch (_: Exception) { }
            Prefs.setInstallSessionId(ctx, -1)
            Diag.warn("Install", "session install failed, falling back to ACTION_VIEW: ${e.javaClass.simpleName} ${e.message}")
            lastError = "安装会话失败：" + (e.message ?: e.javaClass.simpleName).take(80)
            return false
        }
    }

    /** 会话走不通时（例如电视限制了后台拉起确认页）退回系统安装器 */
    fun fallbackToView(ctx: Context, targetFile: File? = null): Boolean {
        checkLocalOnlyBlocked()?.let { lastError = it; return false }
        val file = targetFile?.takeIf { it.exists() && it.isFile && it.length() > 0L } ?: apkFile(ctx)
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            lastError = "安装包已丢失，请重新下载"
            return false
        }
        GateService.allowInstallPage()
        if (lastPublicUri == null && ApkExporter.supportsPublicDownloads()) {
            lastPublicUri = ApkExporter.publishToDownloads(ctx, file, archiveVersionName(ctx, file))
        }
        val ok = installView(ctx, file)
        if (ok) lastInstallUsedSession = false
        return ok
    }

    /** Android 5/6 (SDK < 24) 走 file:// 时，私有 cacheDir 权限 0700 会导致系统安装器无权读取（#227）；优先复制到免权限 externalCacheDir */
    private fun legacyReadableFile(ctx: Context, file: File): File {
        val extDir = try { ctx.externalCacheDir } catch (_: Exception) { null }
        if (extDir != null && (extDir.exists() || extDir.mkdirs())) {
            val shared = File(extDir, "studyontv-update.apk")
            val copied = runCatching {
                file.inputStream().use { input ->
                    shared.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                }
                shared.setReadable(true, false)
                shared.length() == file.length()
            }.getOrDefault(false)
            if (copied) return shared
        }
        runCatching {
            ctx.cacheDir.setExecutable(true, false)
            file.parentFile?.setExecutable(true, false)
            file.setReadable(true, false)
        }
        return file
    }

    /** 老路径：把安装包交给系统安装器。没有安装结果的回调，只能保证「已调起」 */
    private fun installView(ctx: Context, file: File): Boolean {
        return try {
            val public = lastPublicUri
            val uri: Uri = public ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                ApkProvider.uriFor(ctx, file)
            } else {
                Uri.fromFile(legacyReadableFile(ctx, file))
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            // 从 UpdateActivity 发起时不要 NEW_TASK：安装器留在本应用的任务栈里，本进程不会因为
            // 完全退到后台被小米等电视系统立刻清掉，provider 的临时 URI 授权才能活到安装器读完包。
            // 从服务/广播（applicationContext）发起时仍需要 NEW_TASK。
            if (ctx !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            lastError = ""
            Diag.info("Install", "ACTION_VIEW installer started, uri=${if (public != null) "public-downloads" else "private-provider"}")
            true
        } catch (e: Exception) {
            lastError = "这台电视没有可用的安装器，请用「手动下载」到电视上安装"
            Diag.error("Install", "no installer activity", e)
            false
        }
    }

    const val ACTION_INSTALL_RESULT = "com.studyontv.tv.INSTALL_RESULT"

    // PackageInstaller.ACTION_CONFIRM_INSTALL 是系统隐藏 API，这里按 Android 源码中的固定 action 字符串探测
    private const val ACTION_CONFIRM_INSTALL = "android.content.pm.action.CONFIRM_INSTALL"
}
