package com.example.ui.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import com.example.ui.icons.AppIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.location.LiveTelemetryState
import com.example.data.location.LocationStatus
import com.example.data.preferences.CameraLensPref
import com.example.data.preferences.FlashPref
import com.example.data.preferences.StampStyle
import com.example.data.preferences.UserPreferences
import com.example.ui.components.StampOverlayPreviewCard
import com.example.ui.theme.HudBorder
import com.example.ui.theme.HudDockScrim
import com.example.ui.theme.HudFrostedCardWhite
import com.example.ui.theme.HudScrimDark
import com.example.ui.theme.PrimaryGreen
import com.example.ui.theme.SoftMintBadge
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TelemetryMonoStyle
import com.example.util.TelemetryFormatter
import com.example.viewmodel.CameraUiState
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private const val TAG = "CameraScreen"

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenDashboard: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSavedAddresses: () -> Unit = {},
    onRequestEnableLocation: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hapticFeedback = LocalHapticFeedback.current
    val shutterFeedbackPlayer = remember(context) { ShutterFeedbackPlayer(context) }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val effectiveAddress by viewModel.effectiveAddressState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val photoCount by viewModel.photoCount.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var showExposureControls by remember { mutableStateOf(false) }
    var focusIndicatorOffset by remember { mutableStateOf<Offset?>(null) }
    var shutterFlashTrigger by remember { mutableIntStateOf(0) }
    val shutterFlashAlpha = remember { Animatable(0f) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        viewModel.markInitialPermissionsAsked()
        viewModel.refreshLocationState()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    hasCameraPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    viewModel.startTelemetry()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.stopTelemetry()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopTelemetry()
            shutterFeedbackPlayer.release()
        }
    }

    LaunchedEffect(shutterFlashTrigger) {
        if (shutterFlashTrigger > 0) {
            shutterFlashAlpha.snapTo(0f)
            shutterFlashAlpha.animateTo(
                targetValue = 0.86f,
                animationSpec = tween(durationMillis = 40, easing = LinearOutSlowInEasing)
            )
            delay(18L)
            shutterFlashAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            )
            viewModel.clearShutterFlash()
        }
    }

    LaunchedEffect(uiState.statusMessage, uiState.errorMessage) {
        if (uiState.statusMessage != null || uiState.errorMessage != null) {
            delay(2800L)
            viewModel.clearTransientMessages()
        }
    }

    LaunchedEffect(focusIndicatorOffset) {
        if (focusIndicatorOffset != null) {
            delay(1100L)
            focusIndicatorOffset = null
        }
    }

    if (!hasCameraPermission) {
        CameraPermissionGate(
            initialPromptShown = preferences.initialPermissionPromptShown,
            onRequestAllPermissions = {
                permissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.CAMERA,
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            },
            onRequestCameraOnly = {
                permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
            },
            onOpenSystemSettings = { openAppSettings(context) },
            onOpenGallery = onOpenGallery,
            onOpenSettings = onOpenSettings
        )
        return
    }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    LaunchedEffect(boundCamera, uiState.zoomRatio) {
        runCatching { boundCamera?.cameraControl?.setZoomRatio(uiState.zoomRatio) }
    }

    LaunchedEffect(imageCapture, uiState.flashMode) {
        imageCapture?.flashMode = when (uiState.flashMode) {
            FlashPref.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashPref.ON -> ImageCapture.FLASH_MODE_ON
            FlashPref.OFF -> ImageCapture.FLASH_MODE_OFF
        }
    }

    LaunchedEffect(boundCamera, uiState.exposureIndex) {
        runCatching {
            boundCamera?.cameraControl?.setExposureCompensationIndex(uiState.exposureIndex)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Live Full-Screen CameraX Viewfinder
        if (uiState.cameraUnavailableMessage == null) {
            CameraPreviewSurface(
                lens = uiState.lens,
                flashMode = uiState.flashMode,
                onCameraReady = { cam, capture ->
                    boundCamera = cam
                    imageCapture = capture
                    val zoomState = cam.cameraInfo.zoomState.value
                    val exposureRange = cam.cameraInfo.exposureState.exposureCompensationRange
                    viewModel.updateCameraHardwareCapabilities(
                        hasFlash = cam.cameraInfo.hasFlashUnit(),
                        minZoom = zoomState?.minZoomRatio ?: 1.0f,
                        maxZoom = zoomState?.maxZoomRatio ?: 4.0f,
                        minExposure = exposureRange.lower,
                        maxExposure = exposureRange.upper
                    )
                },
                onCameraError = { msg -> viewModel.reportCameraUnavailable(msg) },
                onTapToFocus = { x, y, previewView ->
                    focusIndicatorOffset = Offset(x, y)
                    val cam = boundCamera ?: return@CameraPreviewSurface
                    val point = previewView.meteringPointFactory.createPoint(x, y)
                    val action = FocusMeteringAction.Builder(point)
                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                        .build()
                    runCatching { cam.cameraControl.startFocusAndMetering(action) }
                    if (uiState.maxExposureIndex > uiState.minExposureIndex) {
                        showExposureControls = true
                    }
                },
                onPinchZoom = { scaleFactor ->
                    viewModel.setZoomRatio(uiState.zoomRatio * scaleFactor)
                }
            )
        } else {
            CameraUnavailablePlaceholder(
                message = uiState.cameraUnavailableMessage ?: "Camera unavailable",
                onOpenGallery = onOpenGallery
            )
        }

        // 2. Optional Rule-of-Thirds Grid Overlay
        if (uiState.showGridLines) {
            CameraGridOverlay(modifier = Modifier.fillMaxSize())
        }

        // 3. Tap-to-Focus Reticle
        focusIndicatorOffset?.let { offset ->
            val halfPx = with(LocalDensity.current) { 30.dp.toPx() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (offset.x - halfPx).roundToInt(),
                            (offset.y - halfPx).roundToInt()
                        )
                    }
                    .size(60.dp)
                    .border(2.dp, PrimaryGreen, CircleShape)
            )
        }

        // 4. Visual Shutter Flash Burst & Emerald Frame Pulse
        val flashProgress = shutterFlashAlpha.value
        if (flashProgress > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flashProgress))
                    .border(
                        width = 5.dp,
                        color = PrimaryGreen.copy(alpha = (flashProgress * 1.15f).coerceAtMost(1f))
                    )
                    .testTag("camera_shutter_flash_overlay")
            )
        }

        // 5. TOP FLOATING FROSTED PILLS
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Frosted GPS Status Capsule with Breathing Pulse Dot
                GpsStatusPill(
                    telemetry = telemetry,
                    preferences = preferences,
                    onClick = {
                        if (telemetry.status == LocationStatus.PERMISSION_DENIED) {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        } else if (telemetry.status == LocationStatus.GPS_DISABLED) {
                            onRequestEnableLocation()
                        } else {
                            viewModel.requestFreshLocation()
                        }
                    }
                )

                // Right Unified Frosted Action Capsule (Home, Grid, Flash, Settings)
                Surface(
                    color = HudScrimDark,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, HudBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HudCapsuleIconButton(
                            icon = Icons.Default.Home,
                            contentDescription = stringResource(R.string.cd_dashboard_shortcut),
                            testTag = "camera_dashboard_button",
                            onClick = onOpenDashboard
                        )
                        HudCapsuleIconButton(
                            icon = if (uiState.showGridLines) AppIcons.GridOn else AppIcons.GridOff,
                            contentDescription = stringResource(R.string.cd_grid_toggle),
                            testTag = "camera_grid_button",
                            tint = if (uiState.showGridLines) PrimaryGreen else Color.White,
                            onClick = { viewModel.toggleGridLines() }
                        )
                        HudCapsuleIconButton(
                            icon = when (uiState.flashMode) {
                                FlashPref.AUTO -> AppIcons.FlashAuto
                                FlashPref.ON -> AppIcons.FlashOn
                                FlashPref.OFF -> AppIcons.FlashOff
                            },
                            contentDescription = stringResource(R.string.cd_flash),
                            testTag = "camera_flash_button",
                            tint = when {
                                !uiState.hasFlashUnit -> Color.White.copy(alpha = 0.4f)
                                uiState.flashMode == FlashPref.ON -> PrimaryGreen
                                else -> Color.White
                            },
                            onClick = { viewModel.cycleFlashMode() }
                        )
                        HudCapsuleIconButton(
                            icon = Icons.Default.Settings,
                            contentDescription = stringResource(R.string.cd_settings_shortcut),
                            testTag = "camera_settings_button",
                            onClick = onOpenSettings
                        )
                    }
                }
            }

            // Secondary Status & Map Quick Pill Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!telemetry.isOnline) {
                        Surface(
                            color = StatusWarning.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("camera_offline_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.CloudOff,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = stringResource(R.string.gps_status_offline),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (telemetry.status == LocationStatus.PERMISSION_DENIED) {
                        Surface(
                            color = HudScrimDark,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .clickable {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                                .testTag("camera_gps_denied_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.LocationOff,
                                    contentDescription = null,
                                    tint = StatusWarning,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "GPS off • Tap to enable",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                // Floating Frosted Address & Map Pills
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val customMatch = effectiveAddress.matchedSavedAddress
                    Surface(
                        color = HudScrimDark,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(
                            1.dp,
                            if (customMatch != null) PrimaryGreen.copy(alpha = 0.75f) else HudBorder
                        ),
                        modifier = Modifier
                            .clickable(onClick = onOpenSavedAddresses)
                            .testTag("camera_address_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Edit,
                                contentDescription = "Custom address",
                                tint = if (customMatch != null) PrimaryGreen else Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = customMatch?.label ?: "Address",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 116.dp)
                            )
                        }
                    }

                    Surface(
                        color = HudScrimDark,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, HudBorder),
                        modifier = Modifier
                            .clickable(onClick = onOpenMap)
                            .testTag("camera_map_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Map,
                                contentDescription = stringResource(R.string.cd_map_shortcut),
                                tint = PrimaryGreen,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.nav_map),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // 6. BOTTOM FLOATING STAMP PREVIEW, ZOOM RAIL & SLEEK SHUTTER DOCK
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val toastText = uiState.errorMessage ?: uiState.statusMessage
            AnimatedVisibility(
                visible = toastText != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    color = if (uiState.errorMessage != null) StatusError else PrimaryGreen,
                    shape = RoundedCornerShape(50),
                    shadowElevation = 4.dp
                ) {
                    Text(
                        text = toastText.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            AnimatedVisibility(visible = showExposureControls && uiState.maxExposureIndex > uiState.minExposureIndex) {
                Surface(
                    color = HudScrimDark,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, HudBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth(0.78f)
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.WbSunny,
                            contentDescription = "Exposure",
                            tint = PrimaryGreen,
                            modifier = Modifier.size(17.dp)
                        )
                        Slider(
                            value = uiState.exposureIndex.toFloat(),
                            onValueChange = { viewModel.setExposureIndex(it.roundToInt()) },
                            valueRange = uiState.minExposureIndex.toFloat()..uiState.maxExposureIndex.toFloat(),
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = PrimaryGreen,
                                activeTrackColor = PrimaryGreen
                            )
                        )
                    }
                }
            }

            // Slim Floating Frosted Live GPS Stamp Preview Card
            LiveGpsStampPreviewCard(
                telemetry = telemetry,
                uiState = uiState,
                preferences = preferences
            )

            // Floating Frosted Zoom Pill
            ZoomSelectorRow(
                currentZoom = uiState.zoomRatio,
                minZoom = uiState.minZoomRatio,
                maxZoom = uiState.maxZoomRatio,
                onSelectZoom = { viewModel.setZoomRatio(it) }
            )

            // Sleek Floating Minimal Shutter Dock
            Surface(
                color = HudDockScrim,
                shape = RoundedCornerShape(40.dp),
                border = BorderStroke(1.dp, HudBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GalleryThumbnailShortcut(
                        latestUri = uiState.latestPhoto?.mediaStoreUri,
                        photoCount = photoCount,
                        onClick = onOpenGallery
                    )

                    ShutterButton(
                        isCapturing = uiState.isCapturing,
                        enabled = !uiState.isCapturing && imageCapture != null && uiState.cameraUnavailableMessage == null,
                        onClick = {
                            val capture = imageCapture ?: return@ShutterButton
                            if (preferences.shutterSoundEnabled) {
                                shutterFeedbackPlayer.playShutterClick()
                            }
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            shutterFlashTrigger += 1
                            viewModel.onCaptureStarted()
                            val executor = ContextCompat.getMainExecutor(context)
                            capture.takePicture(
                                executor,
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        try {
                                            val rotation = image.imageInfo.rotationDegrees
                                            val buffer = image.planes[0].buffer
                                            val bytes = ByteArray(buffer.remaining())
                                            buffer.get(bytes)
                                            viewModel.processCapturedImage(
                                                jpegBytes = bytes,
                                                rotationDegrees = rotation,
                                                isFrontLens = uiState.lens == CameraLensPref.FRONT
                                            )
                                        } catch (e: Exception) {
                                            Log.e(TAG, "Error reading captured frame", e)
                                            viewModel.onCaptureFailed("Unable to process captured image.")
                                        } finally {
                                            image.close()
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        Log.e(TAG, "CameraX capture error", exception)
                                        viewModel.onCaptureFailed(
                                            exception.localizedMessage ?: "Camera capture failed."
                                        )
                                    }
                                }
                            )
                        }
                    )

                    Surface(
                        color = Color.White.copy(alpha = 0.12f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, HudBorder),
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .clickable { viewModel.toggleLens() }
                            .testTag("camera_switch_lens_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.Cameraswitch,
                                contentDescription = stringResource(R.string.cd_switch_camera),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraPreviewSurface(
    lens: CameraLensPref,
    flashMode: FlashPref,
    onCameraReady: (Camera, ImageCapture) -> Unit,
    onCameraError: (String) -> Unit,
    onTapToFocus: (Float, Float, PreviewView) -> Unit,
    onPinchZoom: (Float) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(lens) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener(
            {
                try {
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setFlashMode(
                            when (flashMode) {
                                FlashPref.AUTO -> ImageCapture.FLASH_MODE_AUTO
                                FlashPref.ON -> ImageCapture.FLASH_MODE_ON
                                FlashPref.OFF -> ImageCapture.FLASH_MODE_OFF
                            }
                        )
                        .build()

                    val selector = if (lens == CameraLensPref.FRONT) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    val finalSelector = if (cameraProvider.hasCamera(selector)) {
                        selector
                    } else if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    } else if (cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        onCameraError("No available camera hardware was detected on this device.")
                        return@addListener
                    }

                    cameraProvider.unbindAll()
                    val camera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        finalSelector,
                        preview,
                        capture
                    )
                    onCameraReady(camera, capture)
                } catch (e: Exception) {
                    Log.e(TAG, "CameraX binding failed", e)
                    onCameraError("Camera unavailable: ${e.localizedMessage ?: "hardware busy"}")
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    AndroidView(
        factory = {
            val scaleDetector = ScaleGestureDetector(
                context,
                object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    override fun onScale(detector: ScaleGestureDetector): Boolean {
                        onPinchZoom(detector.scaleFactor)
                        return true
                    }
                }
            )
            previewView.setOnTouchListener { view, event ->
                scaleDetector.onTouchEvent(event)
                if (event.action == MotionEvent.ACTION_UP && !scaleDetector.isInProgress) {
                    onTapToFocus(event.x, event.y, previewView)
                    view.performClick()
                }
                true
            }
            previewView
        },
        modifier = Modifier
            .fillMaxSize()
            .testTag("camera_preview_surface")
    )
}

@Composable
private fun GpsStatusPill(
    telemetry: LiveTelemetryState,
    preferences: UserPreferences,
    onClick: () -> Unit
) {
    val (dotColor, shouldPulse, label) = when (telemetry.status) {
        LocationStatus.ACCURATE -> {
            val acc = if (preferences.showGpsAccuracyIndicator && telemetry.accuracyMeters != null) {
                " ${TelemetryFormatter.formatAccuracy(telemetry.accuracyMeters, preferences.unitSystem)}"
            } else ""
            Triple(PrimaryGreen, true, "GPS$acc")
        }
        LocationStatus.APPROXIMATE -> {
            val acc = if (preferences.showGpsAccuracyIndicator && telemetry.accuracyMeters != null) {
                " ${TelemetryFormatter.formatAccuracy(telemetry.accuracyMeters, preferences.unitSystem)}"
            } else ""
            Triple(StatusWarning, false, "Approx$acc")
        }
        LocationStatus.STALE -> {
            val age = TelemetryFormatter.formatFixAgeSeconds(telemetry.fixTimestampMillis)
            val ageLabel = age?.let { " ${it}s" } ?: ""
            Triple(StatusWarning, false, "Stale$ageLabel")
        }
        LocationStatus.ACQUIRING -> Triple(Color(0xFF38BDF8), true, "Acquiring…")
        LocationStatus.GPS_DISABLED -> Triple(StatusError, false, "GPS Off")
        LocationStatus.PERMISSION_DENIED -> Triple(StatusError, false, "No GPS")
        LocationStatus.AUTO_DISABLED -> Triple(Color(0xFF94A3B8), false, "GPS Paused")
    }

    val pulseTransition = rememberInfiniteTransition(label = "gps_dot_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "gps_dot_alpha"
    )

    Surface(
        color = HudScrimDark,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, HudBorder),
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag("camera_gps_status_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = if (shouldPulse) pulseAlpha else 1f))
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LiveGpsStampPreviewCard(
    telemetry: LiveTelemetryState,
    uiState: CameraUiState,
    preferences: UserPreferences
) {
    StampOverlayPreviewCard(
        preferences = preferences,
        telemetry = telemetry,
        weather = uiState.liveWeather,
        mapSnapshot = uiState.liveMapSnapshot,
        isMapLoading = uiState.isLoadingMapSnapshot,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("camera_live_stamp_preview")
    )
}

@Composable
private fun ZoomSelectorRow(
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    onSelectZoom: (Float) -> Unit
) {
    val stops = remember(minZoom, maxZoom) {
        buildList {
            if (minZoom <= 0.65f) add(0.5f)
            add(1.0f)
            if (maxZoom >= 2.0f) add(2.0f)
            if (maxZoom >= 5.0f) add(5.0f) else if (maxZoom >= 3.0f) add(3.0f)
        }
    }

    Surface(
        color = HudScrimDark,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, HudBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            stops.forEach { stop ->
                val selected = kotlin.math.abs(currentZoom - stop) < 0.25f
                val label = if (stop == stop.toInt().toFloat()) "${stop.toInt()}x" else "${stop}x"
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (selected) PrimaryGreen else Color.Transparent)
                        .clickable { onSelectZoom(stop) }
                        .testTag("zoom_chip_$label"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun ShutterButton(
    isCapturing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (isCapturing) 0.90f else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "shutter_scale"
    )

    Box(
        modifier = Modifier
            .size(76.dp)
            .scale(scale)
            .clip(CircleShape)
            .border(3.5.dp, Color.White, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(if (enabled) PrimaryGreen else PrimaryGreen.copy(alpha = 0.55f))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("camera_shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        if (isCapturing) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.8.dp,
                modifier = Modifier.size(28.dp)
            )
        } else {
            Icon(
                imageVector = AppIcons.CameraAlt,
                contentDescription = stringResource(R.string.cd_shutter),
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun GalleryThumbnailShortcut(
    latestUri: String?,
    photoCount: Int,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .border(1.5.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("camera_gallery_shortcut"),
        contentAlignment = Alignment.Center
    ) {
        if (!latestUri.isNullOrBlank()) {
            AsyncImage(
                model = Uri.parse(latestUri),
                contentDescription = stringResource(R.string.cd_gallery_shortcut),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = AppIcons.PhotoLibrary,
                contentDescription = stringResource(R.string.cd_gallery_shortcut),
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }

        if (photoCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PrimaryGreen)
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(
                    text = if (photoCount > 99) "99+" else photoCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun HudCapsuleIconButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun CameraGridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeColor = Color.White.copy(alpha = 0.30f)
        val strokeWidth = 1.dp.toPx()
        val thirdW = size.width / 3f
        val thirdH = size.height / 3f
        drawLine(strokeColor, Offset(thirdW, 0f), Offset(thirdW, size.height), strokeWidth)
        drawLine(strokeColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), strokeWidth)
        drawLine(strokeColor, Offset(0f, thirdH), Offset(size.width, thirdH), strokeWidth)
        drawLine(strokeColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), strokeWidth)
    }
}

@Composable
private fun CameraUnavailablePlaceholder(
    message: String,
    onOpenGallery: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shadowElevation = 2.dp
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = AppIcons.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Text(
                    text = "Camera Unavailable",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onOpenGallery,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Open Gallery")
                }
            }
        }
    }
}


private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    )
    runCatching { context.startActivity(intent) }
}
