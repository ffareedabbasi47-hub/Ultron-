package com.ultron.ai.platform.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.ultron.ai.domain.weather.GeoPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * The phone's real location for weather. Only used when the user granted the location permission; it is read on demand (no
 * background tracking), never uploaded except as the latitude/longitude of the Open-Meteo weather request.
 */
class DeviceLocation(private val ctx: Context) {
    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun lastKnown(lm: LocationManager): Location? {
        var best: Location? = null
        for (p in lm.getProviders(true)) {
            val l = try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null } ?: continue
            val b = best
            if (b == null || l.time > b.time) best = l
        }
        return best
    }

    private suspend fun fresh(lm: LocationManager): Location? {
        if (Build.VERSION.SDK_INT < 30) return null
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { lm.getProviders(true).contains(it) } ?: return null
        return withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine { cont ->
                try {
                    lm.getCurrentLocation(provider, null, ContextCompat.getMainExecutor(ctx)) { loc -> if (cont.isActive) cont.resume(loc) }
                } catch (_: SecurityException) { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    /** A place for the weather request, or null (no permission / location off / no fix). The city name comes from the on-device Geocoder when it exists. */
    suspend fun place(): GeoPlace? {
        if (!hasPermission()) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val loc = withContext(Dispatchers.IO) { lastKnown(lm)?.takeIf { System.currentTimeMillis() - it.time < 3 * 3_600_000L } } ?: fresh(lm) ?: return null
        val (name, country) = withContext(Dispatchers.IO) {
            try {
                @Suppress("DEPRECATION")
                val a = android.location.Geocoder(ctx, Locale.ENGLISH).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
                (a?.locality ?: a?.subAdminArea ?: "Aapki location") to a?.countryName
            } catch (_: Exception) { "Aapki location" to null }
        }
        return GeoPlace(name, country, loc.latitude, loc.longitude)
    }
}
