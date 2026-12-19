package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.AppDatabase
import com.example.data.location.LocationTelemetryManager

private const val TAG = "MetadataSyncWorker"
private const val UNIQUE_SYNC_WORK = "gps_camera_offline_metadata_sync"

/**
 * Retries reverse geocoding for photos captured while offline once internet returns.
 * Updates ONLY the local Room metadata database and NEVER modifies already-saved photo files.
 */
class MetadataSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val dao = AppDatabase.getInstance(applicationContext).photoDao()
        val pending = dao.getPendingSyncPhotos()
        if (pending.isEmpty()) return Result.success()

        var anyFailed = false
        for (photo in pending) {
            val lat = photo.latitude ?: continue
            val lng = photo.longitude ?: continue
            val resolved = LocationTelemetryManager.reverseGeocode(applicationContext, lat, lng)
            if (resolved != null) {
                dao.updateResolvedAddress(
                    photoId = photo.id,
                    fullAddress = resolved.fullAddress,
                    streetAddress = resolved.streetAddress,
                    city = resolved.city,
                    state = resolved.state,
                    country = resolved.country
                )
                Log.d(TAG, "Resolved offline photo #${photo.id} metadata")
            } else {
                anyFailed = true
            }
        }
        return if (anyFailed) Result.retry() else Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<MetadataSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(
                    UNIQUE_SYNC_WORK,
                    ExistingWorkPolicy.KEEP,
                    request
                )
        }
    }
}
