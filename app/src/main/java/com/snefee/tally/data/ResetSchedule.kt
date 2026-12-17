package com.snefee.tally.data

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

// Works out when the daily counter reset happens. The reset time is a wall clock time
// (e.g. 00:00) in either the time zone of the phone or a fixed UTC offset.
object ResetSchedule {

    private fun zoneOf(settings: Settings): ZoneId {
        val offset = settings.resetUtcOffsetMinutes ?: return ZoneId.systemDefault()
        return ZoneOffset.ofTotalSeconds(offset * 60)
    }

    // The most recent reset moment that is not in the future.
    fun lastBoundary(nowMillis: Long, settings: Settings): Long {
        val zone = zoneOf(settings)
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)

        var boundary = now.toLocalDate().atTime(settings.resetHour, settings.resetMinute).atZone(zone)
        if (boundary.isAfter(now)) {
            boundary = now.toLocalDate().minusDays(1).atTime(settings.resetHour, settings.resetMinute).atZone(zone)
        }
        return boundary.toInstant().toEpochMilli()
    }

    // The next reset moment, strictly after now.
    fun nextBoundary(nowMillis: Long, settings: Settings): Long {
        val zone = zoneOf(settings)
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)

        var boundary = now.toLocalDate().atTime(settings.resetHour, settings.resetMinute).atZone(zone)
        if (!boundary.isAfter(now)) {
            boundary = now.toLocalDate().plusDays(1).atTime(settings.resetHour, settings.resetMinute).atZone(zone)
        }
        return boundary.toInstant().toEpochMilli()
    }
}
