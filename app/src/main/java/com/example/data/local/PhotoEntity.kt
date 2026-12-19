package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "gps_photos")
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val mediaStoreUri: String,
    val fileName: String,
    val capturedAtMillis: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val altitudeMeters: Double? = null,
    val compassDegrees: Float? = null,
    val compassCardinal: String? = null,
    val fullAddress: String? = null,
    val streetAddress: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val weatherCondition: String? = null,
    val weatherCode: Int? = null,
    val temperatureCelsius: Double? = null,
    val projectName: String? = null,
    val siteName: String? = null,
    val customNotes: String? = null,
    val isOfflineCapture: Boolean = false,
    val needsAddressSync: Boolean = false,
    val locationQuality: String = "UNAVAILABLE",
    val imageWidth: Int = 0,
    val imageHeight: Int = 0
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null

    val cityStateCountry: String
        get() = listOfNotNull(
            city?.takeIf { it.isNotBlank() },
            state?.takeIf { it.isNotBlank() },
            country?.takeIf { it.isNotBlank() }
        ).joinToString(", ")
}
