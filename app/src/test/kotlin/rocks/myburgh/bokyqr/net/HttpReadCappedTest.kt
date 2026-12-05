package rocks.myburgh.bokyqr.net

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class HttpReadCappedTest {

    @Test
    fun `handles null and empty streams`() {
        assertEquals("", Http.readCapped(null))
        assertEquals("", Http.readCapped(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun `reads small json payload completely`() {
        val payload = """{"status":"ok","count":42}"""
        val result = Http.readCapped(ByteArrayInputStream(payload.toByteArray(Charsets.UTF_8)))
        assertEquals(payload, result)
    }

    @Test
    fun `reads body at exact MAX_BODY_BYTES cap`() {
        val data = ByteArray(Http.MAX_BODY_BYTES) { 'a'.code.toByte() }
        val result = Http.readCapped(ByteArrayInputStream(data))
        assertEquals(Http.MAX_BODY_BYTES, result.length)
    }

    @Test(expected = IOException::class)
    fun `throws IOException when body exceeds MAX_BODY_BYTES by one byte`() {
        val data = ByteArray(Http.MAX_BODY_BYTES + 1) { 'a'.code.toByte() }
        Http.readCapped(ByteArrayInputStream(data))
    }
}
