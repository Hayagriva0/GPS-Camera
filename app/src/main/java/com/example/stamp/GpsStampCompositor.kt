package com.example.stamp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.StampMapType
import com.example.data.preferences.StampStyle
import com.example.data.preferences.UserPreferences
import com.example.util.TelemetryFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class StampPayload(
    val capturedAtMillis: Long,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float?,
    val altitudeMeters: Double?,
    val compassDegrees: Float?,
    val streetAddress: String?,
    val cityStateCountry: String?,
    val fullAddress: String?,
    val weatherCondition: String?,
    val temperatureCelsius: Double?,
    val isOffline: Boolean,
    val locationQualityLabel: String,
    val mapSnapshot: Bitmap? = null,
    val shortAddress: String? = null,
    val windSpeedKmh: Double? = null,
    val humidityPercent: Int? = null,
    val magneticFieldMicroTesla: Float? = null,
    val photoNumber: Int? = null,
    val logoBitmap: Bitmap? = null,
    val mapType: StampMapType = StampMapType.HYBRID
)

object GpsStampCompositor {

    private const val COLOR_PRIMARY_GREEN = 0xFF16A34A.toInt()
    private const val COLOR_SECONDARY_GREEN = 0xFF15803D.toInt()
    private const val COLOR_LIGHT_GREEN = 0xFFDCFCE7.toInt()
    private const val COLOR_CARD_BG = 0xF7FFFFFF.toInt()
    private const val COLOR_PRIMARY_TEXT = 0xFF17211B.toInt()
    private const val COLOR_SECONDARY_TEXT = 0xFF64748B.toInt()
    private const val COLOR_DIVIDER = 0xFFE2E8F0.toInt()
    private const val COLOR_GRID_BG = 0xFFF0FDF4.toInt()
    private const val COLOR_GRID_LINE = 0xFFBBF7D0.toInt()
    private const val COLOR_OFFLINE_AMBER = 0xFFD97706.toInt()
    private const val COLOR_OFFLINE_BG = 0xFFFEF3C7.toInt()

    // Dark Translucent Split-Card Palette
    private const val COLOR_DARK_GLASS_BG = 0xC8101413.toInt()
    private const val COLOR_DARK_GLASS_BORDER = 0x33FFFFFF
    private const val COLOR_DARK_TEXT_PRIMARY = 0xFFFFFFFF.toInt()
    private const val COLOR_DARK_TEXT_SECONDARY = 0xE6F1F5F9.toInt()
    private const val COLOR_SUN_GOLD = 0xFFFACC15.toInt()
    private const val COLOR_WIND_CYAN = 0xFF38BDF8.toInt()
    private const val COLOR_HUMIDITY_BLUE = 0xFF60A5FA.toInt()
    private const val COLOR_ALTITUDE_AMBER = 0xFFFBBF24.toInt()
    private const val COLOR_MAGNET_VIOLET = 0xFFA78BFA.toInt()
    private const val COLOR_COMPASS_EMERALD = 0xFF4ADE80.toInt()

    suspend fun decodeAndOrientBitmap(
        jpegBytes: ByteArray,
        rotationDegrees: Int,
        mirrorHorizontally: Boolean,
        maxLongEdgePx: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, boundsOpts)
        val rawLongEdge = max(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (rawLongEdge / (sampleSize * 2) >= maxLongEdgePx) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, decodeOpts)
            ?: throw IllegalStateException("Failed to decode captured JPEG image")

        val matrix = Matrix()
        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        if (mirrorHorizontally) {
            matrix.postScale(-1f, 1f)
        }

        val transformed = if (!matrix.isIdentity) {
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated != decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }

        val currentLongEdge = max(transformed.width, transformed.height)
        if (currentLongEdge > maxLongEdgePx) {
            val scale = maxLongEdgePx.toFloat() / currentLongEdge.toFloat()
            val targetW = (transformed.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (transformed.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(transformed, targetW, targetH, true)
            if (scaled != transformed) transformed.recycle()
            scaled
        } else {
            transformed
        }
    }

    /**
     * Composites the active GPS information card onto [sourceBitmap] using either the
     * modern Dark Translucent Split-Card layout (default) or the Classic White bottom card.
     */
    suspend fun compositeStamp(
        sourceBitmap: Bitmap,
        payload: StampPayload,
        preferences: UserPreferences
    ): Bitmap = withContext(Dispatchers.Default) {
        when (preferences.stampStyle) {
            StampStyle.DARK_TRANSLUCENT -> compositeDarkTranslucentStamp(sourceBitmap, payload, preferences)
            StampStyle.CLASSIC_WHITE -> compositeClassicWhiteStamp(sourceBitmap, payload, preferences)
        }
    }

    private fun compositeDarkTranslucentStamp(
        sourceBitmap: Bitmap,
        payload: StampPayload,
        preferences: UserPreferences
    ): Bitmap {
        val width = sourceBitmap.width
        val height = sourceBitmap.height
        val output = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)

        val isLandscape = width > height
        val shortEdge = min(width, height).toFloat()
        val u = (shortEdge / 1000f).coerceIn(0.45f, 3.6f)

        val outerPad = 20f * u
        val cardGap = 14f * u
        val cardRadius = 18f * u
        val innerPadH = 22f * u
        val innerPadV = 18f * u

        val showMap = preferences.stampShowMap
        val mapWidth = if (showMap) {
            val fraction = if (isLandscape) 0.16f else 0.24f
            (width * fraction).coerceIn(130f * u, 280f * u)
        } else {
            0f
        }

        val infoLeft = outerPad + if (showMap) mapWidth + cardGap else 0f
        val infoRight = width - outerPad
        val infoWidth = (infoRight - infoLeft).coerceAtLeast(180f)

        val showLogo = preferences.stampShowLogo
        val showWeatherTemp = preferences.stampShowWeather && payload.temperatureCelsius != null
        val rightColWidth = if (showLogo || showWeatherTemp) {
            (116f * u).coerceAtMost(infoWidth * 0.28f)
        } else {
            0f
        }
        val textColWidth = (infoWidth - innerPadH * 2f - if (rightColWidth > 0f) rightColWidth + 12f * u else 0f)
            .roundToInt()
            .coerceAtLeast(120)

        // Crisp high-contrast white typography paints
        val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DARK_TEXT_PRIMARY
            textSize = (if (isLandscape) 31f else 30f) * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DARK_TEXT_SECONDARY
            textSize = 21.5f * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val bodyMediumPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DARK_TEXT_PRIMARY
            textSize = 21f * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val monoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DARK_TEXT_SECONDARY
            textSize = 19.5f * u
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val tempPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DARK_TEXT_PRIMARY
            textSize = 23f * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DARK_TEXT_PRIMARY
            textSize = 19.5f * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        // Resolve text lines according to active Advance Template toggles
        val shortAddressText = if (preferences.stampShowShortAddress) {
            payload.shortAddress?.takeIf { it.isNotBlank() }
                ?: payload.cityStateCountry?.takeIf { it.isNotBlank() }
                ?: payload.streetAddress?.takeIf { it.isNotBlank() }
                ?: if (payload.latitude != null && payload.longitude != null) {
                    if (payload.isOffline) "Offline GPS Capture" else "Captured Location"
                } else {
                    "GPS Location Unavailable"
                }
        } else null

        val fullAddressText = if (preferences.stampShowAddress) {
            payload.fullAddress?.takeIf { it.isNotBlank() && it != shortAddressText }
                ?: payload.streetAddress?.takeIf { it.isNotBlank() && it != shortAddressText }
        } else null

        val latLongText = if (preferences.stampShowCoordinates && payload.latitude != null && payload.longitude != null) {
            when (preferences.coordinateFormat) {
                CoordinateFormat.DECIMAL -> TelemetryFormatter.formatLatLongPlain(payload.latitude, payload.longitude)
                CoordinateFormat.DMS -> TelemetryFormatter.formatCoordinates(payload.latitude, payload.longitude, CoordinateFormat.DMS)
            }
        } else if (preferences.stampShowCoordinates) {
            "GPS Coordinates Unavailable"
        } else null

        val plusCodeText = if (preferences.stampShowPlusCode && payload.latitude != null && payload.longitude != null) {
            val short = !payload.cityStateCountry.isNullOrBlank()
            TelemetryFormatter.formatPlusCode(payload.latitude, payload.longitude, shortCode = short)?.let {
                "Plus Code : $it"
            }
        } else null

        val dateTimeText = if (preferences.stampShowDateTime || preferences.stampShowTimezone) {
            buildList {
                if (preferences.stampShowDateTime) {
                    val d = TelemetryFormatter.formatDate(
                        payload.capturedAtMillis,
                        preferences.dateFormat,
                        preferences.useAutoTimezone
                    )
                    val t = TelemetryFormatter.formatTime(
                        epochMillis = payload.capturedAtMillis,
                        use24Hour = preferences.use24HourTime,
                        useAutoTimezone = preferences.useAutoTimezone,
                        includeTimezoneAbbrev = false
                    )
                    add("$d  $t")
                }
                if (preferences.stampShowTimezone) {
                    add(TelemetryFormatter.formatTimezoneOffset(payload.capturedAtMillis, preferences.useAutoTimezone))
                }
            }.joinToString("  •  ").takeIf { it.isNotBlank() }
        } else null

        val noteText = if (preferences.stampShowCustomNotes) {
            preferences.customNotes.trim().takeIf { it.isNotEmpty() }?.let { "Note : $it" }
        } else null

        val personAndProjectText = buildList {
            if (preferences.stampShowPersonName) {
                preferences.personName.trim().takeIf { it.isNotEmpty() }?.let { add("By : $it") }
            }
            if (preferences.stampShowProjectDetails) {
                val proj = listOf(preferences.projectName.trim(), preferences.siteName.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString(" — ")
                if (proj.isNotEmpty()) add(proj)
            }
            if (preferences.stampShowNumbering && payload.photoNumber != null) {
                add("#${payload.photoNumber}")
            }
        }.joinToString("   •   ").takeIf { it.isNotBlank() }

        // Build bottom horizontal sensor badges (Wind, Humidity, Altitude, Magnetic Field, optional Compass/Accuracy)
        val sensorBadges = buildList {
            if (preferences.stampShowWind && payload.windSpeedKmh != null) {
                add(SensorChip(SensorChipType.WIND, TelemetryFormatter.formatWindSpeed(payload.windSpeedKmh, preferences.unitSystem)))
            }
            if (preferences.stampShowHumidity && payload.humidityPercent != null) {
                add(SensorChip(SensorChipType.HUMIDITY, TelemetryFormatter.formatHumidity(payload.humidityPercent)))
            }
            if (preferences.stampShowAltitude && payload.altitudeMeters != null) {
                add(SensorChip(SensorChipType.ALTITUDE, TelemetryFormatter.formatAltitude(payload.altitudeMeters, preferences.unitSystem)))
            }
            if (preferences.stampShowMagneticField && payload.magneticFieldMicroTesla != null) {
                add(SensorChip(SensorChipType.MAGNETIC, TelemetryFormatter.formatMagneticField(payload.magneticFieldMicroTesla)))
            }
            if (size < 4 && preferences.stampShowCompass && payload.compassDegrees != null) {
                add(SensorChip(SensorChipType.COMPASS, TelemetryFormatter.formatCompass(payload.compassDegrees)))
            }
            if (size < 4 && preferences.stampShowAccuracy && payload.accuracyMeters != null) {
                add(SensorChip(SensorChipType.ACCURACY, TelemetryFormatter.formatAccuracy(payload.accuracyMeters, preferences.unitSystem)))
            }
        }

        // Pre-measure every StaticLayout so nothing ever overflows or clips
        val headlineLayout = shortAddressText?.let { buildLayout(it, headlinePaint, textColWidth, maxLines = 1) }
        val fullAddrLayout = fullAddressText?.let { buildLayout(it, bodyPaint, textColWidth, maxLines = 2) }
        val latLongLayout = latLongText?.let { buildLayout(it, monoPaint, textColWidth, maxLines = 1) }
        val plusCodeLayout = plusCodeText?.let { buildLayout(it, bodyMediumPaint, textColWidth, maxLines = 1) }
        val dateLayout = dateTimeText?.let { buildLayout(it, bodyPaint, textColWidth, maxLines = 1) }
        val noteLayout = noteText?.let { buildLayout(it, bodyPaint, textColWidth, maxLines = 2) }
        val metaLayout = personAndProjectText?.let { buildLayout(it, bodyMediumPaint, textColWidth, maxLines = 1) }

        val lineGap = 6f * u
        var leftBlockHeight = 0f
        fun addBlock(layout: StaticLayout?, extraGap: Float = lineGap) {
            if (layout != null) {
                if (leftBlockHeight > 0f) leftBlockHeight += extraGap
                leftBlockHeight += layout.height
            }
        }
        addBlock(headlineLayout, 0f)
        addBlock(fullAddrLayout, 5f * u)
        addBlock(latLongLayout, 5f * u)
        addBlock(plusCodeLayout, 5f * u)
        addBlock(dateLayout, 5f * u)
        addBlock(noteLayout, 5f * u)
        addBlock(metaLayout, 5f * u)

        val logoSize = if (showLogo) (82f * u).coerceAtMost(rightColWidth) else 0f
        val rightBlockHeight = (if (showLogo) logoSize else 0f) +
            (if (showWeatherTemp) 34f * u + (if (showLogo) 12f * u else 0f) else 0f)

        val topContentHeight = max(leftBlockHeight, rightBlockHeight)
        val footerHeight = if (sensorBadges.isNotEmpty()) 34f * u else 0f
        val footerTopGap = if (sensorBadges.isNotEmpty() && topContentHeight > 0f) 12f * u else 0f

        val desiredCardHeight = innerPadV * 2f + topContentHeight + footerTopGap + footerHeight
        val minCardHeight = if (showMap) mapWidth * 0.85f else 110f * u
        val cardHeight = max(desiredCardHeight, minCardHeight).coerceAtMost(height * 0.44f)
        val cardTop = height - outerPad - cardHeight
        val cardBottom = height - outerPad

        // 1. Subtle gradient shadow behind bottom split cards for legibility on bright photos
        val shadowHeight = 40f * u
        val shadowPaint = Paint().apply {
            shader = LinearGradient(
                0f,
                cardTop - shadowHeight,
                0f,
                height.toFloat(),
                Color.TRANSPARENT,
                0x50000000,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, cardTop - shadowHeight, width.toFloat(), height.toFloat(), shadowPaint)

        // 2. Left Rounded Map Preview Card (exact same height as right info card)
        if (showMap) {
            val mapRect = RectF(outerPad, cardTop, outerPad + mapWidth, cardBottom)
            drawMapPreviewTile(canvas, mapRect, payload, u, cornerRadiusOverride = cardRadius, darkModeBorder = true)
        }

        // 3. Right Translucent Dark Glass Card
        val infoRect = RectF(infoLeft, cardTop, infoRight, cardBottom)
        val glassBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_DARK_GLASS_BG }
        canvas.drawRoundRect(infoRect, cardRadius, cardRadius, glassBgPaint)

        val glassBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DARK_GLASS_BORDER
            style = Paint.Style.STROKE
            strokeWidth = max(1.2f, 1.5f * u)
        }
        canvas.drawRoundRect(infoRect, cardRadius, cardRadius, glassBorderPaint)

        // 4. Draw Left Text Stack inside Dark Card
        val textLeft = infoLeft + innerPadH
        var cursorY = cardTop + innerPadV
        val maxContentBottom = cardBottom - innerPadV - footerHeight - if (sensorBadges.isNotEmpty()) 6f * u else 0f

        fun drawIfFits(layout: StaticLayout?, gapBefore: Float) {
            if (layout == null) return
            val nextY = if (cursorY > cardTop + innerPadV) cursorY + gapBefore else cursorY
            if (nextY + layout.height <= maxContentBottom + 4f * u) {
                drawStaticLayout(canvas, layout, textLeft, nextY)
                cursorY = nextY + layout.height
            }
        }
        drawIfFits(headlineLayout, 0f)
        drawIfFits(fullAddrLayout, 5f * u)
        drawIfFits(latLongLayout, 5f * u)
        drawIfFits(plusCodeLayout, 5f * u)
        drawIfFits(dateLayout, 5f * u)
        drawIfFits(noteLayout, 5f * u)
        drawIfFits(metaLayout, 5f * u)

        // 5. Draw Top-Right Logo Badge & Weather Temperature Column
        val rightEdge = infoRight - innerPadH
        var rightCursorY = cardTop + innerPadV
        if (showLogo) {
            val logoRect = RectF(rightEdge - logoSize, rightCursorY, rightEdge, rightCursorY + logoSize)
            drawLogoBadge(canvas, logoRect, payload.logoBitmap, u)
            rightCursorY = logoRect.bottom + 12f * u
        }

        if (showWeatherTemp) {
            val tempStr = TelemetryFormatter.formatTemperature(payload.temperatureCelsius, preferences.unitSystem)
            val tempW = tempPaint.measureText(tempStr)
            val sunRadius = 11f * u
            val sunCenterX = rightEdge - tempW - 10f * u - sunRadius
            val sunCenterY = rightCursorY + 14f * u
            drawWeatherSunIcon(canvas, sunCenterX, sunCenterY, sunRadius, u)
            val tempBaseline = sunCenterY - (tempPaint.descent() + tempPaint.ascent()) / 2f
            canvas.drawText(tempStr, rightEdge - tempW, tempBaseline, tempPaint)
        }

        // 6. Draw Bottom Horizontal Sensor Telemetry Footer Bar
        if (sensorBadges.isNotEmpty()) {
            val footerCenterY = cardBottom - innerPadV - (footerHeight / 2f) + 2f * u
            val usableWidth = infoWidth - innerPadH * 2f
            val slotWidth = usableWidth / sensorBadges.size.toFloat()
            val iconR = 10f * u

            sensorBadges.forEachIndexed { index, badge ->
                val slotLeft = textLeft + index * slotWidth
                val iconCx = slotLeft + iconR
                drawSensorGlyph(canvas, badge.type, iconCx, footerCenterY, iconR, u)
                val textBaseline = footerCenterY - (footerPaint.descent() + footerPaint.ascent()) / 2f
                canvas.drawText(badge.value, iconCx + iconR + 7f * u, textBaseline, footerPaint)
            }
        }

        return output
    }

    /**
     * Composites the preserved Classic Full-Width White GPS information card across the bottom
     * of [sourceBitmap].
     */
    private fun compositeClassicWhiteStamp(
        sourceBitmap: Bitmap,
        payload: StampPayload,
        preferences: UserPreferences
    ): Bitmap {
        val width = sourceBitmap.width
        val height = sourceBitmap.height
        val output = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)

        val isLandscape = width > height
        val shortEdge = min(width, height).toFloat()
        val u = (shortEdge / 1000f).coerceIn(0.45f, 3.6f)

        val padH = (28f * u)
        val padV = (22f * u)
        val gap = (20f * u)
        val accentHeight = max(4f, 6f * u)

        val showMap = preferences.stampShowMap
        val mapSize = if (showMap) {
            val fraction = if (isLandscape) 0.16f else 0.24f
            (width * fraction).coerceIn(120f * u, 260f * u)
        } else {
            0f
        }

        val contentLeft = padH + if (showMap) mapSize + gap else 0f
        val contentWidth = (width - contentLeft - padH).roundToInt().coerceAtLeast(120)

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SECONDARY_GREEN
            textSize = 20f * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.06f
        }
        val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SECONDARY_TEXT
            textSize = 21f * u
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val addressPrimaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY_TEXT
            textSize = (if (isLandscape) 29f else 28f) * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val addressSecondaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SECONDARY_TEXT
            textSize = 22f * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val telemetryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY_TEXT
            textSize = 20f * u
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val projectPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SECONDARY_GREEN
            textSize = 20f * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val notesPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SECONDARY_TEXT
            textSize = 19f * u
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
        }

        val dateTimeText = if (preferences.stampShowDateTime || preferences.stampShowTimezone) {
            buildList {
                if (preferences.stampShowDateTime) {
                    val d = TelemetryFormatter.formatDate(
                        payload.capturedAtMillis,
                        preferences.dateFormat,
                        preferences.useAutoTimezone
                    )
                    val t = TelemetryFormatter.formatTime(
                        epochMillis = payload.capturedAtMillis,
                        use24Hour = preferences.use24HourTime,
                        useAutoTimezone = preferences.useAutoTimezone,
                        includeTimezoneAbbrev = false
                    )
                    add("$d  •  $t")
                }
                if (preferences.stampShowTimezone) {
                    add(TelemetryFormatter.formatTimezoneOffset(payload.capturedAtMillis, preferences.useAutoTimezone))
                }
            }.joinToString("  •  ").takeIf { it.isNotBlank() }
        } else null

        val primaryAddressText = if (preferences.stampShowShortAddress || preferences.stampShowAddress) {
            when {
                !payload.streetAddress.isNullOrBlank() -> payload.streetAddress
                !payload.fullAddress.isNullOrBlank() -> payload.fullAddress
                payload.latitude != null && payload.longitude != null ->
                    if (payload.isOffline) "Offline — Coordinates Recorded" else "Address Unavailable"
                else -> "GPS Location Unavailable"
            }
        } else null

        val secondaryAddressText = if (preferences.stampShowAddress) {
            payload.cityStateCountry?.takeIf { it.isNotBlank() && it != primaryAddressText }
        } else null

        val coordsLine = buildList {
            if (preferences.stampShowCoordinates) {
                add(
                    "GPS  " + TelemetryFormatter.formatCoordinates(
                        payload.latitude,
                        payload.longitude,
                        preferences.coordinateFormat
                    )
                )
            }
            if (preferences.stampShowPlusCode && payload.latitude != null && payload.longitude != null) {
                TelemetryFormatter.formatPlusCode(
                    payload.latitude,
                    payload.longitude,
                    shortCode = !payload.cityStateCountry.isNullOrBlank()
                )?.let { add("Plus $it") }
            }
        }.joinToString("  •  ").takeIf { it.isNotBlank() }

        val detailItems = mutableListOf<String>()
        if (preferences.stampShowWeather) {
            val weatherLabel = if (payload.temperatureCelsius != null && !payload.weatherCondition.isNullOrBlank()) {
                val tempStr = TelemetryFormatter.formatTemperature(payload.temperatureCelsius, preferences.unitSystem)
                "$tempStr ${payload.weatherCondition}"
            } else {
                if (payload.isOffline) "Weather: Offline" else "Weather: N/A"
            }
            detailItems.add(weatherLabel)
        }
        if (preferences.stampShowWind && payload.windSpeedKmh != null) {
            detailItems.add("Wind ${TelemetryFormatter.formatWindSpeed(payload.windSpeedKmh, preferences.unitSystem)}")
        }
        if (preferences.stampShowHumidity && payload.humidityPercent != null) {
            detailItems.add("Humidity ${TelemetryFormatter.formatHumidity(payload.humidityPercent)}")
        }
        if (preferences.stampShowCompass) {
            val compassStr = if (payload.compassDegrees != null) {
                "Heading ${TelemetryFormatter.formatCompass(payload.compassDegrees)}"
            } else {
                "Heading N/A"
            }
            detailItems.add(compassStr)
        }
        if (preferences.stampShowAltitude) {
            val altStr = if (payload.altitudeMeters != null) {
                "Alt ${TelemetryFormatter.formatAltitude(payload.altitudeMeters, preferences.unitSystem)}"
            } else {
                "Alt N/A"
            }
            detailItems.add(altStr)
        }
        if (preferences.stampShowMagneticField && payload.magneticFieldMicroTesla != null) {
            detailItems.add("Mag ${TelemetryFormatter.formatMagneticField(payload.magneticFieldMicroTesla)}")
        }
        if (preferences.stampShowAccuracy) {
            val accStr = if (payload.accuracyMeters != null) {
                "Acc ${TelemetryFormatter.formatAccuracy(payload.accuracyMeters, preferences.unitSystem)}"
            } else {
                "Acc N/A"
            }
            detailItems.add(accStr)
        }
        val telemetryDetailsText = detailItems.takeIf { it.isNotEmpty() }?.joinToString("  •  ")

        val projectLine = buildList {
            if (preferences.stampShowProjectDetails) {
                val p = listOf(preferences.projectName.trim(), preferences.siteName.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString("  —  ")
                if (p.isNotEmpty()) add(p)
            }
            if (preferences.stampShowPersonName) {
                preferences.personName.trim().takeIf { it.isNotEmpty() }?.let { add("By: $it") }
            }
            if (preferences.stampShowNumbering && payload.photoNumber != null) {
                add("#${payload.photoNumber}")
            }
        }.joinToString("  •  ").takeIf { it.isNotEmpty() }

        val notesLine = if (preferences.stampShowCustomNotes) {
            preferences.customNotes.trim().takeIf { it.isNotEmpty() }?.let { "Note: $it" }
        } else null

        val headerHeight = (30f * u)
        val primaryAddrLayout = primaryAddressText?.let { buildLayout(it, addressPrimaryPaint, contentWidth, maxLines = 2) }
        val secondaryAddrLayout = secondaryAddressText?.let { buildLayout(it, addressSecondaryPaint, contentWidth, maxLines = 1) }
        val coordsLayout = coordsLine?.let { buildLayout(it, telemetryPaint, contentWidth, maxLines = 2) }
        val detailsLayout = telemetryDetailsText?.let { buildLayout(it, telemetryPaint, contentWidth, maxLines = 3) }
        val projectLayout = projectLine?.let { buildLayout(it, projectPaint, (contentWidth - 20f * u).roundToInt().coerceAtLeast(80), maxLines = 2) }
        val notesLayout = notesLine?.let { buildLayout(it, notesPaint, contentWidth, maxLines = 2) }

        val lineGap = 8f * u
        var measuredTextHeight = headerHeight
        if (primaryAddrLayout != null) measuredTextHeight += lineGap + primaryAddrLayout.height
        if (secondaryAddrLayout != null) measuredTextHeight += (4f * u) + secondaryAddrLayout.height
        if (coordsLayout != null) measuredTextHeight += lineGap + coordsLayout.height
        if (detailsLayout != null) measuredTextHeight += (6f * u) + detailsLayout.height
        if (projectLayout != null) measuredTextHeight += lineGap + projectLayout.height + (14f * u)
        if (notesLayout != null) measuredTextHeight += (6f * u) + notesLayout.height

        val bodyHeight = max(measuredTextHeight, mapSize)
        val cardHeight = (padV * 2f + bodyHeight + accentHeight).coerceAtMost(height * 0.45f)
        val cardTop = height - cardHeight

        val shadowHeight = 28f * u
        val shadowPaint = Paint().apply {
            shader = LinearGradient(
                0f,
                cardTop - shadowHeight,
                0f,
                cardTop,
                Color.TRANSPARENT,
                0x45000000,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, cardTop - shadowHeight, width.toFloat(), cardTop, shadowPaint)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_CARD_BG }
        canvas.drawRect(0f, cardTop, width.toFloat(), height.toFloat(), cardPaint)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_PRIMARY_GREEN }
        canvas.drawRect(0f, cardTop, width.toFloat(), cardTop + accentHeight, accentPaint)

        if (showMap) {
            val actualMapSize = min(mapSize, cardHeight - accentHeight - padV * 1.5f).coerceAtLeast(64f)
            val mapTop = cardTop + accentHeight + ((cardHeight - accentHeight - actualMapSize) / 2f)
            val mapRect = RectF(padH, mapTop, padH + actualMapSize, mapTop + actualMapSize)
            drawMapPreviewTile(canvas, mapRect, payload, u)
        }

        var cursorY = cardTop + accentHeight + padV

        val badgeText = "GPS CAMERA"
        val badgePadH = 12f * u
        val badgeTextW = brandPaint.measureText(badgeText)
        val badgeRect = RectF(
            contentLeft,
            cursorY,
            contentLeft + badgeTextW + badgePadH * 2f,
            cursorY + headerHeight
        )
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_LIGHT_GREEN }
        canvas.drawRoundRect(badgeRect, 8f * u, 8f * u, badgeBgPaint)
        val badgeBaseline = badgeRect.centerY() - (brandPaint.descent() + brandPaint.ascent()) / 2f
        canvas.drawText(badgeText, badgeRect.left + badgePadH, badgeBaseline, brandPaint)

        var headerRightX = badgeRect.right + (10f * u)
        if (payload.isOffline || payload.latitude == null) {
            val statusLabel = if (payload.latitude == null) "NO GPS" else "OFFLINE"
            val statusPaint = TextPaint(brandPaint).apply {
                color = COLOR_OFFLINE_AMBER
                textSize = 17f * u
            }
            val statusW = statusPaint.measureText(statusLabel)
            val statusRect = RectF(
                headerRightX,
                cursorY + 2f * u,
                headerRightX + statusW + 16f * u,
                cursorY + headerHeight - 2f * u
            )
            val statusBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_OFFLINE_BG }
            canvas.drawRoundRect(statusRect, 7f * u, 7f * u, statusBg)
            val statusBase = statusRect.centerY() - (statusPaint.descent() + statusPaint.ascent()) / 2f
            canvas.drawText(statusLabel, statusRect.left + 8f * u, statusBase, statusPaint)
            headerRightX = statusRect.right + (10f * u)
        }

        if (dateTimeText != null) {
            val dateW = datePaint.measureText(dateTimeText)
            val availableRight = (width - padH) - headerRightX
            if (availableRight >= dateW) {
                val dateBase = badgeRect.centerY() - (datePaint.descent() + datePaint.ascent()) / 2f
                canvas.drawText(dateTimeText, (width - padH) - dateW, dateBase, datePaint)
            } else {
                cursorY += headerHeight + (6f * u)
                val dateLayout = buildLayout(dateTimeText, datePaint, contentWidth, maxLines = 1)
                drawStaticLayout(canvas, dateLayout, contentLeft, cursorY)
                cursorY += dateLayout.height - headerHeight
            }
        }
        cursorY += headerHeight

        if (primaryAddrLayout != null) {
            cursorY += lineGap
            drawStaticLayout(canvas, primaryAddrLayout, contentLeft, cursorY)
            cursorY += primaryAddrLayout.height
        }

        if (secondaryAddrLayout != null) {
            cursorY += 4f * u
            drawStaticLayout(canvas, secondaryAddrLayout, contentLeft, cursorY)
            cursorY += secondaryAddrLayout.height
        }

        if (coordsLayout != null || detailsLayout != null) {
            cursorY += lineGap * 0.7f
            val dividerPaint = Paint().apply {
                color = COLOR_DIVIDER
                strokeWidth = max(1f, 1.5f * u)
            }
            canvas.drawLine(contentLeft, cursorY, width - padH, cursorY, dividerPaint)
            cursorY += lineGap * 0.5f
        }

        if (coordsLayout != null) {
            drawStaticLayout(canvas, coordsLayout, contentLeft, cursorY)
            cursorY += coordsLayout.height
        }

        if (detailsLayout != null) {
            cursorY += 6f * u
            drawStaticLayout(canvas, detailsLayout, contentLeft, cursorY)
            cursorY += detailsLayout.height
        }

        if (projectLayout != null) {
            cursorY += lineGap
            val pillRect = RectF(
                contentLeft,
                cursorY,
                width - padH,
                cursorY + projectLayout.height + 12f * u
            )
            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_LIGHT_GREEN }
            canvas.drawRoundRect(pillRect, 8f * u, 8f * u, pillBg)
            drawStaticLayout(canvas, projectLayout, contentLeft + 10f * u, cursorY + 6f * u)
            cursorY = pillRect.bottom
        }

        if (notesLayout != null) {
            cursorY += 6f * u
            drawStaticLayout(canvas, notesLayout, contentLeft, cursorY)
        }

        return output
    }

    private enum class SensorChipType { WIND, HUMIDITY, ALTITUDE, MAGNETIC, COMPASS, ACCURACY }
    private data class SensorChip(val type: SensorChipType, val value: String)

    private fun drawLogoBadge(canvas: Canvas, rect: RectF, logoBitmap: Bitmap?, u: Float) {
        val radius = 16f * u
        val clipPath = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)
        if (logoBitmap != null && !logoBitmap.isRecycled) {
            val src = Rect(0, 0, logoBitmap.width, logoBitmap.height)
            canvas.drawBitmap(logoBitmap, src, rect, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_PRIMARY_GREEN }
            canvas.drawRect(rect, bg)
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 5f * u
            }
            canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() * 0.25f, ring)
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() * 0.09f, dot)
        }
        canvas.restore()

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = max(1.2f, 1.8f * u)
        }
        canvas.drawRoundRect(rect, radius, radius, border)
    }

    private fun drawWeatherSunIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, u: Float) {
        val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SUN_GOLD
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, r * 0.56f, sunPaint)

        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SUN_GOLD
            strokeWidth = max(1.4f, 2.2f * u)
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0 until 8) {
            val angle = Math.toRadians(i * 45.0)
            val x1 = cx + (r * 0.72f * cos(angle)).toFloat()
            val y1 = cy + (r * 0.72f * sin(angle)).toFloat()
            val x2 = cx + (r * 1.05f * cos(angle)).toFloat()
            val y2 = cy + (r * 1.05f * sin(angle)).toFloat()
            canvas.drawLine(x1, y1, x2, y2, rayPaint)
        }
    }

    private fun drawSensorGlyph(
        canvas: Canvas,
        type: SensorChipType,
        cx: Float,
        cy: Float,
        r: Float,
        u: Float
    ) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.6f, 2.4f * u)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        when (type) {
            SensorChipType.WIND -> {
                stroke.color = COLOR_WIND_CYAN
                canvas.drawLine(cx - r * 0.85f, cy - r * 0.35f, cx + r * 0.65f, cy - r * 0.35f, stroke)
                canvas.drawLine(cx - r * 0.65f, cy, cx + r * 0.9f, cy, stroke)
                canvas.drawLine(cx - r * 0.85f, cy + r * 0.35f, cx + r * 0.45f, cy + r * 0.35f, stroke)
            }
            SensorChipType.HUMIDITY -> {
                fill.color = COLOR_HUMIDITY_BLUE
                val drop = Path().apply {
                    moveTo(cx, cy - r * 0.95f)
                    cubicTo(cx + r * 0.85f, cy + r * 0.05f, cx + r * 0.75f, cy + r * 0.9f, cx, cy + r * 0.9f)
                    cubicTo(cx - r * 0.75f, cy + r * 0.9f, cx - r * 0.85f, cy + r * 0.05f, cx, cy - r * 0.95f)
                    close()
                }
                canvas.drawPath(drop, fill)
            }
            SensorChipType.ALTITUDE -> {
                fill.color = COLOR_ALTITUDE_AMBER
                val mtn = Path().apply {
                    moveTo(cx - r * 0.95f, cy + r * 0.75f)
                    lineTo(cx - r * 0.15f, cy - r * 0.8f)
                    lineTo(cx + r * 0.25f, cy + r * 0.1f)
                    lineTo(cx + r * 0.55f, cy - r * 0.35f)
                    lineTo(cx + r * 0.95f, cy + r * 0.75f)
                    close()
                }
                canvas.drawPath(mtn, fill)
            }
            SensorChipType.MAGNETIC -> {
                stroke.color = COLOR_MAGNET_VIOLET
                val arcRect = RectF(cx - r * 0.6f, cy - r * 0.65f, cx + r * 0.6f, cy + r * 0.65f)
                canvas.drawArc(arcRect, 0f, 180f, false, stroke)
                canvas.drawLine(cx - r * 0.6f, cy - r * 0.65f, cx - r * 0.6f, cy, stroke)
                canvas.drawLine(cx + r * 0.6f, cy - r * 0.65f, cx + r * 0.6f, cy, stroke)
            }
            SensorChipType.COMPASS -> {
                stroke.color = COLOR_COMPASS_EMERALD
                canvas.drawCircle(cx, cy, r * 0.82f, stroke)
                fill.color = COLOR_COMPASS_EMERALD
                canvas.drawCircle(cx, cy, r * 0.26f, fill)
            }
            SensorChipType.ACCURACY -> {
                stroke.color = COLOR_COMPASS_EMERALD
                canvas.drawCircle(cx, cy, r * 0.65f, stroke)
                canvas.drawLine(cx, cy - r, cx, cy - r * 0.45f, stroke)
                canvas.drawLine(cx, cy + r * 0.45f, cx, cy + r, stroke)
                canvas.drawLine(cx - r, cy, cx - r * 0.45f, cy, stroke)
                canvas.drawLine(cx + r * 0.45f, cy, cx + r, cy, stroke)
            }
        }
    }

    private fun drawMapPreviewTile(
        canvas: Canvas,
        rect: RectF,
        payload: StampPayload,
        u: Float,
        cornerRadiusOverride: Float? = null,
        darkModeBorder: Boolean = false
    ) {
        val cornerRadius = cornerRadiusOverride ?: (14f * u)
        val clipPath = Path().apply {
            addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        }

        canvas.save()
        canvas.clipPath(clipPath)

        val mapBitmap = payload.mapSnapshot
        if (mapBitmap != null && !mapBitmap.isRecycled) {
            val bmpW = mapBitmap.width.toFloat()
            val bmpH = mapBitmap.height.toFloat()
            val dstW = rect.width().coerceAtLeast(1f)
            val dstH = rect.height().coerceAtLeast(1f)
            val srcAspect = bmpW / bmpH
            val dstAspect = dstW / dstH

            val srcRect = if (srcAspect > dstAspect) {
                // Source is wider than destination -> crop left/right equally around center pin
                val croppedW = (bmpH * dstAspect).toInt().coerceIn(1, mapBitmap.width)
                val left = ((mapBitmap.width - croppedW) / 2).coerceAtLeast(0)
                Rect(left, 0, left + croppedW, mapBitmap.height)
            } else {
                // Source is taller than destination -> crop top/bottom equally around center pin
                val croppedH = (bmpW / dstAspect).toInt().coerceIn(1, mapBitmap.height)
                val top = ((mapBitmap.height - croppedH) / 2).coerceAtLeast(0)
                Rect(0, top, mapBitmap.width, top + croppedH)
            }
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(mapBitmap, srcRect, rect, bitmapPaint)
        } else {
            val bgColor = 0xFF1E293B.toInt()
            val lineColor = 0xFF334155.toInt()

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
            canvas.drawRect(rect, bgPaint)

            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = lineColor
                strokeWidth = max(1f, 1.5f * u)
            }
            val steps = 4
            for (i in 1 until steps) {
                val x = rect.left + rect.width() * (i / steps.toFloat())
                val y = rect.top + rect.height() * (i / steps.toFloat())
                canvas.drawLine(x, rect.top, x, rect.bottom, gridPaint)
                canvas.drawLine(rect.left, y, rect.right, y, gridPaint)
            }

            val cx = rect.centerX()
            val cy = rect.centerY() - 8f * u
            val pinRadius = 15f * u
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x38EA4335 }
            canvas.drawCircle(cx, cy, pinRadius * 1.85f, haloPaint)

            val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEA4335.toInt() }
            canvas.drawCircle(cx, cy, pinRadius, pinPaint)

            val innerDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            canvas.drawCircle(cx, cy, pinRadius * 0.42f, innerDot)

            val stripRect = RectF(rect.left, rect.bottom - 34f * u, rect.right, rect.bottom)
            val stripBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
            canvas.drawRect(stripRect, stripBg)

            val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_SECONDARY_GREEN
                textSize = 13.5f * u
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val tileText = if (payload.latitude != null && payload.longitude != null) {
                String.format(Locale.US, "%.4f, %.4f", payload.latitude, payload.longitude)
            } else {
                "NO GPS FIX"
            }
            val base = stripRect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
            canvas.drawText(tileText, stripRect.centerX(), base, labelPaint)
        }
        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (darkModeBorder) 0x66FFFFFF else COLOR_DIVIDER
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, 2f * u)
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)
    }

    private fun buildLayout(
        text: String,
        paint: TextPaint,
        widthPx: Int,
        maxLines: Int
    ): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.08f)
            .setIncludePad(false)
            .setMaxLines(maxLines)
            .build()
    }

    private fun drawStaticLayout(canvas: Canvas, layout: StaticLayout, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }
}
