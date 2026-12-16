package id.imki.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color as AColor
import android.net.Uri
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import id.imki.app.maps.Geo
import id.imki.app.maps.Place
import id.imki.app.maps.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.ScaleBarOverlay
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.views.overlay.compass.CompassOverlay
import org.osmdroid.views.overlay.compass.InternalCompassOrientationProvider
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.io.File

private val LAYERS: List<Pair<String, OnlineTileSourceBase>> = listOf(
    "Standar" to TileSourceFactory.MAPNIK,
    "Detail jalan" to XYTileSource("HOT", 1, 19, 256, ".png",
        arrayOf("https://a.tile.openstreetmap.fr/hot/", "https://b.tile.openstreetmap.fr/hot/"), "© OpenStreetMap contributors, HOT"),
    "Topografi" to TileSourceFactory.OpenTopo,
)

/** Peta mode gelap: warna dibalik lalu dikurangi terangnya. */
private val DarkTiles = android.graphics.ColorMatrixColorFilter(
    android.graphics.ColorMatrix(floatArrayOf(
        -0.85f, 0f, 0f, 0f, 230f,
        0f, -0.85f, 0f, 0f, 230f,
        0f, 0f, -0.8f, 0f, 240f,
        0f, 0f, 0f, 1f, 0f,
    ))
)

fun initOsm(context: Context) {
    Configuration.getInstance().apply {
        userAgentValue = context.packageName
        osmdroidBasePath = File(context.filesDir, "osmdroid")
        osmdroidTileCache = File(context.filesDir, "osmdroid/tiles")
        tileFileSystemCacheMaxBytes = 600L * 1024 * 1024
        tileFileSystemCacheTrimBytes = 500L * 1024 * 1024
        expirationOverrideDuration = 14L * 24 * 3600 * 1000 // area yang pernah dibuka tetap ada offline
    }
}

@Composable
fun MapsScreen(startQuery: String?, onBack: () -> Unit, onLocationPermission: (() -> Unit) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val map = remember {
        initOsm(ctx)
        MapView(ctx).apply {
            setTileSource(LAYERS[0].second)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0; maxZoomLevel = 20.0
            controller.setZoom(5.0)
            controller.setCenter(GeoPoint(-2.5, 118.0)) // Indonesia
            overlays += RotationGestureOverlay(this).apply { isEnabled = true }
            overlays += ScaleBarOverlay(this).apply { setAlignBottom(true); setCentred(true) }
            overlays += CompassOverlay(ctx, InternalCompassOrientationProvider(ctx), this).apply { enableCompass() }
        }
    }
    var myLoc by remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    var query by remember { mutableStateOf(startQuery.orEmpty()) }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var selected by remember { mutableStateOf<Place?>(null) }
    var route by remember { mutableStateOf<Route?>(null) }
    var profile by remember { mutableStateOf("car") }
    var loading by remember { mutableStateOf("") }
    var layer by remember { mutableIntStateOf(0) }
    var dark by remember { mutableStateOf(false) }
    var showSteps by remember { mutableStateOf(false) }
    var nearbyLabel by remember { mutableStateOf<String?>(null) }

    val markers = remember { mutableListOf<Marker>() }
    var routeLine by remember { mutableStateOf<Polyline?>(null) }

    fun here(): GeoPoint? = myLoc?.myLocation
    fun center(): GeoPoint = map.mapCenter.let { GeoPoint(it.latitude, it.longitude) }

    fun clearMarkers() { markers.forEach { map.overlays.remove(it) }; markers.clear(); map.invalidate() }
    fun clearRoute() { routeLine?.let { map.overlays.remove(it) }; routeLine = null; route = null; showSteps = false; map.invalidate() }

    fun select(p: Place, zoom: Boolean = true) {
        selected = p; clearRoute()
        if (zoom) { map.controller.animateTo(GeoPoint(p.lat, p.lon), 17.0, 600L) }
    }

    fun showPlaces(list: List<Place>, fitAll: Boolean) {
        clearMarkers()
        list.forEach { p ->
            val m = Marker(map).apply {
                position = GeoPoint(p.lat, p.lon); title = p.name; snippet = p.detail
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setOnMarkerClickListener { _, _ -> select(p, zoom = false); true }
            }
            markers += m; map.overlays += m
        }
        if (fitAll && list.size > 1) {
            val box = BoundingBox.fromGeoPoints(list.map { GeoPoint(it.lat, it.lon) })
            map.post { runCatching { map.zoomToBoundingBox(box.increaseByScale(1.3f), true, 80) } }
        } else if (list.size == 1) select(list[0])
        map.invalidate()
    }

    fun search(q: String) {
        if (q.isBlank()) return
        loading = "Nyari \"$q\"…"; nearbyLabel = null
        scope.launch {
            val near = here() ?: center()
            val r = withContext(Dispatchers.IO) { runCatching { Geo.search(q, near.latitude, near.longitude) } }
            loading = ""
            r.onSuccess { results = it; if (it.isEmpty()) toast("Tempatnya gak ketemu") else showPlaces(it, true) }
                .onFailure { toast(it.message ?: "Gagal nyari, cek internet") }
        }
    }

    fun enableMyLocation(then: () -> Unit = {}) {
        onLocationPermission {
            if (myLoc == null) {
                val o = MyLocationNewOverlay(GpsMyLocationProvider(ctx), map).apply { enableMyLocation() }
                map.overlays += o; myLoc = o
            }
            myLoc?.runOnFirstFix { map.post { then() } }
            then()
        }
    }

    fun goToMe() = enableMyLocation {
        here()?.let { map.controller.animateTo(it, 17.0, 600L) }
    }

    fun doRoute(p: Place) {
        enableMyLocation()
        val from = here()
        if (from == null) { toast("Lokasi lu belum ketemu. Nyalain GPS terus coba lagi, ya"); return }
        loading = "Nyari rute terbaik…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Geo.route(profile, from.latitude, from.longitude, p.lat, p.lon) } }
            loading = ""
            r.onSuccess { rt ->
                routeLine?.let { map.overlays.remove(it) }
                val line = Polyline(map).apply {
                    setPoints(rt.points.map { GeoPoint(it.first, it.second) })
                    outlinePaint.color = AColor.parseColor("#7B5CFF"); outlinePaint.strokeWidth = 14f
                }
                map.overlays.add(1, line); routeLine = line; route = rt
                val box = BoundingBox.fromGeoPoints(line.actualPoints)
                map.post { runCatching { map.zoomToBoundingBox(box.increaseByScale(1.25f), true, 90) } }
                map.invalidate()
            }.onFailure { toast(it.message ?: "Gagal nyari rute") }
        }
    }

    fun nearby(label: String) {
        nearbyLabel = label; results = emptyList()
        val c = here() ?: center()
        if (map.zoomLevelDouble < 12 && here() == null) { toast("Geser peta ke area yang mau dicari dulu, atau nyalain lokasi"); return }
        loading = "Nyari $label terdekat…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Geo.nearby(label, c.latitude, c.longitude) } }
            loading = ""
            r.onSuccess { if (it.isEmpty()) toast("Gak ada $label di sekitar sini") else { results = it; showPlaces(it, true) } }
                .onFailure { toast(it.message ?: "Gagal nyari, coba lagi") }
        }
    }

    LaunchedEffect(Unit) {
        map.overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?) = false
            override fun longPressHelper(p: GeoPoint?): Boolean {
                p ?: return false
                scope.launch {
                    val pl = withContext(Dispatchers.IO) { Geo.reverse(p.latitude, p.longitude) }
                    val place = (pl ?: Place("Titik di peta", "", p.latitude, p.longitude)).copy(lat = p.latitude, lon = p.longitude)
                    showPlaces(listOf(place), false); select(place, zoom = false)
                }
                return true
            }
        }))
        enableMyLocation { if (startQuery.isNullOrBlank()) here()?.let { map.controller.animateTo(it, 15.0, 500L) } }
        if (!startQuery.isNullOrBlank()) search(startQuery)
    }
    DisposableEffect(Unit) {
        map.onResume()
        onDispose { myLoc?.disableMyLocation(); map.onPause(); map.onDetach() }
    }

    Box(Modifier.fillMaxSize().background(ImkiBg)) {
        AndroidView({ map }, Modifier.fillMaxSize()) { v ->
            v.setTileSource(LAYERS[layer].second)
            v.overlayManager.tilesOverlay.setColorFilter(if (dark) DarkTiles else null)
        }

        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(10.dp)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xE616152C)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Kembali") }
                TextField(
                    query, { query = it }, Modifier.weight(1f),
                    placeholder = { Text("Cari tempat, alamat, jalan…") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search(query) }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                if (query.isNotEmpty()) IconButton(onClick = { query = ""; results = emptyList(); clearMarkers(); selected = null; clearRoute() }) {
                    Icon(Icons.Outlined.Close, "Hapus")
                } else IconButton(onClick = { search(query) }) { Icon(Icons.Outlined.Search, "Cari") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Geo.NEARBY.keys.forEach { l ->
                    FilterChip(nearbyLabel == l, { nearby(l) }, label = { Text(l) },
                        modifier = Modifier.background(Color(0xCC16152C), RoundedCornerShape(8.dp)))
                }
            }
            if (loading.isNotBlank()) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp), color = ImkiPurpleLight)
                Text(loading, fontSize = 12.sp, modifier = Modifier.background(Color(0xCC16152C)).padding(4.dp))
            }
            if (results.isNotEmpty() && selected == null) {
                Column(
                    Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(max = 280.dp).clip(RoundedCornerShape(16.dp))
                        .background(Color(0xF016152C)).verticalScroll(rememberScrollState())
                ) {
                    val me = here()
                    results.forEach { p ->
                        Column(Modifier.fillMaxWidth().clickable { select(p) }.padding(horizontal = 14.dp, vertical = 9.dp)) {
                            Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val d = me?.let { " • " + Geo.fmtDistance(Geo.distance(it.latitude, it.longitude, p.lat, p.lon)) }.orEmpty()
                            Text(p.detail + d, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RoundBtn({ goToMe() }) { Icon(Icons.Outlined.MyLocation, "Lokasiku") }
            RoundBtn({ layer = (layer + 1) % LAYERS.size; toast("Peta: ${LAYERS[layer].first}") }) { Icon(Icons.Outlined.Layers, "Ganti peta") }
            RoundBtn({ dark = !dark }) { Icon(Icons.Outlined.DarkMode, "Mode gelap") }
        }

        selected?.let { p ->
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(10.dp)
                    .clip(RoundedCornerShape(20.dp)).background(Color(0xF216152C)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        if (p.detail.isNotBlank()) Text(p.detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        here()?.let { Text("Jarak lurus " + Geo.fmtDistance(Geo.distance(it.latitude, it.longitude, p.lat, p.lon)), fontSize = 12.sp, color = ImkiCyan) }
                    }
                    IconButton(onClick = { selected = null; clearRoute() }) { Icon(Icons.Outlined.Close, "Tutup") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("car" to "Motor/Mobil", "bike" to "Sepeda", "foot" to "Jalan kaki").forEach { (k, l) ->
                        FilterChip(profile == k, { profile = k; if (route != null) doRoute(p) }, label = { Text(l, fontSize = 12.sp) })
                    }
                }
                route?.let { r ->
                    Text("${Geo.fmtDistance(r.distance)} • ±${Geo.fmtDuration(r.duration)}", fontWeight = FontWeight.Bold, color = ImkiPurpleLight)
                    TextButton(onClick = { showSteps = !showSteps }) { Text(if (showSteps) "Sembunyikan petunjuk" else "Lihat petunjuk belokan (${r.steps.size})") }
                    if (showSteps) Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        r.steps.forEachIndexed { i, s ->
                            Row(Modifier.fillMaxWidth().clickable { map.controller.animateTo(GeoPoint(s.lat, s.lon), 18.0, 500L) }.padding(vertical = 4.dp)) {
                                Text("${i + 1}.", Modifier.width(26.dp), fontSize = 13.sp, color = ImkiCyan)
                                Text(s.text, Modifier.weight(1f), fontSize = 13.sp)
                                if (s.distance > 0) Text(Geo.fmtDistance(s.distance), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { doRoute(p) }) { Text(if (route == null) "Rute" else "Rute ulang") }
                    OutlinedButton(onClick = {
                        val u = Uri.parse("google.navigation:q=${p.lat},${p.lon}&mode=${if (profile == "foot") "w" else if (profile == "bike") "b" else "d"}")
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, u)) }.onFailure {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}")))
                        }
                    }) { Text("Navigasi suara") }
                    OutlinedButton(onClick = {
                        val text = "${p.name}\nhttps://www.openstreetmap.org/?mlat=${p.lat}&mlon=${p.lon}#map=18/${p.lat}/${p.lon}"
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Bagikan lokasi"))
                    }) { Text("Bagikan") }
                }
            }
        } ?: Text(
            "Tahan lama di peta buat pilih titik • © OpenStreetMap",
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 30.dp)
                .background(Color(0xAA16152C), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun RoundBtn(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(Color(0xE616152C)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}
