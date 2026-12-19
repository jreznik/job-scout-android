package cz.jobscout.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.data.model.EducationLevel
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.HomeOfficeMode
import cz.jobscout.app.data.model.PreferredRemoteMode
import cz.jobscout.app.data.model.ProfileJsonCodec
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.data.model.toWorkProfileSnapshot
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.background.CheckProgress
import cz.jobscout.app.domain.filter.SalaryParser
import cz.jobscout.app.domain.process.ProcessItem
import cz.jobscout.app.ui.theme.ScoutColors
import kotlinx.coroutines.launch

/**
 * Pure gating policy: the 3-step onboarding wizard auto-opens strictly ONCE on a clean first run
 * (when persisted profiles have loaded, wizardCompleted == false, and no saved searches exist yet).
 * Existing users upgrading from v0.7.x are NEVER interrupted.
 */
object OnboardingWizardPolicy {
    const val STEP_COUNT = 3

    fun shouldAutoShow(loadedProfiles: ProfileState?, dismissedThisSession: Boolean): Boolean {
        if (loadedProfiles == null) return false
        if (dismissedThisSession) return false
        return !loadedProfiles.wizardCompleted && loadedProfiles.profiles.isEmpty()
    }
}

data class OnboardingSearchDraft(
    val keywords: String = "",
    val city: String = "Brno",
    val homeOfficePreferred: Boolean = false,
    val partTimePreferred: Boolean = false
)

/**
 * Strictly anonymized sample data for the onboarding wizard (no real person's name).
 */
object OnboardingSampleData {
    const val EXAMPLE_SUMMARY_LINE = "Administrativa, back-office a podpora zákazníků · Brno · částečný úvazek / home office"
    const val EXAMPLE_SKILLS_LINE = "MS Excel, administrativa, komunikace s klienty, angličtina"

    fun sampleWorkProfile(): WorkProfileSnapshot = WorkProfileSnapshot(
        lastOrTargetRole = "Administrativa, back-office a podpora zákazníků",
        educationLevel = EducationLevel.HIGH_SCHOOL,
        skills = listOf("MS Excel", "Administrativa", "Komunikace s klienty", "Zákaznická podpora", "Fakturace"),
        languages = listOf("Čeština", "Angličtina"),
        licenses = emptyList(),
        preferredLocations = listOf("Brno"),
        preferredRemoteMode = PreferredRemoteMode.HYBRID,
        preferredContractTypes = listOf("HPP", "Zkrácený úvazek"),
        minExpectedSalary = null
    )

    fun sampleUserProfileEntity(now: Long = System.currentTimeMillis()): UserProfileEntity {
        val snap = sampleWorkProfile()
        return UserProfileEntity(
            id = 1,
            optedOut = false,
            displayName = "",
            ageYears = null,
            gender = "",
            lastOrTargetRole = snap.lastOrTargetRole,
            educationLevel = snap.educationLevel.id,
            skillsJson = ProfileJsonCodec.encodeList(snap.skills),
            languagesJson = ProfileJsonCodec.encodeList(snap.languages),
            licensesJson = ProfileJsonCodec.encodeList(snap.licenses),
            preferredLocationsJson = ProfileJsonCodec.encodeList(snap.preferredLocations),
            preferredRemoteMode = snap.preferredRemoteMode.id,
            preferredContractTypesJson = ProfileJsonCodec.encodeList(snap.preferredContractTypes),
            minExpectedSalary = snap.minExpectedSalary,
            importSource = "Ukázkový profil (můžeš kdykoli upravit nebo smazat)",
            updatedAtEpochMs = now
        )
    }

    fun sampleSearchDraft(): OnboardingSearchDraft = OnboardingSearchDraft(
        keywords = "administrativa, back-office, podpora",
        city = "Brno",
        homeOfficePreferred = true,
        partTimePreferred = true
    )

    fun prefillSearchDraft(profile: WorkProfileSnapshot?): OnboardingSearchDraft {
        if (profile == null || !profile.hasWorkData()) {
            return OnboardingSearchDraft(keywords = "", city = "Brno")
        }
        val kwParts = buildList {
            if (profile.lastOrTargetRole.isNotBlank()) add(profile.lastOrTargetRole)
            else addAll(profile.skills.take(3))
        }
        val city = profile.preferredLocations.firstOrNull { it.isNotBlank() } ?: "Brno"
        val ho = profile.preferredRemoteMode == PreferredRemoteMode.HYBRID ||
            profile.preferredRemoteMode == PreferredRemoteMode.REMOTE
        val partTime = profile.preferredContractTypes.any {
            it.contains("zkrác", ignoreCase = true) ||
                it.contains("částeč", ignoreCase = true) ||
                it.contains("part", ignoreCase = true)
        }
        return OnboardingSearchDraft(
            keywords = kwParts.joinToString(", ").take(120),
            city = city,
            homeOfficePreferred = ho,
            partTimePreferred = partTime
        )
    }

    fun toSearchProfile(draft: OnboardingSearchDraft): Pair<String, FilterConfig> {
        val kwList = draft.keywords
            .split(",", ";", "\n")
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
        val cleanCity = draft.city.trim()
        val employment = buildList {
            if (draft.partTimePreferred) {
                add(EmploymentType.PART_TIME.id)
                add(EmploymentType.FULL_TIME_HPP.id)
            }
        }
        val hoModes = if (draft.homeOfficePreferred) {
            listOf(HomeOfficeMode.HYBRID.id, HomeOfficeMode.FULL_REMOTE.id)
        } else emptyList()

        val base = FilterConfig.blank().copy(
            locationFilterEnabled = cleanCity.isNotBlank(),
            localityCities = if (cleanCity.isNotBlank()) listOf(cleanCity) else emptyList(),
            wholeCzechia = cleanCity.isBlank(),
            allowWiderAreaWithHomeOffice = true,
            homeOfficeModes = hoModes,
            employmentTypes = employment,
            fieldFilterEnabled = kwList.isNotEmpty(),
            selectedFields = emptyList(),
            fieldKeywords = kwList,
            customPositiveKeywords = kwList,
            salaryFilterEnabled = false,
            requireStatedSalary = false
        )
        val name = buildString {
            val firstKw = kwList.firstOrNull()?.replaceFirstChar { it.uppercase() }
            if (!firstKw.isNullOrBlank()) append(firstKw)
            if (cleanCity.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(cleanCity)
            }
            if (isEmpty()) append("Moje první hledání")
        }.take(48)
        return name to base
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingWizardScreen(
    userProfile: UserProfileEntity?,
    jobs: List<JobListingEntity>,
    processItemsByJobId: Map<String, ProcessItem>,
    isChecking: Boolean,
    checkProgress: CheckProgress?,
    activeAiResolution: ActiveEngineResolution,
    onOpenUserProfile: () -> Unit,
    onApplySampleProfile: (UserProfileEntity) -> Unit,
    onRunLiveSearch: suspend (existingProfileId: String?, name: String, config: FilterConfig) -> Pair<String, String?>,
    onToggleFavorite: (String) -> Unit,
    onDismissJob: (String) -> Unit,
    onOpenSettingsAi: () -> Unit,
    onSkipAll: () -> Unit,
    onFinish: () -> Unit
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val workProfile = remember(userProfile) { userProfile?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY }

    var keywords by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("Brno") }
    var homeOfficePreferred by rememberSaveable { mutableStateOf(false) }
    var partTimePreferred by rememberSaveable { mutableStateOf(false) }
    var userEditedSearch by rememberSaveable { mutableStateOf(false) }

    var createdSearchId by rememberSaveable { mutableStateOf<String?>(null) }
    var liveSearchTriggered by rememberSaveable { mutableStateOf(false) }
    var liveSearchMessage by remember { mutableStateOf<String?>(null) }
    var localRunning by remember { mutableStateOf(false) }

    LaunchedEffect(workProfile) {
        if (!userEditedSearch && workProfile.hasWorkData()) {
            val pre = OnboardingSampleData.prefillSearchDraft(workProfile)
            keywords = pre.keywords
            city = pre.city
            homeOfficePreferred = pre.homeOfficePreferred
            partTimePreferred = pre.partTimePreferred
        }
    }

    BackHandler {
        if (step > 0) step -= 1 else onSkipAll()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScoutColors.PaperBg)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        // Top progress header + always-visible Skip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Krok " + (step + 1) + " z " + OnboardingWizardPolicy.STEP_COUNT,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = ScoutColors.ForestDark
            )
            TextButton(onClick = onSkipAll) {
                Text("Přeskočit", color = ScoutColors.InkMuted)
            }
        }
        LinearProgressIndicator(
            progress = { (step + 1f) / OnboardingWizardPolicy.STEP_COUNT.toFloat() },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = ScoutColors.ForestPrimary,
            trackColor = ScoutColors.ForestLight
        )
        Spacer(Modifier.height(14.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (step) {
                0 -> OnboardingStepProfile(
                    workProfile = workProfile,
                    sourceNote = userProfile?.importSource.orEmpty(),
                    onOpenUserProfile = onOpenUserProfile,
                    onApplySampleProfile = {
                        onApplySampleProfile(OnboardingSampleData.sampleUserProfileEntity())
                    }
                )
                1 -> OnboardingStepLiveSearch(
                    keywords = keywords,
                    onKeywordsChange = { keywords = it; userEditedSearch = true },
                    city = city,
                    onCityChange = { city = it; userEditedSearch = true },
                    homeOfficePreferred = homeOfficePreferred,
                    onToggleHomeOffice = { homeOfficePreferred = !homeOfficePreferred; userEditedSearch = true },
                    partTimePreferred = partTimePreferred,
                    onTogglePartTime = { partTimePreferred = !partTimePreferred; userEditedSearch = true },
                    onApplySampleSearch = {
                        val sample = OnboardingSampleData.sampleSearchDraft()
                        keywords = sample.keywords
                        city = sample.city
                        homeOfficePreferred = sample.homeOfficePreferred
                        partTimePreferred = sample.partTimePreferred
                        userEditedSearch = true
                    },
                    isBusy = isChecking || localRunning,
                    checkProgress = checkProgress,
                    liveSearchTriggered = liveSearchTriggered,
                    liveSearchMessage = liveSearchMessage,
                    previewJobs = jobs.take(3),
                    processItemsByJobId = processItemsByJobId,
                    onRunLiveSearch = {
                        if (localRunning || isChecking) return@OnboardingStepLiveSearch
                        val draft = OnboardingSearchDraft(
                            keywords = keywords,
                            city = city,
                            homeOfficePreferred = homeOfficePreferred,
                            partTimePreferred = partTimePreferred
                        )
                        val (name, config) = OnboardingSampleData.toSearchProfile(draft)
                        localRunning = true
                        liveSearchTriggered = true
                        liveSearchMessage = null
                        scope.launch {
                            try {
                                val (id, msg) = onRunLiveSearch(createdSearchId, name, config)
                                createdSearchId = id
                                liveSearchMessage = msg
                            } finally {
                                localRunning = false
                            }
                        }
                    },
                    onToggleFavorite = onToggleFavorite,
                    onDismissJob = onDismissJob
                )
                2 -> OnboardingStepAiModes(
                    activeAiResolution = activeAiResolution,
                    onOpenSettingsAi = onOpenSettingsAi
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        HorizontalDivider(color = ScoutColors.CardBorder)
        Spacer(Modifier.height(10.dp))

        // Bottom navigation bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (step > 0) {
                OutlinedButton(
                    onClick = { step -= 1 },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Zpět")
                }
            } else {
                TextButton(onClick = { step = 1 }) {
                    Text("Přeskočit profil", color = ScoutColors.InkMuted)
                }
            }
            Spacer(Modifier.weight(1f))
            if (step == 1) {
                TextButton(onClick = { step = 2 }) {
                    Text("Přeskočit krok", color = ScoutColors.InkMuted)
                }
            }
            Button(
                onClick = {
                    if (step < OnboardingWizardPolicy.STEP_COUNT - 1) step += 1 else onFinish()
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScoutColors.ForestPrimary,
                    contentColor = ScoutColors.OnForestPrimary
                )
            ) {
                Text(
                    when (step) {
                        0 -> "Pokračovat"
                        1 -> "Pokračovat"
                        else -> "Dokončit a otevřít nabídky"
                    }
                )
            }
        }
    }
}

@Composable
private fun OnboardingStepProfile(
    workProfile: WorkProfileSnapshot,
    sourceNote: String,
    onOpenUserProfile: () -> Unit,
    onApplySampleProfile: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.PersonOutline, contentDescription = null, tint = ScoutColors.ForestPrimary)
        Text(
            text = "Tvůj profil (nepovinný)",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = ScoutColors.InkPrimary
        )
    }
    Text(
        text = "Když si doplníš pár dovedností nebo nahraješ životopis, JobScout lépe seřadí nabídky, předvyplní první hledání a u konkrétních pozic ti ukáže, co v CV vypíchnout.",
        style = MaterialTheme.typography.bodyMedium,
        color = ScoutColors.InkPrimary
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ScoutColors.ForestLight,
        border = BorderStroke(1.dp, ScoutColors.ForestBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(Icons.Outlined.Shield, contentDescription = null, tint = ScoutColors.ForestDark, modifier = Modifier.size(20.dp))
            Text(
                text = "Vše zůstává jen v tvém telefonu. Jméno, věk ani pohlaví nikdy nevstupují do filtrování, hodnocení ani do AI.",
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.ForestDark
            )
        }
    }

    if (workProfile.hasWorkData()) {
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
            border = BorderStroke(1.dp, ScoutColors.ForestBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Profil je připravený", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ScoutColors.ForestDark)
                if (workProfile.lastOrTargetRole.isNotBlank()) {
                    Text(workProfile.lastOrTargetRole, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = ScoutColors.InkPrimary)
                }
                if (workProfile.skills.isNotEmpty()) {
                    Text("Dovednosti: " + workProfile.skills.take(6).joinToString(", "), style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
                }
                if (workProfile.preferredLocations.isNotEmpty()) {
                    Text("Lokalita: " + workProfile.preferredLocations.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
                }
                if (sourceNote.isNotBlank()) {
                    Text(sourceNote, style = MaterialTheme.typography.labelSmall, color = ScoutColors.InkMuted)
                }
                OutlinedButton(onClick = onOpenUserProfile, shape = RoundedCornerShape(10.dp)) {
                    Text("Upravit profil")
                }
            }
        }
    }

    // Anonymized example card
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Ukázkový příklad profilu", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = ScoutColors.InkMuted)
            Text(OnboardingSampleData.EXAMPLE_SUMMARY_LINE, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = ScoutColors.InkPrimary)
            Text(OnboardingSampleData.EXAMPLE_SKILLS_LINE, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
        }
    }

    Button(
        onClick = onOpenUserProfile,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ScoutColors.ForestPrimary,
            contentColor = ScoutColors.OnForestPrimary
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Nahrát CV / LinkedIn / vyplnit ručně")
    }

    FilledTonalButton(
        onClick = onApplySampleProfile,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Vyzkoušet ukázkový profil (lze kdykoli smazat)")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnboardingStepLiveSearch(
    keywords: String,
    onKeywordsChange: (String) -> Unit,
    city: String,
    onCityChange: (String) -> Unit,
    homeOfficePreferred: Boolean,
    onToggleHomeOffice: () -> Unit,
    partTimePreferred: Boolean,
    onTogglePartTime: () -> Unit,
    onApplySampleSearch: () -> Unit,
    isBusy: Boolean,
    checkProgress: CheckProgress?,
    liveSearchTriggered: Boolean,
    liveSearchMessage: String?,
    previewJobs: List<JobListingEntity>,
    processItemsByJobId: Map<String, ProcessItem>,
    onRunLiveSearch: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDismissJob: (String) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = ScoutColors.ForestPrimary)
        Text(
            text = "První uložené hledání naživo",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = ScoutColors.InkPrimary
        )
    }
    Text(
        text = "Nastav si obor a město — nebo zkus jedním klepnutím ukázku a hned uvidíš živé nabídky z českých portálů.",
        style = MaterialTheme.typography.bodyMedium,
        color = ScoutColors.InkPrimary
    )

    FilledTonalButton(
        onClick = onApplySampleSearch,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text("Použít ukázku: Administrativa · Brno")
    }

    OutlinedTextField(
        value = keywords,
        onValueChange = onKeywordsChange,
        label = { Text("Obor nebo klíčová slova") },
        placeholder = { Text("např. administrativa, účetní, podpora") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = city,
        onValueChange = onCityChange,
        label = { Text("Město nebo lokalita") },
        placeholder = { Text("např. Brno") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FilterChip(
            selected = homeOfficePreferred,
            onClick = onToggleHomeOffice,
            label = { Text("Home office") },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = ScoutColors.ForestLight,
                selectedLabelColor = ScoutColors.ForestDark
            )
        )
        FilterChip(
            selected = partTimePreferred,
            onClick = onTogglePartTime,
            label = { Text("Částečný / zkrácený úvazek") },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = ScoutColors.ForestLight,
                selectedLabelColor = ScoutColors.ForestDark
            )
        )
    }

    Button(
        onClick = onRunLiveSearch,
        enabled = !isBusy,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ScoutColors.ForestPrimary,
            contentColor = ScoutColors.OnForestPrimary
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ScoutColors.OnForestPrimary)
            Spacer(Modifier.width(8.dp))
            val progText = checkProgress?.let { "Načítám portály (" + it.done + "/" + it.total + ")…" } ?: "Načítám živé nabídky…"
            Text(progText)
        } else {
            Text("Načíst živé nabídky")
        }
    }

    if (!liveSearchMessage.isNullOrBlank()) {
        Text(liveSearchMessage, style = MaterialTheme.typography.bodySmall, color = ScoutColors.WarnInk)
    }

    if (liveSearchTriggered && !isBusy) {
        if (previewJobs.isEmpty()) {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                border = BorderStroke(1.dp, ScoutColors.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Zatím se nenašly odpovídající nabídky (můžeš zkusit širší slova nebo pokračovat a doladit filtry v Nabídkách).",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            Text(
                text = "Zkus si rovnou vytřídit první nabídky — každé ♡ nebo ✕ postupně učí hledání Automatické.",
                style = MaterialTheme.typography.labelMedium,
                color = ScoutColors.ForestDark
            )
            previewJobs.forEach { job ->
                val proc = processItemsByJobId[job.id]
                val salary = SalaryParser.formatDisplay(job.salaryMin, job.salaryMax, job.salaryText)
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = job.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.InkPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = listOf(job.company, job.location, salary.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        InterestActionBar(
                            selected = proc != null || job.isFavorite,
                            selectedLabel = interestSelectedLabel(proc),
                            onDislike = { onDismissJob(job.id) },
                            onLike = { onToggleFavorite(job.id) },
                            buttonHeight = 38.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingStepAiModes(
    activeAiResolution: ActiveEngineResolution,
    onOpenSettingsAi: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = ScoutColors.ForestPrimary)
        Text(
            text = "AI pomocník — na tobě záleží",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = ScoutColors.InkPrimary
        )
    }
    Text(
        text = "JobScout funguje naplno i bez AI. Kdykoli si ale můžeš zapnout lokální model v telefonu nebo vlastní cloudové API podle toho, co preferuješ.",
        style = MaterialTheme.typography.bodyMedium,
        color = ScoutColors.InkPrimary
    )

    // Mode 1: Without AI
    AiModeComparisonCard(
        icon = Icons.Outlined.Shield,
        title = "Bez AI (výchozí — vše funguje hned)",
        badge = if (!activeAiResolution.ready) "Aktivní" else null,
        body = "100 % offline a zdarma. Vyhledávání, filtry, synonyma, učení z ♡/✕ i porovnání dovedností z CV běží pravidlově bez posílání dat kamkoli.",
        meta = "Soukromí: maximum · Cena: zdarma · Rychlost: okamžitá"
    )

    // Mode 2: Local on-device AI
    AiModeComparisonCard(
        icon = Icons.Outlined.PhoneAndroid,
        title = "Lokální AI v telefonu (Gemma 4 / AICore)",
        badge = if (activeAiResolution.ready && !activeAiResolution.engine.isCloud) "Aktivní" else null,
        body = "Model se jednou stáhne do telefonu (~1,5–3 GB), pak běží zdarma a 100 % soukromě bez odesílání dat ven. Skvělý na rychlá shrnutí a orientační hodnocení, ale je pomalejší a méně přesný než velké cloudové modely — záleží na výkonu telefonu.",
        meta = "Soukromí: 100 % v telefonu · Cena: zdarma · Kvalita: orientační"
    ) {
        OutlinedButton(
            onClick = onOpenSettingsAi,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Stáhnout / vybrat lokální model")
        }
    }

    // Mode 3: Cloud API
    AiModeComparisonCard(
        icon = Icons.Outlined.Cloud,
        title = "Cloudové modely přes vlastní API klíč",
        badge = if (activeAiResolution.ready && activeAiResolution.engine.isCloud) "Aktivní" else null,
        body = "Claude (Anthropic), Gemini (Google), ChatGPT (OpenAI) nebo Grok (xAI). Text inzerátu se posílá vybranému poskytovateli na tvůj vlastní účet (platíš jen reálnou spotřebu — většinou haléře za inzerát), ale dostaneš nejvyšší kvalitu rozboru, přesnější pochopení požadavků a nejlepší doporučení k úpravě CV.",
        meta = "Soukromí: přes tvůj API účet · Cena: haléře / dotaz · Kvalita: nejvyšší"
    ) {
        OutlinedButton(
            onClick = onOpenSettingsAi,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Nastavit API klíč")
        }
    }
}

@Composable
private fun AiModeComparisonCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    badge: String?,
    body: String,
    meta: String,
    action: (@Composable () -> Unit)? = null
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, if (badge != null) ScoutColors.ForestBorder else ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    Icon(icon, contentDescription = null, tint = ScoutColors.ForestPrimary, modifier = Modifier.size(20.dp))
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ScoutColors.InkPrimary)
                }
                if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ScoutColors.ForestLight,
                        border = BorderStroke(1.dp, ScoutColors.ForestBorder)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.ForestDark,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            Text(body, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkPrimary)
            Text(meta, style = MaterialTheme.typography.labelSmall, color = ScoutColors.InkMuted)
            if (action != null) {
                action()
            }
        }
    }
}
