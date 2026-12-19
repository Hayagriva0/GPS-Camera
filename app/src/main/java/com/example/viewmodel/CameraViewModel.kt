package com.example.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.PhotoEntity
import com.example.data.location.EffectiveAddressResult
import com.example.data.location.LiveTelemetryState
import com.example.data.location.LocationTelemetryManager
import com.example.data.location.SavedAddressResolver
import com.example.data.maps.StaticMapSnapshotProvider
import com.example.data.preferences.CameraLensPref
import com.example.data.preferences.FlashPref
import com.example.data.preferences.PreferencesRepository
import com.example.data.preferences.StampLogoPreset
import com.example.data.preferences.UserPreferences
import com.example.data.repository.PhotoRepository
import com.example.data.repository.SavedAddressRepository
import com.example.data.weather.WeatherRepository
import com.example.data.weather.WeatherSnapshot
import com.example.stamp.GpsStampCompositor
import com.example.stamp.StampPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "CameraViewModel"

data class CameraUiState(
    val lens: CameraLensPref = CameraLensPref.REAR,
    val flashMode: FlashPref = FlashPref.AUTO,
    val hasFlashUnit: Boolean = true,
    val zoomRatio: Float = 1.0f,
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 5.0f,
    val exposureIndex: Int = 0,
    val minExposureIndex: Int = 0,
    val maxExposureIndex: Int = 0,
    val showGridLines: Boolean = false,
    val isCapturing: Boolean = false,
    val showShutterFlash: Boolean = false,
    val liveWeather: WeatherSnapshot? = null,
    val liveMapSnapshot: Bitmap? = null,
    val isLoadingMapSnapshot: Boolean = false,
    val latestPhoto: PhotoEntity? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val cameraUnavailableMessage: String? = null
)

class CameraViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val locationManager: LocationTelemetryManager,
    private val weatherRepository: WeatherRepository,
    private val mapSnapshotProvider: StaticMapSnapshotProvider,
    private val photoRepository: PhotoRepository,
    private val savedAddressRepository: SavedAddressRepository,
    private val logoLoader: (String, StampLogoPreset) -> Bitmap? = { _, _ -> null }
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UserPreferences()
        )

    val effectiveAddressState: StateFlow<EffectiveAddressResult> = combine(
        locationManager.telemetry,
        savedAddressRepository.allSavedAddresses,
        preferencesRepository.preferencesFlow
    ) { rawTelemetry, savedList, prefs ->
        SavedAddressResolver.resolveEffectiveAddress(
            liveLat = rawTelemetry.latitude,
            liveLng = rawTelemetry.longitude,
            liveAddress = rawTelemetry.address,
            savedAddresses = savedList,
            autoApplyWithinRadius = prefs.autoApplySavedAddress,
            manualOverrideId = prefs.activeCustomAddressId
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = EffectiveAddressResult(resolvedAddress = null)
    )

    val telemetry: StateFlow<LiveTelemetryState> = combine(
        locationManager.telemetry,
        effectiveAddressState
    ) { raw, effective ->
        if (effective.resolvedAddress != null && effective.resolvedAddress != raw.address) {
            raw.copy(address = effective.resolvedAddress)
        } else {
            raw
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = locationManager.telemetry.value
    )

    val photoCount: StateFlow<Int> = photoRepository.photoCount
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = 0
        )

    val pendingSyncCount: StateFlow<Int> = photoRepository.pendingSyncCount
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = 0
        )

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var appliedInitialPrefs = false
    private var pendingShutterTimestampMillis: Long? = null

    init {
        viewModelScope.launch {
            preferencesRepository.preferencesFlow.collectLatest { prefs ->
                locationManager.setAutoLocationEnabled(prefs.autoLocationEnabled)
                _uiState.update { state ->
                    if (!appliedInitialPrefs) {
                        appliedInitialPrefs = true
                        state.copy(
                            lens = prefs.defaultLens,
                            flashMode = prefs.flashMode,
                            zoomRatio = prefs.defaultZoom,
                            showGridLines = prefs.showGridLines
                        )
                    } else {
                        state.copy(
                            showGridLines = prefs.showGridLines
                        )
                    }
                }
            }
        }

        viewModelScope.launch {
            photoRepository.allPhotos.collectLatest { photos ->
                _uiState.update { it.copy(latestPhoto = photos.firstOrNull()) }
            }
        }

        // Automatically fetch real Open-Meteo weather when valid coordinates appear
        viewModelScope.launch {
            locationManager.telemetry
                .map { Triple(it.latitude, it.longitude, it.isOnline) }
                .distinctUntilChanged { old, new ->
                    val sameOnline = old.third == new.third
                    val sameLat = old.first != null && new.first != null &&
                        kotlin.math.abs(old.first!! - new.first!!) < 0.01
                    val sameLng = old.second != null && new.second != null &&
                        kotlin.math.abs(old.second!! - new.second!!) < 0.01
                    sameOnline && sameLat && sameLng
                }
                .collectLatest { (lat, lng, isOnline) ->
                    if (lat != null && lng != null) {
                        val weather = weatherRepository.getWeather(lat, lng, isOnline)
                        _uiState.update { it.copy(liveWeather = weather) }
                    } else {
                        _uiState.update { it.copy(liveWeather = null) }
                    }
                }
        }

        // Automatically fetch real satellite/street map preview whenever coordinates or map style change
        viewModelScope.launch {
            data class MapRequestKey(
                val lat: Double?,
                val lng: Double?,
                val isOnline: Boolean,
                val mapTypeParam: String,
                val showMap: Boolean
            )
            combine(
                locationManager.telemetry,
                preferencesRepository.preferencesFlow
                    .map { it.stampMapType.staticMapParam to it.stampShowMap }
                    .distinctUntilChanged()
            ) { telemetry, (mapTypeParam, showMap) ->
                MapRequestKey(
                    lat = telemetry.latitude,
                    lng = telemetry.longitude,
                    isOnline = telemetry.isOnline,
                    mapTypeParam = mapTypeParam,
                    showMap = showMap
                )
            }
                .distinctUntilChanged { old, new ->
                    val sameFlags = old.isOnline == new.isOnline &&
                        old.mapTypeParam == new.mapTypeParam &&
                        old.showMap == new.showMap
                    val sameCoords = if (old.lat == null && new.lat == null && old.lng == null && new.lng == null) {
                        true
                    } else if (old.lat != null && new.lat != null && old.lng != null && new.lng != null) {
                        kotlin.math.abs(old.lat - new.lat) < 0.0002 &&
                            kotlin.math.abs(old.lng - new.lng) < 0.0002
                    } else {
                        false
                    }
                    sameFlags && sameCoords
                }
                .collectLatest { req ->
                    if (!req.showMap || req.lat == null || req.lng == null) {
                        _uiState.update { it.copy(liveMapSnapshot = null, isLoadingMapSnapshot = false) }
                        return@collectLatest
                    }
                    _uiState.update { it.copy(isLoadingMapSnapshot = true) }
                    val snapshot = mapSnapshotProvider.getMapSnapshot(
                        latitude = req.lat,
                        longitude = req.lng,
                        isOnline = req.isOnline,
                        mapTypeParam = req.mapTypeParam,
                        outputWidthPx = 420,
                        outputHeightPx = 420,
                        zoom = 17
                    )
                    _uiState.update { state ->
                        state.copy(
                            liveMapSnapshot = snapshot ?: state.liveMapSnapshot,
                            isLoadingMapSnapshot = false
                        )
                    }
                }
        }
    }

    fun startTelemetry() {
        locationManager.startTracking()
    }

    fun stopTelemetry() {
        locationManager.stopTracking()
    }

    fun refreshLocationState() {
        locationManager.refreshPermissionsAndStart()
    }

    fun requestFreshLocation() {
        locationManager.requestFreshFix()
    }

    fun markInitialPermissionsAsked() {
        viewModelScope.launch {
            preferencesRepository.update { it.copy(initialPermissionPromptShown = true) }
        }
    }

    fun updateCameraHardwareCapabilities(
        hasFlash: Boolean,
        minZoom: Float,
        maxZoom: Float,
        minExposure: Int,
        maxExposure: Int
    ) {
        _uiState.update { state ->
            state.copy(
                hasFlashUnit = hasFlash,
                minZoomRatio = minZoom,
                maxZoomRatio = maxZoom.coerceAtLeast(minZoom),
                zoomRatio = state.zoomRatio.coerceIn(minZoom, maxZoom.coerceAtLeast(minZoom)),
                minExposureIndex = minExposure,
                maxExposureIndex = maxExposure,
                exposureIndex = state.exposureIndex.coerceIn(minExposure, maxExposure),
                cameraUnavailableMessage = null
            )
        }
    }

    fun reportCameraUnavailable(message: String) {
        _uiState.update { it.copy(cameraUnavailableMessage = message) }
    }

    fun toggleLens() {
        _uiState.update { state ->
            val nextLens = if (state.lens == CameraLensPref.REAR) {
                CameraLensPref.FRONT
            } else {
                CameraLensPref.REAR
            }
            state.copy(lens = nextLens, exposureIndex = 0)
        }
    }

    fun cycleFlashMode() {
        val state = _uiState.value
        if (!state.hasFlashUnit) {
            _uiState.update { it.copy(statusMessage = "Flash is not available on this camera.") }
            return
        }
        val next = when (state.flashMode) {
            FlashPref.AUTO -> FlashPref.ON
            FlashPref.ON -> FlashPref.OFF
            FlashPref.OFF -> FlashPref.AUTO
        }
        _uiState.update { it.copy(flashMode = next) }
        viewModelScope.launch {
            preferencesRepository.update { it.copy(flashMode = next) }
        }
    }

    fun setZoomRatio(ratio: Float) {
        _uiState.update { state ->
            state.copy(zoomRatio = ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio))
        }
    }

    fun setExposureIndex(index: Int) {
        _uiState.update { state ->
            state.copy(exposureIndex = index.coerceIn(state.minExposureIndex, state.maxExposureIndex))
        }
    }

    fun toggleGridLines() {
        val next = !_uiState.value.showGridLines
        _uiState.update { it.copy(showGridLines = next) }
        viewModelScope.launch {
            preferencesRepository.update { it.copy(showGridLines = next) }
        }
    }

    fun clearTransientMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun onCaptureStarted() {
        pendingShutterTimestampMillis = System.currentTimeMillis()
        _uiState.update {
            it.copy(
                isCapturing = true,
                showShutterFlash = true,
                errorMessage = null
            )
        }
    }

    fun clearShutterFlash() {
        _uiState.update { it.copy(showShutterFlash = false) }
    }

    fun onCaptureFailed(message: String) {
        pendingShutterTimestampMillis = null
        _uiState.update {
            it.copy(
                isCapturing = false,
                showShutterFlash = false,
                errorMessage = message
            )
        }
    }

    /**
     * Full automatic off-main-thread pipeline:
     * Decode + orient captured JPEG -> resolve best telemetry/weather/map tile ->
     * composite active GPS card -> save single stamped JPEG to MediaStore ->
     * insert metadata into Room -> schedule offline sync if needed.
     */
    fun processCapturedImage(
        jpegBytes: ByteArray,
        rotationDegrees: Int,
        isFrontLens: Boolean
    ) {
        val capturedAtMillis = pendingShutterTimestampMillis ?: System.currentTimeMillis()
        pendingShutterTimestampMillis = null
        viewModelScope.launch {
            val prefs = preferences.value
            val snapshotTelemetry = locationManager.telemetry.value

            try {
                val savedRecord = withContext(Dispatchers.Default) {
                    val baseBitmap = GpsStampCompositor.decodeAndOrientBitmap(
                        jpegBytes = jpegBytes,
                        rotationDegrees = rotationDegrees,
                        mirrorHorizontally = isFrontLens,
                        maxLongEdgePx = prefs.photoQuality.maxLongEdgePx
                    )

                    val lat = snapshotTelemetry.latitude
                    val lng = snapshotTelemetry.longitude
                    val isOnline = snapshotTelemetry.isOnline

                    // Fetch real weather & Static Map tile (or cached versions) when coordinates exist
                    val weather = if (lat != null && lng != null) {
                        _uiState.value.liveWeather ?: weatherRepository.getWeather(lat, lng, isOnline)
                    } else {
                        null
                    }

                    val mapTile = if (prefs.stampShowMap && lat != null && lng != null) {
                        mapSnapshotProvider.getMapSnapshot(
                            latitude = lat,
                            longitude = lng,
                            isOnline = isOnline,
                            mapTypeParam = prefs.stampMapType.staticMapParam,
                            outputWidthPx = 420,
                            outputHeightPx = 420,
                            zoom = 17
                        ) ?: _uiState.value.liveMapSnapshot
                    } else {
                        null
                    }

                    val logoBitmap = if (prefs.stampShowLogo) {
                        runCatching { logoLoader(prefs.customLogoPath, prefs.stampLogoPreset) }.getOrNull()
                    } else {
                        null
                    }

                    val liveResolvedAddress = snapshotTelemetry.address
                        ?: if (lat != null && lng != null && isOnline) {
                            locationManager.resolveAddressNow(lat, lng, timeoutMs = 2_500L)
                        } else {
                            null
                        }

                    val savedAddresses = savedAddressRepository.getAll()
                    val effectiveResult = SavedAddressResolver.resolveEffectiveAddress(
                        liveLat = lat,
                        liveLng = lng,
                        liveAddress = liveResolvedAddress,
                        savedAddresses = savedAddresses,
                        autoApplyWithinRadius = prefs.autoApplySavedAddress,
                        manualOverrideId = prefs.activeCustomAddressId
                    )
                    val address = effectiveResult.resolvedAddress

                    val cityStateCountry = listOfNotNull(
                        address?.city?.takeIf { it.isNotBlank() },
                        address?.state?.takeIf { it.isNotBlank() },
                        address?.country?.takeIf { it.isNotBlank() }
                    ).joinToString(", ").ifBlank { null }

                    val shortAddress = listOfNotNull(
                        address?.city?.takeIf { it.isNotBlank() },
                        address?.country?.takeIf { it.isNotBlank() }
                    ).joinToString(", ").ifBlank { cityStateCountry ?: address?.streetAddress }

                    val payload = StampPayload(
                        capturedAtMillis = capturedAtMillis,
                        latitude = lat,
                        longitude = lng,
                        accuracyMeters = snapshotTelemetry.accuracyMeters,
                        altitudeMeters = snapshotTelemetry.altitudeMeters,
                        compassDegrees = snapshotTelemetry.compassDegrees,
                        streetAddress = address?.streetAddress,
                        cityStateCountry = cityStateCountry,
                        fullAddress = address?.fullAddress,
                        weatherCondition = weather?.condition,
                        temperatureCelsius = weather?.temperatureCelsius,
                        isOffline = !isOnline,
                        locationQualityLabel = snapshotTelemetry.status.name,
                        mapSnapshot = mapTile,
                        shortAddress = shortAddress,
                        windSpeedKmh = weather?.windSpeedKmh,
                        humidityPercent = weather?.humidityPercent,
                        magneticFieldMicroTesla = snapshotTelemetry.magneticFieldMicroTesla,
                        photoNumber = if (prefs.stampShowNumbering) prefs.photoSequenceNumber else null,
                        logoBitmap = logoBitmap,
                        mapType = prefs.stampMapType
                    )

                    val stampedBitmap = GpsStampCompositor.compositeStamp(
                        sourceBitmap = baseBitmap,
                        payload = payload,
                        preferences = prefs
                    )
                    if (stampedBitmap != baseBitmap) {
                        baseBitmap.recycle()
                    }
                    logoBitmap?.recycle()

                    val needsAddressSync = lat != null && lng != null && address == null
                    val metadata = PhotoEntity(
                        mediaStoreUri = "",
                        fileName = "",
                        capturedAtMillis = capturedAtMillis,
                        latitude = lat,
                        longitude = lng,
                        accuracyMeters = snapshotTelemetry.accuracyMeters,
                        altitudeMeters = snapshotTelemetry.altitudeMeters,
                        compassDegrees = snapshotTelemetry.compassDegrees,
                        compassCardinal = snapshotTelemetry.compassCardinal,
                        fullAddress = address?.fullAddress,
                        streetAddress = address?.streetAddress,
                        city = address?.city,
                        state = address?.state,
                        country = address?.country,
                        weatherCondition = weather?.condition,
                        weatherCode = weather?.weatherCode,
                        temperatureCelsius = weather?.temperatureCelsius,
                        projectName = prefs.projectName.trim().takeIf { prefs.stampShowProjectDetails && it.isNotEmpty() },
                        siteName = prefs.siteName.trim().takeIf { prefs.stampShowProjectDetails && it.isNotEmpty() },
                        customNotes = prefs.customNotes.trim().takeIf { prefs.stampShowCustomNotes && it.isNotEmpty() },
                        isOfflineCapture = !isOnline,
                        needsAddressSync = needsAddressSync,
                        locationQuality = snapshotTelemetry.status.name
                    )

                    try {
                        photoRepository.saveStampedPhotoAndRecord(
                            stampedBitmap = stampedBitmap,
                            metadata = metadata,
                            jpegQuality = prefs.photoQuality.jpegQuality,
                            useAutoTimezone = prefs.useAutoTimezone
                        )
                    } finally {
                        stampedBitmap.recycle()
                    }
                }

                if (prefs.stampShowNumbering) {
                    preferencesRepository.update { current ->
                        current.copy(photoSequenceNumber = current.photoSequenceNumber + 1)
                    }
                }

                val notice = when {
                    !savedRecord.hasCoordinates -> "Saved photo (GPS unavailable)"
                    savedRecord.isOfflineCapture -> "Saved offline — address will sync when online"
                    else -> "GPS-stamped photo saved"
                }

                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        showShutterFlash = false,
                        latestPhoto = savedRecord,
                        statusMessage = notice
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to stamp or save photo", e)
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        showShutterFlash = false,
                        errorMessage = e.localizedMessage ?: "Failed to save stamped photograph."
                    )
                }
            }
        }
    }

    class Factory(
        private val preferencesRepository: PreferencesRepository,
        private val locationManager: LocationTelemetryManager,
        private val weatherRepository: WeatherRepository,
        private val mapSnapshotProvider: StaticMapSnapshotProvider,
        private val photoRepository: PhotoRepository,
        private val savedAddressRepository: SavedAddressRepository,
        private val logoLoader: (String, StampLogoPreset) -> Bitmap? = { _, _ -> null }
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CameraViewModel(
                preferencesRepository = preferencesRepository,
                locationManager = locationManager,
                weatherRepository = weatherRepository,
                mapSnapshotProvider = mapSnapshotProvider,
                photoRepository = photoRepository,
                savedAddressRepository = savedAddressRepository,
                logoLoader = logoLoader
            ) as T
        }
    }
}
