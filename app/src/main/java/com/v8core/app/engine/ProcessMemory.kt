package com.v8core.app.engine

import java.io.File

object ProcessMemory {
    /** Reads live Resident Set Size (VmRSS) in MB from /proc/<pid|self>/status. */
    fun readRssMb(pid: Int? = null): Int = readProcKb(pid, "VmRSS:")

    /** Reads live Virtual Memory Size (VmSize) in MB from /proc/<pid|self>/status. */
    fun readVmSizeMb(pid: Int? = null): Int = readProcKb(pid, "VmSize:")

    private fun readProcKb(pid: Int?, key: String): Int {
        val target = if (pid != null && pid > 0) pid.toString() else "self"
        return try {
            val line = File("/proc/$target/status").useLines { lines ->
                lines.firstOrNull { it.startsWith(key) }
            } ?: return 0
            val kb = line.substringAfter(key).trim().substringBefore(' ').toLongOrNull() ?: 0L
            (kb / 1024L).toInt()
        } catch (_: Throwable) {
            0
        }
    }
}
