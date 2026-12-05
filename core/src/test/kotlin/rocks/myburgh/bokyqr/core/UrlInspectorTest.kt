package rocks.myburgh.bokyqr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlInspectorTest {

    private fun inspect(raw: String): UrlSecurityInfo {
        val decision = PayloadPolicy.classify(raw) as ScanDecision.OpenableUrl
        return UrlInspector.inspect(decision)
    }

    @Test
    fun `detects cleartext http vs https`() {
        assertTrue(inspect("http://example.com/login").isCleartextHttp)
        assertTrue(inspect("HTTP://example.com/").isCleartextHttp)
        assertFalse(inspect("https://example.com/login").isCleartextHttp)
    }

    @Test
    fun `highlights registrable domain and exposes spoofing subdomain prefix`() {
        val spoofed = inspect("https://accounts.google.com.evil.co/signin")
        assertEquals("evil.co", spoofed.registrableDomain)
        assertEquals("accounts.google.com", spoofed.subdomainPrefix)

        val apex = inspect("https://example.org/path")
        assertEquals("example.org", apex.registrableDomain)
        assertNull(apex.subdomainPrefix)

        val multiPart = inspect("https://login.sub.bbc.co.uk/auth")
        assertEquals("bbc.co.uk", multiPart.registrableDomain)
        assertEquals("login.sub", multiPart.subdomainPrefix)
    }

    @Test
    fun `handles public ipv4 and ipv6 literals without splitting`() {
        val v4 = inspect("https://93.184.216.34/page")
        assertEquals("93.184.216.34", v4.registrableDomain)
        assertNull(v4.subdomainPrefix)

        val v6 = inspect("http://[2001:db8::1]:8080/x")
        assertEquals("[2001:db8::1]", v6.registrableDomain)
        assertNull(v6.subdomainPrefix)
    }

    @Test
    fun `flags known url shorteners with or without www`() {
        val bitly = inspect("https://bit.ly/3abcXYZ")
        assertTrue(bitly.isShortener)
        assertEquals("bit.ly", bitly.shortenerHost)

        val tiny = inspect("https://www.tinyurl.com/demo")
        assertTrue(tiny.isShortener)
        assertEquals("tinyurl.com", tiny.shortenerHost)

        val qrco = inspect("https://qrco.de/bdxyz")
        assertTrue(qrco.isShortener)
        assertEquals("qrco.de", qrco.shortenerHost)

        assertFalse(inspect("https://example.com/bit.ly").isShortener)
    }

    @Test
    fun `strips tracking parameters while keeping functional query params and fragment`() {
        val info = inspect("https://example.com/item?utm_source=qr&id=42&fbclid=abc123&sort=asc#details")
        assertEquals("https://example.com/item?id=42&sort=asc#details", info.cleanedUrl)
        assertEquals(listOf("utm_source", "fbclid"), info.strippedParams)
    }

    @Test
    fun `strips all query params cleanly when only trackers are present`() {
        val info = inspect("https://example.com/promo?utm_medium=poster&gclid=xyz")
        assertEquals("https://example.com/promo", info.cleanedUrl)
        assertEquals(listOf("utm_medium", "gclid"), info.strippedParams)
    }

    @Test
    fun `cleanedUrl is null when no tracking parameters exist`() {
        val info = inspect("https://example.com/search?q=bokyqr&page=2")
        assertNull(info.cleanedUrl)
        assertTrue(info.strippedParams.isEmpty())
    }
}
