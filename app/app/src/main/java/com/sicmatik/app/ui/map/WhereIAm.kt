package com.sicmatik.app.ui.map

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.location.LocationManagerCompat
import com.sicmatik.app.R
import com.sicmatik.app.domain.Pin
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Finds the phone once, each time you ask for it. */
class WhereIAm(private val context: Context, private val scope: CoroutineScope, private val onFound: (Pin) -> Unit) {
    var looking by mutableStateOf(false)
        private set

    /** Why it didn't work, to show. */
    @get:StringRes var problem by mutableStateOf<Int?>(null)
        private set

    internal var askPermission: () -> Unit = {}
    private var search: Job? = null

    fun find() {
        problem = null
        if (may(ACCESS_COARSE_LOCATION) || may(ACCESS_FINE_LOCATION)) look() else askPermission()
    }

    internal fun answered() = if (may(ACCESS_COARSE_LOCATION) || may(ACCESS_FINE_LOCATION)) look() else problem = R.string.location_denied

    private fun may(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun look() {
        if (search?.isActive == true) return
        val manager = context.getSystemService(LocationManager::class.java)
        if (!LocationManagerCompat.isLocationEnabled(manager)) {
            problem = R.string.location_off
            return
        }
        looking = true
        search = scope.launch {
            val found = locate(manager)
            looking = false
            if (found == null) problem = R.string.location_unknown else onFound(Pin(found.latitude, found.longitude))
        }
    }

    private suspend fun locate(manager: LocationManager): Location? {
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            if (may(ACCESS_FINE_LOCATION)) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { manager.allProviders.contains(it) && manager.isProviderEnabled(it) }
        for (provider in providers) withTimeoutOrNull(PATIENCE) { ask(manager, provider) }?.let { return it }
        return providers.mapNotNull { last(manager, it) }.maxByOrNull { it.elapsedRealtimeNanos }
            ?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < STILL_THERE }
    }

    @SuppressLint("MissingPermission") // look() is only called with one of the two
    private suspend fun ask(manager: LocationManager, provider: String): Location? = suspendCancellableCoroutine { waiting ->
        val stop = CancellationSignal()
        waiting.invokeOnCancellation { stop.cancel() }
        val answer = { location: Location? -> if (waiting.isActive) waiting.resume(location) }
        if (Build.VERSION.SDK_INT >= 31) {
            // The usual quality leaves GPS off.
            val request = LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).setDurationMillis(PATIENCE).build()
            manager.getCurrentLocation(provider, request, stop, context.mainExecutor, answer)
        } else {
            LocationManagerCompat.getCurrentLocation(manager, provider, stop, context.mainExecutor, answer)
        }
    }

    @SuppressLint("MissingPermission")
    private fun last(manager: LocationManager, provider: String) = manager.getLastKnownLocation(provider)

    private companion object {
        const val PATIENCE = 15_000L
        /** Someone who sits down doesn't go far in five minutes. */
        const val STILL_THERE = 5 * 60_000_000_000L
    }
}

@Composable
fun rememberWhereIAm(onFound: (Pin) -> Unit): WhereIAm {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val found by rememberUpdatedState(onFound)
    val where = remember { WhereIAm(context, scope) { found(it) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { where.answered() }
    where.askPermission = { ask.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)) }
    return where
}
