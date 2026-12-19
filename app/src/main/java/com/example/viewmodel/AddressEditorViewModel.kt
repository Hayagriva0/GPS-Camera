package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.SavedAddressEntity
import com.example.data.location.LocationTelemetryManager
import com.example.data.maps.AreaSearchRepository
import com.example.data.maps.AreaSearchResult
import com.example.data.preferences.PreferencesRepository
import com.example.data.preferences.StampMapType
import com.example.data.repository.SavedAddressRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditAddressUiState(
    val editingId: Long? = null,
    val latitude: Double = 22.918279,
    val longitude: Double = 83.789715,
    val zoom: Int = 16,
    val mapStyle: StampMapType = StampMapType.HYBRID,
    val addressName: String = "",
    val streetAddress: String = "",
    val city: String = "",
    val state: String = "",
    val country: String = "",
    val radiusMeters: Int = 25,
    val searchQuery: String = "",
    val searchResults: List<AreaSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val isReverseGeocoding: Boolean = false,
    val isSaving: Boolean = false
)

class AddressEditorViewModel(
    private val savedAddressRepository: SavedAddressRepository,
    private val areaSearchRepository: AreaSearchRepository,
    private val locationManager: LocationTelemetryManager,
    preferencesRepository: PreferencesRepository
) : ViewModel() {

    companion object {
        val RADIUS_STEPS: List<Int> = listOf(25, 50, 75, 100, 150, 200, 300, 400, 500, 750, 1000)
    }

    val savedAddresses: StateFlow<List<SavedAddressEntity>> = savedAddressRepository.allSavedAddresses
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _editorState = MutableStateFlow(EditAddressUiState())
    val editorState: StateFlow<EditAddressUiState> = _editorState.asStateFlow()

    private val latestPreferences = preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = com.example.data.preferences.UserPreferences()
        )

    private var loadEditorJob: Job? = null
    private var reverseGeocodeJob: Job? = null
    private var searchJob: Job? = null

    fun prepareEditor(addressId: Long?) {
        loadEditorJob?.cancel()
        reverseGeocodeJob?.cancel()
        searchJob?.cancel()
        val live = locationManager.telemetry.value
        val defaultStyle = latestPreferences.value.stampMapType

        if (addressId != null && addressId > 0L) {
            loadEditorJob = viewModelScope.launch {
                val existing = savedAddressRepository.getById(addressId)
                if (existing != null) {
                    _editorState.value = EditAddressUiState(
                        editingId = existing.id,
                        latitude = existing.latitude,
                        longitude = existing.longitude,
                        zoom = 17,
                        mapStyle = defaultStyle,
                        addressName = existing.label,
                        streetAddress = existing.streetAddress,
                        city = existing.city,
                        state = existing.state,
                        country = existing.country,
                        radiusMeters = existing.radiusMeters.coerceIn(25, 1000)
                    )
                    return@launch
                }
                initNewFromTelemetry(live, defaultStyle)
            }
        } else {
            initNewFromTelemetry(live, defaultStyle)
        }
    }

    private fun initNewFromTelemetry(
        live: com.example.data.location.LiveTelemetryState,
        defaultStyle: StampMapType
    ) {
        val lat = live.latitude ?: 22.918279
        val lng = live.longitude ?: 83.789715
        val initialZoom = if (live.hasCoordinates) 17 else 5
        val addr = live.address

        _editorState.value = EditAddressUiState(
            editingId = null,
            latitude = lat,
            longitude = lng,
            zoom = initialZoom,
            mapStyle = defaultStyle,
            addressName = "",
            streetAddress = addr?.streetAddress.orEmpty(),
            city = addr?.city.orEmpty(),
            state = addr?.state.orEmpty(),
            country = addr?.country.orEmpty(),
            radiusMeters = 25
        )

        if (live.hasCoordinates && addr == null) {
            scheduleReverseGeocode(lat, lng, debounceMs = 150L)
        }
    }

    fun onMapCenterMoved(latitude: Double, longitude: Double, zoom: Int) {
        _editorState.update { state ->
            state.copy(
                latitude = latitude,
                longitude = longitude,
                zoom = zoom.coerceIn(3, 18)
            )
        }
        scheduleReverseGeocode(latitude, longitude, debounceMs = 550L)
    }

    fun onRecenterMyLocation(): Boolean {
        val live = locationManager.telemetry.value
        val lat = live.latitude
        val lng = live.longitude
        if (lat == null || lng == null) {
            locationManager.requestFreshFix()
            return false
        }
        _editorState.update { state ->
            state.copy(
                latitude = lat,
                longitude = lng,
                zoom = state.zoom.coerceAtLeast(16)
            )
        }
        scheduleReverseGeocode(lat, lng, debounceMs = 120L)
        return true
    }

    fun cycleMapStyle() {
        val next = when (_editorState.value.mapStyle) {
            StampMapType.HYBRID -> StampMapType.SATELLITE
            StampMapType.SATELLITE -> StampMapType.HYBRID
        }
        _editorState.update { it.copy(mapStyle = next) }
    }

    fun setZoom(zoom: Int) {
        _editorState.update { it.copy(zoom = zoom.coerceIn(3, 18)) }
    }

    fun onSearchQueryChanged(query: String) {
        _editorState.update {
            it.copy(
                searchQuery = query,
                searchResults = if (query.trim().length < 2) emptyList() else it.searchResults
            )
        }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _editorState.update { it.copy(isSearching = false, searchResults = emptyList()) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(380L)
            runSearch(query)
        }
    }

    fun submitSearchNow() {
        val query = _editorState.value.searchQuery.trim()
        if (query.length < 2) return
        searchJob?.cancel()
        viewModelScope.launch {
            runSearch(query)
        }
    }

    private suspend fun runSearch(query: String) {
        _editorState.update { it.copy(isSearching = true) }
        val isOnline = locationManager.telemetry.value.isOnline
        val results = areaSearchRepository.searchAreas(query, isOnline)
        _editorState.update { it.copy(isSearching = false, searchResults = results) }
    }

    fun selectSearchResult(result: AreaSearchResult) {
        reverseGeocodeJob?.cancel()
        _editorState.update { state ->
            state.copy(
                latitude = result.latitude,
                longitude = result.longitude,
                zoom = 16,
                streetAddress = result.streetAddress.ifBlank { state.streetAddress },
                city = result.city.ifBlank { state.city },
                state = result.state.ifBlank { state.state },
                country = result.country.ifBlank { state.country },
                searchQuery = result.displayTitle,
                searchResults = emptyList(),
                isSearching = false
            )
        }
        if (result.city.isBlank() || result.country.isBlank()) {
            scheduleReverseGeocode(result.latitude, result.longitude, debounceMs = 100L)
        }
    }

    fun clearSearchResults() {
        _editorState.update { it.copy(searchResults = emptyList()) }
    }

    private fun scheduleReverseGeocode(lat: Double, lng: Double, debounceMs: Long) {
        reverseGeocodeJob?.cancel()
        reverseGeocodeJob = viewModelScope.launch {
            delay(debounceMs)
            _editorState.update { it.copy(isReverseGeocoding = true) }
            val isOnline = locationManager.telemetry.value.isOnline
            val resolved = areaSearchRepository.reverseLookupForPicker(lat, lng, isOnline)
            _editorState.update { state ->
                if (resolved != null) {
                    state.copy(
                        isReverseGeocoding = false,
                        streetAddress = resolved.streetAddress ?: resolved.fullAddress,
                        city = resolved.city ?: state.city,
                        state = resolved.state ?: state.state,
                        country = resolved.country ?: state.country
                    )
                } else {
                    state.copy(isReverseGeocoding = false)
                }
            }
        }
    }

    fun updateAddressName(value: String) = _editorState.update { it.copy(addressName = value) }
    fun updateStreetAddress(value: String) = _editorState.update { it.copy(streetAddress = value) }
    fun updateCity(value: String) = _editorState.update { it.copy(city = value) }
    fun updateState(value: String) = _editorState.update { it.copy(state = value) }
    fun updateCountry(value: String) = _editorState.update { it.copy(country = value) }
    fun updateRadiusStep(stepIndex: Int) {
        val clamped = stepIndex.coerceIn(0, RADIUS_STEPS.lastIndex)
        _editorState.update { it.copy(radiusMeters = RADIUS_STEPS[clamped]) }
    }

    fun saveAddress(activateImmediately: Boolean = true, onSaved: () -> Unit) {
        val current = _editorState.value
        if (current.isSaving) return
        _editorState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            savedAddressRepository.saveAddress(
                id = current.editingId,
                label = current.addressName,
                streetAddress = current.streetAddress,
                city = current.city,
                state = current.state,
                country = current.country,
                latitude = current.latitude,
                longitude = current.longitude,
                radiusMeters = current.radiusMeters,
                activateImmediately = activateImmediately
            )
            _editorState.update { it.copy(isSaving = false) }
            onSaved()
        }
    }

    fun deleteAddress(id: Long, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            savedAddressRepository.deleteAddress(id)
            onDeleted()
        }
    }

    fun setManualOverride(id: Long?) {
        viewModelScope.launch {
            savedAddressRepository.setManualOverride(id)
        }
    }

    fun setAutoApplyWithinRadius(enabled: Boolean) {
        viewModelScope.launch {
            savedAddressRepository.setAutoApplyWithinRadius(enabled)
        }
    }

    class Factory(
        private val savedAddressRepository: SavedAddressRepository,
        private val areaSearchRepository: AreaSearchRepository,
        private val locationManager: LocationTelemetryManager,
        private val preferencesRepository: PreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AddressEditorViewModel(
                savedAddressRepository = savedAddressRepository,
                areaSearchRepository = areaSearchRepository,
                locationManager = locationManager,
                preferencesRepository = preferencesRepository
            ) as T
        }
    }
}
