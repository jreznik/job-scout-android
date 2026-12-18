package cz.jobscout.app

import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.fetcher.ParseFailureReason
import cz.jobscout.app.domain.fetcher.ParseTier
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardenedPortalParsersTest {

    @Test
    fun parsesAllNinePortalsHappyPath() {
        val fixtures: Map<PortalId, Pair<String, String>> = mapOf(
            PortalId.JOBS_CZ to (
                "https://www.jobs.cz/prace/brno/" to """
                    <html><body>
                    <article class="SearchResultCard">
                        <h2 class="SearchResultCard__title"><a class="SearchResultCard__titleLink" href="/rpd/2001234567/?utm_source=test">Finanční kontrolor</a></h2>
                        <span data-test="serp-card-company">Jihomoravská výrobní s.r.o.</span>
                        <li data-test="serp-locality">Brno</li>
                        <span data-test="serp-salary">55 000 – 65 000 Kč</span>
                        <span data-test="direct-employer">Přímý zaměstnavatel</span>
                        <time>Dnes</time>
                    </article>
                    </body></html>
                """.trimIndent()
            ),
            PortalId.PRACE_CZ to (
                "https://www.prace.cz/nabidky/brno/" to """
                    <html><body>
                    <li class="search-result__advert">
                        <h3 class="search-result__advert__title"><a class="search-result__advert__title__link" href="/nabidka/112233/">Účetní senior</a></h3>
                        <div class="search-result__advert__company">Moravia Tech a.s.</div>
                        <div class="search-result__advert__locality">Brno-střed</div>
                        <div class="search-result__advert__salary">50 000 Kč</div>
                        <div class="search-result__advert__valid-from">Včera</div>
                    </li>
                    </body></html>
                """.trimIndent()
            ),
            PortalId.JENPRACE_CZ to (
                "https://www.jenprace.cz/jihomoravsky-kraj/administrativa" to """
                    <html><body>
                    <article class="offer-card">
                        <h2><a class="offer-card__title" href="/nabidka/998877">Office manager</a></h2>
                        <span class="offer-card__company">Kancelář Brno s.r.o.</span>
                        <span class="offer-card__location">Brno</span>
                        <span class="offer-card__salary">46 000 Kč</span>
                        <time>Před 2 dny</time>
                    </article>
                    </body></html>
                """.trimIndent()
            ),
            PortalId.LINKEDIN to (
                "https://www.linkedin.com/jobs/search/" to """
                    <html><body>
                    <div class="base-card">
                        <a class="base-card__full-link" href="https://www.linkedin.com/jobs/view/3987654321/?refId=abc">Financial Analyst</a>
                        <h3 class="base-search-card__title">Financial Analyst</h3>
                        <h4 class="base-search-card__subtitle">Global Corp CZ</h4>
                        <span class="job-search-card__location">Brno, South Moravia</span>
                        <time class="job-search-card__listdate">1 day ago</time>
                    </div>
                    </body></html>
                """.trimIndent()
            ),
            PortalId.INDEED_CZ to (
                "https://cz.indeed.com/jobs" to """
                    <html><body>
                    <div class="job_seen_beacon">
                        <h2 class="jobTitle"><a class="jcs-JobTitle" data-jk="abc123" href="/viewjob?jk=abc123"><span title="Billing Specialist">Billing Specialist</span></a></h2>
                        <span data-testid="company-name">EuroFinance s.r.o.</span>
                        <div data-testid="text-location">Brno</div>
                        <div class="salary-snippet">48 000 Kč</div>
                        <span class="date">Před 3 dny</span>
                    </div>
                    </body></html>
                """.trimIndent()
            ),
            PortalId.JOOBLE to (
                "https://cz.jooble.org/SearchResult" to """
                    <html><body>
                    <article data-test-name="_jobCard">
                        <a data-test-name="_jobTitle" href="/desc/77889900">Mzdová účetní</a>
                        <span data-test-name="_companyName">Beta Solutions</span>
                        <span data-test-name="_location">Brno</span>
                        <span data-test-name="_salary">52 000 Kč</span>
                        <span data-test-name="_date">Dnes</span>
                    </article>
                    </body></html>
                """.trimIndent()
            ),
            PortalId.PROFESIA_CZ to (
                "https://www.profesia.cz/prace/jihomoravsky-kraj/" to """
                    <html><body>
                    <li class="list-row">
                        <h2><a id="offer123" href="/prace/firma/O4567890"><span class="title">Administrativní specialista</span></a></h2>
                        <span class="employer">Delta Morava a.s.</span>
                        <span class="job-location">Brno</span>
                        <span class="salary">47 000 Kč</span>
                        <div class="info">Dnes</div>
                    </li>
                    </body></html>
                """.trimIndent()
            ),
            PortalId.VOLNAMISTA_CZ to (
                "https://www.volnamista.cz/hledani-prace" to """
                    <html><body>
                    <article class="job-item">
                        <h2 class="job-title"><a href="/detail/554433">Referent správy majetku</a></h2>
                        <span class="job-company">Město Brno</span>
                        <span class="job-location">Brno</span>
                        <span class="job-salary">45 500 Kč</span>
                        <time>18.12.2026</time>
                    </article>
                    </body></html>
                """.trimIndent()
            ),
            PortalId.PRACE_ZA_ROHEM to (
                "https://www.pracezarohem.cz/nabidky/brno/" to """
                    <html><body>
                    <article class="job-card">
                        <h2 class="job-card__title"><a href="/nabidka/667788">Asistentka ředitele</a></h2>
                        <span class="job-card__company">Studio Sever s.r.o.</span>
                        <span class="job-card__locality">Brno-Královo Pole</span>
                        <span class="job-card__salary">49 000 Kč</span>
                        <time>Dnes</time>
                    </article>
                    </body></html>
                """.trimIndent()
            )
        )

        assertEquals(9, fixtures.size)
        for ((portal, pair) in fixtures) {
            val (baseUrl, html) = pair
            val res = PortalHtmlParser.parseDetailed(portal, html, baseUrl)
            assertEquals("Portal ${portal.id} should succeed", ParseFailureReason.NONE, res.failureReason)
            assertEquals(ParseTier.TIER2_CSS, res.tierUsed)
            assertEquals("Portal ${portal.id} should extract 1 listing", 1, res.listings.size)
            val job = res.listings.first()
            assertTrue("Title non-blank for ${portal.id}", job.title.isNotBlank())
            assertTrue("Company non-blank for ${portal.id}", job.company.isNotBlank())
            assertTrue("Location non-blank for ${portal.id}", job.location.isNotBlank())
            assertTrue("URL absolute for ${portal.id}", job.url.startsWith("http"))
            assertFalse("UTM stripped for ${portal.id}", job.url.contains("utm_source"))
        }
    }

    @Test
    fun detectsDirectEmployerAndAgencyHints() {
        val html = """
            <html><body>
            <article class="SearchResultCard">
                <h2><a href="/rpd/1">Účetní</a></h2>
                <span data-test="serp-card-company">Přímá Firma s.r.o.</span>
                <span data-test="direct-employer">Přímý zaměstnavatel</span>
            </article>
            <article class="SearchResultCard">
                <h2><a href="/rpd/2">Asistent</a></h2>
                <span data-test="serp-card-company">Agentura XYZ</span>
                <p>Obsazujeme pro našeho klienta v Brně.</p>
            </article>
            </body></html>
        """.trimIndent()

        val listings = PortalHtmlParser.parse(PortalId.JOBS_CZ, html, "https://www.jobs.cz/prace/brno/")
        assertEquals(2, listings.size)
        assertEquals(true, listings[0].isDirectEmployerHint)
        assertEquals(false, listings[1].isDirectEmployerHint)
    }

    @Test
    fun classifiesHttpBlocksAndProducesZeroFalseListings() {
        val dummyHtml = "<html><body><article><h2><a href='/rpd/1'>Fake Job</a></h2></article></body></html>"

        val r403 = PortalHtmlParser.parseDetailed(PortalId.JOBS_CZ, dummyHtml, "https://www.jobs.cz/", httpStatus = 403)
        assertEquals(ParseFailureReason.HTTP_403_BLOCKED, r403.failureReason)
        assertTrue(r403.listings.isEmpty())

        val r429 = PortalHtmlParser.parseDetailed(PortalId.LINKEDIN, dummyHtml, "https://www.linkedin.com/", httpStatus = 429)
        assertEquals(ParseFailureReason.HTTP_429_RATE_LIMIT, r429.failureReason)
        assertTrue(r429.listings.isEmpty())

        val r503 = PortalHtmlParser.parseDetailed(PortalId.INDEED_CZ, dummyHtml, "https://cz.indeed.com/", httpStatus = 503)
        assertEquals(ParseFailureReason.HTTP_503_UNAVAILABLE, r503.failureReason)
        assertTrue(r503.listings.isEmpty())
    }

    @Test
    fun detectsCloudflareCaptchaAndLinkedInAuthwall() {
        val cfHtml = """
            <!DOCTYPE html><html><head><title>Just a moment...</title></head>
            <body><div id="cf-browser-verification">Checking your browser before accessing...</div></body></html>
        """.trimIndent()
        val cfRes = PortalHtmlParser.parseDetailed(PortalId.INDEED_CZ, cfHtml, "https://cz.indeed.com/jobs")
        assertEquals(ParseFailureReason.CAPTCHA_CHALLENGE, cfRes.failureReason)
        assertTrue(cfRes.listings.isEmpty())

        val authwallHtml = """
            <html><body><div class="authwall-join-form">Sign in to LinkedIn to view jobs at /uas/login</div></body></html>
        """.trimIndent()
        val authRes = PortalHtmlParser.parseDetailed(PortalId.LINKEDIN, authwallHtml, "https://www.linkedin.com/jobs/search/")
        assertEquals(ParseFailureReason.LOGIN_WALL, authRes.failureReason)
        assertTrue(authRes.listings.isEmpty())
    }

    @Test
    fun distinguishesValidEmptyResultsFromLayoutDriftAndMalformedHtml() {
        val emptyHtml = """
            <html><body><main><h1>Výsledky hledání</h1><p>Bohužel jsme nenašli žádné nabídky odpovídající vašemu filtru. Zkuste upravit filtr.</p></main></body></html>
        """.trimIndent()
        val emptyRes = PortalHtmlParser.parseDetailed(PortalId.PRACE_CZ, emptyHtml, "https://www.prace.cz/nabidky/")
        assertEquals(ParseFailureReason.EMPTY_RESULTS, emptyRes.failureReason)
        assertTrue(emptyRes.isSuccess)

        val driftedHtml = """
            <html><body><main>
            <div class="completely-new-markup-v99">
              <div class="row-x">Finanční analytik — mzda 65 000 Kč, plný úvazek, Home office, nástup ihned. Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna aliqua.</div>
              <div class="row-x">Účetní senior — mzda 55 000 Kč, plný úvazek, Brno, přímý zaměstnavatel. Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo consequat.</div>
            </div>
            </main></body></html>
        """.trimIndent()
        val driftRes = PortalHtmlParser.parseDetailed(PortalId.PRACE_CZ, driftedHtml, "https://www.prace.cz/nabidky/")
        assertEquals(ParseFailureReason.LAYOUT_DRIFT, driftRes.failureReason)
        assertFalse(driftRes.isSuccess)

        val truncatedRes = PortalHtmlParser.parseDetailed(PortalId.JOBS_CZ, "<html><head><ti", "https://www.jobs.cz/")
        assertEquals(ParseFailureReason.MALFORMED_HTML, truncatedRes.failureReason)
    }

    @Test
    fun usesFallbackSelectorsWhenPrimaryClassChanges() {
        val changedMarkup = """
            <html><body>
            <article data-jobad-id="42">
                <h3><a href="/rpd/889900">Hlavní účetní</a></h3>
                <div class="new-company-box">Brno Finance s.r.o.</div>
                <div class="new-location-box">Brno</div>
                <p>Nabízíme mzdu 58 000 Kč a 2 dny Home office.</p>
            </article>
            </body></html>
        """.trimIndent()
        val listings = PortalHtmlParser.parse(PortalId.JOBS_CZ, changedMarkup, "https://www.jobs.cz/prace/brno/")
        assertEquals(1, listings.size)
        assertEquals("Hlavní účetní", listings[0].title)
        assertEquals("Brno Finance s.r.o.", listings[0].company)
        assertTrue(listings[0].salaryText.contains("58 000"))
    }
}
