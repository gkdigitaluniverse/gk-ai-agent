package com.gkhackter.aiagent.modules.knowledge

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineDocumentExtractorTest {

    private val grantedRoot = "content://com.android.externalstorage.documents/tree/primary%3AGKDocs"

    @Test
    fun safScopeGuard_allowsGrantedTreeAndBlocksFileOrUngrantedUris() {
        val guard = SafFolderScopeGuard(setOf(grantedRoot))
        assertTrue(guard.isAllowed("$grantedRoot/document/notes.docx"))
        assertFalse(guard.isAllowed("file:///sdcard/Download/secret.pdf"))
        assertFalse(guard.isAllowed("content://com.android.externalstorage.documents/tree/primary%3AOther/doc.pdf"))
    }

    @Test
    fun extractFromSaf_parsesNativeDocxIncludingDevanagariUnicode() = runBlocking {
        val docxBytes = buildMinimalDocx(
            "<w:document><w:body>" +
                "<w:p><w:r><w:t>Hello &amp; Welcome</w:t></w:r></w:p>" +
                "<w:p><w:r><w:t>जय श्री राम</w:t></w:r></w:p>" +
                "</w:body></w:document>"
        )
        val extractor = OfflineDocumentExtractor(
            scopeGuard = SafFolderScopeGuard(setOf(grantedRoot)),
            ocrBridge = FakeOcrBridge(),
            pdfBridge = FakePdfBridge("")
        )

        val result = extractor.extractFromSaf(
            SafDocumentInput(
                documentUri = "$grantedRoot/sample.docx",
                displayName = "sample.docx",
                mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                bytes = docxBytes
            )
        )

        assertTrue(result is ExtractionResult.Success)
        val ok = result as ExtractionResult.Success
        assertEquals(DocumentFormat.DOCX, ok.format)
        assertTrue(ok.text.contains("Hello & Welcome"))
        assertTrue(ok.text.contains("जय श्री राम"))
        assertFalse(ok.usedOcrFallback)
    }

    @Test
    fun extractFromSaf_pdfUsesNativeTextThenFallsBackToOfflineOcrWhenScanned() = runBlocking {
        val ocr = FakeOcrBridge(
            blocks = listOf(OcrBlock("Scanned invoice #42", OcrBounds(10, 20, 200, 60), 0.96f))
        )
        val scannedExtractor = OfflineDocumentExtractor(
            scopeGuard = SafFolderScopeGuard(setOf(grantedRoot)),
            ocrBridge = ocr,
            pdfBridge = FakePdfBridge("")
        )

        val scannedRes = scannedExtractor.extractFromSaf(
            SafDocumentInput(
                documentUri = "$grantedRoot/scan.pdf",
                displayName = "scan.pdf",
                mimeType = "application/pdf",
                bytes = byteArrayOf(0x25, 0x50, 0x44, 0x46)
            )
        ) as ExtractionResult.Success

        assertTrue(scannedRes.usedOcrFallback)
        assertEquals("Scanned invoice #42", scannedRes.text)
        assertEquals(1, scannedRes.ocrBlocks.size)

        val nativeExtractor = OfflineDocumentExtractor(
            scopeGuard = SafFolderScopeGuard(setOf(grantedRoot)),
            ocrBridge = ocr,
            pdfBridge = FakePdfBridge("Native PDF content")
        )
        val nativeRes = nativeExtractor.extractFromSaf(
            SafDocumentInput(
                documentUri = "$grantedRoot/native.pdf",
                displayName = "native.pdf",
                mimeType = "application/pdf",
                bytes = byteArrayOf(0x25, 0x50, 0x44, 0x46)
            )
        ) as ExtractionResult.Success

        assertFalse(nativeRes.usedOcrFallback)
        assertEquals("Native PDF content", nativeRes.text)
    }

    @Test
    fun extractFromSaf_blocksUngrantedUriAndSupportsCanvasOcrFallback() = runBlocking {
        val ocr = FakeOcrBridge(
            blocks = listOf(
                OcrBlock("Play", OcrBounds(400, 900, 680, 1020), 0.99f),
                OcrBlock("   ", null, 0.1f)
            )
        )
        val extractor = OfflineDocumentExtractor(
            scopeGuard = SafFolderScopeGuard(setOf(grantedRoot)),
            ocrBridge = ocr,
            pdfBridge = FakePdfBridge("")
        )

        val denied = extractor.extractFromSaf(
            SafDocumentInput("file:///etc/passwd", "passwd.txt", "text/plain", "x".toByteArray())
        )
        assertTrue(denied is ExtractionResult.Rejected)
        assertEquals("SAF_SCOPE_DENIED", (denied as ExtractionResult.Rejected).errorCode)

        val canvasBlocks = extractor.recognizeVisualFallbackBlocks(byteArrayOf(1, 2, 3))
        assertEquals(1, canvasBlocks.size)
        assertEquals("Play", canvasBlocks[0].text)
    }

    private fun buildMinimalDocx(documentXml: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(documentXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return out.toByteArray()
    }

    private class FakeOcrBridge(
        private val blocks: List<OcrBlock> = emptyList()
    ) : OfflineOcrV2Bridge {
        override suspend fun recognizeText(imageBytes: ByteArray): List<OcrBlock> = blocks
    }

    private class FakePdfBridge(
        private val text: String
    ) : PdfTextExtractorBridge {
        override suspend fun extractText(pdfBytes: ByteArray): String = text
    }
}
