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
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }
}
