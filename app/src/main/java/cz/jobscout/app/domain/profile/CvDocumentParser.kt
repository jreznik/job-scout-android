package cz.jobscout.app.domain.profile

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

/**
 * 100% offline, zero-dependency document text extractor for CV files:
 * - TXT (UTF-8)
 * - DOCX (pure JDK ZipInputStream reading word/document.xml)
 * - PDF (pure-Kotlin stream + FlateDecode + BT/ET Tj/TJ text extractor)
 */
object CvDocumentParser {

    private const val MAX_FILE_BYTES = 8 * 1024 * 1024 // 8 MB safety cap
    private const val MAX_TEXT_CHARS = 24_000

    enum class DocType { TXT, DOCX, PDF, UNKNOWN }

    fun detectType(fileName: String?, mimeType: String?, headerBytes: ByteArray): DocType {
        val lowerName = fileName.orEmpty().lowercase()
        val lowerMime = mimeType.orEmpty().lowercase()
        return when {
            lowerName.endsWith(".docx") || lowerMime.contains("wordprocessingml") -> DocType.DOCX
            lowerName.endsWith(".pdf") || lowerMime.contains("pdf") -> DocType.PDF
            lowerName.endsWith(".txt") || lowerMime.startsWith("text/") -> DocType.TXT
            headerBytes.size >= 4 &&
                headerBytes[0] == '%'.code.toByte() &&
                headerBytes[1] == 'P'.code.toByte() &&
                headerBytes[2] == 'D'.code.toByte() &&
                headerBytes[3] == 'F'.code.toByte() -> DocType.PDF
            headerBytes.size >= 2 &&
                headerBytes[0] == 'P'.code.toByte() &&
                headerBytes[1] == 'K'.code.toByte() -> DocType.DOCX
            else -> DocType.UNKNOWN
        }
    }

    fun extractText(input: InputStream, fileName: String? = null, mimeType: String? = null): String {
        val bytes = readBounded(input, MAX_FILE_BYTES)
        if (bytes.isEmpty()) return ""
        return extractText(bytes, fileName, mimeType)
    }

    fun extractText(bytes: ByteArray, fileName: String? = null, mimeType: String? = null): String {
        if (bytes.isEmpty()) return ""
        val type = detectType(fileName, mimeType, bytes)
        val raw = when (type) {
            DocType.TXT -> String(bytes, StandardCharsets.UTF_8)
            DocType.DOCX -> extractDocx(bytes)
            DocType.PDF -> extractPdf(bytes)
            DocType.UNKNOWN -> String(bytes, StandardCharsets.UTF_8)
        }
        return cleanExtractedText(raw).take(MAX_TEXT_CHARS)
    }

    internal fun extractDocx(bytes: ByteArray): String {
        val xmlParts = mutableListOf<String>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.lowercase()
                    if (!entry.isDirectory && (name == "word/document.xml" || name.startsWith("word/header") || name.startsWith("word/footer"))) {
                        val content = readBounded(zis, 4 * 1024 * 1024)
                        xmlParts += String(content, StandardCharsets.UTF_8)
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        if (xmlParts.isEmpty()) return ""
        val out = StringBuilder()
        for (xml in xmlParts) {
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            val paragraphs = doc.select("w|p, p")
            if (paragraphs.isNotEmpty()) {
                for (p in paragraphs) {
                    val line = p.text().trim()
                    if (line.isNotEmpty()) {
                        out.append(line).append('\n')
                    }
                }
            } else {
                out.append(doc.text()).append('\n')
            }
        }
        return out.toString()
    }

    internal fun extractPdf(bytes: ByteArray): String {
        val latin = String(bytes, Charsets.ISO_8859_1)
        val extracted = StringBuilder()

        var searchPos = 0
        var streamsProcessed = 0
        while (searchPos < latin.length && streamsProcessed < 200) {
            val streamIdx = latin.indexOf("stream", searchPos)
            if (streamIdx < 0) break
            var dataStart = streamIdx + 6
            if (dataStart < bytes.size && bytes[dataStart] == '\r'.code.toByte()) dataStart++
            if (dataStart < bytes.size && bytes[dataStart] == '\n'.code.toByte()) dataStart++
            val endIdx = latin.indexOf("endstream", dataStart)
            if (endIdx < 0) break

            val headerWindowStart = (streamIdx - 320).coerceAtLeast(0)
            val dictHeader = latin.substring(headerWindowStart, streamIdx)
            val isFlate = dictHeader.contains("FlateDecode", ignoreCase = true)

            val rawSlice = bytes.copyOfRange(dataStart, endIdx.coerceAtMost(bytes.size))
            val contentBytes = if (isFlate) inflateQuietly(rawSlice) ?: rawSlice else rawSlice
            val contentStr = String(contentBytes, Charsets.ISO_8859_1)

            if (contentStr.contains("Tj") || contentStr.contains("TJ") || contentStr.contains("BT")) {
                extractPdfTextOperators(contentStr, extracted)
            }
            streamsProcessed++
            searchPos = endIdx + 9
        }

        if (extracted.length < 30 && (latin.contains("Tj") || latin.contains("TJ"))) {
            extractPdfTextOperators(latin, extracted)
        }

        return extracted.toString()
    }

    private fun extractPdfTextOperators(content: String, out: StringBuilder) {
        val tjRegex = Regex("""\(([^()\\]*(?:\\.[^()\\]*)*)\)\s*Tj""")
        for (m in tjRegex.findAll(content)) {
            val decoded = decodePdfLiteral(m.groupValues[1])
            if (decoded.isNotBlank()) {
                out.append(decoded).append(' ')
            }
        }
        val tjArrayRegex = Regex("""\[(.*?)]\s*TJ""", RegexOption.DOT_MATCHES_ALL)
        val innerStrRegex = Regex("""\(([^()\\]*(?:\\.[^()\\]*)*)\)|<([0-9A-Fa-f]{4,})>""")
        for (arrMatch in tjArrayRegex.findAll(content)) {
            val inner = arrMatch.groupValues[1]
            val lineSb = StringBuilder()
            for (part in innerStrRegex.findAll(inner)) {
                val lit = part.groupValues[1]
                val hex = part.groupValues[2]
                if (lit.isNotEmpty()) {
                    lineSb.append(decodePdfLiteral(lit))
                } else if (hex.isNotEmpty()) {
                    lineSb.append(decodePdfHex(hex))
                }
            }
            if (lineSb.isNotBlank()) {
                out.append(lineSb).append('\n')
            }
        }
    }

    private fun decodePdfLiteral(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                val next = raw[i + 1]
                when (next) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\n'); i += 2 }
                    't' -> { sb.append(' '); i += 2 }
                    '(', ')', '\\' -> { sb.append(next); i += 2 }
                    in '0'..'7' -> {
                        val oct = raw.substring(i + 1, (i + 4).coerceAtMost(raw.length))
                            .takeWhile { it in '0'..'7' }
                        val code = oct.toIntOrNull(8)
                        if (code != null && code in 32..255) sb.append(code.toChar())
                        i += 1 + oct.length
                    }
                    else -> { sb.append(next); i += 2 }
                }
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun decodePdfHex(hex: String): String {
        if (hex.length % 2 != 0) return ""
        val bytes = ByteArray(hex.length / 2)
        for (i in bytes.indices) {
            bytes[i] = hex.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
        }
        return if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        } else {
            String(bytes, StandardCharsets.UTF_8)
        }
    }

    private fun inflateQuietly(input: ByteArray): ByteArray? {
        if (input.isEmpty()) return null
        val inflater = Inflater()
        return try {
            inflater.setInput(input)
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (!inflater.finished() && total < 2 * 1024 * 1024) {
                val n = inflater.inflate(buf)
                if (n <= 0) break
                baos.write(buf, 0, n)
                total += n
            }
            if (total > 0) baos.toByteArray() else null
        } catch (_: Throwable) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            baos.write(buf, 0, read)
            total += read
        }
        return baos.toByteArray()
    }

    private fun cleanExtractedText(raw: String): String =
        raw.replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("""[^\p{L}\p{N}\p{P}\p{Zs}\n+#/@]"""), " ")
            .lines()
            .map { it.trim().replace(Regex("""[ \t]+"""), " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
}
