package com.v8core.app.engine

import java.io.File

object ProcessMemory {
    /** Reads live process Resident Set Size (VmRSS) in MB from /proc/self/status. */
    fun readRssMb(): Int {
        return try {
            val line = File("/proc/self/status").useLines { lines ->
                lines.firstOrNull { it.startsWith("VmRSS:") }
            } ?: return 0
            val kb = line.substringAfter("VmRSS:").trim().substringBefore(' ').toLongOrNull() ?: 0L
            (kb / 1024L).toInt()
        } catch (_: Throwable) {
            0
        }
    }
}
