package com.gkhackter.aiagent.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Built-in Zero-Data-Loss Notes Vault stored privately inside GK Jarvis app filesDir.
 * ALWAYS saves research, GitHub trending lists, drafts, and reports here FIRST so
 * the user's personal Google Keep notes and API keys are NEVER accidentally overwritten.
 */
class InternalNotesVault(context: Context) {

    private val notesDir: File = File(context.filesDir, "jarvis_notes").apply {
        if (!exists()) mkdirs()
    }
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    @Synchronized
    fun saveOrAppendNote(title: String, content: String, append: Boolean = true): Pair<Boolean, String> {
        return try {
            val safeTitle = sanitizeFileName(title.ifBlank { "Jarvis_Research" })
            val file = File(notesDir, "$safeTitle.md")
            val stamp = dateFmt.format(Date())
            val block = if (file.exists() && append) {
                "\n\n---\n### $stamp\n${content.trim()}\n"
            } else {
                "# ${title.ifBlank { safeTitle }}\n_Updated: ${stamp}_\n\n${content.trim()}\n"
            }
            if (file.exists() && append) {
                file.appendText(block, Charsets.UTF_8)
            } else if (!file.exists()) {
                file.writeText(block, Charsets.UTF_8)
            } else {
                // Never silently overwrite an existing note — append instead!
                file.appendText("\n\n---\n### $stamp\n${content.trim()}\n", Charsets.UTF_8)
            }
            true to "Jarvis सेफ़ नोट्स में सुरक्षित सेव हुआ: ${file.name} (${file.length()} bytes)"
        } catch (t: Throwable) {
            false to "सेफ़ नोट सेव करने में त्रुटि: ${t.message}"
        }
    }

    @Synchronized
    fun listNotesSummary(): String {
        val files = notesDir.listFiles()?.filter { it.isFile && it.extension == "md" }?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        if (files.isEmpty()) return "अभी Jarvis सेफ़ नोट्स में कोई नोट नहीं है।"
        return buildString {
            append("कुल ${files.size} सुरक्षित नोट्स:\n")
            files.take(20).forEach { f ->
                append("- ${f.nameWithoutExtension} (${f.length()} bytes)\n")
            }
        }.trim()
    }

    @Synchronized
    fun readNote(title: String): Pair<Boolean, String> {
        val safeTitle = sanitizeFileName(title)
        val file = File(notesDir, "$safeTitle.md")
        if (!file.exists()) {
            return false to "'$title' नाम का सेफ़ नोट नहीं मिला।"
        }
        return true to file.readText(Charsets.UTF_8).take(4_000)
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_')
            .take(48)
            .ifBlank { "Jarvis_Note" }
    }
}
