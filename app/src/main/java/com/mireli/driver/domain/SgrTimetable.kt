package com.mireli.driver.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.json.JSONArray

internal object SgrTimetable {
    val zone: ZoneId = ZoneId.of("Africa/Nairobi")

    enum class Movement { Arrival, Departure }

    data class Service(
        val name: String,
        val movement: Movement,
        val clock: LocalTime,
        val dayOffset: Long,
        val serviceDays: Set<Int>,
    )

    data class Event(val service: Service, val at: Instant)

    fun atStation(trains: JSONArray, stationCode: String): List<Service> =
        (0 until trains.length()).mapNotNull { index ->
            val train = trains.getJSONObject(index)
            val departure = when (stationCode) {
                train.getString("originCode") -> true
                train.getString("destCode") -> false
                else -> return@mapNotNull null
            }
            val days = train.getJSONArray("serviceDays")
            val serviceDays = (0 until days.length()).map { days.getInt(it) }.toSet()
            require(serviceDays.isNotEmpty() && serviceDays.all { it in 0..6 })
            val offset = if (departure) 0 else train.getInt("destDayOffset")
            require(offset in 0..1)
            Service(train.getString("name"), if (departure) Movement.Departure else Movement.Arrival,
                LocalTime.parse(train.getString(if (departure) "originTime" else "destTime")), offset.toLong(), serviceDays)
        }

    fun eventsOn(services: List<Service>, date: LocalDate): List<Event> =
        services.mapNotNull { service ->
            val originDate = date.minusDays(service.dayOffset)
            if (originDate.dayOfWeek.value % 7 !in service.serviceDays) return@mapNotNull null
            Event(service, date.atTime(service.clock).atZone(zone).toInstant())
        }.sortedBy(Event::at)

    fun upcoming(services: List<Service>, now: Instant): List<Event> {
        val today = now.atZone(zone).toLocalDate()
        return (-1L..8L).flatMap { offset -> eventsOn(services, today.plusDays(offset)) }
            .filter { it.at >= now.minusSeconds(45 * 60) }
    }
}
