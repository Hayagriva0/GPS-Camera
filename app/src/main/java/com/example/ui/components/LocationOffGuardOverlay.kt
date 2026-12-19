package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.icons.AppIcons
import com.example.ui.theme.StatusWarning
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority

/**
 * Checks whether system-level device Location services are currently enabled.
 */
fun isDeviceLocationEnabled(context: Context): Boolean {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        ?: return false
    return runCatching { LocationManagerCompat.isLocationEnabled(manager) }.getOrDefault(false)
}

private fun hasAnyLocationPermission(context: Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    return fine || coarse
}

private fun openSystemLocationSettings(context: Context) {
    runCatching {
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
    }
}

/**
 * Triggers Google Play Services' native one-tap "Turn on device location" prompt when available,
 * automatically falling back to Android's Location Settings screen if direct resolution is unavailable.
 */
fun requestTurnOnLocationOneTap(
    context: Context,
    onLaunchResolution: (IntentSenderRequest) -> Unit,
    onAlreadyEnabled: () -> Unit
) {
    val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L).build()
    val settingsRequest = LocationSettingsRequest.Builder()
        .addLocationRequest(locationRequest)
        .setAlwaysShow(true)
        .build()

    LocationServices.getSettingsClient(context)
        .checkLocationSettings(settingsRequest)
        .addOnSuccessListener {
            onAlreadyEnabled()
        }
        .addOnFailureListener { exception ->
            if (exception is ResolvableApiException) {
                runCatching {
                    val intentSenderRequest = IntentSenderRequest.Builder(exception.resolution).build()
                    onLaunchResolution(intentSenderRequest)
                }.onFailure {
                    openSystemLocationSettings(context)
                }
            } else {
                openSystemLocationSettings(context)
            }
        }
}

/**
 * App-wide reactive Location-Off guard.
 *
 * Monitors Android's system Location switch in real time via provider broadcasts and lifecycle
 * resume callbacks. Whenever Location is off (and location permission has been granted so it never
 * collides with first-run permission onboarding), it presents a minimal centered Material 3 dialog.
 * If dismissed with "Not now", a tiny unobtrusive reopen pill floats below the status bar until
 * Location is switched back on.
 */
@Composable
fun LocationOffGuardOverlay(
    reopenSignal: Int = 0,
    permissionSyncKey: Any? = null,
    onLocationStateChanged: (isEnabled: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isLocationEnabled by remember { mutableStateOf(isDeviceLocationEnabled(context)) }
    var hasLocationPermission by remember { mutableStateOf(hasAnyLocationPermission(context)) }
    var isDismissedForNow by rememberSaveable { mutableStateOf(false) }

    fun syncLocationState() {
        val prevEnabled = isLocationEnabled
        val nowEnabled = isDeviceLocationEnabled(context)
        hasLocationPermission = hasAnyLocationPermission(context)
        isLocationEnabled = nowEnabled
        if (nowEnabled && !prevEnabled) {
            isDismissedForNow = false
            onLocationStateChanged(true)
        } else if (!nowEnabled && prevEnabled) {
            isDismissedForNow = false
            onLocationStateChanged(false)
        }
    }

    // Re-check whenever external permission/telemetry state changes (e.g. right after onboarding grant)
    LaunchedEffect(permissionSyncKey) {
        syncLocationState()
    }

    // Allow callers (e.g. Camera HUD GPS Disabled pill) to reopen the dialog on demand
    LaunchedEffect(reopenSignal) {
        if (reopenSignal > 0) {
            syncLocationState()
            if (!isDeviceLocationEnabled(context)) {
                isDismissedForNow = false
            }
        }
    }

    // Real-time system broadcast observer + ON_RESUME check
    DisposableEffect(context, lifecycleOwner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                syncLocationState()
            }
        }
        val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                addAction(LocationManager.MODE_CHANGED_ACTION)
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                syncLocationState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    // Native one-tap Play Services location resolution launcher
    val resolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            isLocationEnabled = true
            isDismissedForNow = false
            onLocationStateChanged(true)
        } else {
            syncLocationState()
        }
    }

    val shouldGuard = hasLocationPermission && !isLocationEnabled
    val showDialog = shouldGuard && !isDismissedForNow
    val showReopenPill = shouldGuard && isDismissedForNow

    Box(modifier = modifier.fillMaxSize()) {
        // Tiny unobtrusive reopen pill when dismissed while Location remains off
        AnimatedVisibility(
            visible = showReopenPill,
            enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) +
                slideInVertically(
                    initialOffsetY = { -it / 2 },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { -it / 2 }),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp)
        ) {
            LocationOffReopenPill(
                onClick = { isDismissedForNow = false }
            )
        }
    }

    if (showDialog) {
        LocationOffDialog(
            onTurnOnClick = {
                requestTurnOnLocationOneTap(
                    context = context,
                    onLaunchResolution = { request -> resolutionLauncher.launch(request) },
                    onAlreadyEnabled = {
                        isLocationEnabled = true
                        isDismissedForNow = false
                        onLocationStateChanged(true)
                    }
                )
            },
            onOpenSettingsClick = {
                openSystemLocationSettings(context)
            },
            onDismiss = {
                isDismissedForNow = true
            }
        )
    }
}

@Composable
private fun LocationOffDialog(
    onTurnOnClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val warningColor = StatusWarning
    val warningSoft = warningColor.copy(alpha = 0.14f)
    val warningHalo = warningColor.copy(alpha = 0.06f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .widthIn(max = 336.dp)
                .testTag("location_off_dialog"),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Layered calm circular GPS-Off emblem
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(warningSoft, warningHalo)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(warningSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AppIcons.GpsOff,
                            contentDescription = stringResource(R.string.cd_location_off_icon),
                            tint = warningColor,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = stringResource(R.string.location_off_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.location_off_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(22.dp))

                // Primary 1-tap Turn On Location button
                Button(
                    onClick = onTurnOnClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("location_off_turn_on_button"),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.GpsFixed,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.location_off_turn_on),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Compact uncluttered secondary actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onOpenSettingsClick,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("location_off_settings_button")
                    ) {
                        Text(
                            text = stringResource(R.string.location_off_open_settings),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("location_off_dismiss_button")
                    ) {
                        Text(
                            text = stringResource(R.string.location_off_not_now),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationOffReopenPill(
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .testTag("location_off_reopen_pill"),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f),
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(StatusWarning)
            )
            Icon(
                imageVector = AppIcons.GpsOff,
                contentDescription = stringResource(R.string.cd_location_off_icon),
                tint = StatusWarning,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = stringResource(R.string.location_off_pill_label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.inverseOnSurface
            )
        }
    }
}
