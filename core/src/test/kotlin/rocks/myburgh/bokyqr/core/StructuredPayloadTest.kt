package rocks.myburgh.bokyqr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuredPayloadTest {

    @Test
    fun `parses wifi qr with escaped delimiters and hidden flag`() {
        val raw = "WIFI:T:WPA;S:My\\;Net\\:work;P:p\\;a\\\\ss\\,word;H:true;;"
        val parsed = StructuredPayloadParser.parse(raw) as StructuredPayload.Wifi
        assertEquals("My;Net:work", parsed.ssid)
        assertEquals("WPA", parsed.security)
        assertEquals("p;a\\ss,word", parsed.password)
        assertTrue(parsed.hidden)
    }

    @Test
    fun `wifi formatter round-trips cleanly through parser`() {
        val encoded = WifiQrFormatter.format(
            ssid = "Office;Guest:5G",
            security = WifiSecurity.WPA,
            password = "sec\\ret;123",
            hidden = true,
        )
        val parsed = StructuredPayloadParser.parse(encoded) as StructuredPayload.Wifi
        assertEquals("Office;Guest:5G", parsed.ssid)
        assertEquals("WPA", parsed.security)
        assertEquals("sec\\ret;123", parsed.password)
        assertTrue(parsed.hidden)

        val openEncoded = WifiQrFormatter.format("Cafe", WifiSecurity.NOPASS, "ignored", hidden = false)
        val openParsed = StructuredPayloadParser.parse(openEncoded) as StructuredPayload.Wifi
        assertEquals("Cafe", openParsed.ssid)
        assertEquals("nopass", openParsed.security)
        assertNull(openParsed.password)
    }

    @Test
    fun `parses vcard with folded lines and escaped newlines`() {
        val raw = """
            BEGIN:VCARD
            VERSION:3.0
            FN:Ada Lovelace
            ORG:Analytical Engine\; Ltd
            TITLE:Chief Mathematician
            TEL;TYPE=CELL:+1-555-0100
            EMAIL:ada@example.org
            URL:https://example.org
            NOTE:Line 1\nLine 2
             continued
            END:VCARD
        """.trimIndent()
        val parsed = StructuredPayloadParser.parse(raw) as StructuredPayload.Contact
        assertEquals("Ada Lovelace", parsed.name)
        assertEquals("Analytical Engine; Ltd", parsed.org)
        assertEquals("Chief Mathematician", parsed.title)
        assertEquals(listOf("+1-555-0100"), parsed.phones)
        assertEquals(listOf("ada@example.org"), parsed.emails)
        assertEquals(listOf("https://example.org"), parsed.urls)
        assertEquals("Line 1\nLine 2continued", parsed.note)
    }

    @Test
    fun `parses mecard`() {
        val raw = "MECARD:N:Doe,Jane;ORG:Acme;TEL:5551234;EMAIL:jane@example.com;NOTE:VIP;;"
        val parsed = StructuredPayloadParser.parse(raw) as StructuredPayload.Contact
        assertEquals("Jane Doe", parsed.name)
        assertEquals("Acme", parsed.org)
        assertEquals(listOf("5551234"), parsed.phones)
        assertEquals(listOf("jane@example.com"), parsed.emails)
        assertEquals("VIP", parsed.note)
    }

    @Test
    fun `parses otpauth uri safely`() {
        val raw = "otpauth://totp/Example%3Aalice%40example.com?secret=JBSWY3DPEHPK3PXP&issuer=Example&algorithm=SHA256&digits=6&period=30"
        val parsed = StructuredPayloadParser.parse(raw) as StructuredPayload.OtpAuth
        assertEquals("TOTP", parsed.otpType)
        assertEquals("Example:alice@example.com", parsed.label)
        assertEquals("Example", parsed.issuer)
        assertEquals("JBSWY3DPEHPK3PXP", parsed.secret)
        assertEquals("SHA256", parsed.algorithm)
        assertEquals("6", parsed.digits)
        assertEquals("30", parsed.period)
    }

    @Test
    fun `parses mailto matmsg tel sms and geo`() {
        val mailto = StructuredPayloadParser.parse("mailto:hi@example.com?subject=Hello%20World&body=Test%25100") as StructuredPayload.Email
        assertEquals("hi@example.com", mailto.to)
        assertEquals("Hello World", mailto.subject)
        assertEquals("Test%100", mailto.body)

        val matmsg = StructuredPayloadParser.parse("MATMSG:TO:a@b.c;SUB:Hi;BODY:Body;;") as StructuredPayload.Email
        assertEquals("a@b.c", matmsg.to)
        assertEquals("Hi", matmsg.subject)
        assertEquals("Body", matmsg.body)

        val phone = StructuredPayloadParser.parse("tel:+15551234567") as StructuredPayload.Phone
        assertEquals("+15551234567", phone.number)

        val sms = StructuredPayloadParser.parse("SMSTO:+15550001:Hello there") as StructuredPayload.Sms
        assertEquals("+15550001", sms.number)
        assertEquals("Hello there", sms.message)

        val geo = StructuredPayloadParser.parse("geo:37.7749,-122.4194?q=San%20Francisco") as StructuredPayload.Geo
        assertEquals("37.7749", geo.latitude)
        assertEquals("-122.4194", geo.longitude)
        assertEquals("San Francisco", geo.query)
    }

    @Test
    fun `returns null for plain text or malformed structured prefixes`() {
        assertNull(StructuredPayloadParser.parse("just some plain text"))
        assertNull(StructuredPayloadParser.parse("WIFI:T:WPA;;"))
        assertNull(StructuredPayloadParser.parse("geo:not-a-coord,bad"))
        assertNull(StructuredPayloadParser.parse("otpauth://totp/"))
    }
}
