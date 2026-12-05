package rocks.myburgh.bokyqr.scanner

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.ResultPoint
import com.google.zxing.common.BitMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FdroidBarcodeDecoderTest {

    private val decoder = ZxingBarcodeDecoder()
    private val writer = MultiFormatWriter()

    private fun renderGray(
        payload: String,
        format: BarcodeFormat,
        width: Int,
        height: Int,
        margin: Int = 24,
    ): GrayImage {
        val matrix: BitMatrix = writer.encode(payload, format, width, height)
        val totalW = matrix.width + margin * 2
        val totalH = matrix.height + margin * 2
        val gray = ByteArray(totalW * totalH) { 0xFF.toByte() }
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) {
                    gray[(y + margin) * totalW + (x + margin)] = 0x00
                }
            }
        }
        return GrayImage(gray, totalW, totalH)
    }

    @Test
    fun `decodes qr code and all supported 2d barcode formats`() {
        val cases = listOf(
            Triple(BarcodeFormat.QR_CODE, CodeFormat.QR_CODE, "https://example.com/qr"),
            Triple(BarcodeFormat.AZTEC, CodeFormat.AZTEC, "AZTEC-PAYLOAD-42"),
            Triple(BarcodeFormat.DATA_MATRIX, CodeFormat.DATA_MATRIX, "DM-1234567890"),
            Triple(BarcodeFormat.PDF_417, CodeFormat.PDF_417, "PDF417-SHIPPING-987654"),
        )
        for ((zxingFormat, expectedFormat, payload) in cases) {
            val width = if (zxingFormat == BarcodeFormat.PDF_417) 400 else 240
            val height = if (zxingFormat == BarcodeFormat.PDF_417) 160 else 240
            val img = renderGray(payload, zxingFormat, width, height)
            val decoded = decoder.decodeGray(img.data, img.width, img.height)
            assertNotNull("Expected decode for $zxingFormat", decoded)
            assertEquals("Payload mismatch for $zxingFormat", payload, decoded!!.payload)
            assertEquals("Format mismatch for $zxingFormat", expectedFormat, decoded.format)
            assertTrue("Expected overlay points for $zxingFormat", decoded.points.isNotEmpty())
        }
    }

    @Test
    fun `decodes all supported 1d barcode formats`() {
        val cases = listOf(
            Triple(BarcodeFormat.CODE_128, CodeFormat.CODE_128, "CODE128-TEST-01"),
            Triple(BarcodeFormat.CODE_39, CodeFormat.CODE_39, "CODE39-123"),
            Triple(BarcodeFormat.CODE_93, CodeFormat.CODE_93, "CODE93-TEST"),
            Triple(BarcodeFormat.CODABAR, CodeFormat.CODABAR, "A123456B"),
            Triple(BarcodeFormat.EAN_13, CodeFormat.EAN_13, "9780201379624"),
            Triple(BarcodeFormat.EAN_8, CodeFormat.EAN_8, "96385074"),
            Triple(BarcodeFormat.ITF, CodeFormat.ITF, "123456789012"),
            Triple(BarcodeFormat.UPC_A, CodeFormat.UPC_A, "012345678905"),
            Triple(BarcodeFormat.UPC_E, CodeFormat.UPC_E, "01234565"),
        )
        for ((zxingFormat, expectedFormat, payload) in cases) {
            val img = renderGray(payload, zxingFormat, width = 360, height = 120)
            val decoded = decoder.decodeGray(img.data, img.width, img.height)
            assertNotNull("Expected decode for $zxingFormat", decoded)
            // ZXing's CodaBarReader strips start/stop guard letters ('A'..'D') by default.
            val expectedPayload = if (zxingFormat == BarcodeFormat.CODABAR) "123456" else payload
            assertEquals("Payload mismatch for $zxingFormat", expectedPayload, decoded!!.payload)
            assertEquals("Format mismatch for $zxingFormat", expectedFormat, decoded.format)
            assertTrue("Expected overlay points for $zxingFormat", decoded.points.size >= 2)
        }
    }

    @Test
    fun `decodes vertically rotated 1d barcodes via GrayLuminanceSource rotation`() {
        val cases = listOf(
            Triple(BarcodeFormat.EAN_13, CodeFormat.EAN_13, "9780201379624"),
            Triple(BarcodeFormat.CODE_128, CodeFormat.CODE_128, "VERTICAL-BARCODE-99"),
        )
        for ((zxingFormat, expectedFormat, payload) in cases) {
            val horizontal = renderGray(payload, zxingFormat, width = 360, height = 120)
            val vertical = rotateGray(horizontal.data, horizontal.width, horizontal.height, 90)
            val decoded = decoder.decodeGray(vertical.data, vertical.width, vertical.height)
            assertNotNull("Expected vertical decode for $zxingFormat", decoded)
            assertEquals(payload, decoded!!.payload)
            assertEquals(expectedFormat, decoded.format)
            assertEquals(vertical.width, decoded.imageWidth)
            assertEquals(vertical.height, decoded.imageHeight)
            for ((x, y) in decoded.points) {
                assertTrue("x=$x out of bounds [0, ${vertical.width}]", x in 0f..vertical.width.toFloat())
                assertTrue("y=$y out of bounds [0, ${vertical.height}]", y in 0f..vertical.height.toFloat())
            }
        }
    }

    @Test
    fun `reader resets cleanly between empty frames and different formats`() {
        val blank = ByteArray(200 * 200) { 0xFF.toByte() }
        assertNull(decoder.decodeGray(blank, 200, 200))

        val ean = renderGray("9780201379624", BarcodeFormat.EAN_13, 360, 120)
        assertEquals("9780201379624", decoder.decodeGray(ean.data, ean.width, ean.height)?.payload)

        assertNull(decoder.decodeGray(blank, 200, 200))

        val qr = renderGray("https://example.com/", BarcodeFormat.QR_CODE, 240, 240)
        val qrDecoded = decoder.decodeGray(qr.data, qr.width, qr.height)
        assertEquals("https://example.com/", qrDecoded?.payload)
        assertEquals(CodeFormat.QR_CODE, qrDecoded?.format)
    }

    @Test
    fun `normalizeResultPoints drops nulls and boxes pdf417 points clockwise`() {
        val raw = arrayOf<ResultPoint?>(
            ResultPoint(10f, 20f),
            null,
            ResultPoint(10f, 80f),
            ResultPoint(200f, 20f),
            ResultPoint(200f, 80f),
            null,
        )
        val normalized = normalizeResultPoints(raw, CodeFormat.PDF_417)
        assertEquals(
            listOf(
                10f to 20f,
                200f to 20f,
                200f to 80f,
                10f to 80f,
            ),
            normalized,
        )
    }

    @Test
    fun `argbToLuminance composites transparent pixels over white`() {
        val pixels = intArrayOf(
            0xFF000000.toInt(), // opaque black -> 0
            0xFFFFFFFF.toInt(), // opaque white -> 255
            0x00000000, // fully transparent black -> 255 (white background)
        )
        val lum = argbToLuminance(pixels)
        assertEquals(0, lum[0].toInt() and 0xFF)
        assertEquals(255, lum[1].toInt() and 0xFF)
        assertEquals(255, lum[2].toInt() and 0xFF)
    }

    @Test
    fun `decodes inverted white-on-black qr and 1d barcodes`() {
        val qr = renderGray("https://example.com/dark", BarcodeFormat.QR_CODE, 240, 240)
        val invertedQr = ByteArray(qr.data.size) { i -> (255 - (qr.data[i].toInt() and 0xFF)).toByte() }
        val decodedQr = decoder.decodeGray(invertedQr, qr.width, qr.height)
        assertNotNull("Expected inverted QR decode", decodedQr)
        assertEquals("https://example.com/dark", decodedQr!!.payload)
        assertEquals(CodeFormat.QR_CODE, decodedQr.format)

        val code128 = renderGray("INVERTED-128", BarcodeFormat.CODE_128, 360, 120)
        val inverted128 = ByteArray(code128.data.size) { i -> (255 - (code128.data[i].toInt() and 0xFF)).toByte() }
        val decoded128 = decoder.decodeGray(inverted128, code128.width, code128.height)
        assertNotNull("Expected inverted Code 128 decode", decoded128)
        assertEquals("INVERTED-128", decoded128!!.payload)
        assertEquals(CodeFormat.CODE_128, decoded128.format)
    }

    @Test
    fun `rotateGrayInto reuses destination buffer and matches rotateGray`() {
        val src = byteArrayOf(1, 2, 3, 4, 5, 6)
        val dst = ByteArray(6)
        for (deg in listOf(90, 180, 270)) {
            val expected = rotateGray(src, 3, 2, deg)
            val actual = rotateGrayInto(src, dst, 3, 2, deg)
            assertEquals(expected.width, actual.width)
            assertEquals(expected.height, actual.height)
            assertTrue(expected.data.contentEquals(actual.data))
        }
    }
}
