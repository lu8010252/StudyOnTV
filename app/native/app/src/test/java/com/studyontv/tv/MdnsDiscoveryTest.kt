package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class MdnsDiscoveryTest {

    @Test
    fun `pickPrivateIpv4 ignores ipv6 loopback and public ips`() {
        val addrs = listOf(
            InetAddress.getByName("fe80::1"),
            InetAddress.getByName("127.0.0.1"),
            InetAddress.getByName("169.254.1.2"),
            InetAddress.getByName("8.8.8.8"),
            InetAddress.getByName("192.168.3.42")
        )
        assertEquals("192.168.3.42", MdnsDiscovery.pickPrivateIpv4(addrs))
        assertNull(MdnsDiscovery.pickPrivateIpv4(listOf(InetAddress.getByName("fe80::1"), InetAddress.getByName("1.1.1.1"))))
    }

    @Test
    fun `parseServiceRecord parses txt attrs and enforces rfc1918 and port range`() {
        val attrs = mapOf<String, ByteArray?>(
            "id" to "tv-living".toByteArray(Charsets.UTF_8),
            "name" to "客厅电视".toByteArray(Charsets.UTF_8),
            "ver" to "0.5.20".toByteArray(Charsets.UTF_8),
            "tv" to "1".toByteArray(Charsets.UTF_8),
            "q" to "120".toByteArray(Charsets.UTF_8)
        )
        val peer = MdnsDiscovery.parseServiceRecord("192.168.1.20", 8099, attrs, "StudyOnTV-tv-living", nowMs = 1000L)
        assertNotNull(peer)
        assertEquals("tv-living", peer!!.id)
        assertEquals("客厅电视", peer.name)
        assertEquals("192.168.1.20", peer.ip)
        assertEquals(8099, peer.port)
        assertEquals("0.5.20", peer.version)
        assertTrue(peer.isTv)
        assertEquals(120, peer.questions)

        assertNull(MdnsDiscovery.parseServiceRecord("8.8.8.8", 8099, attrs, "StudyOnTV-x"))
        assertNull(MdnsDiscovery.parseServiceRecord("127.0.0.1", 8099, attrs, "StudyOnTV-x"))
        assertNull(MdnsDiscovery.parseServiceRecord("192.168.1.20", 80, attrs, "StudyOnTV-x"))

        val phone = MdnsDiscovery.parseServiceRecord(
            "10.0.0.8",
            8099,
            mapOf("tv" to "0".toByteArray(Charsets.UTF_8)),
            "StudyOnTV-pad"
        )
        assertNotNull(phone)
        assertFalse(phone!!.isTv)
        assertEquals("pad", phone.name)
    }

    @Test
    fun `buildServiceName strips unsafe characters`() {
        assertEquals("StudyOnTV-abc_123-Z", MdnsDiscovery.buildServiceName("abc_123-Z!@#"))
        assertEquals("StudyOnTV-node", MdnsDiscovery.buildServiceName("   "))
    }
}
