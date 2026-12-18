package cz.jobscout.app

import cz.jobscout.app.domain.packs.JsonValue
import cz.jobscout.app.domain.packs.PackAssetProvider
import cz.jobscout.app.domain.packs.PackImportResult
import cz.jobscout.app.domain.packs.PortalPackRepository
import cz.jobscout.app.domain.packs.SimpleJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PortalPackRepositoryTest {

    private fun diskAssetProvider(): PackAssetProvider = object : PackAssetProvider {
        override fun readAssetText(assetPath: String): String? {
            val candidates = listOf(
                File("src/main/assets/$assetPath"),
                File("app/src/main/assets/$assetPath")
            )
            return candidates.firstOrNull { it.exists() }?.readText(Charsets.UTF_8)
        }
    }

    @Test
    fun bundledCzPortalsAndDirectCompaniesPacksHaveValidSchemaAndChecksums() {
        val assets = diskAssetProvider()
        val portalsRaw = assets.readAssetText("portal-packs/cz-portals.json")!!
        val companiesRaw = assets.readAssetText("portal-packs/direct-companies-cz.json")!!

        assertTrue("cz-portals.json SHA-256 must verify", PortalPackRepository.verifyChecksum(portalsRaw).first)
        assertTrue("direct-companies-cz.json SHA-256 must verify", PortalPackRepository.verifyChecksum(companiesRaw).first)

        val repo = PortalPackRepository(assets)
        val portalsPack = repo.loadPortalsPack()
        assertEquals(1, portalsPack.metadata.schemaVersion)
        assertEquals(9, portalsPack.portals.size)
        assertTrue(portalsPack.portals.all { it.parserVersion >= 2 && it.selectorRules.cardSelectors.isNotEmpty() })

        val companiesPack = repo.loadDirectCompaniesPack()
        assertEquals(1, companiesPack.metadata.schemaVersion)
        assertEquals(8, companiesPack.sectors.size)
        assertEquals(63, companiesPack.companies.size)
        assertEquals(61, companiesPack.companies.count { it.enabled })

        // Verify 403-blocked sites are disabled by default
        val moneta = companiesPack.companies.first { it.id == "moneta" }
        val alza = companiesPack.companies.first { it.id == "alza" }
        assertFalse(moneta.enabled)
        assertFalse(alza.enabled)

        // Sector + individual company resolution excludes disabled companies
        val financeSelected = companiesPack.resolveSelectedCompanies(
            selectedSectorIds = setOf("finance"),
            selectedCompanyIds = setOf("alza", "bosch-cz")
        )
        assertTrue(financeSelected.any { it.id == "csob" })
        assertTrue(financeSelected.any { it.id == "bosch-cz" })
        assertFalse(financeSelected.any { it.id == "moneta" })
        assertFalse(financeSelected.any { it.id == "alza" })
    }

    @Test
    fun importValidatesChecksumAndRollsBackOnCorruptionOrRegression() {
        val tempDir = Files.createTempDirectory("jobscout-packs-test").toFile()
        try {
            val assets = diskAssetProvider()
            val repo = PortalPackRepository(assets, storageDir = tempDir)

            // Reject invalid JSON
            val badJson = repo.importPack(PortalPackRepository.PACK_CZ_PORTALS, "{broken")
            assertTrue(badJson is PackImportResult.Rejected)

            // Reject tampered checksum
            val originalRaw = assets.readAssetText("portal-packs/cz-portals.json")!!
            val tampered = originalRaw.replace("\"packVersion\": 1", "\"packVersion\": 2")
            val badSha = repo.importPack(PortalPackRepository.PACK_CZ_PORTALS, tampered)
            assertTrue(badSha is PackImportResult.Rejected)

            // Build valid v2 pack with matching canonical SHA-256
            val v2Root = SimpleJson.parse(tampered) as JsonValue.Obj
            val v2Sha = PortalPackRepository.computeCanonicalSha256(v2Root)
            val validV2 = tampered.replace(Regex("\"sha256\":\\s*\"[0-9a-f]+\""), "\"sha256\": \"$v2Sha\"")

            val imported = repo.importPack(PortalPackRepository.PACK_CZ_PORTALS, validV2)
            assertTrue(imported is PackImportResult.Activated)
            assertEquals(2, (imported as PackImportResult.Activated).packVersion)
            assertEquals(2, repo.loadPortalsPack().metadata.packVersion)

            // Automatic rollback on runtime regression (failure rate >= 0.5)
            val restoredVersion = repo.recordPackRegression(PortalPackRepository.PACK_CZ_PORTALS, failureRate = 0.75)
            assertEquals(1, restoredVersion)
            assertEquals(1, repo.loadPortalsPack().metadata.packVersion)

            // Re-import v2, then corrupt active file on disk -> loadPortalsPack auto-recovers to v1
            assertTrue(repo.importPack(PortalPackRepository.PACK_CZ_PORTALS, validV2) is PackImportResult.Activated)
            File(tempDir, "cz-portals.active.json").writeText("{corrupted-on-disk", Charsets.UTF_8)
            assertEquals(1, repo.loadPortalsPack().metadata.packVersion)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
