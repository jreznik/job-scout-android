package cz.jobscout.app

import cz.jobscout.app.data.model.EducationLevel
import cz.jobscout.app.data.model.PreferredRemoteMode
import cz.jobscout.app.domain.profile.CvDocumentParser
import cz.jobscout.app.domain.profile.CvProfileExtractor
import cz.jobscout.app.domain.profile.LinkedInParseResult
import cz.jobscout.app.domain.profile.LinkedInProfileFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CvAndLinkedInExtractorTest {

    @Test
    fun extractsTxtAndRuleBasedCvProfileOffline() {
        val cvText = """
            Životopis
            Pozice: Finanční účetní
            Vzdělání: VUT v Brně, Ing.
            Dovednosti: MS Excel, SAP, fakturace, účetnictví
            Jazyky: Čeština, Angličtina (B2)
            Oprávnění: Řidičský průkaz sk. B, VZV
            Preferuji Brno, hybrid / home office, HPP.
        """.trimIndent()

        val text = CvDocumentParser.extractText(cvText.toByteArray(StandardCharsets.UTF_8), "cv.txt", "text/plain")
        val extracted = CvProfileExtractor.extractFromText(text)

        assertEquals("Finanční účetní", extracted.lastOrTargetRole)
        assertEquals(EducationLevel.UNIVERSITY, extracted.educationLevel)
        assertTrue("MS Excel" in extracted.skills)
        assertTrue("SAP" in extracted.skills)
        assertTrue("Čeština" in extracted.languages)
        assertTrue("Angličtina" in extracted.languages)
        assertTrue("ŘP sk. B" in extracted.licenses)
        assertTrue("VZV" in extracted.licenses)
        assertTrue("Brno" in extracted.preferredLocations)
        assertEquals(PreferredRemoteMode.HYBRID, extracted.preferredRemoteMode)
    }

    @Test
    fun extractsDocxFromZipWordDocumentXml() {
        val docXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Pozice: Projektový manažer</w:t></w:r></w:p>
                <w:p><w:r><w:t>Dovednosti: Jira, Scrum, SQL, Angličtina</w:t></w:r></w:p>
                <w:p><w:r><w:t>Oprávnění: ŘP sk. B, NV 194</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(docXml.toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }

        val extractedText = CvDocumentParser.extractText(baos.toByteArray(), "moje_cv.docx", null)
        val profile = CvProfileExtractor.extractFromText(extractedText)

        assertEquals("Projektový manažer", profile.lastOrTargetRole)
        assertTrue("Jira" in profile.skills)
        assertTrue("SQL" in profile.skills)
        assertTrue("ŘP sk. B" in profile.licenses)
        assertTrue("NV 194 / vyhl. 50" in profile.licenses)
    }

    @Test
    fun parsesPublicLinkedInHtmlAndDetectsAuthWall() {
        val publicHtml = """
            <html><head>
              <title>Jan Novák - Senior Kotlin Developer | LinkedIn</title>
              <meta property="og:title" content="Jan Novák - Senior Kotlin Developer | LinkedIn" />
              <meta property="og:description" content="Brno · Kotlin, Java, Docker, Linux, English" />
              <script type="application/ld+json">
                {"@context":"https://schema.org","@type":"Person","jobTitle":"Senior Kotlin Developer","address":{"addressLocality":"Brno"}}
              </script>
            </head><body></body></html>
        """.trimIndent()

        val res = CvProfileExtractor.extractFromLinkedInHtml(publicHtml)
        assertTrue(res is LinkedInParseResult.Extracted)
        val profile = (res as LinkedInParseResult.Extracted).profile
        assertEquals("Senior Kotlin Developer", profile.lastOrTargetRole)
        assertTrue("Kotlin" in profile.skills)
        assertTrue("Docker" in profile.skills)
        assertTrue("Brno" in profile.preferredLocations)

        val authWallHtml = "<html><head><title>Sign In | LinkedIn</title></head><body>Please sign in /authwall</body></html>"
        val blocked = CvProfileExtractor.extractFromLinkedInHtml(authWallHtml)
        assertTrue(blocked is LinkedInParseResult.AuthWallDetected)

        // URL validation
        assertNotNull(LinkedInProfileFetcher.normalizeLinkedInProfileUrl("linkedin.com/in/jan-novak"))
        assertNull(LinkedInProfileFetcher.normalizeLinkedInProfileUrl("https://evil.example.com/in/jan"))
        assertNull(LinkedInProfileFetcher.normalizeLinkedInProfileUrl("https://www.linkedin.com/jobs/view/123"))
    }

    @Test
    fun redactsPiiBeforeSendingCvToAi() {
        val raw = """
            Pozice: Analytik
            E-mail: jana.novakova@example.cz
            Telefon: +420 777 123 456
            Rodné číslo: 905512/1234
            Datum narození: 12. 5. 1990
            Věk: 36
            Pohlaví: Žena
            Adresa: Purkyňova 115, Brno
            Dovednosti: Python, SQL, Power BI
        """.trimIndent()

        val redacted = CvProfileExtractor.redactPiiForAi(raw)
        assertFalse(redacted.contains("jana.novakova@example.cz"))
        assertFalse(redacted.contains("777 123 456"))
        assertFalse(redacted.contains("905512/1234"))
        assertFalse(redacted.contains("12. 5. 1990"))
        assertFalse(redacted.contains("36"))
        assertFalse(redacted.contains("Žena"))
        assertFalse(redacted.contains("Purkyňova 115"))
        assertTrue(redacted.contains("Analytik"))
        assertTrue(redacted.contains("Python, SQL, Power BI"))
    }
}
