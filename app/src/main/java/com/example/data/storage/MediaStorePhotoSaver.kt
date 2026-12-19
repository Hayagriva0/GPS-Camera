package com.example.data.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.example.util.TelemetryFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "MediaStorePhotoSaver"
private const val ALBUM_NAME = "GPS Camera"

data class SavedPhotoResult(
    val uri: Uri,
    val fileName: String,
    val width: Int,
    val height: Int
)

class MediaStorePhotoSaver(private val context: Context) {

    suspend fun saveStampedPhoto(
        bitmap: Bitmap,
        capturedAtMillis: Long,
        jpegQuality: Int,
        latitude: Double? = null,
        longitude: Double? = null,
        altitudeMeters: Double? = null,
        useAutoTimezone: Boolean = true
    ): SavedPhotoResult = withContext(Dispatchers.IO) {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
            .format(Date(capturedAtMillis))
        val fileName = "GPSCAM_$timestamp.jpg"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_TAKEN, capturedAtMillis)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val uri = resolver.insert(collection, values)
            ?: throw IOException("Could not create MediaStore entry for $fileName")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(70, 98), out)
                if (!ok) throw IOException("Failed to compress stamped JPEG bitmap")
            } ?: throw IOException("Could not open MediaStore output stream")

            // Write genuine EXIF 2.31 timestamp, timezone offset, and GPS metadata tags
            runCatching {
                resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                    val exif = ExifInterface(pfd.fileDescriptor)
                    val exifDateTime = TelemetryFormatter.formatExifDateTime(
                        epochMillis = capturedAtMillis,
                        useAutoTimezone = useAutoTimezone
                    )
                    val exifOffset = TelemetryFormatter.formatExifOffsetTime(
                        epochMillis = capturedAtMillis,
                        useAutoTimezone = useAutoTimezone
                    )
                    exif.setAttribute(ExifInterface.TAG_DATETIME, exifDateTime)
                    exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifDateTime)
                    exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, exifDateTime)
                    exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, exifOffset)
                    exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, exifOffset)
                    exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, exifOffset)

                    if (latitude != null && longitude != null) {
                        exif.setLatLong(latitude, longitude)
                        exif.setAttribute(
                            ExifInterface.TAG_GPS_DATESTAMP,
                            TelemetryFormatter.formatExifGpsDateStampUtc(capturedAtMillis)
                        )
                        exif.setAttribute(
                            ExifInterface.TAG_GPS_TIMESTAMP,
                            TelemetryFormatter.formatExifGpsTimeStampUtc(capturedAtMillis)
                        )
                        if (altitudeMeters != null && !altitudeMeters.isNaN()) {
                            exif.setAltitude(altitudeMeters)
                        }
                    }
                    exif.saveAttributes()
                }
            }.onFailure {
                Log.w(TAG, "Optional EXIF metadata write skipped", it)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val publishValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, publishValues, null, null)
            }

            SavedPhotoResult(
                uri = uri,
                fileName = fileName,
                width = bitmap.width,
                height = bitmap.height
            )
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    suspend fun deletePhotoFromMediaStore(uriString: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val uri = Uri.parse(uriString)
            context.contentResolver.delete(uri, null, null) >= 0
        } catch (e: Exception) {
            Log.w(TAG, "Failed to delete photo from MediaStore", e)
            false
        }
    }

    companion object {
        fun buildShareIntent(uriString: String, caption: String? = null): Intent {
            val uri = Uri.parse(uriString)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                if (!caption.isNullOrBlank()) {
                    putExtra(Intent.EXTRA_TEXT, caption)
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            return Intent.createChooser(sendIntent, "Share GPS Photo")
        }
    }
}
