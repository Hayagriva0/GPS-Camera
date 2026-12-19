package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import com.example.ui.icons.AppIcons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.location.LiveTelemetryState
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.StampLogoPreset
import com.example.data.preferences.StampMapType
import com.example.data.preferences.StampStyle
import com.example.data.preferences.UserPreferences
import com.example.data.weather.WeatherSnapshot
import com.example.ui.theme.PrimaryGreen
import com.example.ui.theme.SecondaryGreen
import com.example.ui.theme.SoftMintBadge
import com.example.ui.theme.TelemetryMonoStyle
import com.example.util.TelemetryFormatter
import kotlinx.coroutines.delay
import java.io.File

/**
 * Emits the current epoch wall-clock time every [tickIntervalMs] milliseconds while composed,
 * aligned cleanly to whole second boundaries so live camera HUDs and diagnostics never freeze.
 */
@Composable
fun rememberLiveClockMillis(tickIntervalMs: Long = 1_000L): Long {
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tickIntervalMs) {
        while (true) {
            val current = System.currentTimeMillis()
            nowMillis = current
            val remainder = current % tickIntervalMs
            val nextDelay = (tickIntervalMs - remainder).coerceIn(100L, tickIntervalMs)
            delay(nextDelay)
        }
    }
    return nowMillis
}

/**
 * Live Compose preview of the GPS stamp overlay matching both [StampStyle.DARK_TRANSLUCENT]
 * (split rounded map tile + dark translucent glass info card with logo & bottom sensor bar)
 * and [StampStyle.CLASSIC_WHITE] (full-width crisp white card).
 */
@Composable
fun StampOverlayPreviewCard(
    preferences: UserPreferences,
    telemetry: LiveTelemetryState,
    weather: WeatherSnapshot?,
    modifier: Modifier = Modifier,
    previewTimestampMillis: Long? = null,
    mapSnapshot: Bitmap? = null,
    isMapLoading: Boolean = false
) {
    val activeTimestampMillis = previewTimestampMillis ?: rememberLiveClockMillis()
    val shortAddress = listOfNotNull(
        telemetry.address?.city?.takeIf { it.isNotBlank() },
        telemetry.address?.country?.takeIf { it.isNotBlank() }
    ).joinToString(", ").ifBlank {
        telemetry.address?.streetAddress
            ?: if (telemetry.hasCoordinates) "Captured Location" else "GPS Location Preview"
    }

    val fullAddress = telemetry.address?.fullAddress
        ?: if (telemetry.hasCoordinates) {
            if (telemetry.isOnline) "Resolving street address…" else "Offline — GPS coordinates active"
        } else {
            "Enable GPS to stamp real street address"
        }

    val latLongText = if (telemetry.hasCoordinates) {
        when (preferences.coordinateFormat) {
            CoordinateFormat.DECIMAL -> TelemetryFormatter.formatLatLongPlain(telemetry.latitude, telemetry.longitude)
            CoordinateFormat.DMS -> TelemetryFormatter.formatCoordinates(telemetry.latitude, telemetry.longitude, CoordinateFormat.DMS)
        }
    } else {
        "Waiting for GPS coordinates"
    }

    val plusCode = TelemetryFormatter.formatPlusCode(
        telemetry.latitude,
        telemetry.longitude,
        shortCode = !telemetry.address?.city.isNullOrBlank()
    )

    val dateTimeText = buildList {
        if (preferences.stampShowDateTime) {
            add(
                TelemetryFormatter.formatShortDateTime(
                    epochMillis = activeTimestampMillis,
                    dateFormat = preferences.dateFormat,
                    use24Hour = preferences.use24HourTime,
                    useAutoTimezone = preferences.useAutoTimezone,
                    includeSeconds = true
                )
            )
        }
        if (preferences.stampShowTimezone) {
            add(TelemetryFormatter.formatTimezoneOffset(activeTimestampMillis, preferences.useAutoTimezone))
        }
    }.joinToString(" • ")

    when (preferences.stampStyle) {
        StampStyle.DARK_TRANSLUCENT -> DarkTranslucentStampPreview(
            preferences = preferences,
            telemetry = telemetry,
            weather = weather,
            shortAddress = shortAddress,
            fullAddress = fullAddress,
            latLongText = latLongText,
            plusCode = plusCode,
            dateTimeText = dateTimeText,
            mapSnapshot = mapSnapshot,
            isMapLoading = isMapLoading,
            modifier = modifier
        )
        StampStyle.CLASSIC_WHITE -> ClassicWhiteStampPreview(
            preferences = preferences,
            telemetry = telemetry,
            weather = weather,
            shortAddress = shortAddress,
            fullAddress = fullAddress,
            latLongText = latLongText,
            plusCode = plusCode,
            dateTimeText = dateTimeText,
            mapSnapshot = mapSnapshot,
            isMapLoading = isMapLoading,
            modifier = modifier
        )
    }
}

@Composable
private fun DarkTranslucentStampPreview(
    preferences: UserPreferences,
    telemetry: LiveTelemetryState,
    weather: WeatherSnapshot?,
    shortAddress: String,
    fullAddress: String,
    latLongText: String,
    plusCode: String?,
    dateTimeText: String,
    mapSnapshot: Bitmap?,
    isMapLoading: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (preferences.stampShowMap) {
            MiniMapPreviewTile(
                mapType = preferences.stampMapType,
                mapSnapshot = mapSnapshot,
                isLoading = isMapLoading,
                modifier = Modifier
                    .width(92.dp)
                    .fillMaxHeight()
            )
        }

        Surface(
            modifier = Modifier.weight(1f),
            color = Color(0xD4121514),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (preferences.stampShowShortAddress) {
                            Text(
                                text = shortAddress,
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (preferences.stampShowAddress && fullAddress != shortAddress) {
                            Text(
                                text = fullAddress,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp, lineHeight = 13.5.sp),
                                color = Color.White.copy(alpha = 0.88f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (preferences.stampShowCoordinates) {
                            Text(
                                text = latLongText,
                                style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                                color = Color.White.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (preferences.stampShowPlusCode) {
                            Text(
                                text = "Plus Code : ${plusCode ?: "Pending GPS"}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = Color.White.copy(alpha = 0.92f),
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (dateTimeText.isNotBlank()) {
                            Text(
                                text = dateTimeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = Color.White.copy(alpha = 0.86f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (preferences.stampShowCustomNotes && preferences.customNotes.isNotBlank()) {
                            Text(
                                text = "Note : ${preferences.customNotes.trim()}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val extraMeta = buildList {
                            if (preferences.stampShowPersonName && preferences.personName.isNotBlank()) {
                                add("By : ${preferences.personName.trim()}")
                            }
                            if (preferences.stampShowProjectDetails) {
                                val proj = listOf(preferences.projectName.trim(), preferences.siteName.trim())
                                    .filter { it.isNotEmpty() }
                                    .joinToString(" — ")
                                if (proj.isNotEmpty()) add(proj)
                            }
                            if (preferences.stampShowNumbering) {
                                add("#${preferences.photoSequenceNumber}")
                            }
                        }.joinToString(" • ")
                        if (extraMeta.isNotBlank()) {
                            Text(
                                text = extraMeta,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = Color(0xFF86EFAC),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Top-Right Logo + Weather Column
                    if (preferences.stampShowLogo || preferences.stampShowWeather) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (preferences.stampShowLogo) {
                                StampLogoBadgePreview(
                                    customLogoPath = preferences.customLogoPath,
                                    preset = preferences.stampLogoPreset,
                                    sizeDp = 38
                                )
                            }
                            if (preferences.stampShowWeather) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = AppIcons.WbSunny,
                                        contentDescription = null,
                                        tint = Color(0xFFFACC15),
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = TelemetryFormatter.formatTemperature(
                                            weather?.temperatureCelsius,
                                            preferences.unitSystem
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom Horizontal Sensor Footer Bar (Wind, Humidity, Altitude, Magnetic Field)
                val footerItems = buildList {
                    if (preferences.stampShowWind) {
                        add(
                            Triple(
                                AppIcons.Air,
                                Color(0xFF38BDF8),
                                TelemetryFormatter.formatWindSpeed(weather?.windSpeedKmh, preferences.unitSystem)
                            )
                        )
                    }
                    if (preferences.stampShowHumidity) {
                        add(
                            Triple(
                                AppIcons.WaterDrop,
                                Color(0xFF60A5FA),
                                TelemetryFormatter.formatHumidity(weather?.humidityPercent)
                            )
                        )
                    }
                    if (preferences.stampShowAltitude) {
                        add(
                            Triple(
                                AppIcons.Terrain,
                                Color(0xFFFBBF24),
                                if (telemetry.altitudeMeters != null) {
                                    TelemetryFormatter.formatAltitude(telemetry.altitudeMeters, preferences.unitSystem)
                                } else "—"
                            )
                        )
                    }
                    if (preferences.stampShowMagneticField) {
                        add(
                            Triple(
                                AppIcons.Sensors,
                                Color(0xFFA78BFA),
                                TelemetryFormatter.formatMagneticField(telemetry.magneticFieldMicroTesla)
                            )
                        )
                    }
                    if (size < 4 && preferences.stampShowCompass && telemetry.compassDegrees != null) {
                        add(
                            Triple(
                                AppIcons.Explore,
                                Color(0xFF4ADE80),
                                TelemetryFormatter.formatCompass(telemetry.compassDegrees)
                            )
                        )
                    }
                    if (size < 4 && preferences.stampShowAccuracy && telemetry.accuracyMeters != null) {
                        add(
                            Triple(
                                AppIcons.GpsFixed,
                                Color(0xFF4ADE80),
                                TelemetryFormatter.formatAccuracy(telemetry.accuracyMeters, preferences.unitSystem)
                            )
                        )
                    }
                }

                if (footerItems.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        footerItems.take(4).forEach { (icon, tint, label) ->
                            SensorFooterChip(icon = icon, tint = tint, text = label)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassicWhiteStampPreview(
    preferences: UserPreferences,
    telemetry: LiveTelemetryState,
    weather: WeatherSnapshot?,
    shortAddress: String,
    fullAddress: String,
    latLongText: String,
    plusCode: String?,
    dateTimeText: String,
    mapSnapshot: Bitmap?,
    isMapLoading: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color(0xFAFFFFFF),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(PrimaryGreen)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (preferences.stampShowMap) {
                    MiniMapPreviewTile(
                        mapType = preferences.stampMapType,
                        mapSnapshot = mapSnapshot,
                        isLoading = isMapLoading,
                        modifier = Modifier
                            .width(82.dp)
                            .fillMaxHeight()
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = SoftMintBadge,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "GPS CAMERA",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = SecondaryGreen,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (dateTimeText.isNotBlank()) {
                            Text(
                                text = dateTimeText,
                                style = TelemetryMonoStyle.copy(fontSize = 9.sp),
                                color = Color(0xFF64748B),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (preferences.stampShowShortAddress || preferences.stampShowAddress) {
                        Text(
                            text = if (preferences.stampShowShortAddress) shortAddress else fullAddress,
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF141E17),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (preferences.stampShowAddress && fullAddress != shortAddress) {
                        Text(
                            text = fullAddress,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                            color = Color(0xFF64748B),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (preferences.stampShowCoordinates || preferences.stampShowPlusCode) {
                        val line = buildList {
                            if (preferences.stampShowCoordinates) add(latLongText)
                            if (preferences.stampShowPlusCode && plusCode != null) add("Plus $plusCode")
                        }.joinToString(" • ")
                        Text(
                            text = line,
                            style = TelemetryMonoStyle.copy(fontSize = 9.5.sp),
                            color = SecondaryGreen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val meta = buildList {
                        if (preferences.stampShowWeather && weather != null) {
                            add(TelemetryFormatter.formatTemperature(weather.temperatureCelsius, preferences.unitSystem))
                        }
                        if (preferences.stampShowWind && weather?.windSpeedKmh != null) {
                            add(TelemetryFormatter.formatWindSpeed(weather.windSpeedKmh, preferences.unitSystem))
                        }
                        if (preferences.stampShowHumidity && weather?.humidityPercent != null) {
                            add(TelemetryFormatter.formatHumidity(weather.humidityPercent))
                        }
                        if (preferences.stampShowAltitude && telemetry.altitudeMeters != null) {
                            add(TelemetryFormatter.formatAltitude(telemetry.altitudeMeters, preferences.unitSystem))
                        }
                        if (preferences.stampShowNumbering) {
                            add("#${preferences.photoSequenceNumber}")
                        }
                    }.joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = Color(0xFF475569),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SensorFooterChip(
    icon: ImageVector,
    tint: Color,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1
        )
    }
}

@Composable
fun MiniMapPreviewTile(
    mapType: StampMapType,
    modifier: Modifier = Modifier,
    isCircular: Boolean = false,
    mapSnapshot: Bitmap? = null,
    isLoading: Boolean = false
) {
    val bgColor = when (mapType) {
        StampMapType.SATELLITE -> Color(0xFF1E293B)
        StampMapType.HYBRID -> Color(0xFF1F3328)
    }
    val roadColor = when (mapType) {
        StampMapType.SATELLITE -> Color(0xFF334155)
        StampMapType.HYBRID -> Color(0xFF4ADE80).copy(alpha = 0.35f)
    }
    val accentRoad = when (mapType) {
        StampMapType.SATELLITE -> Color(0xFF475569)
        StampMapType.HYBRID -> Color(0xFF22C55E).copy(alpha = 0.55f)
    }
    val shape = if (isCircular) CircleShape else RoundedCornerShape(14.dp)
    val validBitmap = remember(mapSnapshot) {
        mapSnapshot?.takeIf { !it.isRecycled }?.asImageBitmap()
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(1.dp, Color.White.copy(alpha = 0.45f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (validBitmap != null) {
            Image(
                bitmap = validBitmap,
                contentDescription = "Real location map preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawLine(roadColor, Offset(w * 0.25f, 0f), Offset(w * 0.32f, h), strokeWidth = 5f)
                drawLine(roadColor, Offset(0f, h * 0.42f), Offset(w, h * 0.36f), strokeWidth = 5f)
                drawLine(accentRoad, Offset(w * 0.68f, 0f), Offset(w * 0.52f, h), strokeWidth = 4f)
                drawLine(accentRoad, Offset(0f, h * 0.72f), Offset(w, h * 0.78f), strokeWidth = 3f)
            }
            Icon(
                imageVector = Icons.Default.LocationOn,
                contentDescription = null,
                tint = Color(0xFFEA4335),
                modifier = Modifier.size(if (isCircular) 16.dp else 24.dp)
            )
        }

        if (isLoading && !isCircular) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    strokeWidth = 1.6.dp,
                    color = Color.White,
                    modifier = Modifier.size(10.dp)
                )
            }
        }
    }
}

@Composable
fun StampLogoBadgePreview(
    customLogoPath: String,
    sizeDp: Int,
    isCircular: Boolean = false,
    preset: StampLogoPreset = StampLogoPreset.APP_LOGO
) {
    val shape = if (isCircular) CircleShape else RoundedCornerShape(10.dp)
    val customFile = customLogoPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    val bgColor = when {
        customFile != null -> Color.White
        preset == StampLogoPreset.APP_LOGO -> Color(0xFFEBF1FA)
        preset == StampLogoPreset.GPS_TARGET -> Color(0xFF059669)
        preset == StampLogoPreset.COMPASS -> Color(0xFF0F172A)
        else -> Color(0xFF0F2A1D)
    }

    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(bgColor)
            .border(1.dp, Color.White.copy(alpha = 0.45f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (customFile != null) {
            AsyncImage(
                model = customFile,
                contentDescription = "Custom stamp logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            when (preset) {
                StampLogoPreset.APP_LOGO -> {
                    Image(
                        painter = painterResource(id = R.drawable.ic_gps_camera_logo),
                        contentDescription = "GPS Camera badge",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                StampLogoPreset.GPS_TARGET -> {
                    Icon(
                        imageVector = AppIcons.GpsFixed,
                        contentDescription = "GPS Target badge",
                        tint = Color.White,
                        modifier = Modifier.size((sizeDp * 0.58f).dp)
                    )
                }
                StampLogoPreset.COMPASS -> {
                    Icon(
                        imageVector = AppIcons.Explore,
                        contentDescription = "Compass badge",
                        tint = Color(0xFFF87171),
                        modifier = Modifier.size((sizeDp * 0.60f).dp)
                    )
                }
                StampLogoPreset.VERIFIED -> {
                    Icon(
                        imageVector = AppIcons.VerifiedUser,
                        contentDescription = "Verified badge",
                        tint = Color(0xFF22C55E),
                        modifier = Modifier.size((sizeDp * 0.58f).dp)
                    )
                }
            }
        }
    }
}
