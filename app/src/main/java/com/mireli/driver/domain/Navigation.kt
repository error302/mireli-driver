package com.mireli.driver.domain

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class NavigationStop(val id:String,val name:String,val latitude:Double,val longitude:Double) {
    val valid:Boolean get()=name.isNotBlank() && latitude.isFinite() && longitude.isFinite() &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0 && !(latitude==0.0&&longitude==0.0)
}
object DriverNavigation {
    /** The shared route contract orders stages from the terminus outwards. */
    fun orderedStops(stages:List<NavigationStop>,direction:String):List<NavigationStop> = when(direction){
        "FROM_TERMINUS"->stages
        "TO_TERMINUS"->stages.reversed()
        else->emptyList()
    }
    fun primaryStop(
        stages: List<NavigationStop>,
        direction: String,
        phase: String,
        bookedStageIds: Set<String> = emptySet(),
        hasDoorAddress: Boolean = false
    ): NavigationStop? {
        val pickingUp = when (phase) {
            "accepted", "at_pickup" -> true
            "in_progress" -> false
            else -> return null
        }
        val route = orderedStops(stages, direction)
        val fromTerminus = direction == "FROM_TERMINUS"
        if (pickingUp == fromTerminus) {
            return (if (fromTerminus) route.firstOrNull() else route.lastOrNull())?.takeIf { it.valid }
        }
        if (hasDoorAddress) return null
        val passengerStops = if (fromTerminus) route.drop(1) else route.dropLast(1)
        val target = if (bookedStageIds.isNotEmpty()) {
            passengerStops.firstOrNull { it.id in bookedStageIds }
        } else {
            passengerStops.singleOrNull()
        }
        return target?.takeIf { it.valid }
    }
    fun hasKnownFerryAlternative(origin: GeoPoint?, stop: NavigationStop?): Boolean =
        stop?.takeIf { it.valid }?.let {
            dongoKunduWaypoint(origin, GeoPoint(it.latitude, it.longitude)) != null
        } == true

    fun dongoKunduWaypoint(origin: GeoPoint?, destination: GeoPoint): GeoPoint? {
        fun GeoPoint.northBank() = latitude in -4.067..-3.87 && longitude in 39.53..39.8
        fun GeoPoint.southBank() = latitude in -4.45..-4.08 && longitude in 39.43..39.73
        // Direction-specific carriageways on Mteza Bridge.
        return when {
            origin == null -> null
            origin.southBank() && destination.northBank() -> GeoPoint(-4.0734347, 39.5763768)
            origin.northBank() && destination.southBank() -> GeoPoint(-4.0734986, 39.5770146)
            else -> null
        }
    }

    fun directions(stop: NavigationStop, avoidFerries: Boolean = false, origin: GeoPoint? = null): String? {
        if (!stop.valid) return null
        val destination = GeoPoint(stop.latitude, stop.longitude)
        val route = "https://www.google.com/maps/dir/?api=1&destination=${encode("${stop.latitude},${stop.longitude}")}&travelmode=driving"
        if (!avoidFerries) return "$route&dir_action=navigate"
        val bypass = dongoKunduWaypoint(origin, destination) ?: return "$route&avoid=ferries"
        val waypoint = encode("${bypass.latitude},${bypass.longitude}")
        return "$route&avoid=ferries&waypoints=$waypoint"
    }
    fun addressSearch(address:String):String?=address.trim().takeIf{it.length in 3..300 && it.none{c->c.code<32}}?.let{
        "https://www.google.com/maps/search/?api=1&query=${encode(it)}"
    }
    private fun encode(value:String)=URLEncoder.encode(value,StandardCharsets.UTF_8.name())
}
