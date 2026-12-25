package com.studyontv.parent

import dalvik.system.DexClassLoader
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.jar.JarEntry
import java.util.jar.JarFile

/**
 * 家长端独立热更包 APK 的签名校验、兼容范围解析、双源合并与子优先 ClassLoader。
 * 严格使用 JDK 标准库 JarFile 逐条目完整验签，确保只加载与主包同发布证书签名的代码。
 */
internal object ParentRuntimeVerify {
    /** 正式发布签名证书 SHA-256 指纹（与主包 APK 同证书）。 */
    const val RELEASE_CERT_SHA256 = "5c800ca4b199287b0deef76dde26544fa416254fe62007567e516eb1fe7ae724"
    const val MANIFEST_ENTRY = "assets/parent-runtime-manifest.json"
    const val PGYER_PRIMARY_HOST = "www.pgyer.com"
    const val PGYER_FALLBACK_HOST = "api.pgyer.com"
    const val PGYER_SDK_API_KEY = "305092bc73c180b55c26012a94809131"
    /** 独立家长端热更内核 com.studyontv.parent.runtime 的默认蒲公英 appKey，避免新装首启无 GitHub 时盲探失败。 */
    const val DEFAULT_PGYER_APP_KEY = "288a0914f4bd39f2c094f1084c58c89e"
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; StudyOnTV-Parent) AppleWebKit/537.36"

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

    fun isHostApiCompatible(hostApi: Int, minHostApi: Int, maxHostApi: Int): Boolean =
        minHostApi > 0 && maxHostApi >= minHostApi && hostApi in minHostApi..maxHostApi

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

    fun alternatePgyerUrl(url: String): String? = when {
        url.startsWith("https://$PGYER_PRIMARY_HOST/") -> url.replaceFirst("https://$PGYER_PRIMARY_HOST/", "https://$PGYER_FALLBACK_HOST/")
        url.startsWith("https://$PGYER_FALLBACK_HOST/") -> url.replaceFirst("https://$PGYER_FALLBACK_HOST/", "https://$PGYER_PRIMARY_HOST/")
        else -> null
    }

    fun parseManifestJson(jsonText: String, source: String = "GitHub"): RuntimeRelease? {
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

    fun fetchPgyerRuntime(
        runtimeKey: String,
        currentVersion: String,
        currentCode: Int,
        host: String = PGYER_PRIMARY_HOST
    ): RuntimeRelease? {
        if (runtimeKey.isBlank()) return null
        val checkUrl = "https://$host/apiv1/update/check"
        val form = listOf(
            "_api_key" to PGYER_SDK_API_KEY,
            "agKey" to runtimeKey,
            "version" to currentVersion,
            "build" to currentCode.toString(),
            "sdkapi" to android.os.Build.VERSION.SDK_INT.toString()
        ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val conn = (URL(checkUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 6_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            require(code in 200..299) { "HTTP $code" }
            val root = JSONObject(text)
            require(root.optInt("code", -1) == 0) { root.optString("message").ifEmpty { "蒲公英内核查询失败" } }
            val data = root.optJSONObject("data") ?: return null
            if (!data.optBoolean("haveNewVersion", false)) return null
            val version = data.optString("version").trim().removePrefix("v").removePrefix("V")
            val notes = data.optString("releaseNote").trim()
            val buildCode = parseRuntimeCodeTag(notes) ?: data.optString("build").toIntOrNull() ?: 0
            var dl = data.optString("downloadURL").trim().replaceFirst("http://", "https://")
            val validPgyerUrl = dl.startsWith("https://$PGYER_PRIMARY_HOST/app/installUpdate/") ||
                dl.startsWith("https://$PGYER_FALLBACK_HOST/app/installUpdate/")
            if (version.isEmpty() || buildCode <= 0 || !validPgyerUrl) return null
            if (host == PGYER_FALLBACK_HOST && dl.startsWith("https://$PGYER_PRIMARY_HOST/")) {
                dl = dl.replaceFirst("https://$PGYER_PRIMARY_HOST/", "https://$PGYER_FALLBACK_HOST/")
            }
            val (minApi, maxApi) = parseHostApiRange(notes) ?: (1 to 1)
            val label = if (host == PGYER_PRIMARY_HOST) "蒲公英内核" else "蒲公英内核备用"
            RuntimeRelease(
                version = version,
                code = buildCode,
                minHostApi = minApi,
                maxHostApi = maxApi,
                notes = notes,
                downloadUrls = listOf(label to dl),
                sha256 = data.optString("sha256").trim().lowercase(Locale.US),
                pgyerAppKey = runtimeKey,
                source = label
            )
        } finally {
            conn.disconnect()
        }
    }

    fun mergeDualSourceReleases(
        pgyer: RuntimeRelease?,
        github: RuntimeRelease?,
        hostApi: Int,
        currentCode: Int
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
                alternatePgyerUrl(u)?.let { alt ->
                    addUrl(if (alt.contains(PGYER_FALLBACK_HOST)) "蒲公英备用" else "蒲公英", alt)
                }
            }
        }
        if (validGithub != null && validGithub.code == winner.code) {
            validGithub.downloadUrls.forEach { (label, u) -> addUrl(label, u) }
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

    fun shouldAutoApplyRuntime(
        localOnly: Boolean,
        release: RuntimeRelease?,
        blacklist: Set<Int>,
        currentCode: Int
    ): Boolean {
        if (localOnly || release == null) return false
        if (release.code <= currentCode || release.code in blacklist) return false
        return release.downloadUrls.isNotEmpty()
    }

    /** 严格逐条目验签家长端热更 APK：所有非 META-INF 文件均须由允许证书签名且无路径穿越。 */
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
                    if (certs.isEmpty() || certs.none { sha256Hex(it.encoded) in allowed }) return null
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
                VerifiedRuntime(
                    runtimeVersion = version,
                    runtimeCode = code,
                    minHostApi = minApi,
                    maxHostApi = maxApi,
                    dexSha256 = dexDigest.digest().joinToString("") { "%02x".format(it) },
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
            upper.endsWith(".SF") || upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC")
    }

    private fun readEntryBytes(jar: JarFile, entry: JarEntry, buf: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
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
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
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
        var current = URL(url)
        require(current.protocol == "https") { "仅允许 HTTPS 下载" }
        var redirects = 0
        while (true) {
            val conn = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
            }
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308) && redirects++ < 6) {
                    val loc = requireNotNull(conn.getHeaderField("Location")?.trim()?.takeIf { it.isNotEmpty() }) { "重定向缺少目标地址" }
                    val next = URL(current, loc)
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
                        val buf = ByteArray(32 * 1024)
                        var read: Int
                        while (input.read(buf).also { read = it } > 0) {
                            total += read
                            require(total <= 20L * 1024L * 1024L) { "热更包体积异常" }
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

    /** 子优先 ClassLoader：优先从热更包加载 `com.studyontv.parent.runtime.*`，其余类委托给宿主。 */
    class ParentRuntimeClassLoader(
        dexPath: String,
        optimizedDirectory: String,
        parent: ClassLoader
    ) : DexClassLoader(dexPath, optimizedDirectory, null, parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (name.startsWith("com.studyontv.parent.runtime.")) {
                findLoadedClass(name)?.let { return it }
                return try {
                    findClass(name).also { if (resolve) resolveClass(it) }
                } catch (_: ClassNotFoundException) {
                    super.loadClass(name, resolve)
                }
            }
            return super.loadClass(name, resolve)
        }
    }
}
