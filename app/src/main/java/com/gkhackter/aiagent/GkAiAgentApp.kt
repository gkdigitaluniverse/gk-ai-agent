package com.gkhackter.aiagent

import android.app.Application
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

    override fun onCreate() {
        super.onCreate()
        instance = this
        database = AgentDatabase.getInstance(this)
        securePrefs = SecurePreferences(this)
        memoryLogger = MemoryLogger(this, database.agentDao())
    }

    companion object {
        @Volatile
        lateinit var instance: GkAiAgentApp
            private set
    }
}
