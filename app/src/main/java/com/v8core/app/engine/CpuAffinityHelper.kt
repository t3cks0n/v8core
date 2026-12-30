package com.v8core.app.engine

import java.io.File

/**
 * Wraps native worker commands with `/system/bin/taskset 0f` to pin threads onto
 * Cortex-A53 big cores (CPU 0..3 @ 2.2 GHz on Helio G36) when available.
 */
object CpuAffinityHelper {
    const val TASKSET_BIN = "/system/bin/taskset"
    const val BIG_CORES_MASK = "0f"

    @Volatile
    private var cachedAvailable: Boolean? = null

    fun isTasksetAvailable(): Boolean {
        cachedAvailable?.let { return it }
        val ok = runCatching { File(TASKSET_BIN).let { it.exists() && it.canExecute() } }.getOrDefault(false)
        cachedAvailable = ok
        return ok
    }

    fun wrap(argv: List<String>, pinBigCores: Boolean): List<String> =
        if (pinBigCores && isTasksetAvailable()) {
            listOf(TASKSET_BIN, BIG_CORES_MASK) + argv
        } else {
            argv
        }
}
