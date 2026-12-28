package com.larpgps.app.ui

import android.animation.ValueAnimator
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.animation.LinearInterpolator
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.larpgps.app.core.Geo
import com.larpgps.app.core.GeoPoint
import com.larpgps.app.core.RoutePath
import com.larpgps.app.data.Palette
import com.larpgps.app.data.ThemeId
import com.larpgps.app.data.Themes
import com.larpgps.app.data.MapStyle
import com.larpgps.app.data.Settings
import com.larpgps.app.larp
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import org.json.JSONArray
import org.json.JSONObject

private const val SATELLITE_DEFAULT = "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/{z}/{y}/{x}.jpg"
private const val SATELLITE_CREDIT = "Sentinel-2 cloudless (s2maps.eu) by EOX IT Services GmbH, contains modified Copernicus Sentinel data 2016 & 2017, CC BY 4.0"

fun attributionFor(settings: Settings): String = when (settings.mapStyle) {
    MapStyle.SATELLITE ->
        if (settings.satelliteUrl.isNotBlank()) settings.satelliteAttribution.ifBlank { "Imagery from your custom provider" }
        else "$SATELLITE_CREDIT\n\nStreets when zoomed in: OpenFreeMap © OpenMapTiles · Data © OpenStreetMap contributors"
    else -> "OpenFreeMap © OpenMapTiles · Data © OpenStreetMap contributors"
}

/** The bundled dark style, tinted to the theme; Pearl gets a light version. */
fun themedStyle(context: Context, palette: Palette): String {
    var json = context.assets.open("dark.json").bufferedReader().use { it.readText() }
    val bg = palette.bg
    val tinted = mapOf(
        "#4C3575" to Themes.blend(palette.accentDeep, bg, 0.5f), "#151028" to Themes.blend(palette.accent, bg, 0.88f),
        "#3B2F55" to Themes.blend(palette.accent, bg, 0.65f), "#6B5B95" to Themes.blend(palette.accent, bg, 0.4f),
        "#08080C" to bg,
    )
    val light = mapOf(
        "#08080C" to 0xF4F4F6, "#0D0F12" to 0xE9ECE7, "#0C1211" to 0xDFEBDD, "#151028" to 0xCBD9E6, "#121119" to 0xE4E4E9,
        "#1D1A27" to 0xD6D6DE, "#24212E" to 0xC9C9D1, "#1F1D28" to 0xFFFFFF, "#2E2A3D" to 0xFFFFFF, "#4C3575" to 0xB9BEC9,
        "#2A2733" to 0xC4C4CC, "#3B2F55" to 0xB4B4BE, "#77718A" to 0x55555F, "#6B5B95" to 0x51677A, "#B9B3CC" to 0x2E2E36,
        "#D6CFF0" to 0x17171C,
    )
    // Placeholders first, so one replacement can never be picked up by the next.
    val map = if (palette.light) light else tinted
    map.keys.forEachIndexed { i, key -> json = json.replace(key, "@$i@") }
    map.values.forEachIndexed { i, color -> json = json.replace("@$i@", Themes.hex(color)) }
    return json
}

fun validTileTemplate(url: String) = url.startsWith("https://") && listOf("{z}", "{x}", "{y}").all { it in url }

/** Zoom levels between which the built-in photos, about 10 m per pixel, give way to the street map. */
const val SATELLITE_FADE_FROM = 13.0
const val SATELLITE_FADE_TO = 14.25

/** Satellite photos. The built-in ones turn into the sharp light street map when zoomed in further than they can show. */
fun satelliteStyle(context: Context, settings: Settings): String {
    val custom = settings.satelliteUrl.takeIf(::validTileTemplate)
    val source = JSONObject().put("type", "raster").put("tiles", JSONArray().put(custom ?: SATELLITE_DEFAULT)).put("tileSize", 256)
    val photos = JSONObject().put("id", "sat").put("type", "raster").put("source", "sat")
    if (custom != null) {
        val background = JSONObject().put("id", "bg").put("type", "background").put("paint", JSONObject().put("background-color", Themes.hex(settings.palette.bg)))
        return JSONObject().put("version", 8).put("sources", JSONObject().put("sat", source.put("maxzoom", 19)))
            .put("layers", JSONArray().put(background).put(photos)).toString()
    }
    val style = JSONObject(themedStyle(context, Themes.palette(ThemeId.PEARL, 0, false)))
    style.getJSONObject("sources").put("sat", source.put("maxzoom", 14))
    val layers = style.getJSONArray("layers")
    // Streets are neither downloaded nor drawn while the photos cover them.
    for (i in 0 until layers.length()) layers.getJSONObject(i).let { if (it.getString("type") != "background") it.put("minzoom", maxOf(it.optDouble("minzoom", 0.0), SATELLITE_FADE_FROM)) }
    val fade = JSONArray("""["interpolate",["linear"],["zoom"],$SATELLITE_FADE_FROM,1,$SATELLITE_FADE_TO,0]""")
    layers.put(photos.put("maxzoom", SATELLITE_FADE_TO).put("paint", JSONObject().put("raster-opacity", fade)))
    return style.toString()
}

/** Owns the MapLibre view and the overlays drawn on top of the base style. */
class MapController(private val context: Context) {
    var map: MapLibreMap? = null
        private set
    private var style: Style? = null
    private var styleKey = ""

    var onPick: (GeoPoint) -> Unit = {}
    var onUserPan: () -> Unit = {}
    var onError: (String?) -> Unit = {}
    var onCamera: (String) -> Unit = {}
    private var palette = Themes.palette(ThemeId.AMETHYST, 0, true)
    private var area: Pair<GeoPoint, Double>? = null
    val bearing = mutableFloatStateOf(0f)
    val ready = mutableStateOf(false)

    private var selected: GeoPoint? = null
    private var active: GeoPoint? = null
    private var device: GeoPoint? = null
    private var routeLine: List<GeoPoint> = emptyList()
    private var markers: List<Pair<String, GeoPoint>> = emptyList()
    private var draft: Pair<String, GeoPoint>? = null
    private val pins = mutableSetOf<String>()
    private var growing: ValueAnimator? = null
    /** The user dragged the marker being placed. */
    var onDraftMoved: (GeoPoint) -> Unit = {}
    private var routeIsRoad = false
    private var glide: ValueAnimator? = null
    private var pulse: ValueAnimator? = null
    private var pulseAllowed = true
    /** The map tab is showing. */
    private var visible = true
    /** The app is on screen. */
    private var foreground = true
    private val drawing get() = visible && foreground

    fun attach(view: MapView, settings: Settings, initial: GeoPoint?) {
        view.addOnDidFailLoadingMapListener {
            context.larp.mapStatus = "Could not load"
            onError("The map could not be loaded. Check your connection.")
        }
        view.addOnDidFinishLoadingStyleListener { context.larp.mapStatus = "Working"; onError(null) }
        enableDragging(view)
        view.getMapAsync { m ->
            map = m
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isLogoEnabled = false
            m.uiSettings.isAttributionEnabled = false
            m.setMaxZoomPreference(19.0)
            // Reopen where the map was left, otherwise at the simulated or selected point.
            val saved = settings.camera.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 3 && GeoPoint(it[0], it[1]).isValid && it[2] in 0.0..22.0 }
            val start = saved?.let { GeoPoint(it[0], it[1]) } ?: initial ?: GeoPoint(20.0, 0.0)
            val zoom = saved?.get(2) ?: if (initial == null) 1.2 else 13.0
            m.cameraPosition = CameraPosition.Builder().target(start.latLng()).zoom(zoom).build()
            m.addOnCameraIdleListener {
                val c = m.cameraPosition
                c.target?.let { onCamera(String.format(java.util.Locale.US, "%.6f,%.6f,%.2f", it.latitude, GeoPoint(0.0, Geo.normalizeLon(it.longitude)).lon, c.zoom)) }
            }
            m.addOnMapClickListener { onPick(GeoPoint(it.latitude, Geo.normalizeLon(it.longitude))); true }
            m.addOnMapLongClickListener { onPick(GeoPoint(it.latitude, Geo.normalizeLon(it.longitude))); true }
            m.addOnCameraMoveStartedListener { if (it == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onUserPan() }
            m.addOnCameraMoveListener { bearing.floatValue = m.cameraPosition.bearing.toFloat() }
            setStyle(settings)
            ready.value = true
        }
    }

    fun setStyle(settings: Settings) {
        val m = map ?: return
        val key = "${settings.mapStyle}|${settings.satelliteUrl}|${settings.palette}"
        palette = settings.palette
        if (key == styleKey) return
        styleKey = key
        style = null
        onError(null)
        val builder = when (settings.mapStyle) {
            MapStyle.DARK -> Style.Builder().fromJson(themedStyle(context, palette))
            MapStyle.STANDARD -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")
            MapStyle.SATELLITE -> Style.Builder().fromJson(satelliteStyle(context, settings))
        }
        m.setStyle(builder) { loaded -> style = loaded; install(loaded) }
    }

    /** Forces the style to load again, for the retry button. */
    fun reload(settings: Settings) { styleKey = ""; setStyle(settings) }

    private fun install(s: Style) {
        listOf("area", "route", "markers", "selected", "active", "device", "draft").forEach { s.addSource(GeoJsonSource(it)) }
        s.addImage("pin", pinBitmap())
        pins.clear()
        val accent = Themes.hex(palette.accent)
        val bright = Themes.hex(palette.accentLight)
        s.addLayer(FillLayer("area", "area").withProperties(fillColor(accent), fillOpacity(0.14f), fillOutlineColor(bright)))
        s.addLayer(LineLayer("route-glow", "route").withProperties(lineColor(accent), lineWidth(10f), lineOpacity(0.25f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
        s.addLayer(LineLayer("route-road", "route").withProperties(lineColor(bright), lineWidth(4f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
            .withFilter(Expression.eq(Expression.get("road"), Expression.literal(true))))
        s.addLayer(LineLayer("route-straight", "route").withProperties(lineColor(bright), lineWidth(3f), lineDasharray(arrayOf(1.5f, 1.5f)))
            .withFilter(Expression.eq(Expression.get("road"), Expression.literal(false))))
        s.addLayer(CircleLayer("device", "device").withProperties(circleRadius(7f), circleColor("#38BDF8"), circleStrokeColor("#FFFFFF"), circleStrokeWidth(2f)))
        s.addLayer(SymbolLayer("selected", "selected").withProperties(iconImage("pin"), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true)))
        s.addLayer(SymbolLayer("markers", "markers").withProperties(iconImage(Expression.get("pin")), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true)))
        s.addLayer(CircleLayer("active-pulse", "active").withProperties(circleRadius(18f), circleColor(accent), circleOpacity(0.25f)))
        s.addLayer(CircleLayer("active", "active").withProperties(circleRadius(8f), circleColor(accent), circleStrokeColor(Themes.hex(palette.ink)), circleStrokeWidth(3f)))
        s.addLayer(SymbolLayer("draft", "draft").withProperties(iconImage(Expression.get("pin")), iconSize(1.25f), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true)))
        pushAll()
        updatePulse()
    }

    /** A plain pin, or a filled one carrying a letter or number for route points. */
    private fun pinBitmap(label: String? = null): Bitmap {
        val d = context.resources.displayMetrics.density
        val w = (30 * d).toInt()
        val h = (40 * d).toInt()
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val r = w / 2f - 2 * d
        val path = Path().apply {
            moveTo(w / 2f, h - d)
            cubicTo(w * 0.2f, h * 0.66f, w / 2f - r, h * 0.55f, w / 2f - r, w / 2f)
            arcTo(w / 2f - r, w / 2f - r, w / 2f + r, w / 2f + r, 180f, 180f, false)
            cubicTo(w / 2f + r, h * 0.55f, w * 0.8f, h * 0.66f, w / 2f, h - d)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (label == null) palette.surface else palette.accent }
        c.drawPath(path, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f * d; paint.color = palette.accentLight
        c.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        if (label.isNullOrEmpty()) {
            paint.color = if (label == null) palette.accent else palette.onAccent
            c.drawCircle(w / 2f, w / 2f, 5 * d, paint)
        } else {
            paint.color = palette.onAccent; paint.textAlign = Paint.Align.CENTER
            paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
            paint.textSize = (if (label.length > 1) 12 else 15) * d
            c.drawText(label, w / 2f, w / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        }
        return bitmap
    }

    private fun source(id: String) = style?.getSourceAs<GeoJsonSource>(id)
    private fun GeoPoint.geo() = Point.fromLngLat(lon, lat)
    private fun GeoPoint.latLng() = LatLng(lat.coerceIn(-85.0, 85.0), lon)
    private fun points(list: List<GeoPoint>) = FeatureCollection.fromFeatures(list.map { Feature.fromGeometry(it.geo()) })
    private fun setPoint(id: String, point: GeoPoint?) { source(id)?.setGeoJson(points(listOfNotNull(point))) }

    private fun pushAll() {
        setPoint("selected", selected)
        setPoint("active", active)
        setPoint("device", device)
        pushRoute()
        pushMarkers()
        pushArea()
    }

    private fun marker(marker: Pair<String, GeoPoint>): Feature {
        val id = "pin-${marker.first}"
        if (pins.add(id)) style?.addImage(id, pinBitmap(marker.first))
        return Feature.fromGeometry(marker.second.geo()).apply { addStringProperty("pin", id) }
    }

    private fun pushMarkers() {
        if (style == null) return
        source("markers")?.setGeoJson(FeatureCollection.fromFeatures(markers.map(::marker)))
        source("draft")?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(draft).map(::marker)))
    }

    /** Lettered route points. */
    fun showMarkers(value: List<Pair<String, GeoPoint>>) { markers = value; pushMarkers() }

    /** The movable marker for the point being chosen. */
    fun showDraft(label: String, point: GeoPoint?) { draft = point?.let { label to it }; pushMarkers() }

    private fun pushRoute(shape: List<GeoPoint> = routeLine) {
        val line = if (shape.size < 2) emptyList() else listOf(
            Feature.fromGeometry(LineString.fromLngLats(unwrap(shape))).apply { addBooleanProperty("road", routeIsRoad) })
        source("route")?.setGeoJson(FeatureCollection.fromFeatures(line))
    }

    /** Keeps longitudes continuous so lines crossing the date line do not wrap round the world. */
    private fun unwrap(line: List<GeoPoint>): List<Point> {
        var previous = line.first().lon
        return line.map {
            var lon = it.lon
            while (lon - previous > 180) lon -= 360
            while (previous - lon > 180) lon += 360
            previous = lon
            Point.fromLngLat(lon, it.lat)
        }
    }

    private fun pushArea() {
        val shape = area?.let { (center, radius) ->
            val ring = (0..72).map { Geo.destination(center, it * 5.0, radius) }
            listOf(Feature.fromGeometry(Polygon.fromLngLats(listOf(unwrap(ring)))))
        }.orEmpty()
        source("area")?.setGeoJson(FeatureCollection.fromFeatures(shape))
    }

    fun showArea(center: GeoPoint?, radius: Double) { area = center?.let { it to radius }; pushArea() }

    fun showSelected(point: GeoPoint?) { selected = point; setPoint("selected", point) }
    fun showDevice(point: GeoPoint?) { device = point; setPoint("device", point) }

    /** With [animate], the line grows from the start to the destination once. */
    fun showRoute(line: List<GeoPoint>, road: Boolean, animate: Boolean = false) {
        if (line == routeLine && road == routeIsRoad) return
        growing?.cancel(); growing = null
        routeLine = line; routeIsRoad = road
        if (!animate || !drawing || line.size < 2) return pushRoute()
        val path = RoutePath(Geo.fitTo(line, 1000))
        growing = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            var drawnAt = -40L
            addUpdateListener {
                if (it.animatedFraction >= 1f) return@addUpdateListener pushRoute()
                if (it.currentPlayTime - drawnAt < 32) return@addUpdateListener
                drawnAt = it.currentPlayTime
                pushRoute(path.upTo(path.length * (it.animatedValue as Float)))
            }
            start()
        }
    }

    /** Lets the marker being placed be dragged. Touches anywhere else still move the map. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun enableDragging(view: MapView) {
        val density = context.resources.displayMetrics.density
        var grab: android.graphics.PointF? = null
        view.setOnTouchListener { _, e ->
            val m = map
            val marker = draft
            if (m == null || marker == null) { grab = null; return@setOnTouchListener false }
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    val tip = m.projection.toScreenLocation(marker.second.latLng())
                    // The pin's body sits above its tip.
                    val hit = kotlin.math.abs(e.x - tip.x) < 28 * density && e.y - tip.y in -58 * density..14 * density
                    grab = if (hit) android.graphics.PointF(e.x - tip.x, e.y - tip.y) else null
                    hit
                }
                android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_UP -> {
                    val from = grab ?: return@setOnTouchListener false
                    val at = m.projection.fromScreenLocation(android.graphics.PointF(e.x - from.x, e.y - from.y))
                    val point = GeoPoint(at.latitude, Geo.normalizeLon(at.longitude))
                    showDraft(marker.first, point)
                    if (e.actionMasked == android.view.MotionEvent.ACTION_UP) { grab = null; onDraftMoved(point) }
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> { val held = grab != null; grab = null; held }
                else -> grab != null
            }
        }
    }

    /** Glides the simulated marker between fixes so it stays in step with the engine. */
    fun showActive(point: GeoPoint?, durationMs: Int, follow: Boolean) {
        val from = active
        glide?.cancel()
        if (point == null || from == null || !drawing || durationMs <= 0 || kotlin.math.abs(point.lon - from.lon) > 1 || kotlin.math.abs(point.lat - from.lat) > 1) {
            active = point; setPoint("active", point)
        } else {
            glide = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs.toLong()
                interpolator = LinearInterpolator()
                var drawnAt = 0L
                addUpdateListener {
                    // 30 updates a second look smooth here; a 120 Hz screen would otherwise quadruple the work.
                    if (it.currentPlayTime - drawnAt < 32 && it.animatedFraction < 1f) return@addUpdateListener
                    drawnAt = it.currentPlayTime
                    val k = (it.animatedValue as Float).toDouble()
                    active = GeoPoint(from.lat + (point.lat - from.lat) * k, from.lon + (point.lon - from.lon) * k)
                    setPoint("active", active)
                }
                start()
            }
        }
        if (follow && drawing && point != null) map?.easeCamera(CameraUpdateFactory.newLatLng(point.latLng()), durationMs.coerceAtLeast(1), false)
        updatePulse()
    }

    fun setPulse(allowed: Boolean) { pulseAllowed = allowed; updatePulse() }
    fun setVisible(value: Boolean) { visible = value; settle() }
    fun setForeground(value: Boolean) { foreground = value; settle() }
    private fun settle() { if (!drawing) { glide?.end(); growing?.end() }; updatePulse() }

    private fun updatePulse() {
        val wanted = pulseAllowed && drawing && active != null && style != null
        if (!wanted) { pulse?.cancel(); pulse = null; return }
        if (pulse != null) return
        pulse = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1800
            repeatCount = ValueAnimator.INFINITE
            var drawnAt = 0L
            addUpdateListener {
                // Twenty frames a second is plenty for a soft pulse and saves power.
                val t = it.currentPlayTime
                if (t - drawnAt in 0..49) return@addUpdateListener
                drawnAt = t
                val k = it.animatedValue as Float
                style?.getLayer("active-pulse")?.setProperties(circleRadius(10f + 22f * k), circleOpacity(0.35f * (1 - k)))
            }
            start()
        }
    }

    fun flyTo(point: GeoPoint, zoom: Double? = null, animate: Boolean = true) {
        val m = map ?: return
        val update = CameraUpdateFactory.newLatLngZoom(point.latLng(), zoom ?: m.cameraPosition.zoom.coerceAtLeast(12.0))
        if (animate) m.animateCamera(update, 900) else m.moveCamera(update)
    }

    /** Shows all of [points] between the bars at the top and a panel [bottomPx] high. */
    fun fit(points: List<GeoPoint>, bottomPx: Int? = null, animate: Boolean = true) {
        if (points.distinct().size < 2) { points.firstOrNull()?.let { flyTo(it, animate = animate) }; return }
        val m = map ?: return
        // Unwrapped, so a route over the date line is not framed as a trip round the world.
        val bounds = LatLngBounds.Builder().includes(unwrap(points).map { LatLng(it.latitude().coerceIn(-85.0, 85.0), it.longitude()) }).build()
        val d = context.resources.displayMetrics.density
        val height = context.resources.displayMetrics.heightPixels
        val bottom = (bottomPx?.plus((24 * d).toInt()) ?: (220 * d).toInt()).coerceAtMost((height * 0.7f).toInt())
        val update = CameraUpdateFactory.newLatLngBounds(bounds, (44 * d).toInt(), (120 * d).toInt(), (44 * d).toInt(), bottom)
        if (animate) m.animateCamera(update, 800) else m.moveCamera(update)
    }

    fun zoom(delta: Double) { map?.animateCamera(CameraUpdateFactory.zoomBy(delta), 250) }
    fun resetNorth() { map?.animateCamera(CameraUpdateFactory.bearingTo(0.0), 400) }
    fun release() { glide?.cancel(); growing?.cancel(); pulse?.cancel(); pulse = null; map = null; style = null; styleKey = ""; ready.value = false }
}

@Composable
fun MapHost(controller: MapController, settings: Settings, initial: GeoPoint?) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember { MapView(context).apply { onCreate(null) } }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { view.onStart(); controller.setForeground(true) }
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> { controller.setForeground(false); view.onStop() }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        val memory = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java") override fun onLowMemory() = view.onLowMemory()
        }
        context.registerComponentCallbacks(memory)
        onDispose {
            context.unregisterComponentCallbacks(memory)
            owner.lifecycle.removeObserver(observer)
            controller.release()
            view.onPause(); view.onStop(); view.onDestroy()
        }
    }
    LaunchedEffect(settings.mapStyle, settings.satelliteUrl, settings.palette) {
        // Dragging the custom colour slider should not reload the map for every step.
        if (controller.ready.value) delay(200)
        controller.setStyle(settings)
    }
    AndroidView(factory = { view.also { controller.attach(it, settings, initial) } }, modifier = Modifier.fillMaxSize())
}
