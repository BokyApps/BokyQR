package rocks.myburgh.bokyqr.scanner

import com.google.mlkit.vision.barcode.common.Barcode
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayBarcodeDecoderTest {

    @Test
    fun `maps every supported mlkit barcode format to CodeFormat`() {
        assertEquals(CodeFormat.QR_CODE, mapMlKitFormat(Barcode.FORMAT_QR_CODE))
        assertEquals(CodeFormat.AZTEC, mapMlKitFormat(Barcode.FORMAT_AZTEC))
        assertEquals(CodeFormat.DATA_MATRIX, mapMlKitFormat(Barcode.FORMAT_DATA_MATRIX))
        assertEquals(CodeFormat.PDF_417, mapMlKitFormat(Barcode.FORMAT_PDF417))
        assertEquals(CodeFormat.CODE_128, mapMlKitFormat(Barcode.FORMAT_CODE_128))
        assertEquals(CodeFormat.CODE_39, mapMlKitFormat(Barcode.FORMAT_CODE_39))
        assertEquals(CodeFormat.CODE_93, mapMlKitFormat(Barcode.FORMAT_CODE_93))
        assertEquals(CodeFormat.CODABAR, mapMlKitFormat(Barcode.FORMAT_CODABAR))
        assertEquals(CodeFormat.EAN_13, mapMlKitFormat(Barcode.FORMAT_EAN_13))
        assertEquals(CodeFormat.EAN_8, mapMlKitFormat(Barcode.FORMAT_EAN_8))
        assertEquals(CodeFormat.ITF, mapMlKitFormat(Barcode.FORMAT_ITF))
        assertEquals(CodeFormat.UPC_A, mapMlKitFormat(Barcode.FORMAT_UPC_A))
        assertEquals(CodeFormat.UPC_E, mapMlKitFormat(Barcode.FORMAT_UPC_E))
        assertEquals(CodeFormat.UNKNOWN, mapMlKitFormat(Barcode.FORMAT_UNKNOWN))
    }

    @Test
    fun `selectClosestToCenterIndex chooses barcode closest to frame center`() {
        val centers = listOf(
            100f to 100f,
            630f to 370f,
            1100f to 600f,
        )
        assertEquals(1, selectClosestToCenterIndex(centers, imageWidth = 1280, imageHeight = 720))
    }

    @Test
    fun `selectClosestToCenterIndex falls back cleanly when geometry is missing`() {
        assertEquals(0, selectClosestToCenterIndex(listOf(null, null), 1280, 720))
        assertEquals(-1, selectClosestToCenterIndex(emptyList(), 1280, 720))
    }
}
