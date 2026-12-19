package com.example.ui.gallery

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Share
import com.example.ui.icons.AppIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.PhotoEntity
import com.example.data.maps.StaticMapSnapshotProvider
import com.example.data.preferences.StampMapType
import com.example.data.preferences.UserPreferences
import com.example.data.storage.MediaStorePhotoSaver
import com.example.ui.theme.HudScrimDark
import com.example.ui.theme.TelemetryMonoStyle
import com.example.util.TelemetryFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoDetailScreen(
    photo: PhotoEntity?,
    preferences: UserPreferences,
    isOnline: Boolean,
    mapSnapshotProvider: StaticMapSnapshotProvider,
    onBack: () -> Unit,
    onOpenOnMap: (Long) -> Unit,
    onDeleteConfirmed: (PhotoEntity) -> Unit
) {
    val context = LocalContext.current
    var showDeleteDialog by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(photo?.id) {
        scale = 1f
        panOffset = Offset.Zero
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = photo?.fileName ?: "Photo Details",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("photo_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    if (photo != null) {
                        IconButton(
                            onClick = {
                                val caption = listOfNotNull(
                                    photo.fullAddress,
                                    if (photo.hasCoordinates) {
                                        TelemetryFormatter.formatCoordinates(
                                            photo.latitude,
                                            photo.longitude,
                                            preferences.coordinateFormat
                                        )
                                    } else null
                                ).joinToString("\n")
                                val shareIntent = MediaStorePhotoSaver.buildShareIntent(
                                    uriString = photo.mediaStoreUri,
                                    caption = caption
                                )
                                runCatching { context.startActivity(shareIntent) }
                            },
                            modifier = Modifier.testTag("photo_detail_share_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = stringResource(R.string.cd_share),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { showDeleteDialog = true },
                            modifier = Modifier.testTag("photo_detail_delete_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.cd_delete),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        if (photo == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Photo not found.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Zoomable Photo Viewer framed in a modern 20dp rounded container
            val viewerShape = RoundedCornerShape(20.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(400.dp)
                    .clip(viewerShape)
                    .background(Color.Black)
                    .border(1.dp, MaterialTheme.colorScheme.outline, viewerShape)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            panOffset = if (nextScale > 1f) {
                                Offset(
                                    x = (panOffset.x + pan.x).coerceIn(-400f, 400f),
                                    y = (panOffset.y + pan.y).coerceIn(-400f, 400f)
                                )
                            } else {
                                Offset.Zero
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = Uri.parse(photo.mediaStoreUri),
                    contentDescription = photo.fullAddress ?: "Stamped GPS photograph",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = panOffset.x,
                            translationY = panOffset.y
                        )
                )

                Surface(
                    color = HudScrimDark,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    Text(
                        text = if (scale > 1.05f) {
                            String.format(Locale.US, "%.1fx", scale)
                        } else {
                            "Pinch to zoom"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Primary Action Pill Buttons Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val caption = photo.fullAddress ?: TelemetryFormatter.formatCoordinates(
                            photo.latitude,
                            photo.longitude,
                            preferences.coordinateFormat
                        )
                        val intent = MediaStorePhotoSaver.buildShareIntent(photo.mediaStoreUri, caption)
                        runCatching { context.startActivity(intent) }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("photo_detail_share_cta"),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_share),
                        fontWeight = FontWeight.SemiBold
                    )
                }
                OutlinedButton(
                    onClick = { onOpenOnMap(photo.id) },
                    enabled = photo.hasCoordinates,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("photo_detail_map_cta"),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(
                        1.dp,
                        if (photo.hasCoordinates) MaterialTheme.colorScheme.outline
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Icon(AppIcons.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_view_on_map),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Structured GPS Metadata Card
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = AppIcons.GpsFixed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = "Captured GPS Metadata",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (photo.isOfflineCapture) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = AppIcons.CloudOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = if (photo.needsAddressSync) "Offline (Sync Pending)" else "Offline Capture",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }

                    MetadataRow(
                        icon = Icons.Default.LocationOn,
                        label = "Address",
                        value = photo.fullAddress ?: if (photo.hasCoordinates) {
                            "Address unavailable at capture time"
                        } else {
                            "GPS location unavailable"
                        }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    MetadataRow(
                        icon = AppIcons.GpsFixed,
                        label = "Coordinates",
                        value = TelemetryFormatter.formatCoordinates(
                            photo.latitude,
                            photo.longitude,
                            preferences.coordinateFormat
                        ),
                        isMonospace = true
                    )

                    MetadataRow(
                        icon = AppIcons.AccessTime,
                        label = "Date & Time",
                        value = "${TelemetryFormatter.formatDate(photo.capturedAtMillis, preferences.dateFormat, preferences.useAutoTimezone)} • ${TelemetryFormatter.formatTime(photo.capturedAtMillis, preferences.use24HourTime, preferences.useAutoTimezone)}",
                        isMonospace = true
                    )

                    // 2x2 Minimal Telemetry Metric Grid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TelemetryMetricTile(
                            icon = AppIcons.GpsFixed,
                            label = "GPS Accuracy",
                            value = TelemetryFormatter.formatAccuracy(photo.accuracyMeters, preferences.unitSystem),
                            isMonospace = true,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricTile(
                            icon = AppIcons.Terrain,
                            label = "Altitude",
                            value = TelemetryFormatter.formatAltitude(photo.altitudeMeters, preferences.unitSystem),
                            isMonospace = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TelemetryMetricTile(
                            icon = AppIcons.Explore,
                            label = "Compass",
                            value = TelemetryFormatter.formatCompass(photo.compassDegrees),
                            isMonospace = true,
                            modifier = Modifier.weight(1f)
                        )
                        val weatherText = if (photo.temperatureCelsius != null && !photo.weatherCondition.isNullOrBlank()) {
                            "${TelemetryFormatter.formatTemperature(photo.temperatureCelsius, preferences.unitSystem)} ${photo.weatherCondition}"
                        } else {
                            "Unavailable"
                        }
                        TelemetryMetricTile(
                            icon = AppIcons.WbSunny,
                            label = "Weather",
                            value = weatherText,
                            isMonospace = false,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (!photo.projectName.isNullOrBlank() || !photo.siteName.isNullOrBlank()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        val projectSummary = listOfNotNull(
                            photo.projectName?.takeIf { it.isNotBlank() },
                            photo.siteName?.takeIf { it.isNotBlank() }
                        ).joinToString(" — ")
                        MetadataRow(
                            icon = AppIcons.WorkOutline,
                            label = "Project / Site",
                            value = projectSummary
                        )
                    }

                    if (!photo.customNotes.isNullOrBlank()) {
                        MetadataRow(
                            icon = AppIcons.Notes,
                            label = "Notes",
                            value = photo.customNotes
                        )
                    }
                }
            }

            // Mini Map Preview inside Photo Details
            if (photo.hasCoordinates) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Map,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = "Location Preview",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(
                                onClick = { onOpenOnMap(photo.id) },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Full Map",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        var previewMapType by remember(photo.id, preferences.stampMapType) {
                            mutableStateOf(preferences.stampMapType)
                        }
                        var previewBitmap by remember(photo.id) { mutableStateOf<Bitmap?>(null) }
                        var isLoadingPreview by remember(photo.id) { mutableStateOf(true) }

                        LaunchedEffect(photo.id, photo.latitude, photo.longitude, previewMapType, isOnline) {
                            isLoadingPreview = true
                            val lat = photo.latitude
                            val lng = photo.longitude
                            val loaded = if (lat != null && lng != null) {
                                mapSnapshotProvider.getMapSnapshot(
                                    latitude = lat,
                                    longitude = lng,
                                    isOnline = isOnline,
                                    mapTypeParam = previewMapType.staticMapParam,
                                    outputWidthPx = 640,
                                    outputHeightPx = 320,
                                    zoom = 16
                                )
                            } else {
                                null
                            }
                            if (loaded != null) {
                                previewBitmap = loaded
                            }
                            isLoadingPreview = false
                        }

                        val imageBitmap = remember(previewBitmap) {
                            previewBitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(188.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(16.dp)
                                )
                                .clickable { onOpenOnMap(photo.id) }
                                .testTag("photo_detail_map_preview")
                        ) {
                            if (imageBitmap != null) {
                                Image(
                                    bitmap = imageBitmap,
                                    contentDescription = "Captured location map preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else if (isLoadingPreview) {
                                Column(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Text(
                                        text = "Loading location imagery…",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.LocationOn,
                                        contentDescription = null,
                                        tint = Color(0xFFEA4335),
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = if (!isOnline) {
                                            "Offline — map preview unavailable"
                                        } else {
                                            "Unable to load map preview right now"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            // Top-right compact Hybrid / Satellite pill switcher
                            val nextStyle = when (previewMapType) {
                                StampMapType.HYBRID -> StampMapType.SATELLITE
                                StampMapType.SATELLITE -> StampMapType.HYBRID
                            }
                            Surface(
                                onClick = { previewMapType = nextStyle },
                                color = HudScrimDark,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .testTag("photo_detail_map_style_toggle")
                            ) {
                                Text(
                                    text = previewMapType.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }

                            // Bottom-left frosted coordinates pill
                            Surface(
                                color = HudScrimDark,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = TelemetryFormatter.formatCoordinates(
                                        photo.latitude,
                                        photo.longitude,
                                        preferences.coordinateFormat
                                    ),
                                    style = TelemetryMonoStyle,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        if (showDeleteDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                shape = RoundedCornerShape(24.dp),
                title = {
                    Text(
                        text = stringResource(R.string.delete_confirm_title),
                        fontWeight = FontWeight.Bold
                    )
                },
                text = { Text(stringResource(R.string.delete_confirm_message)) },
                confirmButton = {
                    Button(
                        onClick = {
                            showDeleteDialog = false
                            onDeleteConfirmed(photo)
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("confirm_delete_button")
                    ) {
                        Text(stringResource(R.string.action_delete))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showDeleteDialog = false },
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        }
    }
}

@Composable
private fun MetadataRow(
    icon: ImageVector,
    label: String,
    value: String,
    isMonospace: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = if (isMonospace) TelemetryMonoStyle else MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun TelemetryMetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    isMonospace: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = if (isMonospace) TelemetryMonoStyle else MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
