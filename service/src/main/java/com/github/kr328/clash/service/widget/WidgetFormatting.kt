package com.github.kr328.clash.service.widget

import java.util.Locale

/** Clash packs upload/download counters into two 32-bit values, each with a 2-bit scale. */
object WidgetFormatting {
    fun unpack(value: Long): Long {
        val raw = value and 0xffffffffL
        val scale = (raw ushr 30).toInt()
        val count = raw and 0x3fffffffL
        // bridge_helper.c: down_scale_traffic stores hundredths of KiB, MiB or GiB.
        return if (scale == 0) count else (count shl (scale * 10)) / 100L
    }
    fun upload(traffic: Long): Long = unpack(traffic ushr 32)
    fun download(traffic: Long): Long = unpack(traffic)
    fun bytes(value: Long): String {
        var scaled = value.coerceAtLeast(0).toDouble()
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var unit = 0
        while (scaled >= 1024 && unit < units.lastIndex) { scaled /= 1024; unit++ }
        return if (unit == 0) "${scaled.toLong()} B"
        else String.format(Locale.getDefault(), "%.1f %s", scaled, units[unit])
    }
    fun rate(value: Long): String = "${bytes(value)}/s"
}
