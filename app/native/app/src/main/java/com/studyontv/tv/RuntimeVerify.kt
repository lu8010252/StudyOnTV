package com.studyontv.tv

import dalvik.system.DexClassLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.jar.JarEntry
import java.util.jar.JarFile

/**
 * 热更内核 APK 的签名校验、兼容区间解析、双源合并与子优先 ClassLoader。
 *
 * 严格使用 JDK 标准库 `JarFile` 逐条目完整验签，避免老旧电视 ROM 的 `getPackageArchiveInfo`
 * 返回空证书集合而绕过校验（#190）。
 */
internal object RuntimeVerify {
    /** 正式发布签名证书 SHA-256 指纹（与主包 APK 同证书）。 */
    const val RELEASE_CERT_SHA256 = "5c800ca4b199287b0deef76dde26544fa416254fe62007567e516eb1fe7ae724"
    const val MANIFEST_ENTRY = "assets/runtime-manifest.json"
    private val HOST_API_RE = Regex("""\[hostApi\s*=\s*(\d+)(?:\s*-\s*(\d+))?]""", RegexOption.IGNORE_CASE)
    private val RUNTIME_CODE_RE = Regex("""\[runtimeCode\s*=\s*(\d+)]""", RegexOption.IGNORE_CASE)

    data class VerifiedRuntime(
        val runtimeVersion: String,
        val runtimeCode: Int,
        val minHostApi: Int,
        val maxHostApi: Int,
        val dexSha256: String,
        val assetsSha256: String
    )

    data class RuntimeRelease(
        val version: String,
        val code: Int,
        val minHostApi: Int,
        val maxHostApi: Int,
        val notes: String,
        val downloadUrls: List<Pair<String, String>>,
        val sha256: String = "",
        val pgyerAppKey: String = "",
        val source: String = ""
    )

    fun parseHostApiRange(notes: String): Pair<Int, Int>? {
        val m = HOST_API_RE.find(notes) ?: return null
        val min = m.groupValues[1].toIntOrNull() ?: return null
        val max = m.groupValues[2].toIntOrNull() ?: min
        return if (min > 0 && max >= min) min to max else null
    }

    fun parseRuntimeCodeTag(notes: String): Int? =
        RUNTIME_CODE_RE.find(notes)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }

    fun stripMachineTags(notes: String): String = notes
        .replace(HOST_API_RE, "")
        .replace(RUNTIME_CODE_RE, "")
        .lineSequence()
        .map { it.trimEnd() }
        .filter { it.isNotBlank() }
        .joinToString("\n")
        .trim()

    fun isHostApiCompatible(hostApi: Int, minHostApi: Int, maxHostApi: Int): Boolean =
        minHostApi > 0 && maxHostApi >= minHostApi && hostApi in minHostApi..maxHostApi

    /** 解析仓库 `runtime.json` 清单。 */
    fun parseRuntimeManifestJson(jsonText: String, source: String = "GitHub"): RuntimeRelease? {
        val obj = JSONObject(jsonText)
        val version = obj.optString("runtimeVersion").trim().removePrefix("v").removePrefix("V")
        val code = obj.optInt("runtimeCode", 0)
        val minApi = obj.optInt("minHostApi", 1)
        val maxApi = obj.optInt("maxHostApi", minApi)
        val apk = obj.optJSONObject("apk") ?: return null
        val url = apk.optString("url").trim()
        if (version.isEmpty() || code <= 0 || !url.startsWith("https://")) return null
        return RuntimeRelease(
            version = version,
            code = code,
            minHostApi = minApi,
            maxHostApi = maxApi,
            notes = obj.optString("notes").trim(),
            downloadUrls = listOf(source to url),
            sha256 = apk.optString("sha256").trim().lowercase(Locale.US),
            pgyerAppKey = apk.optString("pgyerAppKey").trim(),
            source = source
        )
    }

    /** 解析 GitHub Releases 列表接口，挑选最新兼容的 `runtime-v*` 运行时发布包（兼容旧 `hot-v*`）。 */
    fun parseGitHubRuntimeReleasesJson(
        jsonText: String,
        hostApi: Int,
        source: String = "GitHub Release"
    ): RuntimeRelease? {
        val arr = JSONArray(jsonText)
        var best: RuntimeRelease? = null
        for (i in 0 until arr.length()) {
            val rel = arr.optJSONObject(i) ?: continue
            if (rel.optBoolean("draft", false)) continue
            val tag = rel.optString("tag_name").trim()
            val version = when {
                tag.startsWith("runtime-v", ignoreCase = true) -> tag.substring(9).trim()
                tag.startsWith("hot-v", ignoreCase = true) -> tag.substring(5).trim()
                else -> continue
            }
            if (version.isEmpty()) continue
            val assets = rel.optJSONArray("assets") ?: continue
            var apkUrl = ""
            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                val name = asset.optString("name").trim()
                if (name.startsWith("StudyOnTV-Runtime-", ignoreCase = true) && name.endsWith(".apk", ignoreCase = true)) {
                    val dl = asset.optString("browser_download_url").trim()
                    if (dl.startsWith("https://")) { apkUrl = dl; break }
                }
            }
            if (apkUrl.isEmpty()) continue
            val body = rel.optString("body").trim()
            val (minApi, maxApi) = parseHostApiRange(body) ?: (1 to 1)
            if (!isHostApiCompatible(hostApi, minApi, maxApi)) continue
            val code = parseRuntimeCodeTag(body) ?: continue
            val candidate = RuntimeRelease(
                version = version,
                code = code,
                minHostApi = minApi,
                maxHostApi = maxApi,
                notes = stripMachineTags(body.substringBefore("\n---")),
                downloadUrls = listOf(source to apkUrl),
                source = source
            )
            if (best == null || candidate.code > best.code) best = candidate
        }
        return best
    }

    /**
     * 合并蒲公英与 GitHub 双源查询结果：
     * - 两侧都会尝试，只保留 `hostApi` 兼容且比当前内核更新的版本；
     * - 若版本相同，合并蒲公英、备用域名、用户镜像与 GitHub 下载链接，确保国内外网络均可拉取。
     */
    fun mergeDualSourceReleases(
        pgyer: RuntimeRelease?,
        github: RuntimeRelease?,
        hostApi: Int,
        currentCode: Int,
        mirrors: List<String> = emptyList()
    ): RuntimeRelease? {
        val validPgyer = pgyer?.takeIf { it.code > currentCode && isHostApiCompatible(hostApi, it.minHostApi, it.maxHostApi) }
        val validGithub = github?.takeIf { it.code > currentCode && isHostApiCompatible(hostApi, it.minHostApi, it.maxHostApi) }
        val winner = when {
            validPgyer != null && validGithub != null -> if (validPgyer.code >= validGithub.code) validPgyer else validGithub
            validPgyer != null -> validPgyer
            validGithub != null -> validGithub
            else -> return null
        }
        val urls = ArrayList<Pair<String, String>>()
        val seen = LinkedHashSet<String>()
        fun addUrl(label: String, raw: String) {
            val clean = raw.trim()
            if (clean.startsWith("https://") && seen.add(clean)) urls.add(label to clean)
        }
        if (validPgyer != null && validPgyer.code == winner.code) {
            validPgyer.downloadUrls.forEach { (label, u) ->
                addUrl(label, u)
                Pgyer.alternateHostUrl(u)?.let { alt ->
                    addUrl(if (alt.contains(Pgyer.FALLBACK_HOST)) "蒲公英备用" else "蒲公英", alt)
                }
            }
        }
        if (validGithub != null && validGithub.code == winner.code) {
            validGithub.downloadUrls.forEach { (label, u) ->
                if (u.startsWith("https://github.com/")) {
                    mirrors.forEach { m ->
                        val mirrored = Updater.applyMirror(m, u)
                        if (mirrored.isNotEmpty()) addUrl("镜像", mirrored)
                    }
                }
                addUrl(label, u)
            }
        }
        val sha = validGithub?.takeIf { it.code == winner.code && it.sha256.isNotEmpty() }?.sha256
            ?: validPgyer?.takeIf { it.code == winner.code && it.sha256.isNotEmpty() }?.sha256
            ?: ""
        val appKey = validGithub?.pgyerAppKey?.ifEmpty { validPgyer?.pgyerAppKey.orEmpty() }
            ?: validPgyer?.pgyerAppKey.orEmpty()
        return winner.copy(
            notes = stripMachineTags(winner.notes),
            downloadUrls = urls,
            sha256 = sha,
            pgyerAppKey = appKey
        )
    }

    /** 严格逐条目验签热更 APK：所有非 META-INF 文件均须由允许证书签名且无路径穿越。 */
    fun verifySignedRuntimeApk(
        file: File,
        allowedCertSha256s: Set<String>,
        hostApi: Int
    ): VerifiedRuntime? {
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        val allowed = allowedCertSha256s.map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }.toSet()
        if (allowed.isEmpty()) return null
        return try {
            JarFile(file, true).use { jar ->
                val entries = jar.entries()
                var manifestBytes: ByteArray? = null
                val dexEntries = ArrayList<Pair<String, ByteArray>>()
                val seenNames = HashSet<String>()
                val buf = ByteArray(16 * 1024)
                var verifiedCount = 0
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    if (name.startsWith("/") || name.contains("..") || name.contains('\\')) return null
                    if (!seenNames.add(name)) return null
                    if (entry.isDirectory) continue
                    if (isSignatureMetaEntry(name)) continue
                    val content = readEntryBytes(jar, entry, buf)
                    val certs = entry.certificates ?: return null
                    if (certs.isEmpty()) return null
                    val matched = certs.any { cert -> sha256Hex(cert.encoded) in allowed }
                    if (!matched) return null
                    verifiedCount++
                    if (name == MANIFEST_ENTRY) {
                        manifestBytes = content
                    } else if (name.startsWith("classes") && name.endsWith(".dex") && !name.contains('/')) {
                        dexEntries.add(name to content)
                    }
                }
                if (verifiedCount == 0 || manifestBytes == null || dexEntries.isEmpty()) return null
                val meta = JSONObject(String(manifestBytes, Charsets.UTF_8))
                val version = meta.optString("runtimeVersion").trim()
                val code = meta.optInt("runtimeCode", 0)
                val minApi = meta.optInt("minHostApi", 0)
                val maxApi = meta.optInt("maxHostApi", 0)
                if (version.isEmpty() || code <= 0 || !isHostApiCompatible(hostApi, minApi, maxApi)) return null
                val dexDigest = MessageDigest.getInstance("SHA-256")
                dexEntries.sortedBy { it.first }.forEach { (name, bytes) ->
                    dexDigest.update(name.toByteArray(Charsets.UTF_8))
                    dexDigest.update(0)
                    dexDigest.update(bytes)
                }
                val dexSha = dexDigest.digest().joinToString("") { "%02x".format(it) }
                VerifiedRuntime(
                    runtimeVersion = version,
                    runtimeCode = code,
                    minHostApi = minApi,
                    maxHostApi = maxApi,
                    dexSha256 = dexSha,
                    assetsSha256 = meta.optString("assetsSha256").trim().lowercase(Locale.US)
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isSignatureMetaEntry(name: String): Boolean {
        if (!name.startsWith("META-INF/")) return false
        val upper = name.uppercase(Locale.US)
        return upper == "META-INF/MANIFEST.MF" ||
            upper.endsWith(".SF") ||
            upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") ||
            upper.endsWith(".EC")
    }

    private fun readEntryBytes(jar: JarFile, entry: JarEntry, buf: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        jar.getInputStream(entry).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun httpGet(url: String): String {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", Pgyer.USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json, application/json")
        }
        try {
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            require(code in 200..299) { "HTTP $code" }
            require(text.length < 1_000_000) { "响应过大" }
            return text
        } finally {
            conn.disconnect()
        }
    }

    fun downloadApk(url: String, dest: File) {
        var current = java.net.URL(url)
        require(current.protocol == "https") { "仅允许 HTTPS 下载" }
        var redirects = 0
        while (true) {
            val conn = (current.openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", Pgyer.USER_AGENT)
                setRequestProperty("Accept", "*/*")
            }
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308) && redirects++ < 6) {
                    val loc = requireNotNull(conn.getHeaderField("Location")?.trim()?.takeIf { it.isNotEmpty() }) { "重定向缺少目标地址" }
                    val next = java.net.URL(current, loc)
                    require(next.protocol == "https") { "仅允许 HTTPS 下载" }
                    current = next
                    continue
                }
                require(code in 200..299) { "HTTP $code" }
                val contentType = conn.contentType.orEmpty().lowercase(Locale.US)
                require(!contentType.startsWith("text/html") && !contentType.startsWith("application/json")) {
                    "返回了非安装包内容($contentType)"
                }
                var checked = false
                var total = 0L
                conn.inputStream.use { input ->
                    dest.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var read: Int
                        while (input.read(buf).also { read = it } > 0) {
                            total += read
                            require(total <= 30L * 1024L * 1024L) { "热更包体积异常" }
                            if (!checked) {
                                checked = true
                                require(read >= 2 && buf[0] == 0x50.toByte() && buf[1] == 0x4B.toByte()) { "不是有效 APK 包" }
                            }
                            output.write(buf, 0, read)
                        }
                    }
                }
                require(checked && total > 0L) { "下载内容为空" }
                return
            } finally {
                conn.disconnect()
            }
        }
    }

    fun unpackAssets(apkFile: File, targetDir: File) {
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()
        val canonicalRoot = targetDir.canonicalPath + File.separator
        java.util.zip.ZipFile(apkFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory || !entry.name.startsWith("assets/")) continue
                val rel = entry.name.removePrefix("assets/")
                if (rel.isEmpty() || rel.contains("..")) continue
                val outFile = File(targetDir, rel)
                require(outFile.canonicalPath.startsWith(canonicalRoot)) { "非法资源路径" }
                outFile.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input -> outFile.outputStream().use { output -> input.copyTo(output, 32 * 1024) } }
            }
        }
    }

    /** 仅在非本地隐私版、开启自动下载且未被黑名单或手动回退屏蔽时自动后台热更。 */
    internal fun shouldAutoApplyRuntime(
        localOnly: Boolean,
        autoDownload: Boolean,
        release: RuntimeRelease?,
        blacklist: Set<Int>,
        skippedAutoCode: Int,
    ): Boolean = !localOnly &&
        autoDownload &&
        release != null &&
        release.downloadUrls.isNotEmpty() &&
        release.code !in blacklist &&
        release.code > skippedAutoCode

    /** 子优先 ClassLoader：仅 `com.studyontv.runtime.*` 优先加载热更 DEX，宿主契约与系统类全部委派父类。 */
    class RuntimeClassLoader(
        apkPath: String,
        optimizedDir: String,
        parent: ClassLoader
    ) : DexClassLoader(apkPath, optimizedDir, null, parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (!name.startsWith("com.studyontv.runtime.")) {
                return super.loadClass(name, resolve)
            }
            var loaded = findLoadedClass(name)
            if (loaded == null) {
                loaded = try { findClass(name) } catch (_: ClassNotFoundException) { super.loadClass(name, false) }
            }
            if (resolve) resolveClass(loaded)
            return loaded
        }
    }
}
