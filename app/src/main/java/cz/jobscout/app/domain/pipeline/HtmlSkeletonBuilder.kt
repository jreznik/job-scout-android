package cz.jobscout.app.domain.pipeline

import org.jsoup.Jsoup
import org.jsoup.nodes.Comment
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Sanitizes raw HTML into a compact, semantic DOM skeleton safe for bounded on-device
 * Gemma 4 inference (Tier 3 fallback & self-healing selector analysis).
 *
 * Strips <script>, <style>, <svg>, <noscript>, <nav>, <footer>, <iframe>, <form>, comments,
 * and inline attributes except href/title, then trims cleanly to [maxChars].
 */
object HtmlSkeletonBuilder {

    private val STRIP_TAGS = setOf(
        "script", "style", "svg", "noscript", "nav", "footer", "iframe", "form", "canvas", "head", "meta", "link"
    )

    private val KEEP_TAGS = setOf(
        "main", "section", "article", "div", "ul", "ol", "li", "h1", "h2", "h3", "h4", "a", "p", "span", "time"
    )

    fun build(html: String, maxChars: Int = 4_000): String {
        if (html.isBlank()) return ""
        val doc = Jsoup.parse(html)
        for (tag in STRIP_TAGS) {
            doc.select(tag).remove()
        }
        val body = doc.body() ?: return ""
        val sb = StringBuilder()
        appendNode(body, sb, maxChars)
        return sb.toString()
            .replace(Regex("[ \t]+"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
            .take(maxChars)
    }

    private fun appendNode(node: Node, sb: StringBuilder, maxChars: Int) {
        if (sb.length >= maxChars) return
        when (node) {
            is Comment -> return
            is TextNode -> {
                val text = node.text().replace(Regex("\\s+"), " ").trim()
                if (text.isNotEmpty()) {
                    if (sb.isNotEmpty() && sb.last() != ' ' && sb.last() != '\n' && sb.last() != '>') {
                        sb.append(' ')
                    }
                    sb.append(text)
                }
            }
            is Element -> {
                val tag = node.tagName().lowercase()
                if (tag in STRIP_TAGS) return
                val keepWrapper = tag in KEEP_TAGS
                if (keepWrapper) {
                    val isBlock = tag in setOf("main", "section", "article", "li", "h1", "h2", "h3", "h4", "p")
                    if (isBlock && sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                    sb.append('<').append(tag)
                    if (tag == "a") {
                        val href = node.attr("href").trim()
                        if (href.isNotEmpty() && !href.startsWith("javascript:")) {
                            sb.append(" href=\"").append(href.take(180)).append('"')
                        }
                    }
                    val cls = node.attr("class").trim()
                        .split(Regex("\\s+"))
                        .firstOrNull { it.length in 2..40 && !it.startsWith("css-") }
                    if (!cls.isNullOrBlank()) {
                        sb.append(" class=\"").append(cls).append('"')
                    }
                    sb.append('>')
                }
                for (child in node.childNodes()) {
                    if (sb.length >= maxChars) break
                    appendNode(child, sb, maxChars)
                }
                if (keepWrapper && sb.length < maxChars) {
                    sb.append("</").append(tag).append('>')
                }
            }
        }
    }
}
