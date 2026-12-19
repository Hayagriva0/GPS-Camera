package com.example.ui.map

import android.net.Uri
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import com.example.ui.icons.AppIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.PhotoEntity
import com.example.data.location.LiveTelemetryState
import com.example.data.maps.StaticMapSnapshotProvider
import com.example.data.preferences.UserPreferences
import com.example.ui.theme.TelemetryMonoStyle
import com.example.util.TelemetryFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InteractiveMapScreen(
    geotaggedPhotos: List<PhotoEntity>,
    selectedPhotoId: Long?,
    initialFocusPhotoId: Long?,
    telemetry: LiveTelemetryState,
    preferences: UserPreferences,
    onSelectPhoto: (Long?) -> Unit,
    onOpenPhoto: (Long) -> Unit,
    onOpenCamera: () -> Unit,
    onBack: () -> Unit,
    mapSnapshotProvider: StaticMapSnapshotProvider? = null
) {
    val context = LocalContext.current
    val resolvedMapProvider = remember(mapSnapshotProvider, context) {
        mapSnapshotProvider ?: StaticMapSnapshotProvider(context.applicationContext)
    }
    var showPinsList by remember { mutableStateOf(false) }

    LaunchedEffect(initialFocusPhotoId) {
        if (initialFocusPhotoId != null) {
            onSelectPhoto(initialFocusPhotoId)
            showPinsList = false
        }
    }

    val selectedPhoto = geotaggedPhotos.firstOrNull { it.id == selectedPhotoId }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Photo Map",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            )
                        ) {
                            Text(
                                text = "${geotaggedPhotos.size} pin${if (geotaggedPhotos.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("map_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    if (geotaggedPhotos.isNotEmpty()) {
                        IconButton(
                            onClick = { showPinsList = !showPinsList },
                            modifier = Modifier.testTag("map_toggle_list_button")
                        ) {
                            Icon(
                                imageVector = if (showPinsList) AppIcons.Map else AppIcons.FormatListBulleted,
                                contentDescription = stringResource(
                                    if (showPinsList) R.string.cd_show_map else R.string.cd_toggle_map_list
                                )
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("interactive_map_container")
        ) {
            if (showPinsList) {
                PhotoPinsListView(
                    photos = geotaggedPhotos,
                    selectedPhotoId = selectedPhotoId,
                    preferences = preferences,
                    onSelectPhoto = { id ->
                        onSelectPhoto(id)
                        showPinsList = false
                    },
                    onOpenCamera = onOpenCamera
                )
            } else {
                // Interactive zero-API-key slippy-tile Photo Map (works online and from cached tiles offline)
                PhotoTileMapCanvas(
                    photos = geotaggedPhotos,
                    selectedPhotoId = selectedPhotoId,
                    focusPhotoId = initialFocusPhotoId,
                    telemetry = telemetry,
                    initialMapStyle = preferences.stampMapType,
                    mapSnapshotProvider = resolvedMapProvider,
                    onSelectPhoto = onSelectPhoto,
                    onOpenCamera = onOpenCamera
                )
            }

            // Selected Marker Floating Bottom Sheet
            if (selectedPhoto != null && !showPinsList) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    shadowElevation = 10.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .navigationBarsPadding()
                        .testTag("map_selected_photo_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Subtle sheet drag handle
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .size(width = 36.dp, height = 4.dp)
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.outline)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val thumbShape = RoundedCornerShape(16.dp)
                            AsyncImage(
                                model = Uri.parse(selectedPhoto.mediaStoreUri),
                                contentDescription = selectedPhoto.fullAddress ?: "Selected map photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(74.dp)
                                    .clip(thumbShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, thumbShape)
                                    .clickable { onOpenPhoto(selectedPhoto.id) }
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = selectedPhoto.fullAddress ?: "Captured Coordinates",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = TelemetryFormatter.formatShortDateTime(
                                        selectedPhoto.capturedAtMillis,
                                        preferences.dateFormat,
                                        preferences.use24HourTime,
                                        preferences.useAutoTimezone
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = TelemetryFormatter.formatCoordinates(
                                        selectedPhoto.latitude,
                                        selectedPhoto.longitude,
                                        preferences.coordinateFormat
                                    ),
                                    style = TelemetryMonoStyle,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = { onSelectPhoto(null) }) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss selection",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { onOpenPhoto(selectedPhoto.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("map_open_selected_photo_button"),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "Open Full Photograph",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoPinsListView(
    photos: List<PhotoEntity>,
    selectedPhotoId: Long?,
    preferences: UserPreferences,
    onSelectPhoto: (Long?) -> Unit,
    onOpenCamera: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {

        if (photos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 400.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text(
                            text = "No geotagged photos captured yet.",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onOpenCamera,
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                        ) {
                            Icon(AppIcons.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Open Camera",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = if (selectedPhotoId != null) 280.dp else 16.dp)
            ) {
                items(photos, key = { it.id }) { photo ->
                    val isSelected = photo.id == selectedPhotoId
                    Surface(
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectPhoto(photo.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val thumbShape = RoundedCornerShape(12.dp)
                            AsyncImage(
                                model = Uri.parse(photo.mediaStoreUri),
                                contentDescription = photo.fullAddress ?: "Geotagged photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(thumbShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, thumbShape)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = photo.fullAddress ?: "Coordinates Only",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = TelemetryFormatter.formatCoordinates(
                                        photo.latitude,
                                        photo.longitude,
                                        preferences.coordinateFormat
                                    ),
                                    style = TelemetryMonoStyle,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = TelemetryFormatter.formatShortDateTime(
                                        photo.capturedAtMillis,
                                        preferences.dateFormat,
                                        preferences.use24HourTime,
                                        preferences.useAutoTimezone
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
