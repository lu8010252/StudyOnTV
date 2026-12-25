package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02, 0x03, 0x04
    )
    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x10, 0x20, 0x30
    )

    @Test
    fun saveDataUrlDeduplicatesBySha256AndMapsJpegToJpg() {
        val dir = temp.newFolder("media")
        val pngUrl = "data:image/png;base64," + MediaStore.encodeBase64(pngBytes)
        val path1 = MediaStore.saveDataUrl(dir, pngUrl)
        val path2 = MediaStore.saveDataUrl(dir, "  $pngUrl  ")
        assertTrue(MediaStore.isMediaPath(path1))
        assertTrue(path1.endsWith(".png"))
        assertEquals(path1, path2)
        assertEquals(1, dir.listFiles()?.count { it.isFile })

        val jpegUrl = "data:image/jpeg;base64," + MediaStore.encodeBase64(jpegBytes)
        val jpgPath = MediaStore.saveDataUrl(dir, jpegUrl)
        assertTrue(jpgPath.endsWith(".jpg"))
        assertTrue(MediaStore.isMediaPath(jpgPath))
        assertEquals(2, dir.listFiles()?.count { it.isFile })

        val readBack = MediaStore.readMedia(dir, jpgPath.removePrefix(MediaStore.PREFIX))
        assertNotNull(readBack)
        assertEquals("image/jpeg", readBack!!.second)
        assertArrayEquals(jpegBytes, readBack.first)
    }

    @Test
    fun pathTraversalAndMalformedNamesAreStrictlyRejected() {
        val dir = temp.newFolder("media_sec")
        val secret = File(temp.root, "a".repeat(64) + ".png").apply { writeBytes(pngBytes) }
        assertTrue(secret.exists())

        val attacks = listOf(
            "../" + secret.name,
            "..\\" + secret.name,
            "/api/media/" + "a".repeat(64) + ".png",
            "A".repeat(64) + ".png",
            "a".repeat(63) + ".png",
            "a".repeat(64) + ".html",
            "a".repeat(64) + ".png.bak",
            ""
        )
        for (attack in attacks) {
            assertFalse("Expected invalid media name: $attack", MediaStore.isValidName(attack))
            assertNull("readMedia must reject $attack", MediaStore.readMedia(dir, attack))
            assertFalse(MediaStore.isMediaPath(MediaStore.PREFIX + attack))
        }
    }

    @Test
    fun toDataUrlAndInlineQuestionMediaRoundTripAndHandleMissingFiles() {
        val dir = temp.newFolder("media_inline")
        val pngUrl = "data:image/png;base64," + MediaStore.encodeBase64(pngBytes)
        val jpgUrl = "data:image/jpeg;base64," + MediaStore.encodeBase64(jpegBytes)

        val pngPath = MediaStore.normalizeImageRef(dir, pngUrl)
        val jpgPath = MediaStore.normalizeImageRef(dir, jpgUrl)
        assertEquals("", MediaStore.normalizeImageRef(dir, "   "))
        assertEquals(pngPath, MediaStore.normalizeImageRef(dir, " $pngPath "))
        assertEquals("https://example.com/pic.webp", MediaStore.normalizeImageRef(dir, " https://example.com/pic.webp "))

        assertEquals(pngUrl, MediaStore.toDataUrl(dir, pngPath))
        assertEquals("https://example.com/pic.webp", MediaStore.toDataUrl(dir, "https://example.com/pic.webp"))

        val missingPath = MediaStore.PREFIX + "f".repeat(64) + ".png"
        assertEquals("", MediaStore.toDataUrl(dir, missingPath))

        val question = JSONObject()
            .put("q", "识图题")
            .put("image", pngPath)
            .put("images", JSONArray(listOf(pngPath, missingPath)))
            .put("optionImages", JSONArray(listOf("", jpgPath, missingPath)))

        val inlined = MediaStore.inlineQuestionMedia(dir, question)
        assertEquals(pngUrl, inlined.getString("image"))
        assertEquals(1, inlined.getJSONArray("images").length())
        assertEquals(pngUrl, inlined.getJSONArray("images").getString(0))
        // optionImages 必须保持位置对齐
        assertEquals(3, inlined.getJSONArray("optionImages").length())
        assertEquals("", inlined.getJSONArray("optionImages").getString(0))
        assertEquals("data:image/jpeg;base64," + MediaStore.encodeBase64(jpegBytes), inlined.getJSONArray("optionImages").getString(1))
        assertEquals("", inlined.getJSONArray("optionImages").getString(2))
    }

    @Test
    fun collectAndPruneRecognizesBothPlainAndAndroidEscapedSlashes() {
        val dir = temp.newFolder("media_prune")
        val p1 = MediaStore.saveDataUrl(dir, "data:image/png;base64," + MediaStore.encodeBase64(byteArrayOf(1, 2, 3)))
        val p2 = MediaStore.saveDataUrl(dir, "data:image/gif;base64," + MediaStore.encodeBase64(byteArrayOf(4, 5, 6)))
        val orphan = MediaStore.saveDataUrl(dir, "data:image/webp;base64," + MediaStore.encodeBase64(byteArrayOf(7, 8, 9)))

        val n1 = p1.removePrefix(MediaStore.PREFIX)
        val n2 = p2.removePrefix(MediaStore.PREFIX)
        val nOrphan = orphan.removePrefix(MediaStore.PREFIX)

        val referenced = mutableSetOf<String>()
        // 普通斜杠 + Android org.json 转义斜杠 \/api\/media\/...
        val json = """{"image":"$p1","drawing":"\/api\/media\/$n2"}"""
        MediaStore.collectMediaNamesFromJson(json, referenced)
        assertEquals(setOf(n1, n2), referenced)

        val removed = MediaStore.pruneUnreferenced(dir, referenced)
        assertEquals(1, removed)
        assertTrue(File(dir, n1).exists())
        assertTrue(File(dir, n2).exists())
        assertFalse(File(dir, nOrphan).exists())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedDecodedBytes() {
        val dir = temp.newFolder("media_limit")
        val dataUrl = "data:image/png;base64," + MediaStore.encodeBase64(ByteArray(1024) { 0x42 })
        MediaStore.saveDataUrl(dir, dataUrl, maxDecodedBytes = 512)
    }

    @Test(expected = IllegalArgumentException::class)
    fun normalizeRejectsJavascriptScheme() {
        val dir = temp.newFolder("media_scheme")
        MediaStore.normalizeImageRef(dir, "javascript:alert(1)")
    }

    @Test
    fun svgDataUrlIsSanitizedStoredAndServedWithSecurityHeaders() {
        val dir = temp.newFolder("media_svg")
        val dirtySvg = """
            <!DOCTYPE svg [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <svg xmlns="http://www.w3.org/2000/svg" version="1.1" viewBox="0 0 100 100" onload="alert(1)">
              <script>alert('xss')</script>
              <foreignObject width="100" height="100"><body><img src="x" onerror="alert(2)"/></body></foreignObject>
              <a xlink:href="javascript:alert(3)"><circle cx="50" cy="50" r="40" onclick="evil()"/></a>
            </svg>
        """.trimIndent()
        val dataUrl = "data:image/svg+xml;charset=utf-8;base64," + MediaStore.encodeBase64(dirtySvg.toByteArray(Charsets.UTF_8))

        val path = MediaStore.normalizeImageRef(dir, dataUrl)
        assertTrue(path.endsWith(".svg"))
        assertTrue(MediaStore.isMediaPath(path))
        assertEquals("https://example.com/diagram.svg", MediaStore.normalizeImageRef(dir, "https://example.com/diagram.svg"))

        val name = path.removePrefix(MediaStore.PREFIX)
        val readBack = MediaStore.readMedia(dir, name)
        assertNotNull(readBack)
        assertEquals("image/svg+xml", readBack!!.second)
        val cleanText = readBack.first.toString(Charsets.UTF_8)
        assertTrue(cleanText.contains("<circle"))
        assertTrue(cleanText.contains("""version="1.1""""))
        assertFalse(cleanText.contains("<script", ignoreCase = true))
        assertFalse(cleanText.contains("foreignObject", ignoreCase = true))
        assertFalse(cleanText.contains("onload", ignoreCase = true))
        assertFalse(cleanText.contains("onclick", ignoreCase = true))
        assertFalse(cleanText.contains("javascript:", ignoreCase = true))
        assertFalse(cleanText.contains("DOCTYPE", ignoreCase = true))
        assertFalse(cleanText.contains("ENTITY", ignoreCase = true))

        // JSON 引用扫描与备份还原往返兼容 .svg
        val refs = mutableSetOf<String>()
        MediaStore.collectMediaNamesFromJson("""{"image":"\/api\/media\/$name"}""", refs)
        assertEquals(setOf(name), refs)
        assertTrue(MediaStore.toDataUrl(dir, path).startsWith("data:image/svg+xml;base64,"))

        // 响应头安全策略：SVG 必须附带 CSP 沙箱与 nosniff；光栅图附带 nosniff 且不误加沙箱
        val svgHeaders = MediaStore.mediaResponseHeaders("image/svg+xml", "\"$name\"")
        assertEquals("nosniff", svgHeaders["X-Content-Type-Options"])
        val csp = svgHeaders["Content-Security-Policy"].orEmpty()
        assertTrue(csp.contains("default-src 'none'"))
        assertTrue(csp.contains("sandbox"))

        val pngHeaders = MediaStore.mediaResponseHeaders("image/png", "\"x\"")
        assertEquals("nosniff", pngHeaders["X-Content-Type-Options"])
        assertNull(pngHeaders["Content-Security-Policy"])
    }

    @Test
    fun sanitizeSvgRejectsMalformedNonSvgAndEntityObfuscatedXss() {
        val invalidPayloads = listOf(
            "<svg>",
            "<html><body><script>alert(1)</script></body></html>",
            "plain text",
            "<svg xmlns=\"http://www.w3.org/2000/svg\"><a href=\"&#106;avascript:alert(1)\">x</a></svg>",
            // 大写十六进制实体 &#X... 绕过必须拦截
            "<svg xmlns=\"http://www.w3.org/2000/svg\"><a href=\"&#X6a;avascript:alert(1)\">x</a></svg>",
            // 紧贴引号的事件属性经实体混淆后必须拦截
            "<svg xmlns=\"http://www.w3.org/2000/svg\"><circle cx=\"1\"&#x6f;nload=\"alert(1)\"/></svg>",
            // XML 命名空间前缀危险标签经实体混淆后必须拦截
            "<svg xmlns=\"http://www.w3.org/2000/svg\"><&#x73;vg:script>alert(1)</svg:script></svg>",
            // style 内实体混淆协议必须拦截
            "<svg xmlns=\"http://www.w3.org/2000/svg\"><style>rect{background:url(&#X6a;avascript:alert(1))}</style></svg>",
            "<svg xmlns=\"http://www.w3.org/2000/svg\">\u0000</svg>"
        )
        for (payload in invalidPayloads) {
            var threw = false
            try {
                MediaStore.sanitizeSvg(payload.toByteArray(Charsets.UTF_8))
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("Expected sanitizeSvg to reject: $payload", threw)
        }
    }

    @Test
    fun sanitizeSvgStripsNamespacedTagsAndQuoteAdjacentEventsWhilePreservingMathText() {
        // 含命名空间前缀的危险标签与紧贴引号的事件属性必须剥离
        val mixed = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 80">
              <svg:script>alert(1)</svg:script>
              <x:foreignObject width="50" height="50"><body>hi</body></x:foreignObject>
              <circle cx="20"onload="alert(2)" r="10"/>
              <text x="10" y="40">one = 1, expression(x) = 2x</text>
            </svg>
        """.trimIndent()
        val clean = MediaStore.sanitizeSvg(mixed.toByteArray(Charsets.UTF_8)).toString(Charsets.UTF_8)
        assertFalse(clean.contains("script", ignoreCase = true))
        assertFalse(clean.contains("foreignObject", ignoreCase = true))
        assertFalse(clean.contains("onload", ignoreCase = true))
        assertTrue(clean.contains("""cx="20""""))
        assertTrue(clean.contains("""r="10""""))
        // <text> 内的正常数学文本 one = 1 与 expression(x) 不得被误伤
        assertTrue(clean.contains("<text x=\"10\" y=\"40\">one = 1, expression(x) = 2x</text>"))
    }

    @Test
    fun drawingValidationAndBackupSanitizerRejectSvgAndKeepRaster() {
        val dir = temp.newFolder("media_drawing")
        val pngUrl = "data:image/png;base64," + MediaStore.encodeBase64(pngBytes)
        val svgUrl = "data:image/svg+xml;base64," + MediaStore.encodeBase64("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".toByteArray())
        val pngPath = MediaStore.saveDataUrl(dir, pngUrl)
        val svgPath = MediaStore.saveDataUrl(dir, svgUrl)

        assertTrue(MediaStore.isAllowedDrawingRef(""))
        assertTrue(MediaStore.isAllowedDrawingRef(pngPath))
        assertTrue(MediaStore.isAllowedDrawingRef(pngUrl))
        assertFalse(MediaStore.isAllowedDrawingRef(svgPath))
        assertFalse(MediaStore.isAllowedDrawingRef(svgUrl))

        assertEquals(pngPath, MediaStore.sanitizeDrawingRef(dir, pngPath))
        assertEquals(pngPath, MediaStore.sanitizeDrawingRef(dir, pngUrl))
        assertEquals("", MediaStore.sanitizeDrawingRef(dir, svgPath))
        assertEquals("", MediaStore.sanitizeDrawingRef(dir, svgUrl))
    }

    @Test
    fun questionDedupKeyDistinguishesPureListeningItemsWithSameDefaultStem() {
        val k1 = questionDedupKey("", "apple")
        val k2 = questionDedupKey("听录音作答", "banana")
        val k1Dup = questionDedupKey("听录音作答", "Apple!")
        assertEquals("听录音作答|apple", k1)
        assertEquals("听录音作答|banana", k2)
        assertEquals(k1, k1Dup)
        // 普通题目不带 listen 时仍按题干归一化去重
        assertEquals("1+1=", questionDedupKey(" 1 + 1 = ? ", ""))
    }
}
