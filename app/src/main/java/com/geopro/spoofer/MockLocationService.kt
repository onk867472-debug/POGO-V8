package com.geopro.spoofer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import java.util.Locale

class MockLocationService : Service() {

    private lateinit var locationManager: LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false

    private var mode = SpoofMode.TELEPORT
    private var baseLat = -8.610211
    private var baseLng = 116.217324
    private var altitude = 115.0
    private var speedKmh = 5.0
    private var intervalMs = 1000L
    private var loopRoute = true
    private var pingPong = false

    private var waypoints: List<GeoPoint> = emptyList()
    private var currentSegment = 0
    private var direction = 1
    private var currentBearing = 0f
    private var arrived = false

    private val mockRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            stepAndInject()
            handler.postDelayed(this, intervalMs)
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMocking()
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        if (intent.action == ACTION_TURN) {
            if (isRunning) {
                val b = intent.getFloatExtra(EXTRA_BEARING, -1f)
                arrived = b < 0f
                if (!arrived) currentBearing = b
            } else stopSelf()
            return START_NOT_STICKY
        }
        arrived = false

        val modeName = intent?.getStringExtra(EXTRA_MODE) ?: SpoofMode.TELEPORT.name
        mode = runCatching { SpoofMode.valueOf(modeName) }.getOrDefault(SpoofMode.TELEPORT)

        arrived = mode == SpoofMode.JOYSTICK
        baseLat = intent?.getDoubleExtra(EXTRA_LAT, baseLat) ?: baseLat
        baseLng = intent?.getDoubleExtra(EXTRA_LNG, baseLng) ?: baseLng
        speedKmh = intent?.getDoubleExtra(EXTRA_SPEED_KMH, speedKmh) ?: speedKmh
        intervalMs = intent?.getLongExtra(EXTRA_INTERVAL, intervalMs) ?: intervalMs
        loopRoute = intent?.getBooleanExtra(EXTRA_LOOP, true) ?: true
        pingPong = intent?.getBooleanExtra(EXTRA_PING_PONG, false) ?: false

        val coords = intent?.getDoubleArrayExtra(EXTRA_ROUTE_COORDS)
        if (coords != null && coords.size >= 4) {
            val pts = mutableListOf<GeoPoint>()
            var i = 0
            while (i + 1 < coords.size) {
                pts.add(GeoPoint("WP-" + (pts.size + 1), coords[i], coords[i + 1], altitude))
                i += 2
            }
            waypoints = pts
            currentSegment = 0
            direction = 1
            baseLat = pts.first().lat
            baseLng = pts.first().lng
        } else {
            waypoints = emptyList()
        }

        val latStr = String.format(Locale.US, "%.4f", baseLat)
        val lngStr = String.format(Locale.US, "%.4f", baseLng)
        try {
            startForeground(NOTIF_ID, buildNotification("${mode.label} aktif • $latStr, $lngStr"))
        } catch (_: SecurityException) { stopSelf(); return START_NOT_STICKY }
        startMocking()
        return START_NOT_STICKY
    }

    private fun startMocking() {
        try {
            try { locationManager.removeTestProvider(LocationManager.GPS_PROVIDER) } catch (_: IllegalArgumentException) {}
            locationManager.addTestProvider(
                LocationManager.GPS_PROVIDER,
                false, false, false, false, true, true, true, 1, 1
            )
            locationManager.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true)
            isRunning = true
            running = true
            handler.removeCallbacks(mockRunnable)
            handler.post(mockRunnable)
        } catch (_: Exception) {
            Toast.makeText(this, "Pilih aplikasi ini di Aplikasi lokasi palsu (Opsi Dev)", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun stepAndInject() {
        val dtSec = intervalMs / 1000.0
        val effectiveSpeedMs = if (arrived) 0.0 else speedKmh / 3.6

        when (mode) {
            SpoofMode.TELEPORT -> {
            }
            SpoofMode.JOYSTICK -> {
                if (speedKmh > 0.2) {
                    val stepM = effectiveSpeedMs * dtSec
                    val moved = GeoEngine.moveByMeters(baseLat, baseLng, stepM, currentBearing.toDouble())
                    baseLat = moved.first
                    baseLng = moved.second
                }
            }
            SpoofMode.TWO_SPOT, SpoofMode.MULTI_SPOT -> {
                if (waypoints.size >= 2 && !arrived) {
                    val nextIdx = (currentSegment + direction).coerceIn(0, waypoints.lastIndex)
                    val target = waypoints[nextIdx]
                    val dist = GeoEngine.distanceMeters(baseLat, baseLng, target.lat, target.lng)
                    val stepM = effectiveSpeedMs * dtSec
                    currentBearing = GeoEngine.bearingDegrees(baseLat, baseLng, target.lat, target.lng)

                    if (dist <= stepM || dist < 4.0) {
                        baseLat = target.lat
                        baseLng = target.lng
                        currentSegment = nextIdx
                        if (direction > 0 && nextIdx == waypoints.lastIndex) {
                            if (pingPong) {
                                direction = -1
                            } else if (loopRoute) {
                                currentSegment = 0
                                baseLat = waypoints.first().lat
                                baseLng = waypoints.first().lng
                            } else {
                                arrived = true
                            }
                        } else if (direction < 0 && nextIdx == 0) {
                            if (pingPong) {
                                direction = 1
                            } else if (loopRoute) {
                                direction = 1
                            } else {
                                arrived = true
                            }
                        }
                    } else {
                        val moved = GeoEngine.moveByMeters(baseLat, baseLng, stepM, currentBearing.toDouble())
                        baseLat = moved.first
                        baseLng = moved.second
                    }
                }
            }
        }

        val mockLocation = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = baseLat
            longitude = baseLng
            altitude = this@MockLocationService.altitude
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            accuracy = 3f
            speed = if (mode == SpoofMode.TELEPORT || arrived) 0f else effectiveSpeedMs.toFloat()
            bearing = currentBearing
        }

        try {
            locationManager.setTestProviderLocation(LocationManager.GPS_PROVIDER, mockLocation)
        } catch (_: Exception) { }
    }

    private fun stopMocking() {
        isRunning = false
        running = false
        handler.removeCallbacks(mockRunnable)
        try {
            locationManager.removeTestProvider(LocationManager.GPS_PROVIDER)
        } catch (_: Exception) { }
    }

    override fun onDestroy() {
        stopMocking()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "GeoPro MocPOGO Engine",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("GeoPro MocPOGO Full")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .build()
    }

    companion object {
        @Volatile var running = false
        const val ACTION_TURN = "com.geopro.spoofer.TURN"
        const val EXTRA_BEARING = "extra_bearing"
        const val CHANNEL_ID = "geopro_mocpogo_channel"
        const val NOTIF_ID = 2026
        const val ACTION_STOP = "com.geopro.spoofer.STOP"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LNG = "extra_lng"
        const val EXTRA_SPEED_KMH = "extra_speed_kmh"
        const val EXTRA_INTERVAL = "extra_interval"
        const val EXTRA_LOOP = "extra_loop"
        const val EXTRA_PING_PONG = "extra_ping_pong"
        const val EXTRA_ROUTE_COORDS = "extra_route_coords"
    }
}
