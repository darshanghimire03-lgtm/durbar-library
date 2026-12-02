package com.doroi.plus2.core.util

object FileSizeUtils {
    fun format(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        var size = bytes.toDouble()
        var unitIndex = 0
        while (size >= 1024 && unitIndex < units.size - 1) {
            size /= 1024
            unitIndex++
        }
        return if (unitIndex == 0) "${size.toInt()} ${units[unitIndex]}"
        else "%.1f %s".format(size, units[unitIndex])
    }
}