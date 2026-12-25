package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * 题目配图与主观题手写图的本地文件存储。
 *
 * 以前配图与手写 PNG 以几百 KB 的 `data:image/...;base64,...` 直接塞进 SQLite 的 `questions.details`
 * 与 `reviews.payload`：既容易撑爆 Android SQLite 2 MB 的 `CursorWindow`，也会让列表查询和内存暴涨。
 * 现在按内容 SHA-256 落盘到应用私有目录，数据库里只存短路径 `/api/media/<sha256>.<ext>`，相同图片天然去重；
 * 仅在导出备份或发给外部多模态大模型时按需转回 `data:image/...`。
 */
object MediaStore {
    const val PREFIX = "/api/media/"

    private val NAME_PATTERN = Regex("^[0-9a-f]{64}\\.(webp|jpg|png|gif|svg)$")
    private val RASTER_NAME_PATTERN = Regex("^[0-9a-f]{64}\\.(webp|jpg|png|gif)$")

    /**
     * 扫描 JSON 文本里的媒体引用。Android 自带的 `org.json.JSONObject.toString()` 会把 `/` 转义成 `\/`，
     * 所以必须同时识别 `/api/media/...` 与 `\/api\/media\/...`，否则孤儿清理会误删仍在使用的图片。
     */
    private val JSON_REF_PATTERN = Regex("""(?:/|\\/)api(?:/|\\/)media(?:/|\\/)([0-9a-f]{64}\.(?:webp|jpg|png|gif|svg))""")

    private val SVG_COMMENT = Regex("<!--[\\s\\S]*?-->")
    private val SVG_DOCTYPE_INTERNAL = Regex("<!DOCTYPE\\b[^>]*\\[[\\s\\S]*?\\]\\s*>", RegexOption.IGNORE_CASE)
    private val SVG_DOCTYPE_SIMPLE = Regex("<!DOCTYPE\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val SVG_ENTITY_DECL = Regex("<!ENTITY\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val SVG_DANGEROUS_PAIRED = Regex(
        "<\\s*((?:[a-z0-9_-]+:)?(?:script|foreignobject|iframe|object|embed|applet|handler|base|meta))\\b[^>]*>[\\s\\S]*?</\\s*\\1\\s*>",
        RegexOption.IGNORE_CASE
    )
    private val SVG_DANGEROUS_SINGLE = Regex(
        "<\\s*(?:[a-z0-9_-]+:)?(?:script|foreignobject|iframe|object|embed|applet|handler|base|meta)\\b[^>]*/?>",
        RegexOption.IGNORE_CASE
    )
    private val SVG_STYLE_BLOCK = Regex(
        "(<\\s*(?:[a-z0-9_-]+:)?style\\b[^>]*>)([\\s\\S]*?)(</\\s*(?:[a-z0-9_-]+:)?style\\s*>)",
        RegexOption.IGNORE_CASE
    )
    private val SVG_EVENT_NAME = Regex("^on[a-z]{2,32}$", RegexOption.IGNORE_CASE)
    private val SVG_UNSAFE_INLINE = Regex(
        """(?:javascript|vbscript)\s*:|data\s*:\s*text/html|data\s*:\s*application/|expression\s*\(|@import\b""",
        RegexOption.IGNORE_CASE
    )
    private val SVG_OPEN_TAG = Regex("^\\s*(?:<\\?xml\\b[^>]*\\?>\\s*)*<svg(?:\\s|>|/)", RegexOption.IGNORE_CASE)
    private val SVG_SELF_CLOSING = Regex("<svg\\b[^>]*/>\\s*$", RegexOption.IGNORE_CASE)
    private val HTML_ENTITY_DEC = Regex("&#(\\d+);?")
    private val HTML_ENTITY_HEX = Regex("&#x([0-9a-fA-F]+);?", RegexOption.IGNORE_CASE)
    private val SVG_RESIDUAL_TAG = Regex(
        "<\\s*/?\\s*(?:[a-z0-9_-]+:)?(?:script|foreignobject|iframe|object|embed|applet|handler|base|meta)\\b|<!(?:doctype|entity)\\b",
        RegexOption.IGNORE_CASE
    )

    /** 媒体 HTTP 响应安全头：统一防 MIME 嗅探，SVG 强制加沙箱 CSP 阻断脚本执行。 */
    fun mediaResponseHeaders(mime: String, etag: String): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["Cache-Control"] = "public, max-age=31536000, immutable"
        headers["ETag"] = etag
        headers["X-Content-Type-Options"] = "nosniff"
        if (mime == "image/svg+xml") {
            headers["Content-Security-Policy"] = "default-src 'none'; style-src 'unsafe-inline'; sandbox"
        }
        return headers
    }

    /**
     * SVG 服务端二次清洗：多轮剥离危险标签（含 XML 命名空间前缀）、标签内事件属性与危险协议/样式，
     * 保留 `<text>` 等文本节点中的正常数学表达式，并在实体解码后按标签/样式域复检残余风险。
     */
    fun sanitizeSvg(rawBytes: ByteArray, maxBytes: Int = 2_000_000): ByteArray {
        require(rawBytes.isNotEmpty() && rawBytes.size <= maxBytes) { "SVG 大小超出限制" }
        var text = rawBytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        require(!text.contains('\u0000')) { "SVG 包含非法控制字符" }
        repeat(4) {
            val before = text
            text = SVG_COMMENT.replace(text, "")
            text = SVG_DOCTYPE_INTERNAL.replace(text, "")
            text = SVG_DOCTYPE_SIMPLE.replace(text, "")
            text = SVG_ENTITY_DECL.replace(text, "")
            text = SVG_DANGEROUS_PAIRED.replace(text, "")
            text = SVG_DANGEROUS_SINGLE.replace(text, "")
            text = transformSvgTags(text)
            text = SVG_STYLE_BLOCK.replace(text) { m ->
                m.groupValues[1] + SVG_UNSAFE_INLINE.replace(m.groupValues[2], "") + m.groupValues[3]
            }
            if (text == before) return@repeat
        }
        val cleaned = text.trim()
        val validStructure = SVG_OPEN_TAG.containsMatchIn(cleaned) &&
            (cleaned.endsWith("</svg>", ignoreCase = true) || SVG_SELF_CLOSING.containsMatchIn(cleaned))
        require(validStructure) { "不是有效的 SVG 图形" }
        val decodedProbe = decodeNumericEntities(cleaned)
        val stylesSafe = SVG_STYLE_BLOCK.findAll(decodedProbe).all { m ->
            !SVG_UNSAFE_INLINE.containsMatchIn(compactControlChars(m.groupValues[2]))
        }
        require(
            !SVG_RESIDUAL_TAG.containsMatchIn(decodedProbe) &&
                stylesSafe &&
                areSvgTagsSafe(decodedProbe)
        ) { "SVG 包含不安全内容" }
        val out = cleaned.toByteArray(Charsets.UTF_8)
        require(out.isNotEmpty() && out.size <= maxBytes) { "SVG 大小超出限制" }
        return out
    }

    private fun compactControlChars(input: String): String = buildString(input.length) {
        for (ch in input) if (ch.code >= 0x20 && ch != '\u007F') append(ch)
    }

    private fun findTagEnd(input: String, start: Int): Int {
        var j = start + 1
        var quote = '\u0000'
        while (j < input.length) {
            val ch = input[j]
            if (quote != '\u0000') {
                if (ch == quote) quote = '\u0000'
            } else if (ch == '"' || ch == '\'') {
                quote = ch
            } else if (ch == '>') {
                return j
            }
            j++
        }
        return -1
    }

    private fun transformSvgTags(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val start = input.indexOf('<', i)
            if (start < 0) { out.append(input, i, input.length); break }
            out.append(input, i, start)
            if (input.startsWith("<![CDATA[", start)) {
                val end = input.indexOf("]]>", start + 9)
                if (end < 0) { out.append(input, start, input.length); break }
                out.append(input, start, end + 3)
                i = end + 3
                continue
            }
            val end = findTagEnd(input, start)
            if (end < 0) { out.append(input, start, input.length); break }
            out.append(sanitizeSvgTag(input.substring(start, end + 1)))
            i = end + 1
        }
        return out.toString()
    }

    private data class ParsedSvgAttr(val name: String, val rawVal: String?, val quotedVal: String)
    private data class ParsedSvgTag(val name: String, val attrs: List<ParsedSvgAttr>, val selfClose: Boolean, val malformed: Boolean)

    private fun parseSvgOpenTag(tag: String): ParsedSvgTag {
        val limit = tag.length - 1
        var idx = 1
        while (idx < limit && tag[idx].isWhitespace()) idx++
        val nameStart = idx
        while (idx < limit && !tag[idx].isWhitespace() && tag[idx] != '/') idx++
        val tagName = tag.substring(nameStart, idx)
        if (tagName.isEmpty()) return ParsedSvgTag("", emptyList(), selfClose = false, malformed = true)
        val attrs = ArrayList<ParsedSvgAttr>()
        var selfClose = false
        var malformed = false
        while (idx < limit) {
            while (idx < limit && tag[idx].isWhitespace()) idx++
            if (idx >= limit) break
            if (tag[idx] == '/') {
                if (idx == limit - 1) { selfClose = true; break }
                idx++; continue
            }
            val attrStart = idx
            while (idx < limit && !tag[idx].isWhitespace() && tag[idx] != '=' && tag[idx] != '/' && tag[idx] != '"' && tag[idx] != '\'') idx++
            if (idx == attrStart) { malformed = true; idx++; continue }
            val attrName = tag.substring(attrStart, idx)
            while (idx < limit && tag[idx].isWhitespace()) idx++
            var rawVal: String? = null
            var quotedVal = ""
            if (idx < limit && tag[idx] == '=') {
                idx++
                while (idx < limit && tag[idx].isWhitespace()) idx++
                if (idx < limit && (tag[idx] == '"' || tag[idx] == '\'')) {
                    val q = tag[idx++]
                    val vStart = idx
                    while (idx < limit && tag[idx] != q) idx++
                    if (idx >= limit) malformed = true
                    rawVal = tag.substring(vStart, idx)
                    if (idx < limit && tag[idx] == q) idx++
                    quotedVal = "$q$rawVal$q"
                } else {
                    val vStart = idx
                    while (idx < limit && !tag[idx].isWhitespace() && !(tag[idx] == '/' && idx == limit - 1)) idx++
                    rawVal = tag.substring(vStart, idx)
                    quotedVal = rawVal
                }
            }
            attrs.add(ParsedSvgAttr(attrName, rawVal, quotedVal))
        }
        return ParsedSvgTag(tagName, attrs, selfClose, malformed)
    }

    private fun sanitizeSvgTag(tag: String): String {
        if (tag.startsWith("</") || tag.startsWith("<!")) return tag
        if (tag.startsWith("<?")) return if (SVG_UNSAFE_INLINE.containsMatchIn(compactControlChars(tag))) "" else tag
        val parsed = parseSvgOpenTag(tag)
        if (parsed.name.isEmpty()) return tag
        val out = StringBuilder("<").append(parsed.name)
        for (a in parsed.attrs) {
            val localName = a.name.substringAfterLast(':').lowercase(Locale.US)
            val bad = a.rawVal != null && (SVG_EVENT_NAME.matches(localName) || SVG_UNSAFE_INLINE.containsMatchIn(compactControlChars(a.rawVal)))
            if (!bad) {
                out.append(' ').append(a.name)
                if (a.rawVal != null) out.append('=').append(a.quotedVal)
            }
        }
        return out.append(if (parsed.selfClose) "/>" else ">").toString()
    }

    private fun areSvgTagsSafe(decoded: String): Boolean {
        var i = 0
        while (i < decoded.length) {
            val start = decoded.indexOf('<', i)
            if (start < 0) break
            if (decoded.startsWith("<![CDATA[", start)) {
                val end = decoded.indexOf("]]>", start + 9)
                if (end < 0) return false
                i = end + 3
                continue
            }
            val end = findTagEnd(decoded, start)
            if (end < 0) return false
            if (!isSvgTagSafe(decoded.substring(start, end + 1))) return false
            i = end + 1
        }
        return true
    }

    private fun isSvgTagSafe(tag: String): Boolean {
        if (tag.startsWith("</")) return true
        if (tag.startsWith("<!")) return false
        if (tag.startsWith("<?")) return tag.startsWith("<?xml", ignoreCase = true) && !SVG_UNSAFE_INLINE.containsMatchIn(compactControlChars(tag))
        val parsed = parseSvgOpenTag(tag)
        if (parsed.malformed) return false
        return parsed.attrs.all { a ->
            val localName = a.name.substringAfterLast(':').lowercase(Locale.US)
            a.rawVal == null || (!SVG_EVENT_NAME.matches(localName) &&
                !SVG_UNSAFE_INLINE.containsMatchIn(compactControlChars(decodeNumericEntities(a.rawVal))))
        }
    }

    private fun decodeNumericEntities(input: String): String {
        val afterHex = HTML_ENTITY_HEX.replace(input) { m ->
            val cp = m.groupValues[1].trimStart('0').ifEmpty { "0" }.toIntOrNull(16)
            if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else m.value
        }
        return HTML_ENTITY_DEC.replace(afterHex) { m ->
            val cp = m.groupValues[1].trimStart('0').ifEmpty { "0" }.toIntOrNull()
            if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else m.value
        }
    }

    fun isValidName(name: String): Boolean = NAME_PATTERN.matches(name)

    fun isMediaPath(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.startsWith(PREFIX) && NAME_PATTERN.matches(trimmed.substring(PREFIX.length))
    }

    /** 仅放行光栅图本地媒体路径（png/jpg/webp/gif），用于主观题手写图等不允许 SVG 的场景。 */
    fun isRasterMediaPath(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.startsWith(PREFIX) && RASTER_NAME_PATTERN.matches(trimmed.substring(PREFIX.length))
    }

    internal fun isRasterDataUrl(value: String): Boolean {
        val trimmed = value.trim()
        val prefix = "data:image/"
        val marker = ";base64,"
        val idx = trimmed.indexOf(marker, ignoreCase = true)
        if (!trimmed.startsWith(prefix, ignoreCase = true) || idx <= prefix.length) return false
        val subtype = trimmed.substring(prefix.length, idx).substringBefore(';').trim().lowercase(Locale.US)
        return subtype in setOf("png", "jpeg", "jpg", "webp", "gif")
    }

    /** 校验主观题手写图输入：仅允许空值、光栅图本地路径或 2MB 内光栅图 Data URL，拒绝 `.svg`。 */
    fun isAllowedDrawingRef(value: String, maxDataUrlLen: Int = 2_000_000): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return true
        if (isRasterMediaPath(trimmed)) return true
        return trimmed.length <= maxDataUrlLen && isRasterDataUrl(trimmed)
    }

    /** 清洗备份/历史库中的主观题手写图引用：光栅图保留或转存，`.svg` 或非法数据一律剔除。 */
    fun sanitizeDrawingRef(dir: File, raw: String, maxDecodedBytes: Int = 2_000_000): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (isRasterMediaPath(trimmed)) return trimmed
        if (isRasterDataUrl(trimmed)) {
            return try { saveDataUrl(dir, trimmed, maxDecodedBytes) } catch (_: Exception) { "" }
        }
        return ""
    }

    /**
     * 兼容 Android API 21+ 与纯 JVM 单元测试的 Base64 解码：
     * `unitTests.isReturnDefaultValues = true` 下 `android.jar` 的空壳 `Base64.decode` 会返回 `null`，
     * 此时回退到 JVM 标准库 `java.util.Base64`。
     */
    @Suppress("NewApi")
    internal fun decodeBase64(raw: String): ByteArray {
        val clean = raw.trim()
        require(clean.isNotEmpty()) { "图片数据为空" }
        try {
            val decoded = android.util.Base64.decode(clean, android.util.Base64.DEFAULT)
            if (decoded != null) return decoded
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (_: Throwable) {
            // 纯 JVM 单测环境回退到 java.util.Base64
        }
        val compact = buildString(clean.length) {
            for (ch in clean) if (!ch.isWhitespace()) append(ch)
        }
        return java.util.Base64.getDecoder().decode(compact)
    }

    @Suppress("NewApi")
    internal fun encodeBase64(bytes: ByteArray): String {
        try {
            val encoded = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            if (encoded != null) return encoded
        } catch (_: Throwable) {
            // 纯 JVM 单测环境回退到 java.util.Base64
        }
        return java.util.Base64.getEncoder().encodeToString(bytes)
    }

    /**
     * 解析 `data:image/(webp|jpeg|jpg|png|gif|svg+xml);base64,<payload>` 并按 SHA-256 原子落盘，
     * 返回 `/api/media/<sha256>.<ext>`。不用正则匹配整段大文本，避免百 KB 级字符串触发正则栈溢出。
     */
    fun saveDataUrl(dir: File, dataUrl: String, maxDecodedBytes: Int = 2_000_000): String {
        val trimmed = dataUrl.trim()
        val prefix = "data:image/"
        val marker = ";base64,"
        val markerIndex = trimmed.indexOf(marker, ignoreCase = true)
        require(trimmed.startsWith(prefix, ignoreCase = true) && markerIndex > prefix.length) { "图片格式不受支持" }
        val subtype = trimmed.substring(prefix.length, markerIndex).substringBefore(';').trim().lowercase(Locale.US)
        val ext = when (subtype) {
            "jpeg", "jpg" -> "jpg"
            "webp" -> "webp"
            "png" -> "png"
            "gif" -> "gif"
            "svg+xml" -> "svg"
            else -> throw IllegalArgumentException("不支持的图片格式：$subtype")
        }
        val payload = trimmed.substring(markerIndex + marker.length)
        val rawBytes = decodeBase64(payload)
        require(rawBytes.isNotEmpty() && rawBytes.size <= maxDecodedBytes) { "图片大小超出限制" }
        val bytes = if (ext == "svg") sanitizeSvg(rawBytes, maxDecodedBytes) else rawBytes
        val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(Locale.US, it) }
        val name = "$sha256.$ext"
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
            throw IllegalStateException("无法创建媒体目录")
        }
        val target = File(dir, name)
        if (!target.exists() || target.length() != bytes.size.toLong()) {
            val temp = File(dir, "$name.${UUID.randomUUID()}.tmp")
            try {
                temp.outputStream().use { out ->
                    out.write(bytes)
                    try { out.fd.sync() } catch (_: Exception) { }
                }
                if (!temp.renameTo(target)) {
                    // Windows 文件系统在目标已存在时 renameTo 可能返回 false
                    if (!target.exists() || target.length() != bytes.size.toLong()) {
                        target.delete()
                        if (!temp.renameTo(target)) temp.copyTo(target, overwrite = true)
                    }
                }
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
        return "$PREFIX$name"
    }

    /**
     * 归一化题目配图引用：本地媒体路径和合法外链原样保留，`data:image/` 自动转存成本地文件。
     */
    fun normalizeImageRef(
        dir: File,
        raw: String,
        maxDataUrlLen: Int = 900_000,
        maxDecodedBytes: Int = 650_000,
        label: String = "配图"
    ): String {
        val value = raw.trim()
        if (value.isEmpty()) return ""
        if (isMediaPath(value)) return value
        if ((value.startsWith("https://") || value.startsWith("http://")) && value.length <= 2048) return value
        if (value.startsWith("data:image/", ignoreCase = true) && value.length <= maxDataUrlLen) {
            return try {
                saveDataUrl(dir, value, maxDecodedBytes)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("${label}地址无效")
            }
        }
        throw IllegalArgumentException("${label}地址无效")
    }

    /** 严格按文件名白名单读取媒体字节与 MIME，彻底阻断目录穿越。 */
    fun readMedia(dir: File, name: String): Pair<ByteArray, String>? {
        if (!NAME_PATTERN.matches(name)) return null
        val file = File(dir, name)
        if (!file.isFile) return null
        val canonicalDir = try { dir.canonicalFile } catch (_: Exception) { return null }
        val canonicalFile = try { file.canonicalFile } catch (_: Exception) { return null }
        if (canonicalFile.parentFile != canonicalDir) return null
        val mime = when (name.substringAfterLast('.')) {
            "webp" -> "image/webp"
            "jpg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            else -> return null
        }
        val bytes = try { canonicalFile.readBytes() } catch (_: Exception) { return null }
        return bytes to mime
    }

    /**
     * 把 `/api/media/...` 还原成 `data:<mime>;base64,...`（用于整机备份导出、题库导出、送外部视觉模型批改）。
     * 非媒体路径原样返回；本地文件已丢失时返回空串。
     */
    fun toDataUrl(dir: File, ref: String): String {
        val trimmed = ref.trim()
        if (!isMediaPath(trimmed)) return ref
        val name = trimmed.substring(PREFIX.length)
        val (bytes, mime) = readMedia(dir, name) ?: return ""
        return "data:$mime;base64,${encodeBase64(bytes)}"
    }

    /** 导出题库 / 整机备份时把题目的本地媒体引用内联回 Data URL，使导出的 JSON 在其他设备上可独立导入。 */
    fun inlineQuestionMedia(dir: File, item: JSONObject): JSONObject {
        val copy = JSONObject(item.toString())
        val image = copy.optString("image")
        if (image.isNotEmpty()) {
            copy.put("image", toDataUrl(dir, image))
        }
        val images = copy.optJSONArray("images")
        if (images != null) {
            val inlinedImages = JSONArray()
            for (i in 0 until images.length()) {
                val raw = images.optString(i)
                if (raw.isEmpty()) continue
                val converted = toDataUrl(dir, raw)
                if (converted.isNotEmpty()) inlinedImages.put(converted)
            }
            copy.put("images", inlinedImages)
            if (copy.optString("image").isEmpty() && inlinedImages.length() > 0) {
                copy.put("image", inlinedImages.getString(0))
            }
        }
        val optionImages = copy.optJSONArray("optionImages")
        if (optionImages != null) {
            // 选项配图必须与选项下标一一对齐，空位或缺失文件保留为空字符串，不能压缩下标
            val inlinedOptions = JSONArray()
            for (i in 0 until optionImages.length()) {
                val raw = optionImages.optString(i)
                inlinedOptions.put(if (raw.isEmpty()) "" else toDataUrl(dir, raw))
            }
            copy.put("optionImages", inlinedOptions)
        }
        return copy
    }

    fun collectMediaNamesFromJson(raw: String, out: MutableSet<String>) {
        if (raw.isEmpty() || !raw.contains("media")) return
        for (match in JSON_REF_PATTERN.findAll(raw)) {
            out.add(match.groupValues[1])
        }
    }

    /** 清理不再被题库、批改记录或进行中任务引用的孤儿媒体文件，返回删除数量。 */
    fun pruneUnreferenced(dir: File, referenced: Set<String>): Int {
        if (!dir.exists()) return 0
        val files = dir.listFiles() ?: return 0
        var removed = 0
        val now = System.currentTimeMillis()
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            if (NAME_PATTERN.matches(name) && name !in referenced) {
                if (file.delete()) removed++
            } else if (name.endsWith(".tmp") && now - file.lastModified() > 300_000L) {
                file.delete()
            }
        }
        return removed
    }
}
