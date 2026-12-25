package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class DiagTest {

    @Test
    fun rotateInDirPreservesStrictNewestToOldestArchiveOrder() {
        val dir = Files.createTempDirectory("sotv-diag-test").toFile()
        try {
            val current = File(dir, "sotv.log")

            // Rotation 1: A -> .1
            current.writeText("LOG-A-123456")
            Diag.rotateInDir(dir, maxBytes = 10L, keep = 3)
            assertFalse(current.exists())
            assertEquals("LOG-A-123456", File(dir, "sotv.log.1").readText())
            assertFalse(File(dir, "sotv.log.2").exists())
            assertFalse(File(dir, "sotv.log.3").exists())

            // Rotation 2: B -> .1, A -> .2
            current.writeText("LOG-B-123456")
            Diag.rotateInDir(dir, maxBytes = 10L, keep = 3)
            assertEquals("LOG-B-123456", File(dir, "sotv.log.1").readText())
            assertEquals("LOG-A-123456", File(dir, "sotv.log.2").readText())
            assertFalse(File(dir, "sotv.log.3").exists())

            // Rotation 3: C -> .1, B -> .2, A -> .3
            current.writeText("LOG-C-123456")
            Diag.rotateInDir(dir, maxBytes = 10L, keep = 3)
            assertEquals("LOG-C-123456", File(dir, "sotv.log.1").readText())
            assertEquals("LOG-B-123456", File(dir, "sotv.log.2").readText())
            assertEquals("LOG-A-123456", File(dir, "sotv.log.3").readText())

            // Rotation 4: D -> .1, C -> .2, B -> .3 (A evicted)
            current.writeText("LOG-D-123456")
            Diag.rotateInDir(dir, maxBytes = 10L, keep = 3)
            assertEquals("LOG-D-123456", File(dir, "sotv.log.1").readText())
            assertEquals("LOG-C-123456", File(dir, "sotv.log.2").readText())
            assertEquals("LOG-B-123456", File(dir, "sotv.log.3").readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pendingCrashUploadWritesBackOnNetworkExceptionAndHttpError() {
        var rewritten: String? = null
        val ok = Diag.runPendingCrashUpload(
            readAndClear = { "crash-summary-1" },
            writePending = { rewritten = it },
            buildZip = { it.toByteArray() },
            upload = { 200 }
        )
        assertTrue(ok)
        assertNull(rewritten)

        val httpFail = Diag.runPendingCrashUpload(
            readAndClear = { "crash-summary-2" },
            writePending = { rewritten = it },
            buildZip = { it.toByteArray() },
            upload = { 503 }
        )
        assertFalse(httpFail)
        assertEquals("crash-summary-2", rewritten)

        rewritten = null
        val ioFail = Diag.runPendingCrashUpload(
            readAndClear = { "crash-summary-3" },
            writePending = { rewritten = it },
            buildZip = { it.toByteArray() },
            upload = { throw IOException("network unreachable") }
        )
        assertFalse(ioFail)
        assertEquals("crash-summary-3", rewritten)
    }

    @Test
    fun resolveCrashVersionPrefersHeaderThenLogsThenUpgradeFallback() {
        assertEquals(
            "0.5.20" to 67,
            Diag.resolveCrashVersion(
                summary = "version=0.5.20 (67)\njava.lang.RuntimeException: boom",
                logLines = listOf("12-05 21:35:19.201 I/App main: start version=0.6.0 (68)"),
                fallbackName = "0.6.0",
                fallbackCode = 68
            )
        )

        assertEquals(
            "0.5.0" to 47,
            Diag.resolveCrashVersion(
                summary = "android.app.RemoteServiceException: timeout",
                logLines = listOf(
                    "12-05 08:00:01.000 I/App main: start version=0.5.0 (47) sdk=30",
                    "12-05 08:05:51.541 E/Crash main: uncaught: RemoteServiceException",
                    "12-05 21:35:19.201 I/App main: start version=0.6.0 (68) sdk=30",
                    "12-05 21:35:19.224 I/App main: 上次进程随版本更新结束（47→68），不计入清理次数"
                ),
                fallbackName = "0.6.0",
                fallbackCode = 68
            )
        )

        assertEquals(
            "build-47" to 47,
            Diag.resolveCrashVersion(
                summary = "android.app.RemoteServiceException: timeout",
                logLines = listOf(
                    "11-30 23:56:55.215 I/App main: start version=0.5.18 (65) sdk=30",
                    "11-30 23:56:55.221 I/App main: 上次进程随版本更新结束（47→65），不计入清理次数"
                ),
                fallbackName = "0.5.18",
                fallbackCode = 65
            )
        )
    }

    @Test
    fun usageTelemetryCountsEnforcesAllowlistAndStaysEphemeral() {
        val parsed = UsageTelemetrySummary.parseCounts(
            """{"remote_unlock":3,"bank_market_fetch":999999,"secret_key":42,"child_name":"小明","bank_import":-5}"""
        )
        assertEquals(3, parsed.optInt("remote_unlock"))
        assertEquals(100_000, parsed.optInt("bank_market_fetch"))
        assertFalse(parsed.has("secret_key"))
        assertFalse(parsed.has("child_name"))
        assertFalse(parsed.has("bank_import"))
        assertEquals(0, UsageTelemetrySummary.parseCounts("not-json").length())
        assertTrue(LocalStore.isEphemeralKvKey(UsageTelemetrySummary.KV_KEY))
    }
}
