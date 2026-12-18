package cz.jobscout.app

import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortalHtmlParserTest {
    @Test
    fun parsesJobsCzSearchCardsAndDeduplicates() {
        val html = """
            <html><body>
              <article class="SearchResultCard">
                <h2><a class="SearchResultCard__titleLink" href="/rpd/123456/?utm_source=test">Finanční účetní</a></h2>
                <div data-test="serp-card-company">Moravia Systems s.r.o.</div>
                <div data-test="serp-locality">Brno</div>
                <div data-test="serp-salary">50 000 – 60 000 Kč</div>
                <p>Plný úvazek, možnost home office.</p>
              </article>
              <article class="SearchResultCard">
                <h2><a class="SearchResultCard__titleLink" href="/rpd/123456/?utm_source=dup">Finanční účetní</a></h2>
                <div data-test="serp-card-company">Moravia Systems s.r.o.</div>
              </article>
            </body></html>
        """.trimIndent()

        val list = PortalHtmlParser.parse(PortalId.JOBS_CZ, html, "https://www.jobs.cz/prace/brno/")
        assertEquals(1, list.size)
        assertEquals("Finanční účetní", list[0].title)
        assertEquals("Moravia Systems s.r.o.", list[0].company)
        assertEquals("Brno", list[0].location)
        assertEquals("50 000 – 60 000 Kč", list[0].salaryText)
        assertTrue(list[0].url.startsWith("https://www.jobs.cz/rpd/123456/"))
    }
}
