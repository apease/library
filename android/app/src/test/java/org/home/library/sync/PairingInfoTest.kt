package org.home.library.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingInfoTest {
    @Test
    fun parsesDesktopPairingText() {
        val info = PairingInfo.parse(" libsync://192.168.1.5:8765/?token=a%2Fb%2Bc&server=srv-1 ")!!
        assertEquals(PairingInfo("192.168.1.5", 8765, "a/b+c", "srv-1"), info)
        assertEquals("http://192.168.1.5:8765", info.baseUrl)
    }

    @Test
    fun ipv6HostIsBracketed() {
        assertEquals("http://[fe80::1]:8765", PairingInfo.parse("libsync://[fe80::1]:8765/?token=t&server=s")!!.baseUrl)
    }

    @Test
    fun rejectsOtherText() {
        for (text in listOf("", "hello", "https://x:1/?token=t&server=s", "libsync://host/?token=t&server=s", "libsync://h:1/?token=t", "libsync://h:1/?server=s")) {
            assertNull(text, PairingInfo.parse(text))
        }
    }
}
