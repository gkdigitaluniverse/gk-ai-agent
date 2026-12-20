package com.gkhackter.aiagent.controller

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Custom-name Human-in-the-Loop Hindi audio alert when Captcha, OTP, Password,
 * or sensitive verification pauses the agent.
 */
class HumanAlertSpeaker(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false

    init {
        try {
            tts = TextToSpeech(context.applicationContext, this)
        } catch (_: Throwable) {
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val hi = Locale("hi", "IN")
            val res = tts?.setLanguage(hi)
            ready = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    fun speakVerificationPause(userName: String) {
        val msg = "$userName, यहाँ वेरिफ़िकेशन अटक गया है। आप इतना काम कर दीजिए, फिर मैं अपना काम ऑटोमैटिक चालू कर दूँगा।"
        speak(msg)
    }

    fun speak(message: String) {
        if (!ready) return
        try {
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "gk_alert_${System.currentTimeMillis()}")
        } catch (_: Throwable) {
        }
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Throwable) {
        }
        tts = null
        ready = false
    }
}
