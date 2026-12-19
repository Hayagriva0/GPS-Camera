package com.example.ui.settings

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.location.LiveTelemetryState
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.StampLogoPreset
import com.example.data.preferences.StampMapType
import com.example.data.preferences.StampStyle
import com.example.data.preferences.UserPreferences
import com.example.data.weather.WeatherSnapshot
import com.example.stamp.StampLogoStorage
import com.example.ui.components.MiniMapPreviewTile
import com.example.ui.components.StampLogoBadgePreview
import com.example.ui.components.StampOverlayPreviewCard
import com.example.ui.components.rememberLiveClockMillis
import com.example.util.TelemetryFormatter
import com.example.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

private enum class TemplateDialogType {
    MAP_TYPE,
    NUMBERING,
    NOTE,
    PERSON_NAME,
    PROJECT_SITE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvanceTemplateScreen(
    preferences: UserPreferences,
    telemetry: LiveTelemetryState,
    weather: WeatherSnapshot?,
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    activeCustomLabel: String? = null,
    onOpenSavedAddresses: () -> Unit = {},
    mapSnapshot: Bitmap? = null,
    isMapLoading: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeDialog by remember { mutableStateOf<TemplateDialogType?>(null) }

    val logoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val savedPath = StampLogoStorage.saveCustomLogo(context, uri)
                if (savedPath != null) {
                    viewModel.setCustomLogoPath(savedPath)
                    viewModel.setStampShowLogo(true)
                }
            }
        }
    }

    val nowMillis = rememberLiveClockMillis()
    val latLongValue = if (telemetry.hasCoordinates) {
        when (preferences.coordinateFormat) {
            CoordinateFormat.DECIMAL -> TelemetryFormatter.formatLatLongPlain(telemetry.latitude, telemetry.longitude)
            CoordinateFormat.DMS -> TelemetryFormatter.formatCoordinates(telemetry.latitude, telemetry.longitude, CoordinateFormat.DMS)
        }
    } else {
        "Automatic"
    }
    val plusCodeValue = TelemetryFormatter.formatPlusCode(
        telemetry.latitude,
        telemetry.longitude,
        shortCode = !telemetry.address?.city.isNullOrBlank()
    ) ?: "Automatic"
    val dateTimeValue = TelemetryFormatter.formatShortDateTime(
        epochMillis = nowMillis,
        dateFormat = preferences.dateFormat,
        use24Hour = preferences.use24HourTime,
        useAutoTimezone = preferences.useAutoTimezone,
        includeSeconds = true
    )
    val timezoneValue = TelemetryFormatter.formatTimezoneOffset(nowMillis, preferences.useAutoTimezone)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Advance Template",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("advance_template_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    StyleSwitcherPill(
                        selected = preferences.stampStyle,
                        onSelect = viewModel::setStampStyle,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("advance_template_screen")
        ) {
            // Pinned Real-Time Live Stamp Preview Banner
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("advance_template_live_preview")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    StampOverlayPreviewCard(
                        preferences = preferences,
                        telemetry = telemetry,
                        weather = weather,
                        previewTimestampMillis = nowMillis,
                        mapSnapshot = mapSnapshot,
                        isMapLoading = isMapLoading
                    )
                }
            }

            // Scrollable Circular Checkmark Field List
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Prominent Top Stamp Logo Card (Presets + Gallery Upload + Reset)
                item {
                    StampLogoCustomizerCard(
                        preferences = preferences,
                        onToggleShowLogo = viewModel::setStampShowLogo,
                        onSelectPreset = { preset ->
                            val existingCustom = preferences.customLogoPath
                            viewModel.setStampLogoPreset(preset)
                            if (existingCustom.isNotBlank()) {
                                scope.launch { StampLogoStorage.clearCustomLogo(context, existingCustom) }
                            }
                        },
                        onPickFromGallery = {
                            logoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onResetToDefault = {
                            val existingCustom = preferences.customLogoPath
                            viewModel.setStampLogoPreset(StampLogoPreset.APP_LOGO)
                            if (existingCustom.isNotBlank()) {
                                scope.launch { StampLogoStorage.clearCustomLogo(context, existingCustom) }
                            }
                        }
                    )
                }

                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            TemplateFieldRow(
                                label = "Map Type",
                                checked = preferences.stampShowMap,
                                onToggle = viewModel::setStampShowMap,
                                onRowClick = { activeDialog = TemplateDialogType.MAP_TYPE },
                                testTag = "template_row_map_type",
                                trailingContent = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = preferences.stampMapType.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        MiniMapPreviewTile(
                                            mapType = preferences.stampMapType,
                                            isCircular = true,
                                            mapSnapshot = mapSnapshot,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Short Address",
                                checked = preferences.stampShowShortAddress,
                                valuePreview = activeCustomLabel?.let { "Custom: $it" } ?: "Automatic",
                                onToggle = viewModel::setStampShowShortAddress,
                                onRowClick = onOpenSavedAddresses,
                                testTag = "template_row_short_address"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Full Address",
                                checked = preferences.stampShowAddress,
                                valuePreview = activeCustomLabel?.let { "Custom: $it" } ?: "Automatic",
                                onToggle = viewModel::setStampShowAddress,
                                onRowClick = onOpenSavedAddresses,
                                testTag = "template_row_full_address"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Lat / Long",
                                checked = preferences.stampShowCoordinates,
                                valuePreview = latLongValue,
                                onToggle = viewModel::setStampShowCoordinates,
                                testTag = "template_row_lat_long"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Plus Code",
                                checked = preferences.stampShowPlusCode,
                                valuePreview = plusCodeValue,
                                onToggle = viewModel::setStampShowPlusCode,
                                testTag = "template_row_plus_code"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Date & Time",
                                checked = preferences.stampShowDateTime,
                                valuePreview = dateTimeValue,
                                onToggle = viewModel::setStampShowDateTime,
                                testTag = "template_row_date_time"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Time Zone",
                                checked = preferences.stampShowTimezone,
                                valuePreview = timezoneValue,
                                onToggle = viewModel::setStampShowTimezone,
                                testTag = "template_row_timezone"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Numbering",
                                checked = preferences.stampShowNumbering,
                                valuePreview = "#${preferences.photoSequenceNumber}",
                                onToggle = viewModel::setStampShowNumbering,
                                onRowClick = { activeDialog = TemplateDialogType.NUMBERING },
                                testTag = "template_row_numbering"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Note / Hashtag",
                                checked = preferences.stampShowCustomNotes,
                                valuePreview = preferences.customNotes.trim().ifBlank { "Tap to edit" },
                                onToggle = viewModel::setStampShowCustomNotes,
                                onRowClick = { activeDialog = TemplateDialogType.NOTE },
                                testTag = "template_row_note"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Person Name",
                                checked = preferences.stampShowPersonName,
                                valuePreview = preferences.personName.trim().ifBlank { "Tap to edit" },
                                onToggle = viewModel::setStampShowPersonName,
                                onRowClick = { activeDialog = TemplateDialogType.PERSON_NAME },
                                testTag = "template_row_person_name"
                            )
                            TemplateDivider()

                            val projectSitePreview = listOf(
                                preferences.projectName.trim(),
                                preferences.siteName.trim()
                            ).filter { it.isNotEmpty() }.joinToString(" — ").ifBlank { "Tap to edit" }
                            TemplateFieldRow(
                                label = "Project / Site",
                                checked = preferences.stampShowProjectDetails,
                                valuePreview = projectSitePreview,
                                onToggle = viewModel::setStampShowProjectDetails,
                                onRowClick = { activeDialog = TemplateDialogType.PROJECT_SITE },
                                testTag = "template_row_project_site"
                            )
                        }
                    }
                }

                // Live Weather & Sensor Strip Fields
                item {
                    Text(
                        text = "Weather & Live Sensors",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }

                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            TemplateFieldRow(
                                label = "Weather & Temp",
                                checked = preferences.stampShowWeather,
                                valuePreview = TelemetryFormatter.formatTemperature(
                                    weather?.temperatureCelsius,
                                    preferences.unitSystem
                                ),
                                onToggle = viewModel::setStampShowWeather,
                                testTag = "template_row_weather"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Wind Speed",
                                checked = preferences.stampShowWind,
                                valuePreview = TelemetryFormatter.formatWindSpeed(
                                    weather?.windSpeedKmh,
                                    preferences.unitSystem
                                ),
                                onToggle = viewModel::setStampShowWind,
                                testTag = "template_row_wind"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Humidity",
                                checked = preferences.stampShowHumidity,
                                valuePreview = TelemetryFormatter.formatHumidity(weather?.humidityPercent),
                                onToggle = viewModel::setStampShowHumidity,
                                testTag = "template_row_humidity"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Altitude",
                                checked = preferences.stampShowAltitude,
                                valuePreview = if (telemetry.altitudeMeters != null) {
                                    TelemetryFormatter.formatAltitude(telemetry.altitudeMeters, preferences.unitSystem)
                                } else "Automatic",
                                onToggle = viewModel::setStampShowAltitude,
                                testTag = "template_row_altitude"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Magnetic Field",
                                checked = preferences.stampShowMagneticField,
                                valuePreview = TelemetryFormatter.formatMagneticField(telemetry.magneticFieldMicroTesla),
                                onToggle = viewModel::setStampShowMagneticField,
                                testTag = "template_row_magnetic"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "Compass Direction",
                                checked = preferences.stampShowCompass,
                                valuePreview = if (telemetry.compassDegrees != null) {
                                    TelemetryFormatter.formatCompass(telemetry.compassDegrees)
                                } else "Automatic",
                                onToggle = viewModel::setStampShowCompass,
                                testTag = "template_row_compass"
                            )
                            TemplateDivider()

                            TemplateFieldRow(
                                label = "GPS Accuracy",
                                checked = preferences.stampShowAccuracy,
                                valuePreview = if (telemetry.accuracyMeters != null) {
                                    TelemetryFormatter.formatAccuracy(telemetry.accuracyMeters, preferences.unitSystem)
                                } else "Automatic",
                                onToggle = viewModel::setStampShowAccuracy,
                                testTag = "template_row_accuracy"
                            )
                        }
                    }
                }
            }
        }
    }

    // Dialogs for interactive field customization
    when (activeDialog) {
        TemplateDialogType.MAP_TYPE -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                shape = RoundedCornerShape(24.dp),
                title = { Text("Select Map Type", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StampMapType.entries.forEach { type ->
                            val isSelected = preferences.stampMapType == type
                            Surface(
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        viewModel.setStampMapType(type)
                                        viewModel.setStampShowMap(true)
                                        activeDialog = null
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    MiniMapPreviewTile(
                                        mapType = type,
                                        isCircular = true,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Text(
                                        text = type.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Done") }
                }
            )
        }

        TemplateDialogType.NUMBERING -> {
            var draftNumber by remember(preferences.photoSequenceNumber) {
                mutableStateOf(preferences.photoSequenceNumber.toString())
            }
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                shape = RoundedCornerShape(24.dp),
                title = { Text("Photo Numbering", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Set the starting number for the next captured photograph. It increments automatically after each shot.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = draftNumber,
                            onValueChange = { input ->
                                draftNumber = input.filter { it.isDigit() }.take(6)
                            },
                            label = { Text("Next Photo Number") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val parsed = draftNumber.toIntOrNull()?.coerceAtLeast(1) ?: 1
                            viewModel.setPhotoSequenceNumber(parsed)
                            viewModel.setStampShowNumbering(true)
                            activeDialog = null
                        },
                        shape = RoundedCornerShape(50)
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Cancel") }
                }
            )
        }

        TemplateDialogType.NOTE -> {
            var draftNote by remember(preferences.customNotes) { mutableStateOf(preferences.customNotes) }
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                shape = RoundedCornerShape(24.dp),
                title = { Text("Note / Hashtag", fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(
                        value = draftNote,
                        onValueChange = { draftNote = it.take(120) },
                        label = { Text("Note or #hashtag") },
                        placeholder = { Text("e.g., Site inspection or #fieldwork") },
                        maxLines = 2,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.setCustomNotes(draftNote.trim())
                            if (draftNote.isNotBlank()) viewModel.setStampShowCustomNotes(true)
                            activeDialog = null
                        },
                        shape = RoundedCornerShape(50)
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Cancel") }
                }
            )
        }

        TemplateDialogType.PERSON_NAME -> {
            var draftPerson by remember(preferences.personName) { mutableStateOf(preferences.personName) }
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                shape = RoundedCornerShape(24.dp),
                title = { Text("Person Name", fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(
                        value = draftPerson,
                        onValueChange = { draftPerson = it.take(60) },
                        label = { Text("Photographer or Inspector Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.setPersonName(draftPerson.trim())
                            if (draftPerson.isNotBlank()) viewModel.setStampShowPersonName(true)
                            activeDialog = null
                        },
                        shape = RoundedCornerShape(50)
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Cancel") }
                }
            )
        }

        TemplateDialogType.PROJECT_SITE -> {
            var draftProject by remember(preferences.projectName) { mutableStateOf(preferences.projectName) }
            var draftSite by remember(preferences.siteName) { mutableStateOf(preferences.siteName) }
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                shape = RoundedCornerShape(24.dp),
                title = { Text("Project & Site Details", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = draftProject,
                            onValueChange = { draftProject = it.take(60) },
                            label = { Text("Project Name") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = draftSite,
                            onValueChange = { draftSite = it.take(60) },
                            label = { Text("Site / Zone Name") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.setProjectName(draftProject.trim())
                            viewModel.setSiteName(draftSite.trim())
                            if (draftProject.isNotBlank() || draftSite.isNotBlank()) {
                                viewModel.setStampShowProjectDetails(true)
                            }
                            activeDialog = null
                        },
                        shape = RoundedCornerShape(50)
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Cancel") }
                }
            )
        }

        null -> Unit
    }
}

@Composable
private fun StyleSwitcherPill(
    selected: StampStyle,
    onSelect: (StampStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                StampStyle.DARK_TRANSLUCENT to "Dark",
                StampStyle.CLASSIC_WHITE to "White"
            ).forEach { (style, label) ->
                val isSelected = selected == style
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .clickable { onSelect(style) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("template_style_${label.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun TemplateFieldRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    testTag: String,
    valuePreview: String? = null,
    onRowClick: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (onRowClick != null) {
                    onRowClick()
                } else {
                    onToggle(!checked)
                }
            }
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Circular checkmark toggle matching the Advance Template reference
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(if (checked) MaterialTheme.colorScheme.primary else Color.Transparent)
                .border(
                    width = 1.8.dp,
                    color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    shape = CircleShape
                )
                .clickable { onToggle(!checked) },
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "$label enabled",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (trailingContent != null) {
            trailingContent()
        } else if (valuePreview != null) {
            Text(
                text = valuePreview,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

@Composable
private fun TemplateDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}
