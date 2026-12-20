package com.gkhackter.aiagent

import androidx.test.core.app.ApplicationProvider
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.agent.LiveConnectionState
import com.gkhackter.aiagent.agent.MissionStepUi
import com.gkhackter.aiagent.api.ApiKeyHealth
import com.gkhackter.aiagent.api.ApiKeyPoolManager
import com.gkhackter.aiagent.security.ApiKeyEntry
import com.gkhackter.aiagent.security.SecurePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JarvisV3FeaturesTest {

    @Test
    fun multiAccountApiKeyPoolRotatesAutomaticallyOn429And401() {
        val prefs = SecurePreferences(ApplicationProvider.getApplicationContext())
        prefs.saveApiKeyPool(
            listOf(
                ApiKeyEntry(id = "k1", label = "Account 1", apiKey = "test_key_1111"),
                ApiKeyEntry(id = "k2", label = "Account 2", apiKey = "test_key_2222"),
                ApiKeyEntry(id = "k3", label = "Account 3", apiKey = "test_key_3333")
            )
        )
        val pool = ApiKeyPoolManager(prefs)

        val first = pool.selectActiveKey()
        assertNotNull(first)
        assertEquals("k1", first!!.id)

        // Simulate 429 quota hit on Account 1 -> must auto-rotate to Account 2
        pool.markKeyFailed("k1", 429, "Quota exceeded")
        val second = pool.selectActiveKey()
        assertNotNull(second)
        assertEquals("k2", second!!.id)

        // Simulate 401 auth error on Account 2 -> must auto-rotate to Account 3
        pool.markKeyFailed("k2", 401, "Invalid key")
        val third = pool.selectActiveKey()
        assertNotNull(third)
        assertEquals("k3", third!!.id)

        val snap = pool.getStatusSnapshot()
        assertEquals(ApiKeyHealth.COOLDOWN, snap.first { it.id == "k1" }.health)
        assertEquals(ApiKeyHealth.AUTH_ERROR, snap.first { it.id == "k2" }.health)
        assertEquals(ApiKeyHealth.ACTIVE, snap.first { it.id == "k3" }.health)
        assertTrue(pool.hasAnyUsableKey())
    }

    @Test
    fun jarvisRuntimeStateSyncsVisualModesCaptionsAndMissionSteps() {
        AgentRuntimeState.clearFeed()
        AgentRuntimeState.setMicMuted(false)
        AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "Jarvis लाइव")
        assertEquals(JarvisVisualState.CONNECTED_LISTENING, AgentRuntimeState.visualState.value)

        AgentRuntimeState.setState(LiveConnectionState.AI_SPEAKING, "बोल रहा हूँ")
        assertEquals(JarvisVisualState.SPEAKING, AgentRuntimeState.visualState.value)

        AgentRuntimeState.setSilentLibraryMode(true)
        assertTrue(AgentRuntimeState.isSilentLibraryMode.value)
        AgentRuntimeState.updateLiveCaption("Step 2: रिसर्च नोट्स तैयार हो रहे हैं")
        assertTrue(AgentRuntimeState.liveCaption.value.contains("Step 2"))

        AgentRuntimeState.setMissionSteps(
            listOf(
                MissionStepUi(1, "स्रोत खोजें", "DONE"),
                MissionStepUi(2, "नोट्स लिखें", "IN_PROGRESS")
            )
        )
        assertEquals(2, AgentRuntimeState.missionSteps.value.size)

        AgentRuntimeState.setSilentLibraryMode(false)
        assertFalse(AgentRuntimeState.isSilentLibraryMode.value)
    }

    @Test
    fun securePreferencesPersistsVoiceAndAntiTheftSettings() {
        val prefs = SecurePreferences(ApplicationProvider.getApplicationContext())
        prefs.selectedVoiceName = "Fenrir"
        prefs.antiTheftEnabled = true
        prefs.antiTheftSensitivity = "HIGH"
        prefs.silentLibraryMode = true

        assertEquals("Fenrir", prefs.selectedVoiceName)
        assertTrue(prefs.antiTheftEnabled)
        assertEquals("HIGH", prefs.antiTheftSensitivity)
        assertTrue(prefs.silentLibraryMode)
    }
}
