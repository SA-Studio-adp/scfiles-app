package com.scfiles.app.data

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Small on-device log. Survives restarts and crashes, and is what "Report a problem" attaches. */
object AppLog {
    private const val MAX = 300
    private var file: File? = null
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    fun init(ctx: Context) {
        val f = File(ctx.filesDir, "applog.txt")
        file = f
        synchronized(lines) { runCatching { if (f.exists()) f.readLines().takeLast(MAX).forEach { lines.addLast(it) } } }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { add("CRASH", "${e.javaClass.name}: ${e.message} @ ${Log.getStackTraceString(e).take(1200)}") }
            previous?.uncaughtException(t, e)
        }
    }

    fun add(tag: String, msg: String) {
        synchronized(lines) {
            lines.addLast("${fmt.format(Date())} [$tag] ${msg.replace('\n', ' ')}")
            while (lines.size > MAX) lines.removeFirst()
            runCatching { file?.writeText(lines.joinToString("\n")) }
        }
    }

    fun e(tag: String, msg: String, t: Throwable? = null) =
        add(tag, msg + (t?.let { " :: ${it.javaClass.simpleName}: ${it.message}" } ?: ""))

    fun text(maxLines: Int = 60): String = synchronized(lines) { lines.toList().takeLast(maxLines).joinToString("\n") }
}
