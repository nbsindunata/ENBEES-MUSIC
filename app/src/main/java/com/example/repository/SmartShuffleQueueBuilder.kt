package com.example.repository

import com.example.data.local.TrackEntity

data class SmartShuffleInterleaveResult(
    val queue: List<TrackEntity>,
    val smartRecommendedIds: Set<String>
)

object SmartShuffleQueueBuilder {

    fun isSameLogicalTrack(a: TrackEntity, b: TrackEntity): Boolean {
        if (a.stableId == b.stableId || a.uriString == b.uriString) return true
        val parsedA = MetadataParser.parse(a)
        val parsedB = MetadataParser.parse(b)
        val idA = MetadataParser.buildIdentityKey(parsedA.trueArtist, parsedA.trueTitle)
        val idB = MetadataParser.buildIdentityKey(parsedB.trueArtist, parsedB.trueTitle)
        if (idA.isNotBlank() && idA == idB && parsedA.trueArtist.isNotBlank() && parsedB.trueArtist.isNotBlank()) {
            return true
        }
        val titleA = MetadataParser.normalize(parsedA.trueTitle)
        val titleB = MetadataParser.normalize(parsedB.trueTitle)
        if (titleA.length >= 6 && titleA == titleB) {
            val durDiff = kotlin.math.abs(a.durationMs - b.durationMs)
            if (a.durationMs == 0L || b.durationMs == 0L || durDiff <= 12_000L) {
                return true
            }
        }
        return false
    }

    /**
     * Interleaves 1 smart recommendation after every [originalsPerRecommendation] (default 3)
     * original tracks while keeping tracks up to [currentTrackStableId] in place so active audio
     * does not glitch or restart.
     */
    fun interleaveRecommendations3to1(
        originalQueue: List<TrackEntity>,
        currentTrackStableId: String?,
        recommendations: List<TrackEntity>,
        originalsPerRecommendation: Int = 3
    ): SmartShuffleInterleaveResult {
        if (originalQueue.isEmpty()) {
            return SmartShuffleInterleaveResult(emptyList(), emptySet())
        }
        val step = originalsPerRecommendation.coerceAtLeast(1)
        val anchorIdx = currentTrackStableId?.let { id ->
            originalQueue.indexOfFirst { it.stableId == id || it.uriString == id }
        }?.takeIf { it >= 0 } ?: 0

        val prefix = originalQueue.take(anchorIdx + 1)
        val remainingOriginals = originalQueue.drop(anchorIdx + 1)

        val uniqueRecs = mutableListOf<TrackEntity>()
        for (rec in recommendations) {
            val dupInOriginals = originalQueue.any { isSameLogicalTrack(it, rec) }
            val dupInPicked = uniqueRecs.any { isSameLogicalTrack(it, rec) }
            if (!dupInOriginals && !dupInPicked) {
                uniqueRecs.add(rec)
            }
        }

        if (uniqueRecs.isEmpty()) {
            return SmartShuffleInterleaveResult(originalQueue, emptySet())
        }

        val result = ArrayList<TrackEntity>(originalQueue.size + uniqueRecs.size)
        result.addAll(prefix)
        val insertedIds = LinkedHashSet<String>()

        var originalsInBlock = 1 // Current playing track counts as first in its 3-track window.
        var recIndex = 0

        for (orig in remainingOriginals) {
            result.add(orig)
            originalsInBlock++
            if (originalsInBlock >= step && recIndex < uniqueRecs.size) {
                val rec = uniqueRecs[recIndex++]
                result.add(rec)
                insertedIds.add(rec.stableId)
                originalsInBlock = 0
            }
        }

        // Radio tail: every remaining recommendation is appended after the
        // originals so the queue stays long. The listener can keep tapping
        // Next through same-genre songs instead of hitting the end after a
        // single recommendation; tracks are already resolved, so skipping
        // through them does not wait on the network.
        while (recIndex < uniqueRecs.size) {
            val rec = uniqueRecs[recIndex++]
            result.add(rec)
            insertedIds.add(rec.stableId)
        }

        return SmartShuffleInterleaveResult(
            queue = result,
            smartRecommendedIds = insertedIds
        )
    }

    /**
     * Strips all unsaved smart recommendations when turning Smart Shuffle OFF, while keeping
     * all original tracks and any recommended tracks the user saved via `+`.
     */
    fun stripUnsavedRecommendations(
        currentQueue: List<TrackEntity>,
        smartRecommendedIds: Set<String>,
        originalBaseline: List<TrackEntity> = emptyList()
    ): List<TrackEntity> {
        val cleaned = currentQueue.filterNot { it.stableId in smartRecommendedIds }
        if (cleaned.isNotEmpty()) return cleaned
        return originalBaseline.filterNot { it.stableId in smartRecommendedIds }
    }
}
