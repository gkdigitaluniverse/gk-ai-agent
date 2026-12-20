package com.gkhackter.aiagent.agent

/**
 * Accumulates partial sub-word/word WebSocket transcription chunks from Gemini Live API
 * into ONE clean live utterance per speaker turn, preventing fragmented 1-word chat bubbles
 * and ensuring Room DB + memory store only complete, readable sentences.
 */
class TranscriptStreamBuffer {

    private val lock = Any()
    private val userBuf = StringBuilder()
    private val assistantBuf = StringBuilder()
    private var userLiveItemId: Long = 0L
    private var assistantLiveItemId: Long = 0L

    fun appendUserChunk(rawChunk: String): Pair<Long, String> = synchronized(lock) {
        if (rawChunk.isBlank()) return@synchronized (userLiveItemId to userBuf.toString().trim())
        if (userLiveItemId == 0L) userLiveItemId = System.nanoTime()
        smartAppend(userBuf, rawChunk)
        userLiveItemId to userBuf.toString().trim()
    }

    fun appendAssistantChunk(rawChunk: String): Pair<Long, String> = synchronized(lock) {
        if (rawChunk.isBlank()) return@synchronized (assistantLiveItemId to assistantBuf.toString().trim())
        if (assistantLiveItemId == 0L) assistantLiveItemId = System.nanoTime()
        smartAppend(assistantBuf, rawChunk)
        assistantLiveItemId to assistantBuf.toString().trim()
    }

    fun flushUserTurn(): String? = synchronized(lock) {
        val text = userBuf.toString().trim()
        userBuf.setLength(0)
        userLiveItemId = 0L
        text.ifBlank { null }
    }

    fun flushAssistantTurn(): String? = synchronized(lock) {
        val text = assistantBuf.toString().trim()
        assistantBuf.setLength(0)
        assistantLiveItemId = 0L
        text.ifBlank { null }
    }

    fun flushAll(): Pair<String?, String?> = synchronized(lock) {
        flushUserTurn() to flushAssistantTurn()
    }

    fun hasPendingUser(): Boolean = synchronized(lock) { userBuf.isNotEmpty() }
    fun hasPendingAssistant(): Boolean = synchronized(lock) { assistantBuf.isNotEmpty() }

    companion object {
        /**
         * Smartly joins streaming transcription chunks without inserting bogus spaces inside
         * split Devanagari or Latin sub-words, while preserving real word boundaries.
         */
        fun smartAppend(target: StringBuilder, rawChunk: String) {
            if (rawChunk.isEmpty()) return
            if (target.isEmpty()) {
                target.append(rawChunk.trimStart())
                return
            }

            val lastChar = target[target.length - 1]
            val firstChar = rawChunk[0]

            val endsWithWhitespace = lastChar.isWhitespace()
            val startsWithWhitespace = firstChar.isWhitespace()
            val isPunctuationStart = firstChar in charArrayOf('.', ',', '!', '?', '।', ':', ';', ')', ']', '}')
            val isDevanagariMatraOrJoiner = firstChar in 'ँ'..'ः' ||
                firstChar in 'ऺ'..'ॏ' ||
                firstChar in '॑'..'ॗ' ||
                firstChar in 'ॢ'..'ॣ'
            val endsWithVirama = lastChar == '्'

            // If Gemini explicitly sent leading/trailing whitespace or punctuation/matra rules apply, respect them.
            val combined = when {
                endsWithWhitespace || startsWithWhitespace || isPunctuationStart || isDevanagariMatraOrJoiner || endsWithVirama ->
                    rawChunk
                else -> rawChunk
            }
            target.append(combined)

            // Collapse accidental multiple spaces into one clean space
            val normalized = target.toString().replace(Regex("[ \t]{2,}"), " ")
            target.setLength(0)
            target.append(normalized)
        }
    }
}
