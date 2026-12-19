package cz.jobscout.app.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.data.model.EducationLevel
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.PreferredRemoteMode
import cz.jobscout.app.data.model.ProfileJsonCodec
import cz.jobscout.app.data.model.UserProfilePresets
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.profile.CvDocumentParser
import cz.jobscout.app.domain.profile.CvProfileExtractor
import cz.jobscout.app.domain.profile.ExtractedCvProfile
import cz.jobscout.app.domain.profile.LinkedInFetchResult
import cz.jobscout.app.ui.PortalWebViewActivity
import cz.jobscout.app.ui.theme.JobScoutSwitchDefaults
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.ui.theme.ScoutColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UserProfileSheet(
    existingProfile: UserProfileEntity?,
    activeAiResolution: ActiveEngineResolution,
    onSaveProfile: (UserProfileEntity) -> Unit,
    onDeleteProfile: () -> Unit,
    onCreateSearchFromProfile: (WorkProfileSnapshot) -> Unit,
    onExtractCvWithAi: suspend (String) -> AiTaskExecutors.AiCvProfileResult,
    onFetchLinkedInProfile: suspend (String) -> LinkedInFetchResult,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val initial = existingProfile ?: UserProfileEntity(id = 1)
    var optedOut by remember(existingProfile) { mutableStateOf(initial.optedOut) }
    var displayName by remember(existingProfile) { mutableStateOf(initial.displayName) }
    var ageText by remember(existingProfile) { mutableStateOf(initial.ageYears?.toString().orEmpty()) }
    var gender by remember(existingProfile) { mutableStateOf(initial.gender) }

    var lastOrTargetRole by remember(existingProfile) { mutableStateOf(initial.lastOrTargetRole) }
    var educationLevel by remember(existingProfile) { mutableStateOf(EducationLevel.fromId(initial.educationLevel)) }
    var skills by remember(existingProfile) { mutableStateOf(ProfileJsonCodec.decodeList(initial.skillsJson)) }
    var customSkillInput by remember { mutableStateOf("") }
    var languages by remember(existingProfile) { mutableStateOf(ProfileJsonCodec.decodeList(initial.languagesJson)) }
    var licenses by remember(existingProfile) { mutableStateOf(ProfileJsonCodec.decodeList(initial.licensesJson)) }
    var customLicenseInput by remember { mutableStateOf("") }
    var preferredLocationsText by remember(existingProfile) {
        mutableStateOf(ProfileJsonCodec.decodeList(initial.preferredLocationsJson).joinToString(", "))
    }
    var preferredRemoteMode by remember(existingProfile) { mutableStateOf(PreferredRemoteMode.fromId(initial.preferredRemoteMode)) }
    var preferredContracts by remember(existingProfile) { mutableStateOf(ProfileJsonCodec.decodeList(initial.preferredContractTypesJson)) }
    var minSalaryText by remember(existingProfile) { mutableStateOf(initial.minExpectedSalary?.toString().orEmpty()) }
    var importSource by remember(existingProfile) { mutableStateOf(initial.importSource) }

    var lastLoadedCvText by remember { mutableStateOf("") }
    var importFeedback by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    var pendingPreviewProfile by remember { mutableStateOf<Pair<ExtractedCvProfile, String>?>(null) }

    var showLinkedInDialog by remember { mutableStateOf(false) }
    var linkedInUrlInput by remember { mutableStateOf("") }
    var linkedInAuthWallUrl by remember { mutableStateOf<String?>(null) }
    var linkedInStatusNote by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    fun applyExtracted(extracted: ExtractedCvProfile, sourceTag: String) {
        optedOut = false
        if (extracted.lastOrTargetRole.isNotBlank()) lastOrTargetRole = extracted.lastOrTargetRole
        if (extracted.educationLevel != EducationLevel.NONE) educationLevel = extracted.educationLevel
        if (extracted.skills.isNotEmpty()) skills = (skills + extracted.skills).distinct().take(18)
        if (extracted.languages.isNotEmpty()) languages = (languages + extracted.languages).distinct().take(8)
        if (extracted.licenses.isNotEmpty()) licenses = (licenses + extracted.licenses).distinct().take(10)
        if (extracted.preferredLocations.isNotEmpty()) {
            val cur = preferredLocationsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            preferredLocationsText = (cur + extracted.preferredLocations).distinct().joinToString(", ")
        }
        if (extracted.preferredRemoteMode != PreferredRemoteMode.ANY) preferredRemoteMode = extracted.preferredRemoteMode
        if (extracted.preferredContractTypes.isNotEmpty()) {
            preferredContracts = (preferredContracts + extracted.preferredContractTypes).distinct()
        }
        importSource = sourceTag
    }

    fun buildCurrentEntity(): UserProfileEntity {
        val locs = preferredLocationsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return UserProfileEntity(
            id = 1,
            optedOut = optedOut,
            displayName = displayName.trim().take(60),
            ageYears = ageText.trim().toIntOrNull()?.takeIf { it in 15..99 },
            gender = gender.trim().take(24),
            lastOrTargetRole = lastOrTargetRole.trim().take(100),
            educationLevel = educationLevel.id,
            skillsJson = ProfileJsonCodec.encodeList(skills),
            languagesJson = ProfileJsonCodec.encodeList(languages),
            licensesJson = ProfileJsonCodec.encodeList(licenses),
            preferredLocationsJson = ProfileJsonCodec.encodeList(locs),
            preferredRemoteMode = preferredRemoteMode.id,
            preferredContractTypesJson = ProfileJsonCodec.encodeList(preferredContracts),
            minExpectedSalary = minSalaryText.trim().filter { it.isDigit() }.toIntOrNull()?.takeIf { it >= 10_000 },
            importSource = importSource.ifBlank { "manual" },
            updatedAtEpochMs = System.currentTimeMillis()
        )
    }

    val cvPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isImporting = true
        importFeedback = "Načítám dokument…"
        scope.launch {
            val extractedPair = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri)
                    val text = context.contentResolver.openInputStream(uri)?.use { stream ->
                        CvDocumentParser.extractText(stream, uri.lastPathSegment, mime)
                    }.orEmpty()
                    text to CvProfileExtractor.extractFromText(text)
                }.getOrNull()
            }
            isImporting = false
            if (extractedPair == null || extractedPair.first.isBlank()) {
                importFeedback = "Ze souboru se nepodařilo vytáhnout text. Zkus DOCX, TXT nebo textové PDF."
            } else {
                lastLoadedCvText = extractedPair.first
                val parsed = extractedPair.second
                if (parsed.hasAnyData()) {
                    pendingPreviewProfile = parsed to "cv_rules"
                    importFeedback = "Životopis načten offline. Zkontroluj návrh před uložením."
                } else {
                    importFeedback = "Text načten (" + extractedPair.first.length + " znaků), pravidlový parser ale nenašel jasné položky — zkus doplnit profil pomocí AI nebo ručně."
                }
            }
        }
    }

    val linkedInWebViewLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val pageText = result.data?.getStringExtra(PortalWebViewActivity.RESULT_EXTRACTED_TEXT).orEmpty()
            if (pageText.length >= 30) {
                lastLoadedCvText = pageText
                val parsed = CvProfileExtractor.extractFromText(pageText)
                pendingPreviewProfile = parsed to "linkedin"
                importFeedback = "Text ze stránky LinkedIn načten — zkontroluj návrh profilu."
                showLinkedInDialog = false
                linkedInAuthWallUrl = null
            } else {
                importFeedback = "Ze stránky se nepodařilo načíst dostatek textu profilu."
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScoutColors.CardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Můj profil",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = ScoutColors.InkPrimary
            )

            // Privacy & opt-out card
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ScoutColors.ForestLight,
                border = BorderStroke(1.dp, ScoutColors.ForestBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.ForestDark)
                        Text(
                            text = "Všechno zůstává jen v tvém telefonu. Jméno, věk ani pohlaví nikdy neovlivňují hodnocení ani AI.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.ForestDark
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Používat profil pro doporučení",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.InkPrimary
                        )
                        Switch(
                            checked = !optedOut,
                            onCheckedChange = { useProfile -> optedOut = !useProfile },
                            colors = JobScoutSwitchDefaults.colors()
                        )
                    }
                }
            }

            // Quick import actions (CV + LinkedIn)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Rychlé předvyplnění (volitelné)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ScoutColors.InkPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            cvPickerLauncher.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "text/plain"
                                )
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.ForestPrimary)
                        Spacer(Modifier.width(6.dp))
                        Text("Nahrát CV", color = ScoutColors.ForestPrimary)
                    }
                    OutlinedButton(
                        onClick = {
                            linkedInStatusNote = ""
                            linkedInAuthWallUrl = null
                            showLinkedInDialog = true
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.ForestPrimary)
                        Spacer(Modifier.width(6.dp))
                        Text("LinkedIn URL", color = ScoutColors.ForestPrimary)
                    }
                }

                if (lastLoadedCvText.isNotBlank() && activeAiResolution.ready) {
                    OutlinedButton(
                        onClick = {
                            if (isImporting) return@OutlinedButton
                            isImporting = true
                            importFeedback = "Připravuji návrh profilu pomocí AI…"
                            scope.launch {
                                val res = onExtractCvWithAi(lastLoadedCvText)
                                isImporting = false
                                importFeedback = res.statusNoteCz
                                pendingPreviewProfile = res.profile to (if (res.usedAi) "cv_ai" else "cv_rules")
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AiBadgeColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("✦ Vyplnit profil z CV pomocí AI", color = AiBadgeColors.Ink)
                    }
                }

                if (isImporting) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ScoutColors.ForestPrimary)
                        Text(importFeedback.ifBlank { "Zpracovávám…" }, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
                    }
                } else if (importFeedback.isNotBlank()) {
                    Text(importFeedback, style = MaterialTheme.typography.bodySmall, color = ScoutColors.ForestDark)
                }
            }

            if (optedOut) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScoutColors.PaperBg,
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Osobní profil je vypnutý. Aplikace nepoužívá žádná profilová data k doporučování ani k Automatickému hledání.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScoutColors.InkMuted,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                HorizontalDivider(color = ScoutColors.CardBorder)

                // Section 1: Personal (strictly non-scoring)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Osobní údaje (volitelné — mimo hodnocení i AI)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ScoutColors.InkPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it },
                            label = { Text("Jméno / oslovení") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = ageText,
                            onValueChange = { ageText = it.filter(Char::isDigit).take(2) },
                            label = { Text("Věk") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.6f)
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        UserProfilePresets.GENDER_OPTIONS.forEach { (id, label) ->
                            FilterChip(
                                selected = gender == id,
                                onClick = { gender = id },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ScoutColors.ForestLight,
                                    selectedLabelColor = ScoutColors.ForestDark
                                )
                            )
                        }
                    }
                }

                HorizontalDivider(color = ScoutColors.CardBorder)

                // Section 2: Work experience & skills
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Pracovní zkušenosti a dovednosti",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ScoutColors.InkPrimary
                    )
                    OutlinedTextField(
                        value = lastOrTargetRole,
                        onValueChange = { lastOrTargetRole = it },
                        label = { Text("Poslední nebo cílová pozice") },
                        placeholder = { Text("např. Finanční účetní, Projektový koordinátor…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Vzdělání", style = MaterialTheme.typography.labelMedium, color = ScoutColors.InkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EducationLevel.entries.forEach { lvl ->
                            FilterChip(
                                selected = educationLevel == lvl,
                                onClick = { educationLevel = lvl },
                                label = { Text(lvl.labelCz) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ScoutColors.ForestLight,
                                    selectedLabelColor = ScoutColors.ForestDark
                                )
                            )
                        }
                    }

                    Text("Dovednosti", style = MaterialTheme.typography.labelMedium, color = ScoutColors.InkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        (UserProfilePresets.COMMON_SKILLS + skills).distinct().forEach { skill ->
                            val selected = skill in skills
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    skills = if (selected) skills - skill else (skills + skill).distinct()
                                },
                                label = { Text(skill) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ScoutColors.ForestLight,
                                    selectedLabelColor = ScoutColors.ForestDark
                                )
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = customSkillInput,
                            onValueChange = { customSkillInput = it },
                            label = { Text("Přidat vlastní dovednost") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val clean = customSkillInput.trim()
                                if (clean.isNotEmpty()) {
                                    skills = (skills + clean).distinct()
                                    customSkillInput = ""
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = "Přidat", tint = ScoutColors.ForestPrimary)
                        }
                    }

                    Text("Jazyky", style = MaterialTheme.typography.labelMedium, color = ScoutColors.InkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        UserProfilePresets.COMMON_LANGUAGES.forEach { lang ->
                            val selected = lang in languages
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    languages = if (selected) languages - lang else (languages + lang).distinct()
                                },
                                label = { Text(lang) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ScoutColors.ForestLight,
                                    selectedLabelColor = ScoutColors.ForestDark
                                )
                            )
                        }
                    }

                    Text("Oprávnění a certifikace", style = MaterialTheme.typography.labelMedium, color = ScoutColors.InkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        (UserProfilePresets.COMMON_LICENSES + licenses).distinct().forEach { lic ->
                            val selected = lic in licenses
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    licenses = if (selected) licenses - lic else (licenses + lic).distinct()
                                },
                                label = { Text(lic) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ScoutColors.ForestLight,
                                    selectedLabelColor = ScoutColors.ForestDark
                                )
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = customLicenseInput,
                            onValueChange = { customLicenseInput = it },
                            label = { Text("Přidat vlastní oprávnění") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val clean = customLicenseInput.trim()
                                if (clean.isNotEmpty()) {
                                    licenses = (licenses + clean).distinct()
                                    customLicenseInput = ""
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = "Přidat", tint = ScoutColors.ForestPrimary)
                        }
                    }
                }

                HorizontalDivider(color = ScoutColors.CardBorder)

                // Section 3: Default filter preferences
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Výchozí preference pro filtry",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ScoutColors.InkPrimary
                    )
                    OutlinedTextField(
                        value = preferredLocationsText,
                        onValueChange = { preferredLocationsText = it },
                        label = { Text("Preferovaná města / kraje (oddělené čárkou)") },
                        placeholder = { Text("např. Brno, Blansko") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Práce z domova", style = MaterialTheme.typography.labelMedium, color = ScoutColors.InkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PreferredRemoteMode.entries.forEach { mode ->
                            FilterChip(
                                selected = preferredRemoteMode == mode,
                                onClick = { preferredRemoteMode = mode },
                                label = { Text(mode.labelCz) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ScoutColors.ForestLight,
                                    selectedLabelColor = ScoutColors.ForestDark
                                )
                            )
                        }
                    }

                    Text("Typ úvazku", style = MaterialTheme.typography.labelMedium, color = ScoutColors.InkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EmploymentType.entries.forEach { emp ->
                            val selected = emp.id in preferredContracts
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    preferredContracts = if (selected) preferredContracts - emp.id else (preferredContracts + emp.id).distinct()
                                },
                                label = { Text(emp.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ScoutColors.ForestLight,
                                    selectedLabelColor = ScoutColors.ForestDark
                                )
                            )
                        }
                    }

                    OutlinedTextField(
                        value = minSalaryText,
                        onValueChange = { minSalaryText = it.filter(Char::isDigit).take(6) },
                        label = { Text("Minimální očekávaná mzda (Kč / měsíc)") },
                        placeholder = { Text("např. 45000") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = {
                            val entity = buildCurrentEntity()
                            onSaveProfile(entity)
                            val snap = WorkProfileSnapshot(
                                lastOrTargetRole = entity.lastOrTargetRole,
                                educationLevel = EducationLevel.fromId(entity.educationLevel),
                                skills = ProfileJsonCodec.decodeList(entity.skillsJson),
                                languages = ProfileJsonCodec.decodeList(entity.languagesJson),
                                licenses = ProfileJsonCodec.decodeList(entity.licensesJson),
                                preferredLocations = ProfileJsonCodec.decodeList(entity.preferredLocationsJson),
                                preferredRemoteMode = PreferredRemoteMode.fromId(entity.preferredRemoteMode),
                                preferredContractTypes = ProfileJsonCodec.decodeList(entity.preferredContractTypesJson),
                                minExpectedSalary = entity.minExpectedSalary
                            )
                            onDismiss()
                            onCreateSearchFromProfile(snap)
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.ForestPrimary)
                        Spacer(Modifier.width(6.dp))
                        Text("Použít jako výchozí pro nový filtr", color = ScoutColors.ForestPrimary)
                    }
                }
            }

            HorizontalDivider(color = ScoutColors.CardBorder)

            // Save / Delete footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (existingProfile != null) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ScoutColors.WarnBorder)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Smazat profil", modifier = Modifier.size(18.dp), tint = ScoutColors.WarnInk)
                    }
                }
                Button(
                    onClick = {
                        onSaveProfile(buildCurrentEntity())
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Uložit profil")
                }
            }

            Spacer(Modifier.height(14.dp))
        }
    }

    // Preview & confirm dialog for CV / LinkedIn extraction
    pendingPreviewProfile?.let { (preview, sourceTag) ->
        AlertDialog(
            onDismissRequest = { pendingPreviewProfile = null },
            title = {
                Text(
                    if (sourceTag == "cv_ai") "Návrh profilu z CV (AI)"
                    else if (sourceTag == "linkedin") "Návrh profilu z LinkedIn"
                    else "Návrh profilu z CV (offline)"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Zkontroluj, co se podařilo rozpoznat. Osobní údaje (věk, pohlaví, kontakt) se nepřebírají.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                    if (preview.lastOrTargetRole.isNotBlank()) {
                        Text("Pozice: " + preview.lastOrTargetRole, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                    if (preview.educationLevel != EducationLevel.NONE) {
                        Text("Vzdělání: " + preview.educationLevel.labelCz, style = MaterialTheme.typography.bodySmall)
                    }
                    if (preview.skills.isNotEmpty()) {
                        Text("Dovednosti: " + preview.skills.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                    }
                    if (preview.languages.isNotEmpty()) {
                        Text("Jazyky: " + preview.languages.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                    }
                    if (preview.licenses.isNotEmpty()) {
                        Text("Oprávnění: " + preview.licenses.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                    }
                    if (preview.preferredLocations.isNotEmpty()) {
                        Text("Lokality: " + preview.preferredLocations.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        applyExtracted(preview, sourceTag)
                        pendingPreviewProfile = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                ) {
                    Text("Doplnit do profilu")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPreviewProfile = null }) {
                    Text("Zrušit")
                }
            }
        )
    }

    // LinkedIn URL dialog
    if (showLinkedInDialog) {
        AlertDialog(
            onDismissRequest = { showLinkedInDialog = false },
            title = { Text("Načíst z LinkedIn URL") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Zadej odkaz na svůj profil (např. https://www.linkedin.com/in/jmeno). Tip: můžeš také na LinkedInu použít „Uložit do PDF“ a nahrát ho přes Nahrát CV.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                    OutlinedTextField(
                        value = linkedInUrlInput,
                        onValueChange = { linkedInUrlInput = it },
                        label = { Text("URL LinkedIn profilu") },
                        placeholder = { Text("https://www.linkedin.com/in/...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (linkedInStatusNote.isNotBlank()) {
                        Text(linkedInStatusNote, style = MaterialTheme.typography.bodySmall, color = ScoutColors.WarnInk)
                    }
                    linkedInAuthWallUrl?.let { authUrl ->
                        Button(
                            onClick = {
                                val intent = PortalWebViewActivity.createProfileImportIntent(
                                    context = context,
                                    url = authUrl,
                                    title = "LinkedIn profil"
                                )
                                linkedInWebViewLauncher.launch(intent)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Otevřít LinkedIn a načíst stránku")
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isImporting) return@Button
                        isImporting = true
                        linkedInStatusNote = "Zkouším načíst veřejný profil…"
                        linkedInAuthWallUrl = null
                        scope.launch {
                            val res = onFetchLinkedInProfile(linkedInUrlInput)
                            isImporting = false
                            when (res) {
                                is LinkedInFetchResult.Success -> {
                                    lastLoadedCvText = res.rawText
                                    pendingPreviewProfile = res.profile to "linkedin"
                                    showLinkedInDialog = false
                                }
                                is LinkedInFetchResult.AuthWallRequired -> {
                                    linkedInStatusNote = res.reasonCz
                                    linkedInAuthWallUrl = res.normalizedUrl
                                }
                                is LinkedInFetchResult.InvalidUrl -> {
                                    linkedInStatusNote = res.reasonCz
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                ) {
                    Text("Načíst")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLinkedInDialog = false }) {
                    Text("Zavřít")
                }
            }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Smazat osobní profil?") },
            text = { Text("Všechny údaje z tvého profilu budou trvale smazány z telefonu.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        onDeleteProfile()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.WarnInk)
                ) {
                    Text("Smazat")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Zrušit")
                }
            }
        )
    }
}
