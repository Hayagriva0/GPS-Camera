package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import com.example.data.local.PhotoDao
import com.example.data.local.PhotoEntity
import com.example.data.storage.MediaStorePhotoSaver
import com.example.data.sync.MetadataSyncWorker
import kotlinx.coroutines.flow.Flow

class PhotoRepository(
    private val context: Context,
    private val photoDao: PhotoDao,
    private val mediaStorePhotoSaver: MediaStorePhotoSaver
) {
    val allPhotos: Flow<List<PhotoEntity>> = photoDao.observeAllPhotos()
    val geotaggedPhotos: Flow<List<PhotoEntity>> = photoDao.observeGeotaggedPhotos()
    val photoCount: Flow<Int> = photoDao.observePhotoCount()
    val pendingSyncCount: Flow<Int> = photoDao.observePendingSyncCount()

    fun observePhoto(id: Long): Flow<PhotoEntity?> = photoDao.observePhotoById(id)

    suspend fun getPhoto(id: Long): PhotoEntity? = photoDao.getPhotoById(id)

    suspend fun saveStampedPhotoAndRecord(
        stampedBitmap: Bitmap,
        metadata: PhotoEntity,
        jpegQuality: Int,
        useAutoTimezone: Boolean = true
    ): PhotoEntity {
        val saved = mediaStorePhotoSaver.saveStampedPhoto(
            bitmap = stampedBitmap,
            capturedAtMillis = metadata.capturedAtMillis,
            jpegQuality = jpegQuality,
            latitude = metadata.latitude,
            longitude = metadata.longitude,
            altitudeMeters = metadata.altitudeMeters,
            useAutoTimezone = useAutoTimezone
        )
        val record = metadata.copy(
            mediaStoreUri = saved.uri.toString(),
            fileName = saved.fileName,
            imageWidth = saved.width,
            imageHeight = saved.height
        )
        val insertedId = photoDao.insertPhoto(record)
        if (record.needsAddressSync && record.hasCoordinates) {
            MetadataSyncWorker.enqueue(context)
        }
        return record.copy(id = insertedId)
    }

    suspend fun deletePhoto(photo: PhotoEntity) {
        mediaStorePhotoSaver.deletePhotoFromMediaStore(photo.mediaStoreUri)
        photoDao.deletePhotoById(photo.id)
    }

    fun triggerPendingSync() {
        MetadataSyncWorker.enqueue(context)
    }
}
