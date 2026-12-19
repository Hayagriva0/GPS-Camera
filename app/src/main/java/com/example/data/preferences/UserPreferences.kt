package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class CameraLensPref { REAR, FRONT }
enum class FlashPref { AUTO, ON, OFF }
enum class PhotoQualityPref(val jpegQuality: Int, val maxLongEdgePx: Int, val label: String) {
    HIGH(jpegQuality = 94, maxLongEdgePx = 4096, label = "High (Full Detail)"),
    BALANCED(jpegQuality = 88, maxLongEdgePx = 2560, label = "Balanced"),
    COMPACT(jpegQuality = 80, maxLongEdgePx = 1600, label = "Compact (Fast Share)")
}

enum class CoordinateFormat { DECIMAL, DMS }
enum class UnitSystem { METRIC, IMPERIAL }
enum class DateFormatPref(val pattern: String, val label: String) {
    DAY_MONTH_YEAR("dd MMM yyyy", "12 Dec 2026"),
    MONTH_DAY_YEAR("MMM dd, yyyy", "Dec 12, 2026"),
    ISO_DATE("yyyy-MM-dd", "2026-12-12")
}

enum class StampStyle(val label: String) {
    DARK_TRANSLUCENT("Dark Translucent"),
    CLASSIC_WHITE("Classic White")
}

enum class StampMapType(val label: String, val staticMapParam: String) {
    SATELLITE("Satellite", "satellite"),
    HYBRID("Hybrid", "hybrid")
}

enum class StampLogoPreset(val label: String) {
    APP_LOGO("App Logo"),
    GPS_TARGET("GPS Pin"),
    COMPASS("Compass"),
    VERIFIED("Verified")
}

data class UserPreferences(
    // Camera
    val defaultLens: CameraLensPref = CameraLensPref.REAR,
    val flashMode: FlashPref = FlashPref.AUTO,
    val defaultZoom: Float = 1.0f,
    val photoQuality: PhotoQualityPref = PhotoQualityPref.HIGH,
    val showGridLines: Boolean = false,
    val shutterSoundEnabled: Boolean = true,

    // GPS
    val autoLocationEnabled: Boolean = true,
    val showGpsAccuracyIndicator: Boolean = true,
    val coordinateFormat: CoordinateFormat = CoordinateFormat.DECIMAL,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val showAddressOnHud: Boolean = true,

    // Stamp Visual Style & Map Type
    val stampStyle: StampStyle = StampStyle.DARK_TRANSLUCENT,
    val stampMapType: StampMapType = StampMapType.HYBRID,

    // Stamp Customization Toggles
    val stampShowMap: Boolean = true,
    val stampShowShortAddress: Boolean = true,
    val stampShowAddress: Boolean = true,
    val stampShowDateTime: Boolean = true,
    val stampShowTimezone: Boolean = false,
    val stampShowCoordinates: Boolean = true,
    val stampShowPlusCode: Boolean = true,
    val stampShowWeather: Boolean = true,
    val stampShowWind: Boolean = true,
    val stampShowHumidity: Boolean = true,
    val stampShowCompass: Boolean = true,
    val stampShowAltitude: Boolean = true,
    val stampShowMagneticField: Boolean = true,
    val stampShowAccuracy: Boolean = true,
    val stampShowLogo: Boolean = true,
    val stampShowNumbering: Boolean = false,
    val stampShowPersonName: Boolean = false,
    val stampShowProjectDetails: Boolean = false,
    val stampShowCustomNotes: Boolean = false,

    // Optional Project / Site, Notes, Person, Numbering & Custom Logo
    val projectName: String = "",
    val siteName: String = "",
    val customNotes: String = "",
    val personName: String = "",
    val photoSequenceNumber: Int = 1,
    val stampLogoPreset: StampLogoPreset = StampLogoPreset.APP_LOGO,
    val customLogoPath: String = "",

    // Date & Time
    val use24HourTime: Boolean = true,
    val dateFormat: DateFormatPref = DateFormatPref.DAY_MONTH_YEAR,
    val useAutoTimezone: Boolean = true,

    // Appearance
    val themeMode: ThemeMode = ThemeMode.SYSTEM,

    // Custom / Saved Address behavior
    val autoApplySavedAddress: Boolean = true,
    val activeCustomAddressId: Long? = null,

    // Permission tracking (prevent nagging dialogs)
    val initialPermissionPromptShown: Boolean = false
)

private val Context.gpsCameraDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gps_camera_preferences"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DEFAULT_LENS = stringPreferencesKey("default_lens")
        val FLASH_MODE = stringPreferencesKey("flash_mode")
        val DEFAULT_ZOOM = floatPreferencesKey("default_zoom")
        val PHOTO_QUALITY = stringPreferencesKey("photo_quality")
        val SHOW_GRID_LINES = booleanPreferencesKey("show_grid_lines")
        val SHUTTER_SOUND_ENABLED = booleanPreferencesKey("shutter_sound_enabled")

        val AUTO_LOCATION = booleanPreferencesKey("auto_location")
        val SHOW_GPS_ACCURACY = booleanPreferencesKey("show_gps_accuracy")
        val COORDINATE_FORMAT = stringPreferencesKey("coordinate_format")
        val UNIT_SYSTEM = stringPreferencesKey("unit_system")
        val SHOW_ADDRESS_HUD = booleanPreferencesKey("show_address_hud")

        val STAMP_STYLE = stringPreferencesKey("stamp_style")
        val STAMP_MAP_TYPE = stringPreferencesKey("stamp_map_type_v3")

        val STAMP_MAP = booleanPreferencesKey("stamp_map")
        val STAMP_SHORT_ADDRESS = booleanPreferencesKey("stamp_short_address")
        val STAMP_ADDRESS = booleanPreferencesKey("stamp_address")
        val STAMP_DATETIME = booleanPreferencesKey("stamp_datetime")
        val STAMP_TIMEZONE = booleanPreferencesKey("stamp_timezone")
        val STAMP_COORDINATES = booleanPreferencesKey("stamp_coordinates")
        val STAMP_PLUS_CODE = booleanPreferencesKey("stamp_plus_code")
        val STAMP_WEATHER = booleanPreferencesKey("stamp_weather")
        val STAMP_WIND = booleanPreferencesKey("stamp_wind")
        val STAMP_HUMIDITY = booleanPreferencesKey("stamp_humidity")
        val STAMP_COMPASS = booleanPreferencesKey("stamp_compass")
        val STAMP_ALTITUDE = booleanPreferencesKey("stamp_altitude")
        val STAMP_MAGNETIC = booleanPreferencesKey("stamp_magnetic")
        val STAMP_ACCURACY = booleanPreferencesKey("stamp_accuracy")
        val STAMP_LOGO = booleanPreferencesKey("stamp_logo")
        val STAMP_NUMBERING = booleanPreferencesKey("stamp_numbering")
        val STAMP_PERSON_NAME = booleanPreferencesKey("stamp_person_name")
        val STAMP_PROJECT = booleanPreferencesKey("stamp_project")
        val STAMP_NOTES = booleanPreferencesKey("stamp_notes")

        val PROJECT_NAME = stringPreferencesKey("project_name")
        val SITE_NAME = stringPreferencesKey("site_name")
        val CUSTOM_NOTES = stringPreferencesKey("custom_notes")
        val PERSON_NAME = stringPreferencesKey("person_name")
        val PHOTO_SEQUENCE_NUMBER = intPreferencesKey("photo_sequence_number")
        val STAMP_LOGO_PRESET = stringPreferencesKey("stamp_logo_preset")
        val CUSTOM_LOGO_PATH = stringPreferencesKey("custom_logo_path")

        val USE_24_HOUR = booleanPreferencesKey("use_24_hour")
        val DATE_FORMAT = stringPreferencesKey("date_format")
        val USE_AUTO_TIMEZONE = booleanPreferencesKey("use_auto_timezone")

        val AUTO_APPLY_SAVED_ADDRESS = booleanPreferencesKey("auto_apply_saved_address")
        val ACTIVE_CUSTOM_ADDRESS_ID = longPreferencesKey("active_custom_address_id")

        val THEME_MODE = stringPreferencesKey("theme_mode")
        val INITIAL_PERMISSION_PROMPT_SHOWN = booleanPreferencesKey("initial_permission_prompt_shown")
    }

    private fun readPreferences(prefs: Preferences): UserPreferences = UserPreferences(
        defaultLens = prefs[Keys.DEFAULT_LENS]?.let { runCatching { CameraLensPref.valueOf(it) }.getOrNull() }
            ?: CameraLensPref.REAR,
        flashMode = prefs[Keys.FLASH_MODE]?.let { runCatching { FlashPref.valueOf(it) }.getOrNull() }
            ?: FlashPref.AUTO,
        defaultZoom = prefs[Keys.DEFAULT_ZOOM] ?: 1.0f,
        photoQuality = prefs[Keys.PHOTO_QUALITY]?.let { runCatching { PhotoQualityPref.valueOf(it) }.getOrNull() }
            ?: PhotoQualityPref.HIGH,
        showGridLines = prefs[Keys.SHOW_GRID_LINES] ?: false,
        shutterSoundEnabled = prefs[Keys.SHUTTER_SOUND_ENABLED] ?: true,
        autoLocationEnabled = prefs[Keys.AUTO_LOCATION] ?: true,
        showGpsAccuracyIndicator = prefs[Keys.SHOW_GPS_ACCURACY] ?: true,
        coordinateFormat = prefs[Keys.COORDINATE_FORMAT]?.let { runCatching { CoordinateFormat.valueOf(it) }.getOrNull() }
            ?: CoordinateFormat.DECIMAL,
        unitSystem = prefs[Keys.UNIT_SYSTEM]?.let { runCatching { UnitSystem.valueOf(it) }.getOrNull() }
            ?: UnitSystem.METRIC,
        showAddressOnHud = prefs[Keys.SHOW_ADDRESS_HUD] ?: true,
        stampStyle = prefs[Keys.STAMP_STYLE]?.let { runCatching { StampStyle.valueOf(it) }.getOrNull() }
            ?: StampStyle.DARK_TRANSLUCENT,
        stampMapType = prefs[Keys.STAMP_MAP_TYPE]?.let { runCatching { StampMapType.valueOf(it) }.getOrNull() }
            ?: StampMapType.HYBRID,
        stampShowMap = prefs[Keys.STAMP_MAP] ?: true,
        stampShowShortAddress = prefs[Keys.STAMP_SHORT_ADDRESS] ?: true,
        stampShowAddress = prefs[Keys.STAMP_ADDRESS] ?: true,
        stampShowDateTime = prefs[Keys.STAMP_DATETIME] ?: true,
        stampShowTimezone = prefs[Keys.STAMP_TIMEZONE] ?: false,
        stampShowCoordinates = prefs[Keys.STAMP_COORDINATES] ?: true,
        stampShowPlusCode = prefs[Keys.STAMP_PLUS_CODE] ?: true,
        stampShowWeather = prefs[Keys.STAMP_WEATHER] ?: true,
        stampShowWind = prefs[Keys.STAMP_WIND] ?: true,
        stampShowHumidity = prefs[Keys.STAMP_HUMIDITY] ?: true,
        stampShowCompass = prefs[Keys.STAMP_COMPASS] ?: true,
        stampShowAltitude = prefs[Keys.STAMP_ALTITUDE] ?: true,
        stampShowMagneticField = prefs[Keys.STAMP_MAGNETIC] ?: true,
        stampShowAccuracy = prefs[Keys.STAMP_ACCURACY] ?: true,
        stampShowLogo = prefs[Keys.STAMP_LOGO] ?: true,
        stampShowNumbering = prefs[Keys.STAMP_NUMBERING] ?: false,
        stampShowPersonName = prefs[Keys.STAMP_PERSON_NAME] ?: false,
        stampShowProjectDetails = prefs[Keys.STAMP_PROJECT] ?: false,
        stampShowCustomNotes = prefs[Keys.STAMP_NOTES] ?: false,
        projectName = prefs[Keys.PROJECT_NAME] ?: "",
        siteName = prefs[Keys.SITE_NAME] ?: "",
        customNotes = prefs[Keys.CUSTOM_NOTES] ?: "",
        personName = prefs[Keys.PERSON_NAME] ?: "",
        photoSequenceNumber = (prefs[Keys.PHOTO_SEQUENCE_NUMBER] ?: 1).coerceAtLeast(1),
        stampLogoPreset = prefs[Keys.STAMP_LOGO_PRESET]?.let { runCatching { StampLogoPreset.valueOf(it) }.getOrNull() }
            ?: StampLogoPreset.APP_LOGO,
        customLogoPath = prefs[Keys.CUSTOM_LOGO_PATH] ?: "",
        use24HourTime = prefs[Keys.USE_24_HOUR] ?: true,
        dateFormat = prefs[Keys.DATE_FORMAT]?.let { runCatching { DateFormatPref.valueOf(it) }.getOrNull() }
            ?: DateFormatPref.DAY_MONTH_YEAR,
        useAutoTimezone = prefs[Keys.USE_AUTO_TIMEZONE] ?: true,
        autoApplySavedAddress = prefs[Keys.AUTO_APPLY_SAVED_ADDRESS] ?: true,
        activeCustomAddressId = prefs[Keys.ACTIVE_CUSTOM_ADDRESS_ID]?.takeIf { it > 0L },
        themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM,
        initialPermissionPromptShown = prefs[Keys.INITIAL_PERMISSION_PROMPT_SHOWN] ?: false
    )

    val preferencesFlow: Flow<UserPreferences> = context.gpsCameraDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(androidx.datastore.preferences.core.emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> readPreferences(prefs) }

    suspend fun update(transform: (UserPreferences) -> UserPreferences) {
        context.gpsCameraDataStore.edit { mutable ->
            val current = readPreferences(mutable)
            val updated = transform(current)
            mutable[Keys.DEFAULT_LENS] = updated.defaultLens.name
            mutable[Keys.FLASH_MODE] = updated.flashMode.name
            mutable[Keys.DEFAULT_ZOOM] = updated.defaultZoom
            mutable[Keys.PHOTO_QUALITY] = updated.photoQuality.name
            mutable[Keys.SHOW_GRID_LINES] = updated.showGridLines
            mutable[Keys.SHUTTER_SOUND_ENABLED] = updated.shutterSoundEnabled
            mutable[Keys.AUTO_LOCATION] = updated.autoLocationEnabled
            mutable[Keys.SHOW_GPS_ACCURACY] = updated.showGpsAccuracyIndicator
            mutable[Keys.COORDINATE_FORMAT] = updated.coordinateFormat.name
            mutable[Keys.UNIT_SYSTEM] = updated.unitSystem.name
            mutable[Keys.SHOW_ADDRESS_HUD] = updated.showAddressOnHud
            mutable[Keys.STAMP_STYLE] = updated.stampStyle.name
            mutable[Keys.STAMP_MAP_TYPE] = updated.stampMapType.name
            mutable[Keys.STAMP_MAP] = updated.stampShowMap
            mutable[Keys.STAMP_SHORT_ADDRESS] = updated.stampShowShortAddress
            mutable[Keys.STAMP_ADDRESS] = updated.stampShowAddress
            mutable[Keys.STAMP_DATETIME] = updated.stampShowDateTime
            mutable[Keys.STAMP_TIMEZONE] = updated.stampShowTimezone
            mutable[Keys.STAMP_COORDINATES] = updated.stampShowCoordinates
            mutable[Keys.STAMP_PLUS_CODE] = updated.stampShowPlusCode
            mutable[Keys.STAMP_WEATHER] = updated.stampShowWeather
            mutable[Keys.STAMP_WIND] = updated.stampShowWind
            mutable[Keys.STAMP_HUMIDITY] = updated.stampShowHumidity
            mutable[Keys.STAMP_COMPASS] = updated.stampShowCompass
            mutable[Keys.STAMP_ALTITUDE] = updated.stampShowAltitude
            mutable[Keys.STAMP_MAGNETIC] = updated.stampShowMagneticField
            mutable[Keys.STAMP_ACCURACY] = updated.stampShowAccuracy
            mutable[Keys.STAMP_LOGO] = updated.stampShowLogo
            mutable[Keys.STAMP_NUMBERING] = updated.stampShowNumbering
            mutable[Keys.STAMP_PERSON_NAME] = updated.stampShowPersonName
            mutable[Keys.STAMP_PROJECT] = updated.stampShowProjectDetails
            mutable[Keys.STAMP_NOTES] = updated.stampShowCustomNotes
            mutable[Keys.PROJECT_NAME] = updated.projectName
            mutable[Keys.SITE_NAME] = updated.siteName
            mutable[Keys.CUSTOM_NOTES] = updated.customNotes
            mutable[Keys.PERSON_NAME] = updated.personName
            mutable[Keys.PHOTO_SEQUENCE_NUMBER] = updated.photoSequenceNumber.coerceAtLeast(1)
            mutable[Keys.STAMP_LOGO_PRESET] = updated.stampLogoPreset.name
            mutable[Keys.CUSTOM_LOGO_PATH] = updated.customLogoPath
            mutable[Keys.USE_24_HOUR] = updated.use24HourTime
            mutable[Keys.DATE_FORMAT] = updated.dateFormat.name
            mutable[Keys.USE_AUTO_TIMEZONE] = updated.useAutoTimezone
            mutable[Keys.AUTO_APPLY_SAVED_ADDRESS] = updated.autoApplySavedAddress
            if (updated.activeCustomAddressId != null && updated.activeCustomAddressId > 0L) {
                mutable[Keys.ACTIVE_CUSTOM_ADDRESS_ID] = updated.activeCustomAddressId
            } else {
                mutable.remove(Keys.ACTIVE_CUSTOM_ADDRESS_ID)
            }
            mutable[Keys.THEME_MODE] = updated.themeMode.name
            mutable[Keys.INITIAL_PERMISSION_PROMPT_SHOWN] = updated.initialPermissionPromptShown
        }
    }
}
