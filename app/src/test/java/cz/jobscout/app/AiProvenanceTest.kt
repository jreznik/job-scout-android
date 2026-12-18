package cz.jobscout.app

import cz.jobscout.app.data.db.AiProvenanceRow
import cz.jobscout.app.data.db.AppDatabase
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.domain.ai.AiContribution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.OnDeviceJobOrchestrator
import cz.jobscout.app.domain.pipeline.NoOpLlmExtractionFallback
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiProvenanceTest {

    private fun job(model: String = "", contrib: String = "") = JobListingEntity(
        id = "j1", portalId = "jobs_cz", title = "Účetní", company = "Firma", location = "Brno",
        salaryText = "", salaryMin = null, salaryMax = null, url = "https://x", snippet = "",
        hasHomeOffice = false, matchesFilters = true, filterReasons = "",
        aiModelUsed = model, aiContributions = contrib
    )

    @Test
    fun recordsAndMergesWithoutDuplicates() {
        var j = AiProvenance.record(job(), AiEngine.GEMMA_E2B, AiContribution.SCORING)
        j = AiProvenance.record(j, AiEngine.GEMMA_E2B, AiContribution.PARSING, AiContribution.SCORING)
        j = AiProvenance.record(j, AiEngine.GEMMA_E2B, AiContribution.PARSING)
        assertEquals("Gemma 4 E2B", j.aiModelUsed)
        assertEquals("Parsování|Hodnocení", j.aiContributions)
        j = AiProvenance.record(j, AiEngine.AICORE, AiContribution.SUMMARY)
        assertEquals("Gemma 4 E2B, AICore", j.aiModelUsed)
        assertEquals("Parsování|Hodnocení|Shrnutí", j.aiContributions)
    }

    @Test
    fun deterministicFallbackNeverMarksJob() {
        val j = AiProvenance.record(job(), AiEngine.RULES, AiContribution.PARSING, AiContribution.SUMMARY)
        assertEquals("", j.aiModelUsed)
        assertEquals("", j.aiContributions)
        assertFalse(AiProvenance.isAiAssisted(j))
        assertNull(AiProvenance.jobCardBadge(j))
        // Unknown or blank labels from a parser are ignored too.
        assertNull(AiProvenance.jobCardBadge(AiProvenance.recordByLabel(job(), "", AiContribution.PARSING)))
        assertNull(AiProvenance.jobCardBadge(AiProvenance.recordByLabel(job(), "Pravidla", AiContribution.PARSING)))
        assertNull(AiProvenance.jobCardBadge(job(model = "Pravidla", contrib = "Parsování")))
        // Production wiring today: no inference runtime, rules only.
        assertEquals(AiEngine.RULES, NoOpLlmExtractionFallback.engine)
        assertEquals(AiEngine.RULES, ResilientParsingPipeline.DEFAULT_LLM_FALLBACK.engine)
        assertEquals(AiEngine.RULES, OnDeviceJobOrchestrator.evaluateHrJargon(job()).engine)
        assertEquals("", PendingParserFixEntity("f", "s", "S", "{}", "[]", 0, true, "").generatedBy)
    }

    @Test
    fun carryOverKeepsRealProvenanceOnly() {
        val tagged = job("Gemma 4 E4B", "Parsování")
        val merged = AiProvenance.carryOver(job(), tagged)
        assertEquals("Gemma 4 E4B", merged.aiModelUsed)
        assertEquals("Parsování", merged.aiContributions)
        assertEquals(job(), AiProvenance.carryOver(job(), job()))
    }

    @Test
    fun migration3to4AddsColumnsWithDefaults() {
        val sql = AppDatabase.MIGRATION_3_4_SQL
        assertEquals(3, sql.size)
        assertTrue(sql.contains("ALTER TABLE job_listings ADD COLUMN aiModelUsed TEXT NOT NULL DEFAULT ''"))
        assertTrue(sql.contains("ALTER TABLE job_listings ADD COLUMN aiContributions TEXT NOT NULL DEFAULT ''"))
        assertTrue(sql.contains("ALTER TABLE pending_parser_fixes ADD COLUMN generatedBy TEXT NOT NULL DEFAULT ''"))
        assertEquals(3, AppDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, AppDatabase.MIGRATION_3_4.endVersion)
    }

    @Test
    fun czechLabels() {
        assertEquals("✦ Gemma 4 E2B · Parsování, Shrnutí", AiProvenance.jobCardBadge(job("Gemma 4 E2B", "Shrnutí|Parsování")))
        assertEquals("✦ Zpracováno lokálním modelem: Gemma 4 E2B (LiteRT-LM)", AiProvenance.outputProvenanceLine(AiEngine.GEMMA_E2B))
        assertEquals("✦ Zpracováno přes systémový AICore (Gemini Nano)", AiProvenance.outputProvenanceLine(AiEngine.AICORE))
        assertEquals("Pravidlové zpracování (bez AI modelu)", AiProvenance.outputProvenanceLine(AiEngine.RULES))
        assertEquals(
            "Gemma 4 E2B pomohla u 4 nabídek (parsování/hodnocení)",
            AiProvenance.checkBannerSuffix(listOf("Gemma 4 E2B"), 4, setOf(AiContribution.SCORING, AiContribution.PARSING))
        )
        assertEquals("Gemma 4 E2B pomohla u 1 nabídky (parsování)", AiProvenance.checkBannerSuffix(listOf("Gemma 4 E2B"), 1, setOf(AiContribution.PARSING)))
        assertEquals("zpracováno pravidly (bez AI modelu)", AiProvenance.checkBannerSuffix(emptyList(), 0, emptySet()))
        assertEquals("zpracováno pravidly (bez AI modelu)", AiProvenance.checkBannerSuffix(listOf("Pravidla"), 5, setOf(AiContribution.PARSING)))
        assertEquals("Jen pravidla (AI neaktivní)", AiProvenance.activeEngineLabel(AiEngine.RULES))
        assertEquals("Návrh opravy vytvořila strukturální heuristika (bez AI modelu)", AiProvenance.parserFixOrigin(""))
        assertEquals("✦ Návrh opravy vytvořil model AICore", AiProvenance.parserFixOrigin("AICore"))
    }

    @Test
    fun summaryCountsOnlyRealModelRows() {
        val s = AiProvenance.summarize(listOf(
            AiProvenanceRow("Gemma 4 E2B", "Parsování|Hodnocení"),
            AiProvenanceRow("Gemma 4 E2B", "Shrnutí"),
            AiProvenanceRow("Pravidla", "Parsování"),
            AiProvenanceRow("", "")
        ))
        assertEquals(2, s.assistedJobs)
        assertEquals(mapOf(AiContribution.PARSING to 1, AiContribution.SCORING to 1, AiContribution.SUMMARY to 1), s.byContribution)
        assertEquals(listOf("Gemma 4 E2B"), s.models)
    }
}
