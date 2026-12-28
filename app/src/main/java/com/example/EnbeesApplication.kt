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
        // Create Android/data/<package>/files up front. Nothing else in
        // the app touches the external files folder during normal use,
        // so without this the folder simply does not exist in a file
        // manager and crash_last.txt has nowhere visible to land.
        runCatching { getExternalFilesDir(null)?.mkdirs() }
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
                // Independent guards: if the external-files write fails
                // (storage unavailable on some OEM builds) the Download
                // copy must still be attempted, and vice versa. One
                // shared runCatching used to skip saveToDownloads
                // entirely when writeText threw first.
                runCatching {
                    val dir = getExternalFilesDir(null) ?: filesDir
                    File(dir, "crash_last.txt").writeText(body)
                }
                if (saveToDownloads(body)) {
                    // Marker so reportLastExit does not file the same
                    // Java crash a second time on the next launch.
                    // commit(), not apply(): this process is dying.
                    runCatching {
                        getSharedPreferences("crash_report", MODE_PRIVATE).edit()
                            .putLong("last_handler_crash", System.currentTimeMillis())
                            .commit()
                    }
                }
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    /** Crash native, ANR, atau aplikasi dimatikan sistem tidak lewat handler di atas (Android 11+). */
    private fun reportLastExit() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return
        val manager = getSystemService(android.app.ActivityManager::class.java) ?: return
        // Scan several exits, not just the newest: reopening the app
        // and closing it normally (or the system reclaiming it) puts a
        // benign exit on top and used to bury the crash underneath.
        val exits = manager.getHistoricalProcessExitReasons(packageName, 0, 10)
        val wanted = setOf(
            // REASON_CRASH is the Java/Kotlin crash. It belongs here as
            // the safety net for when the uncaught handler itself
            // could not write (the handler marker below prevents a
            // duplicate when it did write).
            android.app.ApplicationExitInfo.REASON_CRASH,
            android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
            android.app.ApplicationExitInfo.REASON_ANR,
            android.app.ApplicationExitInfo.REASON_LOW_MEMORY,
            android.app.ApplicationExitInfo.REASON_SIGNALED,
            android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
            android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
        )
        val prefs = getSharedPreferences("crash_report", MODE_PRIVATE)
        val lastReported = prefs.getLong("last_exit", 0L)
        val exit = exits.firstOrNull {
            it.reason in wanted && it.timestamp > lastReported
        } ?: return
        if (exit.reason == android.app.ApplicationExitInfo.REASON_CRASH) {
            val handlerAt = prefs.getLong("last_handler_crash", 0L)
            if (handlerAt > 0L &&
                kotlin.math.abs(exit.timestamp - handlerAt) < 15_000L
            ) {
                // The uncaught handler already saved this crash.
                prefs.edit().putLong("last_exit", exit.timestamp).apply()
                return
            }
        }
        // Trace ANR berupa teks; tombstone native biner, jadi ambil bagian yang terbaca saja.
        val trace = runCatching {
            exit.traceInputStream?.use { it.readBytes().toString(Charsets.ISO_8859_1) }
        }.getOrNull().orEmpty()
            .replace(Regex("[^\\x20-\\x7E\\n\\t]+"), "\n")
            .take(200_000)
        val saved = saveToDownloads(
            "Enbees Music exit ${Date(exit.timestamp)}\n" +
                "reason=${exit.reason} status=${exit.status}\n" +
                "description=${exit.description}\n\n$trace"
        )
        // Only mark as reported after the file really landed; marking
        // first used to lose the report forever when the MediaStore
        // insert/write silently failed.
        if (saved) {
            prefs.edit().putLong("last_exit", exit.timestamp).apply()
        }
    }

    /**
     * Save one report to Download/EnbeesMusic via MediaStore (no
     * storage permission needed on Android 10+). Returns true only
     * when the file was fully written and published.
     */
    private fun saveToDownloads(body: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return false
        var uri: android.net.Uri? = null
        return runCatching {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "enbees_crash_${System.currentTimeMillis()}.txt")
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(
                    android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_DOWNLOADS + "/EnbeesMusic"
                )
                // Pending until fully written, so no empty/partial file
                // is published if the write dies halfway.
                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
            }
            uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore insert returned null")
            val out = contentResolver.openOutputStream(uri!!)
                ?: error("MediaStore openOutputStream returned null")
            out.use { it.write(body.toByteArray()) }
            val publish = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
            }
            contentResolver.update(uri!!, publish, null, null)
            true
        }.getOrElse {
            // Do not leave a pending/empty husk behind in Download.
            uri?.let { runCatching { contentResolver.delete(it, null, null) } }
            false
        }
    }
}
