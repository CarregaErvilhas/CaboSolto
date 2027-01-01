package com.ocarroeletrico.cabosolto

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import com.ocarroeletrico.core.Fix
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull

/** [off]: location is turned off in the phone. */
data class Here(val fix: Fix? = null, val off: Boolean = false)

fun Location.toFix() = Fix(
    lat = latitude, lon = longitude,
    speed = if (hasSpeed()) speed.toDouble() else null,
    bearing = if (hasBearing()) bearing.toDouble() else null,
    accuracy = if (hasAccuracy()) accuracy.toDouble() else 0.0,
    timeMs = System.currentTimeMillis(),
)

/** Android's own mix of satellites, networks and sensors, where there is one. */
fun LocationManager.hasFused() = Build.VERSION.SDK_INT >= 31 && hasProvider(LocationManager.FUSED_PROVIDER)

/** Where the phone is now, or the best it had after a while. With only the approximate location allowed, the first it has: no other is better. Null, and whether location is [Here.off], when it can't tell. Needs the location permission. */
suspend fun locate(context: Context): Here {
    var best = Here()
    val exact = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    try {
        withTimeoutOrNull(12_000) {
            here(context).onEach { best = Here(it.fix ?: best.fix, it.off) }.first { it.off || it.fix != null && (!exact || it.fix.accuracy in 1.0..50.0) }
        }
    } catch (_: SecurityException) {
        // Only the approximate location was allowed, and this Android needs the exact one.
    }
    return best
}

/** The position for the map, only while somebody is looking at it. Needs the location permission. */
@SuppressLint("MissingPermission")
fun here(context: Context): Flow<Here> = callbackFlow {
    val manager = context.getSystemService(LocationManager::class.java)
    // Without the mix, the network's answer does for a map until the satellites have theirs.
    val providers = if (manager.hasFused()) listOf(LocationManager.FUSED_PROVIDER)
    else listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { it in manager.allProviders }
    var last: Fix? = null
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val fix = location.toFix()
            last?.let { if (fix.accuracy > it.accuracy * 2 && fix.timeMs - it.timeMs < 10_000) return }
            last = fix
            trySend(Here(fix))
        }

        override fun onProviderDisabled(provider: String) { if (!manager.isLocationEnabled) trySend(Here(off = true)) }
        override fun onProviderEnabled(provider: String) { trySend(Here(last)) }

        @Deprecated("Android 10 still calls it, and crashes without it")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }
    trySend(Here(off = !manager.isLocationEnabled))
    providers.forEach { manager.requestLocationUpdates(it, 2_000, 0f, listener, Looper.getMainLooper()) }
    awaitClose { manager.removeUpdates(listener) }
}
