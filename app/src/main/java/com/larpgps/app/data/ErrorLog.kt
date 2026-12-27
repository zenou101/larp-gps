package com.larpgps.app.data

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A short, local-only list of recent problems for the diagnostics page. Never uploaded. */
object ErrorLog {
    private const val MAX = 40
    private var file: File? = null
    private val lines = ArrayDeque<String>()

    /** Removes anything that could reveal where the user was: coordinates and web addresses. */
    fun redact(text: String): String = text
        .replace(Regex("""https?://\S+"""), "[address]")
        .replace(Regex("""[-+]?\d{1,3}\.\d{3,}"""), "[number]")

    @Synchronized
    fun init(context: Context) {
        file = File(context.filesDir, "errors.txt")
        lines.clear()
        runCatching { file?.takeIf { it.exists() }?.readLines()?.takeLast(MAX)?.let(lines::addAll) }
    }

    @Synchronized
    fun add(source: String, error: Throwable?, note: String = "") {
        Log.w("LarpGPS", "$source $note", error)
        val where = error?.stackTrace?.firstOrNull { it.className.startsWith("com.larpgps") }
            ?.let { " at ${it.fileName}:${it.lineNumber}" }.orEmpty()
        val what = listOfNotNull(note.ifBlank { null }, error?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty()}$where" }).joinToString(" | ")
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val line = "$stamp  $source: ${redact(what).replace('\n', ' ').take(300)}"
        // A failure repeating every tick should not push everything else out.
        if (lines.lastOrNull()?.substringAfter("  ") == line.substringAfter("  ")) return
        lines.addLast(line)
        while (lines.size > MAX) lines.removeFirst()
        runCatching { file?.writeText(lines.joinToString("\n")) }
    }

    @Synchronized fun recent(): List<String> = lines.toList().reversed()

    @Synchronized fun clear() { lines.clear(); runCatching { file?.delete() } }
}
