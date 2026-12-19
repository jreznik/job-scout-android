package cz.jobscout.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.model.CzechRegion
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.HomeOfficeMode
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.data.model.PostingLanguage
import cz.jobscout.app.data.model.ShiftPreference
import cz.jobscout.app.domain.filter.CzechCities
import cz.jobscout.app.ui.theme.JobScoutSwitchDefaults
import cz.jobscout.app.ui.theme.ScoutColors
import java.util.Locale

/** Shared generic multi-select editors used by both the wizard and Settings. */

@Composable
fun EditorLabel(text: String, hint: String? = null) {
    Column(modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> MultiSelectChips(
    options: List<T>,
    selected: (T) -> Boolean,
    label: (T) -> String,
    onToggle: (T) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { opt ->
            FilterChip(
                selected = selected(opt),
                onClick = { onToggle(opt) },
                label = { Text(label(opt)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = ScoutColors.ForestLight,
                    selectedLabelColor = ScoutColors.ForestDark
                )
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> SingleSelectChips(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { opt ->
            FilterChip(
                selected = opt == selected,
                onClick = { onSelect(opt) },
                label = { Text(label(opt)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = ScoutColors.ForestLight,
                    selectedLabelColor = ScoutColors.ForestDark
                )
            )
        }
    }
}

@Composable
fun EditorSwitchRow(title: String, subtitle: String? = null, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = JobScoutSwitchDefaults.colors()
        )
    }
}

private fun <T> List<T>.toggled(item: T): List<T> = if (contains(item)) this - item else this + item

fun splitCities(raw: String): List<String> =
    raw.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemovableChips(
    items: List<String>,
    onRemove: (String) -> Unit,
    onClearAll: (() -> Unit)? = null
) {
    if (items.isEmpty()) return
    Spacer(Modifier.height(6.dp))
    if (items.size >= 2 && onClearAll != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(
                onClick = onClearAll,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("Vymazat vše", style = MaterialTheme.typography.labelMedium, color = ScoutColors.InkMuted)
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { item ->
            InputChip(
                selected = false,
                onClick = { onRemove(item) },
                label = { Text(item) },
                trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Odebrat", modifier = Modifier.size(16.dp)) }
            )
        }
    }
}

@Composable
private fun AddInputRow(value: String, onValueChange: (String) -> Unit, placeholder: String, onAdd: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onAdd() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ScoutColors.ForestPrimary,
                unfocusedBorderColor = ScoutColors.CardBorder
            ),
            modifier = Modifier.weight(1f)
        )
        OutlinedButton(onClick = onAdd, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Outlined.Add, contentDescription = "Přidat", tint = ScoutColors.ForestPrimary)
        }
    }
}

// ---------------- Lokalita ----------------

@Composable
fun LocalityEditor(config: FilterConfig, onChange: ((FilterConfig) -> FilterConfig) -> Unit) {
    var cityInput by remember { mutableStateOf("") }
    Column {
        EditorSwitchRow(
            title = "Filtrovat podle lokality",
            subtitle = "Vypnuto = nabídky odkudkoli.",
            checked = config.locationFilterEnabled,
            onCheckedChange = { v -> onChange { it.copy(locationFilterEnabled = v) } }
        )
        if (!config.locationFilterEnabled) return@Column

        EditorLabel("Kraje", "Vyber libovolnou kombinaci krajů.")
        MultiSelectChips(
            options = CzechRegion.entries.toList(),
            selected = { it.id in config.selectedRegions },
            label = { it.label },
            onToggle = { r -> onChange { it.copy(selectedRegions = it.selectedRegions.toggled(r.id)) } }
        )
        Spacer(Modifier.height(4.dp))
        MultiSelectChips(
            options = listOf(true),
            selected = { config.wholeCzechia },
            label = { "Celá ČR / plně na dálku" },
            onToggle = { onChange { it.copy(wholeCzechia = !it.wholeCzechia) } }
        )

        EditorLabel("Města a okolí", "Vždy přijatá místa. Lze zadat více měst oddělených čárkou.")
        AddInputRow(cityInput, { cityInput = it }, "Např. Brno, Brno-venkov, Praha…") {
            val add = splitCities(cityInput)
            if (add.isNotEmpty()) onChange { c ->
                c.copy(localityCities = (c.localityCities + add).distinctBy { it.lowercase() })
            }
            cityInput = ""
        }
        RemovableChips(
            items = config.localityCities,
            onRemove = { city -> onChange { it.copy(localityCities = it.localityCities - city) } },
            onClearAll = { onChange { it.copy(localityCities = emptyList()) } }
        )
        if (config.selectedRegions.isEmpty() && config.localityCities.isEmpty() && !config.wholeCzechia && !config.radiusEnabled) {
            Text("Nic nevybráno = nabídky odkudkoli.", style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted)
        }

        Spacer(Modifier.height(6.dp))
        EditorSwitchRow(
            title = "S Home office povolit širší oblast",
            subtitle = "Pokud inzerát nabízí Home office, projdou i nabídky z vybraných krajů nebo širšího okruhu.",
            checked = config.allowWiderAreaWithHomeOffice,
            onCheckedChange = { v -> onChange { it.copy(allowWiderAreaWithHomeOffice = v) } }
        )
    }
}

// ---------------- Bydliště + okruh ----------------

@Composable
fun RadiusEditor(config: FilterConfig, onChange: ((FilterConfig) -> FilterConfig) -> Unit) {
    var query by remember(config.residenceName) { mutableStateOf(config.residenceName) }
    Column {
        EditorSwitchRow(
            title = "Okruh kolem bydliště",
            subtitle = "Filtrovat podle vzdálenosti od tvého bydliště (km).",
            checked = config.radiusEnabled,
            onCheckedChange = { v -> onChange { it.copy(radiusEnabled = v) } }
        )
        if (!config.radiusEnabled) return@Column

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Bydliště (město)") },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ScoutColors.ForestPrimary,
                unfocusedBorderColor = ScoutColors.CardBorder
            ),
            modifier = Modifier.fillMaxWidth()
        )
        val suggestions = remember(query) {
            if (query.isBlank() || CzechCities.findByName(query)?.name == query) emptyList()
            else CzechCities.search(query, 6)
        }
        if (suggestions.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            MultiSelectChips(
                options = suggestions,
                selected = { it.name == config.residenceName },
                label = { it.name },
                onToggle = { c ->
                    query = c.name
                    onChange { it.copy(residenceName = c.name, residenceLat = c.lat, residenceLng = c.lng) }
                }
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Nebo klepni do mapy / přetáhni špendlík.",
            style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted
        )
        Spacer(Modifier.height(6.dp))
        RadiusMapPicker(
            lat = config.residenceLat,
            lng = config.residenceLng,
            radiusKm = config.radiusKm,
            widerRadiusKm = if (config.allowWiderAreaWithHomeOffice) config.widerRadiusKm else 0,
            onPick = { la, ln ->
                val nearest = CzechCities.ALL.minByOrNull { CzechCities.haversineKm(la, ln, it.lat, it.lng) }
                val name = if (nearest != null && CzechCities.haversineKm(la, ln, nearest.lat, nearest.lng) < 8) nearest.name
                else String.format(Locale.US, "%.3f, %.3f", la, ln)
                query = name
                onChange { it.copy(residenceName = name, residenceLat = la, residenceLng = ln) }
            }
        )
        Spacer(Modifier.height(8.dp))
        Text("Okruh: ${config.radiusKm} km", style = MaterialTheme.typography.titleMedium)
        Slider(
            value = config.radiusKm.toFloat().coerceIn(5f, 100f),
            onValueChange = { v -> onChange { it.copy(radiusKm = v.toInt().coerceIn(5, 100)) } },
            valueRange = 5f..100f,
            steps = 18,
            colors = SliderDefaults.colors(thumbColor = ScoutColors.ForestPrimary, activeTrackColor = ScoutColors.ForestPrimary)
        )
        if (config.allowWiderAreaWithHomeOffice) {
            Text("Širší okruh s Home office: ${config.widerRadiusKm} km", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = config.widerRadiusKm.toFloat().coerceIn(5f, 150f),
                onValueChange = { v -> onChange { it.copy(widerRadiusKm = v.toInt().coerceIn(5, 150)) } },
                valueRange = 5f..150f,
                steps = 28,
                colors = SliderDefaults.colors(thumbColor = ScoutColors.ForestPrimary, activeTrackColor = ScoutColors.ForestPrimary)
            )
        }
        if (config.residenceLat == null) {
            Text("Zatím není zvolené bydliště — okruh se použije až po výběru.", style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted)
        } else {
            Text("Bydliště: ${config.residenceName}", style = MaterialTheme.typography.bodyMedium, color = ScoutColors.ForestDark)
        }
    }
}

// ---------------- Home office ----------------

@Composable
fun HomeOfficeEditor(config: FilterConfig, onChange: ((FilterConfig) -> FilterConfig) -> Unit) {
    Column {
        EditorLabel("Režim práce", "Nic nevybráno = jakýkoli režim. Nabídky s Home office mají vždy štítek.")
        MultiSelectChips(
            options = HomeOfficeMode.entries.toList(),
            selected = { it.id in config.homeOfficeModes },
            label = { it.label },
            onToggle = { m -> onChange { it.copy(homeOfficeModes = it.homeOfficeModes.toggled(m.id)) } }
        )
        Spacer(Modifier.height(6.dp))
        EditorSwitchRow(
            title = "S Home office povolit širší kraje / větší okruh",
            subtitle = "Např. bez Home office jen zvolená města, s Home office celý kraj.",
            checked = config.allowWiderAreaWithHomeOffice,
            onCheckedChange = { v -> onChange { it.copy(allowWiderAreaWithHomeOffice = v) } }
        )
    }
}

// ---------------- Obor ----------------

@Composable
fun FieldEditor(config: FilterConfig, onChange: ((FilterConfig) -> FilterConfig) -> Unit) {
    var input by remember { mutableStateOf("") }
    Column {
        EditorSwitchRow(
            title = "Filtrovat podle oboru / pozice",
            subtitle = "Lze vybrat více oborů najednou.",
            checked = config.fieldFilterEnabled,
            onCheckedChange = { v -> onChange { it.copy(fieldFilterEnabled = v) } }
        )
        if (!config.fieldFilterEnabled) return@Column
        MultiSelectChips(
            options = JobField.entries.toList(),
            selected = { it.id in config.selectedFields },
            label = { it.label },
            onToggle = { f -> onChange { it.copy(selectedFields = it.selectedFields.toggled(f.id)) } }
        )
        EditorLabel("Vlastní pozice / klíčová slova")
        AddInputRow(input, { input = it }, "Např. fakturantka, controller…") {
            val add = splitCities(input)
            if (add.isNotEmpty()) onChange { c -> c.copy(fieldKeywords = (c.fieldKeywords + add).distinct()) }
            input = ""
        }
        RemovableChips(
            items = config.fieldKeywords,
            onRemove = { kw -> onChange { it.copy(fieldKeywords = it.fieldKeywords - kw) } },
            onClearAll = { onChange { it.copy(fieldKeywords = emptyList()) } }
        )
        if (config.selectedFields.isEmpty() && config.fieldKeywords.isEmpty()) {
            Text("Nic nevybráno = jakýkoli obor.", style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted)
        }
    }
}

// ---------------- Úvazek + jazyk ----------------

@Composable
fun EmploymentEditor(config: FilterConfig, onChange: ((FilterConfig) -> FilterConfig) -> Unit) {
    Column {
        EditorLabel("Úvazek / typ spolupráce", "Libovolná kombinace. Nic nevybráno = jakýkoli úvazek.")
        MultiSelectChips(
            options = EmploymentType.entries.toList(),
            selected = { it.id in config.employmentTypes },
            label = { it.label },
            onToggle = { t -> onChange { it.copy(employmentTypes = it.employmentTypes.toggled(t.id)) } }
        )
    }
}

@Composable
fun LanguageEditor(config: FilterConfig, onChange: ((FilterConfig) -> FilterConfig) -> Unit) {
    Column {
        EditorLabel("Jazyk inzerátu", "Nic nevybráno = jakýkoli jazyk.")
        MultiSelectChips(
            options = PostingLanguage.entries.toList(),
            selected = { it.id in config.postingLanguages },
            label = { it.label },
            onToggle = { l -> onChange { it.copy(postingLanguages = it.postingLanguages.toggled(l.id)) } }
        )
    }
}

// ---------------- Další kritéria ----------------

@Composable
fun OtherCriteriaEditor(config: FilterConfig, onChange: ((FilterConfig) -> FilterConfig) -> Unit) {
    var salaryInput by remember(config.minSalaryCzk) { mutableStateOf(config.minSalaryCzk.toString()) }
    Column {
        EditorSwitchRow(
            title = "Filtrovat mzdu",
            checked = config.salaryFilterEnabled,
            onCheckedChange = { v -> onChange { it.copy(salaryFilterEnabled = v) } }
        )
        if (config.salaryFilterEnabled) {
            OutlinedTextField(
                value = salaryInput,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }.take(7)
                    salaryInput = digits
                    digits.toIntOrNull()?.let { amt -> if (amt in 0..500_000) onChange { it.copy(minSalaryCzk = amt) } }
                },
                label = { Text("Minimální mzda (Kč)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            )
            EditorSwitchRow(
                title = "Zahrnout nabídky bez uvedené mzdy",
                checked = !config.requireStatedSalary,
                onCheckedChange = { v -> onChange { it.copy(requireStatedSalary = !v) } }
            )
        }
        EditorLabel("Směnný provoz")
        SingleSelectChips(
            options = ShiftPreference.entries.toList(),
            selected = config.shiftPreference,
            label = { it.label },
            onSelect = { s -> onChange { it.copy(shiftPreference = s) } }
        )
        EditorLabel("Řidičský průkaz")
        SingleSelectChips(
            options = listOf(true, false),
            selected = config.excludeDrivingLicence,
            label = { if (it) "Nevyžadovat řidičák" else "Nevadí / mám řidičák" },
            onSelect = { s -> onChange { it.copy(excludeDrivingLicence = s) } }
        )
        EditorLabel("Zaměstnavatel")
        SingleSelectChips(
            options = listOf(true, false),
            selected = config.excludeAgencies,
            label = { if (it) "Pouze přímý zaměstnavatel" else "Přímý i personální agentury" },
            onSelect = { s -> onChange { it.copy(excludeAgencies = s) } }
        )
    }
}

@Composable
fun SummaryLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted, modifier = Modifier.width(120.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    }
}

fun FilterConfig.summaryRows(): List<Pair<String, String>> {
    val loc = buildList {
        if (!locationFilterEnabled) add("bez omezení")
        if (wholeCzechia) add("Celá ČR")
        addAll(regions().map { it.label })
        if (localityCities.isNotEmpty()) add("města: " + localityCities.take(4).joinToString(", ") + (if (localityCities.size > 4) "…" else ""))
        if (radiusEnabled && residenceLat != null) add("do $radiusKm km od $residenceName")
    }.ifEmpty { listOf("odkudkoli") }.joinToString(" · ")
    return listOf(
        "Lokalita" to loc,
        "Home office" to (hoModes().ifEmpty { HomeOfficeMode.entries.toList() }.joinToString(", ") { it.label } +
            if (allowWiderAreaWithHomeOffice) " (s HO širší oblast)" else ""),
        "Obor" to if (!fieldFilterEnabled) "jakýkoli" else
            (fields().map { it.label } + fieldKeywords.take(3)).ifEmpty { listOf("jakýkoli") }.joinToString(", "),
        "Úvazek" to employment().ifEmpty { EmploymentType.entries.toList() }.joinToString(", ") { it.label },
        "Jazyk" to languages().ifEmpty { PostingLanguage.entries.toList() }.joinToString(", ") { it.label },
        "Mzda" to if (!salaryFilterEnabled) "bez omezení" else "od $minSalaryCzk Kč" + if (!requireStatedSalary) " (i bez uvedené)" else "",
        "Směny" to shiftPreference.label,
        "Řidičák" to if (excludeDrivingLicence) "Nevyžadovat řidičák" else "Nevadí / mám řidičák",
        "Zaměstnavatel" to if (excludeAgencies) "Pouze přímý zaměstnavatel" else "Přímý i agentury"
    )
}
