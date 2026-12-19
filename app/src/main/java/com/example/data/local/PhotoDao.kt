package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {
    @Query("SELECT * FROM gps_photos ORDER BY capturedAtMillis DESC")
    fun observeAllPhotos(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM gps_photos WHERE latitude IS NOT NULL AND longitude IS NOT NULL ORDER BY capturedAtMillis DESC")
    fun observeGeotaggedPhotos(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM gps_photos WHERE id = :id LIMIT 1")
    fun observePhotoById(id: Long): Flow<PhotoEntity?>

    @Query("SELECT * FROM gps_photos WHERE id = :id LIMIT 1")
    suspend fun getPhotoById(id: Long): PhotoEntity?

    @Query("SELECT * FROM gps_photos WHERE needsAddressSync = 1 AND latitude IS NOT NULL AND longitude IS NOT NULL")
    suspend fun getPendingSyncPhotos(): List<PhotoEntity>

    @Query("SELECT COUNT(*) FROM gps_photos")
    fun observePhotoCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM gps_photos WHERE needsAddressSync = 1")
    fun observePendingSyncCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPhoto(photo: PhotoEntity): Long

    @Query(
        """
        UPDATE gps_photos
        SET fullAddress = :fullAddress,
            streetAddress = :streetAddress,
            city = :city,
            state = :state,
            country = :country,
            needsAddressSync = 0
        WHERE id = :photoId
        """
    )
    suspend fun updateResolvedAddress(
        photoId: Long,
        fullAddress: String?,
        streetAddress: String?,
        city: String?,
        state: String?,
        country: String?
    )

    @Query("DELETE FROM gps_photos WHERE id = :photoId")
    suspend fun deletePhotoById(photoId: Long)
}
