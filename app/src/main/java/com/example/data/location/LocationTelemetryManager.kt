package com.example.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.util.TelemetryFormatter
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

private const val TAG = "LocationTelemetry"
private const val CACHED_ADDRESS_MAX_DISTANCE_M = 120f

enum class LocationStatus {
    ACCURATE,
    APPROXIMATE,
    STALE,
    ACQUIRING,
    GPS_DISABLED,
    PERMISSION_DENIED,
    AUTO_DISABLED
}

data class ResolvedAddress(
    val fullAddress: String,
    val streetAddress: String?,
    val city: String?,
    val state: String?,
    val country: String?,
    val fromCache: Boolean = false
)

data class LiveTelemetryState(
    val status: LocationStatus = LocationStatus.ACQUIRING,
    val hasFineLocationPermission: Boolean = false,
    val hasCoarseLocationPermission: Boolean = false,
    val isGpsProviderEnabled: Boolean = true,
    val isOnline: Boolean = true,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val altitudeMeters: Double? = null,
    val fixTimestampMillis: Long? = null,
    val fixElapsedRealtimeNanos: Long? = null,
    val locationProvider: String? = null,
    val compassDegrees: Float? = null,
    val compassCardinal: String? = null,
    val magneticFieldMicroTesla: Float? = null,
    val address: ResolvedAddress? = null
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null

    val hasAnyLocationPermission: Boolean
        get() = hasFineLocationPermission || hasCoarseLocationPermission
}

class LocationTelemetryManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(appContext)
    private val sensorManager =
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _telemetry = MutableStateFlow(
        LiveTelemetryState(
            isOnline = checkCurrentConnectivity(),
            isGpsProviderEnabled = isLocationProviderEnabled()
        )
    )
    val telemetry: StateFlow<LiveTelemetryState> = _telemetry.asStateFlow()

    private var isLocationActive = false
    private var isCompassActive = false
    private var isNetworkRegistered = false
    private var autoLocationEnabled = true
    private var stalenessWatchdogJob: Job? = null

    @Volatile private var lastGeocodedLat: Double? = null
    @Volatile private var lastGeocodedLng: Double? = null
    @Volatile private var cachedAddress: ResolvedAddress? = null
    @Volatile private var lastGeocodeAttemptMs: Long = 0L

    private val accelValues = FloatArray(3)
    private val magnetValues = FloatArray(3)
    private var hasAccel = false
    private var hasMagnet = false
    private var smoothedAzimuth: Float? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            handleLocationUpdate(location)
        }
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val azimuthDeg = when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR -> {
                    val rotationMatrix = FloatArray(9)
                    val orientation = FloatArray(3)
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    SensorManager.getOrientation(rotationMatrix, orientation)
                    Math.toDegrees(orientation[0].toDouble()).toFloat()
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    System.arraycopy(event.values, 0, accelValues, 0, 3)
                    hasAccel = true
                    computeAccelMagnetAzimuth() ?: return
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    System.arraycopy(event.values, 0, magnetValues, 0, 3)
                    hasMagnet = true
                    val mx = event.values[0]
                    val my = event.values[1]
                    val mz = event.values[2]
                    val magnitude = kotlin.math.sqrt(mx * mx + my * my + mz * mz)
                    _telemetry.update { state ->
                        if (state.magneticFieldMicroTesla != null &&
                            kotlin.math.abs(state.magneticFieldMicroTesla - magnitude) < 1.5f
                        ) {
                            state
                        } else {
                            state.copy(magneticFieldMicroTesla = magnitude)
                        }
                    }
                    computeAccelMagnetAzimuth() ?: return
                }
                else -> return
            }

            val normalized = ((azimuthDeg % 360f) + 360f) % 360f
            val prev = smoothedAzimuth
            val next = if (prev == null) {
                normalized
            } else {
                var diff = normalized - prev
                if (diff > 180f) diff -= 360f
                if (diff < -180f) diff += 360f
                (((prev + diff * 0.18f) % 360f) + 360f) % 360f
            }
            smoothedAzimuth = next
            val cardinal = TelemetryFormatter.azimuthToCardinal(next)
            _telemetry.update { state ->
                if (state.compassDegrees != null && kotlin.math.abs(state.compassDegrees - next) < 1.5f) {
                    state
                } else {
                    state.copy(compassDegrees = next, compassCardinal = cardinal)
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _telemetry.update { it.copy(isOnline = true) }
            val current = _telemetry.value
            if (current.latitude != null && current.longitude != null &&
                (current.address == null || current.address.fromCache)
            ) {
                triggerReverseGeocode(current.latitude, current.longitude, force = true)
            }
        }

        override fun onLost(network: Network) {
            _telemetry.update { it.copy(isOnline = checkCurrentConnectivity()) }
        }
    }

    private fun computeAccelMagnetAzimuth(): Float? {
        if (!hasAccel || !hasMagnet) return null
        val r = FloatArray(9)
        val i = FloatArray(9)
        if (!SensorManager.getRotationMatrix(r, i, accelValues, magnetValues)) return null
        val orientation = FloatArray(3)
        SensorManager.getOrientation(r, orientation)
        return Math.toDegrees(orientation[0].toDouble()).toFloat()
    }

    fun setAutoLocationEnabled(enabled: Boolean) {
        autoLocationEnabled = enabled
        if (!enabled) {
            stopLocationUpdates()
            _telemetry.update { it.copy(status = LocationStatus.AUTO_DISABLED) }
        } else {
            refreshPermissionsAndStart()
        }
    }

    fun startTracking() {
        registerNetworkCallback()
        startCompass()
        refreshPermissionsAndStart()
    }

    fun stopTracking() {
        stopLocationUpdates()
        stopCompass()
        unregisterNetworkCallback()
    }

    fun refreshPermissionsAndStart() {
        val hasFine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val gpsEnabled = isLocationProviderEnabled()
        val online = checkCurrentConnectivity()

        _telemetry.update { current ->
            val newStatus = when {
                !autoLocationEnabled -> LocationStatus.AUTO_DISABLED
                !hasFine && !hasCoarse -> LocationStatus.PERMISSION_DENIED
                !gpsEnabled -> LocationStatus.GPS_DISABLED
                current.hasCoordinates -> evaluateLocationQuality(
                    accuracy = current.accuracyMeters,
                    hasFine = hasFine,
                    fixTimeMillis = current.fixTimestampMillis,
                    fixElapsedNanos = current.fixElapsedRealtimeNanos
                )
                else -> LocationStatus.ACQUIRING
            }
            current.copy(
                hasFineLocationPermission = hasFine,
                hasCoarseLocationPermission = hasCoarse,
                isGpsProviderEnabled = gpsEnabled,
                isOnline = online,
                status = newStatus,
                latitude = if (!hasFine && !hasCoarse) null else current.latitude,
                longitude = if (!hasFine && !hasCoarse) null else current.longitude,
                accuracyMeters = if (!hasFine && !hasCoarse) null else current.accuracyMeters,
                altitudeMeters = if (!hasFine && !hasCoarse) null else current.altitudeMeters,
                fixTimestampMillis = if (!hasFine && !hasCoarse) null else current.fixTimestampMillis,
                fixElapsedRealtimeNanos = if (!hasFine && !hasCoarse) null else current.fixElapsedRealtimeNanos,
                locationProvider = if (!hasFine && !hasCoarse) null else current.locationProvider,
                address = if (!hasFine && !hasCoarse) null else current.address
            )
        }

        if (autoLocationEnabled && (hasFine || hasCoarse) && gpsEnabled) {
            startLocationUpdates(hasFine)
        } else {
            stopLocationUpdates()
        }
    }

    @SuppressLint("MissingPermission")
    fun requestFreshFix() {
        val state = _telemetry.value
        if (!autoLocationEnabled || !state.hasAnyLocationPermission || !isLocationProviderEnabled()) {
            refreshPermissionsAndStart()
            return
        }
        val priority = if (state.hasFineLocationPermission) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }
        try {
            fusedClient.getCurrentLocation(priority, null)
                .addOnSuccessListener { location ->
                    if (location != null) {
                        handleLocationUpdate(location)
                    }
                }
                .addOnFailureListener { error ->
                    Log.w(TAG, "Fresh location request failed", error)
                }
        } catch (e: SecurityException) {
            Log.e(TAG, "Location permission missing during fresh fix", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates(hasFine: Boolean) {
        if (isLocationActive) return
        val priority = if (hasFine) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }
        val request = LocationRequest.Builder(priority, 3_000L)
            .setMinUpdateIntervalMillis(1_500L)
            .setMaxUpdateDelayMillis(5_000L)
            .build()

        try {
            fusedClient.lastLocation.addOnSuccessListener { lastLoc ->
                if (lastLoc != null && _telemetry.value.latitude == null) {
                    handleLocationUpdate(lastLoc)
                    // If the cached lastLocation is already stale, proactively pull a fresh fix
                    val cachedAge = TelemetryFormatter.computeFixAgeSeconds(
                        fixTimestampMillis = lastLoc.time.takeIf { it > 0L },
                        fixElapsedRealtimeNanos = lastLoc.elapsedRealtimeNanos.takeIf { it > 0L },
                        nowElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                    )
                    if (cachedAge != null && cachedAge > TelemetryFormatter.STALE_FIX_THRESHOLD_SECONDS) {
                        requestFreshFix()
                    }
                } else if (lastLoc == null) {
                    requestFreshFix()
                }
            }
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            isLocationActive = true
            startStalenessWatchdog()
        } catch (e: SecurityException) {
            Log.e(TAG, "Location permission denied when starting updates", e)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start location updates", e)
        }
    }

    private fun startStalenessWatchdog() {
        stalenessWatchdogJob?.cancel()
        stalenessWatchdogJob = scope.launch {
            while (isActive && isLocationActive) {
                delay(15_000L)
                val current = _telemetry.value
                if (current.hasCoordinates && autoLocationEnabled && current.hasAnyLocationPermission) {
                    val refreshedQuality = evaluateLocationQuality(
                        accuracy = current.accuracyMeters,
                        hasFine = current.hasFineLocationPermission,
                        fixTimeMillis = current.fixTimestampMillis,
                        fixElapsedNanos = current.fixElapsedRealtimeNanos
                    )
                    if (refreshedQuality != current.status) {
                        _telemetry.update { it.copy(status = refreshedQuality) }
                    }
                }
            }
        }
    }

    private fun stopLocationUpdates() {
        stalenessWatchdogJob?.cancel()
        stalenessWatchdogJob = null
        if (!isLocationActive) return
        runCatching { fusedClient.removeLocationUpdates(locationCallback) }
        isLocationActive = false
    }

    private fun startCompass() {
        if (isCompassActive || sensorManager == null) return
        val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val magnetSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (rotationSensor != null) {
            sensorManager.registerListener(sensorListener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
            if (magnetSensor != null) {
                sensorManager.registerListener(sensorListener, magnetSensor, SensorManager.SENSOR_DELAY_UI)
            }
            isCompassActive = true
        } else {
            val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accel != null && magnetSensor != null) {
                sensorManager.registerListener(sensorListener, accel, SensorManager.SENSOR_DELAY_UI)
                sensorManager.registerListener(sensorListener, magnetSensor, SensorManager.SENSOR_DELAY_UI)
                isCompassActive = true
            } else if (magnetSensor != null) {
                sensorManager.registerListener(sensorListener, magnetSensor, SensorManager.SENSOR_DELAY_UI)
                isCompassActive = true
            }
        }
    }

    private fun stopCompass() {
        if (!isCompassActive) return
        sensorManager?.unregisterListener(sensorListener)
        isCompassActive = false
    }

    private fun registerNetworkCallback() {
        val cm = connectivityManager ?: return
        if (isNetworkRegistered) return
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, networkCallback)
            isNetworkRegistered = true
        }.onFailure {
            Log.w(TAG, "Unable to register network callback", it)
        }
    }

    private fun unregisterNetworkCallback() {
        if (!isNetworkRegistered) return
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        isNetworkRegistered = false
    }

    private fun handleLocationUpdate(location: Location) {
        val currentState = _telemetry.value
        val fixTime = if (location.time > 0L) location.time else System.currentTimeMillis()
        val fixElapsedNanos = location.elapsedRealtimeNanos.takeIf { it > 0L }
        val accuracy = if (location.hasAccuracy()) location.accuracy else null
        val altitude = if (location.hasAltitude()) location.altitude else null
        val quality = evaluateLocationQuality(
            accuracy = accuracy,
            hasFine = currentState.hasFineLocationPermission,
            fixTimeMillis = fixTime,
            fixElapsedNanos = fixElapsedNanos
        )

        val validCached = getReliableCachedAddress(location.latitude, location.longitude)

        _telemetry.update { state ->
            state.copy(
                status = quality,
                isGpsProviderEnabled = isLocationProviderEnabled(),
                isOnline = checkCurrentConnectivity(),
                latitude = location.latitude,
                longitude = location.longitude,
                accuracyMeters = accuracy,
                altitudeMeters = altitude,
                fixTimestampMillis = fixTime,
                fixElapsedRealtimeNanos = fixElapsedNanos,
                locationProvider = location.provider,
                address = validCached ?: state.address?.takeIf {
                    isWithinCacheRadius(location.latitude, location.longitude)
                }
            )
        }

        triggerReverseGeocode(location.latitude, location.longitude, force = false)
    }

    private fun evaluateLocationQuality(
        accuracy: Float?,
        hasFine: Boolean,
        fixTimeMillis: Long?,
        fixElapsedNanos: Long? = null
    ): LocationStatus {
        return TelemetryFormatter.evaluateLocationQuality(
            accuracyMeters = accuracy,
            hasFinePermission = hasFine,
            fixTimestampMillis = fixTimeMillis,
            nowMillis = System.currentTimeMillis(),
            fixElapsedRealtimeNanos = fixElapsedNanos,
            nowElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        )
    }

    private fun isWithinCacheRadius(lat: Double, lng: Double): Boolean {
        val prevLat = lastGeocodedLat ?: return false
        val prevLng = lastGeocodedLng ?: return false
        val results = FloatArray(1)
        Location.distanceBetween(prevLat, prevLng, lat, lng, results)
        return results[0] <= CACHED_ADDRESS_MAX_DISTANCE_M
    }

    private fun getReliableCachedAddress(lat: Double, lng: Double): ResolvedAddress? {
        val cached = cachedAddress ?: return null
        return if (isWithinCacheRadius(lat, lng)) {
            cached.copy(fromCache = true)
        } else {
            null
        }
    }

    private fun triggerReverseGeocode(lat: Double, lng: Double, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && isWithinCacheRadius(lat, lng) && cachedAddress != null) return
        if (!force && now - lastGeocodeAttemptMs < 8_000L) return
        if (!checkCurrentConnectivity()) return

        lastGeocodeAttemptMs = now
        scope.launch {
            val resolved = reverseGeocode(appContext, lat, lng)
            if (resolved != null) {
                lastGeocodedLat = lat
                lastGeocodedLng = lng
                cachedAddress = resolved
                _telemetry.update { it.copy(address = resolved) }
            }
        }
    }

    /**
     * Performs a bounded on-demand reverse geocode for rapid first-shot captures or
     * live diagnostics, updating the in-memory address cache and telemetry state on success.
     */
    suspend fun resolveAddressNow(
        latitude: Double,
        longitude: Double,
        timeoutMs: Long = 2_500L
    ): ResolvedAddress? {
        if (!checkCurrentConnectivity()) return null
        val resolved = withTimeoutOrNull(timeoutMs) {
            reverseGeocode(appContext, latitude, longitude)
        }
        if (resolved != null) {
            lastGeocodedLat = latitude
            lastGeocodedLng = longitude
            cachedAddress = resolved
            _telemetry.update { it.copy(address = resolved) }
        }
        return resolved
    }

    fun isLocationProviderEnabled(): Boolean {
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return false
        return runCatching {
            androidx.core.location.LocationManagerCompat.isLocationEnabled(manager)
        }.getOrDefault(false)
    }

    fun checkCurrentConnectivity(): Boolean {
        val cm = connectivityManager ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    companion object {
        suspend fun reverseGeocode(
            context: Context,
            latitude: Double,
            longitude: Double
        ): ResolvedAddress? = withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext null
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                val address: Address? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(
                            latitude,
                            longitude,
                            1,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses.firstOrNull())
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(null)
                                }
                            }
                        )
                    }
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
                }

                address?.let { addr ->
                    val streetParts = listOfNotNull(
                        addr.subThoroughfare?.takeIf { it.isNotBlank() },
                        addr.thoroughfare?.takeIf { it.isNotBlank() }
                    ).joinToString(" ").ifBlank {
                        addr.featureName?.takeIf { it.isNotBlank() && it != addr.locality }
                    }

                    val city = addr.locality ?: addr.subAdminArea
                    val state = addr.adminArea
                    val country = addr.countryName

                    val fullLine = (0..addr.maxAddressLineIndex)
                        .mapNotNull { addr.getAddressLine(it)?.takeIf(String::isNotBlank) }
                        .joinToString(", ")
                        .ifBlank {
                            listOfNotNull(streetParts, city, state, country).joinToString(", ")
                        }

                    if (fullLine.isBlank()) null else ResolvedAddress(
                        fullAddress = fullLine,
                        streetAddress = streetParts ?: fullLine,
                        city = city,
                        state = state,
                        country = country,
                        fromCache = false
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Reverse geocoding failed", e)
                null
            }
        }
    }
}
