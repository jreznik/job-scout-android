package cz.jobscout.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.InterviewRoundEntity
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.InterviewFormat
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.HrJargonReport
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.ai.OnDeviceJobOrchestrator
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.domain.filter.SalaryParser
import cz.jobscout.app.domain.process.CelebrationMessage
import cz.jobscout.app.domain.process.ProcessItem
import cz.jobscout.app.domain.process.ProcessTrackerEngine
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.ui.theme.ScoutColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProcessDetailSheet(
    item: ProcessItem,
    onDismiss: () -> Unit,
    onUpdateStage: (ProcessStage) -> Unit,
    onUpdateCvSentDate: (Long?) -> Unit,
    onUpdateStartDate: (Long?) -> Unit,
    onSaveDetails: (contactName: String, contactEmail: String, contactPhone: String, expectedSalary: String, notes: String) -> Unit,
    onAddRound: (label: String, scheduledAtEpochMs: Long?, format: InterviewFormat, note: String) -> Unit,
    onToggleRoundCompleted: (Long) -> Unit,
    onDeleteRound: (Long) -> Unit,
    onRemoveFromProcess: () -> Unit,
    onOpenInApp: (url: String, title: String) -> Unit,
    onOpenInChrome: (url: String) -> Unit,
    onShare: () -> Unit,
    onFetchFullDescription: (suspend (JobListingEntity, Boolean) -> JobListingEntity)? = null,
    activeAiResolution: ActiveEngineResolution = ActiveEngineResolution(AiEngine.RULES, "", false, ""),
    onExplainJobWithAi: (suspend (JobListingEntity) -> HrJargonReport)? = null,
    localAiDiagnostics: LocalAiDiagnostics = LocalAiDiagnostics(),
    onResetLocalGemmaCrashGuard: () -> Unit = {}
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var contactName by remember(item.job.id) { mutableStateOf(item.application.contactName) }
    var contactEmail by remember(item.job.id) { mutableStateOf(item.application.contactEmail) }
    var contactPhone by remember(item.job.id) { mutableStateOf(item.application.contactPhone) }
    var expectedSalary by remember(item.job.id) { mutableStateOf(item.application.expectedSalary) }
    var notes by remember(item.job.id) { mutableStateOf(item.application.notes) }
    var detailsDirty by remember(item.job.id) { mutableStateOf(false) }

    var stageHint by remember(item.job.id) { mutableStateOf<String?>(null) }
    var celebrationDialog by remember { mutableStateOf<CelebrationMessage?>(null) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    var showAddRoundDialog by remember { mutableStateOf(false) }
    var showCvDatePicker by remember { mutableStateOf(false) }
    var showStartDatePicker by remember { mutableStateOf(false) }

    var listingExpanded by remember(item.job.id) { mutableStateOf(false) }
    var currentJob by remember(item.job.id, item.job.fullDescription) { mutableStateOf(item.job) }
    var isLoadingFullDesc by remember(item.job.id) { mutableStateOf(false) }
    var jargon by remember(item.job.id, currentJob.fullDescription, currentJob.snippet) {
        mutableStateOf(OnDeviceJobOrchestrator.evaluateHrJargon(currentJob))
    }
    var isExplainingWithAi by remember(item.job.id) { mutableStateOf(false) }

    // Debounced auto-save for contact/notes/salary fields
    LaunchedEffect(contactName, contactEmail, contactPhone, expectedSalary, notes, detailsDirty) {
        if (!detailsDirty) return@LaunchedEffect
        delay(500)
        onSaveDetails(contactName, contactEmail, contactPhone, expectedSalary, notes)
        detailsDirty = false
    }

    // Flush any unsaved text when closing the sheet
    DisposableEffect(item.job.id) {
        onDispose {
            if (detailsDirty) {
                onSaveDetails(contactName, contactEmail, contactPhone, expectedSalary, notes)
            }
        }
    }

    // Fetch full job description lazily only when user expands "Zobrazit inzerát"
    LaunchedEffect(listingExpanded, item.job.id) {
        if (listingExpanded && onFetchFullDescription != null && currentJob.fullDescription.isBlank()) {
            isLoadingFullDesc = true
            try {
                currentJob = onFetchFullDescription(currentJob, false)
            } catch (_: Throwable) {
                // keep snippet fallback
            } finally {
                isLoadingFullDesc = false
            }
        }
    }

    celebrationDialog?.let { msg ->
        AlertDialog(
            onDismissRequest = { celebrationDialog = null },
            containerColor = ScoutColors.CardSurface,
            title = {
                Text(
                    text = msg.titleCz,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ScoutColors.ForestPrimary
                )
            },
            text = {
                Text(
                    text = msg.bodyCz,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ScoutColors.InkPrimary
                )
            },
            confirmButton = {
                Button(
                    onClick = { celebrationDialog = null },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ScoutColors.ForestPrimary,
                        contentColor = ScoutColors.OnForestPrimary
                    )
                ) {
                    Text("Díky")
                }
            }
        )
    }

    if (showRemoveConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            containerColor = ScoutColors.CardSurface,
            title = { Text("Odebrat z V procesu?") },
            text = {
                Text(
                    "Smažou se uložené poznámky, kontakty i kola pohovorů u této nabídky. Samotný inzerát zůstane v Nabídkách.",
                    color = ScoutColors.InkMuted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRemoveConfirm = false
                        detailsDirty = false
                        onRemoveFromProcess()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ScoutColors.WarnInk,
                        contentColor = ScoutColors.OnWarnInk
                    )
                ) {
                    Text("Odebrat")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveConfirm = false }) {
                    Text("Zrušit")
                }
            }
        )
    }

    if (showCvDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = item.application.cvSentAtEpochMs ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showCvDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { onUpdateCvSentDate(utcDateMillisToLocalNoon(it)) }
                    showCvDatePicker = false
                }) { Text("Vybrat") }
            },
            dismissButton = {
                TextButton(onClick = { showCvDatePicker = false }) { Text("Zrušit") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showStartDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = item.application.startDateEpochMs ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showStartDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { onUpdateStartDate(utcDateMillisToLocalNoon(it)) }
                    showStartDatePicker = false
                }) { Text("Vybrat") }
            },
            dismissButton = {
                TextButton(onClick = { showStartDatePicker = false }) { Text("Zrušit") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showAddRoundDialog) {
        AddInterviewRoundDialog(
            nextRoundNumber = (item.rounds.maxOfOrNull { it.roundNumber } ?: 0) + 1,
            onDismiss = { showAddRoundDialog = false },
            onSave = { label, scheduledMs, format, note ->
                onAddRound(label, scheduledMs, format, note)
                showAddRoundDialog = false
            }
        )
    }

    val formattedSalary = remember(currentJob.salaryMin, currentJob.salaryMax, currentJob.salaryText) {
        SalaryParser.formatDisplay(currentJob.salaryMin, currentJob.salaryMax, currentJob.salaryText)
    }
    val portalDisplayName = PortalId.fromId(currentJob.portalId)?.displayName
        ?: JobDeduplicator.sourceDisplayName(currentJob.portalId)

    ModalBottomSheet(
        onDismissRequest = {
            if (detailsDirty) {
                onSaveDetails(contactName, contactEmail, contactPhone, expectedSalary, notes)
                detailsDirty = false
            }
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = ScoutColors.CardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentJob.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ScoutColors.InkPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = listOfNotNull(
                            currentJob.company.ifBlank { "Zaměstnavatel neuveden" },
                            currentJob.location.takeIf { it.isNotBlank() }
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScoutColors.InkMuted
                    )
                    if (formattedSalary.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        BenefitBadge(
                            text = formattedSalary,
                            bg = ScoutColors.SalaryBg,
                            ink = ScoutColors.SalaryInk,
                            border = ScoutColors.SalaryBorder
                        )
                    }
                }
                IconButton(
                    onClick = {
                        val safeToRemoveSilently = ProcessTrackerEngine.canUnheartSilently(
                            item.application.copy(
                                contactName = contactName,
                                contactEmail = contactEmail,
                                contactPhone = contactPhone,
                                expectedSalary = expectedSalary,
                                notes = notes
                            ),
                            item.rounds
                        )
                        if (safeToRemoveSilently) {
                            detailsDirty = false
                            onRemoveFromProcess()
                            onDismiss()
                        } else {
                            showRemoveConfirm = true
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Odebrat z V procesu",
                        tint = ScoutColors.WarnInk
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = ScoutColors.CardBorder)

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Fáze procesu
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Fáze procesu",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ScoutColors.InkPrimary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ProcessStage.entries.forEach { st ->
                            val selected = item.stage == st
                            val colors = ScoutColors.stageColors(st)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (item.stage != st) {
                                        onUpdateStage(st)
                                        if (ProcessTrackerEngine.isCelebratoryStage(st)) {
                                            stageHint = null
                                            celebrationDialog = ProcessTrackerEngine.celebrationMessageFor(
                                                stage = st,
                                                jobTitle = currentJob.title,
                                                company = currentJob.company
                                            )
                                        } else {
                                            stageHint = ProcessTrackerEngine.stageTransitionHintCz(st)
                                        }
                                    }
                                },
                                label = { Text(st.labelCz) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.bg,
                                    selectedLabelColor = colors.ink
                                )
                            )
                        }
                    }

                    stageHint?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.ForestPrimary
                        )
                    }

                    if (item.application.cvSentAtEpochMs != null || item.stage != ProcessStage.INTERESTED) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val cvLabel = item.application.cvSentAtEpochMs?.let {
                                "CV posláno dne " + ProcessTrackerEngine.formatDateCz(it)
                            } ?: "Datum poslání CV neuvedeno"
                            Text(
                                text = cvLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.InkMuted
                            )
                            TextButton(
                                onClick = { showCvDatePicker = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(if (item.application.cvSentAtEpochMs != null) "Upravit datum" else "Nastavit datum")
                            }
                        }
                    }

                    if (item.stage.isCelebratory) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val startLabel = item.application.startDateEpochMs?.let {
                                "Datum nástupu: " + ProcessTrackerEngine.formatDateCz(it)
                            } ?: "Datum nástupu zatím neurčeno"
                            Text(
                                text = startLabel,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = ScoutColors.ForestPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (item.application.startDateEpochMs != null) {
                                    TextButton(
                                        onClick = {
                                            openCalendarForStartDate(
                                                context = context,
                                                job = currentJob,
                                                startDateMs = item.application.startDateEpochMs
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Icon(Icons.Outlined.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Do kalendáře")
                                    }
                                }
                                TextButton(
                                    onClick = { showStartDatePicker = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(if (item.application.startDateEpochMs != null) "Upravit" else "Zadat nástup")
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = ScoutColors.CardBorder)

                // 2. Kola pohovorů a termíny
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Kola pohovorů a termíny",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.InkPrimary
                        )
                        OutlinedButton(
                            onClick = { showAddRoundDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Přidat kolo", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    if (item.sortedRounds.isEmpty()) {
                        Text(
                            text = "Zatím bez naplánovaného kola. Až přijde pozvánka, přidej si sem termín a jedním klepnutím ho pošli do kalendáře.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    } else {
                        item.sortedRounds.forEach { round ->
                            InterviewRoundCard(
                                round = round,
                                onToggleCompleted = { onToggleRoundCompleted(round.id) },
                                onAddToCalendar = {
                                    openCalendarForInterview(
                                        context = context,
                                        job = currentJob,
                                        round = round,
                                        contactName = contactName
                                    )
                                },
                                onDelete = { onDeleteRound(round.id) }
                            )
                        }
                    }
                }

                HorizontalDivider(color = ScoutColors.CardBorder)

                // 3. Kontakt
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Kontakt",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ScoutColors.InkPrimary
                    )
                    OutlinedTextField(
                        value = contactName,
                        onValueChange = { contactName = it; detailsDirty = true },
                        label = { Text("Jméno kontaktní osoby") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = processTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contactEmail,
                        onValueChange = { contactEmail = it; detailsDirty = true },
                        label = { Text("E-mail") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = processTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contactPhone,
                        onValueChange = { contactPhone = it; detailsDirty = true },
                        label = { Text("Telefon") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = processTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (contactPhone.isNotBlank() || contactEmail.isNotBlank()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (contactPhone.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(contactPhone.trim())))
                                        runCatching { context.startActivity(intent) }
                                            .onFailure { Toast.makeText(context, "Nelze otevřít telefon.", Toast.LENGTH_SHORT).show() }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, ScoutColors.ForestPrimary)
                                ) {
                                    Icon(Icons.Outlined.Phone, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Zavolat")
                                }
                            }
                            if (contactEmail.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(contactEmail.trim()))).apply {
                                            putExtra(Intent.EXTRA_SUBJECT, currentJob.title)
                                        }
                                        runCatching { context.startActivity(intent) }
                                            .onFailure { Toast.makeText(context, "Nelze otevřít e-mailovou aplikaci.", Toast.LENGTH_SHORT).show() }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, ScoutColors.ForestPrimary)
                                ) {
                                    Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Napsat e-mail")
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = ScoutColors.CardBorder)

                // 4. Poznámky a mzda
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Poznámky a mzda",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.InkPrimary
                        )
                        Text(
                            text = if (detailsDirty) "Ukládám…" else "Uloženo",
                            style = MaterialTheme.typography.labelSmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                    OutlinedTextField(
                        value = expectedSalary,
                        onValueChange = { expectedSalary = it; detailsDirty = true },
                        label = { Text("Očekávaná nebo nabídnutá mzda") },
                        placeholder = { Text("např. 65 000 Kč") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = processTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it; detailsDirty = true },
                        label = { Text("Vlastní poznámky") },
                        placeholder = { Text("Postřehy z pohovoru, dotazy, podmínky…") },
                        minLines = 3,
                        maxLines = 8,
                        shape = RoundedCornerShape(10.dp),
                        colors = processTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider(color = ScoutColors.CardBorder)

                // 5. Původní inzerát (sbaleno ve výchozím stavu)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScoutColors.PaperBg,
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { listingExpanded = !listingExpanded },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (listingExpanded) "Skrýt inzerát" else "Zobrazit inzerát",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ScoutColors.InkPrimary
                            )
                            Icon(
                                imageVector = if (listingExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                tint = ScoutColors.InkMuted
                            )
                        }

                        if (listingExpanded) {
                            if (isLoadingFullDesc) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Text("Načítám text inzerátu…", style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
                                }
                            }
                            val bodyText = currentJob.fullDescription.ifBlank { currentJob.snippet }
                            if (bodyText.isNotBlank()) {
                                Text(
                                    text = bodyText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ScoutColors.InkPrimary
                                )
                            } else {
                                Text(
                                    text = "Text inzerátu není uložen lokálně — můžeš ho otevřít přímo na portálu.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScoutColors.InkMuted
                                )
                            }

                            if (activeAiResolution.ready && onExplainJobWithAi != null) {
                                if (jargon.summaryCz.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = AiBadgeColors.Bg,
                                        border = BorderStroke(1.dp, AiBadgeColors.Border)
                                    ) {
                                        Text(
                                            text = jargon.summaryCz,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = AiBadgeColors.Ink,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (!isExplainingWithAi) {
                                            isExplainingWithAi = true
                                            scope.launch {
                                                try {
                                                    jargon = onExplainJobWithAi(currentJob)
                                                } finally {
                                                    isExplainingWithAi = false
                                                }
                                            }
                                        }
                                    },
                                    enabled = !isExplainingWithAi,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    if (isExplainingWithAi) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Shrnuji pomocí AI…")
                                    } else {
                                        Text("✦ Shrnout inzerát pomocí AI")
                                    }
                                }
                            }

                            if (localAiDiagnostics.breakerTripped) {
                                TextButton(onClick = onResetLocalGemmaCrashGuard) {
                                    Text("Resetovat pojistku lokální AI")
                                }
                            }

                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onOpenInApp(currentJob.url, currentJob.title) },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ScoutColors.ForestPrimary,
                                        contentColor = ScoutColors.OnForestPrimary
                                    )
                                ) {
                                    Text("Otevřít na $portalDisplayName")
                                }
                                OutlinedButton(
                                    onClick = { onOpenInChrome(currentJob.url) },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("V Chrome")
                                }
                                OutlinedButton(
                                    onClick = onShare,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sdílet")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun processTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = ScoutColors.CardSurface,
    unfocusedContainerColor = ScoutColors.CardSurface,
    focusedBorderColor = ScoutColors.ForestPrimary,
    unfocusedBorderColor = ScoutColors.Outline
)

@Composable
private fun InterviewRoundCard(
    round: InterviewRoundEntity,
    onToggleCompleted: () -> Unit,
    onAddToCalendar: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ScoutColors.PaperBg,
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = round.completed,
                    onCheckedChange = { onToggleCompleted() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = ScoutColors.ForestPrimary,
                        checkmarkColor = ScoutColors.OnForestPrimary,
                        uncheckedColor = ScoutColors.Outline
                    )
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = round.label.ifBlank { "${round.roundNumber}. kolo" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (round.completed) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (round.completed) ScoutColors.InkMuted else ScoutColors.InkPrimary
                    )
                    Text(
                        text = ProcessTrackerEngine.formatInterviewRoundSummaryCz(round),
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Smazat kolo",
                        tint = ScoutColors.InkMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (round.note.isNotBlank()) {
                Text(
                    text = round.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkPrimary,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }

            if (round.scheduledAtEpochMs != null && !round.completed) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onAddToCalendar,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Outlined.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Do kalendáře")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AddInterviewRoundDialog(
    nextRoundNumber: Int,
    onDismiss: () -> Unit,
    onSave: (label: String, scheduledAtEpochMs: Long?, format: InterviewFormat, note: String) -> Unit
) {
    var label by remember { mutableStateOf("$nextRoundNumber. kolo") }
    var format by remember { mutableStateOf(InterviewFormat.ONLINE) }
    var note by remember { mutableStateOf("") }
    var selectedDateMillis by remember { mutableStateOf<Long?>(null) }
    var selectedHour by remember { mutableStateOf(10) }
    var selectedMinute by remember { mutableStateOf(0) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val presets = listOf("Telefonát", "1. kolo", "2. kolo", "Technický pohovor", "Úkol")

    if (showDatePicker) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = selectedDateMillis ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    selectedDateMillis = dateState.selectedDateMillis
                    showDatePicker = false
                }) { Text("Vybrat") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Zrušit") }
            }
        ) {
            DatePicker(state = dateState)
        }
    }

    if (showTimePicker) {
        val timeState = rememberTimePickerState(
            initialHour = selectedHour,
            initialMinute = selectedMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            containerColor = ScoutColors.CardSurface,
            title = { Text("Čas pohovoru") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    selectedHour = timeState.hour
                    selectedMinute = timeState.minute
                    showTimePicker = false
                }) { Text("Vybrat") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Zrušit") }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ScoutColors.CardSurface,
        title = { Text("Přidat kolo pohovoru") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = label == preset,
                            onClick = { label = preset },
                            label = { Text(preset) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ScoutColors.ForestLight,
                                selectedLabelColor = ScoutColors.ForestDark
                            )
                        )
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Název kola") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = processTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    InterviewFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = format == fmt,
                            onClick = { format = fmt },
                            label = { Text(fmt.labelCz) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ScoutColors.ForestLight,
                                selectedLabelColor = ScoutColors.ForestDark
                            )
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            selectedDateMillis?.let {
                                ProcessTrackerEngine.formatDateCz(utcDateMillisToLocalNoon(it))
                            } ?: "Vybrat datum"
                        )
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        enabled = selectedDateMillis != null,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(String.format("%02d:%02d", selectedHour, selectedMinute))
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Poznámka (volitelné)") },
                    placeholder = { Text("Odkaz na hovor, adresa, na co se zeptat…") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(10.dp),
                    colors = processTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val combinedMillis = selectedDateMillis?.let {
                        combineUtcDateAndLocalTime(it, selectedHour, selectedMinute)
                    }
                    onSave(label, combinedMillis, format, note)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScoutColors.ForestPrimary,
                    contentColor = ScoutColors.OnForestPrimary
                )
            ) {
                Text("Přidat")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zrušit") }
        }
    )
}

private fun utcDateMillisToLocalNoon(utcMillis: Long): Long {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    return Calendar.getInstance().apply {
        set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
        set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun combineUtcDateAndLocalTime(utcMillis: Long, hour: Int, minute: Int): Long {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    return Calendar.getInstance().apply {
        set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
        set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun openCalendarForInterview(
    context: Context,
    job: JobListingEntity,
    round: InterviewRoundEntity,
    contactName: String
) {
    val startMs = round.scheduledAtEpochMs ?: return
    val formatLabel = InterviewFormat.fromId(round.format).labelCz
    val desc = buildString {
        append(round.label).append(" (").append(formatLabel).append(")")
        if (contactName.isNotBlank()) append("\nKontakt: ").append(contactName)
        if (round.note.isNotBlank()) append("\nPoznámka: ").append(round.note)
        if (job.url.isNotBlank()) append("\nInzerát: ").append(job.url)
    }
    val intent = Intent(Intent.ACTION_INSERT).apply {
        data = CalendarContract.Events.CONTENT_URI
        putExtra(CalendarContract.Events.TITLE, "Pohovor: ${job.title} – ${job.company.ifBlank { "firma" }}")
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMs + 60L * 60_000L)
        putExtra(CalendarContract.Events.DESCRIPTION, desc)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "Nepodařilo se otevřít kalendář.", Toast.LENGTH_SHORT).show() }
}

private fun openCalendarForStartDate(
    context: Context,
    job: JobListingEntity,
    startDateMs: Long
) {
    val intent = Intent(Intent.ACTION_INSERT).apply {
        data = CalendarContract.Events.CONTENT_URI
        putExtra(CalendarContract.Events.TITLE, "Nástup: ${job.title} – ${job.company.ifBlank { "firma" }}")
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startDateMs)
        putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "Nepodařilo se otevřít kalendář.", Toast.LENGTH_SHORT).show() }
}
