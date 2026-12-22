package com.gkhackter.aiagent.modules.knowledge

import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Module F — Offline ML Kit OCR v2 + Native PDF/DOCX Extractor (Step 41).
 *
 * Security & architecture guarantees:
 * 1. Strictly scoped to user-granted SAF document trees (`ACTION_OPEN_DOCUMENT_TREE`).
 *    Never scans ungranted storage or arbitrary `file://` paths.
 * 2. Native zero-bloat DOCX extraction via `ZipInputStream` (`word/document.xml`) with
 *    full UTF-8 / Devanagari Unicode preservation.
 * 3. Shared [OfflineOcrV2Bridge] serves both scanned PDFs in Module F and Canvas/Unity
 *    visual fallback taps in Module A.
 */
object ExtractorLimits {
    const val MAX_DOC_BYTES = 25L * 1024L * 1024L
    const val MAX_EXTRACTED_CHARS = 250_000
}

enum class DocumentFormat {
    PDF,
    DOCX,
    PLAIN_TEXT,
    IMAGE,
    UNSUPPORTED
}

data class OcrBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class OcrBlock(
    val text: String,
    val bounds: OcrBounds? = null,
    val confidence: Float = 1.0f
)

data class SafDocumentInput(
    val documentUri: String,
    val displayName: String,
    val mimeType: String,
    val bytes: ByteArray
)

sealed interface ExtractionResult {
    data class Success(
        val documentUri: String,
        val format: DocumentFormat,
        val text: String,
        val ocrBlocks: List<OcrBlock> = emptyList(),
        val charCount: Int = text.length,
        val usedOcrFallback: Boolean = false
    ) : ExtractionResult

    data class Rejected(
        val errorCode: String,
        val reason: String
    ) : ExtractionResult
}

/**
 * Ensures Module F reads strictly inside user-granted `ACTION_OPEN_DOCUMENT_TREE` SAF roots.
 */
class SafFolderScopeGuard(
    private val grantedTreeUris: Set<String>
) {
    fun isAllowed(documentUri: String): Boolean {
        val clean = documentUri.trim()
        if (!clean.startsWith("content://")) return false
        if (grantedTreeUris.isEmpty()) return false
        return grantedTreeUris.any { root ->
            val cleanRoot = root.trim().trimEnd('/')
            cleanRoot.startsWith("content://") &&
                (clean == cleanRoot || clean.startsWith("$cleanRoot/") || clean.startsWith("$cleanRoot%2F"))
        }
    }
}

/**
 * Offline ML Kit Text Recognition v2 boundary (shared with Module A Canvas/Unity fallback).
 */
interface OfflineOcrV2Bridge {
    suspend fun recognizeText(imageBytes: ByteArray): List<OcrBlock>
}

/**
 * Native Android PDF text extractor boundary (PDFRenderer / PdfBox on device, fake in JVM tests).
 */
interface PdfTextExtractorBridge {
    suspend fun extractText(pdfBytes: ByteArray): String
}

/**
 * Zero-dependency DOCX XML text extractor (`word/document.xml`).
 */
object NativeDocxTextExtractor {
    private val paragraphEndRegex = Regex("</w:p>")
    private val tagRegex = Regex("<[^>]+>")
    private val multiBlankLines = Regex("\\n{3,}")

    fun extract(docxBytes: ByteArray): String? {
        if (docxBytes.isEmpty()) return null
        var documentXml: String? = null
        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    documentXml = zis.readBytes().toString(Charsets.UTF_8)
                    break
                }
                entry = zis.nextEntry
            }
        }
        val xml = documentXml ?: return null
        val withBreaks = paragraphEndRegex.replace(xml, "\n")
        val stripped = tagRegex.replace(withBreaks, "")
        return decodeBasicEntities(stripped)
            .replace(multiBlankLines, "\n\n")
            .trim()
    }

    private fun decodeBasicEntities(raw: String): String =
        raw.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
}

class OfflineDocumentExtractor(
    private val scopeGuard: SafFolderScopeGuard,
    private val ocrBridge: OfflineOcrV2Bridge,
    private val pdfBridge: PdfTextExtractorBridge
) {

    fun detectFormat(displayName: String, mimeType: String): DocumentFormat {
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
        val mime = mimeType.lowercase(Locale.US)
        return when {
            ext == "pdf" || mime == "application/pdf" -> DocumentFormat.PDF
            ext == "docx" || mime.contains("wordprocessingml.document") -> DocumentFormat.DOCX
            ext in setOf("txt", "md", "csv") || mime.startsWith("text/") -> DocumentFormat.PLAIN_TEXT
            ext in setOf("png", "jpg", "jpeg", "webp") || mime.startsWith("image/") -> DocumentFormat.IMAGE
            else -> DocumentFormat.UNSUPPORTED
        }
    }

    suspend fun extractFromSaf(input: SafDocumentInput): ExtractionResult {
        if (!scopeGuard.isAllowed(input.documentUri)) {
            return ExtractionResult.Rejected(
                errorCode = "SAF_SCOPE_DENIED",
                reason = "Document URI is outside user-granted ACTION_OPEN_DOCUMENT_TREE folders."
            )
        }
        if (input.bytes.isEmpty()) {
            return ExtractionResult.Rejected("EMPTY_FILE", "Document byte buffer is empty.")
        }
        if (input.bytes.size.toLong() > ExtractorLimits.MAX_DOC_BYTES) {
            return ExtractionResult.Rejected(
                errorCode = "FILE_TOO_LARGE",
                reason = "Document exceeds ${ExtractorLimits.MAX_DOC_BYTES} byte limit."
            )
        }

        val format = detectFormat(input.displayName, input.mimeType)
        return when (format) {
            DocumentFormat.PLAIN_TEXT -> {
                val text = cap(input.bytes.toString(Charsets.UTF_8).trim())
                ExtractionResult.Success(input.documentUri, format, text)
            }

            DocumentFormat.DOCX -> {
                val text = NativeDocxTextExtractor.extract(input.bytes)
                    ?: return ExtractionResult.Rejected("DOCX_PARSE_FAILED", "Missing word/document.xml in DOCX archive.")
                ExtractionResult.Success(input.documentUri, format, cap(text))
            }

            DocumentFormat.PDF -> {
                val nativeText = runCatching { pdfBridge.extractText(input.bytes).trim() }.getOrDefault("")
                if (nativeText.isNotEmpty()) {
                    ExtractionResult.Success(input.documentUri, format, cap(nativeText), usedOcrFallback = false)
                } else {
                    val blocks = ocrBridge.recognizeText(input.bytes)
                    val ocrText = blocks.joinToString("\n") { it.text.trim() }.trim()
                    ExtractionResult.Success(
                        documentUri = input.documentUri,
                        format = format,
                        text = cap(ocrText),
                        ocrBlocks = blocks,
                        usedOcrFallback = true
                    )
                }
            }

            DocumentFormat.IMAGE -> {
                val blocks = ocrBridge.recognizeText(input.bytes)
                val ocrText = blocks.joinToString("\n") { it.text.trim() }.trim()
                ExtractionResult.Success(
                    documentUri = input.documentUri,
                    format = format,
                    text = cap(ocrText),
                    ocrBlocks = blocks,
                    usedOcrFallback = true
                )
            }

            DocumentFormat.UNSUPPORTED -> ExtractionResult.Rejected(
                errorCode = "UNSUPPORTED_FORMAT",
                reason = "Unsupported file format: ${input.displayName} (${input.mimeType})"
            )
        }
    }

    /**
     * Shared entry point for Module A Canvas/Unity visual fallback taps.
     */
    suspend fun recognizeVisualFallbackBlocks(imageBytes: ByteArray): List<OcrBlock> {
        if (imageBytes.isEmpty()) return emptyList()
        return ocrBridge.recognizeText(imageBytes)
            .filter { it.text.isNotBlank() }
    }

    private fun cap(text: String): String =
        if (text.length > ExtractorLimits.MAX_EXTRACTED_CHARS) {
            text.take(ExtractorLimits.MAX_EXTRACTED_CHARS)
        } else {
            text
        }
}
