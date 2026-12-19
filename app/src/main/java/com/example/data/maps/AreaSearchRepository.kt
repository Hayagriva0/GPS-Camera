package com.example.data.maps

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.util.Log
import com.example.data.location.LocationTelemetryManager
import com.example.data.location.ResolvedAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val TAG = "AreaSearchRepository"
private const val USER_AGENT = "GPSCameraAndroid/1.0 (Android; AddressPicker)"

data class AreaSearchResult(
    val displayTitle: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val streetAddress: String,
    val city: String,
    val state: String,
    val country: String
)

@Serializable
private data class NominatimPlaceDto(
    @SerialName("lat") val lat: String? = null,
    @SerialName("lon") val lon: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("address") val address: NominatimAddressDto? = null
)

@Serializable
private data class NominatimAddressDto(
    @SerialName("house_number") val houseNumber: String? = null,
    @SerialName("road") val road: String? = null,
    @SerialName("suburb") val suburb: String? = null,
    @SerialName("neighbourhood") val neighbourhood: String? = null,
    @SerialName("village") val village: String? = null,
    @SerialName("town") val town: String? = null,
    @SerialName("city") val city: String? = null,
    @SerialName("county") val county: String? = null,
    @SerialName("state_district") val stateDistrict: String? = null,
    @SerialName("state") val state: String? = null,
    @SerialName("postcode") val postcode: String? = null,
    @SerialName("country") val country: String? = null
)

class AreaSearchRepository(private val context: Context) {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val json: Json by lazy {
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }

    suspend fun searchAreas(
        query: String,
        isOnline: Boolean
    ): List<AreaSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()

        // Try Android platform Geocoder first
        val androidResults = withTimeoutOrNull(3_000L) {
            searchViaAndroidGeocoder(trimmed)
        }.orEmpty()

        if (androidResults.isNotEmpty() || !isOnline) {
            return@withContext androidResults
        }

        // Seamless OpenStreetMap Nominatim fallback (no API key needed)
        withTimeoutOrNull(4_500L) {
            searchViaNominatim(trimmed)
        }.orEmpty()
    }

    suspend fun reverseLookupForPicker(
        latitude: Double,
        longitude: Double,
        isOnline: Boolean
    ): ResolvedAddress? = withContext(Dispatchers.IO) {
        val androidResolved = withTimeoutOrNull(2_800L) {
            LocationTelemetryManager.reverseGeocode(context, latitude, longitude)
        }
        if (androidResolved != null || !isOnline) {
            return@withContext androidResolved
        }
        withTimeoutOrNull(4_000L) {
            reverseViaNominatim(latitude, longitude)
        }
    }

    private suspend fun searchViaAndroidGeocoder(query: String): List<AreaSearchResult> {
        if (!Geocoder.isPresent()) return emptyList()
        return try {
            val geocoder = Geocoder(context, Locale.getDefault())
            val raw: List<Address> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocationName(
                        query,
                        5,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) cont.resume(addresses)
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(emptyList())
                            }
                        }
                    )
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocationName(query, 5).orEmpty()
            }

            raw.mapNotNull { addr ->
                if (!addr.hasLatitude() || !addr.hasLongitude()) return@mapNotNull null
                val street = listOfNotNull(
                    addr.subThoroughfare?.takeIf(String::isNotBlank),
                    addr.thoroughfare?.takeIf(String::isNotBlank)
                ).joinToString(" ").ifBlank {
                    addr.featureName?.takeIf(String::isNotBlank).orEmpty()
                }
                val city = (addr.locality ?: addr.subAdminArea).orEmpty()
                val state = addr.adminArea.orEmpty()
                val country = addr.countryName.orEmpty()
                val full = (0..addr.maxAddressLineIndex)
                    .mapNotNull { addr.getAddressLine(it)?.takeIf(String::isNotBlank) }
                    .joinToString(", ")
                    .ifBlank { listOf(street, city, state, country).filter(String::isNotBlank).joinToString(", ") }

                val title = street.ifBlank { city.ifBlank { full } }
                val sub = listOf(city, state, country).filter(String::isNotBlank).joinToString(", ")
                AreaSearchResult(
                    displayTitle = title.ifBlank { query },
                    subtitle = sub.ifBlank { full },
                    latitude = addr.latitude,
                    longitude = addr.longitude,
                    streetAddress = street.ifBlank { full },
                    city = city,
                    state = state,
                    country = country
                )
            }
        } catch (e: Exception) {
            Log.d(TAG, "Android geocoder search failed: ${e.message}")
            emptyList()
        }
    }

    private fun searchViaNominatim(query: String): List<AreaSearchResult> {
        return try {
            val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("addressdetails", "1")
                .addQueryParameter("limit", "5")
                .addQueryParameter("q", query)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string() ?: return emptyList()
                val items = json.decodeFromString<List<NominatimPlaceDto>>(body)
                items.mapNotNull { dto ->
                    val lat = dto.lat?.toDoubleOrNull() ?: return@mapNotNull null
                    val lon = dto.lon?.toDoubleOrNull() ?: return@mapNotNull null
                    val a = dto.address
                    val city = (a?.city ?: a?.town ?: a?.village ?: a?.stateDistrict ?: a?.county).orEmpty()
                    val state = a?.state.orEmpty()
                    val country = a?.country.orEmpty()
                    val street = listOfNotNull(
                        a?.houseNumber?.takeIf(String::isNotBlank),
                        a?.road?.takeIf(String::isNotBlank),
                        a?.suburb?.takeIf(String::isNotBlank) ?: a?.neighbourhood?.takeIf(String::isNotBlank)
                    ).joinToString(", ").ifBlank {
                        dto.name?.takeIf(String::isNotBlank) ?: dto.displayName.orEmpty()
                    }
                    val title = dto.name?.takeIf(String::isNotBlank) ?: street.ifBlank { city }
                    val sub = listOf(city, state, country).filter(String::isNotBlank).joinToString(", ")
                    AreaSearchResult(
                        displayTitle = title.ifBlank { query },
                        subtitle = sub.ifBlank { dto.displayName.orEmpty() },
                        latitude = lat,
                        longitude = lon,
                        streetAddress = street,
                        city = city,
                        state = state,
                        country = country
                    )
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Nominatim search failed: ${e.message}")
            emptyList()
        }
    }

    private fun reverseViaNominatim(latitude: Double, longitude: Double): ResolvedAddress? {
        return try {
            val url = "https://nominatim.openstreetmap.org/reverse".toHttpUrl().newBuilder()
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("addressdetails", "1")
                .addQueryParameter("lat", latitude.toString())
                .addQueryParameter("lon", longitude.toString())
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val dto = json.decodeFromString<NominatimPlaceDto>(body)
                val a = dto.address
                val city = (a?.city ?: a?.town ?: a?.village ?: a?.stateDistrict ?: a?.county)
                val state = a?.state
                val country = a?.country
                val roadPart = listOfNotNull(
                    a?.houseNumber?.takeIf(String::isNotBlank),
                    a?.road?.takeIf(String::isNotBlank)
                ).joinToString(" ").ifBlank {
                    a?.suburb?.takeIf(String::isNotBlank)
                        ?: a?.neighbourhood?.takeIf(String::isNotBlank)
                        ?: dto.name?.takeIf(String::isNotBlank)
                }
                val full = dto.displayName?.takeIf(String::isNotBlank) ?: listOfNotNull(
                    roadPart,
                    city,
                    state,
                    country
                ).joinToString(", ")
                if (full.isBlank()) null else ResolvedAddress(
                    fullAddress = full,
                    streetAddress = roadPart ?: full,
                    city = city,
                    state = state,
                    country = country,
                    fromCache = false
                )
            }
        } catch (e: Exception) {
            Log.d(TAG, "Nominatim reverse failed: ${e.message}")
            null
        }
    }
}
