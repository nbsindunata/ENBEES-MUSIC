package com.example.player

import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe registry holding fallback/backup audio stream URLs (e.g. alternative .m4a / .opus codecs).
 * When ExoPlayer encounters onPlayerError on the primary stream, it automatically retrieves
 * the next backup stream and continues playback without closing or crashing the application.
 */
object BackupStreamRegistry {
    private val backupUrlsByMediaUri = ConcurrentHashMap<String, MutableList<String>>()

    fun registerBackupStreams(primaryUri: String, backupUrls: List<String>) {
        if (primaryUri.isBlank() || backupUrls.isEmpty()) return
        val validBackups = backupUrls
            .filter { it.isNotBlank() && it.startsWith("http", ignoreCase = true) && it != primaryUri }
            .distinct()
        if (validBackups.isNotEmpty()) {
            backupUrlsByMediaUri[primaryUri] = validBackups.toMutableList()
        }
    }

    fun popNextBackupStream(currentUri: String): String? {
        if (currentUri.isBlank()) return null
        val list = backupUrlsByMediaUri[currentUri] ?: return null
        synchronized(list) {
            return if (list.isNotEmpty()) list.removeAt(0) else null
        }
    }

    fun hasBackup(currentUri: String): Boolean {
        if (currentUri.isBlank()) return false
        val list = backupUrlsByMediaUri[currentUri] ?: return false
        synchronized(list) {
            return list.isNotEmpty()
        }
    }

    fun clear(currentUri: String) {
        backupUrlsByMediaUri.remove(currentUri)
    }

    fun clearAll() {
        backupUrlsByMediaUri.clear()
    }
}
