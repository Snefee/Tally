package com.snefee.tally.util

import java.util.Locale

object Format {
    private val DECIMAL_UNITS = arrayOf("kB", "MB", "GB", "TB")
    private val BINARY_UNITS = arrayOf("KiB", "MiB", "GiB", "TiB")

    // binary = false: 1 GB = 1000^3 bytes (default), true: 1 GiB = 1024^3 bytes.
    fun bytes(value: Long, binary: Boolean = false): String {
        val base = if (binary) 1024.0 else 1000.0
        if (value < base) return "$value B"

        val units = if (binary) BINARY_UNITS else DECIMAL_UNITS
        var scaled = value / base
        var index = 0
        while (scaled >= base && index < units.lastIndex) {
            scaled /= base
            index++
        }
        return String.format(Locale.getDefault(), "%.2f %s", scaled, units[index])
    }
}
