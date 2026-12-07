package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey

/** 本机 ADB 电视遥控器的安全边界与协议编码回归测试。 */
class TvRemoteServiceTest {
    @Test
    fun `tv remote routes require parent session and reject device or integration tokens`() {
        val routes = listOf(
            "GET" to "/api/tv-remote/status",
            "POST" to "/api/tv-remote/connect",
            "POST" to "/api/tv-remote/key",
            "POST" to "/api/tv-remote/tap",
            "POST" to "/api/tv-remote/swipe",
            "POST" to "/api/tv-remote/text",
            "POST" to "/api/tv-remote/action",
            "GET" to "/api/tv-remote/screenshot"
        )
        for ((method, path) in routes) {
            assertEquals("unauth $method $path", 401, LanServer.checkApiAccess(method, path, false, false, null)?.first)
            assertEquals("device $method $path", 403, LanServer.checkApiAccess(method, path, true, false, null)?.first)
            assertEquals("integration read $method $path", 403, LanServer.checkApiAccess(method, path, false, false, IntegrationAuth.Scope(read = true, control = false))?.first)
            assertEquals("integration control $method $path", 403, LanServer.checkApiAccess(method, path, false, false, IntegrationAuth.Scope(read = true, control = true))?.first)
            assertNull("parent $method $path", LanServer.checkApiAccess(method, path, false, true, null))
        }
    }

    @Test
    fun `package validator accepts valid packages and blocks shell injection`() {
        assertEquals("com.tencent.qqlivetv", TvRemoteService.validatePackage("com.tencent.qqlivetv"))
        assertEquals("com.studyontv.tv", TvRemoteService.validatePackage("  com.studyontv.tv  "))
        val bad = listOf("", "foo", "com.a;reboot", "com.a && id", "com.a\$(id)", "../etc/passwd", "123.abc")
        for (item in bad) {
            val failed = runCatching { TvRemoteService.validatePackage(item) }.isFailure
            assertTrue("expected rejection for $item", failed)
        }
    }

    @Test
    fun `ascii input encoding escapes spaces and single quotes safely`() {
        assertEquals("'hello%sworld'", TvRemoteService.encodeAsciiForInputText("hello world"))
        assertEquals("'a'\\''b'", TvRemoteService.encodeAsciiForInputText("a'b"))
    }

    @Test
    fun `local adb keypair formats valid AOSP pubkey and signs 20-byte token`() {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pub = LocalAdbClient.formatAndroidPublicKey(kp.public as RSAPublicKey, "remote@studyontv")
        assertTrue(pub.last() == 0.toByte())
        val text = String(pub, 0, pub.size - 1, Charsets.UTF_8)
        assertTrue(text.endsWith(" remote@studyontv"))
        val sig = LocalAdbClient.signToken(kp.private as RSAPrivateKey, ByteArray(20) { it.toByte() })
        assertNotNull(sig)
        assertEquals(256, sig.size)
    }

    @Test
    fun `adb input daemon command parser handles key tap swipe ping quit and rejects malformed lines`() {
        assertEquals(AdbInputDaemon.Command.Key(12L, 23), AdbInputDaemon.parseCommand("k 12 23"))
        assertEquals(AdbInputDaemon.Command.Tap(7L, 320f, 180f), AdbInputDaemon.parseCommand("t 7 320 180"))
        assertEquals(
            AdbInputDaemon.Command.Swipe(9L, 100f, 500f, 100f, 100f, 240),
            AdbInputDaemon.parseCommand("s 9 100 500 100 100 240")
        )
        assertEquals(AdbInputDaemon.Command.Ping(3L), AdbInputDaemon.parseCommand("p 3"))
        assertEquals(AdbInputDaemon.Command.Quit, AdbInputDaemon.parseCommand("q"))
        assertNull(AdbInputDaemon.parseCommand(""))
        assertNull(AdbInputDaemon.parseCommand("k bad 23"))
        assertNull(AdbInputDaemon.parseCommand("unknown 1 2"))
    }
}
