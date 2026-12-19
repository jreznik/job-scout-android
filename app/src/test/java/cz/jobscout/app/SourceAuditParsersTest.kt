package cz.jobscout.app

import cz.jobscout.app.domain.fetcher.DirectCompanyFetcher
import cz.jobscout.app.domain.fetcher.ParseFailureReason
import cz.jobscout.app.domain.fetcher.ResponseClassifier
import cz.jobscout.app.domain.pipeline.StructuredFeedExtractors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceAuditParsersTest {

    @Test
    fun parseTeamioCapybaraJsonExtractsGroupedAndNestedJobAds() {
        val sampleJson = """
            {
              "data": {
                "widget": {
                  "jobAdList": {
                    "paginator": { "totalNumberOfItems": 2 },
                    "groupedJobAds": {
                      "jobAds": [
                        {
                          "id": "2001595946",
                          "title": "Risk model domain architect",
                          "validFrom": "2026-12-18T10:00:00Z",
                          "teaser": "<p>Práce v Praze a Brně</p>",
                          "locations": [
                            { "city": "Praha", "region": "Hlavní město Praha" }
                          ],
                          "salary": { "min": 85000, "max": 115000, "currency": "CZK" }
                        }
                      ],
                      "groups": [
                        {
                          "jobAds": [
                            {
                              "id": "2001597728",
                              "title": "HR Administrator",
                              "validFrom": "2026-12-17",
                              "teaser": "",
                              "locations": [{ "city": "Brno", "region": "Jihomoravský kraj" }]
                            }
                          ]
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val listings = StructuredFeedExtractors.parseTeamioCapybaraJson(
            sourceId = "company:csob",
            json = sampleJson,
            hostOrigin = "https://csob.jobs.cz",
            companyName = "ČSOB"
        )
        assertEquals(2, listings.size)
        assertEquals("Risk model domain architect", listings[0].title)
        assertEquals("https://csob.jobs.cz/pd/2001595946", listings[0].url)
        assertEquals("85000 – 115000 Kč", listings[0].salaryText)
        assertTrue(listings[0].location.contains("Praha"))
        assertEquals("HR Administrator", listings[1].title)
        assertEquals("https://csob.jobs.cz/pd/2001597728", listings[1].url)
        assertTrue(listings[1].location.contains("Brno"))
    }

    @Test
    fun extractTeamioWidgetConfigHandlesBothScriptAndInlineFormats() {
        val scriptSnippet = """widgets":{"main":{"id":"bef75474-aa58-4f25-a4ce-497680f0dc77","apiKey":"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef","pagePath":"volna-mista"}}"""
        val cfg1 = DirectCompanyFetcher.extractTeamioWidgetConfig(scriptSnippet)
        assertNotNull(cfg1)
        assertEquals("bef75474-aa58-4f25-a4ce-497680f0dc77", cfg1!!.first)
        assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", cfg1.second)

        val inlineSnippet = """window.__LMC_CAREER_WIDGET__.push({"apiKey":"fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210","widgetId":"5cfff29d-d732-4cea-96a9-7409ebf736ad","selector":"#widget_container"})"""
        val cfg2 = DirectCompanyFetcher.extractTeamioWidgetConfig(inlineSnippet)
        assertNotNull(cfg2)
        assertEquals("5cfff29d-d732-4cea-96a9-7409ebf736ad", cfg2!!.first)
        assertEquals("fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210", cfg2.second)
    }

    @Test
    fun parseOracleOrcJsonExtractsAndFiltersCzechRequisitions() {
        val sampleJson = """
            {
              "items": [
                {
                  "requisitionList": [
                    {
                      "Id": "159602",
                      "Title": "Intern - Sales Operations (m/f/d)",
                      "PostedDate": "2026-12-17",
                      "PrimaryLocation": "Praha, Česká republika",
                      "PrimaryLocationCountry": "CZ"
                    },
                    {
                      "Id": "163043",
                      "Title": "Tech Support Specialist",
                      "PostedDate": "2026-12-16",
                      "PrimaryLocation": "Bucuresti, Rumunsko",
                      "PrimaryLocationCountry": "RO"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val listings = StructuredFeedExtractors.parseOracleOrcJson(
            sourceId = "company:honeywell-cz",
            json = sampleJson,
            careersBaseUrl = "https://ibqbjb.fa.ocs.oraclecloud.com/hcmUI/CandidateExperience/en/sites/Honeywell/jobs",
            companyName = "Honeywell ČR",
            countryFilter = "Czech|Česk"
        )
        assertEquals(1, listings.size)
        assertEquals("Intern - Sales Operations (m/f/d)", listings[0].title)
        assertEquals("https://ibqbjb.fa.ocs.oraclecloud.com/hcmUI/CandidateExperience/en/sites/Honeywell/job/159602", listings[0].url)
    }

    @Test
    fun largeLegitimatePageWithRecaptchaScriptIsNotFlaggedAsCaptchaChallenge() {
        val largeCareerPage = "<html><head><script src=\"https://www.google.com/recaptcha/api.js\"></script></head><body>" +
            "<div class=\"job\">Projektant nosných konstrukcí</div>".repeat(1200) +
            "</body></html>"
        assertNull(
            "Large career page (>45KB) with a form reCAPTCHA script must not be flagged as CAPTCHA_CHALLENGE",
            ResponseClassifier.classifyBeforeParse(200, largeCareerPage)
        )

        val smallCaptchaWall = "<html><body><div class=\"g-recaptcha\">Please solve captcha</div></body></html>"
        assertEquals(
            ParseFailureReason.CAPTCHA_CHALLENGE,
            ResponseClassifier.classifyBeforeParse(200, smallCaptchaWall)
        )
    }
}
