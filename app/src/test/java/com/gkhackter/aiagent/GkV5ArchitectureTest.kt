package com.gkhackter.aiagent

import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gkhackter.aiagent.agent.BatchActionDriver
import com.gkhackter.aiagent.agent.BatchActionExecutor
import com.gkhackter.aiagent.agent.IndexedUiNode
import com.gkhackter.aiagent.agent.LongHorizonStateMachine
import com.gkhackter.aiagent.agent.MicroAgentScriptEngine
import com.gkhackter.aiagent.agent.MicroScriptHardwareBridge
import com.gkhackter.aiagent.agent.MicroScriptStep
import com.gkhackter.aiagent.agent.SelfHealPatch
import com.gkhackter.aiagent.agent.SetOfMarkEngine
import com.gkhackter.aiagent.agent.SmartLoadingGuard
import com.gkhackter.aiagent.api.ModelGear
import com.gkhackter.aiagent.api.ThreeGearModelRouter
import com.gkhackter.aiagent.api.VerifyCompleteResult
import com.gkhackter.aiagent.data.AgentDatabase
import com.gkhackter.aiagent.data.AutomationScriptEntity
import com.gkhackter.aiagent.data.CheckpointStatus
import com.gkhackter.aiagent.data.ScriptTriggerType
import com.gkhackter.aiagent.security.SecurePreferences
import com.gkhackter.aiagent.service.MediaProjectionScreenStreamer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GkV5ArchitectureTest {

    @Test
    fun step1_threeGearModelRouter_enforcesZero25AndRotatesGear1() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = SecurePreferences(ctx)
        // Attempt to inject legacy 2.5 model — must be purged permanently!
        prefs.gear3LiveModelsCsv = "gemini-2.5-flash-native-audio-preview-12-2025,gemini-4-live,gemini-3.8-live"
        assertFalse(prefs.gear3LiveModelsCsv.contains("2.5"))
        assertEquals(listOf("gemini-4-live", "gemini-3.8-live"), prefs.getGear3LiveVoiceModels())

        val router = ThreeGearModelRouter(prefs)
        // Gear 1 Fast Clicker rotates gemma-4-26b-a4b-it <-> gemma-4-31b-it
        val first = router.selectGear1FastClicker()
        val second = router.selectGear1FastClicker()
        assertEquals("gemma-4-26b-a4b-it", first)
        assertEquals("gemma-4-31b-it", second)

        // Gear 2 Deep Coder failover
        assertEquals("gemini-3.5-flash-lite", router.selectGear2DeepCoder())
        router.markModelRateLimitedOrFailed("gemini-3.5-flash-lite")
        assertEquals("gemini-3.1-flash-lite", router.selectGear2DeepCoder())

        // Gear 3 Live Voice
        assertEquals("gemini-4-live", router.selectGear3LiveVoice())
        router.markModelRateLimitedOrFailed("gemini-4-live")
        assertEquals("gemini-3.8-live", router.selectGear3LiveVoice())

        // Task classification
        assertEquals(ModelGear.GEAR_2_DEEP_CODER, router.classifyTaskGear("Write Python Kaggle notebook report"))
        assertEquals(ModelGear.GEAR_1_FAST_CLICKER, router.classifyTaskGear("Open YouTube and tap Like"))

        // /v1beta/models parser strips 2.5 models automatically
        val sampleJson = """
            {"models":[
              {"name":"models/gemini-2.5-flash-native-audio-preview-12-2025"},
              {"name":"models/gemma-4-26b-a4b-it"},
              {"name":"models/gemini-4-live"}
            ]}
        """.trimIndent()
        val parsed = ThreeGearModelRouter.parseModelIdsFromV1BetaResponse(sampleJson)
        assertFalse(parsed.any { it.contains("2.5") })
        assertTrue(parsed.contains("gemma-4-26b-a4b-it"))
        assertTrue(parsed.contains("gemini-4-live"))
    }

    @Test
    fun step2_microAgentScriptEngine_runsZeroApiAndSelfHealsIntoRoomDb() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AgentDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dao = db.agentDao()

        val initialSteps = MicroAgentScriptEngine.serializeSteps(
            listOf(
                MicroScriptStep(action = "tap_text", targetText = "Old Button Label"),
                MicroScriptStep(action = "tap_text", targetText = "Confirm")
            )
        )
        val id = dao.insertAutomationScript(
            AutomationScriptEntity(
                name = "Daily Upload Helper",
                triggerType = ScriptTriggerType.MANUAL_RUN.name,
                stepsJson = initialSteps
            )
        )
        val saved = dao.getAutomationScriptById(id)!!

        val engine = MicroAgentScriptEngine(
            dao = dao,
            stepDelayMs = 0L,
            retryTimeoutMs = 10L,
            retryPollMs = 5L
        )

        val result = engine.runScript(
            script = saved,
            bridge = object : MicroScriptHardwareBridge {
                override suspend fun executeLocalStep(step: MicroScriptStep): Boolean {
                    // Old label fails (simulating UI update); healed label & Confirm succeed!
                    return step.targetText == "New Publish Button" || step.targetText == "Confirm"
                }

                override suspend fun attemptSelfHealWithGear1AndSoM(
                    scriptName: String,
                    failedStep: MicroScriptStep
                ): SelfHealPatch {
                    return SelfHealPatch(
                        newTargetText = "New Publish Button",
                        newContentDesc = "Publish",
                        tapX = 540,
                        tapY = 1800
                    )
                }

                override fun isGuardrailBlocked(): String? = null
            }
        )

        assertTrue(result.success)
        assertEquals(2, result.stepsExecuted)
        assertEquals(1, result.selfHealedSteps)
        assertEquals(1, result.apiCallsUsed)

        // Verify Room DB was auto-patched so next run is 0-API!
        val patchedInDb = dao.getAutomationScriptById(id)!!
        assertEquals(1, patchedInDb.selfHealCount)
        assertTrue(patchedInDb.stepsJson.contains("New Publish Button"))
        db.close()
    }

    @Test
    fun step3_compactUiMap_batchedActions_andSetOfMarkOverlay() = runBlocking {
        val nodes = listOf(
            IndexedUiNode(1, "Search", "", "Button", true, false, 540, 120, 400, 80, 680, 160),
            IndexedUiNode(2, "", "", "ImageButton", true, false, 100, 120, 50, 80, 150, 160),
            IndexedUiNode(3, "Submit", "", "Button", true, false, 540, 900, 400, 850, 680, 950)
        )
        val compact = SetOfMarkEngine.buildCompactUiMap("com.example.app", nodes)
        assertTrue(compact.length <= SetOfMarkEngine.MAX_COMPACT_MAP_CHARS)
        assertTrue(compact.contains("[1] btn:\"Search\""))

        // Draw red/yellow SoM boxes on a real Bitmap
        val bmp = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        val annotated = SetOfMarkEngine.drawSetOfMarkOverlay(bmp, nodes)
        assertEquals(720, annotated.width)
        assertEquals(1280, annotated.height)
        bmp.recycle()
        annotated.recycle()

        // Batched execution (3 actions in 1 call)
        val rawBatch = """
            [
              {"action":"tap_id","id":1},
              {"action":"type_text","id":2,"text":"GK v5.0"},
              {"action":"tap_id","id":3}
            ]
        """.trimIndent()
        val parsed = BatchActionExecutor.parseBatchActions(rawBatch)
        assertEquals(3, parsed.size)

        val log = mutableListOf<String>()
        val report = BatchActionExecutor.executeBatch(
            actions = parsed,
            driver = object : BatchActionDriver {
                override suspend fun tapNodeByIndex(index: Int): Boolean { log.add("tap:$index"); return true }
                override suspend fun tapCoordinates(x: Int, y: Int): Boolean = true
                override suspend fun universalTypeText(index: Int, text: String): Boolean { log.add("paste:$index:$text"); return true }
                override suspend fun swipeDirection(direction: String): Boolean = true
                override suspend fun openAppByName(appName: String): Boolean = true
                override suspend fun pressBack(): Boolean = true
                override fun isGuardrailBlocked(): String? = null
            },
            interStepDelayMs = 0L
        )
        assertEquals(3, report.executedCount)
        assertFalse(report.needsSetOfMark)
        assertEquals(listOf("tap:1", "paste:2:GK v5.0", "tap:3"), log)
    }

    @Test
    fun step4_longHorizonStateMachine_loadingGuard_verifyComplete_and1FpsThrottle() = runBlocking {
        // Smart Loading Guard detects ProgressBar / Hindi loading text
        val loadingNodes = listOf(
            IndexedUiNode(1, "लोड हो रहा है...", "", "ProgressBar", false, false, 360, 640, 300, 600, 420, 680)
        )
        assertTrue(SmartLoadingGuard.isScreenLoading(loadingNodes))
        assertEquals(2_500L, SmartLoadingGuard.recommendedWaitMs())

        // 10-Hour State Machine + Mandatory VERIFY_COMPLETE gate
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AgentDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val sm = LongHorizonStateMachine(db.agentDao())
        val cp1 = sm.startOrResume(taskId = 42L, goal = "Collect YouTube Analytics and save report")
        val cp2 = sm.recordStepProgress(cp1, "Opened YT Studio", "Verify report saved", "views", "12400")
        assertEquals(1, cp2.iterationCount)

        // Refuses DONE when VERIFY_COMPLETE returns false
        val rejected = sm.applyVerificationGate(
            cp2,
            VerifyCompleteResult(verified = false, reason = "रिपोर्ट अभी सेव नहीं हुई", missingRequirement = "Save report file")
        )
        assertEquals(CheckpointStatus.ACTIVE.name, rejected.status)
        assertEquals("Save report file", rejected.nextStep)

        // Transitions to COMPLETED only when VERIFY_COMPLETE returns true
        val approved = sm.applyVerificationGate(
            rejected,
            VerifyCompleteResult(verified = true, reason = "रियल स्क्रीन और सेव्ड आउटपुट सत्यापित")
        )
        assertEquals(CheckpointStatus.COMPLETED.name, approved.status)

        // MediaProjection 1 FPS throttle
        assertTrue(MediaProjectionScreenStreamer.shouldEmitFrame(0L, 5000L))
        assertFalse(MediaProjectionScreenStreamer.shouldEmitFrame(5000L, 5400L))
        assertTrue(MediaProjectionScreenStreamer.shouldEmitFrame(5000L, 6000L))
        db.close()
    }
}
