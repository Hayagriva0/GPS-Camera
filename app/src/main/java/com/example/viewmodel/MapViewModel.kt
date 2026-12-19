package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.PhotoEntity
import com.example.data.location.LocationTelemetryManager
import com.example.data.repository.PhotoRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn

class MapViewModel(
    photoRepository: PhotoRepository,
    locationManager: LocationTelemetryManager
) : ViewModel() {

    val geotaggedPhotos: StateFlow<List<PhotoEntity>> = photoRepository.geotaggedPhotos
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val telemetry = locationManager.telemetry

    private val _selectedPhotoId = MutableStateFlow<Long?>(null)
    val selectedPhotoId: StateFlow<Long?> = _selectedPhotoId.asStateFlow()

    fun selectPhoto(photoId: Long?) {
        if (_selectedPhotoId.value != photoId) {
            _selectedPhotoId.value = photoId
        }
    }

    class Factory(
        private val photoRepository: PhotoRepository,
        private val locationManager: LocationTelemetryManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MapViewModel(
                photoRepository = photoRepository,
                locationManager = locationManager
            ) as T
        }
    }
}
