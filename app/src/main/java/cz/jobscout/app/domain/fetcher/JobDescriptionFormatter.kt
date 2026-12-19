package cz.jobscout.app.domain.fetcher

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Cleans and reflows full job descriptions extracted from portal HTML / JSON-LD.
 *
 * Key guarantees:
 * - Only true block HTML tags emit paragraph breaks; inline tags (strong/b/em/i/span/a/u) NEVER split sentences.
 * - Broken mid-sentence line breaks (e.g. from Prace.cz inline tags or hard-wrapped text) are reflowed cleanly.
 * - Bullets are normalized to "• " with single-newline spacing.
 * - Preview truncation always cuts at a clean word/sentence boundary.
 */
object JobDescriptionFormatter {

    private val BLOCK_TAGS = setOf(
        "p", "div", "h1", "h2", "h3", "h4", "h5", "h6",
        "section", "article", "ul", "ol", "table", "tr", "blockquote", "header", "footer"
    )

    private val TERMINAL_PUNCTUATION = setOf('.', '!', '?', ':', ';')

    private val DANGLING_END_WORDS = setOf(
        "s", "z", "v", "k", "o", "u", "a", "i",
        "na", "pro", "do", "od", "po", "za", "se", "si", "ke", "ve", "ze", "ku",
        "nás", "nas", "vás", "vas", "vám", "vam", "nám", "nam",
        "potřebné", "potrebne", "tuto", "tento", "tato", "těchto", "techto",
        "jako", "nebo", "ani", "ale", "proto", "aby", "když", "kdyz",
        "před", "pred", "nad", "pod", "mezi", "proti", "přes", "pres", "bez", "během", "behem",
        "která", "ktera", "který", "ktery", "které", "ktere", "kterou", "kterým", "kterym",
        "proč", "proc", "jak", "kde", "kdy", "co", "je", "jsou", "bude", "budou", "může", "muze"
    )

    private val BULLET_PREFIX_REGEX = Regex("""^\s*(?:[•▪▫●○■□◆◇▸▹►‣⁃]|[-–—*]+(?=\s))\s*""")
    private val SPACE_BEFORE_PUNCT_REGEX = Regex("""\s+([,.;:!?])""")
    private val MULTI_SPACE_REGEX = Regex("""[ \t\u00A0]+""")
    private val MULTI_NEWLINE_REGEX = Regex("""\n{3,}""")

    /**
     * Parses an HTML fragment or document into clean, readable Czech text.
     */
    fun extractFromHtml(htmlFragment: String): String {
        if (htmlFragment.isBlank()) return ""
        val doc = Jsoup.parseBodyFragment(htmlFragment)
        doc.select("script, style, noscript, nav, footer, aside, form, iframe, svg, button").remove()
        val sb = StringBuilder(htmlFragment.length.coerceAtMost(8192))
        appendNode(doc.body(), sb)
        return format(sb.toString())
    }

    /**
     * Extracts clean readable text from an already-parsed Jsoup [Element].
     */
    fun extractFromElement(element: Element?): String {
        if (element == null) return ""
        val sb = StringBuilder(2048)
        appendNode(element, sb)
        return format(sb.toString())
    }

    private fun appendNode(node: Node, sb: StringBuilder) {
        when (node) {
            is TextNode -> {
                val text = node.text().replace(' ', ' ')
                if (text.isNotEmpty()) {
                    sb.append(text)
                }
            }
            is Element -> {
                val tag = node.tagName().lowercase()
                when {
                    tag == "br" -> {
                        if (sb.isNotEmpty() && !sb.endsWith("\n")) {
                            sb.append('\n')
                        }
                    }
                    tag == "li" -> {
                        ensureNewline(sb, double = false)
                        sb.append("• ")
                        for (child in node.childNodes()) {
                            appendNode(child, sb)
                        }
                        ensureNewline(sb, double = false)
                    }
                    tag in BLOCK_TAGS -> {
                        ensureNewline(sb, double = true)
                        for (child in node.childNodes()) {
                            appendNode(child, sb)
                        }
                        ensureNewline(sb, double = true)
                    }
                    else -> {
                        // Inline tags (strong, b, em, i, span, a, u, ...): NEVER emit line breaks.
                        for (child in node.childNodes()) {
                            appendNode(child, sb)
                        }
                    }
                }
            }
        }
    }

    private fun ensureNewline(sb: StringBuilder, double: Boolean) {
        if (sb.isEmpty()) return
        val trailingNewlines = countTrailingNewlines(sb)
        val needed = if (double) 2 else 1
        repeat((needed - trailingNewlines).coerceAtLeast(0)) {
            sb.append('\n')
        }
    }

    private fun countTrailingNewlines(sb: StringBuilder): Int {
        var count = 0
        var idx = sb.length - 1
        while (idx >= 0 && sb[idx] == '\n') {
            count++
            idx--
        }
        return count
    }

    /**
     * Normalizes whitespace, bullets, and reflows broken mid-sentence line/paragraph breaks.
     * Safe to run on both freshly extracted HTML text and already-cached SQLite descriptions.
     */
    fun format(rawText: String): String {
        if (rawText.isBlank()) return ""

        val rawLines = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')

        data class LineEntry(val text: String, val isBullet: Boolean, val hadBlankBefore: Boolean)

        val entries = mutableListOf<LineEntry>()
        var blankSeen = false
        for (rawLine in rawLines) {
            val cleanedLine = cleanInlineSpaces(rawLine)
            if (cleanedLine.isEmpty()) {
                blankSeen = true
                continue
            }
            val isBullet = BULLET_PREFIX_REGEX.containsMatchIn(cleanedLine)
            val normalized = if (isBullet) {
                val body = BULLET_PREFIX_REGEX.replaceFirst(cleanedLine, "").trim()
                if (body.isEmpty()) continue else "• $body"
            } else {
                cleanedLine
            }
            entries += LineEntry(normalized, isBullet, blankSeen)
            blankSeen = false
        }

        if (entries.isEmpty()) return ""

        val merged = mutableListOf<LineEntry>()
        for (entry in entries) {
            val prev = merged.lastOrNull()
            if (prev != null && shouldJoinLines(prev.text, prev.isBullet, entry.text, entry.isBullet)) {
                merged[merged.lastIndex] = prev.copy(
                    text = cleanInlineSpaces(prev.text + " " + entry.text)
                )
            } else {
                merged += entry
            }
        }

        val out = StringBuilder(rawText.length)
        for (i in merged.indices) {
            val cur = merged[i]
            if (i > 0) {
                val prev = merged[i - 1]
                val singleBreak = cur.isBullet && prev.isBullet ||
                    (cur.isBullet && !prev.isBullet && prev.text.endsWith(':'))
                out.append(if (singleBreak) "\n" else "\n\n")
            }
            out.append(cur.text)
        }

        return MULTI_NEWLINE_REGEX.replace(out.toString(), "\n\n").trim()
    }

    private fun shouldJoinLines(
        prevText: String,
        prevIsBullet: Boolean,
        nextText: String,
        nextIsBullet: Boolean
    ): Boolean {
        if (nextIsBullet) return false
        if (prevText.isEmpty() || nextText.isEmpty()) return false

        val lastChar = prevText.last()
        if (lastChar in TERMINAL_PUNCTUATION) return false

        // Keep short standalone headings (unless they end with a dangling preposition/word or next starts lowercase)
        val firstNextChar = nextText.firstOrNull { it.isLetterOrDigit() } ?: nextText.first()
        val nextStartsLower = firstNextChar.isLowerCase()

        val lastWord = prevText
            .substringAfterLast(' ')
            .trim(',', '(', ')', '"', '„', '“', '\'')
            .lowercase()
        val endsWithDanglingWord = lastWord in DANGLING_END_WORDS

        val nextFirstWord = nextText
            .substringBefore(' ')
            .trim(',', '.', '!', '?', ':', ';', '(', ')')
        val nextIsHonorific = nextFirstWord in setOf("Vás", "Vám", "Vámi", "Váš", "Vaše", "Vaší", "Vašeho")

        if (prevIsBullet) {
            // Only join continuation of a bullet if it clearly continues mid-sentence
            return nextStartsLower || endsWithDanglingWord
        }

        // If previous line looks like a short standalone heading (e.g. "Co budete dělat", "Požadujeme")
        // and next line starts with an uppercase non-honorific word without dangling preposition, keep separate.
        val looksLikeHeading = prevText.length <= 48 &&
            !endsWithDanglingWord &&
            !prevText.contains(',') &&
            !nextStartsLower &&
            !nextIsHonorific
        if (looksLikeHeading) return false

        if (nextStartsLower || endsWithDanglingWord || nextIsHonorific) return true

        // Also join if previous line is clearly a mid-sentence fragment (long line without terminal punctuation)
        if (prevText.length > 48) return true

        return false
    }

    private fun cleanInlineSpaces(line: String): String {
        val collapsed = MULTI_SPACE_REGEX.replace(line, " ").trim()
        return SPACE_BEFORE_PUNCT_REGEX.replace(collapsed, "$1")
    }

    /**
     * Truncates [text] to at most [maxChars] characters at a clean word/sentence boundary,
     * never cutting mid-word.
     */
    fun truncateAtWordBoundary(text: String, maxChars: Int): String {
        val clean = text.trim()
        if (maxChars <= 0) return ""
        if (clean.length <= maxChars) return clean

        val slice = clean.substring(0, maxChars)
        // Prefer cutting at a sentence/paragraph boundary if reasonably close to maxChars
        val minPreferred = (maxChars * 0.65).toInt()
        val lastParagraph = slice.lastIndexOf("\n\n")
        if (lastParagraph >= minPreferred) {
            return slice.substring(0, lastParagraph).trimEnd() + "…"
        }
        val lastSentence = maxOf(slice.lastIndexOf(". "), slice.lastIndexOf("! "), slice.lastIndexOf("? "))
        if (lastSentence >= minPreferred) {
            return slice.substring(0, lastSentence + 1).trimEnd() + "…"
        }
        val lastWhitespace = slice.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
        val cut = if (lastWhitespace > 0) slice.substring(0, lastWhitespace) else slice
        return cut.trimEnd(',', ';', ':', '-', '–', '—', ' ', '\n') + "…"
    }
}
