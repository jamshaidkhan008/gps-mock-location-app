
package com.gpsmock.location

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.location.*
import android.os.*
import android.text.InputType
import android.view.ViewGroup
import android.widget.*
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.events.MapEventsReceiver
import java.net.URLEncoder
import java.util.Locale

class MainActivity : Activity(), MapEventsReceiver {

    private lateinit var map: MapView
    private lateinit var manager: LocationManager
    private lateinit var coords: TextView
    private lateinit var search: EditText

    private var selected = GeoPoint(31.5204, 74.3587)
    private var marker: Marker? = null
    private var mockReady = false

    private var currentStyle = "hybrid-v4"
    private val styleButtons = mutableMapOf<String, Button>()

    private val route = mutableListOf<GeoPoint>()
    private var routeLine: Polyline? = null
    private var segment = 0
    private var step = 0
    private var playing = false

    private val handler = Handler(Looper.getMainLooper())

    private val routeTask = object : Runnable {
        override fun run() {
            if (!playing) return

            if (segment >= route.size - 1) {
                playing = false
                toast("Route completed")
                return
            }

            val a = route[segment]
            val b = route[segment + 1]
            val f = step / 20.0

            val point = GeoPoint(
                a.latitude + (b.latitude - a.latitude) * f,
                a.longitude + (b.longitude - a.longitude) * f
            )

            selected = point
            updateMarker()
            map.controller.animateTo(point)
            sendLocation(point)

            step++

            if (step > 20) {
                step = 0
                segment++
            }

            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Configuration.getInstance().userAgentValue =
            "$packageName/2.0"

        manager = getSystemService(LOCATION_SERVICE)
                as LocationManager

        currentStyle = getSharedPreferences(
            "map_settings",
            MODE_PRIVATE
        ).getString("style", "hybrid-v4") ?: "hybrid-v4"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(17, 24, 39))
        }

        val title = TextView(this).apply {
            text = "GPS MOCK LOCATION"
            textSize = 21f
            setTextColor(Color.WHITE)
            setPadding(16, 16, 16, 12)
        }

        root.addView(title)

        val searchRow = LinearLayout(this)

        search = EditText(this).apply {
            hint = "Search any city or place"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }

        searchRow.addView(
            search,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        val searchButton = Button(this).apply {
            text = "Search"
            isAllCaps = false
            setOnClickListener { searchPlace() }
        }

        searchRow.addView(searchButton)
        root.addView(searchRow)

        map = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(12.0)
            controller.setCenter(selected)
            overlays.add(MapEventsOverlay(this@MainActivity))
        }

        root.addView(
            map,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        coords = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(12, 10, 12, 10)
        }

        root.addView(coords)

        addMapStyleSelector(root)

        actionRow(
            root,
            "START GPS" to { startMock() },
            "STOP GPS" to { stopMock() }
        )

        actionRow(
            root,
            "ADD WAYPOINT" to { addWaypoint() },
            "PLAY ROUTE" to { playRoute() }
        )

        actionRow(
            root,
            "SAVE PLACE" to { savePlace() },
            "FAVORITES" to { showFavorites() },
            "CLEAR ROUTE" to { clearRoute() }
        )

        val attribution = TextView(this).apply {
            text = "© MapTiler  © OpenStreetMap contributors"
            textSize = 10f
            setTextColor(Color.LTGRAY)
            setPadding(10, 5, 10, 8)
        }

        root.addView(attribution)

        setContentView(root)

        applyMapStyle(currentStyle, false)
        updateMarker()
    }

    // MAP STYLE SELECTOR

    private fun addMapStyleSelector(parent: LinearLayout) {

        val row = LinearLayout(this)

        val styles = listOf(
            "Normal" to "streets-v4",
            "Satellite" to "satellite-v4",
            "Hybrid" to "hybrid-v4",
            "Terrain" to "topo-v4"
        )

        styles.forEach { item ->

            val label = item.first
            val style = item.second

            val button = Button(this).apply {
                text = label
                textSize = 10f
                isAllCaps = false
                minWidth = 0
                setPadding(2, 0, 2, 0)

                setOnClickListener {
                    applyMapStyle(style, true)
                }
            }

            styleButtons[style] = button

            row.addView(
                button,
                LinearLayout.LayoutParams(0, -2, 1f)
            )
        }

        parent.addView(row)
    }

    private fun applyMapStyle(
        style: String,
        showMessage: Boolean
    ) {

        if (BuildConfig.MAPTILER_API_KEY.isBlank()) {
            map.setTileSource(TileSourceFactory.MAPNIK)
            toast("MapTiler API key is missing")
            return
        }

        map.setTileSource(createMapTilerSource(style))

        currentStyle = style

        getSharedPreferences(
            "map_settings",
            MODE_PRIVATE
        ).edit().putString("style", style).apply()

        styleButtons.forEach { (key, button) ->

            val active = key == style

            button.backgroundTintList =
                ColorStateList.valueOf(
                    if (active) Color.rgb(22, 101, 52)
                    else Color.rgb(55, 65, 81)
                )

            button.setTextColor(Color.WHITE)
        }

        map.invalidate()

        if (showMessage) {
            toast("${
                when (style) {
                    "streets-v4" -> "Normal"
                    "satellite-v4" -> "Satellite"
                    "hybrid-v4" -> "Hybrid"
                    "topo-v4" -> "Terrain"
                    else -> "Map"
                }
            } map selected")
        }
    }

    // MAPTILER RASTER TILE SOURCE

    private fun createMapTilerSource(
        style: String
    ): OnlineTileSourceBase {

        val key = URLEncoder.encode(
            BuildConfig.MAPTILER_API_KEY,
            "UTF-8"
        )

        return object : OnlineTileSourceBase(
            "MapTiler-$style",
            0,
            20,
            256,
            ".jpg",
            arrayOf(
                "https://api.maptiler.com/maps/$style/256/"
            )
        ) {

            override fun getTileURLString(
                mapTileIndex: Long
            ): String {

                return getBaseUrl() +
                    MapTileIndex.getZoom(mapTileIndex) + "/" +
                    MapTileIndex.getX(mapTileIndex) + "/" +
                    MapTileIndex.getY(mapTileIndex) +
                    ".jpg?key=$key"
            }
        }
    }

    // BUTTON ROWS

    private fun actionRow(
        parent: LinearLayout,
        vararg actions: Pair<String, () -> Unit>
    ) {

        val row = LinearLayout(this)

        actions.forEach { action ->

            val button = Button(this).apply {
                text = action.first
                isAllCaps = false
                setOnClickListener {
                    action.second()
                }
            }

            row.addView(
                button,
                LinearLayout.LayoutParams(0, -2, 1f)
            )
        }

        parent.addView(row)
    }

    // MAP INTERACTION

    override fun singleTapConfirmedHelper(
        point: GeoPoint
    ): Boolean {

        selected = point
        updateMarker()
        return true
    }

    override fun longPressHelper(
        point: GeoPoint
    ): Boolean {

        selected = point
        updateMarker()
        addWaypoint()
        return true
    }

    private fun updateMarker() {

        marker?.let {
            map.overlays.remove(it)
        }

        val newMarker = Marker(map).apply {
            position = selected
            title = "Selected GPS location"
            setAnchor(
                Marker.ANCHOR_CENTER,
                Marker.ANCHOR_BOTTOM
            )
        }

        marker = newMarker
        map.overlays.add(newMarker)

        coords.text = String.format(
            Locale.US,
            "Latitude: %.6f   Longitude: %.6f",
            selected.latitude,
            selected.longitude
        )

        map.invalidate()
    }

    // LOCATION SEARCH

    private fun searchPlace() {

        val query = search.text.toString().trim()

        if (query.isEmpty()) return

        Thread {

            try {

                @Suppress("DEPRECATION")
                val results = Geocoder(
                    this,
                    Locale.getDefault()
                ).getFromLocationName(query, 1)

                runOnUiThread {

                    val address = results?.firstOrNull()

                    if (address != null) {

                        selected = GeoPoint(
                            address.latitude,
                            address.longitude
                        )

                        updateMarker()
                        map.controller.animateTo(selected)

                    } else {
                        toast("Location not found")
                    }
                }

            } catch (e: Exception) {

                runOnUiThread {
                    toast("Search failed. Check internet.")
                }
            }

        }.start()
    }

    // MOCK GPS

    private fun ensureMockProvider(): Boolean {

        if (
            checkSelfPermission(
                Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {

            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                100
            )

            return false
        }

        return try {

            if (!mockReady) {

                try {
                    manager.removeTestProvider(
                        LocationManager.GPS_PROVIDER
                    )
                } catch (_: Exception) {}

                manager.addTestProvider(
                    LocationManager.GPS_PROVIDER,
                    false,
                    false,
                    false,
                    false,
                    true,
                    true,
                    true,
                    Criteria.POWER_LOW,
                    Criteria.ACCURACY_FINE
                )

                manager.setTestProviderEnabled(
                    LocationManager.GPS_PROVIDER,
                    true
                )

                mockReady = true
            }

            true

        } catch (e: SecurityException) {

            showSetup()
            false

        } catch (e: Exception) {

            toast("Could not start GPS provider")
            false
        }
    }

    private fun startMock() {

        if (ensureMockProvider()) {
            sendLocation(selected)
            toast("Mock location started")
        }
    }

    private fun sendLocation(point: GeoPoint) {

        if (!mockReady) return

        try {

            val location = Location(
                LocationManager.GPS_PROVIDER
            ).apply {

                latitude = point.latitude
                longitude = point.longitude
                accuracy = 5f
                altitude = 0.0
                speed = 0f
                bearing = 0f
                time = System.currentTimeMillis()

                elapsedRealtimeNanos =
                    SystemClock.elapsedRealtimeNanos()
            }

            manager.setTestProviderLocation(
                LocationManager.GPS_PROVIDER,
                location
            )

        } catch (e: Exception) {
            toast("GPS update failed")
        }
    }

    private fun stopMock(showMessage: Boolean = true) {

        playing = false
        handler.removeCallbacks(routeTask)

        try {

            if (mockReady) {

                manager.setTestProviderEnabled(
                    LocationManager.GPS_PROVIDER,
                    false
                )

                manager.removeTestProvider(
                    LocationManager.GPS_PROVIDER
                )

                mockReady = false
            }

        } catch (_: Exception) {}

        if (showMessage) {
            toast("GPS simulation stopped")
        }
    }

    // ROUTE SIMULATION

    private fun addWaypoint() {

        route.add(
            GeoPoint(
                selected.latitude,
                selected.longitude
            )
        )

        redrawRoute()
        toast("Waypoint ${route.size} added")
    }

    private fun redrawRoute() {

        routeLine?.let {
            map.overlays.remove(it)
        }

        if (route.size >= 2) {

            val line = Polyline().apply {
                setPoints(route)
            }

            routeLine = line
            map.overlays.add(line)
        }

        map.invalidate()
    }

    private fun playRoute() {

        if (route.size < 2) {
            toast("Add at least two waypoints")
            return
        }

        if (!ensureMockProvider()) return

        playing = true
        segment = 0
        step = 0

        selected = route.first()

        updateMarker()
        sendLocation(selected)

        handler.removeCallbacks(routeTask)
        handler.post(routeTask)

        toast("Route simulation started")
    }

    private fun clearRoute() {

        playing = false
        handler.removeCallbacks(routeTask)

        route.clear()
        redrawRoute()

        toast("Route cleared")
    }

    // FAVORITE LOCATIONS

    private fun savePlace() {

        val prefs = getSharedPreferences(
            "favorites",
            MODE_PRIVATE
        )

        val places = prefs.getStringSet(
            "places",
            emptySet()
        )?.toMutableSet() ?: mutableSetOf()

        places.add(
            "${selected.latitude},${selected.longitude}"
        )

        prefs.edit().putStringSet(
            "places",
            places
        ).apply()

        toast("Location saved")
    }

    private fun showFavorites() {

        val prefs = getSharedPreferences(
            "favorites",
            MODE_PRIVATE
        )

        val places = prefs.getStringSet(
            "places",
            emptySet()
        )?.toList() ?: emptyList()

        if (places.isEmpty()) {
            toast("No saved locations")
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Saved locations")
            .setItems(places.toTypedArray()) { _, index ->

                val parts = places[index].split(",")

                selected = GeoPoint(
                    parts[0].toDouble(),
                    parts[1].toDouble()
                )

                updateMarker()
                map.controller.animateTo(selected)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // SETUP HELP

    private fun showSetup() {

        AlertDialog.Builder(this)
            .setTitle("Enable mock location")
            .setMessage(
                "Open Android Developer Options, " +
                "select GPS Mock Location as your " +
                "mock location app, then try again."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun toast(message: String) {

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }

    // PERMISSIONS

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {

        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (
            requestCode == 100 &&
            grantResults.isNotEmpty() &&
            grantResults[0] ==
            PackageManager.PERMISSION_GRANTED
        ) {

            startMock()

        } else if (requestCode == 100) {

            toast("Location permission required")
        }
    }

    // ACTIVITY LIFECYCLE

    override fun onResume() {
        super.onResume()

        if (::map.isInitialized) {
            map.onResume()
        }
    }

    override fun onPause() {
        super.onPause()

        if (::map.isInitialized) {
            map.onPause()
        }
    }

    override fun onDestroy() {
        stopMock(false)
        super.onDestroy()
    }
}
