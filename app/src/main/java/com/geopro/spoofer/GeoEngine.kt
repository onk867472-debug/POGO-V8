package com.geopro.spoofer

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class GeoPoint(
    val name: String,
    val lat: Double,
    val lng: Double,
    val altitude: Double = 115.0
)

enum class SpoofMode(val label: String) {
    TELEPORT("Teleport"),
    TWO_SPOT("Two-Spot"),
    MULTI_SPOT("Multi-Spot"),
    JOYSTICK("Joystick 360")
}

object GeoEngine {
    private const val EARTH_RADIUS_M = 6371000.0

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_M * c
    }

    fun bearingDegrees(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val lat1R = Math.toRadians(lat1)
        val lat2R = Math.toRadians(lat2)
        val dLngR = Math.toRadians(lng2 - lng1)
        val y = sin(dLngR) * cos(lat2R)
        val x = cos(lat1R) * sin(lat2R) - sin(lat1R) * cos(lat2R) * cos(dLngR)
        val deg = Math.toDegrees(atan2(y, x))
        return ((deg + 360.0) % 360.0).toFloat()
    }

    fun moveByMeters(lat: Double, lng: Double, distanceM: Double, bearingDeg: Double): Pair<Double, Double> {
        val br = Math.toRadians(bearingDeg)
        val angDist = distanceM / EARTH_RADIUS_M
        val lat1 = Math.toRadians(lat)
        val lng1 = Math.toRadians(lng)

        val lat2 = asin(
            sin(lat1) * cos(angDist) + cos(lat1) * sin(angDist) * cos(br)
        )
        val lng2 = lng1 + atan2(
            sin(br) * sin(angDist) * cos(lat1),
            cos(angDist) - sin(lat1) * sin(lat2)
        )
        return Pair(Math.toDegrees(lat2), Math.toDegrees(lng2))
    }

    fun exportGpx(waypoints: List<GeoPoint>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"GeoPro MocPOGO Full\"><trk><name>Route</name><trkseg>\n")
        for (p in waypoints) {
            sb.append("  <trkpt lat=\"").append(p.lat).append("\" lon=\"").append(p.lng)
                .append("\"><ele>").append(p.altitude).append("</ele><name>").append(p.name)
                .append("</name></trkpt>\n")
        }
        sb.append("</trkseg></trk></gpx>")
        return sb.toString()
    }
}
