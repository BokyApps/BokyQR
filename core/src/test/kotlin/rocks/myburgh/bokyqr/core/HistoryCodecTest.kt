package rocks.myburgh.bokyqr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryCodecTest {

    @Test
    fun `round-trips records containing quotes newlines backslashes and control characters`() {
        val records = listOf(
            HistoryRecord("https://example.com/?q=\"hi\"\nnext\t\\end\u0007", "QR_CODE", 1_700_000_000_000L),
            HistoryRecord("9780201379624", "EAN_13", 1_699_999_999_000L),
            HistoryRecord("日本語テスト 🚀", "DATA_MATRIX", 1_699_999_998_000L),
        )
        val encoded = HistoryCodec.encode(records)
        assertEquals(records, HistoryCodec.decode(encoded))
    }

    @Test
    fun `decode returns empty list on blank or corrupt json`() {
        assertTrue(HistoryCodec.decode("").isEmpty())
        assertTrue(HistoryCodec.decode("not json").isEmpty())
        assertTrue(HistoryCodec.decode("[{\"p\":\"abc\"}]").isEmpty())
        assertTrue(HistoryCodec.decode("[{\"p\":\"abc\",\"f\":\"QR_CODE\",\"t\":123}").isEmpty())
    }

    @Test
    fun `appendRecord refreshes immediate top duplicate and enforces maxItems cap`() {
        val first = HistoryRecord("https://a.example", "QR_CODE", 10L)
        val updated = HistoryRecord("https://a.example", "QR_CODE", 20L)
        val afterDup = HistoryCodec.appendRecord(listOf(first), updated, maxItems = 100)
        assertEquals(listOf(updated), afterDup)

        var list = emptyList<HistoryRecord>()
        for (i in 1..110) {
            list = HistoryCodec.appendRecord(list, HistoryRecord("item-$i", "CODE_128", i.toLong()), maxItems = 100)
        }
        assertEquals(100, list.size)
        assertEquals("item-110", list.first().payload)
        assertEquals("item-11", list.last().payload)
    }

    @Test
    fun `formatBatchCsv escapes commas quotes and newlines per RFC 4180`() {
        val csv = HistoryCodec.formatBatchCsv(
            listOf(
                "EAN-13" to "9780201379624",
                "QR code" to "hello, \"world\"\nline2",
            ),
        )
        assertEquals(
            "format,payload\nEAN-13,9780201379624\nQR code,\"hello, \"\"world\"\"\nline2\"\n",
            csv,
        )
    }
}
