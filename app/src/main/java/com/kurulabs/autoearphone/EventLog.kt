package com.kurulabs.autoearphone

import android.content.Context
import android.util.Log
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** On-device evidence: an event log plus the last [KEEP] snapshots, in the app's private files. */
object EventLog {
    private const val MAX_BYTES = 1_000_000L
    private const val KEEP = 200 // over 3 hours of periodic ones

    private fun stamp(pattern: String = "yyyy-MM-dd HH:mm:ss.SSS") =
        SimpleDateFormat(pattern, Locale.US).format(Date())

    private fun events(context: Context) = File(context.filesDir, "events.log")

    @Synchronized
    fun add(context: Context, message: String) {
        Log.i("AutoEarphone", message)
        val file = events(context)
        if (file.length() > MAX_BYTES) file.renameTo(File(context.filesDir, "events.old.log"))
        file.appendText("${stamp()} $message\n")
    }

    fun tail(context: Context, lines: Int = 200): String =
        events(context).takeIf { it.exists() }?.readLines()?.takeLast(lines)?.joinToString("\n").orEmpty()

    fun snapshots(context: Context): List<File> =
        File(context.filesDir, "snapshots").listFiles()?.sortedBy { it.name }.orEmpty()

    fun newSnapshot(context: Context, reason: String): File {
        val dir = File(context.filesDir, "snapshots").apply { mkdirs() }
        snapshots(context).dropLast(KEEP - 1).forEach { it.delete() }
        return File(dir, "${stamp("yyyyMMdd-HHmmss-SSS")}-$reason.txt")
    }

    fun export(context: Context, out: OutputStream) {
        val files = listOf(File(context.filesDir, "events.old.log"), events(context)) + snapshots(context)
        for (file in files.filter { it.exists() }) {
            out.write("\n########## ${file.name} ##########\n".toByteArray())
            file.inputStream().use { it.copyTo(out) }
        }
    }
}
