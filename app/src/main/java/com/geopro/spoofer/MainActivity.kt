package com.geopro.spoofer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import androidx.compose.material3.TextButton
import android.widget.Toast
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val BgDark = Color(0xFF0A0F1C)
private val CardDark = Color(0xFF131B2E)
private val AccentCyan = Color(0xFF00E5FF)
private val AccentEmerald = Color(0xFF10B981)
private val AccentAmber = Color(0xFFF59E0B)
private val TextMuted = Color(0xFF94A3B8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val izin = mutableListOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        if (android.os.Build.VERSION.SDK_INT >= 33) izin.add(android.Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(izin.toTypedArray(), 1)
        setContent {
            val scheme = darkColorScheme(
                primary = AccentCyan,
                secondary = AccentEmerald,
                background = BgDark,
                surface = CardDark
            )
            MaterialTheme(colorScheme = scheme) {
                MocPOGOFullApp(
                    onStartService = { cfg ->
                        val intent = Intent(this, MockLocationService::class.java).apply {
                            putExtra(MockLocationService.EXTRA_MODE, cfg.mode.name)
                            putExtra(MockLocationService.EXTRA_LAT, cfg.lat)
                            putExtra(MockLocationService.EXTRA_LNG, cfg.lng)
                            putExtra(MockLocationService.EXTRA_SPEED_KMH, cfg.speedKmh)
                            putExtra(MockLocationService.EXTRA_INTERVAL, cfg.intervalMs)
                            putExtra(MockLocationService.EXTRA_LOOP, cfg.loopRoute)
                            putExtra(MockLocationService.EXTRA_PING_PONG, cfg.pingPong)
                            if (cfg.waypoints.size >= 2) {
                                val arr = DoubleArray(cfg.waypoints.size * 2)
                                cfg.waypoints.forEachIndexed { i, p ->
                                    arr[i * 2] = p.lat
                                    arr[i * 2 + 1] = p.lng
                                }
                                putExtra(MockLocationService.EXTRA_ROUTE_COORDS, arr)
                            }
                        }
                        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            startForegroundService(intent)
                        } else {
                            Toast.makeText(this, "Izinkan akses lokasi dulu", Toast.LENGTH_LONG).show()
                        }
                    },
                    onStopService = {
                        val intent = Intent(this, MockLocationService::class.java).apply {
                            action = MockLocationService.ACTION_STOP
                        }
                        startService(intent)
                    },
                    onOpenDevOptions = {
                        try {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                        } catch (_: Exception) {
                            Toast.makeText(this, "Aktifkan Opsi Pengembang dulu", Toast.LENGTH_LONG).show()
                        }
                    }
                )
            }
        }
    }
}

data class SpoofConfig(
    val mode: SpoofMode,
    val lat: Double,
    val lng: Double,
    val speedKmh: Double,
    val intervalMs: Long,
    val loopRoute: Boolean,
    val pingPong: Boolean,
    val waypoints: List<GeoPoint>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MocPOGOFullApp(
    onStartService: (SpoofConfig) -> Unit,
    onStopService: () -> Unit,
    onOpenDevOptions: () -> Unit
) {
    val context = LocalContext.current

    val presets = remember {
        listOf(
            GeoPoint("SDN Sintung Barat", -8.610211, 116.217324),
            GeoPoint("Sirkuit Mandalika", -8.8955, 116.3064),
            GeoPoint("Pantai Kuta Lombok", -8.8958, 116.2776),
            GeoPoint("Bandara LOP", -8.7573, 116.2767)
        )
    }

    var selectedMode by remember { mutableStateOf(SpoofMode.TELEPORT) }
    val prefs = remember { context.getSharedPreferences("lokasi", Context.MODE_PRIVATE) }
    var latText by remember { mutableStateOf(prefs.getString("lat", "-8.610211") ?: "-8.610211") }
    var lngText by remember { mutableStateOf(prefs.getString("lng", "116.217324") ?: "116.217324") }
    var speedKmh by remember { mutableFloatStateOf(5.0f) }
    var intervalMs by remember { mutableFloatStateOf(1000f) }
    var loopRoute by remember { mutableStateOf(true) }
    var pingPong by remember { mutableStateOf(false) }
    var isActive by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) } // 0=Radar, 1=Rute, 2=Pro

    var waypoints by remember {
        mutableStateOf(
            listOf(
                GeoPoint("SDN Sintung Barat", -8.610211, 116.217324),
                GeoPoint("Kuta", -8.8958, 116.2776),
                GeoPoint("Mandalika", -8.8955, 116.3064)
            )
        )
    }

    var joystickOffset by remember { mutableStateOf(Offset.Zero) }
    var gpxPreview by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            isActive = MockLocationService.running
            delay(500L)
        }
    }

    fun turn(bearing: Float) {
        if (isActive && selectedMode == SpoofMode.JOYSTICK) {
            context.startService(Intent(context, MockLocationService::class.java)
                .setAction(MockLocationService.ACTION_TURN)
                .putExtra(MockLocationService.EXTRA_BEARING, bearing))
        }
    }

    var query by remember { mutableStateOf("") }
    var favName by remember { mutableStateOf("") }
    var favs by remember {
        mutableStateOf((prefs.getString("fav", "") ?: "").split("\n").filter { it.split("|").size == 3 })
    }

    fun pesan(t: String) = Toast.makeText(context, t, Toast.LENGTH_SHORT).show()

    fun saveFavs(list: List<String>) {
        favs = list
        prefs.edit().putString("fav", list.joinToString("\n")).apply()
    }

    var postCode by remember { mutableStateOf("-") }
    var placeName by remember { mutableStateOf("Mencari nama lokasi...") }
    LaunchedEffect(latText, lngText, favs) {
        val lat = latText.toDoubleOrNull()
        val lng = lngText.toDoubleOrNull()
        postCode = "-"
        if (lat == null || lng == null || lat !in -85.0..85.0 || lng !in -180.0..180.0) {
            placeName = "Koordinat tidak benar"
            return@LaunchedEffect
        }
        // nama favorit dan lokasi cepat didahulukan (jarak paling jauh 100 m)
        val known = favs.map { it.split("|") }.firstOrNull {
            val a = it[1].toDoubleOrNull()
            val b = it[2].toDoubleOrNull()
            a != null && b != null && GeoEngine.distanceMeters(lat, lng, a, b) <= 100.0
        }?.get(0) ?: presets.firstOrNull { GeoEngine.distanceMeters(lat, lng, it.lat, it.lng) <= 100.0 }?.name
        if (known != null) {
            placeName = known
        } else {
            placeName = "Mencari nama lokasi..."
        }
        delay(700L)
        val found = withContext(Dispatchers.IO) {
            try {
                @Suppress("DEPRECATION")
                val a = android.location.Geocoder(context, java.util.Locale("id", "ID"))
                    .getFromLocation(lat, lng, 1)?.firstOrNull()
                postCode = a?.postalCode ?: "-"
                listOfNotNull(a?.thoroughfare, a?.subLocality, a?.locality, a?.subAdminArea, a?.adminArea)
                    .distinct().joinToString(", ").ifEmpty { "Nama lokasi tidak tersedia" }
            } catch (_: java.io.IOException) {
                "Nama lokasi perlu internet"
            }
        }
        if (known == null) placeName = found
    }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        Thread {
            val r = try {
                @Suppress("DEPRECATION")
                android.location.Geocoder(context).getFromLocationName(q, 1)?.firstOrNull()
            } catch (_: Exception) { null }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (r == null) pesan("Tempat tidak ditemukan") else {
                    latText = String.format(java.util.Locale.US, "%.6f", r.latitude)
                    lngText = String.format(java.util.Locale.US, "%.6f", r.longitude)
                }
            }
        }.start()
    }

    fun currentLat(): Double = latText.toDoubleOrNull() ?: -8.610211
    fun currentLng(): Double = lngText.toDoubleOrNull() ?: 116.217324

    fun startSpoof() {
        val lat = currentLat()
        val lng = currentLng()
        if (latText.toDoubleOrNull()?.let { it in -85.0..85.0 } != true ||
            lngText.toDoubleOrNull()?.let { it in -180.0..180.0 } != true) {
            Toast.makeText(context, "Koordinat tidak benar", Toast.LENGTH_LONG).show()
            return
        }
        val routePts = when (selectedMode) {
            SpoofMode.TWO_SPOT -> waypoints.take(2)
            SpoofMode.MULTI_SPOT -> waypoints
            else -> emptyList()
        }
        onStartService(
            SpoofConfig(
                mode = selectedMode,
                lat = lat,
                lng = lng,
                speedKmh = speedKmh.toDouble(),
                intervalMs = intervalMs.toLong().coerceAtLeast(250L),
                loopRoute = loopRoute,
                pingPong = pingPong,
                waypoints = routePts
            )
        )
    }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark),
                title = {
                    Column {
                        Text("GeoPro MocPOGO Full", fontWeight = FontWeight.Bold, color = Color.White)
                        Text(
                            if (isActive) "LIVE • ${selectedMode.label}" else "STANDBY • Siap Spoof",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isActive) AccentEmerald else TextMuted
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenDevOptions) {
                        Icon(Icons.Default.Settings, contentDescription = "Opsi Pengembang", tint = AccentCyan)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = CardDark) {
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Icon(Icons.Default.Radar, contentDescription = null) },
                    label = { Text("Radar") }
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Icon(Icons.Default.Route, contentDescription = null) },
                    label = { Text("Rute") }
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Icon(Icons.Default.Tune, contentDescription = null) },
                    label = { Text("Pro") }
                )
            }
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                // Mode Switcher ala MocPOGO
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SpoofMode.entries.forEach { mode ->
                        val active = mode == selectedMode
                        FilterChip(
                            selected = active,
                            onClick = { selectedMode = mode },
                            label = { Text(mode.label, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            when (activeTab) {
                0 -> {
                    item {
                        // Radar & Live Telemetry Card
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CardDark),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    label = { Text("Cari nama tempat") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(onClick = { search() }, modifier = Modifier.fillMaxWidth()) { Text("Cari") }
                                AndroidView(
                                    modifier = Modifier.fillMaxWidth().height(280.dp).clipToBounds(),
                                    factory = { ctx ->
                                        org.osmdroid.config.Configuration.getInstance().userAgentValue = ctx.packageName
                                        MapView(ctx).apply {
                                            setTileSource(TileSourceFactory.MAPNIK)
                                            setMultiTouchControls(true)
                                            controller.setZoom(16.0)
                                            setOnTouchListener { v, _ -> v.parent.requestDisallowInterceptTouchEvent(true); false }
                                            overlays.add(MapEventsOverlay(object : MapEventsReceiver {
                                                override fun singleTapConfirmedHelper(p: org.osmdroid.util.GeoPoint): Boolean {
                                                    latText = String.format(java.util.Locale.US, "%.6f", p.latitude)
                                                    lngText = String.format(java.util.Locale.US, "%.6f", p.longitude)
                                                    return true
                                                }
                                                override fun longPressHelper(p: org.osmdroid.util.GeoPoint) = false
                                            }))
                                        }
                                    },
                                    update = { map ->
                                        val label = placeName
                                        val lat = latText.toDoubleOrNull()
                                        val lng = lngText.toDoubleOrNull()
                                        if (lat != null && lng != null && lat in -85.0..85.0 && lng in -180.0..180.0) {
                                            val pt = org.osmdroid.util.GeoPoint(lat, lng)
                                            val old = map.overlays.filterIsInstance<Marker>().firstOrNull()
                                            if (old == null || old.position != pt) {
                                                map.overlays.removeAll { it is Marker }
                                                map.overlays.add(Marker(map).apply { position = pt })
                                                map.controller.setCenter(pt)
                                                map.invalidate()
                                            }
                                            map.overlays.filterIsInstance<Marker>().firstOrNull()?.let {
                                                it.title = label
                                                it.showInfoWindow()
                                                map.invalidate()
                                            }
                                        }
                                    }
                                )
                                Text("© OpenStreetMap • ketuk peta untuk memilih", color = TextMuted)
                                Text("Lokasi: $placeName", color = Color.White, fontWeight = FontWeight.Bold)
                                Text("Koordinat: $latText, $lngText", color = Color.White)
                                Text("Kode pos: $postCode", color = Color.White)

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = latText,
                                        onValueChange = { latText = it },
                                        label = { Text("Latitude") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = lngText,
                                        onValueChange = { lngText = it },
                                        label = { Text("Longitude") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                Button(
                                    onClick = {
                                        val lat = latText.toDoubleOrNull()
                                        val lng = lngText.toDoubleOrNull()
                                        if (lat != null && lng != null && lat in -85.0..85.0 && lng in -180.0..180.0) {
                                            prefs.edit().putString("lat", latText).putString("lng", lngText).apply()
                                            Toast.makeText(context, "Lokasi awal disimpan", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Koordinat tidak benar", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Jadikan Lokasi Awal")
                                }

                                OutlinedTextField(
                                    value = favName,
                                    onValueChange = { favName = it },
                                    label = { Text("Nama favorit") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedButton(
                                    onClick = {
                                        val name = favName.trim().replace("|", " ")
                                        if (name.isEmpty() || latText.toDoubleOrNull() == null || lngText.toDoubleOrNull() == null) {
                                            pesan("Isi nama dan koordinat dulu")
                                        } else {
                                            saveFavs(favs.filterNot { it.startsWith("$name|") } + "$name|$latText|$lngText")
                                            favName = ""
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Simpan ke Favorit") }
                                favs.forEach { item ->
                                    val (name, lat, lng) = item.split("|")
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { latText = lat; lngText = lng }, modifier = Modifier.weight(1f)) { Text(name) }
                                        IconButton(onClick = { saveFavs(favs - item) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = Color(0xFFF87171))
                                        }
                                    }
                                }

                                // Preset Lokasi Cepat
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    presets.take(2).forEach { p ->
                                        AssistChip(
                                            onClick = {
                                                latText = p.lat.toString()
                                                lngText = p.lng.toString()
                                            },
                                            label = { Text(p.name, maxLines = 1) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        // 360 Joystick Control
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CardDark),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Joystick 360° • ${speedKmh.toInt()} km/jam", fontWeight = FontWeight.SemiBold, color = Color.White)
                                val maxRadius = 56f
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(150.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF0D1424))
                                        .border(2.dp, AccentCyan.copy(alpha = 0.5f), CircleShape)
                                        .pointerInput(Unit) {
                                            detectDragGestures(
                                                onDragEnd = { joystickOffset = Offset.Zero; turn(-1f) },
                                                onDragCancel = { joystickOffset = Offset.Zero; turn(-1f) }
                                            ) { change, dragAmount ->
                                                change.consume()
                                                val next = joystickOffset + dragAmount
                                                val dist = kotlin.math.hypot(next.x, next.y)
                                                joystickOffset = if (dist > maxRadius) {
                                                    Offset(next.x / dist * maxRadius, next.y / dist * maxRadius)
                                                } else next
                                                val angleDeg = (Math.toDegrees(kotlin.math.atan2(next.y.toDouble(), next.x.toDouble())) + 450.0) % 360.0
                                                if (isActive && selectedMode == SpoofMode.JOYSTICK) {
                                                    turn(angleDeg.toFloat())
                                                } else {
                                                    val stepM = (speedKmh / 3.6) * (intervalMs / 1000.0) * (dist / maxRadius).coerceIn(0.1f, 1.5f)
                                                    val moved = GeoEngine.moveByMeters(currentLat(), currentLng(), stepM, angleDeg)
                                                    latText = String.format(java.util.Locale.US, "%.6f", moved.first)
                                                    lngText = String.format(java.util.Locale.US, "%.6f", moved.second)
                                                }
                                            }
                                        }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .offset(x = joystickOffset.x.dp * 0.45f, y = joystickOffset.y.dp * 0.45f)
                                            .size(46.dp)
                                            .clip(CircleShape)
                                            .background(AccentCyan)
                                    )
                                }
                            }
                        }
                    }
                }

                1 -> {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CardDark),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Waypoints (${waypoints.size})", fontWeight = FontWeight.Bold, color = Color.White)
                                    Button(onClick = {
                                        waypoints = waypoints + GeoPoint(
                                            "Titik ${waypoints.size + 1}",
                                            currentLat(),
                                            currentLng()
                                        )
                                    }) {
                                        Text("+ Tambah")
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = loopRoute, onClick = { loopRoute = !loopRoute }, label = { Text("Loop") })
                                    FilterChip(selected = pingPong, onClick = { pingPong = !pingPong }, label = { Text("Ping-Pong") })
                                }
                            }
                        }
                    }
                    itemsIndexed(waypoints) { idx, wp ->
                        Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("${idx + 1}. ${wp.name}", fontWeight = FontWeight.SemiBold, color = Color.White)
                                    Text("${wp.lat}, ${wp.lng}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                IconButton(onClick = {
                                    if (waypoints.size > 2) waypoints = waypoints.filterIndexed { i, _ -> i != idx }
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFF87171))
                                }
                            }
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = {
                                gpxPreview = GeoEngine.exportGpx(waypoints)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("route.gpx", gpxPreview))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Salin GPX Rute ke Clipboard")
                        }
                    }
                }

                2 -> {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CardDark),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Kecepatan Target: ${speedKmh.toInt()} km/jam", color = Color.White)
                                Slider(value = speedKmh, onValueChange = { speedKmh = it }, valueRange = 1f..100f)

                                Text("Interval Update: ${intervalMs.toInt()} ms", color = Color.White)
                                Slider(value = intervalMs, onValueChange = { intervalMs = it }, valueRange = 250f..4000f)

                            }
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { startSpoof() },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald),
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) {
                        Text(if (isActive) "Perbarui Spoof" else "Mulai Spoof", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            onStopService()
                            isActive = false
                        },
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) {
                        Text("Hentikan", color = Color.White)
                    }
                }
            }
        }
    }
}
