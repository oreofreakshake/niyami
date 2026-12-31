package me.yazak.niyami.rtl

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Resources
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.yazak.niyami.rtl.R
import me.yazak.niyami.rtl.domain.LngLat
import me.yazak.niyami.rtl.domain.Locations
import me.yazak.niyami.rtl.domain.Reading

/** A reading vaguer than this is not shown, as it could be on another island or in the sea. */
private const val ROUGH = 200f

/** How long to wait for a good reading. The first ones are often rough. */
private const val SETTLE = 12_000L
private val PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

/** [accuracy] is in metres, or null when the visitor chose the place on the map. */
data class MyPlace(val point: LngLat, val accuracy: Float?)

/** The visitor's position, followed as they move. It only leaves the phone for a taxi: as a place they chose, or for the driver of an open trip. */
@Stable
class Me(private val ask: () -> Unit) {
    var place by mutableStateOf<MyPlace?>(null)
        internal set
    var locating by mutableStateOf(false)
        internal set

    /** Why there is no position. The visitor is then asked to choose their place on the map. */
    var problem by mutableStateOf<String?>(null)
        internal set
    internal var following by mutableStateOf(false)

    /** Goes up each time the visitor asks for their location. */
    var request by mutableIntStateOf(0)
        private set
    internal var attempt by mutableIntStateOf(0)
    private var quiet by mutableStateOf(false)

    /** Whether to show that it is being looked for. The app also does so by itself, which is nothing to wait for. */
    val searching get() = locating && !quiet

    /** [quietly] means without asking to choose a place when it can't be found. */
    fun locate(quietly: Boolean = false) {
        quiet = quietly
        // Otherwise the map would go to the old place before the new one is known.
        place = null
        problem = null
        locating = true
        following = false
        attempt++
        if (!quietly) request++
        ask()
    }

    internal fun giveUp(reason: String) {
        if (place != null) return
        locating = false
        if (!quiet) problem = reason
    }

    fun choose(point: LngLat) {
        stopAsking()
        place = MyPlace(point, null)
    }

    fun stopAsking() {
        following = false
        locating = false
        problem = null
    }
}

@Composable
fun rememberMe(locations: Locations): Me {
    val context = LocalContext.current
    val resources = LocalResources.current
    var follow by remember { mutableStateOf<(Boolean) -> Unit>({}) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        follow(result.values.any { it })
    }
    val me = remember {
        Me {
            val allowed = context.checkSelfPermission(PERMISSIONS[0]) == PackageManager.PERMISSION_GRANTED
            if (allowed) follow(true) else launcher.launch(PERMISSIONS)
        }
    }
    follow = { allowed ->
        if (allowed) me.following = true else me.giveUp(resources.getString(R.string.no_location_allowed))
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(me.following, me.attempt) {
        if (!me.following) return@LaunchedEffect
        var roughest: Float? = null
        launch {
            delay(SETTLE)
            // A later reading can still be good, for example once GPS has a signal.
            val rough = roughest
            me.giveUp(
                if (rough == null) {
                    resources.getString(R.string.no_location_found)
                } else {
                    resources.getString(R.string.rough_location, distance(resources, rough))
                },
            )
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var best: Reading? = null
            locations.readings().collect { found ->
                val accuracy = found.accuracy
                if (accuracy == null || accuracy > ROUGH) {
                    roughest = accuracy ?: 0f
                    return@collect
                }
                // Between good readings a worse one makes the dot wander, unless the last is getting old.
                val last = best
                val age = if (last == null) 0 else found.nanos - last.nanos
                if (last != null && accuracy > (last.accuracy ?: ROUGH) * 1.5f && age < 15_000_000_000) return@collect
                best = found
                me.locating = false
                me.problem = null
                me.place = MyPlace(found.point, accuracy)
            }
        }
    }
    return me
}

private fun distance(resources: Resources, metres: Float) = if (metres < 1000) {
    resources.getString(R.string.metres, (metres / 10).roundToInt() * 10)
} else {
    resources.getString(R.string.kilometres, (metres / 1000).roundToInt())
}
