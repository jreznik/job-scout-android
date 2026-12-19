package cz.jobscout.app

import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.antiblock.AntiBlockPolicy
import cz.jobscout.app.domain.antiblock.SharedBrowserUserAgent
import cz.jobscout.app.domain.fetcher.BlockedUrlStore
import cz.jobscout.app.domain.fetcher.InMemoryBlockedUrlStore
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import cz.jobscout.app.domain.fetcher.PortalSearchUrlBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptchaFlowAndLinkedInGuestTest {

    @Test
    fun unifiedUserAgentMatchesAcrossAllPortalsAndWebView() {
        val policy = AntiBlockPolicy()
        for (portal in PortalId.entries) {
            assertEquals(SharedBrowserUserAgent.ANDROID_CHROME_UA, policy.userAgentFor(portal))
        }
        assertEquals(SharedBrowserUserAgent.ANDROID_CHROME_UA, AntiBlockPolicy.CONSISTENT_ANDROID_CHROME_UA)
        assertFalse(SharedBrowserUserAgent.ANDROID_CHROME_UA.contains("; wv)"))
    }

    @Test
    fun linkedInGuestEndpointIsPrioritizedWithoutLoginCookieAndRegularUrlWhenLoggedIn() {
        val cfg = FilterConfig(
            fieldKeywords = listOf("cybersecurity"),
            localityCities = listOf("Brno"),
            locationFilterEnabled = true,
            wholeCzechia = false
        )
        val guestFirst = PortalSearchUrlBuilder.buildUrls(PortalId.LINKEDIN, cfg, hasLinkedInLoginCookie = false)
        assertEquals(2, guestFirst.size)
        assertTrue(guestFirst[0].startsWith("https://www.linkedin.com/jobs-guest/jobs/api/seeMoreJobPostings/search?"))
        assertTrue(guestFirst[0].contains("keywords="))
        assertTrue(guestFirst[0].contains("location=Brno"))
        assertTrue(guestFirst[0].contains("start=0"))
        assertTrue(guestFirst[1].startsWith("https://www.linkedin.com/jobs/search/?"))

        val loggedInFirst = PortalSearchUrlBuilder.buildUrls(PortalId.LINKEDIN, cfg, hasLinkedInLoginCookie = true)
        assertEquals(2, loggedInFirst.size)
        assertTrue(loggedInFirst[0].startsWith("https://www.linkedin.com/jobs/search/?"))
        assertTrue(loggedInFirst[1].startsWith("https://www.linkedin.com/jobs-guest/jobs/api/seeMoreJobPostings/search?"))
    }

    @Test
    fun portalHtmlParserExtractsJobsCleanlyFromLinkedInGuestApiHtml() {
        val guestHtml = """
            <!DOCTYPE html><html><body>
            <li>
              <div class="base-card relative w-full base-search-card base-search-card--link job-search-card">
                <a class="base-card__full-link" href="https://cz.linkedin.com/jobs/view/senior-security-architect-at-red-hat-4012345678?position=1">
                  <span class="sr-only">Senior Security Architect</span>
                </a>
                <div class="base-search-card__info">
                  <h3 class="base-search-card__title">Senior Security Architect</h3>
                  <h4 class="base-search-card__subtitle"><a href="https://www.linkedin.com/company/red-hat">Red Hat</a></h4>
                  <div class="base-search-card__metadata">
                    <span class="job-search-card__location">Brno, South Moravia, Czechia</span>
                    <time class="job-search-card__listdate--new" datetime="2026-12-19">2 hours ago</time>
                  </div>
                </div>
              </div>
            </li>
            <li>
              <div class="base-card relative w-full base-search-card base-search-card--link job-search-card">
                <a class="base-card__full-link" href="https://cz.linkedin.com/jobs/view/compliance-specialist-at-notino-4098765432?position=2">
                  <span class="sr-only">Compliance Specialist</span>
                </a>
                <div class="base-search-card__info">
                  <h3 class="base-search-card__title">Compliance Specialist</h3>
                  <h4 class="base-search-card__subtitle">Notino</h4>
                  <div class="base-search-card__metadata">
                    <span class="job-search-card__location">Brno, Czechia</span>
                  </div>
                </div>
              </div>
            </li>
            </body></html>
        """.trimIndent()

        val parsed = PortalHtmlParser.parse(
            portal = PortalId.LINKEDIN,
            html = guestHtml,
            baseUrl = "https://www.linkedin.com/jobs-guest/jobs/api/seeMoreJobPostings/search?keywords=security&location=Brno&start=0"
        )
        assertEquals(2, parsed.size)
        assertEquals("Senior Security Architect", parsed[0].title)
        assertEquals("Red Hat", parsed[0].company)
        assertTrue(parsed[0].location.contains("Brno"))
        assertTrue(parsed[0].url.contains("/jobs/view/senior-security-architect-at-red-hat-4012345678"))
        assertEquals("Compliance Specialist", parsed[1].title)
        assertEquals("Notino", parsed[1].company)
    }

    @Test
    fun blockedUrlStoreValidatesSchemesMapsLinkedInGuestUrlAndClears() {
        val store = InMemoryBlockedUrlStore()
        store.saveBlockedUrl(PortalId.LINKEDIN.id, "javascript:alert(1)")
        assertNull(store.getBlockedUrl(PortalId.LINKEDIN.id))

        val guestBlocked = "https://www.linkedin.com/jobs-guest/jobs/api/seeMoreJobPostings/search?keywords=IT&location=Brno&start=0"
        store.saveBlockedUrl(PortalId.LINKEDIN.id, guestBlocked)
        assertEquals(guestBlocked, store.getBlockedUrl(PortalId.LINKEDIN.id))
        val resolved = BlockedUrlStore.resolveVerificationUrl(PortalId.LINKEDIN, store.getBlockedUrl(PortalId.LINKEDIN.id))
        assertEquals("https://www.linkedin.com/jobs/search/?keywords=IT&location=Brno&start=0", resolved)

        store.clearBlockedUrl(PortalId.LINKEDIN.id)
        assertNull(store.getBlockedUrl(PortalId.LINKEDIN.id))
        val fallback = BlockedUrlStore.resolveVerificationUrl(PortalId.LINKEDIN, null)
        assertTrue(fallback.startsWith("https://www.linkedin.com/"))
    }
}
