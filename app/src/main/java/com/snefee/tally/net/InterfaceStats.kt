package com.snefee.tally.net

import java.io.File

// Reads the kernel's byte counters of a network interface, e.g. wlan0. They count
// what really goes over the air, so they are the reference to check our own count against.
object InterfaceStats {
    data class Counters(val rxBytes: Long, val txBytes: Long)

    private val SAFE_NAME = Regex("[A-Za-z0-9_.-]+")

    // Returns null when the interface is gone or the counters are not readable.
    fun read(iface: String): Counters? {
        if (!SAFE_NAME.matches(iface)) return null

        return try {
            val dir = "/sys/class/net/$iface/statistics"
            Counters(
                rxBytes = File("$dir/rx_bytes").readText().trim().toLong(),
                txBytes = File("$dir/tx_bytes").readText().trim().toLong(),
            )
        } catch (e: Exception) {
            null
        }
    }
}
