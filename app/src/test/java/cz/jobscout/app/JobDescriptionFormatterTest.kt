package cz.jobscout.app

import cz.jobscout.app.domain.fetcher.JobDescriptionFormatter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JobDescriptionFormatterTest {

    @Test
    fun reflowsBrokenPraceCzMidSentenceParagraphBreaks() {
        val broken = """
            Znalost práce na PC je pro tuto pozici

            nezbytná!

            Hledáme spolehlivou kolegyni, která nám pomůže s

            administrativou, komunikací se zákazníky a přípravou podkladů.

            Důležitý je pro nás

            především zodpovědný přístup a chuť učit se nové věci. Vše potřebné

            Vás rádi naučíme.
        """.trimIndent()

        val formatted = JobDescriptionFormatter.format(broken)

        assertTrue("Expected joined 'je pro tuto pozici nezbytná!', got:\n" + formatted,
            formatted.contains("je pro tuto pozici nezbytná!"))
        assertTrue("Expected joined 'pomůže s administrativou', got:\n" + formatted,
            formatted.contains("pomůže s administrativou, komunikací"))
        assertTrue("Expected joined 'pro nás především', got:\n" + formatted,
            formatted.contains("Důležitý je pro nás především zodpovědný přístup"))
        assertTrue("Expected joined 'Vše potřebné Vás rádi naučíme.', got:\n" + formatted,
            formatted.contains("Vše potřebné Vás rádi naučíme."))
        assertFalse(formatted.contains("pozici\n\nnezbytná"))
        assertFalse(formatted.contains("pomůže s\n\nadministrativou"))
    }

    @Test
    fun extractFromHtmlNeverSplitsInlineTagsAndPreservesBlocksAndBullets() {
        val html = """
            <div>
              <h3>Co budete dělat:</h3>
              <p>Hledáme člověka, který nám pomůže s <strong>administrativou</strong> a <span>komunikací</span>.<br>Vše potřebné <b>Vás rádi naučíme</b>.</p>
              <ul>
                <li>Zpracování faktur a objednávek</li>
                <li>Komunikace s klienty po e-mailu</li>
              </ul>
            </div>
        """.trimIndent()

        val formatted = JobDescriptionFormatter.extractFromHtml(html)

        assertTrue(formatted.contains("Co budete dělat:"))
        assertTrue(formatted.contains("pomůže s administrativou a komunikací."))
        assertTrue(formatted.contains("Vše potřebné Vás rádi naučíme."))
        assertTrue(formatted.contains("• Zpracování faktur a objednávek\n• Komunikace s klienty po e-mailu"))
    }

    @Test
    fun truncateAtWordBoundaryNeverCutsMidWord() {
        val text = "Hledáme nového kolegu do našeho týmu v Brně. Co budete mít na starosti: každodenní komunikaci s klienty a přípravu podkladů."
        val truncated = JobDescriptionFormatter.truncateAtWordBoundary(text, 64)

        assertTrue(truncated.endsWith("…"))
        assertFalse("Should not cut mid-word: " + truncated, truncated.contains("na s…"))
        assertTrue(truncated.length <= 65)
    }

    @Test
    fun preservesStandaloneHeadingsAndNormalizesDashBullets() {
        val raw = """
            Požadujeme
            - Znalost MS Excel
            * Komunikativní angličtina
            – Pečlivost
        """.trimIndent()

        val formatted = JobDescriptionFormatter.format(raw)
        assertTrue(formatted.startsWith("Požadujeme\n\n• Znalost MS Excel"))
        assertTrue(formatted.contains("• Komunikativní angličtina\n• Pečlivost"))
    }
}
