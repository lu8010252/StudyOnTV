package com.studyontv.parent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class ParentMdnsDiscoveryTest {

    @Test
    fun `pickPrivateIpv4 selects first rfc1918 ipv4 only`() {
        val addrs = listOf(
            InetAddress.getByName("fe80::1"),
            InetAddress.getByName("127.0.0.1"),
            InetAddress.getByName("169.254.10.2"),
            InetAddress.getByName("172.16.8.9")
        )
        assertEquals("172.16.8.9", ParentMdnsDiscovery.pickPrivateIpv4(addrs))
        assertNull(ParentMdnsDiscovery.pickPrivateIpv4(listOf(InetAddress.getByName("223.5.5.5"))))
    }

    @Test
    fun `parseServiceRecord enforces private lan boundary and parses metadata`() {
        val attrs = mapOf<String, ByteArray?>(
            "id" to "dev-1".toByteArray(Charsets.UTF_8),
            "name" to "卧室平板".toByteArray(Charsets.UTF_8),
            "ver" to "0.5.20".toByteArray(Charsets.UTF_8),
            "tv" to "0".toByteArray(Charsets.UTF_8),
            "q" to "45".toByteArray(Charsets.UTF_8)
        )
        val dev = ParentMdnsDiscovery.parseServiceRecord("192.168.50.12", 8099, attrs, "StudyOnTV-dev1", nowMs = 2000L)
        assertNotNull(dev)
        assertEquals("dev-1", dev!!.id)
        assertEquals("卧室平板", dev.name)
        assertFalse(dev.isTv)
        assertEquals(45, dev.questions)

        assertNull(ParentMdnsDiscovery.parseServiceRecord("1.1.1.1", 8099, attrs, "StudyOnTV-dev1"))
        assertNull(ParentMdnsDiscovery.parseServiceRecord("192.168.50.12", 443, attrs, "StudyOnTV-dev1"))

        val fallback = ParentMdnsDiscovery.parseServiceRecord("192.168.1.9", 8099, emptyMap(), "StudyOnTV-room")
        assertNotNull(fallback)
        assertTrue(fallback!!.isTv)
        assertEquals("room", fallback.name)
    }
}
