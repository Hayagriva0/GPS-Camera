package com.example.ui.map

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.PhotoEntity
import com.example.data.location.LiveTelemetryState
import com.example.data.maps.StaticMapSnapshotProvider
import com.example.data.maps.WebMercatorTileMath
import com.example.data.preferences.StampMapType
import com.example.ui.icons.AppIcons
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val LiveGpsBlue = Color(0xFF2563EB)
private val PinEmerald = Color(0xFF10B981)
private val PinSelectedAmber = Color(0xFFFACC15)

/**
 * Zero-API-key interactive slippy-tile Photo Map rendering real Hybrid/Satellite/Street/Terrain
 * map tiles with tappable photo pin markers, live GPS blue dot, drag-pan, and pinch-zoom.
 */
@Composable
fun PhotoTileMapCanvas(
    photos: List<PhotoEntity>,
    selectedPhotoId: Long?,
    focusPhotoId: Long?,
    telemetry: LiveTelemetryState,
    initialMapStyle: StampMapType,
    mapSnapshotProvider: StaticMapSnapshotProvider,
    onSelectPhoto: (Long?) -> Unit,
    onOpenCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val tileDisplaySizePx = with(density) { 160.dp.toPx() }.coerceIn(280f, 540f)

    val validPhotos = remember(photos) {
        photos.filter { it.latitude != null && it.longitude != null }
    }
    val initialPhoto = remember(focusPhotoId, selectedPhotoId, validPhotos) {
        validPhotos.firstOrNull { it.id == focusPhotoId }
            ?: validPhotos.firstOrNull { it.id == selectedPhotoId }
            ?: validPhotos.firstOrNull()
    }

    var mapStyle by remember(initialMapStyle) { mutableStateOf(initialMapStyle) }
    var centerLat by remember {
        mutableDoubleStateOf(
            initialPhoto?.latitude
                ?: telemetry.latitude
                ?: 22.5726
        )
    }
    var centerLng by remember {
        mutableDoubleStateOf(
            initialPhoto?.longitude
                ?: telemetry.longitude
                ?: 88.3639
        )
    }
    var zoom by remember {
        mutableIntStateOf(
            when {
                focusPhotoId != null && initialPhoto != null -> 16
                initialPhoto != null || telemetry.hasCoordinates -> 14
                else -> 3
            }
        )
    }

    // Snap map center when launched with "View on Map" for a specific photo
    LaunchedEffect(focusPhotoId, validPhotos) {
        if (focusPhotoId != null) {
            val target = validPhotos.firstOrNull { it.id == focusPhotoId }
            if (target != null) {
                centerLat = target.latitude!!
                centerLng = target.longitude!!
                zoom = 16
            }
        }
    }

    // Recenter cleanly when the user taps a pin marker or chooses one from the list
    LaunchedEffect(selectedPhotoId) {
        if (selectedPhotoId != null) {
            val target = validPhotos.firstOrNull { it.id == selectedPhotoId }
            if (target != null) {
                centerLat = target.latitude!!
                centerLng = target.longitude!!
                if (zoom < 14) zoom = 15
            }
        }
    }

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val loadedTiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    val inFlightKeys = remember { mutableSetOf<String>() }

    val latestLat by rememberUpdatedState(centerLat)
    val latestLng by rememberUpdatedState(centerLng)
    val latestZoom by rememberUpdatedState(zoom)
    var pinchAccumulator by remember { mutableFloatStateOf(1f) }

    val centerFrac = remember(centerLat, centerLng, zoom) {
        WebMercatorTileMath.latLngToFractionalTile(centerLat, centerLng, zoom)
    }

    val visibleTiles = remember(centerFrac, zoom, viewportSize, tileDisplaySizePx) {
        if (viewportSize.width == 0 || viewportSize.height == 0) {
            emptyList()
        } else {
            val maxTileIndex = (1 shl zoom.coerceIn(2, 18)) - 1
            val halfCols = ceil((viewportSize.width / 2f) / tileDisplaySizePx).toInt() + 1
            val halfRows = ceil((viewportSize.height / 2f) / tileDisplaySizePx).toInt() + 1
            val centerTileX = floor(centerFrac.x).toInt()
            val centerTileY = floor(centerFrac.y).toInt()
            buildList {
                for (ty in (centerTileY - halfRows)..(centerTileY + halfRows)) {
                    if (ty !in 0..maxTileIndex) continue
                    for (tx in (centerTileX - halfCols)..(centerTileX + halfCols)) {
                        add(tx to ty)
                    }
                }
            }
        }
    }

    LaunchedEffect(visibleTiles, zoom, mapStyle, telemetry.isOnline) {
        val styleParam = mapStyle.staticMapParam
        visibleTiles.forEach { (tx, ty) ->
            val wrappedX = WebMercatorTileMath.wrapTileX(tx, zoom)
            val key = "${styleParam}_${zoom}_${wrappedX}_$ty"
            if (!loadedTiles.containsKey(key) && inFlightKeys.add(key)) {
                scope.launch {
                    try {
                        val bmp: Bitmap? = mapSnapshotProvider.fetchInteractiveMapTile(
                            style = styleParam,
                            zoom = zoom,
                            x = wrappedX,
                            y = ty,
                            isOnline = telemetry.isOnline
                        )
                        if (bmp != null && !bmp.isRecycled) {
                            if (loadedTiles.size > 96) {
                                val keysToDrop = loadedTiles.keys.take(loadedTiles.size - 64)
                                keysToDrop.forEach { loadedTiles.remove(it) }
                            }
                            loadedTiles[key] = bmp.asImageBitmap()
                        }
                    } finally {
                        inFlightKeys.remove(key)
                    }
                }
            }
        }
    }

    val backdropColor = Color(0xFF1A2530)

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(backdropColor)
            .onSizeChanged { viewportSize = it }
            .testTag("photo_tile_map_canvas")
    ) {
        // 1. Live Stitched Slippy Tile Map Canvas + Live GPS Blue Dot
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(Unit) {
                    detectTapGestures {
                        onSelectPhoto(null)
                    }
                }
                .pointerInput(tileDisplaySizePx) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        var nextZoom = latestZoom
                        pinchAccumulator *= gestureZoom
                        if (pinchAccumulator >= 1.38f && nextZoom < 18) {
                            nextZoom += 1
                            pinchAccumulator = 1f
                        } else if (pinchAccumulator <= 0.72f && nextZoom > 2) {
                            nextZoom -= 1
                            pinchAccumulator = 1f
                        }

                        val (newLat, newLng) = if (pan != Offset.Zero) {
                            WebMercatorTileMath.shiftLatLngByDrag(
                                latitude = latestLat,
                                longitude = latestLng,
                                zoom = nextZoom,
                                dragDxPx = pan.x,
                                dragDyPx = pan.y,
                                displayedTileSizePx = tileDisplaySizePx.toDouble()
                            )
                        } else {
                            latestLat to latestLng
                        }
                        centerLat = newLat
                        centerLng = newLng
                        zoom = nextZoom
                    }
                }
        ) {
            val viewCenterX = size.width / 2f
            val viewCenterY = size.height / 2f
            val centerWorldPxX = (centerFrac.x * tileDisplaySizePx).toFloat()
            val centerWorldPxY = (centerFrac.y * tileDisplaySizePx).toFloat()
            val styleParam = mapStyle.staticMapParam
            val tileSizeInt = ceil(tileDisplaySizePx).toInt() + 1

            visibleTiles.forEach { (tx, ty) ->
                val wrappedX = WebMercatorTileMath.wrapTileX(tx, zoom)
                val key = "${styleParam}_${zoom}_${wrappedX}_$ty"
                val img = loadedTiles[key]
                val drawLeft = (viewCenterX + (tx * tileDisplaySizePx - centerWorldPxX)).roundToInt()
                val drawTop = (viewCenterY + (ty * tileDisplaySizePx - centerWorldPxY)).roundToInt()
                if (img != null) {
                    drawImage(
                        image = img,
                        dstOffset = IntOffset(drawLeft, drawTop),
                        dstSize = IntSize(tileSizeInt, tileSizeInt)
                    )
                } else {
                    drawRect(
                        color = Color.White.copy(alpha = 0.05f),
                        topLeft = Offset(drawLeft.toFloat(), drawTop.toFloat()),
                        size = androidx.compose.ui.geometry.Size(tileDisplaySizePx, tileDisplaySizePx),
                        style = Stroke(width = 1f)
                    )
                }
            }

            // Live device GPS dot
            if (telemetry.hasCoordinates) {
                val gpsFrac = WebMercatorTileMath.latLngToFractionalTile(
                    telemetry.latitude!!,
                    telemetry.longitude!!,
                    zoom
                )
                val gpsX = viewCenterX + (gpsFrac.x * tileDisplaySizePx - centerWorldPxX).toFloat()
                val gpsY = viewCenterY + (gpsFrac.y * tileDisplaySizePx - centerWorldPxY).toFloat()
                if (gpsX in -60f..(size.width + 60f) && gpsY in -60f..(size.height + 60f)) {
                    val gpsCenter = Offset(gpsX, gpsY)
                    drawCircle(
                        color = LiveGpsBlue.copy(alpha = 0.22f),
                        radius = 18.dp.toPx(),
                        center = gpsCenter
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 8.dp.toPx(),
                        center = gpsCenter
                    )
                    drawCircle(
                        color = LiveGpsBlue,
                        radius = 5.5.dp.toPx(),
                        center = gpsCenter
                    )
                }
            }
        }

        // 2. Interactive Photo Pin Markers projected cleanly onto the viewport
        if (viewportSize.width > 0 && viewportSize.height > 0) {
            val viewCenterX = viewportSize.width / 2f
            val viewCenterY = viewportSize.height / 2f
            val centerWorldPxX = (centerFrac.x * tileDisplaySizePx).toFloat()
            val centerWorldPxY = (centerFrac.y * tileDisplaySizePx).toFloat()
            val marginPx = with(density) { 48.dp.toPx() }
            val hitSizePx = with(density) { 48.dp.toPx() }
            val anchorYOffsetPx = with(density) { 44.dp.toPx() }

            // Draw unselected pins first, then selected pin on top
            val orderedPhotos = remember(validPhotos, selectedPhotoId) {
                validPhotos.sortedBy { if (it.id == selectedPhotoId) 1 else 0 }
            }

            orderedPhotos.forEach { photo ->
                val pFrac = WebMercatorTileMath.latLngToFractionalTile(
                    photo.latitude!!,
                    photo.longitude!!,
                    zoom
                )
                val pinX = viewCenterX + (pFrac.x * tileDisplaySizePx - centerWorldPxX).toFloat()
                val pinY = viewCenterY + (pFrac.y * tileDisplaySizePx - centerWorldPxY).toFloat()

                if (pinX in -marginPx..(viewportSize.width + marginPx) &&
                    pinY in -marginPx..(viewportSize.height + marginPx)
                ) {
                    val isSelected = photo.id == selectedPhotoId
                    PhotoPinMarker(
                        photo = photo,
                        isSelected = isSelected,
                        onClick = { onSelectPhoto(photo.id) },
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = (pinX - hitSizePx / 2f).roundToInt(),
                                    y = (pinY - anchorYOffsetPx).roundToInt()
                                )
                            }
                            .zIndex(if (isSelected) 2f else 1f)
                    )
                }
            }
        }

        // 3. Top-Left Status Pill (Style & Zoom + Offline Indicator)
        Surface(
            color = Color(0xCC0F172A),
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
        ) {
            Text(
                text = if (telemetry.isOnline) {
                    "${mapStyle.label} • z$zoom"
                } else {
                    "${mapStyle.label} • Offline cache"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        // 4. Top-Right Floating Controls (stays unobstructed even when bottom sheet is open!)
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MapControlCircleButton(
                icon = AppIcons.Layers,
                contentDescription = stringResource(R.string.cd_switch_map_layer),
                onClick = {
                    mapStyle = when (mapStyle) {
                        StampMapType.HYBRID -> StampMapType.SATELLITE
                        StampMapType.SATELLITE -> StampMapType.HYBRID
                    }
                }
            )
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shape = RoundedCornerShape(24.dp),
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(width = 44.dp, height = 40.dp)
                            .clickable { if (zoom < 18) zoom += 1 },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.width(24.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(width = 44.dp, height = 40.dp)
                            .clickable { if (zoom > 2) zoom -= 1 },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "−",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            if (telemetry.hasCoordinates) {
                MapControlCircleButton(
                    icon = AppIcons.MyLocation,
                    contentDescription = stringResource(R.string.cd_center_my_location),
                    onClick = {
                        centerLat = telemetry.latitude!!
                        centerLng = telemetry.longitude!!
                        if (zoom < 15) zoom = 16
                    }
                )
            }
        }

        // 5. Empty State Prompt when no geotagged photos exist yet
        if (validPhotos.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Capture photos with GPS enabled to pin them on this map.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = onOpenCamera,
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Camera",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoPinMarker(
    photo: PhotoEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy((-3).dp)
        ) {
            val badgeSize = if (isSelected) 42.dp else 32.dp
            val borderColor = if (isSelected) PinSelectedAmber else Color.White
            val borderWidth = if (isSelected) 2.5.dp else 2.dp
            Box(
                modifier = Modifier
                    .size(badgeSize)
                    .shadow(if (isSelected) 8.dp else 4.dp, CircleShape)
                    .clip(CircleShape)
                    .background(PinEmerald)
                    .border(borderWidth, borderColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = Uri.parse(photo.mediaStoreUri),
                    contentDescription = photo.fullAddress ?: "Pinned photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Crisp pin anchor dot at bottom center
            Box(
                modifier = Modifier
                    .size(if (isSelected) 10.dp else 8.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) PinSelectedAmber else PinEmerald)
                    .border(1.5.dp, Color.White, CircleShape)
            )
            Spacer(modifier = Modifier.size(1.dp))
        }
    }
}

@Composable
private fun MapControlCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shape = CircleShape,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}
