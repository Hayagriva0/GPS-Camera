package com.example.ui.address

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.maps.AreaSearchResult
import com.example.data.maps.StaticMapSnapshotProvider
import com.example.data.maps.WebMercatorTileMath
import com.example.data.preferences.StampMapType
import com.example.ui.icons.AppIcons
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val CrosshairAmber = Color(0xFFFACC15)

@Composable
fun InteractiveTilePickerMap(
    latitude: Double,
    longitude: Double,
    zoom: Int,
    radiusMeters: Int,
    mapStyle: StampMapType,
    isOnline: Boolean,
    searchQuery: String,
    searchResults: List<AreaSearchResult>,
    isSearching: Boolean,
    mapSnapshotProvider: StaticMapSnapshotProvider,
    onMapCenterMoved: (latitude: Double, longitude: Double, zoom: Int) -> Unit,
    onCycleMapStyle: () -> Unit,
    onRecenterMyLocation: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSearchSubmitted: () -> Unit,
    onSelectSearchResult: (AreaSearchResult) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val tileDisplaySizePx = with(density) { 150.dp.toPx() }.coerceIn(260f, 520f)

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val loadedTiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    val inFlightKeys = remember { mutableSetOf<String>() }

    // Keep latest coordinates & callbacks visible inside pointerInput
    val latestLat by rememberUpdatedState(latitude)
    val latestLng by rememberUpdatedState(longitude)
    val latestZoom by rememberUpdatedState(zoom)
    val latestOnMove by rememberUpdatedState(onMapCenterMoved)
    var pinchAccumulator by remember { mutableFloatStateOf(1f) }

    val frac = remember(latitude, longitude, zoom) {
        WebMercatorTileMath.latLngToFractionalTile(latitude, longitude, zoom)
    }

    val visibleTiles = remember(frac, zoom, viewportSize, tileDisplaySizePx) {
        if (viewportSize.width == 0 || viewportSize.height == 0) {
            emptyList()
        } else {
            val maxTileIndex = (1 shl zoom.coerceIn(2, 18)) - 1
            val halfCols = ceil((viewportSize.width / 2f) / tileDisplaySizePx).toInt() + 1
            val halfRows = ceil((viewportSize.height / 2f) / tileDisplaySizePx).toInt() + 1
            val centerTileX = floor(frac.x).toInt()
            val centerTileY = floor(frac.y).toInt()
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

    // Load visible tiles asynchronously with zero API keys
    LaunchedEffect(visibleTiles, zoom, mapStyle, isOnline) {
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
                            isOnline = isOnline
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
            .fillMaxWidth()
            .clipToBounds()
            .background(backdropColor)
            .onSizeChanged { viewportSize = it }
            .testTag("edit_address_map_viewport")
    ) {
        // 1. Live Stitched Slippy Tile Map Canvas with Drag-Pan & Pinch-Zoom
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(tileDisplaySizePx) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        var nextZoom = latestZoom
                        pinchAccumulator *= gestureZoom
                        if (pinchAccumulator >= 1.38f && nextZoom < 18) {
                            nextZoom += 1
                            pinchAccumulator = 1f
                        } else if (pinchAccumulator <= 0.72f && nextZoom > 3) {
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
                        latestOnMove(newLat, newLng, nextZoom)
                    }
                }
        ) {
            val viewCenterX = size.width / 2f
            val viewCenterY = size.height / 2f
            val centerWorldPxX = (frac.x * tileDisplaySizePx).toFloat()
            val centerWorldPxY = (frac.y * tileDisplaySizePx).toFloat()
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

            // Geofence Radius Preview Circle around center target
            val baseMetersPerPx = WebMercatorTileMath.metersPerTilePixel(latitude, zoom)
            val displayedMetersPerPx = baseMetersPerPx * (WebMercatorTileMath.TILE_SIZE_PX / tileDisplaySizePx)
            val radiusPx = (radiusMeters / displayedMetersPerPx).toFloat()
            if (radiusPx in 12f..(size.minDimension * 0.9f)) {
                drawCircle(
                    color = CrosshairAmber.copy(alpha = 0.14f),
                    radius = radiusPx,
                    center = Offset(viewCenterX, viewCenterY)
                )
                drawCircle(
                    color = CrosshairAmber.copy(alpha = 0.72f),
                    radius = radiusPx,
                    center = Offset(viewCenterX, viewCenterY),
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            // Crisp Center Target Crosshair (gold/amber reticle matching reference)
            val outerR = 11.dp.toPx()
            val tickGap = 4.dp.toPx()
            val tickLen = 6.dp.toPx()
            val center = Offset(viewCenterX, viewCenterY)
            drawCircle(
                color = Color.Black.copy(alpha = 0.45f),
                radius = outerR + 1.5.dp.toPx(),
                center = center,
                style = Stroke(width = 3.dp.toPx())
            )
            drawCircle(
                color = CrosshairAmber,
                radius = outerR,
                center = center,
                style = Stroke(width = 2.2.dp.toPx())
            )
            drawCircle(
                color = CrosshairAmber,
                radius = 3.2.dp.toPx(),
                center = center
            )
            listOf(
                Offset(center.x - outerR - tickLen, center.y) to Offset(center.x - tickGap, center.y),
                Offset(center.x + tickGap, center.y) to Offset(center.x + outerR + tickLen, center.y),
                Offset(center.x, center.y - outerR - tickLen) to Offset(center.x, center.y - tickGap),
                Offset(center.x, center.y + tickGap) to Offset(center.x, center.y + outerR + tickLen)
            ).forEach { (start, end) ->
                drawLine(
                    color = CrosshairAmber,
                    start = start,
                    end = end,
                    strokeWidth = 2.dp.toPx()
                )
            }
        }

        // 2. Floating "Search for area" Pill & Live Suggestions
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = stringResource(R.string.cd_search_area),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_area_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChanged,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearchSubmitted() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_address_search_input")
                        )
                    }
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChanged("") },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onSearchSubmitted,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Search,
                                contentDescription = stringResource(R.string.cd_search_area),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            if (searchResults.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 176.dp)
                        .testTag("edit_address_search_results")
                ) {
                    LazyColumn {
                        items(searchResults) { item ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectSearchResult(item) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = item.displayTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (item.subtitle.isNotBlank()) {
                                    Text(
                                        text = item.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        // 3. Bottom-Left Map Style Pill Indicator
        Surface(
            color = Color(0xB30F172A),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        ) {
            Text(
                text = "${mapStyle.label} • z$zoom",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }

        // 4. Right-Side Map Controls: Layer Toggle, Zoom +/-, & My Location
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MapFloatingCircleButton(
                icon = AppIcons.Layers,
                contentDescription = stringResource(R.string.cd_switch_map_layer),
                testTag = "edit_address_layer_button",
                onClick = onCycleMapStyle
            )
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shape = RoundedCornerShape(22.dp),
                shadowElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(width = 40.dp, height = 34.dp)
                            .clickable {
                                if (zoom < 18) onMapCenterMoved(latitude, longitude, zoom + 1)
                            },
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
                        modifier = Modifier.size(width = 24.dp, height = 1.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 40.dp, height = 34.dp)
                            .clickable {
                                if (zoom > 3) onMapCenterMoved(latitude, longitude, zoom - 1)
                            },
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
            MapFloatingCircleButton(
                icon = AppIcons.MyLocation,
                contentDescription = stringResource(R.string.cd_center_my_location),
                testTag = "edit_address_my_location_button",
                onClick = onRecenterMyLocation
            )
        }
    }
}

@Composable
private fun MapFloatingCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shape = CircleShape,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag)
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
