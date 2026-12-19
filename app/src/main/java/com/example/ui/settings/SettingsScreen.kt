package com.example.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import com.example.ui.icons.AppIcons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.R
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.DateFormatPref
import com.example.data.preferences.PhotoQualityPref
import com.example.data.preferences.StampStyle
import com.example.data.preferences.UnitSystem
import com.example.data.preferences.UserPreferences
import com.example.ui.theme.ThemeMode
import com.example.viewmodel.SettingsViewModel

private enum class SettingsPickerSheet {
    PHOTO_QUALITY,
    UNIT_SYSTEM,
    COORDINATE_FORMAT,
    DATE_FORMAT
}

private data class PickerOption<T>(
    val value: T,
    val title: String,
    val subtitle: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    viewModel: SettingsViewModel,
    savedAddressesCount: Int = 0,
    activeCustomLabel: String? = null,
    onBack: () -> Unit,
    onOpenAdvanceTemplate: () -> Unit = {},
    onOpenSavedAddresses: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {}
) {
    val context = LocalContext.current
    var activePicker by remember { mutableStateOf<SettingsPickerSheet?>(null) }

    val cameraGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED
    val fineLocationGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val coarseLocationGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    val permissionSummary = buildString {
        append("Camera: ")
        append(if (cameraGranted) "On" else "Off")
        append("  •  GPS: ")
        append(
            when {
                fineLocationGranted -> "Precise"
                coarseLocationGranted -> "Approx"
                else -> "Off"
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.nav_settings),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("settings_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // 1. STAMP & TEMPLATE
            item {
                SettingsGroupSection(title = "Stamp & Template") {
                    FeaturedNavigationRow(
                        icon = AppIcons.Tune,
                        title = "Advance Template",
                        subtitle = "Map, address, Plus Code, logo, sensors & notes",
                        testTag = "settings_advance_template_button",
                        onClick = onOpenAdvanceTemplate
                    )
                    GroupDivider()
                    SegmentedRow(
                        icon = AppIcons.Style,
                        title = "Stamp Style",
                        options = listOf(
                            SegmentedOption(
                                value = StampStyle.DARK_TRANSLUCENT,
                                label = "Dark",
                                testTag = "stamp_style_dark_translucent"
                            ),
                            SegmentedOption(
                                value = StampStyle.CLASSIC_WHITE,
                                label = "White",
                                testTag = "stamp_style_classic_white"
                            )
                        ),
                        selected = preferences.stampStyle,
                        onSelect = viewModel::setStampStyle
                    )
                }
            }

            // 2. CAPTURE & FORMAT
            item {
                SettingsGroupSection(title = "Capture & Format") {
                    PickerRow(
                        icon = AppIcons.HighQuality,
                        title = "Photo Quality",
                        value = preferences.photoQuality.label,
                        testTag = "settings_photo_quality_row",
                        onClick = { activePicker = SettingsPickerSheet.PHOTO_QUALITY }
                    )
                    GroupDivider()
                    SwitchRow(
                        icon = AppIcons.VolumeUp,
                        title = "Shutter Sound",
                        subtitle = "Play subtle click on capture",
                        checked = preferences.shutterSoundEnabled,
                        onCheckedChange = viewModel::setShutterSoundEnabled
                    )
                    GroupDivider()
                    PickerRow(
                        icon = AppIcons.Straighten,
                        title = "Measurement Units",
                        value = if (preferences.unitSystem == UnitSystem.METRIC) "Metric (°C, m)" else "Imperial (°F, ft)",
                        testTag = "settings_units_row",
                        onClick = { activePicker = SettingsPickerSheet.UNIT_SYSTEM }
                    )
                    GroupDivider()
                    PickerRow(
                        icon = AppIcons.MyLocation,
                        title = "Coordinate Format",
                        value = if (preferences.coordinateFormat == CoordinateFormat.DECIMAL) "Decimal Degrees" else "DMS (Deg° Min' Sec\")",
                        testTag = "settings_coords_row",
                        onClick = { activePicker = SettingsPickerSheet.COORDINATE_FORMAT }
                    )
                    GroupDivider()
                    SwitchRow(
                        icon = AppIcons.AccessTime,
                        title = "24-Hour Clock",
                        subtitle = "Off uses 12-hour AM/PM",
                        checked = preferences.use24HourTime,
                        onCheckedChange = viewModel::setUse24HourTime
                    )
                    GroupDivider()
                    SwitchRow(
                        icon = AppIcons.Public,
                        title = "Automatic Timezone",
                        subtitle = "Off records timestamps in UTC",
                        checked = preferences.useAutoTimezone,
                        onCheckedChange = viewModel::setUseAutoTimezone
                    )
                    GroupDivider()
                    PickerRow(
                        icon = AppIcons.CalendarToday,
                        title = "Date Format",
                        value = preferences.dateFormat.label,
                        testTag = "settings_date_format_row",
                        onClick = { activePicker = SettingsPickerSheet.DATE_FORMAT }
                    )
                }
            }

            // 3. LOCATION & APPEARANCE
            item {
                SettingsGroupSection(title = "Location & Appearance") {
                    val customAddressSubtitle = when {
                        activeCustomLabel != null -> "Active: $activeCustomLabel"
                        savedAddressesCount > 0 -> "$savedAddressesCount saved • Auto-apply ${if (preferences.autoApplySavedAddress) "on" else "off"}"
                        else -> "Pin map locations & custom stamp address"
                    }
                    NavigationRow(
                        icon = AppIcons.AddLocation,
                        title = "Custom & Saved Addresses",
                        subtitle = customAddressSubtitle,
                        testTag = "settings_saved_addresses_button",
                        onClick = onOpenSavedAddresses
                    )
                    GroupDivider()
                    SwitchRow(
                        icon = AppIcons.GpsFixed,
                        title = "Automatic GPS",
                        subtitle = "Live location tagging while capturing",
                        checked = preferences.autoLocationEnabled,
                        onCheckedChange = viewModel::setAutoLocation
                    )
                    GroupDivider()
                    SegmentedRow(
                        icon = AppIcons.Palette,
                        title = "Theme",
                        options = listOf(
                            SegmentedOption(
                                value = ThemeMode.LIGHT,
                                label = "Light",
                                testTag = "theme_option_light"
                            ),
                            SegmentedOption(
                                value = ThemeMode.DARK,
                                label = "Dark",
                                testTag = "theme_option_dark"
                            ),
                            SegmentedOption(
                                value = ThemeMode.SYSTEM,
                                label = "Auto",
                                testTag = "theme_option_system"
                            )
                        ),
                        selected = preferences.themeMode,
                        onSelect = viewModel::setThemeMode
                    )
                }
            }

            // 4. SYSTEM & DIAGNOSTICS
            item {
                SettingsGroupSection(title = "System & Diagnostics") {
                    NavigationRow(
                        icon = AppIcons.HealthAndSafety,
                        title = "Location & Timing Diagnostics",
                        subtitle = "Live GPS fix age, clock sync & geocoder test",
                        testTag = "settings_diagnostics_button",
                        onClick = onOpenDiagnostics
                    )
                    GroupDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                                runCatching { context.startActivity(intent) }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        RowIconBadge(icon = AppIcons.Security)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Permissions",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = permissionSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                                runCatching { context.startActivity(intent) }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Manage",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Minimal Footer Caption
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "GPS Camera v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Photos and GPS metadata stay private on your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    // Material 3 Bottom Sheet Picker for multi-option rows
    activePicker?.let { sheet ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { activePicker = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            when (sheet) {
                SettingsPickerSheet.PHOTO_QUALITY -> {
                    PickerSheetContent(
                        title = "Photo Quality",
                        options = PhotoQualityPref.entries.map { q ->
                            PickerOption(
                                value = q,
                                title = q.label,
                                subtitle = "Max ${q.maxLongEdgePx}px • ${q.jpegQuality}% JPEG"
                            )
                        },
                        selected = preferences.photoQuality,
                        onSelect = {
                            viewModel.setPhotoQuality(it)
                            activePicker = null
                        }
                    )
                }

                SettingsPickerSheet.UNIT_SYSTEM -> {
                    PickerSheetContent(
                        title = "Measurement Units",
                        options = listOf(
                            PickerOption(UnitSystem.METRIC, "Metric", "Celsius (°C), meters, km/h"),
                            PickerOption(UnitSystem.IMPERIAL, "Imperial", "Fahrenheit (°F), feet, mph")
                        ),
                        selected = preferences.unitSystem,
                        onSelect = {
                            viewModel.setUnitSystem(it)
                            activePicker = null
                        }
                    )
                }

                SettingsPickerSheet.COORDINATE_FORMAT -> {
                    PickerSheetContent(
                        title = "Coordinate Format",
                        options = listOf(
                            PickerOption(CoordinateFormat.DECIMAL, "Decimal Degrees", "e.g. 37.421998° N, 122.084000° W"),
                            PickerOption(CoordinateFormat.DMS, "Degrees, Minutes, Seconds", "e.g. 37°25'19.2\"N, 122°05'02.4\"W")
                        ),
                        selected = preferences.coordinateFormat,
                        onSelect = {
                            viewModel.setCoordinateFormat(it)
                            activePicker = null
                        }
                    )
                }

                SettingsPickerSheet.DATE_FORMAT -> {
                    PickerSheetContent(
                        title = "Date Format",
                        options = DateFormatPref.entries.map { df ->
                            PickerOption(value = df, title = df.label, subtitle = df.pattern)
                        },
                        selected = preferences.dateFormat,
                        onSelect = {
                            viewModel.setDateFormat(it)
                            activePicker = null
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun FeaturedNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun NavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        RowIconBadge(icon = icon)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        )
    }
}

@Composable
private fun PickerRow(
    icon: ImageVector,
    title: String,
    value: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        RowIconBadge(icon = icon)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Choose $title",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        )
    }
}

@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        RowIconBadge(icon = icon)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

private data class SegmentedOption<T>(
    val value: T,
    val label: String,
    val testTag: String
)

@Composable
private fun <T> SegmentedRow(
    icon: ImageVector,
    title: String,
    options: List<SegmentedOption<T>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RowIconBadge(icon = icon)
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.forEach { option ->
                    val isSelected = option.value == selected
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                            )
                            .clickable { onSelect(option.value) }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag(option.testTag),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowIconBadge(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.padding(start = 66.dp, end = 16.dp)
    )
}

@Composable
private fun <T> PickerSheetContent(
    title: String,
    options: List<PickerOption<T>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        options.forEach { option ->
            val isSelected = option.value == selected
            val shape = RoundedCornerShape(16.dp)
            Surface(
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                },
                shape = shape,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .clickable { onSelect(option.value) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = option.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (option.subtitle != null) {
                            Text(
                                text = option.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}
