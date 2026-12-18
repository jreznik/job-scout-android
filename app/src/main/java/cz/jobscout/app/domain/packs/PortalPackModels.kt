package cz.jobscout.app.domain.packs

import cz.jobscout.app.domain.fetcher.SelectorRuleSet

data class PortalPackMetadata(
    val packId: String,
    val kind: String, // "portals" or "direct_companies"
    val country: String,
    val schemaVersion: Int,
    val packVersion: Int,
    val updatedAt: String,
    val sha256: String
)

data class PortalSourceConfig(
    val id: String,
    val displayName: String,
    val domain: String,
    val parserVersion: Int,
    val enabled: Boolean,
    val requiresLogin: Boolean,
    val searchUrls: List<String>,
    val selectorRules: SelectorRuleSet
)

data class CompanySector(
    val id: String,
    val labelCs: String,
    val icon: String
)

data class DirectCompanySource(
    val id: String,
    val name: String,
    val sectorId: String,
    val careersUrl: String,
    val listUrl: String,
    val adapterType: String,
    val adapterConfig: Map<String, String> = emptyMap(),
    val employerAliases: List<String> = emptyList(),
    val defaultRegions: List<String> = listOf("CZ-ALL"),
    val directEmployer: Boolean = true,
    val parserVersion: Int = 1,
    val enabled: Boolean = true,
    val verification: String = "http_200",
    val maxRequestsPerDay: Int = 12,
    val selectorRules: SelectorRuleSet? = null
)

data class PortalsPack(
    val metadata: PortalPackMetadata,
    val portals: List<PortalSourceConfig>
)

data class DirectCompaniesPack(
    val metadata: PortalPackMetadata,
    val sectors: List<CompanySector>,
    val companies: List<DirectCompanySource>
) {
    fun companiesInSector(sectorId: String): List<DirectCompanySource> =
        companies.filter { it.sectorId == sectorId }

    fun resolveSelectedCompanies(
        selectedSectorIds: Set<String>,
        selectedCompanyIds: Set<String>
    ): List<DirectCompanySource> = companies.filter { company ->
        company.enabled && (company.sectorId in selectedSectorIds || company.id in selectedCompanyIds)
    }
}

sealed class PackImportResult {
    data class Activated(val packId: String, val packVersion: Int, val sha256: String) : PackImportResult()
    data class Rejected(val reason: String, val rolledBackToVersion: Int? = null) : PackImportResult()
}
