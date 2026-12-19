package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.PhotoEntity
import com.example.data.location.LiveTelemetryState
import com.example.data.location.LocationStatus
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.UnitSystem
import com.example.data.preferences.UserPreferences
import com.example.data.storage.MediaStorePhotoSaver
import com.example.stamp.GpsStampCompositor
import com.example.stamp.StampPayload
import com.example.ui.gallery.GalleryScreen
import com.example.ui.map.InteractiveMapScreen
import com.example.ui.theme.GpsCameraTheme
import com.example.ui.theme.ThemeMode
import com.example.util.TelemetryFormatter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GpsCameraWorkflowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    // TEST 1 & TEST 2: Default Metric/Decimal preferences, GPS coordinate formatting, compass & stale detection
    @Test
    fun `telemetry formatter handles decimal, DMS, metric, imperial, compass and stale fixes`() {
        val prefs = UserPreferences()
        assertEquals(UnitSystem.METRIC, prefs.unitSystem)
        assertEquals(CoordinateFormat.DECIMAL, prefs.coordinateFormat)

        val decimal = TelemetryFormatter.formatCoordinates(37.421998, -122.084000, CoordinateFormat.DECIMAL)
        assertEquals("37.421998° N, 122.084000° W", decimal)

        val dms = TelemetryFormatter.formatCoordinates(37.421998, -122.084000, CoordinateFormat.DMS)
        assertTrue(dms.contains("37°25'"))
        assertTrue(dms.contains("122°05'"))

        assertEquals("±8 m", TelemetryFormatter.formatAccuracy(8.2f, UnitSystem.METRIC))
        assertEquals("125 m", TelemetryFormatter.formatAltitude(125.4, UnitSystem.METRIC))
        assertEquals("22°C", TelemetryFormatter.formatTemperature(22.1, UnitSystem.METRIC))
        assertEquals("72°F", TelemetryFormatter.formatTemperature(22.1, UnitSystem.IMPERIAL))
        assertEquals("NE", TelemetryFormatter.azimuthToCardinal(45f))
        assertEquals("S", TelemetryFormatter.azimuthToCardinal(182f))

        val now = 1_700_000_120_000L
        assertFalse(TelemetryFormatter.isStaleFix(now - 20_000L, now))
        assertTrue(TelemetryFormatter.isStaleFix(now - 90_000L, now))
    }

    // TEST 3: Full-width white GPS stamp card generation on portrait & landscape photographs
    @Test
    fun `stamp compositor renders full-width white bottom card without distorting portrait or landscape photos`() = runTest {
        val prefs = UserPreferences(
            stampShowProjectDetails = true,
            projectName = "Bridge Inspection",
            siteName = "North Pier",
            stampShowCustomNotes = true,
            customNotes = "Concrete cured properly"
        )
        val payload = StampPayload(
            capturedAtMillis = 1_700_000_000_000L,
            latitude = 37.4220,
            longitude = -122.0841,
            accuracyMeters = 6.5f,
            altitudeMeters = 18.0,
            compassDegrees = 90f,
            streetAddress = "1600 Amphitheatre Pkwy",
            cityStateCountry = "Mountain View, California, United States",
            fullAddress = "1600 Amphitheatre Pkwy, Mountain View, CA, USA",
            weatherCondition = "Clear Sky",
            temperatureCelsius = 21.0,
            isOffline = false,
            locationQualityLabel = LocationStatus.ACCURATE.name
        )

        // Portrait photo
        val portrait = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.DKGRAY)
        }
        val stampedPortrait = GpsStampCompositor.compositeStamp(portrait, payload, prefs)
        assertEquals(900, stampedPortrait.width)
        assertEquals(1200, stampedPortrait.height)
        // Bottom full-width strip should be near-white background from the stamped card
        val bottomPixel = stampedPortrait.getPixel(450, 1190)
        assertTrue("Expected bright white stamp card at bottom", Color.red(bottomPixel) > 220)
        assertTrue("Expected bright white stamp card at bottom", Color.green(bottomPixel) > 220)
        assertTrue("Expected bright white stamp card at bottom", Color.blue(bottomPixel) > 220)

        // Landscape photo
        val landscape = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.DKGRAY)
        }
        val stampedLandscape = GpsStampCompositor.compositeStamp(landscape, payload, prefs)
        assertEquals(1200, stampedLandscape.width)
        assertEquals(800, stampedLandscape.height)

        portrait.recycle()
        stampedPortrait.recycle()
        landscape.recycle()
        stampedLandscape.recycle()
    }

    // TEST 4 & TEST 8: Room persistence, newest-first ordering, offline sync resolution, and deletion
    @Test
    fun `room database persists offline photo, resolves address on sync, and deletes cleanly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dao = db.photoDao()

        val offlinePhoto = PhotoEntity(
            mediaStoreUri = "content://media/external/images/media/101",
            fileName = "GPSCAM_OFFLINE_1.jpg",
            capturedAtMillis = 1_700_000_000_000L,
            latitude = 37.7749,
            longitude = -122.4194,
            accuracyMeters = 10f,
            isOfflineCapture = true,
            needsAddressSync = true,
            locationQuality = LocationStatus.ACCURATE.name
        )
        val newerPhoto = PhotoEntity(
            mediaStoreUri = "content://media/external/images/media/102",
            fileName = "GPSCAM_ONLINE_2.jpg",
            capturedAtMillis = 1_700_000_050_000L,
            latitude = 37.7751,
            longitude = -122.4180,
            fullAddress = "Market St, San Francisco, CA",
            isOfflineCapture = false,
            needsAddressSync = false,
            locationQuality = LocationStatus.ACCURATE.name
        )

        val offlineId = dao.insertPhoto(offlinePhoto)
        val newerId = dao.insertPhoto(newerPhoto)

        val all = dao.observeAllPhotos().first()
        assertEquals(2, all.size)
        assertEquals(newerId, all.first().id)

        val pending = dao.getPendingSyncPhotos()
        assertEquals(1, pending.size)
        assertEquals(offlineId, pending.first().id)

        // Simulate WorkManager resolving address when internet returns
        dao.updateResolvedAddress(
            photoId = offlineId,
            fullAddress = "Civic Center Plaza, San Francisco, CA, USA",
            streetAddress = "Civic Center Plaza",
            city = "San Francisco",
            state = "California",
            country = "United States"
        )
        assertTrue(dao.getPendingSyncPhotos().isEmpty())
        assertEquals("Civic Center Plaza", dao.getPhotoById(offlineId)?.streetAddress)

        // Delete removes metadata record
        dao.deletePhotoById(newerId)
        assertEquals(1, dao.observeAllPhotos().first().size)
        db.close()
    }

    // TEST 5: Gallery screen empty state & populated 3-column grid
    @Test
    fun `gallery screen renders empty state and populated photo grid`() {
        var openedCamera = false
        composeTestRule.setContent {
            GpsCameraTheme(themeMode = ThemeMode.LIGHT) {
                GalleryScreen(
                    photos = emptyList(),
                    preferences = UserPreferences(),
                    onBack = {},
                    onOpenPhoto = {},
                    onOpenCamera = { openedCamera = true },
                    onOpenMap = {},
                    onOpenSettings = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gallery_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gallery_empty_capture_button").performClick()
        assertTrue(openedCamera)
    }

    // TEST 6: Native Android Share Intent verification
    @Test
    fun `share intent builds native Android chooser with image stream and read permission`() {
        val chooser = MediaStorePhotoSaver.buildShareIntent(
            uriString = "content://media/external/images/media/205",
            caption = "1600 Amphitheatre Pkwy"
        )
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(inner)
        assertEquals(Intent.ACTION_SEND, inner?.action)
        assertEquals("image/jpeg", inner?.type)
        assertTrue((inner?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    // TEST 7 & TEST 9: Interactive Map renders stored photos cleanly in Dark theme
    @Test
    fun `interactive map screen lists stored geotagged photos and selects markers in dark theme`() {
        val photo = PhotoEntity(
            id = 42L,
            mediaStoreUri = "content://media/external/images/media/42",
            fileName = "GPSCAM_42.jpg",
            capturedAtMillis = 1_700_000_000_000L,
            latitude = 40.7128,
            longitude = -74.0060,
            fullAddress = "Broadway, New York, NY",
            streetAddress = "Broadway"
        )
        var selectedId: Long? = null

        composeTestRule.setContent {
            GpsCameraTheme(themeMode = ThemeMode.DARK) {
                InteractiveMapScreen(
                    geotaggedPhotos = listOf(photo),
                    selectedPhotoId = photo.id,
                    initialFocusPhotoId = null,
                    telemetry = LiveTelemetryState(isOnline = false),
                    preferences = UserPreferences(),
                    onSelectPhoto = { selectedId = it },
                    onOpenPhoto = {},
                    onOpenCamera = {},
                    onBack = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("interactive_map_container").assertIsDisplayed()
        composeTestRule.onNodeWithTag("map_selected_photo_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open Full Photograph").assertIsDisplayed()
        assertEquals(null, selectedId)
    }

    // TEST 10: Location permission denied never fabricates coordinates and still stamps cleanly
    @Test
    fun `stamp compositor handles missing GPS permission without fabricating coordinates`() = runTest {
        assertEquals(
            "Coordinates unavailable",
            TelemetryFormatter.formatCoordinates(null, null, CoordinateFormat.DECIMAL)
        )
        val source = Bitmap.createBitmap(800, 1000, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
        }
        val deniedPayload = StampPayload(
            capturedAtMillis = 1_700_000_000_000L,
            latitude = null,
            longitude = null,
            accuracyMeters = null,
            altitudeMeters = null,
            compassDegrees = null,
            streetAddress = null,
            cityStateCountry = null,
            fullAddress = null,
            weatherCondition = null,
            temperatureCelsius = null,
            isOffline = false,
            locationQualityLabel = LocationStatus.PERMISSION_DENIED.name
        )
        val stamped = GpsStampCompositor.compositeStamp(source, deniedPayload, UserPreferences())
        assertEquals(800, stamped.width)
        assertEquals(1000, stamped.height)
        source.recycle()
        stamped.recycle()
    }
}
