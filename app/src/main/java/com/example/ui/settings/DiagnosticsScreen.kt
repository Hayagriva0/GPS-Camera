package com.example.ui.settings

import android.location.Geocoder
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import com.example.ui.icons.AppIcons
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.local.PhotoEntity
import com.example.data.location.LiveTelemetryState
import com.example.data.location.LocationStatus
import com.example.data.location.LocationTelemetryManager
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.UserPreferences
import com.example.data.weather.WeatherSnapshot
import com.example.ui.components.rememberLiveClockMillis
import com.example.ui.theme.PrimaryGreen
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TelemetryMonoStyle
import com.example.util.TelemetryFormatter
import kotlinx.coroutines.launch
import java.util.TimeZone
import kotlin.math.abs

private enum class CheckLevel { PASS, WARN, FAIL }

private data class DiagnosticCheckItem(
    val title: String,
    val detail: String,
    val level: CheckLevel
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    telemetry: LiveTelemetryState,
    preferences: UserPreferences,
    weather: WeatherSnapshot?,
    latestPhoto: PhotoEntity?,
    onStartTelemetry: () -> Unit,
    onStopTelemetry: () -> Unit,
    onRequestFreshFix: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    // Keep real GPS, compass, and staleness watchdog active while inspecting diagnostics
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> onStartTelemetry()
                Lifecycle.Event.ON_STOP -> onStopTelemetry()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onStartTelemetry()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            onStopTelemetry()
        }
    }

    val nowMillis = rememberLiveClockMillis(tickIntervalMs = 1_000L)
    val nowElapsedNanos = SystemClock.elapsedRealtimeNanos()

    val fixAgeSeconds = TelemetryFormatter.computeFixAgeSeconds(
        fixTimestampMillis = telemetry.fixTimestampMillis,
        nowMillis = nowMillis,
        fixElapsedRealtimeNanos = telemetry.fixElapsedRealtimeNanos,
        nowElapsedRealtimeNanos = nowElapsedNanos
    )
    val isFixStale = TelemetryFormatter.isStaleFix(
        fixTimestampMillis = telemetry.fixTimestampMillis,
        nowMillis = nowMillis,
        fixElapsedRealtimeNanos = telemetry.fixElapsedRealtimeNanos,
        nowElapsedRealtimeNanos = nowElapsedNanos
    )

    var gpsActionFeedback by remember { mutableStateOf<String?>(null) }
    var isTestingGeocode by remember { mutableStateOf(false) }
    var geocodeTestResult by remember { mutableStateOf<String?>(null) }

    val deviceTz = TimeZone.getDefault()
    val geocoderPresent = remember { Geocoder.isPresent() }

    val checks = listOf(
        DiagnosticCheckItem(
            title = "Location Permission",
            detail = when {
                telemetry.hasFineLocationPermission -> "Precise GPS"
                telemetry.hasCoarseLocationPermission -> "Coarse Only"
                else -> "Denied"
            },
            level = when {
                telemetry.hasFineLocationPermission -> CheckLevel.PASS
                telemetry.hasCoarseLocationPermission -> CheckLevel.WARN
                else -> CheckLevel.FAIL
            }
        ),
        DiagnosticCheckItem(
            title = "Location Provider",
            detail = if (telemetry.isGpsProviderEnabled) "System ON" else "System OFF",
            level = if (telemetry.isGpsProviderEnabled) CheckLevel.PASS else CheckLevel.FAIL
        ),
        DiagnosticCheckItem(
            title = "Fresh GPS Fix",
            detail = when {
                !telemetry.hasCoordinates -> "Acquiring"
                isFixStale -> "Stale (${fixAgeSeconds}s)"
                else -> "Fresh (${fixAgeSeconds ?: 0}s)"
            },
            level = when {
                telemetry.hasCoordinates && !isFixStale && telemetry.status == LocationStatus.ACCURATE -> CheckLevel.PASS
                telemetry.hasCoordinates && !isFixStale -> CheckLevel.WARN
                else -> CheckLevel.FAIL
            }
        ),
        DiagnosticCheckItem(
            title = "Device Clock & Zone",
            detail = deviceTz.id,
            level = if (nowMillis > 1_700_000_000_000L && deviceTz.id.isNotBlank()) CheckLevel.PASS else CheckLevel.WARN
        ),
        DiagnosticCheckItem(
            title = "Geocoder & Network",
            detail = when {
                !geocoderPresent -> "No Geocoder"
                telemetry.isOnline -> "Online Ready"
                else -> "Offline Mode"
            },
            level = when {
                geocoderPresent && telemetry.isOnline -> CheckLevel.PASS
                geocoderPresent -> CheckLevel.WARN
                else -> CheckLevel.FAIL
            }
        ),
        DiagnosticCheckItem(
            title = "Compass & Magnet",
            detail = if (telemetry.compassDegrees != null || telemetry.magneticFieldMicroTesla != null) {
                "Active"
            } else {
                "Awaiting Sensor"
            },
            level = if (telemetry.compassDegrees != null || telemetry.magneticFieldMicroTesla != null) {
                CheckLevel.PASS
            } else {
                CheckLevel.WARN
            }
        )
    )
    val passedCount = checks.count { it.level == CheckLevel.PASS }

    val activeStampOutput = buildList {
        if (preferences.stampShowDateTime) {
            val d = TelemetryFormatter.formatDate(nowMillis, preferences.dateFormat, preferences.useAutoTimezone)
            val t = TelemetryFormatter.formatTime(
                epochMillis = nowMillis,
                use24Hour = preferences.use24HourTime,
                useAutoTimezone = preferences.useAutoTimezone,
                includeTimezoneAbbrev = false
            )
            add("$d  $t")
        }
        if (preferences.stampShowTimezone) {
            add(TelemetryFormatter.formatTimezoneOffset(nowMillis, preferences.useAutoTimezone))
        }
    }.joinToString("  •  ").ifBlank { "Date & Time hidden in template" }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Location & Timing Diagnostics",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("diagnostics_back_button")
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
                .testTag("diagnostics_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. OVERALL HEALTH SUMMARY
            item {
                DiagnosticCard(
                    title = "System Health Summary",
                    icon = AppIcons.HealthAndSafety,
                    badgeText = "$passedCount / ${checks.size} Optimal",
                    badgeColor = when {
                        passedCount >= 5 -> PrimaryGreen
                        passedCount >= 3 -> StatusWarning
                        else -> StatusError
                    },
                    modifier = Modifier.testTag("diagnostics_summary_card")
                ) {
                    checks.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { item ->
                                CheckTile(item = item, modifier = Modifier.weight(1f))
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 2. LIVE CLOCK, TIMEZONE & EXIF SYNC
            item {
                val utcTime = TelemetryFormatter.formatTime(
                    epochMillis = nowMillis,
                    use24Hour = true,
                    useAutoTimezone = false,
                    includeTimezoneAbbrev = true
                )
                val localTime = TelemetryFormatter.formatTime(
                    epochMillis = nowMillis,
                    use24Hour = preferences.use24HourTime,
                    useAutoTimezone = true,
                    includeTimezoneAbbrev = true
                )
                val tzOffset = TelemetryFormatter.formatTimezoneOffset(nowMillis, useAutoTimezone = true)
                val exifDate = TelemetryFormatter.formatExifDateTime(nowMillis, preferences.useAutoTimezone)
                val exifOffset = TelemetryFormatter.formatExifOffsetTime(nowMillis, preferences.useAutoTimezone)
                val clockDriftLabel = telemetry.fixTimestampMillis?.let { fixMs ->
                    val diffSec = abs(nowMillis - fixMs) / 1000L
                    when {
                        diffSec <= 5L -> "${diffSec}s (In Sync)"
                        diffSec <= 60L -> "${diffSec}s since last GPS fix"
                        else -> "${diffSec}s behind device clock"
                    }
                } ?: "Awaiting GPS fix"

                DiagnosticCard(
                    title = "Live Clock & Timezone",
                    icon = AppIcons.AccessTime,
                    badgeText = if (preferences.useAutoTimezone) "Auto TZ" else "UTC Mode",
                    badgeColor = PrimaryGreen,
                    modifier = Modifier.testTag("diagnostics_clock_card")
                ) {
                    DiagRow(label = "Local Device Time", value = localTime, mono = true)
                    DiagRow(label = "UTC Reference Time", value = utcTime, mono = true)
                    DiagRow(label = "Device Timezone", value = "${deviceTz.id} ($tzOffset)")
                    DiagRow(label = "Clock Format", value = if (preferences.use24HourTime) "24-Hour" else "12-Hour AM/PM")
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    DiagRow(label = "Active Stamp Text", value = activeStampOutput, mono = true)
                    DiagRow(label = "EXIF DateTimeOriginal", value = "$exifDate ($exifOffset)", mono = true)
                    DiagRow(label = "GPS vs Device Clock", value = clockDriftLabel)
                }
            }

            // 3. LIVE GPS & REVERSE GEOCODING
            item {
                val fixAgeLabel = when {
                    fixAgeSeconds == null -> "No fix received yet"
                    isFixStale -> "${fixAgeSeconds}s ago • Stale (> ${TelemetryFormatter.STALE_FIX_THRESHOLD_SECONDS}s)"
                    else -> "${fixAgeSeconds}s ago • Fresh"
                }
                val plusCode = TelemetryFormatter.formatPlusCode(
                    telemetry.latitude,
                    telemetry.longitude,
                    shortCode = false
                ) ?: "Unavailable"

                DiagnosticCard(
                    title = "Live GPS & Address Resolution",
                    icon = AppIcons.GpsFixed,
                    badgeText = telemetry.status.name.replace('_', ' '),
                    badgeColor = when (telemetry.status) {
                        LocationStatus.ACCURATE -> PrimaryGreen
                        LocationStatus.APPROXIMATE, LocationStatus.ACQUIRING -> StatusWarning
                        else -> StatusError
                    },
                    modifier = Modifier.testTag("diagnostics_gps_card")
                ) {
                    DiagRow(label = "Location Provider", value = telemetry.locationProvider?.uppercase() ?: "None")
                    DiagRow(
                        label = "Decimal Coords",
                        value = TelemetryFormatter.formatCoordinates(
                            telemetry.latitude,
                            telemetry.longitude,
                            CoordinateFormat.DECIMAL
                        ),
                        mono = true
                    )
                    DiagRow(
                        label = "DMS Coords",
                        value = TelemetryFormatter.formatCoordinates(
                            telemetry.latitude,
                            telemetry.longitude,
                            CoordinateFormat.DMS
                        ),
                        mono = true
                    )
                    DiagRow(label = "Global Plus Code", value = plusCode, mono = true)
                    DiagRow(
                        label = "Horizontal Accuracy",
                        value = TelemetryFormatter.formatAccuracy(telemetry.accuracyMeters, preferences.unitSystem)
                    )
                    DiagRow(
                        label = "Altitude",
                        value = TelemetryFormatter.formatAltitude(telemetry.altitudeMeters, preferences.unitSystem)
                    )
                    DiagRow(
                        label = "Last Fix Age",
                        value = fixAgeLabel,
                        valueColor = if (isFixStale) StatusError else MaterialTheme.colorScheme.onSurface
                    )
                    DiagRow(
                        label = "Resolved Address",
                        value = telemetry.address?.let { addr ->
                            val tag = if (addr.fromCache) " [Cached]" else " [Live]"
                            "${addr.fullAddress}$tag"
                        } ?: if (telemetry.hasCoordinates) "Pending reverse geocode" else "Waiting for coordinates"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                onRequestFreshFix()
                                gpsActionFeedback = "Requested fresh high-accuracy GPS fix at ${
                                    TelemetryFormatter.formatTime(
                                        epochMillis = System.currentTimeMillis(),
                                        use24Hour = preferences.use24HourTime,
                                        useAutoTimezone = true,
                                        includeTimezoneAbbrev = false
                                    )
                                }"
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("diagnostics_force_gps_button")
                        ) {
                            Icon(
                                imageVector = AppIcons.MyLocation,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Force GPS", maxLines = 1)
                        }

                        OutlinedButton(
                            enabled = !isTestingGeocode && telemetry.hasCoordinates,
                            onClick = {
                                val lat = telemetry.latitude ?: return@OutlinedButton
                                val lng = telemetry.longitude ?: return@OutlinedButton
                                isTestingGeocode = true
                                geocodeTestResult = null
                                scope.launch {
                                    val started = SystemClock.elapsedRealtime()
                                    val resolved = LocationTelemetryManager.reverseGeocode(context, lat, lng)
                                    val elapsedMs = SystemClock.elapsedRealtime() - started
                                    geocodeTestResult = if (resolved != null) {
                                        "Resolved in ${elapsedMs}ms: ${resolved.fullAddress}"
                                    } else if (!telemetry.isOnline) {
                                        "Device is offline — reverse geocoder unavailable (${elapsedMs}ms)"
                                    } else {
                                        "Geocoder returned no street match (${elapsedMs}ms)"
                                    }
                                    isTestingGeocode = false
                                }
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("diagnostics_test_geocoder_button")
                        ) {
                            if (isTestingGeocode) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(15.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = AppIcons.LocationSearching,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Geocoder", maxLines = 1)
                        }
                    }

                    gpsActionFeedback?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    geocodeTestResult?.let { msg ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            // 4. SENSORS, WEATHER & LATEST PHOTO SYNC
            item {
                DiagnosticCard(
                    title = "Sensors, Weather & Capture Sync",
                    icon = AppIcons.Explore,
                    badgeText = if (latestPhoto != null) "Photo Logged" else "No Shots Yet",
                    badgeColor = PrimaryGreen,
                    modifier = Modifier.testTag("diagnostics_sync_card")
                ) {
                    DiagRow(
                        label = "Compass Heading",
                        value = TelemetryFormatter.formatCompass(telemetry.compassDegrees)
                    )
                    DiagRow(
                        label = "Magnetic Field",
                        value = TelemetryFormatter.formatMagneticField(telemetry.magneticFieldMicroTesla)
                    )
                    DiagRow(
                        label = "Live Weather",
                        value = weather?.let { w ->
                            val temp = TelemetryFormatter.formatTemperature(w.temperatureCelsius, preferences.unitSystem)
                            val wind = TelemetryFormatter.formatWindSpeed(w.windSpeedKmh, preferences.unitSystem)
                            val hum = TelemetryFormatter.formatHumidity(w.humidityPercent)
                            "$temp • ${w.condition} • $wind • $hum"
                        } ?: if (telemetry.isOnline) "Waiting for coordinates" else "Offline"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.PhotoCamera,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Latest Captured Photo Sync",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (latestPhoto != null) {
                        DiagRow(label = "File Name", value = latestPhoto.fileName, mono = true)
                        DiagRow(
                            label = "Captured Timestamp",
                            value = TelemetryFormatter.formatShortDateTime(
                                epochMillis = latestPhoto.capturedAtMillis,
                                dateFormat = preferences.dateFormat,
                                use24Hour = preferences.use24HourTime,
                                useAutoTimezone = preferences.useAutoTimezone,
                                includeSeconds = true
                            ),
                            mono = true
                        )
                        DiagRow(
                            label = "Photo Coordinates",
                            value = TelemetryFormatter.formatCoordinates(
                                latestPhoto.latitude,
                                latestPhoto.longitude,
                                preferences.coordinateFormat
                            ),
                            mono = true
                        )
                        DiagRow(
                            label = "Address Sync Status",
                            value = when {
                                !latestPhoto.fullAddress.isNullOrBlank() -> "Synced (${latestPhoto.streetAddress ?: latestPhoto.fullAddress})"
                                latestPhoto.needsAddressSync -> "Queued for online sync"
                                else -> "No coordinates recorded"
                            }
                        )
                    } else {
                        Text(
                            text = "Capture a GPS photo to inspect its synced timestamp, EXIF coordinates, and street address record here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun DiagnosticCard(
    title: String,
    icon: ImageVector,
    badgeText: String,
    badgeColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            Surface(
                color = badgeColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f))
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun CheckTile(
    item: DiagnosticCheckItem,
    modifier: Modifier = Modifier
) {
    val (icon, tint) = when (item.level) {
        CheckLevel.PASS -> Icons.Default.CheckCircle to PrimaryGreen
        CheckLevel.WARN -> AppIcons.WarningAmber to StatusWarning
        CheckLevel.FAIL -> AppIcons.ErrorOutline to StatusError
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DiagRow(
    label: String,
    value: String,
    mono: Boolean = false,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = if (mono) TelemetryMonoStyle else MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = valueColor
        )
    }
}
