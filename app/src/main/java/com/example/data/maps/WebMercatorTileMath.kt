package com.example.data.maps

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Pure Web Mercator (EPSG:3857 / Slippy Map) math utilities for exact sub-pixel
 * tile stitching and center-cropping around a target GPS coordinate.
 */
object WebMercatorTileMath {

    const val TILE_SIZE_PX: Int = 256
    private const val MAX_LATITUDE: Double = 85.05112878

    data class FractionalTile(
        val x: Double,
        val y: Double
    )

    data class TileGridPlan(
        val zoom: Int,
        val minTileX: Int,
        val maxTileX: Int,
        val minTileY: Int,
        val maxTileY: Int,
        val cropLeftPx: Int,
        val cropTopPx: Int,
        val cropWidthPx: Int,
        val cropHeightPx: Int,
        val stitchedWidthPx: Int,
        val stitchedHeightPx: Int
    ) {
        val tileCountX: Int get() = (maxTileX - minTileX) + 1
        val tileCountY: Int get() = (maxTileY - minTileY) + 1
    }

    /**
     * Converts WGS84 (latitude, longitude) to continuous Web Mercator tile coordinates
     * at the given [zoom] level.
     */
    fun latLngToFractionalTile(
        latitude: Double,
        longitude: Double,
        zoom: Int
    ): FractionalTile {
        val clampedZoom = zoom.coerceIn(0, 20)
        val n = (1 shl clampedZoom).toDouble()
        val clampedLat = latitude.coerceIn(-MAX_LATITUDE, MAX_LATITUDE)
        val normalizedLng = ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0

        val x = ((normalizedLng + 180.0) / 360.0) * n
        val latRad = Math.toRadians(clampedLat)
        val mercatorN = ln(tan(latRad) + 1.0 / cos(latRad))
        val y = ((1.0 - mercatorN / PI) / 2.0) * n
        return FractionalTile(x = x, y = y)
    }

    /**
     * Wraps a horizontal tile index safely into [0, 2^zoom - 1] across the antimeridian.
     */
    fun wrapTileX(tileX: Int, zoom: Int): Int {
        val n = 1 shl zoom.coerceIn(0, 20)
        return ((tileX % n) + n) % n
    }

    /**
     * Computes the minimal tile bounding box and exact pixel crop rectangle so that
     * (latitude, longitude) lands on the exact center of a [logicalCropWidth] x [logicalCropHeight]
     * cutout from the stitched 256px-per-tile canvas.
     */
    fun buildTileGridPlan(
        latitude: Double,
        longitude: Double,
        zoom: Int,
        logicalCropWidth: Int,
        logicalCropHeight: Int
    ): TileGridPlan {
        val clampedZoom = zoom.coerceIn(1, 19)
        val maxTileIndex = (1 shl clampedZoom) - 1
        val frac = latLngToFractionalTile(latitude, longitude, clampedZoom)

        val centerWorldPxX = frac.x * TILE_SIZE_PX
        val centerWorldPxY = frac.y * TILE_SIZE_PX

        val halfW = logicalCropWidth / 2.0
        val halfH = logicalCropHeight / 2.0

        val worldLeftPx = floor(centerWorldPxX - halfW).toInt()
        val worldTopPx = floor(centerWorldPxY - halfH).toInt()
        val worldRightPx = worldLeftPx + logicalCropWidth - 1
        val worldBottomPx = worldTopPx + logicalCropHeight - 1

        val minTileX = Math.floorDiv(worldLeftPx, TILE_SIZE_PX)
        val maxTileX = Math.floorDiv(worldRightPx, TILE_SIZE_PX)
        val minTileY = Math.floorDiv(worldTopPx, TILE_SIZE_PX).coerceIn(0, maxTileIndex)
        val maxTileY = Math.floorDiv(worldBottomPx, TILE_SIZE_PX).coerceIn(0, maxTileIndex)

        val stitchedWidth = ((maxTileX - minTileX) + 1) * TILE_SIZE_PX
        val stitchedHeight = ((maxTileY - minTileY) + 1) * TILE_SIZE_PX

        val rawCropLeft = worldLeftPx - (minTileX * TILE_SIZE_PX)
        val rawCropTop = worldTopPx - (minTileY * TILE_SIZE_PX)

        val safeCropW = min(logicalCropWidth, stitchedWidth)
        val safeCropH = min(logicalCropHeight, stitchedHeight)
        val safeCropLeft = rawCropLeft.coerceIn(0, max(0, stitchedWidth - safeCropW))
        val safeCropTop = rawCropTop.coerceIn(0, max(0, stitchedHeight - safeCropH))

        return TileGridPlan(
            zoom = clampedZoom,
            minTileX = minTileX,
            maxTileX = maxTileX,
            minTileY = minTileY,
            maxTileY = maxTileY,
            cropLeftPx = safeCropLeft,
            cropTopPx = safeCropTop,
            cropWidthPx = safeCropW,
            cropHeightPx = safeCropH,
            stitchedWidthPx = stitchedWidth,
            stitchedHeightPx = stitchedHeight
        )
    }

    /**
     * Converts fractional world-pixel coordinates at [zoom] back to WGS84 (latitude, longitude).
     */
    fun worldPxToLatLng(
        worldX: Double,
        worldY: Double,
        zoom: Int,
        tileSizePx: Double = TILE_SIZE_PX.toDouble()
    ): Pair<Double, Double> {
        val clampedZoom = zoom.coerceIn(0, 20)
        val n = (1 shl clampedZoom).toDouble()
        val worldSize = n * tileSizePx
        val wrappedX = ((worldX % worldSize) + worldSize) % worldSize
        val clampedY = worldY.coerceIn(0.0, worldSize)

        val lng = (wrappedX / worldSize) * 360.0 - 180.0
        val latRad = kotlin.math.atan(kotlin.math.sinh(PI * (1.0 - 2.0 * clampedY / worldSize)))
        val lat = Math.toDegrees(latRad).coerceIn(-MAX_LATITUDE, MAX_LATITUDE)
        return lat to lng
    }

    /**
     * Shifts ([latitude], [longitude]) by a screen drag delta ([dragDxPx], [dragDyPx]) at [zoom]
     * using an effective displayed tile size of [displayedTileSizePx] pixels.
     * Dragging right/down moves the map surface right/down, shifting the center west/north.
     */
    fun shiftLatLngByDrag(
        latitude: Double,
        longitude: Double,
        zoom: Int,
        dragDxPx: Float,
        dragDyPx: Float,
        displayedTileSizePx: Double = TILE_SIZE_PX.toDouble()
    ): Pair<Double, Double> {
        val frac = latLngToFractionalTile(latitude, longitude, zoom)
        val newWorldX = frac.x * displayedTileSizePx - dragDxPx
        val newWorldY = frac.y * displayedTileSizePx - dragDyPx
        return worldPxToLatLng(newWorldX, newWorldY, zoom, displayedTileSizePx)
    }

    /**
     * Approximate ground resolution (meters per tile pixel at 256px base tile) at [latitude] and [zoom].
     */
    fun metersPerTilePixel(latitude: Double, zoom: Int): Double {
        val latRad = Math.toRadians(latitude.coerceIn(-MAX_LATITUDE, MAX_LATITUDE))
        val earthCircumferenceM = 40_075_016.686
        val totalPixels = TILE_SIZE_PX.toDouble() * (1 shl zoom.coerceIn(0, 20)).toDouble()
        return (earthCircumferenceM * cos(latRad)) / totalPixels
    }
}
