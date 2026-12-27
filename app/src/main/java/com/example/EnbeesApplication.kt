package com.example

import android.app.Application
import com.example.player.youtube.InnerTubeXResolver
import com.example.player.youtube.StreamResolver
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EnbeesApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        Thread { runCatching { reportLastExit() } }.start()
        // Resolver warm-up must never take the whole app down at startup;
        // playback paths resolve lazily again if this early init fails.
        runCatching {
            InnerTubeXResolver.getInstance(this).apply {
                debugLogging = BuildConfig.DEBUG
            }
        }
        runCatching { StreamResolver.getInstance(this) }
    }

    /**
     * Persist the stack trace of any fatal crash to crash_last.txt in the
     * app-specific external files folder (visible in a file manager under
     * Android/data/<package>/files) so a force-close can be diagnosed from
     * the exact exception instead of guessing. The previous default handler
     * still runs afterwards, so crash behaviour itself is unchanged.
     */
    private fun installCrashLogger() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val trace = StringWriter().also { writer ->
                    PrintWriter(writer).use { throwable.printStackTrace(it) }
                }.toString()
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val body = "Enbees Music crash $stamp\nThread: ${thread.name}\n\n$trace"
                val dir = getExternalFilesDir(null) ?: filesDir
                File(dir, "crash_last.txt").writeText(body)
                saveToDownloads(body)
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    /** Crash native, ANR, atau aplikasi dimatikan sistem tidak lewat handler di atas (Android 11+). */
    private fun reportLastExit() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return
        val manager = getSystemService(android.app.ActivityManager::class.java) ?: return
        val exit = manager.getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull() ?: return
        val wanted = setOf(
            android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
            android.app.ApplicationExitInfo.REASON_ANR,
            android.app.ApplicationExitInfo.REASON_LOW_MEMORY,
            android.app.ApplicationExitInfo.REASON_SIGNALED,
            android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
            android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
        )
        if (exit.reason !in wanted) return
        val prefs = getSharedPreferences("crash_report", MODE_PRIVATE)
        if (exit.timestamp <= prefs.getLong("last_exit", 0L)) return
        // Trace ANR berupa teks; tombstone native biner, jadi ambil bagian yang terbaca saja.
        val trace = runCatching {
            exit.traceInputStream?.use { it.readBytes().toString(Charsets.ISO_8859_1) }
        }.getOrNull().orEmpty()
            .replace(Regex("[^\\x20-\\x7E\\n\\t]+"), "\n")
            .take(200_000)
        saveToDownloads(
            "Enbees Music exit ${Date(exit.timestamp)}\n" +
                "reason=${exit.reason} status=${exit.status}\n" +
                "description=${exit.description}\n\n$trace"
        )
        prefs.edit().putLong("last_exit", exit.timestamp).apply()
    }

    private fun saveToDownloads(body: String) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return
        runCatching {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "enbees_crash_${System.currentTimeMillis()}.txt")
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/EnbeesMusic")
            }
            val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return
            contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) }
        }
    }
}
