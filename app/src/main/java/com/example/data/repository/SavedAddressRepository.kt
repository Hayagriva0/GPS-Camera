package com.example.data.repository

import com.example.data.local.SavedAddressDao
import com.example.data.local.SavedAddressEntity
import com.example.data.location.SavedAddressResolver
import com.example.data.preferences.PreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class SavedAddressRepository(
    private val savedAddressDao: SavedAddressDao,
    private val preferencesRepository: PreferencesRepository
) {
    val allSavedAddresses: Flow<List<SavedAddressEntity>> = savedAddressDao.observeAll()

    suspend fun getById(id: Long): SavedAddressEntity? = savedAddressDao.getById(id)

    suspend fun getAll(): List<SavedAddressEntity> = savedAddressDao.getAll()

    suspend fun saveAddress(
        id: Long? = null,
        label: String,
        streetAddress: String,
        city: String,
        state: String,
        country: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
        activateImmediately: Boolean = true
    ): Long {
        val cleanLabel = label.trim().ifBlank {
            streetAddress.trim().ifBlank {
                city.trim().ifBlank { "Saved Address" }
            }
        }
        val cleanStreet = streetAddress.trim()
        val cleanCity = city.trim()
        val cleanState = state.trim()
        val cleanCountry = country.trim()
        val formattedFull = SavedAddressResolver.formatFullAddress(
            streetAddress = cleanStreet,
            city = cleanCity,
            state = cleanState,
            country = cleanCountry
        ).ifBlank { cleanLabel }

        val entity = SavedAddressEntity(
            id = id ?: 0L,
            label = cleanLabel,
            streetAddress = cleanStreet,
            city = cleanCity,
            state = cleanState,
            country = cleanCountry,
            fullAddress = formattedFull,
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters.coerceIn(25, 1000),
            updatedAtMillis = System.currentTimeMillis()
        )
        val savedId = savedAddressDao.insertOrUpdate(entity)
        if (activateImmediately) {
            preferencesRepository.update { it.copy(activeCustomAddressId = savedId) }
        }
        return savedId
    }

    suspend fun deleteAddress(id: Long) {
        savedAddressDao.deleteById(id)
        val currentActive = preferencesRepository.preferencesFlow.first().activeCustomAddressId
        if (currentActive == id) {
            preferencesRepository.update { it.copy(activeCustomAddressId = null) }
        }
    }

    suspend fun setManualOverride(id: Long?) {
        preferencesRepository.update { it.copy(activeCustomAddressId = id) }
    }

    suspend fun setAutoApplyWithinRadius(enabled: Boolean) {
        preferencesRepository.update { it.copy(autoApplySavedAddress = enabled) }
    }
}
