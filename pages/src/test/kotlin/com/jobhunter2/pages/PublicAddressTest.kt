package com.jobhunter2.pages

import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Spec 002, FR-6. */
class PublicAddressTest {
    @Test
    fun internalAddressesAreNotPublic() {
        val internal =
            listOf(
                "0.0.0.0",
                "10.0.0.1",
                "100.64.0.1",
                "127.0.0.1",
                "127.255.255.254",
                "169.254.169.254",
                "172.16.0.1",
                "172.31.255.255",
                "192.168.1.1",
                "198.18.0.1",
                "224.0.0.1",
                "240.0.0.1",
                "255.255.255.255",
                "::",
                "::1",
                "::ffff:10.0.0.1",
                "::10.0.0.1",
                "64:ff9b::a00:1",
                "fc00::1",
                "fd12:3456::1",
                "fe80::1",
                "fec0::1",
                "ff02::1",
                "2001::1",
                "2001:db8::1",
                "2002:a00:1::1",
            )
        for (address in internal) assertFalse(InetAddress.getByName(address).isPublic(), address)
    }

    @Test
    fun otherAddressesArePublic() {
        val public =
            listOf("1.1.1.1", "9.255.255.255", "11.0.0.0", "172.15.0.1", "172.32.0.1", "192.167.1.1", "223.1.1.1")
        for (address in public + "2606:4700::1111" + "2a00:1450::1") {
            assertTrue(
                InetAddress.getByName(address).isPublic(),
                address,
            )
        }
    }
}
