package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.preferences.CameraLensPref
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.DateFormatPref
import com.example.data.preferences.FlashPref
import com.example.data.preferences.PhotoQualityPref
import com.example.data.preferences.PreferencesRepository
import com.example.data.preferences.StampLogoPreset
import com.example.data.preferences.StampMapType
import com.example.data.preferences.StampStyle
import com.example.data.preferences.UnitSystem
import com.example.data.preferences.UserPreferences
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UserPreferences()
        )

    private fun updatePrefs(block: (UserPreferences) -> UserPreferences) {
        viewModelScope.launch { preferencesRepository.update(block) }
    }

    // Camera
    fun setDefaultLens(lens: CameraLensPref) = updatePrefs { it.copy(defaultLens = lens) }
    fun setFlashMode(flash: FlashPref) = updatePrefs { it.copy(flashMode = flash) }
    fun setDefaultZoom(zoom: Float) = updatePrefs { it.copy(defaultZoom = zoom) }
    fun setPhotoQuality(quality: PhotoQualityPref) = updatePrefs { it.copy(photoQuality = quality) }
    fun setShowGridLines(show: Boolean) = updatePrefs { it.copy(showGridLines = show) }
    fun setShutterSoundEnabled(enabled: Boolean) = updatePrefs { it.copy(shutterSoundEnabled = enabled) }

    // GPS
    fun setAutoLocation(enabled: Boolean) = updatePrefs { it.copy(autoLocationEnabled = enabled) }
    fun setShowAccuracyIndicator(show: Boolean) = updatePrefs { it.copy(showGpsAccuracyIndicator = show) }
    fun setCoordinateFormat(format: CoordinateFormat) = updatePrefs { it.copy(coordinateFormat = format) }
    fun setUnitSystem(units: UnitSystem) = updatePrefs { it.copy(unitSystem = units) }
    fun setShowAddressOnHud(show: Boolean) = updatePrefs { it.copy(showAddressOnHud = show) }

    // Stamp Visual Style & Map Type
    fun setStampStyle(style: StampStyle) = updatePrefs { it.copy(stampStyle = style) }
    fun setStampMapType(mapType: StampMapType) = updatePrefs { it.copy(stampMapType = mapType) }

    // Stamp Toggles
    fun setStampShowMap(show: Boolean) = updatePrefs { it.copy(stampShowMap = show) }
    fun setStampShowShortAddress(show: Boolean) = updatePrefs { it.copy(stampShowShortAddress = show) }
    fun setStampShowAddress(show: Boolean) = updatePrefs { it.copy(stampShowAddress = show) }
    fun setStampShowDateTime(show: Boolean) = updatePrefs { it.copy(stampShowDateTime = show) }
    fun setStampShowTimezone(show: Boolean) = updatePrefs { it.copy(stampShowTimezone = show) }
    fun setStampShowCoordinates(show: Boolean) = updatePrefs { it.copy(stampShowCoordinates = show) }
    fun setStampShowPlusCode(show: Boolean) = updatePrefs { it.copy(stampShowPlusCode = show) }
    fun setStampShowWeather(show: Boolean) = updatePrefs { it.copy(stampShowWeather = show) }
    fun setStampShowWind(show: Boolean) = updatePrefs { it.copy(stampShowWind = show) }
    fun setStampShowHumidity(show: Boolean) = updatePrefs { it.copy(stampShowHumidity = show) }
    fun setStampShowCompass(show: Boolean) = updatePrefs { it.copy(stampShowCompass = show) }
    fun setStampShowAltitude(show: Boolean) = updatePrefs { it.copy(stampShowAltitude = show) }
    fun setStampShowMagneticField(show: Boolean) = updatePrefs { it.copy(stampShowMagneticField = show) }
    fun setStampShowAccuracy(show: Boolean) = updatePrefs { it.copy(stampShowAccuracy = show) }
    fun setStampShowLogo(show: Boolean) = updatePrefs { it.copy(stampShowLogo = show) }
    fun setStampShowNumbering(show: Boolean) = updatePrefs { it.copy(stampShowNumbering = show) }
    fun setStampShowPersonName(show: Boolean) = updatePrefs { it.copy(stampShowPersonName = show) }
    fun setStampShowProjectDetails(show: Boolean) = updatePrefs { it.copy(stampShowProjectDetails = show) }
    fun setStampShowCustomNotes(show: Boolean) = updatePrefs { it.copy(stampShowCustomNotes = show) }

    // Optional Text Fields, Numbering & Custom Logo
    fun setProjectName(value: String) = updatePrefs { it.copy(projectName = value) }
    fun setSiteName(value: String) = updatePrefs { it.copy(siteName = value) }
    fun setCustomNotes(value: String) = updatePrefs { it.copy(customNotes = value) }
    fun setPersonName(value: String) = updatePrefs { it.copy(personName = value) }
    fun setPhotoSequenceNumber(number: Int) = updatePrefs {
        it.copy(photoSequenceNumber = number.coerceAtLeast(1))
    }
    fun setCustomLogoPath(path: String) = updatePrefs { it.copy(customLogoPath = path) }
    fun setStampLogoPreset(preset: StampLogoPreset) = updatePrefs {
        it.copy(
            stampLogoPreset = preset,
            customLogoPath = "",
            stampShowLogo = true
        )
    }

    // Date & Time
    fun setUse24HourTime(use24: Boolean) = updatePrefs { it.copy(use24HourTime = use24) }
    fun setDateFormat(format: DateFormatPref) = updatePrefs { it.copy(dateFormat = format) }
    fun setUseAutoTimezone(auto: Boolean) = updatePrefs { it.copy(useAutoTimezone = auto) }

    // Appearance
    fun setThemeMode(mode: ThemeMode) = updatePrefs { it.copy(themeMode = mode) }

    class Factory(
        private val preferencesRepository: PreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(preferencesRepository) as T
        }
    }
}
