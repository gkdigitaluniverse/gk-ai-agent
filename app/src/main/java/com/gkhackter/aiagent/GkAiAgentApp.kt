package com.gkhackter.aiagent

import android.app.Application
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.LongHorizonStateMachine
import com.gkhackter.aiagent.agent.MicroAgentScriptEngine
import com.gkhackter.aiagent.api.ApiKeyPoolManager
import com.gkhackter.aiagent.api.GeminiPlannerClient
import com.gkhackter.aiagent.api.ThreeGearModelRouter
import com.gkhackter.aiagent.data.AgentDatabase
import com.gkhackter.aiagent.data.MemoryLogger
import com.gkhackter.aiagent.security.SecurePreferences

class GkAiAgentApp : Application() {
    lateinit var database: AgentDatabase
        private set
    lateinit var securePrefs: SecurePreferences
        private set
    lateinit var memoryLogger: MemoryLogger
        private set
    lateinit var apiKeyPoolManager: ApiKeyPoolManager
        private set
    lateinit var threeGearRouter: ThreeGearModelRouter
        private set
    lateinit var plannerClient: GeminiPlannerClient
        private set
    lateinit var microScriptEngine: MicroAgentScriptEngine
        private set
    lateinit var longHorizonStateMachine: LongHorizonStateMachine
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        database = AgentDatabase.getInstance(this)
        securePrefs = SecurePreferences(this)
        memoryLogger = MemoryLogger(this, database.agentDao())
        apiKeyPoolManager = ApiKeyPoolManager(securePrefs)
        threeGearRouter = ThreeGearModelRouter(securePrefs)
        plannerClient = GeminiPlannerClient(threeGearRouter, apiKeyPoolManager)
        microScriptEngine = MicroAgentScriptEngine(database.agentDao())
        longHorizonStateMachine = LongHorizonStateMachine(database.agentDao())

        AgentRuntimeState.setSilentLibraryMode(securePrefs.silentLibraryMode)
        AgentRuntimeState.setAntiTheftEnabled(securePrefs.antiTheftEnabled)
        AgentRuntimeState.setSelectedVoiceName(securePrefs.selectedVoiceName)
        securePrefs.getApiKeyPool().firstOrNull { it.enabled }?.let {
            AgentRuntimeState.setActiveKeyLabel(it.label)
        }
    }

    companion object {
        @Volatile
        lateinit var instance: GkAiAgentApp
            private set
    }
}
