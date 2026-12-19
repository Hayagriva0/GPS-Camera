package com.example.stamp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "StampLogoStorage"
private const val MAX_LOGO_SIZE_PX = 256

/**
 * Stores and loads the optional user-picked stamp logo in app-private filesDir.
 * Works directly with Android Photo Picker (PickVisualMedia) with zero storage permissions.
 */
object StampLogoStorage {

    suspend fun saveCustomLogo(context: Context, sourceUri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(sourceUri)?.use { input ->
                BitmapFactory.decodeStream(input, null, boundsOpts)
            }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return@withContext null

            val maxDim = max(boundsOpts.outWidth, boundsOpts.outHeight)
            var sampleSize = 1
            while (maxDim / (sampleSize * 2) >= MAX_LOGO_SIZE_PX) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = resolver.openInputStream(sourceUri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOpts)
            } ?: return@withContext null

            val longEdge = max(decoded.width, decoded.height)
            val scaled = if (longEdge > MAX_LOGO_SIZE_PX) {
                val ratio = MAX_LOGO_SIZE_PX.toFloat() / longEdge.toFloat()
                val w = (decoded.width * ratio).roundToInt().coerceAtLeast(1)
                val h = (decoded.height * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, w, h, true).also {
                    if (it != decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val logoDir = File(context.filesDir, "stamp_logos").apply { mkdirs() }
            val outFile = File(logoDir, "custom_logo_${System.currentTimeMillis()}.png")
            // Clean up any older logo files so storage stays tidy
            logoDir.listFiles()?.forEach { existing ->
                if (existing.name != outFile.name) {
                    runCatching { existing.delete() }
                }
            }

            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            scaled.recycle()
            outFile.absolutePath
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save custom stamp logo", e)
            null
        }
    }

    private fun logoDirectory(context: Context): File = File(context.filesDir, "stamp_logos")

    suspend fun clearCustomLogo(context: Context, currentPath: String) = withContext(Dispatchers.IO) {
        val logoDir = logoDirectory(context)
        if (currentPath.isNotBlank()) {
            val candidate = File(currentPath)
            if (isPathInsideDirectory(logoDir, candidate)) {
                runCatching { candidate.delete() }
            }
        }
        if (logoDir.exists()) {
            logoDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    /**
     * Loads the user's custom logo bitmap if configured and confined inside the app's
     * private stamp_logos directory, otherwise renders the selected built-in badge preset.
     */
    fun loadStampLogoBitmap(
        context: Context,
        customLogoPath: String,
        preset: com.example.data.preferences.StampLogoPreset = com.example.data.preferences.StampLogoPreset.APP_LOGO
    ): Bitmap {
        if (customLogoPath.isNotBlank()) {
            val logoDir = logoDirectory(context)
            val file = File(customLogoPath)
            if (isPathInsideDirectory(logoDir, file) && file.exists() && file.length() > 0L) {
                val custom = BitmapFactory.decodeFile(file.absolutePath)
                if (custom != null) return custom
            }
        }
        return renderPresetBadge(context, preset)
    }

    internal fun isPathInsideDirectory(baseDir: File, candidate: File): Boolean {
        return runCatching {
            val canonicalBase = baseDir.canonicalFile
            val canonicalTarget = candidate.canonicalFile
            val basePrefix = canonicalBase.path.let { path ->
                if (path.endsWith(File.separator)) path else "$path${File.separator}"
            }
            canonicalTarget.path.startsWith(basePrefix)
        }.getOrDefault(false)
    }

    private fun renderPresetBadge(
        context: Context,
        preset: com.example.data.preferences.StampLogoPreset,
        sizePx: Int = 160
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        val radius = sizePx * 0.24f

        val clipPath = Path().apply {
            addRoundRect(rect, radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        val cx = sizePx / 2f
        val cy = sizePx / 2f

        when (preset) {
            com.example.data.preferences.StampLogoPreset.APP_LOGO -> {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEBF1FA.toInt() }
                canvas.drawRect(rect, bgPaint)
                val drawable = ContextCompat.getDrawable(context, R.drawable.ic_gps_camera_logo)
                if (drawable != null) {
                    drawable.setBounds(0, 0, sizePx, sizePx)
                    drawable.draw(canvas)
                }
            }
            com.example.data.preferences.StampLogoPreset.GPS_TARGET -> {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF059669.toInt() }
                canvas.drawRect(rect, bgPaint)
                val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.STROKE
                    strokeWidth = sizePx * 0.065f
                    strokeCap = Paint.Cap.ROUND
                }
                val r = sizePx * 0.24f
                canvas.drawCircle(cx, cy, r, ringPaint)
                val tickOuter = sizePx * 0.37f
                val tickInner = sizePx * 0.27f
                canvas.drawLine(cx, cy - tickOuter, cx, cy - tickInner, ringPaint)
                canvas.drawLine(cx, cy + tickInner, cx, cy + tickOuter, ringPaint)
                canvas.drawLine(cx - tickOuter, cy, cx - tickInner, cy, ringPaint)
                canvas.drawLine(cx + tickInner, cy, cx + tickOuter, cy, ringPaint)
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                canvas.drawCircle(cx, cy, sizePx * 0.09f, dotPaint)
            }
            com.example.data.preferences.StampLogoPreset.COMPASS -> {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F172A.toInt() }
                canvas.drawRect(rect, bgPaint)
                val outerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0x66FFFFFF
                    style = Paint.Style.STROKE
                    strokeWidth = sizePx * 0.045f
                }
                canvas.drawCircle(cx, cy, sizePx * 0.34f, outerRing)
                // North red needle
                val northPath = Path().apply {
                    moveTo(cx, cy - sizePx * 0.27f)
                    lineTo(cx - sizePx * 0.09f, cy)
                    lineTo(cx + sizePx * 0.09f, cy)
                    close()
                }
                canvas.drawPath(northPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEF4444.toInt() })
                // South crisp white needle
                val southPath = Path().apply {
                    moveTo(cx, cy + sizePx * 0.27f)
                    lineTo(cx - sizePx * 0.09f, cy)
                    lineTo(cx + sizePx * 0.09f, cy)
                    close()
                }
                canvas.drawPath(southPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
                canvas.drawCircle(cx, cy, sizePx * 0.055f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F172A.toInt() })
            }
            com.example.data.preferences.StampLogoPreset.VERIFIED -> {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F2A1D.toInt() }
                canvas.drawRect(rect, bgPaint)
                val shieldPath = Path().apply {
                    moveTo(cx, sizePx * 0.17f)
                    lineTo(sizePx * 0.76f, sizePx * 0.28f)
                    lineTo(sizePx * 0.76f, sizePx * 0.52f)
                    cubicTo(sizePx * 0.76f, sizePx * 0.69f, cx, sizePx * 0.80f, cx, sizePx * 0.84f)
                    cubicTo(cx, sizePx * 0.80f, sizePx * 0.24f, sizePx * 0.69f, sizePx * 0.24f, sizePx * 0.52f)
                    lineTo(sizePx * 0.24f, sizePx * 0.28f)
                    close()
                }
                canvas.drawPath(shieldPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF16A34A.toInt() })
                val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.STROKE
                    strokeWidth = sizePx * 0.07f
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val checkPath = Path().apply {
                    moveTo(sizePx * 0.37f, sizePx * 0.51f)
                    lineTo(sizePx * 0.46f, sizePx * 0.60f)
                    lineTo(sizePx * 0.64f, sizePx * 0.41f)
                }
                canvas.drawPath(checkPath, checkPaint)
            }
        }
        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = max(2f, sizePx * 0.02f)
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
        return bitmap
    }
}
