package com.v8core.app.debug

import com.v8core.app.engine.RuntimeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugControlServerTest {
    @Test
    fun parsesTabIndexesAndQueryStrings() {
        assertEquals(0, DebugControlServer.parseTabIndex("chat"))
        assertEquals(1, DebugControlServer.parseTabIndex("diffusion"))
        assertEquals(2, DebugControlServer.parseTabIndex("bench"))
        assertEquals(3, DebugControlServer.parseTabIndex("models"))
        assertNull(DebugControlServer.parseTabIndex("invalid"))

        val q = DebugControlServer.parseQueryString("model=Qwen3%201.7B&preset=quick&repeats=1")
        assertEquals("Qwen3 1.7B", q["model"])
        assertEquals("quick", q["preset"])
        assertEquals("1", q["repeats"])
    }

    @Test
    fun serializesHealthAndStateJson() {
        val health = DebugControlServer.buildHealthJson(19446, 1234)
        assertTrue(health.getBoolean("ok"))
        assertEquals(19446, health.getInt("port"))
        assertEquals(1234, health.getInt("pid"))

        val state = DebugControlServer.buildStateJson(
            tab = 2,
            engineMode = "IDLE",
            activeModel = null,
            workerPid = null,
            workerRssMb = 0,
            workerVszMb = 0,
            appRssMb = 142,
            modelCount = 6,
            benchRunning = false,
            config = RuntimeConfig(threads = 4, dynamicOption = 8, pinBigCores = true, debugServerEnabled = true),
            lastError = null
        )
        assertEquals(2, state.getInt("tab"))
        assertEquals("IDLE", state.getString("engineMode"))
        assertEquals(142, state.getInt("appRssMb"))
        assertEquals(6, state.getInt("modelCount"))
        assertEquals(8, state.getJSONObject("config").getInt("dynamicOption"))
        assertTrue(state.getJSONObject("config").getBoolean("debugServerEnabled"))
    }
}
