package com.example.di

import android.content.Context
import com.example.data.local.AppDatabase
import com.example.data.location.LocationTelemetryManager
import com.example.data.maps.AreaSearchRepository
import com.example.data.maps.StaticMapSnapshotProvider
import com.example.data.preferences.PreferencesRepository
import com.example.data.repository.PhotoRepository
import com.example.data.repository.SavedAddressRepository
import com.example.data.storage.MediaStorePhotoSaver
import com.example.data.weather.WeatherRepository

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.getInstance(appContext) }
    val preferencesRepository: PreferencesRepository by lazy { PreferencesRepository(appContext) }
    val locationTelemetryManager: LocationTelemetryManager by lazy { LocationTelemetryManager(appContext) }
    val weatherRepository: WeatherRepository by lazy { WeatherRepository() }
    val staticMapSnapshotProvider: StaticMapSnapshotProvider by lazy { StaticMapSnapshotProvider(appContext) }
    val areaSearchRepository: AreaSearchRepository by lazy { AreaSearchRepository(appContext) }
    val mediaStorePhotoSaver: MediaStorePhotoSaver by lazy { MediaStorePhotoSaver(appContext) }
    val photoRepository: PhotoRepository by lazy {
        PhotoRepository(
            context = appContext,
            photoDao = database.photoDao(),
            mediaStorePhotoSaver = mediaStorePhotoSaver
        )
    }
    val savedAddressRepository: SavedAddressRepository by lazy {
        SavedAddressRepository(
            savedAddressDao = database.savedAddressDao(),
            preferencesRepository = preferencesRepository
        )
    }
}
