package com.ocarroeletrico.cabosolto

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ocarroeletrico.core.AlertEngine
import com.ocarroeletrico.core.Fix
import com.ocarroeletrico.core.Place
import com.ocarroeletrico.core.metresBetween
import com.ocarroeletrico.core.simulatedDrive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * [nearest]: the closest place the settings ask for, and its distance in metres.
 * [resting]: stopped for a while, so it only looks now and then.
 */
data class Trip(val simulated: Boolean, val resting: Boolean = false, val kmh: Int? = null, val nearest: Pair<Place, Double>? = null, val gpsOff: Boolean = false)

/**
 * Watches the position while the person wants it to, and never otherwise. Started from the
 * open app, "while using the app" is all the location permission it needs; "always" also
 * needs the background one, to come back after a restart. It uses Android's own location,
 * so it works the same on phones without Google services.
 */
class TripService : Service(), LocationListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: AlertEngine? = null
    private var simulation: Job? = null
    private var labels: Job? = null
    private var listening = false
    private var stillSince: Fix? = null
    private val words get() = Lang.wrap(this)
    private val always get() = app.store.settings.value.always

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            // Off means off: it doesn't come back by itself.
            app.store.change { it.copy(always = false) }
            finish()
            return START_NOT_STICKY
        }
        val simulated = intent?.action == SIMULATE
        // A real trip is not to be replaced by a made-up one.
        if (_trip.value != null && (simulated || !_trip.value!!.simulated)) return if (always) START_STICKY else START_NOT_STICKY
        try {
            ServiceCompat.startForeground(this, TRIP_ID, ongoing(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (_: RuntimeException) {
            // No permission, or not started from the open app.
            stopSelf()
            return START_NOT_STICKY
        }
        simulation?.cancel()
        labels?.cancel()
        labels = scope.launch { Lang.changes.drop(1).collect { relabel() } }
        _trip.value = Trip(simulated)
        if (simulated) simulation = scope.launch { simulate() } else begin()
        return if (always && !simulated) START_STICKY else START_NOT_STICKY
    }

    private fun begin() {
        scope.launch { keepFresh() }
        scope.launch {
            app.feed.state.filter { it.timeMs > 0 }.distinctUntilChangedBy { it.list }.collect {
                engine = AlertEngine(it.list, engine?.alerted() ?: app.store.alerted)
            }
        }
        listen(resting = false)
    }

    // "Always" can run for days, and may start with no network. The files are read less often
    // than in the open app, to go easy on mobile data.
    private suspend fun keepFresh() {
        app.feed.refresh()
        var wait = RETRY_MS
        while (true) {
            if (app.feed.state.value.failed) {
                delay(wait)
                wait = (wait * 2).coerceAtMost(MAX_RETRY_MS)
            } else {
                delay(MAX_RETRY_MS)
                wait = RETRY_MS
            }
            app.feed.refresh(maxAgeMs = 6 * Feed.HOUR_MS)
        }
    }

    private fun listen(resting: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return finish()
        val manager = getSystemService(LocationManager::class.java)
        val fused = Build.VERSION.SDK_INT >= 31 && manager.hasProvider(LocationManager.FUSED_PROVIDER)
        val provider = if (fused) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER
        if (!manager.hasProviderCompat(provider)) return finish()
        if (listening) manager.removeUpdates(this)
        listening = true
        val every = if (resting) RESTING_MS else EVERY_MS
        if (Build.VERSION.SDK_INT >= 31) {
            manager.requestLocationUpdates(
                provider,
                LocationRequest.Builder(every).setQuality(if (resting) LocationRequest.QUALITY_BALANCED_POWER_ACCURACY else LocationRequest.QUALITY_HIGH_ACCURACY).build(),
                mainExecutor, this)
        } else {
            manager.requestLocationUpdates(provider, every, 0f, this, Looper.getMainLooper())
        }
        _trip.value = _trip.value?.copy(gpsOff = !manager.isLocationEnabled, resting = resting)
    }

    private fun LocationManager.hasProviderCompat(name: String) =
        if (Build.VERSION.SDK_INT >= 31) hasProvider(name) else allProviders.contains(name)

    override fun onLocationChanged(location: Location) {
        val trip = _trip.value ?: return
        // An old position, handed over at the start, says nothing about where the car is now.
        if (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos > MAX_AGE_NS) return
        val fix = Fix(
            lat = location.latitude, lon = location.longitude,
            speed = if (location.hasSpeed()) location.speed.toDouble() else null,
            bearing = if (location.hasBearing()) location.bearing.toDouble() else null,
            accuracy = if (location.hasAccuracy()) location.accuracy.toDouble() else 0.0,
            timeMs = System.currentTimeMillis(),
        )
        val still = stillFor(fix)
        val resting = trip.resting
        if (resting && (still == 0L || !always)) listen(resting = false)
        else if (!resting && always && still > REST_AFTER_MS) listen(resting = true)
        if (!always && still > IDLE_MS) {
            NotificationManagerCompat.from(this).takeIf { Alerts.allowed(this) }?.let { m ->
                try {
                    m.notify(IDLE_ID, base().setContentTitle(words.getString(R.string.trip_idle_stop)).setAutoCancel(true).build())
                } catch (_: SecurityException) {
                    // Notifications were turned off in the meantime.
                }
            }
            return finish()
        }
        if (onFix(fix, engine)) engine?.let { app.store.alerted = it.alerted() }
    }

    override fun onProviderDisabled(provider: String) { _trip.value = _trip.value?.copy(gpsOff = true, kmh = null) }
    override fun onProviderEnabled(provider: String) { _trip.value = _trip.value?.copy(gpsOff = false) }

    @Deprecated("Android 10 still calls it, and crashes without it")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    private fun onFix(fix: Fix, engine: AlertEngine?): Boolean {
        val trip = _trip.value ?: return false
        val s = app.store.settings.value.alerts
        // An alert that can't be shown must not count: it would keep the place quiet afterwards.
        val alert = if (Alerts.allowed(this)) engine?.evaluate(fix, s) else null
        if (alert != null) Alerts.show(this, alert)
        _trip.value = trip.copy(
            kmh = fix.speed?.let { (it * 3.6).toInt() } ?: 0,
            nearest = engine?.nearest(fix.lat, fix.lon, s, NEAREST_M),
            gpsOff = false,
        )
        return alert != null
    }

    // How long in the same place. A coarse position wanders, so it has to move further to count.
    private fun stillFor(fix: Fix): Long {
        val from = stillSince
        val moving = (fix.speed ?: 0.0) >= AlertEngine.MOVING_MPS
        if (from == null || moving || metresBetween(from.lat, from.lon, fix.lat, fix.lon) > 200 + fix.accuracy) {
            stillSince = fix
            return 0
        }
        return fix.timeMs - from.timeMs
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        relabel()
    }

    /** Says the lasting notification again, in the language chosen now. */
    private fun relabel() {
        if (_trip.value == null) return
        try {
            NotificationManagerCompat.from(this).notify(TRIP_ID, ongoing())
        } catch (_: SecurityException) {
            // Notifications are off: there is nothing to say again.
        }
    }

    private suspend fun simulate() {
        app.scope.launch { app.feed.refresh() }
        val s = app.store.settings.value.alerts
        val places = app.feed.state.first { it.timeMs > 0 || it.failed }.list
        val target = places.filter { (s.photos && it.photo || s.questions && it.asks.isNotEmpty()) && (s.maybes || !it.maybe) }.randomOrNull()
            ?: return finish()
        // An engine of its own: a rehearsal doesn't use up real alerts.
        val engine = AlertEngine(listOf(target))
        for (fix in simulatedDrive(target, s.leadSeconds)) {
            onFix(fix, engine)
            delay(1000)
        }
        finish()
    }

    private fun base() = NotificationCompat.Builder(this, Alerts.CHANNEL_TRIP)
        .setSmallIcon(R.drawable.ic_bolt)
        .setColor(getColor(R.color.accent))
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))

    private fun ongoing(): Notification = base()
        .setContentTitle(words.getString(R.string.trip_on))
        .setOngoing(true)
        // A group of its own, so Android doesn't fold it together with the alerts.
        .setGroup("trip")
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .addAction(0, words.getString(R.string.trip_stop), PendingIntent.getService(
            this, 0, Intent(this, TripService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE))
        .build()

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        // Destroying the service takes a moment: nothing may alert in the meantime.
        quiet()
        _trip.value = null
    }

    private fun quiet() {
        if (listening) getSystemService(LocationManager::class.java).removeUpdates(this)
        listening = false
        stillSince = null
        scope.coroutineContext.cancelChildren()
    }

    override fun onDestroy() {
        quiet()
        scope.cancel()
        _trip.value = null
        super.onDestroy()
    }

    companion object {
        private const val STOP = "stop"
        private const val SIMULATE = "simulate"
        private const val TRIP_ID = 1
        private const val IDLE_ID = 3
        private const val EVERY_MS = 2_000L
        private const val MAX_AGE_NS = 15_000_000_000L
        // Forgotten on, trip mode would eat the battery.
        private const val IDLE_MS = 45 * 60_000L
        private const val REST_AFTER_MS = 5 * 60_000L
        private const val RESTING_MS = 30_000L
        private const val RETRY_MS = 60_000L
        private const val MAX_RETRY_MS = 30 * 60_000L
        private const val NEAREST_M = 10_000.0

        private val _trip = MutableStateFlow<Trip?>(null)
        /** Null when trip mode is off. */
        val trip: StateFlow<Trip?> = _trip.asStateFlow()

        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, TripService::class.java))
        fun simulate(context: Context) = ContextCompat.startForegroundService(context, Intent(context, TripService::class.java).setAction(SIMULATE))
        fun stop(context: Context) { context.startService(Intent(context, TripService::class.java).setAction(STOP)) }
    }
}

/** Brings "always" back after a restart or an update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!context.app.store.settings.value.always) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        TripService.start(context)
    }
}
