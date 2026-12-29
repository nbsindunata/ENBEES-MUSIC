package com.example.viewmodel

import com.example.data.local.TrackEntity

/**
 * One scanned library folder for the folder manager sheet.
 * [key] is the stable identity used by the hidden-folders preference;
 * [name] is the short folder name shown in the library, [path] the
 * parent directory when known (two folders can share a name).
 */
data class LibraryFolderUi(
    val key: String,
    val name: String,
    val path: String,
    val trackCount: Int,
    val hidden: Boolean
)

/**
 * Stable folder identity for a track. The parent directory path wins
 * when the scanner recorded one, so "Music" on internal storage and
 * "Music" on an SD card hide independently; imported files without a
 * path fall back to their folder name.
 */
fun libraryFolderKeyForTrack(track: TrackEntity): String {
    val path = track.filePath.trim()
    val parent = path.substringBeforeLast('/', "")
    return if (parent.isNotBlank() && !parent.startsWith("http", ignoreCase = true)) {
        "path:$parent"
    } else {
        "name:${track.folderName.ifBlank { "Internal" }}"
    }
}

fun libraryFolderSummaries(
    tracks: List<TrackEntity>,
    hiddenKeys: Set<String>
): List<LibraryFolderUi> =
    tracks
        .filterNot { it.isOnlineStream }
        .groupBy { libraryFolderKeyForTrack(it) }
        .map { (key, folderTracks) ->
            val first = folderTracks.first()
            LibraryFolderUi(
                key = key,
                name = first.folderName.ifBlank { "Internal" },
                path = key.removePrefix("path:").takeIf { key.startsWith("path:") }.orEmpty(),
                trackCount = folderTracks.size,
                hidden = key in hiddenKeys
            )
        }
        .sortedWith(
            compareBy<LibraryFolderUi> { it.hidden }
                .thenByDescending { it.trackCount }
                .thenBy { it.name.lowercase() }
        )

/** Library lists only: hidden-folder tracks disappear here, nowhere else. */
fun filterVisibleLibraryTracks(
    tracks: List<TrackEntity>,
    hiddenKeys: Set<String>
): List<TrackEntity> =
    if (hiddenKeys.isEmpty()) {
        tracks
    } else {
        tracks.filterNot { libraryFolderKeyForTrack(it) in hiddenKeys }
    }
