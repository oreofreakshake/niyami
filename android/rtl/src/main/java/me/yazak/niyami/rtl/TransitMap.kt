package me.yazak.niyami.rtl

import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import me.yazak.niyami.rtl.R
import me.yazak.niyami.rtl.domain.LinePath
import me.yazak.niyami.rtl.domain.LngLat
import me.yazak.niyami.rtl.domain.METRES_PER_DEGREE
import me.yazak.niyami.rtl.domain.Motion
import me.yazak.niyami.rtl.domain.STREETS
import me.yazak.niyami.rtl.domain.Track
import me.yazak.niyami.rtl.domain.metres
import me.yazak.niyami.rtl.domain.turn
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.linear
import org.maplibre.android.style.expressions.Expression.raw
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory as P
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

/** A stop on the map. Its [id] is null when it can't be opened. */
data class MapStop(val id: String?, val name: String, val point: LngLat)

/**
 * What the map looks at. The camera moves when [key] changes. [around] is for where the
 * visitor is, which gives way to their own moves.
 */
data class Focus(val key: String, val points: List<LngLat>, val around: Boolean = false)

data class MapScene(
    val stops: List<MapStop> = emptyList(),
    val path: LinePath? = null,
    val color: String? = null,
    val selected: LngLat? = null,
    val vehicles: List<MapVehicle> = emptyList(),
    val boats: Boolean = false,
    /** The vehicle is a taxi that was ordered. */
    val taxi: Boolean = false,
    val focus: Focus? = null,
)

/** What the map shows before it has loaded. */
internal val SEA = Color(0xFFCDE7E4)

private const val MAP_STYLE = "https://basemaps.cartocdn.com/gl/positron-gl-style/style.json"
private val MALE = LatLng(4.1745, 73.5085)
private val FONTS = arrayOf("Montserrat SemiBold", "Open Sans Bold", "Noto Sans Regular", "Noto Sans CJK JP Regular")

/** Vehicles are redrawn at most this often, which looks smooth and saves battery. */
private const val FRAME_NANOS = 1_000_000_000L / 30

/** With many buses each is too small to need every frame. */
private const val CROWD_NANOS = 1_000_000_000L / 10

/** How quickly the map catches up with a followed vehicle. */
private const val CATCH_UP = 6.0

/** Around the visitor, wide enough to show the buses in their area. */
private const val NEARBY_ZOOM = 13.25

/** The zoom at which streets can be told apart. */
private const val FOLLOW_ZOOM = 16.0
private const val MOVE_TIME = 900

private const val PATH = "path"
private const val STOPS = "stops"
private const val SELECTED = "selected"
private const val VEHICLES = "vehicles"
private const val BASE = "vehicle-base"
private const val POINTER = "vehicle-pointer"
private const val PAUSE = "vehicle-pause"
private const val ACCURACY = "accuracy"
private const val ME = "me"
private const val BLIP = "me-blip"

/** How long a blip takes to spread from the visitor's place, and the rest before the next one. */
private const val BLIP_NANOS = 1_800_000_000L
private const val BLIP_REST = 500L

/** From the edge of the dot to where it is gone. */
private const val BLIP_FROM = 8f
private const val BLIP_TO = 38f

private fun LngLat.toPoint(): Point = Point.fromLngLat(lng, lat)

private fun LngLat.toLatLng() = LatLng(lat, lng)

private fun Style.show(source: String, features: List<Feature>) {
    getSourceAs<GeoJsonSource>(source)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

/** The map, drawn by Android itself. [covered] is how much of its bottom the sheet hides. */
@Composable
fun TransitMap(
    scene: MapScene,
    me: Me,
    covered: Dp,
    topInset: Dp,
    /** The vehicle that the map goes along with. */
    followed: String?,
    onFollow: (String?) -> Unit,
    onStop: (String) -> Unit,
    onView: (Bounds) -> Unit,
    modifier: Modifier = Modifier,
    /** Set while a tap chooses a place instead of a stop. */
    onTap: ((LngLat) -> Unit)? = null,
    /** False while flights can still be seen through it. A layer can't hide it, as it draws on a surface of its own. */
    visible: Boolean = true,
    /** True while something covers it, so that vehicles need not move. */
    hidden: Boolean = false,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val view = rememberMapView { map = it }
    val latestScene by rememberUpdatedState(scene)
    val latestOnStop by rememberUpdatedState(onStop)
    val latestOnFollow by rememberUpdatedState(onFollow)
    val latestOnView by rememberUpdatedState(onView)
    val latestOnTap by rememberUpdatedState(onTap)
    val latestFollowed by rememberUpdatedState(followed)
    val latestCovered by rememberUpdatedState(with(density) { covered.toPx() })
    /** Whether the visitor moved the map since it last went somewhere. */
    var touched by remember { mutableStateOf(false) }
    var zooming by remember { mutableStateOf(false) }
    /** When the map has arrived at the vehicle that was tapped. */
    var arrives by remember { mutableLongStateOf(0L) }

    val isHidden by rememberUpdatedState(hidden)
    AndroidView({ view }, modifier) { it.visibility = if (visible) View.VISIBLE else View.INVISIBLE }

    LaunchedEffect(map) {
        style = null
        map?.setStyle(Style.Builder().fromUri(MAP_STYLE)) { loaded ->
            styleBaseMap(loaded)
            addLayers(context, loaded)
            addPlaces(context, loaded, below = ACCURACY)
            style = loaded
        }
    }

    DisposableEffect(map) {
        val current = map
        val reach = with(density) { 20.dp.toPx() }
        val listener = MapLibreMap.OnMapClickListener { at ->
            if (current == null) return@OnMapClickListener false
            if (me.problem != null) {
                me.choose(LngLat(at.longitude, at.latitude))
                return@OnMapClickListener true
            }
            latestOnTap?.let {
                it(LngLat(at.longitude, at.latitude))
                return@OnMapClickListener true
            }
            val tap = current.projection.toScreenLocation(at)
            // Both are small, so accept a tap close to one. Vehicles lie over the stops.
            fun nearest(layer: String, within: Float) = current
                .queryRenderedFeatures(RectF(tap.x - within, tap.y - within, tap.x + within, tap.y + within), layer)
                .filter { it.hasNonNullValueForProperty("id") }
                .minByOrNull { feature ->
                    val point = feature.geometry() as Point
                    val shown: PointF = current.projection.toScreenLocation(LatLng(point.latitude(), point.longitude()))
                    hypot(shown.x - tap.x, shown.y - tap.y)
                }
            val vehicle = nearest(VEHICLES, 4 * density.density)
            val stop = if (vehicle == null) nearest(STOPS, reach) else null
            vehicle?.getStringProperty("id")?.let { latestOnFollow(it.takeIf { id -> id != latestFollowed }) }
            stop?.let { latestOnStop(it.getStringProperty("id")) }
            vehicle != null || stop != null
        }
        current?.addOnMapClickListener(listener)
        onDispose { current?.removeOnMapClickListener(listener) }
    }

    DisposableEffect(map) {
        val current = map
        val moves = object : MapLibreMap.OnMoveListener {
            override fun onMoveBegin(detector: MoveGestureDetector) {
                touched = true
                // Dragging with one finger leaves the vehicle. Two fingers zoom, which doesn't.
                if (detector.pointersCount < 2) latestOnFollow(null)
            }

            override fun onMove(detector: MoveGestureDetector) = Unit

            override fun onMoveEnd(detector: MoveGestureDetector) = Unit
        }
        val scales = object : MapLibreMap.OnScaleListener {
            override fun onScaleBegin(detector: StandardScaleGestureDetector) {
                touched = true
                zooming = true
            }

            override fun onScale(detector: StandardScaleGestureDetector) = Unit

            override fun onScaleEnd(detector: StandardScaleGestureDetector) {
                zooming = false
            }
        }
        var reported = 0L
        fun report() {
            val bounds = current?.projection?.visibleRegion?.latLngBounds ?: return
            reported = System.nanoTime()
            latestOnView(Bounds(bounds.longitudeWest, bounds.latitudeSouth, bounds.longitudeEast, bounds.latitudeNorth))
        }
        // Not for every frame of a movement.
        val moving = MapLibreMap.OnCameraMoveListener { if (System.nanoTime() - reported > 400_000_000) report() }
        val idle = MapLibreMap.OnCameraIdleListener { report() }
        current?.run {
            addOnMoveListener(moves)
            addOnScaleListener(scales)
            addOnCameraMoveListener(moving)
            addOnCameraIdleListener(idle)
            report()
        }
        onDispose {
            current?.run {
                removeOnMoveListener(moves)
                removeOnScaleListener(scales)
                removeOnCameraMoveListener(moving)
                removeOnCameraIdleListener(idle)
            }
        }
    }

    // --- What is drawn ---------------------------------------------------------------

    LaunchedEffect(style, scene.stops, scene.color) {
        val color = scene.color ?: "#868c98"
        style?.show(
            STOPS,
            scene.stops.map { stop ->
                Feature.fromGeometry(stop.point.toPoint()).apply {
                    stop.id?.let { addStringProperty("id", it) }
                    addStringProperty("name", stop.name)
                    addStringProperty("color", color)
                    addBooleanProperty("onLine", scene.color != null)
                }
            },
        )
    }
    LaunchedEffect(style, scene.path, scene.color) {
        val path = scene.path
        style?.show(
            PATH,
            path?.segments.orEmpty().map { segment ->
                Feature.fromGeometry(LineString.fromLngLats(segment.map { it.toPoint() })).apply {
                    addStringProperty("color", scene.color)
                    addBooleanProperty("approximate", path?.isApproximate == true)
                }
            },
        )
    }
    LaunchedEffect(style, scene.selected) {
        style?.show(SELECTED, listOfNotNull(scene.selected?.let { Feature.fromGeometry(it.toPoint()) }))
    }
    LaunchedEffect(style, me.place) {
        val place = me.place
        style?.show(ME, listOfNotNull(place?.let { Feature.fromGeometry(it.point.toPoint()) }))
        style?.show(ACCURACY, listOfNotNull(place?.accuracy?.let { circle(place.point, it) }))
    }

    val hasPlace = me.place != null
    LaunchedEffect(style, hasPlace) { if (hasPlace) blip(context, style ?: return@LaunchedEffect) { isHidden } }

    LaunchedEffect(map, style, scene.boats, scene.taxi) {
        animateVehicles(
            context,
            map ?: return@LaunchedEffect,
            style ?: return@LaunchedEffect,
            when {
                scene.taxi -> R.drawable.ic_taxi
                scene.boats -> R.drawable.ic_boat
                else -> null
            },
            vehicles = { latestScene.vehicles },
            followed = { latestFollowed },
            busy = { zooming || System.nanoTime() < arrives },
            hidden = { isHidden },
        )
    }
    LaunchedEffect(map, followed) {
        val current = map ?: return@LaunchedEffect
        val vehicle = latestScene.vehicles.find { it.vehicle.id == followed }?.vehicle ?: return@LaunchedEffect
        val zoom = current.cameraPosition.zoom
        arrives = System.nanoTime() + MOVE_TIME * 1_000_000L
        current.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(vehicle.point.toLatLng())
                    .zoom(if (zoom < FOLLOW_ZOOM - 1) FOLLOW_ZOOM else zoom)
                    .padding(0.0, 0.0, 0.0, latestCovered.toDouble())
                    .build(),
            ),
            MOVE_TIME,
        )
    }

    // --- Where it looks --------------------------------------------------------------

    var before by remember { mutableStateOf<Focus?>(null) }
    LaunchedEffect(map, scene.focus?.key, scene.focus?.points.isNullOrEmpty()) {
        val current = map ?: return@LaunchedEffect
        val points = scene.focus?.points?.ifEmpty { null } ?: return@LaunchedEffect
        // The map needs its size before it can fit anything.
        while (view.width == 0) withFrameNanos {}
        // What is over the map can have changed with this, and gets its size in the next frame.
        repeat(2) { withFrameNanos {} }
        val focus = scene.focus
        // A better position came in after the visitor started looking around.
        if (focus.around && before?.around == true && touched) return@LaunchedEffect
        val moved = before != null
        before = focus
        touched = false
        val padding = with(density) {
            // Closer to the edges when a tall sheet leaves little of the map.
            val margin = minOf(40.dp.toPx(), (view.height - topInset.toPx() - latestCovered) / 5).coerceAtLeast(0f).toInt()
            intArrayOf(56.dp.roundToPx(), topInset.roundToPx() + margin, 72.dp.roundToPx(), latestCovered.toInt() + margin)
        }
        val spread = points.maxOf { metres(it, points.first()) }
        val update = if (spread < 200) {
            val (left, top, right, bottom) = padding
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(points.first().toLatLng())
                    .zoom(if (focus.around) NEARBY_ZOOM else 15.5)
                    .padding(left.toDouble(), top.toDouble(), right.toDouble(), bottom.toDouble())
                    .build(),
            )
        } else {
            val bounds = LatLngBounds.Builder().includes(points.map { it.toLatLng() }).build()
            CameraUpdateFactory.newLatLngBounds(bounds, padding[0], padding[1], padding[2], padding[3])
        }
        if (moved) current.animateCamera(update, MOVE_TIME) else current.moveCamera(update)
    }
    var shownRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(map, me.place, me.request) {
        val place = me.place
        // Following the visitor must not take the map away from where they moved it.
        if (map == null || place == null || shownRequest == me.request) return@LaunchedEffect
        shownRequest = me.request
        map?.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(place.point.toLatLng())
                    .zoom(NEARBY_ZOOM)
                    .padding(0.0, 0.0, 0.0, latestCovered.toDouble())
                    .build(),
            ),
            MOVE_TIME,
        )
    }
}

@Composable
private fun rememberMapView(onReady: (MapLibreMap) -> Unit): MapView {
    val context = LocalContext.current
    val view = remember {
        MapLibre.getInstance(context)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .camera(CameraPosition.Builder().target(MALE).zoom(11.0).build())
            .foregroundLoadColor(SEA.toArgb())
            .minZoomPreference(4.0)
            .maxZoomPreference(18.0)
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
            // The credit is shown above the sheet instead.
            .attributionEnabled(false)
            .logoEnabled(false)
            .compassEnabled(false)
        MapView(context, options).apply {
            // The screen reader uses the lists, which hold the same stops and times.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            // With a keyboard, Android would darken the whole map to show that it has the focus.
            defaultFocusHighlightEnabled = false
            // Its surface only looks for its size when the window draws, which a quiet page may not do for long.
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) post { rootView.invalidate() }
            }
            onCreate(null)
            getMapAsync(onReady)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        // Adding the observer replays the events up to now.
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }
    return view
}

/** A vehicle as it was last drawn. */
private data class Drawn(val point: LngLat, val course: Double?, val stopped: Boolean, val vehicle: MapVehicle, val followed: Boolean)

/**
 * Moves the vehicles between their reports, and takes the map along with the followed one,
 * until it is cancelled.
 */
private suspend fun animateVehicles(
    context: Context,
    map: MapLibreMap,
    style: Style,
    /** What boats and taxis look like. Buses have a picture of their own. */
    icon: Int?,
    vehicles: () -> List<MapVehicle>,
    followed: () -> String?,
    /** True while the map moves by itself or by the visitor's fingers. */
    busy: () -> Boolean,
    hidden: () -> Boolean,
) {
    val still = isMotionOff(context)
    val tracks = IdentityHashMap<List<LngLat>, Track>()
    val motions = mutableMapOf<String, Pair<Track?, Motion>>()
    val pictures = mutableSetOf<String>()
    var last: List<MapVehicle>? = null
    // Null at first, so that vehicles of the route before are cleared.
    var shown: Map<String, Drawn>? = null
    var drawnAt = 0L
    while (true) {
        // Drawing them takes a lot of power.
        if (hidden()) snapshotFlow(hidden).first { !it }
        // Asking for frames wakes the phone, so only when there is something to move.
        if (shown?.isEmpty() == true && vehicles().isEmpty()) snapshotFlow { vehicles().isEmpty() }.first { !it }
        val pause = (paceOf(vehicles(), followed()) - (System.nanoTime() - drawnAt)) / 1_000_000
        // Until just before the frame that is wanted.
        if (pause > 20) delay(pause - 12)
        val nanos = withFrameNanos { it }
        val current = vehicles()
        val target = followed()
        if (nanos - drawnAt < paceOf(current, target)) continue
        val passed = (nanos - drawnAt) / 1e9
        drawnAt = nanos
        val time = nanos / 1e9
        if (current !== last) {
            last = current
            motions.keys.retainAll(current.map { it.vehicle.id }.toSet())
            for ((vehicle, _, road) in current) {
                val track = road?.takeIf { it.size > 1 }?.let { tracks.getOrPut(it) { Track(it) } }
                val known = motions[vehicle.id]
                if (known != null && known.first === track) {
                    known.second.update(vehicle.point, time)
                } else {
                    motions[vehicle.id] = track to Motion(track, vehicle.point, time)
                }
            }
        }
        val next = current.associate { item ->
            val motion = motions.getValue(item.vehicle.id).second
            val point = motion.at(time)
            item.vehicle.id to Drawn(
                if (still) item.vehicle.point else point,
                motion.course(time),
                motion.isStopped(time),
                item,
                item.vehicle.id == target,
            )
        }
        next[target]?.takeUnless { busy() }?.let { follow(map, it.point, if (still) 1.0 else 1 - exp(-passed * CATCH_UP)) }

        // Too little to see: a quarter of a pixel, on a world of 512 pixels at zoom 0.
        val least = if (target != null) 0.05 else 0.25 * 78_271 / 2.0.pow(map.cameraPosition.zoom)
        val before = shown
        if (before?.keys == next.keys && next.all { (id, item) -> item.looksLike(before.getValue(id), least) }) continue
        shown = next
        val features = next.values.sortedBy { it.followed }.map { item ->
            val line = item.vehicle.line
            // One that has not moved yet is seen from its side.
            val (view, turn) = busView(item.course ?: 90.0)
            val face = if (icon != null) "face $icon ${item.vehicle.color} ${line?.number.orEmpty()}" else "bus ${item.vehicle.color} $view"
            if (pictures.add(face)) {
                style.addImage(
                    face,
                    if (icon != null) vehicleFace(context, item.vehicle.color, line?.number, context.getDrawable(icon))
                    else busPicture(context, item.vehicle.color, view),
                )
            }
            val points = item.course != null && !item.stopped
            Feature.fromGeometry(item.point.toPoint()).apply {
                addStringProperty("id", item.vehicle.vehicle.id)
                addStringProperty("face", face)
                if (icon != null) addStringProperty("base", if (points) POINTER else BASE)
                addNumberProperty("turn", if (icon != null) 0.0 else turn)
                if (icon == null && line != null) addStringProperty("number", line.number)
                addNumberProperty("course", if (points) item.course else 0.0)
                addBooleanProperty("stopped", item.stopped)
                // Many at once would hide each other, so those are smaller.
                addNumberProperty("size", if (item.followed) 1.2 else if (line != null) 0.85 else 1.0)
            }
        }
        style.show(VEHICLES, features)
    }
}

/** The time between two drawings. */
private fun paceOf(vehicles: List<MapVehicle>, followed: String?) = when {
    followed != null -> 0L
    vehicles.any { it.line != null } -> CROWD_NANOS
    else -> FRAME_NANOS
}

private fun Drawn.looksLike(other: Drawn, least: Double) = vehicle.color == other.vehicle.color &&
    vehicle.line?.number == other.vehicle.line?.number && followed == other.followed && stopped == other.stopped &&
    metres(point, other.point) < least &&
    (course == other.course || course != null && other.course != null && abs(turn(other.course, course)) < 2)

/** Moves the map part of the way to a vehicle, so that it goes along smoothly. */
private fun follow(map: MapLibreMap, point: LngLat, part: Double) {
    val old = map.cameraPosition
    val from = old.target ?: return
    val to = LatLng(from.latitude + (point.lat - from.latitude) * part, from.longitude + (point.lng - from.longitude) * part)
    if (metres(LngLat(from.longitude, from.latitude), LngLat(to.longitude, to.latitude)) < 0.02) return
    map.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(old).target(to).build()))
}

/** True when the visitor has turned animations off in Android's settings. */
private fun isMotionOff(context: Context) =
    android.provider.Settings.Global.getFloat(
        context.contentResolver,
        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f

/**
 * Lets a ring spread from the visitor's place, over and over, until it is cancelled. Drawing the map
 * takes power, so it rests in between, and stops while something covers the map.
 */
private suspend fun blip(context: Context, style: Style, hidden: () -> Boolean) {
    val layer = style.getLayerAs<CircleLayer>(BLIP) ?: return
    if (isMotionOff(context)) return layer.setProperties(P.circleRadius(BLIP_TO / 2), P.circleOpacity(0.2f))
    try {
        while (true) {
            if (hidden()) snapshotFlow(hidden).first { !it }
            val start = withFrameNanos { it }
            var drawn = 0L
            while (!hidden()) {
                val now = withFrameNanos { it }
                val part = (now - start).toFloat() / BLIP_NANOS
                if (part >= 1) break
                if (now - drawn < FRAME_NANOS - 4_000_000) continue
                drawn = now
                // Quick at first, and slower as it fades.
                val spread = 1 - (1 - part) * (1 - part)
                layer.setProperties(P.circleRadius(BLIP_FROM + (BLIP_TO - BLIP_FROM) * spread), P.circleOpacity(0.45f * (1 - part)))
            }
            layer.setProperties(P.circleOpacity(0f))
            delay(BLIP_REST)
        }
    } finally {
        if (style.isFullyLoaded) layer.setProperties(P.circleOpacity(0f))
    }
}

/** The area a position could be in. */
private fun circle(center: LngLat, metres: Float): Feature {
    val size = metres / METRES_PER_DEGREE
    val ring = (0..64).map { index ->
        val angle = index / 64.0 * 2 * Math.PI
        Point.fromLngLat(center.lng + size * cos(angle), center.lat + size * sin(angle))
    }
    return Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)))
}

/** English names, with streets that OpenStreetMap only names in Dhivehi spelt out, and other Dhivehi left out. */
internal val ENGLISH_NAME = buildJsonArray {
    val name = buildJsonArray {
        add("to-string")
        add(buildJsonArray { add("get"); add("name") })
    }
    fun compare(sign: String, letter: String) = buildJsonArray { add(sign); add(name); add(letter) }
    add("coalesce")
    add(buildJsonArray { add("get"); add("name:en") })
    add(
        buildJsonArray {
            add("match")
            add(name)
            STREETS.forEach { (dhivehi, english) ->
                add(dhivehi)
                add(english)
            }
            add(
                buildJsonArray {
                    add("case")
                    add(buildJsonArray { add("all"); add(compare(">=", "\u0780")); add(compare("<", "\u07c0")) })
                    add(JsonPrimitive(""))
                    add(name)
                },
            )
        },
    )
}.toString()

/** Keeps CARTO's map pale so that route colours stand out, and labels it in English. */
private fun styleBaseMap(style: Style) {
    val water = "#cde7e4"
    for (layer in style.layers) {
        when {
            layer is BackgroundLayer -> layer.setProperties(P.backgroundColor("#f3f4f8"))
            layer.id == "water" -> layer.setProperties(P.fillColor(water))
            layer.id == "waterway" -> layer.setProperties(P.lineColor(water))
            // Grey land-use areas make small islands look dirty next to the water.
            layer is FillLayer && Regex("^(landcover|landuse|park_)").containsMatchIn(layer.id) ->
                layer.setProperties(P.fillOpacity(0.5f))
        }
        if (layer !is SymbolLayer) continue
        // Its value can be JSON, which is not the type that `textField.value` promises.
        if ("name" in layer.textField.toString().removePrefix("text-field")) {
            layer.setProperties(P.textField(raw(ENGLISH_NAME)))
        }
        if (layer.id.startsWith("watername")) {
            layer.setProperties(P.textColor("#3f6f69"), P.textHaloColor(water))
        }
    }
}

private fun addLayers(context: Context, style: Style) {
    style.addImage(BASE, vehicleBase(context))
    style.addImage(POINTER, vehiclePointer(context))
    style.addImage(PAUSE, pauseSign(context))
    for (id in listOf(ACCURACY, PATH, STOPS, SELECTED, ME, VEHICLES)) style.addSource(GeoJsonSource(id))
    val surface = "#ffffff"
    val ink = "#16161f"
    val width = interpolate(linear(), zoom(), stop(6, 2f), stop(12, 4f), stop(16, 7f))
    val casing = interpolate(linear(), zoom(), stop(6, 4f), stop(12, 7f), stop(16, 11f))
    val approximate = raw("""["get", "approximate"]""")
    val exact = raw("""["!", ["get", "approximate"]]""")

    style.addLayer(
        FillLayer(ACCURACY, ACCURACY).withProperties(P.fillColor("#4b57d6"), P.fillOpacity(0.15f)),
    )
    // The casing is light in both themes, so that dark route colours stay visible.
    style.addLayer(
        LineLayer("path-casing", PATH).withProperties(
            P.lineColor("#ffffff"),
            P.lineWidth(casing),
            P.lineCap("round"),
            P.lineJoin("round"),
        ),
    )
    style.addLayer(
        LineLayer(PATH, PATH)
            .withProperties(P.lineColor(get("color")), P.lineWidth(width), P.lineCap("round"), P.lineJoin("round"))
            .withFilter(exact),
    )
    style.addLayer(
        LineLayer("path-approximate", PATH)
            .withProperties(P.lineColor(get("color")), P.lineWidth(width), P.lineDasharray(arrayOf(2f, 1.2f)))
            .withFilter(approximate),
    )
    style.addLayer(
        CircleLayer(STOPS, STOPS).withProperties(
            P.circleRadius(interpolate(linear(), zoom(), stop(5, 2f), stop(10, 3f), stop(13, 4f), stop(16, 6.5f))),
            P.circleColor(raw("""["case", ["get", "onLine"], "#ffffff", "$surface"]""")),
            P.circleStrokeColor(get("color")),
            P.circleStrokeWidth(interpolate(linear(), zoom(), stop(5, 1f), stop(13, 2f), stop(16, 3f))),
        ),
    )
    // Without a route there are too many names until the map is close.
    for ((id, from, onLine) in listOf(Triple("line-stop-names", 8.5f, true), Triple("stop-names", 14.5f, false))) {
        val names = SymbolLayer(id, STOPS)
            .withProperties(
                P.textField(get("name")),
                P.textFont(FONTS),
                P.textSize(interpolate(linear(), zoom(), stop(9, 11.5f), stop(14, 13f))),
                P.textVariableAnchor(arrayOf("left", "top", "bottom", "right")),
                P.textRadialOffset(0.9f),
                P.textJustify("auto"),
                P.textMaxWidth(9f),
                P.textColor(ink),
                P.textHaloColor(surface),
                P.textHaloWidth(1.75f),
            )
            .withFilter(raw("""["==", ["get", "onLine"], $onLine]"""))
        names.minZoom = from
        style.addLayer(names)
    }
    // Above the names, which would hide it.
    style.addLayer(
        CircleLayer(SELECTED, SELECTED).withProperties(
            P.circleRadius(12f),
            P.circleColor(ink),
            P.circleStrokeWidth(2f),
            P.circleStrokeColor(surface),
        ),
    )
    style.addLayer(
        CircleLayer(BLIP, ME).withProperties(P.circleColor("#4b57d6"), P.circleOpacity(0f), P.circleRadius(BLIP_FROM)).apply {
            // Each frame says where it is, which the map would otherwise ease towards.
            circleRadiusTransition = TransitionOptions(0, 0)
            circleOpacityTransition = TransitionOptions(0, 0)
        },
    )
    style.addLayer(
        CircleLayer(ME, ME).withProperties(
            P.circleRadius(8f),
            P.circleColor("#4b57d6"),
            P.circleStrokeWidth(3f),
            P.circleStrokeColor("#ffffff"),
        ),
    )
    fun vehicles(id: String) = SymbolLayer(id, VEHICLES)
        .withProperties(P.iconAllowOverlap(true), P.iconIgnorePlacement(true), P.iconSize(get("size")))
    style.addLayer(vehicles("vehicle-bases").withProperties(P.iconImage(get("base")), P.iconRotate(get("course"))).withFilter(raw("""["has", "base"]""")))
    style.addLayer(vehicles(VEHICLES).withProperties(P.iconImage(get("face")), P.iconRotate(get("turn"))))
    // Which route a bus is on, when those of several are shown.
    style.addLayer(
        SymbolLayer("vehicle-numbers", VEHICLES)
            .withProperties(
                P.textField(get("number")), P.textFont(FONTS), P.textSize(11f), P.textColor(ink), P.textHaloColor(surface), P.textHaloWidth(1.75f),
                P.textOffset(arrayOf(0f, 1.7f)), P.textAllowOverlap(true), P.textIgnorePlacement(true),
            )
            .withFilter(raw("""["has", "number"]""")),
    )
    style.addLayer(vehicles("vehicle-pauses").withProperties(P.iconImage(PAUSE)).withFilter(raw("""["get", "stopped"]""")))
}
