package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_addresses")
data class SavedAddressEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val label: String,
    val streetAddress: String,
    val city: String,
    val state: String,
    val country: String,
    val fullAddress: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int = 25,
    val updatedAtMillis: Long = System.currentTimeMillis()
)
