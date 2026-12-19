package com.example.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.di.AppContainer
import com.example.stamp.StampLogoStorage
import com.example.ui.address.EditAddressScreen
import com.example.ui.address.SavedAddressesScreen
import com.example.ui.camera.CameraScreen
import com.example.ui.components.LocationOffGuardOverlay
import com.example.ui.dashboard.HomeDashboardScreen
import com.example.ui.gallery.GalleryScreen
import com.example.ui.gallery.PhotoDetailScreen
import com.example.ui.map.InteractiveMapScreen
import com.example.ui.settings.AdvanceTemplateScreen
import com.example.ui.settings.DiagnosticsScreen
import com.example.ui.settings.SettingsScreen
import com.example.viewmodel.AddressEditorViewModel
import com.example.viewmodel.CameraViewModel
import com.example.viewmodel.GalleryViewModel
import com.example.viewmodel.MapViewModel
import com.example.viewmodel.SettingsViewModel
import kotlinx.serialization.Serializable

@Serializable
data object CameraRoute

@Serializable
data object DashboardRoute

@Serializable
data object GalleryRoute

@Serializable
data class PhotoDetailRoute(val photoId: Long)

@Serializable
data class MapRoute(val focusPhotoId: Long? = null)

@Serializable
data object SettingsRoute

@Serializable
data object AdvanceTemplateRoute

@Serializable
data object DiagnosticsRoute

@Serializable
data object SavedAddressesRoute

@Serializable
data class EditAddressRoute(val addressId: Long? = null)

@Composable
fun GpsCameraNavHost(
    container: AppContainer,
    settingsViewModel: SettingsViewModel
) {
    val navController = rememberNavController()
    val preferences by settingsViewModel.preferences.collectAsStateWithLifecycle()

    val cameraViewModel: CameraViewModel = viewModel(
        factory = CameraViewModel.Factory(
            preferencesRepository = container.preferencesRepository,
            locationManager = container.locationTelemetryManager,
            weatherRepository = container.weatherRepository,
            mapSnapshotProvider = container.staticMapSnapshotProvider,
            photoRepository = container.photoRepository,
            savedAddressRepository = container.savedAddressRepository,
            logoLoader = { customPath, preset ->
                StampLogoStorage.loadStampLogoBitmap(container.appContext, customPath, preset)
            }
        )
    )

    val galleryViewModel: GalleryViewModel = viewModel(
        factory = GalleryViewModel.Factory(
            photoRepository = container.photoRepository
        )
    )

    val mapViewModel: MapViewModel = viewModel(
        factory = MapViewModel.Factory(
            photoRepository = container.photoRepository,
            locationManager = container.locationTelemetryManager
        )
    )

    val addressEditorViewModel: AddressEditorViewModel = viewModel(
        factory = AddressEditorViewModel.Factory(
            savedAddressRepository = container.savedAddressRepository,
            areaSearchRepository = container.areaSearchRepository,
            locationManager = container.locationTelemetryManager,
            preferencesRepository = container.preferencesRepository
        )
    )

    val appTelemetry by cameraViewModel.telemetry.collectAsStateWithLifecycle()
    val effectiveAddress by cameraViewModel.effectiveAddressState.collectAsStateWithLifecycle()
    val savedAddresses by addressEditorViewModel.savedAddresses.collectAsStateWithLifecycle()
    var locationDialogReopenSignal by remember { mutableIntStateOf(0) }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = CameraRoute
        ) {
            composable<CameraRoute> {
                CameraScreen(
                    viewModel = cameraViewModel,
                    onOpenDashboard = { navController.navigate(DashboardRoute) },
                    onOpenGallery = { navController.navigate(GalleryRoute) },
                    onOpenMap = { navController.navigate(MapRoute()) },
                    onOpenSettings = { navController.navigate(SettingsRoute) },
                    onOpenSavedAddresses = { navController.navigate(SavedAddressesRoute) },
                    onRequestEnableLocation = { locationDialogReopenSignal++ }
                )
            }

            composable<DashboardRoute> {
                val telemetry by cameraViewModel.telemetry.collectAsStateWithLifecycle()
                val photos by galleryViewModel.photos.collectAsStateWithLifecycle()
                val geotagged by mapViewModel.geotaggedPhotos.collectAsStateWithLifecycle()
                val pendingSync by cameraViewModel.pendingSyncCount.collectAsStateWithLifecycle()

                HomeDashboardScreen(
                    telemetry = telemetry,
                    preferences = preferences,
                    recentPhotos = photos,
                    geotaggedCount = geotagged.size,
                    pendingSyncCount = pendingSync,
                    activeCustomLabel = effectiveAddress.matchedSavedAddress?.label,
                    onOpenCamera = {
                        navController.popBackStack(CameraRoute, inclusive = false)
                    },
                    onOpenGallery = { navController.navigate(GalleryRoute) },
                    onOpenMap = { navController.navigate(MapRoute()) },
                    onOpenSettings = { navController.navigate(SettingsRoute) },
                    onOpenSavedAddresses = { navController.navigate(SavedAddressesRoute) },
                    onOpenPhoto = { photoId -> navController.navigate(PhotoDetailRoute(photoId)) },
                    onTriggerSync = { container.photoRepository.triggerPendingSync() }
                )
            }

            composable<GalleryRoute> {
                val photos by galleryViewModel.photos.collectAsStateWithLifecycle()
                GalleryScreen(
                    photos = photos,
                    preferences = preferences,
                    onBack = { navController.popBackStack() },
                    onOpenPhoto = { photoId -> navController.navigate(PhotoDetailRoute(photoId)) },
                    onOpenCamera = { navController.popBackStack(CameraRoute, inclusive = false) },
                    onOpenMap = { navController.navigate(MapRoute()) },
                    onOpenSettings = { navController.navigate(SettingsRoute) }
                )
            }

            composable<PhotoDetailRoute> { entry ->
                val route = entry.toRoute<PhotoDetailRoute>()
                val photo by galleryViewModel.observePhoto(route.photoId)
                    .collectAsStateWithLifecycle(initialValue = null)
                val telemetry by cameraViewModel.telemetry.collectAsStateWithLifecycle()

                PhotoDetailScreen(
                    photo = photo,
                    preferences = preferences,
                    isOnline = telemetry.isOnline,
                    mapSnapshotProvider = container.staticMapSnapshotProvider,
                    onBack = { navController.popBackStack() },
                    onOpenOnMap = { photoId -> navController.navigate(MapRoute(focusPhotoId = photoId)) },
                    onDeleteConfirmed = { target ->
                        galleryViewModel.deletePhoto(target) {
                            navController.popBackStack()
                        }
                    }
                )
            }

            composable<MapRoute> { entry ->
                val route = entry.toRoute<MapRoute>()
                val geotaggedPhotos by mapViewModel.geotaggedPhotos.collectAsStateWithLifecycle()
                val selectedPhotoId by mapViewModel.selectedPhotoId.collectAsStateWithLifecycle()
                val telemetry by mapViewModel.telemetry.collectAsStateWithLifecycle()

                InteractiveMapScreen(
                    geotaggedPhotos = geotaggedPhotos,
                    selectedPhotoId = selectedPhotoId,
                    initialFocusPhotoId = route.focusPhotoId,
                    telemetry = telemetry,
                    preferences = preferences,
                    onSelectPhoto = { id -> mapViewModel.selectPhoto(id) },
                    onOpenPhoto = { photoId -> navController.navigate(PhotoDetailRoute(photoId)) },
                    onOpenCamera = { navController.popBackStack(CameraRoute, inclusive = false) },
                    onBack = { navController.popBackStack() },
                    mapSnapshotProvider = container.staticMapSnapshotProvider
                )
            }

            composable<SettingsRoute> {
                SettingsScreen(
                    preferences = preferences,
                    viewModel = settingsViewModel,
                    savedAddressesCount = savedAddresses.size,
                    activeCustomLabel = effectiveAddress.matchedSavedAddress?.label,
                    onBack = { navController.popBackStack() },
                    onOpenAdvanceTemplate = { navController.navigate(AdvanceTemplateRoute) },
                    onOpenSavedAddresses = { navController.navigate(SavedAddressesRoute) },
                    onOpenDiagnostics = { navController.navigate(DiagnosticsRoute) }
                )
            }

            composable<AdvanceTemplateRoute> {
                val telemetry by cameraViewModel.telemetry.collectAsStateWithLifecycle()
                val cameraUiState by cameraViewModel.uiState.collectAsStateWithLifecycle()
                AdvanceTemplateScreen(
                    preferences = preferences,
                    telemetry = telemetry,
                    weather = cameraUiState.liveWeather,
                    viewModel = settingsViewModel,
                    onBack = { navController.popBackStack() },
                    activeCustomLabel = effectiveAddress.matchedSavedAddress?.label,
                    onOpenSavedAddresses = { navController.navigate(SavedAddressesRoute) },
                    mapSnapshot = cameraUiState.liveMapSnapshot,
                    isMapLoading = cameraUiState.isLoadingMapSnapshot
                )
            }

            composable<DiagnosticsRoute> {
                val telemetry by cameraViewModel.telemetry.collectAsStateWithLifecycle()
                val cameraUiState by cameraViewModel.uiState.collectAsStateWithLifecycle()
                DiagnosticsScreen(
                    telemetry = telemetry,
                    preferences = preferences,
                    weather = cameraUiState.liveWeather,
                    latestPhoto = cameraUiState.latestPhoto,
                    onStartTelemetry = { cameraViewModel.startTelemetry() },
                    onStopTelemetry = { cameraViewModel.stopTelemetry() },
                    onRequestFreshFix = { cameraViewModel.requestFreshLocation() },
                    onBack = { navController.popBackStack() }
                )
            }

            composable<SavedAddressesRoute> {
                val telemetry by cameraViewModel.telemetry.collectAsStateWithLifecycle()
                SavedAddressesScreen(
                    savedAddresses = savedAddresses,
                    preferences = preferences,
                    liveTelemetry = telemetry,
                    effectiveAddressResult = effectiveAddress,
                    onToggleAutoApply = addressEditorViewModel::setAutoApplyWithinRadius,
                    onSelectManualOverride = addressEditorViewModel::setManualOverride,
                    onAddNew = { navController.navigate(EditAddressRoute(addressId = null)) },
                    onEditAddress = { id -> navController.navigate(EditAddressRoute(addressId = id)) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable<EditAddressRoute> { entry ->
                val route = entry.toRoute<EditAddressRoute>()
                LaunchedEffect(route.addressId) {
                    addressEditorViewModel.prepareEditor(route.addressId)
                }

                EditAddressScreen(
                    viewModel = addressEditorViewModel,
                    mapSnapshotProvider = container.staticMapSnapshotProvider,
                    isOnline = appTelemetry.isOnline,
                    onSaved = { navController.popBackStack() },
                    onDeleted = { navController.popBackStack() },
                    onBack = { navController.popBackStack() }
                )
            }
        }

        LocationOffGuardOverlay(
            reopenSignal = locationDialogReopenSignal,
            permissionSyncKey = appTelemetry.status,
            onLocationStateChanged = { isEnabled ->
                if (isEnabled) {
                    cameraViewModel.startTelemetry()
                    cameraViewModel.requestFreshLocation()
                } else {
                    container.locationTelemetryManager.refreshPermissionsAndStart()
                }
            }
        )
    }
}
