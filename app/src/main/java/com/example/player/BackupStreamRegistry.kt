package com.example.player

import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe registry holding fallback/backup audio stream URLs (e.g. alternative .m4a / .opus codecs).
 * When ExoPlayer encounters onPlayerError on the primary stream, it automatically retrieves
 * the next backup stream and continues playback without closing or crashing the application.
 */
object BackupStreamRegistry {
    private val backupUrlsByMediaUri = ConcurrentHashMap<String, MutableList<String>>()
    private val recentBackupSwitchAtMs = ConcurrentHashMap<String, Long>()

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

    fun peekAllBackupStreams(currentUri: String): List<String> {
        if (currentUri.isBlank()) return emptyList()
        val list = backupUrlsByMediaUri[currentUri] ?: return emptyList()
        synchronized(list) {
            return list.toList()
        }
    }

    fun hasBackup(currentUri: String): Boolean {
        if (currentUri.isBlank()) return false
        val list = backupUrlsByMediaUri[currentUri] ?: return false
        synchronized(list) {
            return list.isNotEmpty()
        }
    }

    fun markRecentBackupSwitch(uri: String) {
        if (uri.isNotBlank()) {
            recentBackupSwitchAtMs[uri] = System.currentTimeMillis()
        }
    }

    fun wasRecentlySwitchedToBackup(uri: String, windowMs: Long = 2500L): Boolean {
        if (uri.isBlank()) return false
        val switchedAt = recentBackupSwitchAtMs[uri] ?: return false
        val within = (System.currentTimeMillis() - switchedAt) <= windowMs
        if (!within) {
            recentBackupSwitchAtMs.remove(uri)
        }
        return within
    }

    fun removeBackupsForClient(currentUri: String, clientName: String?) {
        val cleanClient = clientName?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: return
        val list = backupUrlsByMediaUri[currentUri] ?: return
        synchronized(list) {
            list.removeAll { candidateUrl ->
                com.example.player.youtube.PlayerClientMatcher.extractClientNameParam(candidateUrl) == cleanClient
            }
        }
    }

    fun clearRecentBackupSwitch(uri: String) {
        if (uri.isNotBlank()) {
            recentBackupSwitchAtMs.remove(uri)
        }
    }

    fun clear(currentUri: String) {
        backupUrlsByMediaUri.remove(currentUri)
        recentBackupSwitchAtMs.remove(currentUri)
    }

    fun clearAll() {
        backupUrlsByMediaUri.clear()
        recentBackupSwitchAtMs.clear()
    }
}
