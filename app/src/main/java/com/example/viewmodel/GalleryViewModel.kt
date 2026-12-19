package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.PhotoEntity
import com.example.data.repository.PhotoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GalleryViewModel(
    private val photoRepository: PhotoRepository
) : ViewModel() {

    val photos: StateFlow<List<PhotoEntity>> = photoRepository.allPhotos
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    fun observePhoto(photoId: Long): Flow<PhotoEntity?> = photoRepository.observePhoto(photoId)

    fun deletePhoto(photo: PhotoEntity, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            photoRepository.deletePhoto(photo)
            onDeleted()
        }
    }

    class Factory(
        private val photoRepository: PhotoRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GalleryViewModel(photoRepository = photoRepository) as T
        }
    }
}
