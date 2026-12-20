package com.gkhackter.aiagent.controller

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Custom-name Human-in-the-Loop Hindi audio alert at FULL loudspeaker volume (USAGE_MEDIA)
 * when Captcha, OTP, Password, or sensitive verification pauses the agent.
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
            try {
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                val hi = Locale("hi", "IN")
                val res = tts?.setLanguage(hi)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.getDefault())
                }
                ready = true
            } catch (_: Throwable) {
            }
        }
    }

    fun speakVerificationPause(userName: String) {
        val msg = "$userName, यहाँ वेरिफ़िकेशन अटक गया है। आप इतना काम कर दीजिए, फिर मैं अपना काम ऑटोमैटिक चालू कर दूँगा।"
        speak(msg)
    }

    fun speak(message: String) {
        if (!ready) return
        try {
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, params, "gk_alert_${System.currentTimeMillis()}")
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
