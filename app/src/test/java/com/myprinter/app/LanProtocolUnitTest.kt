package com.myprinter.app

import com.myprinter.app.network.WifiNetworkHelper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanProtocolUnitTest {

    @Test
    fun lanHostValidation_acceptsPrivateSubnetsAndMdns_rejectsPublicDomains() {
        assertTrue(WifiNetworkHelper.isLanHost("192.168.1.45"))
        assertTrue(WifiNetworkHelper.isLanHost("10.0.0.12"))
        assertTrue(WifiNetworkHelper.isLanHost("172.20.5.9"))
        assertTrue(WifiNetworkHelper.isLanHost("169.254.10.22"))
        assertTrue(WifiNetworkHelper.isLanHost("HP1262EC.local"))
        assertFalse(WifiNetworkHelper.isLanHost("8.8.8.8"))
        assertFalse(WifiNetworkHelper.isLanHost("example.com"))
    }
}
