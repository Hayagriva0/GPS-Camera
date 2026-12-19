package com.example.data.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max

private const val TAG = "StaticMapSnapshot"
private const val TILE_USER_AGENT = "GPSCameraAndroid/1.0 (Android; MapPreview)"
private const val MAX_RAW_TILE_FILES = 220
private const val MAX_SNAPSHOT_FILES = 120

/**
 * Fetches, stitches, center-crops, and caches real high-resolution satellite and hybrid
 * map previews directly from free public Web Mercator tile servers with zero API key required.
 */
class StaticMapSnapshotProvider(private val context: Context) {

    private val client: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 12
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val memoryCache = object : LruCache<String, Bitmap>(72) {}

    private val snapshotCacheDir: File by lazy {
        File(context.cacheDir, "map_snapshots_v2").apply { mkdirs() }
    }

    private val rawTileCacheDir: File by lazy {
        File(context.cacheDir, "map_raw_tiles_v1").apply { mkdirs() }
    }

    /**
     * Returns a real map preview bitmap centered accurately on ([latitude], [longitude])
     * with a crisp Google-style red drop-pin marker at the exact center coordinate.
     *
     * Note: Returned bitmaps may be shared via the in-memory LRU cache; callers must NOT
     * call [Bitmap.recycle] on them.
     */
    suspend fun getMapSnapshot(
        latitude: Double,
        longitude: Double,
        isOnline: Boolean,
        mapTypeParam: String = "hybrid",
        outputWidthPx: Int = 420,
        outputHeightPx: Int = 420,
        zoom: Int = 17
    ): Bitmap? = withContext(Dispatchers.IO) {
        val style = normalizeStyle(mapTypeParam)
        val safeW = outputWidthPx.coerceIn(160, 960)
        val safeH = outputHeightPx.coerceIn(160, 960)
        val safeZoom = zoom.coerceIn(12, 18)

        val cacheKey = String.format(
            Locale.US,
            "v2_%s_z%d_%dx%d_%.4f_%.4f",
            style,
            safeZoom,
            safeW,
            safeH,
            latitude,
            longitude
        )

        memoryCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { cached ->
            return@withContext cached
        }

        val cachedFile = File(snapshotCacheDir, "$cacheKey.png")
        if (cachedFile.exists() && cachedFile.length() > 0L) {
            val decoded = BitmapFactory.decodeFile(cachedFile.absolutePath)
            if (decoded != null) {
                memoryCache.put(cacheKey, decoded)
                return@withContext decoded
            }
        }

        // Try requested zoom first; if high-zoom satellite tiles aren't available in a remote region,
        // gracefully fall back one zoom level down where global coverage is guaranteed.
        val bitmap = buildStitchedSnapshot(
            latitude = latitude,
            longitude = longitude,
            style = style,
            zoom = safeZoom,
            outputWidthPx = safeW,
            outputHeightPx = safeH,
            isOnline = isOnline
        ) ?: if (safeZoom > 16) {
            buildStitchedSnapshot(
                latitude = latitude,
                longitude = longitude,
                style = style,
                zoom = 16,
                outputWidthPx = safeW,
                outputHeightPx = safeH,
                isOnline = isOnline
            )
        } else {
            null
        }

        if (bitmap != null) {
            memoryCache.put(cacheKey, bitmap)
            runCatching {
                val tempFile = File(snapshotCacheDir, "$cacheKey.${Thread.currentThread().id}.tmp")
                FileOutputStream(tempFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 92, fos)
                }
                if (!tempFile.renameTo(cachedFile)) {
                    tempFile.delete()
                }
                trimDirectoryIfNeeded(snapshotCacheDir, MAX_SNAPSHOT_FILES)
            }
        }
        bitmap
    }

    /**
     * Fetches a single 256x256 interactive map tile (compositing hybrid road/label overlays when
     * style == "hybrid") for real-time panning and zooming in the Address Picker.
     */
    suspend fun fetchInteractiveMapTile(
        style: String,
        zoom: Int,
        x: Int,
        y: Int,
        isOnline: Boolean
    ): Bitmap? = withContext(Dispatchers.IO) {
        val clampedZoom = zoom.coerceIn(2, 18)
        val maxIdx = (1 shl clampedZoom) - 1
        if (y !in 0..maxIdx) return@withContext null
        val wrappedX = WebMercatorTileMath.wrapTileX(x, clampedZoom)
        val normalizedStyle = normalizeStyle(style)
        val memKey = "tile_${normalizedStyle}_${clampedZoom}_${wrappedX}_$y"
        memoryCache.get(memKey)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        val base = fetchBaseTile(clampedZoom, wrappedX, y, isOnline) ?: return@withContext null
        val resultBitmap = if (normalizedStyle == "hybrid") {
            coroutineScope {
                val roadsDeferred = async(Dispatchers.IO) {
                    fetchSingleLayerTile(
                        layerId = "esri_roads",
                        url = "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Transportation/MapServer/tile/$clampedZoom/$y/$wrappedX",
                        zoom = clampedZoom,
                        x = wrappedX,
                        y = y,
                        isOnline = isOnline
                    )
                }
                val labelsDeferred = async(Dispatchers.IO) {
                    fetchSingleLayerTile(
                        layerId = "esri_labels",
                        url = "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/$clampedZoom/$y/$wrappedX",
                        zoom = clampedZoom,
                        x = wrappedX,
                        y = y,
                        isOnline = isOnline
                    )
                }
                val roads = roadsDeferred.await()
                val labels = labelsDeferred.await()
                if (roads == null && labels == null) {
                    base
                } else {
                    val composed = Bitmap.createBitmap(
                        WebMercatorTileMath.TILE_SIZE_PX,
                        WebMercatorTileMath.TILE_SIZE_PX,
                        Bitmap.Config.ARGB_8888
                    )
                    val canvas = Canvas(composed)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    val rect = Rect(0, 0, WebMercatorTileMath.TILE_SIZE_PX, WebMercatorTileMath.TILE_SIZE_PX)
                    canvas.drawBitmap(base, null, rect, paint)
                    base.recycle()
                    roads?.let {
                        canvas.drawBitmap(it, null, rect, paint)
                        it.recycle()
                    }
                    labels?.let {
                        canvas.drawBitmap(it, null, rect, paint)
                        it.recycle()
                    }
                    composed
                }
            }
        } else {
            base
        }

        memoryCache.put(memKey, resultBitmap)
        resultBitmap
    }

    private suspend fun buildStitchedSnapshot(
        latitude: Double,
        longitude: Double,
        style: String,
        zoom: Int,
        outputWidthPx: Int,
        outputHeightPx: Int,
        isOnline: Boolean
    ): Bitmap? = withTimeoutOrNull(7_500L) {
        // Compute a crisp logical crop window matching target aspect ratio so roads/buildings
        // keep exact real-world proportions with zero distortion.
        val aspect = outputWidthPx.toFloat() / outputHeightPx.toFloat()
        val logicalHeight = if (aspect > 1.35f) 256 else 310
        val logicalWidth = (logicalHeight * aspect).toInt().coerceIn(220, 620)

        val plan = WebMercatorTileMath.buildTileGridPlan(
            latitude = latitude,
            longitude = longitude,
            zoom = zoom,
            logicalCropWidth = logicalWidth,
            logicalCropHeight = logicalHeight
        )

        val tileCoords = buildList {
            for (ty in plan.minTileY..plan.maxTileY) {
                for (tx in plan.minTileX..plan.maxTileX) {
                    add(tx to ty)
                }
            }
        }

        // Fetch base tiles in parallel
        val baseTiles = coroutineScope {
            tileCoords.map { (tx, ty) ->
                async(Dispatchers.IO) {
                    val wrappedX = WebMercatorTileMath.wrapTileX(tx, plan.zoom)
                    val tile = fetchBaseTile(plan.zoom, wrappedX, ty, isOnline)
                    Triple(tx, ty, tile)
                }
            }.awaitAll()
        }

        val loadedCount = baseTiles.count { it.third != null }
        if (loadedCount == 0) {
            return@withTimeoutOrNull null
        }

        // For hybrid style, fetch transparent roads & place-label overlays in parallel
        val hybridOverlays = if (style == "hybrid") {
            coroutineScope {
                tileCoords.map { (tx, ty) ->
                    async(Dispatchers.IO) {
                        val wrappedX = WebMercatorTileMath.wrapTileX(tx, plan.zoom)
                        val roads = fetchSingleLayerTile(
                            layerId = "esri_roads",
                            url = "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Transportation/MapServer/tile/${plan.zoom}/$ty/$wrappedX",
                            zoom = plan.zoom,
                            x = wrappedX,
                            y = ty,
                            isOnline = isOnline
                        )
                        val labels = fetchSingleLayerTile(
                            layerId = "esri_labels",
                            url = "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/${plan.zoom}/$ty/$wrappedX",
                            zoom = plan.zoom,
                            x = wrappedX,
                            y = ty,
                            isOnline = isOnline
                        )
                        Triple(tx, ty, roads to labels)
                    }
                }.awaitAll()
            }
        } else {
            emptyList()
        }

        val stitched = Bitmap.createBitmap(
            plan.stitchedWidthPx,
            plan.stitchedHeightPx,
            Bitmap.Config.ARGB_8888
        )
        val stitchCanvas = Canvas(stitched)
        stitchCanvas.drawColor(fallbackTileBackground())
        val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        for ((tx, ty, tileBitmap) in baseTiles) {
            if (tileBitmap == null) continue
            val destLeft = (tx - plan.minTileX) * WebMercatorTileMath.TILE_SIZE_PX
            val destTop = (ty - plan.minTileY) * WebMercatorTileMath.TILE_SIZE_PX
            val destRect = Rect(
                destLeft,
                destTop,
                destLeft + WebMercatorTileMath.TILE_SIZE_PX,
                destTop + WebMercatorTileMath.TILE_SIZE_PX
            )
            stitchCanvas.drawBitmap(tileBitmap, null, destRect, drawPaint)
            tileBitmap.recycle()
        }

        for ((tx, ty, overlayPair) in hybridOverlays) {
            val destLeft = (tx - plan.minTileX) * WebMercatorTileMath.TILE_SIZE_PX
            val destTop = (ty - plan.minTileY) * WebMercatorTileMath.TILE_SIZE_PX
            val destRect = Rect(
                destLeft,
                destTop,
                destLeft + WebMercatorTileMath.TILE_SIZE_PX,
                destTop + WebMercatorTileMath.TILE_SIZE_PX
            )
            overlayPair.first?.let { roads ->
                stitchCanvas.drawBitmap(roads, null, destRect, drawPaint)
                roads.recycle()
            }
            overlayPair.second?.let { labels ->
                stitchCanvas.drawBitmap(labels, null, destRect, drawPaint)
                labels.recycle()
            }
        }

        // Crop centered around exact GPS pixel and scale cleanly to requested output dimensions
        val output = Bitmap.createBitmap(outputWidthPx, outputHeightPx, Bitmap.Config.ARGB_8888)
        val outCanvas = Canvas(output)
        val srcRect = Rect(
            plan.cropLeftPx,
            plan.cropTopPx,
            plan.cropLeftPx + plan.cropWidthPx,
            plan.cropTopPx + plan.cropHeightPx
        )
        val dstRect = Rect(0, 0, outputWidthPx, outputHeightPx)
        outCanvas.drawBitmap(stitched, srcRect, dstRect, drawPaint)
        stitched.recycle()

        // Draw crisp red teardrop location pin anchored cleanly at exact center (cx, cy)
        drawRedLocationPin(
            canvas = outCanvas,
            centerX = outputWidthPx / 2f,
            centerY = outputHeightPx / 2f,
            minDimension = minOf(outputWidthPx, outputHeightPx).toFloat()
        )

        runCatching { trimDirectoryIfNeeded(rawTileCacheDir, MAX_RAW_TILE_FILES) }
        output
    }

    private fun fetchBaseTile(
        zoom: Int,
        x: Int,
        y: Int,
        isOnline: Boolean
    ): Bitmap? {
        return fetchSingleLayerTile(
            layerId = "esri_imagery",
            url = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$y/$x",
            zoom = zoom,
            x = x,
            y = y,
            isOnline = isOnline
        ) ?: if (isOnline) {
            // Retry once so transient timeouts don't leave gaps in satellite imagery
            fetchSingleLayerTile(
                layerId = "esri_imagery",
                url = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$y/$x",
                zoom = zoom,
                x = x,
                y = y,
                isOnline = true
            )
        } else {
            null
        }
    }

    private fun fetchSingleLayerTile(
        layerId: String,
        url: String,
        zoom: Int,
        x: Int,
        y: Int,
        isOnline: Boolean
    ): Bitmap? {
        val rawFile = File(rawTileCacheDir, "${layerId}_${zoom}_${x}_${y}.tile")
        if (rawFile.exists() && rawFile.length() > 128L) {
            BitmapFactory.decodeFile(rawFile.absolutePath)?.let { return it }
        }
        if (!isOnline) return null

        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", TILE_USER_AGENT)
                .header("Accept", "image/png,image/jpeg,image/*")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.d(TAG, "Tile HTTP ${response.code} for $layerId z=$zoom/$x/$y")
                    return null
                }
                val bytes = response.body?.bytes() ?: return null
                if (bytes.size < 128) return null
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                runCatching {
                    val tempFile = File(
                        rawTileCacheDir,
                        "${layerId}_${zoom}_${x}_${y}.${Thread.currentThread().id}.tmp"
                    )
                    tempFile.writeBytes(bytes)
                    if (!tempFile.renameTo(rawFile)) {
                        tempFile.delete()
                    }
                }
                bitmap
            }
        } catch (e: Exception) {
            Log.d(TAG, "Tile fetch failed for $layerId z=$zoom/$x/$y: ${e.message}")
            null
        }
    }

    private fun drawRedLocationPin(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        minDimension: Float
    ) {
        val pinHeight = (minDimension * 0.21f).coerceIn(38f, 92f)
        val radius = pinHeight * 0.34f
        val headCenterY = centerY - pinHeight + radius

        // Soft elliptical ground shadow anchored right beneath the pin tip
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x5A000000
            style = Paint.Style.FILL
        }
        val shadowRect = RectF(
            centerX - radius * 0.65f,
            centerY - radius * 0.20f,
            centerX + radius * 0.65f,
            centerY + radius * 0.24f
        )
        canvas.drawOval(shadowRect, shadowPaint)

        // Smooth classic teardrop pin silhouette pointing exactly to (centerX, centerY)
        val pinPath = Path().apply {
            val topArcRect = RectF(
                centerX - radius,
                headCenterY - radius,
                centerX + radius,
                headCenterY + radius
            )
            // Start at right flank (approx 24 deg below horizontal) and sweep counter-clockwise over the top
            arcTo(topArcRect, 24f, -228f, true)
            // Smooth curve down left flank to exact bottom tip
            cubicTo(
                centerX - radius * 0.82f,
                headCenterY + radius * 1.15f,
                centerX - radius * 0.18f,
                centerY - radius * 0.45f,
                centerX,
                centerY
            )
            // Smooth curve up right flank back to start
            cubicTo(
                centerX + radius * 0.18f,
                centerY - radius * 0.45f,
                centerX + radius * 0.82f,
                headCenterY + radius * 1.15f,
                centerX + radius * 0.9135f,
                headCenterY + radius * 0.4067f
            )
            close()
        }

        // Subtle crisp white outer halo so the red pin pops over dark trees or dark roads
        val haloStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = max(2.2f, pinHeight * 0.045f)
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(pinPath, haloStroke)

        // Vibrant Google Red fill (#EA4335)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEA4335.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawPath(pinPath, fillPaint)

        // Crisp darker red edge definition (#B91C1C)
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB91C1C.toInt()
            style = Paint.Style.STROKE
            strokeWidth = max(1.4f, pinHeight * 0.025f)
        }
        canvas.drawPath(pinPath, rimPaint)

        // Classic dark burgundy center dot inside the red pin head
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF7F1D1D.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawCircle(centerX, headCenterY, radius * 0.38f, holePaint)
    }

    private fun normalizeStyle(raw: String): String = when (raw.lowercase(Locale.US).trim()) {
        "satellite" -> "satellite"
        else -> "hybrid"
    }

    private fun fallbackTileBackground(): Int = Color.rgb(24, 34, 46)

    private fun trimDirectoryIfNeeded(dir: File, maxFiles: Int) {
        val files = dir.listFiles() ?: return
        if (files.size <= maxFiles) return
        files.sortedBy { it.lastModified() }
            .take(files.size - (maxFiles * 3 / 4))
            .forEach { runCatching { it.delete() } }
    }
}
