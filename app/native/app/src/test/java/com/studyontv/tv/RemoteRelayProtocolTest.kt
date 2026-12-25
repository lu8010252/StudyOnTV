package com.studyontv.runtime

import com.studyontv.host.HostBridge
import com.studyontv.host.HostEnv
import com.studyontv.host.HostWebSocket
import com.studyontv.host.HostWebSocketListener
import com.studyontv.host.RuntimeApiRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteRelayProtocolTest {

    @After
    fun tearDown() {
        RuntimeRemoteRelay.stop()
    }

    @Test
    fun keyDerivationPairCodeAndAesGcmRoundTrip() {
        val rawKey = ByteArray(32) { i -> (i * 7 + 3).toByte() }
        val keyB64 = RemoteRelayCrypto.encodeBase64Url(rawKey)
        val builtInDefault = "wss://default-relay.example.com/ws"
        val defaultCode = RemoteRelayCrypto.formatPairCode(keyB64, builtInDefault, defaultRelayUrl = builtInDefault)
        assertTrue(defaultCode.startsWith("sotv1:"))
        assertFalse(defaultCode.contains("@"))

        val parsedDefault = RemoteRelayCrypto.parsePairCode(defaultCode, defaultRelayUrl = builtInDefault)
        assertNotNull(parsedDefault)
        assertArrayEquals(rawKey, parsedDefault!!.rawKey)
        assertEquals(builtInDefault, parsedDefault.relayUrl)

        // Open-source build without built-in RELAY_URL rejects bare pair code and emits explicit @url.
        assertNull(RemoteRelayCrypto.parsePairCode("sotv1:$keyB64", defaultRelayUrl = ""))
        assertEquals("", RemoteRelayCrypto.formatPairCode(keyB64, "", defaultRelayUrl = ""))
        assertNull(RemoteRelayCrypto.normalizeRelayUrl("", defaultRelayUrl = ""))

        val customUrl = "wss://relay.example.com:9443/ws"
        val customCode = RemoteRelayCrypto.formatPairCode(keyB64, customUrl, defaultRelayUrl = "")
        assertEquals("sotv1:$keyB64@$customUrl", customCode)
        val parsedCustom = RemoteRelayCrypto.parsePairCode(customCode, defaultRelayUrl = "")
        assertNotNull(parsedCustom)
        assertEquals(customUrl, parsedCustom!!.relayUrl)

        assertNull(RemoteRelayCrypto.parsePairCode("sotv1:$keyB64@http://evil.example/ws"))
        assertNull(RemoteRelayCrypto.parsePairCode("invalid-code"))

        val keys = RemoteRelayCrypto.deriveKeys(rawKey)
        assertEquals(32, keys.roomId.length)
        assertEquals(64, keys.devAuth.length)
        assertEquals(64, keys.parAuth.length)
        assertEquals(64, keys.parAuthHash.length)

        val plain = """{"k":"req","id":"abc","m":"GET","p":"/api/state"}""".toByteArray(Charsets.UTF_8)
        val cipher = RemoteRelayCrypto.encrypt(keys.aesKey, keys.roomId, "p2d", plain)
        assertArrayEquals(plain, RemoteRelayCrypto.decrypt(keys.aesKey, keys.roomId, "p2d", cipher))

        // Direction AAD mismatch prevents reflection attack.
        assertNull(RemoteRelayCrypto.decrypt(keys.aesKey, keys.roomId, "d2p", cipher))
        // Wrong key cannot decrypt.
        val otherKeys = RemoteRelayCrypto.deriveKeys(ByteArray(32) { 9 })
        assertNull(RemoteRelayCrypto.decrypt(otherKeys.aesKey, keys.roomId, "p2d", cipher))

        // Ephemeral P-256 ECDH produces valid 65-byte uncompressed public key & 32-byte link key.
        val clientEcdh = RemoteRelayCrypto.EphemeralEcdh()
        val serverEcdh = RemoteRelayCrypto.EphemeralEcdh()
        assertEquals(65, clientEcdh.publicKeyBytes.size)
        assertEquals(0x04.toByte(), clientEcdh.publicKeyBytes[0])
        val k1 = clientEcdh.deriveLinkKey(keys.roomId, serverEcdh.publicKeyBase64)
        assertNotNull(k1)
        assertEquals(32, k1!!.size)
        val hopCipher = RemoteRelayCrypto.encrypt(k1, keys.roomId, "c2s", plain)
        assertArrayEquals(plain, RemoteRelayCrypto.decrypt(k1, keys.roomId, "c2s", hopCipher))
        assertNull(RemoteRelayCrypto.decrypt(k1, keys.roomId, "s2c", hopCipher))
    }

    @Test
    fun gzipCompressesLargeJsonAndHonorsMaxCap() {
        val bigJson = ("{\"q\":\"hello studyontv\"},".repeat(200)).toByteArray(Charsets.UTF_8)
        val (wire, gz) = RemoteRelayCrypto.gzipIfSmaller(bigJson, "application/json; charset=utf-8")
        assertTrue(gz)
        assertTrue(wire.size < bigJson.size / 2)
        assertArrayEquals(bigJson, RemoteRelayCrypto.gunzip(wire))
        assertNull(RemoteRelayCrypto.gunzip(wire, maxBytes = 100))
    }

    @Test
    fun tunnelPathSanitizerRejectsTraversalAndForeignPaths() {
        assertEquals("/admin/", RuntimeRemoteRelay.sanitizeTunnelPath("/"))
        assertEquals("/admin/", RuntimeRemoteRelay.sanitizeTunnelPath("/admin"))
        assertEquals("/admin/assets/index-abc.js", RuntimeRemoteRelay.sanitizeTunnelPath("/admin/assets/index-abc.js"))
        assertEquals("/api/state?child=1", RuntimeRemoteRelay.sanitizeTunnelPath("/api/state?child=1"))
        assertNull(RuntimeRemoteRelay.sanitizeTunnelPath("/api/../etc/passwd"))
        assertNull(RuntimeRemoteRelay.sanitizeTunnelPath("//evil.com/api/state"))
        assertNull(RuntimeRemoteRelay.sanitizeTunnelPath("/api/state\r\nX-Injected: 1"))
        assertNull(RuntimeRemoteRelay.sanitizeTunnelPath("/internal/secret"))
    }

    @Test
    fun localOnlyGuardAndParentAuthBoundaryEnforced() {
        var wsOpened = false
        val kv = HashMap<String, String>()
        val localOnlyBridge = object : HostBridge {
            override val env = HostEnv("tv", "0.7.3", 73, localOnly = true, debug = true)
            override fun log(level: String, tag: String, message: String) {}
            override fun configJson(): String = "{}"
            override fun isTv(): Boolean = true
            override fun showGate(reason: String): Boolean = false
            override fun hideGates() {}
            override fun refreshGateNow() {}
            override fun kvGet(key: String, childScoped: Boolean): String = kv[key].orEmpty()
            override fun kvSet(key: String, value: String, childScoped: Boolean): Boolean {
                kv[key] = value; return true
            }
            override fun openWebSocket(url: String, headersJson: String, listener: HostWebSocketListener): HostWebSocket? {
                wsOpened = true; return null
            }
        }
        RuntimeRemoteRelay.start(localOnlyBridge)
        val putResp = RuntimeRemoteRelay.handleApi(
            RuntimeApiRequest("PUT", "/api/remote-relay", emptyMap(), """{"enabled":true}""", isParent = true, isDevice = false, isLocal = true),
            localOnlyBridge
        )
        assertEquals(403, putResp?.statusCode)
        assertFalse(wsOpened)

        // Non-parent caller rejected even on non-localOnly bridge.
        val normalBridge = object : HostBridge by localOnlyBridge {
            override val env = HostEnv("tv", "0.7.3", 73, localOnly = false, debug = true)
        }
        val devResp = RuntimeRemoteRelay.handleApi(
            RuntimeApiRequest("GET", "/api/remote-relay", emptyMap(), "", isParent = false, isDevice = true, isLocal = true),
            normalBridge
        )
        assertEquals(403, devResp?.statusCode)
        val getResp = RuntimeRemoteRelay.handleApi(
            RuntimeApiRequest("GET", "/api/remote-relay", emptyMap(), "", isParent = true, isDevice = false, isLocal = true),
            normalBridge
        )
        assertEquals(200, getResp?.statusCode)
        val json = JSONObject(getResp!!.jsonBody)
        assertFalse(json.optBoolean("enabled"))
        assertEquals(RemoteRelayCrypto.DEFAULT_RELAY_URL, json.optString("defaultRelayUrl"))

        // If build has no default relay URL, enabling without relayUrl returns 400 and never opens a socket.
        if (RemoteRelayCrypto.DEFAULT_RELAY_URL.isEmpty()) {
            val missingUrlResp = RuntimeRemoteRelay.handleApi(
                RuntimeApiRequest("PUT", "/api/remote-relay", emptyMap(), """{"enabled":true}""", isParent = true, isDevice = false, isLocal = true),
                normalBridge
            )
            assertEquals(400, missingUrlResp?.statusCode)
            assertFalse(wsOpened)
        }
    }

    @Test
    fun deviceRelayReportsMaintenanceOnlyAfterPriorConnectionAndServerUnreachable() {
        val rawKey = ByteArray(32) { i -> (i + 5).toByte() }
        val keyB64 = RemoteRelayCrypto.encodeBase64Url(rawKey)
        val kv = HashMap<String, String>()
        kv["rt_secret_remote_relay"] = JSONObject()
            .put("enabled", true)
            .put("relayUrl", "wss://relay.example.com/ws")
            .put("key", keyB64)
            .put("everConnected", true)
            .toString()

        var listenerRef: HostWebSocketListener? = null
        val bridge = object : HostBridge {
            override val env = HostEnv("tv", "0.7.7", 86, localOnly = false, debug = true)
            override fun log(level: String, tag: String, message: String) {}
            override fun configJson(): String = "{}"
            override fun isTv(): Boolean = true
            override fun showGate(reason: String): Boolean = false
            override fun hideGates() {}
            override fun refreshGateNow() {}
            override fun kvGet(key: String, childScoped: Boolean): String = kv[key].orEmpty()
            override fun kvSet(key: String, value: String, childScoped: Boolean): Boolean {
                kv[key] = value; return true
            }
            override fun openWebSocket(url: String, headersJson: String, listener: HostWebSocketListener): HostWebSocket {
                listenerRef = listener
                return object : HostWebSocket {
                    override fun sendText(text: String): Boolean = true
                    override fun sendBinary(data: ByteArray): Boolean = true
                    override fun close(code: Int, reason: String) {}
                }
            }
        }

        RuntimeRemoteRelay.start(bridge)
        assertNotNull(listenerRef)
        listenerRef!!.onFailure("failed to connect to /192.0.2.1 (port 8443): connect failed: ECONNREFUSED")

        val statusResp = RuntimeRemoteRelay.handleApi(
            RuntimeApiRequest("GET", "/api/remote-relay", emptyMap(), "", isParent = true, isDevice = false, isLocal = true),
            bridge
        )
        val json = JSONObject(statusResp!!.jsonBody)
        assertEquals("error", json.optString("status"))
        assertEquals(RuntimeRemoteRelay.MAINTENANCE_MESSAGE, json.optString("lastError"))
        RuntimeRemoteRelay.stop()

        // Device that has never connected remotely before should stay reconnecting instead of reporting maintenance.
        kv["rt_secret_remote_relay"] = JSONObject()
            .put("enabled", true)
            .put("relayUrl", "wss://relay.example.com/ws")
            .put("key", keyB64)
            .put("everConnected", false)
            .toString()
        listenerRef = null
        RuntimeRemoteRelay.start(bridge)
        listenerRef!!.onFailure("connect failed: ECONNREFUSED")
        val freshResp = RuntimeRemoteRelay.handleApi(
            RuntimeApiRequest("GET", "/api/remote-relay", emptyMap(), "", isParent = true, isDevice = false, isLocal = true),
            bridge
        )
        val freshJson = JSONObject(freshResp!!.jsonBody)
        assertEquals("reconnecting", freshJson.optString("status"))
        assertFalse(freshJson.optString("lastError") == RuntimeRemoteRelay.MAINTENANCE_MESSAGE)
    }
}
