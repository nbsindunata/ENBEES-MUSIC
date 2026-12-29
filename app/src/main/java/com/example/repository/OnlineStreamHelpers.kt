package com.example.repository

import com.example.data.local.TrackEntity
import com.example.player.PLAYBACK_HTTP_USER_AGENT
import com.example.player.youtube.SharedYouTubeHttpClient
import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * Pure, stateless helpers split out of OnlineStreamRepository's companion
 * object (stage 2 of slimming that file). Implementations are moved
 * verbatim; the companion keeps one-line delegates with the exact same
 * signatures, so every existing caller and test is unchanged.
 */
internal object OnlineStreamHelpers {
    internal const val NEWPIPE_DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"

    fun defaultYouTubeHttpClient(): OkHttpClient = SharedYouTubeHttpClient.instance

    fun toYouTubeWatchUrl(videoUrlOrId: String): String? {
        val raw = videoUrlOrId.trim()
        if (raw.isBlank()) return null
        if (raw.startsWith("enbees://youtube/", ignoreCase = true)) {
            val id = raw.removePrefix("enbees://youtube/").trim()
            return if (id.isNotBlank()) "https://www.youtube.com/watch?v=$id" else null
        }
        if (raw.startsWith("http", ignoreCase = true)) {
            return extractVideoIdFromUrl(raw)?.let { "https://www.youtube.com/watch?v=$it" } ?: raw
        }
        return "https://www.youtube.com/watch?v=$raw"
    }

    fun extractVideoIdFromUrl(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("enbees://youtube/", ignoreCase = true)) {
            return trimmed.removePrefix("enbees://youtube/").trim().takeIf { it.isNotBlank() }
        }
        return Regex("""[?&]v=([A-Za-z0-9_-]{6,})""").find(trimmed)?.groupValues?.getOrNull(1)
            ?: Regex("""youtu\.be/([A-Za-z0-9_-]{6,})""").find(trimmed)?.groupValues?.getOrNull(1)
            ?: Regex("""/(?:shorts|embed|live)/([A-Za-z0-9_-]{6,})""").find(trimmed)?.groupValues?.getOrNull(1)
    }

    fun selectRankedAudioStreams(audioStreams: List<AudioStream>): List<AudioStream> {
        val progressive = audioStreams.filter { stream ->
            val url = stream.content?.trim().orEmpty()
            (stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP || stream.isUrl) &&
                url.startsWith("http", ignoreCase = true) && !url.contains(".m3u8", ignoreCase = true)
        }.sortedWith(compareByDescending<AudioStream> { streamBitrateKbps(it) }.thenByDescending { streamCodecCompatibilityPriority(it.format) })

        val hls = audioStreams.filter { stream ->
            val url = stream.content?.trim().orEmpty()
            (stream.deliveryMethod == DeliveryMethod.HLS || url.contains(".m3u8", ignoreCase = true)) &&
                url.startsWith("http", ignoreCase = true)
        }.sortedWith(compareByDescending<AudioStream> { streamBitrateKbps(it) }.thenByDescending { streamCodecCompatibilityPriority(it.format) })

        val allSorted = progressive + hls
        if (allSorted.isEmpty()) return emptyList()
        val primary = allSorted.first()
        val isPrimaryM4a = primary.format == MediaFormat.M4A || primary.format == MediaFormat.MPEG_4
        val alternativeCodecStream = allSorted.firstOrNull { candidate ->
            if (candidate.content == primary.content) return@firstOrNull false
            val isCandM4a = candidate.format == MediaFormat.M4A || candidate.format == MediaFormat.MPEG_4
            val isCandOpus = candidate.format == MediaFormat.WEBMA_OPUS || candidate.format == MediaFormat.OPUS || candidate.format == MediaFormat.WEBMA
            if (isPrimaryM4a) isCandOpus else isCandM4a
        }
        val remaining = allSorted.filter { it.content != primary.content && it.content != alternativeCodecStream?.content }
        return buildList {
            add(primary)
            if (alternativeCodecStream != null) add(alternativeCodecStream)
            addAll(remaining)
        }
    }

    fun selectHighestBitrateAudioStream(audioStreams: List<AudioStream>): AudioStream? =
        selectRankedAudioStreams(audioStreams).firstOrNull()

    private fun streamBitrateKbps(stream: AudioStream): Int {
        val best = maxOf(stream.averageBitrate, stream.bitrate)
        return if (best > 1_000) best / 1_000 else best
    }

    private fun streamCodecCompatibilityPriority(format: MediaFormat?): Int = when (format) {
        MediaFormat.M4A, MediaFormat.MPEG_4 -> 3
        MediaFormat.WEBMA_OPUS, MediaFormat.OPUS, MediaFormat.WEBMA -> 2
        MediaFormat.MP3 -> 1
        else -> 0
    }

    fun inferUserAgentForExtractedStream(streamUrl: String): String {
        return when (Regex("""[?&]c=([^&]+)""", RegexOption.IGNORE_CASE).find(streamUrl)?.groupValues?.getOrNull(1)?.uppercase()) {
            "ANDROID" -> "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip"
            "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            "ANDROID_MUSIC" -> "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14) gzip"
            "ANDROID_CREATOR" -> "com.google.android.apps.youtube.creator/24.47.100 (Linux; U; Android 14; en_US; Pixel 8) gzip"
            "IOS" -> "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)"
            "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
            "WEB", "MWEB", "WEB_REMIX", "WEB_EMBEDDED_PLAYER" -> NEWPIPE_DESKTOP_USER_AGENT
            else -> PLAYBACK_HTTP_USER_AGENT
        }
    }

    fun toFriendlyErrorMessage(error: Throwable, isSearch: Boolean): String = when (error) {
        is AgeRestrictedContentException -> "Video YouTube dibatasi usia dan tidak dapat diputar."
        is GeographicRestrictionException -> "Lagu YouTube ini dibatasi di wilayah Anda."
        is PrivateContentException -> "Konten YouTube bersifat pribadi atau telah dihapus."
        is PaidContentException -> "Konten YouTube ini memerlukan akses berbayar."
        is ContentNotAvailableException -> {
            val msg = error.message.orEmpty()
            if (listOf("bot", "sign in", "login", "confirm").any { msg.contains(it, ignoreCase = true) }) {
                "YouTube temporarily requested verification. Switching to alternate stream recovery..."
            } else "YouTube video is unavailable or removed."
        }
        is ReCaptchaException -> "YouTube membatasi permintaan sementara (CAPTCHA). Coba lagi sebentar atau pilih sumber lain."
        is UnknownHostException, is SocketTimeoutException, is IOException ->
            if (isSearch) "Koneksi jaringan bermasalah saat mencari lagu online. Periksa internet Anda."
            else "Gagal memuat audio karena koneksi jaringan bermasalah. Coba lagi."
        is ExtractionException ->
            if (isSearch) "Gagal membaca daftar lagu dari YouTube. Coba ulangi pencarian."
            else "Gagal mengekstrak stream audio YouTube untuk lagu ini. Coba pilih hasil lain."
        else ->
            if (isSearch) "Pencarian YouTube sedang terganggu. Coba lagi atau gunakan hasil platform lain."
            else "Audio tidak dapat dimuat saat ini. Silakan pilih lagu lain."
    }

    private val GENERIC_ARTISTS = setOf(
        "artis tidak diketahui", "unknown artist", "artis online", "artis ccmixter",
        "koleksi pilihan", "various artists", "unknown", "bandcamp artist"
    )

    private val AUDIO_QUALITY_COMPARATOR = Comparator<TrackEntity> { a, b ->
        if (a.isHiRes != b.isHiRes) return@Comparator b.isHiRes.compareTo(a.isHiRes)
        if (a.isLossless != b.isLossless) return@Comparator b.isLossless.compareTo(a.isLossless)
        if (a.isLossless) {
            b.bitDepth.compareTo(a.bitDepth).takeIf { it != 0 }?.let { return@Comparator it }
            b.sampleRateHz.compareTo(a.sampleRateHz).takeIf { it != 0 }?.let { return@Comparator it }
            b.bitrateKbps.compareTo(a.bitrateKbps).takeIf { it != 0 }?.let { return@Comparator it }
        } else {
            b.bitrateKbps.compareTo(a.bitrateKbps).takeIf { it != 0 }?.let { return@Comparator it }
            b.sampleRateHz.compareTo(a.sampleRateHz).takeIf { it != 0 }?.let { return@Comparator it }
            b.bitDepth.compareTo(a.bitDepth).takeIf { it != 0 }?.let { return@Comparator it }
        }
        b.uriString.startsWith("http", true).compareTo(a.uriString.startsWith("http", true)).takeIf { it != 0 }?.let { return@Comparator it }
        b.filePath.startsWith("http", true).compareTo(a.filePath.startsWith("http", true)).takeIf { it != 0 }?.let { return@Comparator it }
        a.title.lowercase().compareTo(b.title.lowercase())
    }

    fun sortByHighestAudioQuality(tracks: List<TrackEntity>): List<TrackEntity> =
        tracks.sortedWith(AUDIO_QUALITY_COMPARATOR)

    private val SEARCH_VARIANT_TAGS = listOf(
        "remix", "dj", "jedag jedug", "slowed", "reverb", "speed up", "sped up",
        "nightcore", "8d", "cover", "karaoke", "instrumental", "mashup", "bootleg",
        "koplo", "breakbeat", "lofi", "lo-fi", "chipmunk", "1 hour", "full album",
        "nonstop", "reaction"
    )

    private val NON_ORIGINAL_KEYWORDS = listOf(
        "remix", "dj", "jedag jedug", "slowed", "reverb", "speed up", "sped up",
        "nightcore", "8d", "cover", "karaoke", "instrumental", "mashup", "bootleg",
        "koplo", "breakbeat", "chipmunk"
    )

    private val OFFICIAL_ORIGINAL_KEYWORDS = listOf(
        "official audio", "official video", "official music video",
        "official mv", "official lyric video", "official visualizer"
    )

    private val LYRIC_ORIGINAL_KEYWORDS = listOf("lyrics", "lyric", "lirik")

    private fun containsKeywordToken(textLower: String, keywordLower: String): Boolean {
        if (textLower.isBlank() || keywordLower.isBlank()) return false
        return Regex("""(?<!\p{L}|\p{N})${Regex.escape(keywordLower)}(?!\p{L}|\p{N})""")
            .containsMatchIn(textLower)
    }

    fun isNonOriginalVariant(track: TrackEntity, query: String): Boolean =
        computeOriginalityScore(track, query) < 0

    fun computeOriginalityScore(track: TrackEntity, query: String): Int {
        val lowerText = "${track.title} ${track.artist} ${track.album}".lowercase()
        val queryLower = query.trim().lowercase()
        val queryWantsLongMix = listOf("album", "mix", "full", "nonstop", "concert", "live")
            .any { containsKeywordToken(queryLower, it) }

        val unmatchedNonOriginalCount = NON_ORIGINAL_KEYWORDS.count { kw ->
            containsKeywordToken(lowerText, kw) && !containsKeywordToken(queryLower, kw)
        }
        val hasLongMixTag = listOf("1 hour", "full album", "nonstop", "megamix")
            .any { lowerText.contains(it) && !queryLower.contains(it) }
        val isLongMixMismatch = (!queryWantsLongMix && track.durationMs > 900_000L) || hasLongMixTag

        val hasSpamSignal = listOf(".com", ".net", ".xyz", "www.", "http://", "https://")
            .any { lowerText.contains(it) }
        if (hasSpamSignal) return -60

        if (unmatchedNonOriginalCount > 0 || isLongMixMismatch) {
            val basePenalty = unmatchedNonOriginalCount.coerceAtLeast(1) * 20
            val mixPenalty = if (isLongMixMismatch) 15 else 0
            return -(basePenalty + mixPenalty)
        }

        val hasOfficialTag = OFFICIAL_ORIGINAL_KEYWORDS.any { lowerText.contains(it) }
        val hasLyricsTag = LYRIC_ORIGINAL_KEYWORDS.any { containsKeywordToken(lowerText, it) }

        val cleanArtist = cleanRawArtist(track.artist).lowercase()
        val artistLower = track.artist.lowercase()
        val queryTokens = queryLower.replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+""")).filter { it.length >= 2 }
        val artistTokens = tokenizeForMatch(cleanArtist)
        val isVerifiedArtistChannel = cleanArtist.isNotBlank() &&
            cleanArtist !in GENERIC_ARTISTS &&
            (
                artistLower.contains("- topic") ||
                    artistLower.contains("vevo") ||
                    artistLower.contains("official") ||
                    (queryTokens.isNotEmpty() && artistTokens.any { aTok -> queryTokens.any { it == aTok } }) ||
                    track.folderName.uppercase() == "ONLINE:JIOSAAVN"
                )

        return when {
            hasOfficialTag || isVerifiedArtistChannel -> 140
            hasLyricsTag -> 130
            else -> 110
        }
    }

    private data class RankedSearchTrack(
        val track: TrackEntity,
        val relevanceBucket: Int,
        val originalityScore: Int,
        val congruenceScore: Int
    )

    /**
     * Manual-search originality tie-break after audio quality:
     * official/lyric identity signals plus artwork presence and a
     * plausible song duration. Platform alone earns nothing here,
     * so an official JioSaavn AAC copy cannot outrank a hi-res
     * copy of the same song merely for being official.
     */
    private fun searchCongruenceScore(track: TrackEntity, originalityScore: Int): Int {
        var score = originalityScore
        val art = track.filePath
        score += when {
            art.contains("mzstatic.com", ignoreCase = true) -> 15
            art.startsWith("http", ignoreCase = true) &&
                !art.contains("waveform", ignoreCase = true) -> 6
            else -> 0
        }
        score += when {
            track.durationMs in 120_000L..600_000L -> 6
            track.durationMs in 60_000L..900_000L -> 3
            track.durationMs > 900_000L -> -10
            else -> 0
        }
        return score
    }

    fun sortTrendingPopularHiResFirst(tracks: List<TrackEntity>): List<TrackEntity> {
        if (tracks.size <= 1) return tracks
        return tracks.sortedWith(
            compareByDescending<TrackEntity> { trendingScore(it) }
                .then(AUDIO_QUALITY_COMPARATOR)
        )
    }

    /**
     * Home ranking: originality is the base, then real audio quality and
     * artwork can lift a track. A trending hi-res/lossless song from
     * another platform whose official cover the app found and attached
     * (mzstatic artwork) can reach the top rows next to official
     * YouTube/JioSaavn tracks, while spam and non-original variants keep
     * their negative score no matter what bitrate they claim.
     */
    private fun trendingScore(track: TrackEntity): Int {
        // Defence in depth for personalized reranking paths that do not
        // pass through the blank-discovery filter above.
        if (isChildrensOrNoveltyTrack(track)) return -100
        if (isGenericBackgroundBeatTrack(track)) return -70
        val originality = computeOriginalityScore(track, "")
        if (originality < 0) return originality
        var score = when {
            originality >= 140 -> 100
            originality >= 130 -> 92
            else -> 84
        }
        score += when {
            track.isHiRes -> 16
            track.isLossless -> 12
            track.bitrateKbps >= 320 -> 10
            track.bitrateKbps >= 256 -> 8
            track.bitrateKbps >= 192 -> 6
            track.bitrateKbps >= 160 -> 4
            track.bitrateKbps >= 128 -> 2
            else -> 0
        }
        if (track.sampleRateHz >= 96_000) score += 4
        else if (track.sampleRateHz >= 48_000) score += 2
        val art = track.filePath
        score += when {
            art.contains("mzstatic.com", ignoreCase = true) -> 10
            art.startsWith("http", ignoreCase = true) &&
                !art.contains("waveform", ignoreCase = true) -> 4
            else -> 0
        }
        return score
    }

    fun sortBySearchRelevanceThenQuality(tracks: List<TrackEntity>, query: String): List<TrackEntity> {
        val cleanQuery = query.trim()
        if (tracks.size <= 1) return tracks
        if (cleanQuery.isBlank()) {
            return sortTrendingPopularHiResFirst(tracks)
        }

        val queryLower = cleanQuery.lowercase()
        val queryTokens = queryLower.replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+""")).filter { it.isNotBlank() }.distinct()
        if (queryTokens.isEmpty()) {
            return sortTrendingPopularHiResFirst(tracks)
        }

        val normQuery = queryTokens.joinToString(" ")

        val ranked = tracks.map { track ->
            val cleanTitle = cleanRawTrackTitle(track.title).ifBlank { track.title.trim() }
            val cleanArtist = cleanRawArtist(track.artist).ifBlank { track.artist.trim() }
            val titleTokens = tokenizeForMatch(cleanTitle)
            val artistTokens = tokenizeForMatch(cleanArtist)
            val rawTokens = tokenizeForMatch("${track.title} ${track.artist}")
            val combinedCleanTokens = (titleTokens + artistTokens).distinct()

            val matchedClean = queryTokens.count { q -> combinedCleanTokens.any { it == q || (q.length >= 3 && it.startsWith(q)) } }
            val matchedAny = queryTokens.count { q -> rawTokens.any { it == q || (q.length >= 3 && it.startsWith(q)) } }
            val tokenCoverage = (maxOf(matchedClean.toDouble(), matchedAny * 0.85) / queryTokens.size.toDouble()).coerceIn(0.0, 1.0)

            val normTitle = titleTokens.joinToString(" ")
            val normArtist = artistTokens.joinToString(" ")
            val normArtistTitle = listOf(normArtist, normTitle).filter { it.isNotBlank() }.joinToString(" ")
            val normTitleArtist = listOf(normTitle, normArtist).filter { it.isNotBlank() }.joinToString(" ")
            val isExactPhraseMatch = normQuery.isNotBlank() && (
                normTitle == normQuery || normArtist == normQuery || normTitle.contains(normQuery) ||
                    normArtistTitle.contains(normQuery) || normTitleArtist.contains(normQuery)
                )

            val relevanceBucket = when {
                tokenCoverage >= 0.99 && isExactPhraseMatch -> 5
                tokenCoverage >= 0.99 -> 4
                tokenCoverage >= 0.70 -> 3
                tokenCoverage >= 0.45 -> 2
                tokenCoverage > 0.0 -> 1
                else -> 0
            }
            val originalityScore = computeOriginalityScore(track, cleanQuery)

            RankedSearchTrack(
                track = track,
                relevanceBucket = relevanceBucket,
                originalityScore = originalityScore,
                congruenceScore = searchCongruenceScore(track, originalityScore)
            )
        }

        // Manual search (expert path): among results that match the
        // query and are not non-original variants, highest audio
        // quality first from any platform, then originality and
        // identity congruence (lyrics/duration/artwork signals).
        // Relevance stays the gate so an unrelated hi-res file does
        // not top a specific-song search, and remix/cover/spam
        // variants stay below originals unless the query asked for
        // them. Blank-query home/trending ranking is untouched.
        return ranked.sortedWith(
            compareByDescending<RankedSearchTrack> { it.relevanceBucket }
                .thenByDescending { it.originalityScore >= 0 }
                .thenComparator { a, b -> AUDIO_QUALITY_COMPARATOR.compare(a.track, b.track) }
                .thenByDescending { it.congruenceScore }
        ).map { it.track }
    }

    fun decryptJioSaavnUrl(encryptedMediaUrl: String?, prefer320: Boolean = true): String? {
        if (encryptedMediaUrl.isNullOrBlank()) return null
        return runCatching {
            val decoded = decodeBase64(encryptedMediaUrl.trim())
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES"))
            val decrypted = String(cipher.doFinal(decoded), Charsets.UTF_8).trim()
            val upgraded = decrypted.replace("http://", "https://").let { url ->
                if (prefer320) url.replace(Regex("""_(?:96|160|48|12)\.mp4$"""), "_320.mp4")
                else url.replace(Regex("""_(?:96|48|12)\.mp4$"""), "_160.mp4")
            }
            upgraded.takeIf { it.startsWith("https://") }
        }.getOrNull()
    }

    private fun decodeBase64(input: String): ByteArray {
        val clean = input.replace(Regex("""\s+"""), "")
        val table = IntArray(256) { -1 }
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".forEachIndexed { idx, c -> table[c.code] = idx }
        val out = ArrayList<Byte>((clean.length * 3) / 4)
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            if (ch == '=') break
            val v = if (ch.code < 256) table[ch.code] else -1
            if (v < 0) continue
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add(((buffer shr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }

    fun unescapeHtmlEntities(raw: String): String = raw
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    fun isGenericAlbumLabel(album: String): Boolean {
        val lower = album.trim().lowercase()
        return lower in setOf(
            "youtube", "soundcloud", "audius", "internet archive", "jiosaavn",
            "ccmixter", "hearthis", "bandcamp", "musik online", "enbees music"
        )
    }

    fun trueIdentityKey(track: TrackEntity): String =
        MetadataParser.parse(track).normalizedIdentityKey

    fun trueIdentityKeyOrNull(track: TrackEntity): String? {
        val parsed = MetadataParser.parse(track)
        val normTitle = MetadataParser.normalize(parsed.trueTitle)
        val normArtist = MetadataParser.normalize(parsed.trueArtist)
        return if (normArtist.isNotBlank() && normTitle.isNotBlank()) {
            "${normArtist}_${normTitle}"
        } else null
    }


    /**
     * Everything duplicate detection needs about one track, computed
     * once. The old dedupe re-parsed both tracks (a dozen regexes
     * each) for every pair it compared, which is O(n^2) regex work:
     * tapping a widget row whose fallback pool was the whole library
     * froze the main thread long enough to ANR (2026-12-30 report).
     */
    private class DedupInfo(val track: TrackEntity) {
        val parsed = MetadataParser.parse(track)
        val normTitle: String = normalizeTitleForDuplicate(parsed.trueTitle)
        val normArtistMeta: String = MetadataParser.normalize(parsed.trueArtist)
        val artistDup: String = normalizeArtistForDuplicate(parsed.trueArtist)
        val rawNormTitle: String = normalizeTitleForDuplicate(track.title)
        val dedupeKey: String? =
            if (normArtistMeta.isNotBlank() && normTitle.isNotBlank()) {
                "${normArtistMeta}_$normTitle"
            } else {
                null
            }
        val identityKey: String? = run {
            val normTitleMeta = MetadataParser.normalize(parsed.trueTitle)
            if (normArtistMeta.isNotBlank() && normTitleMeta.isNotBlank()) {
                "${normArtistMeta}_$normTitleMeta"
            } else {
                null
            }
        }
        val coreTitles: Set<String> by lazy { extractCoreTrackTitles(track, parsed) }
        val artistTokens: Set<String> by lazy { tokenizeForMatch(artistDup) }
        val combinedTokens: Set<String> by lazy {
            tokenizeForMatch("${parsed.trueArtist} ${parsed.trueTitle}")
        }
    }

    private fun isSameCoreSong(a: DedupInfo, b: DedupInfo): Boolean {
        if (a.track.stableId == b.track.stableId ||
            a.track.uriString == b.track.uriString
        ) {
            return true
        }
        if (a.identityKey != null && a.identityKey == b.identityKey) return true
        if (a.normTitle.isNotBlank() && b.normTitle.isNotBlank() &&
            a.artistDup.isNotBlank() && b.artistDup.isNotBlank() &&
            a.normTitle == b.artistDup && a.artistDup == b.normTitle
        ) {
            return true
        }
        if (a.normTitle.isNotBlank() && a.normTitle == b.normTitle &&
            isDistinctiveSongTitle(a.normTitle)
        ) {
            return true
        }
        if (a.rawNormTitle.isNotBlank() && a.rawNormTitle == b.rawNormTitle &&
            isDistinctiveSongTitle(a.rawNormTitle)
        ) {
            return true
        }
        val titlesA = a.coreTitles
        val titlesB = b.coreTitles
        val hasTitleMatch = (a.normTitle.isNotBlank() && a.normTitle == b.normTitle) ||
            titlesA.any { it in titlesB }
        if (!hasTitleMatch) return false
        if (titlesA.any {
                it in titlesB && isDistinctiveSongTitle(normalizeTitleForDuplicate(it))
            }
        ) {
            return true
        }
        val durKnown = a.track.durationMs > 15_000L && b.track.durationMs > 15_000L
        val durDiff = if (durKnown) {
            abs(a.track.durationMs - b.track.durationMs)
        } else {
            0L
        }
        if (a.artistDup.isNotBlank() && b.artistDup.isNotBlank() &&
            (a.artistDup == b.artistDup ||
                a.artistDup.contains(b.artistDup) ||
                b.artistDup.contains(a.artistDup))
        ) {
            return !durKnown || durDiff <= 65_000L
        }
        if (a.artistDup.isBlank() || b.artistDup.isBlank()) {
            return !durKnown || durDiff <= 45_000L
        }
        if (durKnown && durDiff > 45_000L) return false
        return tokenOverlapScore(a.artistTokens, b.combinedTokens) >= 0.5 ||
            tokenOverlapScore(b.artistTokens, a.combinedTokens) >= 0.5
    }

    fun deduplicateCrossPlatformForQueue(
        tracks: List<TrackEntity>,
        preferredTrack: TrackEntity? = null
    ): List<TrackEntity> {
        val out = mutableListOf<DedupInfo>()
        val outNormTitles = HashSet<String>()
        val seenIds = HashSet<String>(tracks.size * 2)
        val seenIdentityKeys = HashSet<String>(tracks.size * 2)
        val preferred = preferredTrack?.let { DedupInfo(it) }
        if (preferred != null) {
            seenIds.add(preferred.track.stableId)
            preferred.identityKey?.let { seenIdentityKeys.add(it) }
        }
        for (track in tracks) {
            if (preferred != null &&
                (track.stableId == preferred.track.stableId ||
                    track.uriString == preferred.track.uriString)
            ) {
                if (out.none {
                        it.track.stableId == track.stableId ||
                            it.track.uriString == track.uriString
                    }
                ) {
                    out.add(DedupInfo(track))
                    outNormTitles.add(preferred.normTitle)
                }
                continue
            }
            if (!seenIds.add(track.stableId)) continue
            val info = DedupInfo(track)
            if (preferred != null &&
                preferred.normTitle.isNotBlank() &&
                info.normTitle == preferred.normTitle &&
                isDistinctiveSongTitle(info.normTitle)
            ) {
                continue
            }
            if (preferred != null && isSameCoreSong(preferred, info)) continue
            if (info.dedupeKey != null && !seenIdentityKeys.add(info.dedupeKey)) continue
            if (info.normTitle.isNotBlank() &&
                isDistinctiveSongTitle(info.normTitle) &&
                info.normTitle in outNormTitles
            ) {
                continue
            }
            if (out.any { isSameCoreSong(it, info) }) continue
            out.add(info)
            outNormTitles.add(info.normTitle)
        }
        return out.map { it.track }
    }

    fun cleanRawTrackTitle(raw: String): String = MetadataParser.cleanRawTitle(raw)

    fun cleanRawArtist(raw: String): String = MetadataParser.cleanUploaderArtist(raw)

    fun buildCleanSearchCandidates(rawTitle: String, rawArtist: String): List<Pair<String, String>> {
        val parsed = MetadataParser.parse(rawTitle, rawArtist)
        val cleanedTitle = MetadataParser.cleanRawTitle(rawTitle).ifBlank { rawTitle.trim() }
        val cleanedArtist = MetadataParser.cleanUploaderArtist(rawArtist)
        val result = mutableListOf<Pair<String, String>>()
        if (parsed.trueTitle.isNotBlank()) {
            result.add(parsed.trueArtist to parsed.trueTitle)
        }
        if (cleanedArtist.isNotBlank()) result.add(cleanedArtist to cleanedTitle)
        if (cleanedTitle.isNotBlank()) result.add("" to cleanedTitle)
        return result.distinctBy { "${it.first.lowercase()}|${it.second.lowercase()}" }
    }

    fun tokenizeForMatch(text: String): Set<String> = text.lowercase()
        .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
        .split(Regex("""\s+""")).filter { it.length >= 2 }.toSet()

    fun tokenOverlapScore(expected: Set<String>, actual: Set<String>): Double {
        if (expected.isEmpty() || actual.isEmpty()) return 0.0
        return expected.count { it in actual }.toDouble() / expected.size.toDouble()
    }

    fun evaluateStreamResponse(
        code: Int,
        contentType: String?,
        prefixBytes: ByteArray,
        length: Int,
        expectHls: Boolean = false
    ): Boolean? {
        if (code !in 200..299 || length <= 0) return null
        val ct = contentType.orEmpty().lowercase()
        if (listOf("text/html", "application/xhtml", "application/json", "text/xml", "application/xml", "text/javascript", "application/javascript", "image/").any { ct.contains(it) }) {
            return null
        }
        val prefixText = String(prefixBytes, 0, length.coerceIn(0, prefixBytes.size), Charsets.UTF_8).trimStart()
        if (prefixText.startsWith("<") || prefixText.startsWith("{") || prefixText.startsWith("[")) return null
        val isHlsBody = prefixText.startsWith("#EXTM3U", ignoreCase = true)
        val isHlsContentType = ct.contains("mpegurl")
        if (ct.contains("text/plain") && !isHlsBody) return null
        if (expectHls && !isHlsBody && !isHlsContentType) return null
        return isHlsBody || isHlsContentType
    }

    private val CHILDRENS_OR_NOVELTY_MARKERS = listOf(
        "baby shark", "pinkfong", "cocomelon", "nursery rhyme", "nursery rhymes",
        "kids song", "kids songs", "children song", "children's song", "childrens song",
        "lagu anak", "anak anak", "lagu balita", "balita", "toddler song",
        "preschool song", "kindergarten song", "super simple songs", "chu chu tv",
        "little angel kids", "bounce patrol", "wheels on the bus", "old macdonald",
        "twinkle twinkle little star", "abc song", "phonics song", "counting song",
        "learn colors", "belajar berhitung", "mengenal warna", "mengenal huruf",
        "dongeng anak", "kartun anak", "lagu paud", "lagu tk ", "kids cartoon",
        "children cartoon", "educational song for kids", "song for kids",
        "songs for kids", "for children", "mini stars kids"
    )

    private val GENERIC_BACKGROUND_BEAT_MARKERS = listOf(
        "type beat", "chill beat", "lofi beat", "lo-fi beat", "hip hop beat",
        "hip-hop beat", "rap beat", "instrumental beat", "background music",
        "royalty free music", "no copyright music", "copyright free music",
        "free download beat", "beat tape", "study music", "sleep music",
        "meditation music", "relaxing background", "cafe music", "jazz cafe",
        "bossa nova cafe", "music for studying", "music for sleeping",
        "chill beats to", "beats to relax", "beats to study",
        "rain sounds", "nature sounds", "sleep sounds", "asmr"
    )

    fun isChildrensOrNoveltyText(rawText: String): Boolean {
        val lower = " ${rawText.lowercase()} "
        return CHILDRENS_OR_NOVELTY_MARKERS.any { lower.contains(it) }
    }

    fun isGenericBackgroundBeatText(rawText: String): Boolean {
        val lower = " ${rawText.lowercase()} "
        return GENERIC_BACKGROUND_BEAT_MARKERS.any { lower.contains(it) }
    }

    fun isChildrensOrNoveltyTrack(track: TrackEntity): Boolean =
        isChildrensOrNoveltyText("${track.title} ${track.artist} ${track.album}")

    private val UNORIGINAL_TITLE_PATTERNS = listOf(
        "\\bviral\\b", "\\btik ?tok\\b", "\\bremix\\b", "^dj\\b", "\\bjedag ?jedug\\b",
        "\\bfull ?bass\\b", "\\bsped ?up\\b", "\\bslowed\\b", "\\breverb\\b", "\\bnightcore\\b",
        "\\bmashup\\b", "\\bkaraoke\\b", "\\bcover (by|version)\\b", "[(\\[]cover\\b",
        "\\bfull album\\b", "\\bkumpulan\\b", "\\bnonstop\\b"
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /**
     * Remix/cover/"viral TikTok" uploads and non-song album filler
     * (skit/speech/intro/outro), unless the seed is the same kind.
     * Keeps radio/recommendation queues song-only too, not just home.
     */
    fun isUnoriginalVersion(cand: TrackEntity, seed: TrackEntity): Boolean =
        (UNORIGINAL_TITLE_PATTERNS + NON_SONG_DISCOVERY_TITLE_PATTERNS).any {
            it.containsMatchIn(cand.title.trim()) && !it.containsMatchIn(seed.title.trim())
        }

    private val NON_ORIGINAL_DISCOVERY_PATTERNS = listOf(
        "\\bremix\\b", "\\bkaraoke\\b", "\\binstrumental\\b",
        "\\bsped ?up\\b", "\\bslowed\\b", "\\bnightcore\\b",
        "\\breverb\\b", "\\bmashup\\b", "\\bbreakbeat\\b",
        "\\bcover (by|version)\\b", "[(\\[]cover\\b",
        "[(\\[]live\\b", "\\blive (version|at|session|recording)\\b",
        "-\\s*live\\b", "\\bacoustic version\\b", "[(\\[]acoustic\\b",
        "\\bpiano version\\b", "\\btribute\\b", "\\b8d\\b",
        "\\bextended (mix|version)\\b", "[(\\[]extended[)\\]]",
        "\\b(dj|club|dance) mix\\b", "\\bbootleg\\b",
        "[(\\[]demo\\b", "\\bdemo version\\b",
        "\\bcompilation\\b", "\\bfull album\\b", "\\bnonstop\\b",
        "\\b1 hour\\b", "\\btop (hits|100|50|40)\\b", "\\bbest songs\\b",
        "\\bplaylist\\b", "\\blyrics? video\\b", "\\bofficial (music )?video\\b",
        "\\bmusic video\\b", "\\bcover song\\b", "- cover\\b",
        "\\bviral\\b", "\\btik ?tok\\b", "\\bjedag ?jedug\\b",
        "\\bfull ?bass\\b", "\\bversi (koplo|dangdut|akustik|cover)\\b",
        "\\bon trending\\b", "\\bcover (lagu|dangdut|koplo)\\b"
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    // Album filler that is not a song at all: skits, award speeches,
    // intros/outros and interludes. YT Music Songs search returns
    // these as regular album tracks (e.g. BTS "Skit : Billboard
    // Music Awards Speech" reached Featured under Taste Pop), and
    // duration does not separate them from real songs. Title only,
    // word-boundary anchored, so real songs like "Speechless" or
    // "Introduction" survive.
    private val NON_SONG_DISCOVERY_TITLE_PATTERNS = listOf(
        "^\\s*skit\\b", "\\bskit\\s*[:\\-\u2013\u2014(]", "[(\\[]skit[)\\]]",
        "\\bspeech\\b", "\\bmonologue\\b", "\\bspoken word\\b",
        "\\bvoice (memo|message|note)\\b", "\\bvoicemail\\b",
        "\\binterview\\b", "\\bcommentary\\b",
        "^\\s*(intro|outro|interlude|intermission|prologue|epilogue)\\b",
        "[(\\[](intro|outro|interlude|intermission)[)\\]]",
        "\\b(intro|outro|interlude)\\s*[:\\-\u2013\u2014]"
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /**
     * Home/Unggulan is original songs only. The variant marker is
     * often only in the album name (e.g. album "... (The
     * Chainsmokers Remix)" with a clean title), so title, artist
     * and album are all checked, plus non-song album filler
     * (skit/speech/intro/outro) in the title. Explicit search
     * never uses this.
     */
    // Bare trailing markers ("Anime Opening Cover", "Song - Live")
    // only count at the end of the title itself: in the combined
    // title/artist/album text they are never at the end, and a
    // mid-title "cover"/"live" can be part of a real song name.
    private val NON_ORIGINAL_TITLE_END_PATTERNS = listOf(
        "\\bcover\\s*$", "-\\s*live\\s*$", "\\blive\\s*$"
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    fun isNonOriginalDiscoveryTrack(track: TrackEntity): Boolean {
        val text = "${track.title} ${track.artist} ${track.album}"
        return NON_ORIGINAL_DISCOVERY_PATTERNS.any { it.containsMatchIn(text) } ||
            NON_SONG_DISCOVERY_TITLE_PATTERNS.any { it.containsMatchIn(track.title) } ||
            NON_ORIGINAL_TITLE_END_PATTERNS.any {
                it.containsMatchIn(track.title.trim())
            }
    }


    /**
     * One YouTube Music home source plus the locale it must run
     * in. A non-null [chartCountry] means the official Charts
     * page for that country (ZZ global, ID Indonesia) instead of
     * a search; [fallbackQueries] are the previous search-based
     * sources, used only when the chart fails or comes back thin,
     * so the home can never go blank on a chart change.
     */
    data class TasteHomeQuery(
        val query: String,
        val globalLocale: Boolean,
        val chartCountry: String? = null,
        val fallbackQueries: List<TasteHomeQuery> = emptyList(),
        // Honest shelf label for this source ("Global Top Hits",
        // "Indonesian Hits", the Taste genre/artist itself).
        val label: String = ""
    )

    // Explicit query per curated Taste genre. Query language decides
    // what YouTube Music returns: an Indonesian-phrased query for a
    // global genre ("Pop hits terpopuler") answered with local chart
    // album tracks, including a BTS skit in Featured. Global genres
    // therefore query in English with a global locale; Indonesian
    // genres query in Indonesian. No genre falls through to a
    // generic template by accident.
    private val TASTE_GENRE_QUERIES: Map<String, TasteHomeQuery> = mapOf(
        "pop" to TasteHomeQuery("top pop hits official audio", true),
        "indonesian pop" to TasteHomeQuery("lagu pop indonesia hits terpopuler", false),
        "alternative r&b" to TasteHomeQuery("alternative r&b top hits official audio", true),
        "r&b / soul" to TasteHomeQuery("r&b soul top hits official audio", true),
        "indie / alt" to TasteHomeQuery("indie alternative top hits official audio", true),
        "rock" to TasteHomeQuery("rock top hits official audio", true),
        "metal" to TasteHomeQuery("metal top hits official audio", true),
        "hip-hop / rap" to TasteHomeQuery("hip hop rap top hits official audio", true),
        "j-pop / city pop" to TasteHomeQuery("j-pop city pop top hits official audio", true),
        "k-pop" to TasteHomeQuery("k-pop top hits official audio", true),
        "jazz / acoustic" to TasteHomeQuery("jazz acoustic top hits official audio", true),
        "blues" to TasteHomeQuery("blues top hits official audio", true),
        "electronic / edm" to TasteHomeQuery("electronic edm top hits official audio", true),
        "lo-fi chill" to TasteHomeQuery("lo-fi chill songs official audio", true),
        "dangdut" to TasteHomeQuery("lagu dangdut hits terpopuler", false),
        "koplo" to TasteHomeQuery("lagu koplo hits terpopuler", false),
        "malay pop" to TasteHomeQuery("lagu pop melayu malaysia hits terpopuler", false),
        "slow rock" to TasteHomeQuery("lagu slow rock indonesia hits terpopuler", false),
        "folk" to TasteHomeQuery("folk top hits official audio", true),
        "country" to TasteHomeQuery("country top hits official audio", true),
        "classical" to TasteHomeQuery("classical music top hits official audio", true),
        "reggae" to TasteHomeQuery("reggae top hits official audio", true),
        "latin" to TasteHomeQuery("latin top hits official audio", true),
        "anime / ost" to TasteHomeQuery("anime songs official audio", true)
    )

    private val INDONESIAN_TASTE_ARTISTS = setOf(
        "tulus", "niki", "hindia", "bernadya", "sal priadi",
        "raim laode", "denny caknan", "judika"
    )

    /**
     * The whole Taste home plan, and nothing else. Taste set means
     * only Taste queries: no Billboard/global or Indonesian filler
     * is mixed in, so Pop alone is English/global pop only and
     * Dangdut alone is Indonesian only. At most three artists and
     * three genres run, interleaved so no single pick owns the top.
     * No Taste reads the official Charts page: global trending
     * first, Indonesian chart after, each with the previous
     * search queries as fallback. The local library is never read.
     */
    fun buildTasteHomeQueries(
        favoriteGenres: List<String>,
        favoriteArtists: List<String>
    ): List<TasteHomeQuery> {
        val genres = favoriteGenres.map { it.trim() }
            .filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(3)
        val artists = favoriteArtists.map { it.trim() }
            .filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(3)
        if (genres.isEmpty() && artists.isEmpty()) {
            // No Taste: official Charts trending, global first,
            // Indonesian after. Each chart carries the previous
            // search queries as its fallback.
            return listOf(
                // Fallback queries are Songs-search originals, not
                // "global top 50" / "lagu viral": device evidence
                // 2026-12-28 showed those answering with Indian
                // trending tracks and dangdut/koplo covers.
                TasteHomeQuery(
                    "youtube music charts global", true,
                    chartCountry = "ZZ",
                    fallbackQueries = listOf(
                        TasteHomeQuery("billboard hot 100 top songs official audio", true),
                        TasteHomeQuery("top pop hits official audio", true)
                    ),
                    label = "Global Top Hits"
                ),
                TasteHomeQuery(
                    "youtube music charts indonesia", false,
                    chartCountry = "ID",
                    fallbackQueries = listOf(
                        TasteHomeQuery("lagu pop indonesia hits terpopuler official audio", false),
                        TasteHomeQuery("lagu indonesia terpopuler official audio", false)
                    ),
                    label = "Indonesian Hits"
                )
            )
        }
        val genreQueries = genres.map { genre ->
            (TASTE_GENRE_QUERIES[genre.lowercase()] ?: run {
                val lower = genre.lowercase()
                if (listOf("indonesia", "dangdut", "koplo", "melayu", "malay")
                        .any { lower.contains(it) }
                ) {
                    TasteHomeQuery("$genre hits terpopuler", false)
                } else {
                    TasteHomeQuery("$genre top hits official audio", true)
                }
            }).copy(label = genre)
        }
        val artistQueries = artists.map { artist ->
            if (artist.lowercase() in INDONESIAN_TASTE_ARTISTS) {
                TasteHomeQuery("$artist lagu hits terpopuler", false, label = artist)
            } else {
                TasteHomeQuery("$artist top songs official audio", true, label = artist)
            }
        }
        val plan = mutableListOf<TasteHomeQuery>()
        for (index in 0 until maxOf(genreQueries.size, artistQueries.size)) {
            genreQueries.getOrNull(index)?.let(plan::add)
            artistQueries.getOrNull(index)?.let(plan::add)
        }
        return plan.distinctBy { it.query.lowercase() }
    }

    fun isGenericBackgroundBeatTrack(track: TrackEntity): Boolean =
        isGenericBackgroundBeatText("${track.title} ${track.artist} ${track.album}")

    internal val KNOWN_GENRE_KEYWORDS = listOf(
        "pop", "rock", "jazz", "hip hop", "hip-hop", "rap", "r&b", "soul",
        "electronic", "edm", "dance", "house", "techno", "trance", "indie",
        "alternative", "metal", "punk", "folk", "acoustic", "classical",
        "blues", "reggae", "country", "dangdut", "koplo", "lo-fi", "lofi",
        "ambient", "soundtrack", "k-pop", "j-pop", "latin", "funk", "ballad"
    )

    private val suggestJsonAdapter by lazy { Moshi.Builder().build().adapter(Any::class.java) }

    private val INDONESIAN_MARKERS = setOf(
        "aku", "kamu", "cinta", "rindu", "hati", "ku", "kau", "yang", "dan", "untuk",
        "tak", "bukan", "jangan", "selalu", "seperti", "kenangan", "pulang", "malam",
        "senja", "lagu", "bersama", "kekasih", "janjiku", "bintang", "langit", "jiwa",
        "rasa", "pergi", "tinggal", "menunggu", "tertulis", "abadi", "sendiri", "jatuh",
        "doa", "kasih", "sayang", "bahagia", "luka", "hujan", "pagi", "kisah", "cerita",
        "seribu", "berlari", "melihat", "mengerti", "bertahan", "terbaik", "dangdut",
        "koplo", "musikindo", "dewa", "noah", "tulus", "raisa", "mahalini", "judika",
        "peterpan", "sheila", "rossa", "kangen", "pupus", "seandainya", "separuh",
        "bila", "pelangi", "laskar", "indonesia", "indonesian", "setia", "menghapus",
        "sekali", "lagi", "ada", "hilang", "gantinya", "tiada", "tidak", "bisa",
        "sudah", "belum", "pernah", "akan", "tentang", "antara", "dalam", "karena",
        "sampai", "hingga", "dengan", "tanpa", "jika", "kalau", "saat", "waktu",
        "hari", "jalan", "terakhir", "pertama", "hanya", "masih", "ingin", "cukup",
        "biar", "biarlah", "harus", "mungkin", "nanti", "dulu", "semua", "kita",
        "kami", "mereka", "dirimu", "diriku", "hatiku", "cintaku", "jiwaku", "pilu",
        "sepi", "sunyi", "mimpi", "cahaya", "bumi", "surga", "mati", "hidup",
        "nafas", "nafasku", "air", "mata", "tersenyum", "menangis", "berjanji",
        "bersamamu", "kembali", "ipang", "lazuardi", "lirik", "tembang", "lawas"
    )

    private val ENGLISH_MARKERS = setOf(
        "the", "you", "love", "heart", "my", "me", "we", "your", "with", "night",
        "dreams", "dream", "forever", "away", "still", "dont", "cant", "never",
        "always", "falling", "broken", "beautiful", "tonight", "without", "someone",
        "eyes", "remember", "yesterday", "kiss", "rain", "yellow", "clocks", "fix",
        "paradise", "every", "time", "back", "home", "world", "burn", "light",
        "shadow", "angel", "dance", "starlight", "song", "official", "english"
    )

    private val SPANISH_MARKERS = setOf(
        "amor", "corazon", "corazón", "contigo", "noche", "siempre", "besos",
        "alma", "vida", "quiero", "cancion", "canción", "bailando", "cuando",
        "estrella", "eres", "todo", "feliz", "cielo", "tiempo"
    )

    fun detectTrackLanguageHint(track: TrackEntity): OnlineStreamRepository.TrackLanguage {
        val combined = "${track.title} ${track.artist} ${track.album}"
        var hasKana = false
        var hasHangul = false
        var hasHan = false
        var hasArabic = false
        var hasDevanagari = false

        for (ch in combined) {
            when (Character.UnicodeBlock.of(ch)) {
                Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA -> hasKana = true
                Character.UnicodeBlock.HANGUL_SYLLABLES, Character.UnicodeBlock.HANGUL_JAMO, Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO -> hasHangul = true
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS -> hasHan = true
                Character.UnicodeBlock.ARABIC -> hasArabic = true
                Character.UnicodeBlock.DEVANAGARI -> hasDevanagari = true
            }
        }
        if (hasKana) return OnlineStreamRepository.TrackLanguage.JAPANESE
        if (hasHangul) return OnlineStreamRepository.TrackLanguage.KOREAN
        if (hasHan) return OnlineStreamRepository.TrackLanguage.CHINESE
        if (hasArabic) return OnlineStreamRepository.TrackLanguage.ARABIC
        if (hasDevanagari) return OnlineStreamRepository.TrackLanguage.HINDI

        val lower = combined.lowercase()
        if (isIndianOrBollywoodText(lower)) return OnlineStreamRepository.TrackLanguage.HINDI
        if (listOf("instrumental", "piano solo", "lofi beat", "karaoke").any { lower.contains(it) }) {
            return OnlineStreamRepository.TrackLanguage.INSTRUMENTAL
        }

        val cleanTokens = "${cleanRawTrackTitle(track.title)} ${cleanRawArtist(track.artist)} ${track.album}"
            .lowercase().replace("'", "").replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+""")).filter { it.length >= 2 }
        val indoScore = cleanTokens.count { it in INDONESIAN_MARKERS }
        val engScore = cleanTokens.count { it in ENGLISH_MARKERS }
        val spaScore = cleanTokens.count { it in SPANISH_MARKERS }

        val normArtist = normalizeArtistForDuplicate(track.artist)
        val matchesIndoArtist = matchesKnownArtistSet(normArtist, lower, INDO_SLOW_ROCK_ARTISTS) ||
            matchesKnownArtistSet(normArtist, lower, INDO_MODERN_POP_ARTISTS) ||
            matchesKnownArtistSet(normArtist, lower, INDO_DANGDUT_MARKERS)
        if (matchesIndoArtist && engScore < 2) {
            return OnlineStreamRepository.TrackLanguage.INDONESIAN
        }

        return when {
            indoScore > engScore && indoScore > spaScore && indoScore >= 1 -> OnlineStreamRepository.TrackLanguage.INDONESIAN
            engScore > indoScore && engScore > spaScore && engScore >= 1 -> OnlineStreamRepository.TrackLanguage.ENGLISH
            spaScore > indoScore && spaScore > engScore && spaScore >= 1 -> OnlineStreamRepository.TrackLanguage.SPANISH
            else -> OnlineStreamRepository.TrackLanguage.UNKNOWN
        }
    }

    private val INDIAN_BOLLYWOOD_MARKERS = setOf(
        "hindi", "bollywood", "punjabi", "tamil", "telugu", "bhojpuri", "marathi",
        "gujarati", "kannada", "malayalam", "bengali", "haryanvi", "desi",
        "nagpuri", "khortha", "maithili", "rajasthani", "gujrati", "odia", "assamese",
        "tseries", "zeemusic", "sonymusicindia", "saregama", "yrf", "tips",
        "arijit", "atif", "shreya", "neha kakkar", "badshah", "diljit",
        "lata mangeshkar", "kishore kumar", "sonu nigam", "udit narayan",
        "kumar sanu", "jubin nautiyal", "alka yagnik", "pritam", "a r rahman",
        "khesari", "pawan singh", "ravi singh", "indu sonali", "nirahua",
        "singh", "yadav", "sonali", "devi", "sharma", "verma", "gupta",
        "mishra", "pandey", "tiwari", "tripathi", "choudhary", "thakur", "patel",
        "jawani", "dhamaka", "bhabhi", "piya", "saiya", "saiyaan", "bewafa",
        "pyar", "pyaar", "ishq", "mohabbat", "sanam", "rabba", "tere", "meri",
        "mera", "dil", "gori", "balam", "bhakti", "bhajan", "ghazal", "qawwali",
        "aarti", "chalisa", "gana", "geet", "jhankar", "chhora", "chhori",
        "pagli", "deewana", "deewani", "mastani", "jhumka", "lehenga", "chunri",
        "tum hi ho", "kesariya", "chaleya", "apna bana le", "humdard",
        "tera ban jaunga", "pal pal dil ke paas", "kalank", "gerua", "janam",
        "india", "indian", "hindustani", "carnatic", "jiosaavn",
        "anirudh", "armaan malik", "darshan raval", "vishal mishra",
        "b praak", "guru randhawa", "harrdy sandhu", "dhvani bhanushali",
        "tulsi kumar", "palak muchhal", "sunidhi chauhan",
        "shankar mahadevan", "sid sriram", "jonita gandhi",
        "sachet tandon", "parampara thakur", "mohammed irfan",
        "speed records", "white hill music", "desi music factory",
        "shemaroo", "wave music", "vyrl originals",
        "kya hua", "kabhi jo", "zindagi", "aashiqui", "sajna", "mahiya",
        "heeriye", "tauba", "naina", "sajni", "raataan", "ve kamleya",
        // Chart artists/titles seen on the home 2026-12-28 with no
        // script or language marker in their metadata: romanized
        // Punjabi/Hindi/Tamil chart entries the old list missed.
        "karan aujla", "aujla", "satinder sartaaj", "sartaaj",
        "sai abhyankkar", "abhyankkar", "paal dabba", "banjaare",
        "ap dhillon", "dhillon", "sidhu moose wala", "moose wala",
        "shubh", "gurinder gill", "jass manak", "maninder buttar",
        "ammy virk", "parmish verma", "anuv jain", "prateek kuhad",
        "guzarish", "barsaat", "veezha", "dilruba", "ashke",
        "aeroplane paal", "tippu", "pito riba"
    )

    fun isIndianOrBollywoodText(rawText: String): Boolean {
        if (rawText.isBlank()) return false
        for (ch in rawText) {
            when (Character.UnicodeBlock.of(ch)) {
                Character.UnicodeBlock.DEVANAGARI,
                Character.UnicodeBlock.BENGALI,
                Character.UnicodeBlock.GURMUKHI,
                Character.UnicodeBlock.GUJARATI,
                Character.UnicodeBlock.TAMIL,
                Character.UnicodeBlock.TELUGU,
                Character.UnicodeBlock.KANNADA,
                Character.UnicodeBlock.MALAYALAM,
                Character.UnicodeBlock.ORIYA -> return true
            }
        }
        val lower = rawText.lowercase()
        if (listOf("t-series", "zee music", "sony music india", "tips official", "bollywood", "hindi song", "punjabi song", "lyrical: ", "full video song").any { lower.contains(it) }) {
            return true
        }
        val tokens = tokenizeForMatch(lower)
        if (tokens.any { it in INDIAN_BOLLYWOOD_MARKERS }) return true
        return INDIAN_BOLLYWOOD_MARKERS.any { marker -> marker.contains(' ') && lower.contains(marker) }
    }

    fun isIndianOrBollywoodQuery(query: String): Boolean = isIndianOrBollywoodText(query)

    fun isIndianOrBollywoodTrack(track: TrackEntity): Boolean {
        val lang = detectTrackLanguageHint(track)
        if (lang == OnlineStreamRepository.TrackLanguage.HINDI) return true
        return isIndianOrBollywoodText(
            "${track.title} ${track.artist} ${track.album} ${track.folderName}"
        )
    }

    /**
     * Hard ban for home shelves and every recommendation queue
     * (official radio, same-genre radio, Smart Shuffle). Indian
     * songs stay available only through explicit search, which
     * never calls this. JioSaavn counts as Indian catalog here:
     * romanized Hindi titles from it often carry no marker the
     * text check could catch.
     */
    fun isBannedIndianDiscoveryTrack(track: TrackEntity): Boolean =
        OnlinePlatform.fromTrack(track) == OnlinePlatform.JIOSAAVN ||
            isIndianOrBollywoodTrack(track)

    private val RELEASE_YEAR_REGEX = Regex("""\b(19[5-9]\d|20[0-2]\d)\b""")

    fun extractReleaseYear(vararg texts: String): Int? {
        for (raw in texts) {
            if (raw.isBlank()) continue
            val match = RELEASE_YEAR_REGEX.find(raw)
            val year = match?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (year != null && year in 1950..2027) return year
        }
        return null
    }

    fun releaseYearProximityScore(seedYear: Int?, candidateYear: Int?): Double {
        if (seedYear == null || candidateYear == null) return 0.0
        val diff = abs(seedYear - candidateYear)
        return when {
            diff <= 3 -> 2.6
            diff <= 6 -> 1.8
            diff <= 10 -> 0.9
            diff <= 15 -> 0.2
            diff <= 20 -> -0.6
            else -> -1.4
        }
    }

    fun normalizeTitleForDuplicate(raw: String): String {
        return cleanRawTrackTitle(raw)
            .lowercase()
            .replace(Regex("""\b(?:feat|ft|featuring)\.?\s+[^()\[\]\-–—|]+"""), " ")
            .replace(Regex("""\b(?:official|video|klip|klipnya|lyric|lyrics|lirik|audio|mv|hd|hq|4k|uhd|live|acoustic|akustik|unplugged|remastered|remaster|remix|koplo|slowed|reverb|nightcore|radio|edit|extended|original|mix|karaoke|cover|instrumental|full|song|clip|music|version|ver|topic|single|session)\b"""), " ")
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun normalizeArtistForDuplicate(raw: String): String {
        return cleanRawArtist(raw)
            .lowercase()
            .replace(Regex("""\b(?:official|channel|music|vevo|topic|records|entertainment)\b"""), " ")
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    internal fun matchesKnownArtistSet(
        normArtist: String,
        combinedLower: String,
        markers: Set<String>
    ): Boolean {
        if (markers.isEmpty()) return false
        val artistTokens = if (normArtist.isNotBlank()) " $normArtist " else ""
        val cleanCombined = " ${combinedLower.replace(Regex("""[^\p{L}\p{N}\s]"""), " ").replace(Regex("""\s+"""), " ").trim()} "
        return markers.any { rawMarker ->
            val marker = rawMarker.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
            if (marker.length < 2) false
            else if (marker.contains(' ')) artistTokens.contains(" $marker ") || cleanCombined.contains(" $marker ")
            else artistTokens.contains(" $marker ") || cleanCombined.contains(" $marker ")
        }
    }

    // 2000s Indonesian alternative / slow-rock bands. Ipang belongs
    // here, not with 90s tembang kenangan: recommending Nike Ardilla
    // era oldies after "Sekali Lagi" is the wrong radio.
    private val INDO_MODERN_SLOW_ROCK_ARTISTS = setOf(
        "ipang", "ipang lazuardi", "bip", "kotak", "drive", "d'masiv", "dmasiv",
        "nidji", "letto", "seventeen", "st12", "wali", "repvblik", "armada",
        "govinda", "flanella", "utopia", "caffein", "j-rocks", "ungu", "padi",
        "sheila on 7", "dewa", "dewa 19", "peterpan", "noah", "cokelat", "gigi",
        "naff", "radja", "ada band", "element", "kerispatih", "kangen band",
        "samsons", "vierra", "last child", "for revenge", "stand here alone",
        "hyndia", "wings band", "d bagindas", "bagindas", "hijau daun",
        "killing me inside", "vagetoz", "sindentosca", "bondan prakoso",
        "superman is dead", "endank soekamti", "pas band", "kla project",
        "ari lasso", "once mekel", "marcello tahitoe", "ello", "cakra khan",
        "virgoun", "anji", "judika", "andmesh"
    )

    private val INDO_CLASSIC_SLOW_ROCK_ARTISTS = setOf(
        "nike ardilla", "inka christie", "poppy mercury", "sultan", "stinky",
        "power slaves", "god bless", "grass rock", "mahadewa", "the rock",
        "t.r.i.a.d", "base jam", "chrisye", "jamrud", "iwan fals", "slank",
        "boomerang", "deddy dores", "nicky astria", "amy search", "exists",
        "iklim", "slam", "spoon", "may", "wings", "ebiet g ade",
        "tommy j pisa", "betharia sonata", "broery marantika", "glenn fredly",
        "rossa", "bcl", "krisdayanti"
    )

    internal val INDO_SLOW_ROCK_ARTISTS =
        INDO_MODERN_SLOW_ROCK_ARTISTS + INDO_CLASSIC_SLOW_ROCK_ARTISTS

    private val HIPHOP_RNB_ARTISTS = setOf(
        "kendrick lamar", "sza", "drake", "the weeknd", "travis scott",
        "post malone", "eminem", "jay-z", "kanye west", "ye", "j cole",
        "childish gambino", "frank ocean", "daniel caesar", "brent faiyaz",
        "don toliver", "chase atlantic", "partynextdoor", "summer walker",
        "h.e.r", "giveon", "khalid", "doja cat", "nicki minaj", "cardi b",
        "megan thee stallion", "lil nas x", "jack harlow", "21 savage",
        "future", "metro boomin", "tyler the creator", "asap rocky",
        "logic", "nf", "macklemore", "wiz khalifa",
        "usher", "chris brown", "trey songz", "ne-yo", "alicia keys",
        "beyonce", "rihanna", "tinashe", "jhene aiko", "kehlani",
        "rich brian", "niko", "warren hue", "saykoji", "iye", "ramengvrl"
    )

    private val INDO_DANGDUT_MARKERS = setOf(
        "dangdut", "koplo", "campursari", "denny caknan", "happy asmara",
        "rhoma irama", "rita sugiarto", "via vallen", "nella kharisma",
        "evie tamala", "mansyur s", "meggy z", "iyeth bustami", "lesti"
    )

    private val INDO_MODERN_POP_ARTISTS = setOf(
        "tulus", "mahalini", "raisa", "isyana", "lyodra", "tiara andini",
        "ziva magnolya", "fabio asher", "rizky febian", "hindia", "feast",
        "nadin amizah", "pamungkas", "kunto aji", "juicy luicy", "bernadya",
        "yura yunita", "fiersa besari", "ardhito pramono", "sal priadi",
        "for revenge", "last child", "virgoun", "budi doremi", "anji"
    )

    fun detectGenreAndEraProfile(track: TrackEntity): GenreEraProfile {
        val combined = "${track.title} ${track.artist} ${track.album}".lowercase()
        val normArtist = normalizeArtistForDuplicate(track.artist)
        val lang = detectTrackLanguageHint(track)

        if (matchesKnownArtistSet(normArtist, combined, INDO_DANGDUT_MARKERS)) {
            return GenreEraProfile(
                genreLabel = "Dangdut Koplo",
                eraLabel = "Indonesia",
                searchKeywords = listOf("lagu dangdut populer indonesia", "dangdut klasik terbaik")
            )
        }
        if (matchesKnownArtistSet(normArtist, combined, INDO_MODERN_SLOW_ROCK_ARTISTS)) {
            return GenreEraProfile(
                genreLabel = "Indonesian Alternative Slow Rock",
                eraLabel = "2000s",
                searchKeywords = listOf(
                    "lagu slow rock indonesia 2000an populer official audio",
                    "band indonesia 2000an lagu hits official audio",
                    "lagu rock alternatif indonesia terpopuler official audio",
                    "slow rock indonesia terbaik official audio"
                )
            )
        }
        if (matchesKnownArtistSet(normArtist, combined, INDO_CLASSIC_SLOW_ROCK_ARTISTS) ||
            combined.contains("slow rock") || combined.contains("lawas") ||
            combined.contains("90an") || combined.contains("nostalgia") ||
            combined.contains("tembang kenangan")
        ) {
            return GenreEraProfile(
                genreLabel = "Indonesian Slow Rock",
                eraLabel = "90s Classics",
                searchKeywords = listOf(
                    "lagu slow rock indonesia populer 90an official audio",
                    "tembang kenangan slow rock indonesia terbaik official audio",
                    "lagu rock indonesia 90an terpopuler official audio"
                )
            )
        }
        if (matchesKnownArtistSet(normArtist, combined, HIPHOP_RNB_ARTISTS) ||
            listOf("hip hop", "hip-hop", "r&b", "rnb", "rap ").any { combined.contains(it) }
        ) {
            return GenreEraProfile(
                genreLabel = "Hip-Hop / Alternative R&B",
                eraLabel = "Modern",
                searchKeywords = listOf(
                    "hip hop r&b hits official audio",
                    "alternative rnb popular songs official audio",
                    "best hip hop songs official audio",
                    "r&b hits official audio"
                )
            )
        }
        if (matchesKnownArtistSet(normArtist, combined, INDO_MODERN_POP_ARTISTS) ||
            lang == OnlineStreamRepository.TrackLanguage.INDONESIAN
        ) {
            return GenreEraProfile(
                genreLabel = "Indonesian Pop",
                eraLabel = "Modern",
                searchKeywords = listOf("lagu pop indonesia terbaru terpopuler", "musik pop indonesia hits")
            )
        }
        if (listOf("rock", "metal", "grunge", "punk", "alternative", "queen", "scorpions", "bon jovi", "nirvana", "coldplay", "oasis", "linkin park").any { combined.contains(it) }) {
            return GenreEraProfile(
                genreLabel = "Rock / Alternative",
                eraLabel = "Classic & Modern",
                searchKeywords = listOf("classic rock greatest hits official audio")
            )
        }
        return GenreEraProfile(
            genreLabel = KNOWN_GENRE_KEYWORDS.firstOrNull { combined.contains(it) }.orEmpty(),
            eraLabel = "",
            searchKeywords = emptyList()
        )
    }

    internal fun extractCoreTrackTitles(track: TrackEntity): Set<String> =
        extractCoreTrackTitles(track, MetadataParser.parse(track))

    internal fun extractCoreTrackTitles(
        track: TrackEntity,
        parsed: ParsedTrackMetadata
    ): Set<String> = buildSet {
        val trueTitleLower = parsed.trueTitle.lowercase().trim()
        if (trueTitleLower.isNotBlank()) add(trueTitleLower)
        val trueNorm = MetadataParser.normalize(parsed.trueTitle)
        if (trueNorm.isNotBlank()) add(trueNorm)

        val cleaned = cleanRawTrackTitle(track.title).lowercase().trim()
        if (cleaned.isNotBlank()) add(cleaned)
        val normDup = normalizeTitleForDuplicate(track.title)
        if (normDup.isNotBlank()) add(normDup)
        buildCleanSearchCandidates(track.title, track.artist).forEach { (_, extractedTitle) ->
            val norm = extractedTitle.lowercase().trim()
            if (norm.isNotBlank()) add(norm)
            val dup = normalizeTitleForDuplicate(extractedTitle)
            if (dup.isNotBlank()) add(dup)
        }
        val normArtist = parsed.trueArtist.lowercase().trim()
        if (normArtist.length >= 2 && cleaned.startsWith("$normArtist ")) {
            cleaned.removePrefix(normArtist).trim(' ', '-', '–', '—', ':').takeIf { it.isNotBlank() }?.let(::add)
        }
    }

    private fun isDistinctiveSongTitle(normTitle: String): Boolean {
        if (normTitle.isBlank()) return false
        val words = normTitle.split(' ').filter { it.isNotBlank() }
        return (words.size >= 2 && normTitle.length >= 6) || normTitle.length >= 7
    }

    fun isSameCoreSong(a: TrackEntity, b: TrackEntity): Boolean =
        isSameCoreSong(DedupInfo(a), DedupInfo(b))

    fun filterOnlineSearchResults(
        tracks: List<TrackEntity>,
        playlists: List<OnlinePlaylistSuggestion>,
        filter: OnlineSearchFilter,
        selectedPlatform: OnlinePlatform?,
        downloadedIds: Set<String>
    ): Pair<List<TrackEntity>, List<OnlinePlaylistSuggestion>> {
        val platformTracks = if (selectedPlatform == null) tracks else tracks.filter { OnlinePlatform.fromTrack(it) == selectedPlatform }
        val platformPlaylists = if (selectedPlatform == null) playlists else playlists.filter { it.platform == selectedPlatform }
        return when (filter) {
            OnlineSearchFilter.ALL -> platformTracks to platformPlaylists
            OnlineSearchFilter.TRACKS_ONLY -> platformTracks to emptyList()
            OnlineSearchFilter.PLAYLISTS_ONLY -> emptyList<TrackEntity>() to platformPlaylists
            OnlineSearchFilter.HIRES_LOSSLESS -> platformTracks.filter { it.isHiRes || it.isLossless } to emptyList()
            OnlineSearchFilter.DOWNLOADED -> platformTracks.filter { it.stableId in downloadedIds } to emptyList()
        }
    }

    fun filterSameGenreCandidates(
        candidates: List<TrackEntity>,
        finishedTrack: TrackEntity,
        recentlyPlayedStableIds: Set<String>
    ): List<TrackEntity> = filterSameGenreAndLanguageCandidates(
        candidates = candidates,
        finishedTrack = finishedTrack,
        recentlyPlayedStableIds = recentlyPlayedStableIds,
        recentlyPlayedCoreTitles = emptySet(),
        expectedLanguage = OnlineStreamRepository.TrackLanguage.UNKNOWN
    )

    fun filterSameGenreAndLanguageCandidates(
        candidates: List<TrackEntity>,
        finishedTrack: TrackEntity,
        recentlyPlayedStableIds: Set<String>,
        recentlyPlayedCoreTitles: Set<String> = emptySet(),
        expectedLanguage: OnlineStreamRepository.TrackLanguage = OnlineStreamRepository.TrackLanguage.UNKNOWN,
        recentlyPlayedTracks: List<TrackEntity> = emptyList(),
        allowIndianBollywood: Boolean = false,
        excludedIdentityKeys: Set<String> = emptySet(),
        rejectedArtists: Set<String> = emptySet(),
        rejectedGenres: Set<String> = emptySet()
    ): List<TrackEntity> {
        val recentWindow = (recentlyPlayedTracks.take(20) + finishedTrack).distinctBy { it.stableId }
        val refCoreTitles = buildSet {
            addAll(extractCoreTrackTitles(finishedTrack))
            addAll(recentlyPlayedCoreTitles)
            recentWindow.forEach { addAll(extractCoreTrackTitles(it)) }
        }
        val refStableIds = recentlyPlayedStableIds + recentWindow.map { it.stableId }
        val refIdentityKeys = buildSet {
            addAll(excludedIdentityKeys)
            recentWindow.forEach { trueIdentityKeyOrNull(it)?.let(::add) }
        }

        val INDO_LABEL_HINTS = listOf(
            "aquarius", "musica", "nagaswara", "trinity", "emotion", "sony music indonesia",
            "warner music indonesia", "universal music indonesia", "hp music", "pelangi",
            "slow rock", "tembang", "kenangan", "lagu", "musik", "indo", "indonesia", "90an", "2000an"
        )
        val anchorProfile = detectGenreAndEraProfile(finishedTrack)
        val anchorTextLower = "${finishedTrack.title} ${finishedTrack.artist} ${finishedTrack.album}".lowercase()
        val anchorIsKids = isChildrensOrNoveltyTrack(finishedTrack)
        val anchorWantsBeat = listOf(
            "lofi", "lo-fi", "chillhop", "jazzhop", "type beat", "instrumental beat",
            "background music", "study music", "sleep music"
        ).any { anchorTextLower.contains(it) }
        val anchorIsIndoSlowRock = anchorProfile.genreLabel.contains("Slow Rock", ignoreCase = true)
        val anchorIsHipHopRnb = anchorProfile.genreLabel.contains("Hip-Hop", ignoreCase = true)
        val anchorIsDangdut = anchorProfile.genreLabel.contains("Dangdut", ignoreCase = true)
        val filtered = candidates.filter { cand ->
            val candParsed = MetadataParser.parse(cand)
            val candIdKey = trueIdentityKeyOrNull(cand)
            val candArtistNorm = MetadataParser.normalize(candParsed.trueArtist)
            val candTextLower = "${cand.title} ${cand.artist} ${cand.album}".lowercase()
            val candCoreTitles = extractCoreTrackTitles(cand)
            val candLang = detectTrackLanguageHint(cand)
            val candPlatform = OnlinePlatform.fromTrack(cand)
            // JioSaavn is an Indian catalog: recommendation paths
            // never take it. Explicit search still can.
            val blockSaavnForNonIndian = candPlatform == OnlinePlatform.JIOSAAVN
            val languageCompatible = when {
                expectedLanguage == OnlineStreamRepository.TrackLanguage.UNKNOWN -> true
                candLang == expectedLanguage -> true
                candLang == OnlineStreamRepository.TrackLanguage.UNKNOWN && expectedLanguage == OnlineStreamRepository.TrackLanguage.INDONESIAN -> {
                    // Do NOT blindly allow UNKNOWN-language songs from foreign catalogs (e.g. JioSaavn Bhojpuri)
                    !blockSaavnForNonIndian && (
                        candPlatform == OnlinePlatform.YOUTUBE ||
                            INDO_LABEL_HINTS.any { candTextLower.contains(it) } ||
                            matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_SLOW_ROCK_ARTISTS) ||
                            matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_MODERN_POP_ARTISTS)
                        )
                }
                candLang == OnlineStreamRepository.TrackLanguage.UNKNOWN -> true
                else -> false
            }
            val bollywoodAllowed = !isBannedIndianDiscoveryTrack(cand)
            val duplicateOfRecent = recentWindow.any { isSameCoreSong(it, cand) }
            val rejectedMatch = (candIdKey != null && candIdKey in refIdentityKeys) ||
                (candArtistNorm.isNotBlank() && candArtistNorm in rejectedArtists) ||
                (rejectedGenres.isNotEmpty() && rejectedGenres.any { candTextLower.contains(it) })

            val kidsAllowed = anchorIsKids || !isChildrensOrNoveltyTrack(cand)
            val beatAllowed = anchorWantsBeat || !isGenericBackgroundBeatTrack(cand)
            if (isUnoriginalVersion(cand, finishedTrack)) return@filter false
            val genreCompatible = when {
                anchorIsIndoSlowRock ->
                    matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_SLOW_ROCK_ARTISTS) ||
                        listOf(
                            "slow rock", "rock indonesia", "band indonesia",
                            "rock alternatif", "alternative rock indonesia"
                        ).any { candTextLower.contains(it) } ||
                        (
                            candLang == OnlineStreamRepository.TrackLanguage.INDONESIAN &&
                                !matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_MODERN_POP_ARTISTS) &&
                                INDO_LABEL_HINTS.any { candTextLower.contains(it) } &&
                                computeOriginalityScore(cand, "") >= 110
                            )
                anchorIsHipHopRnb ->
                    matchesKnownArtistSet(candArtistNorm, candTextLower, HIPHOP_RNB_ARTISTS) ||
                        listOf("hip hop", "hip-hop", "r&b", "rnb", " rap ").any {
                            " $candTextLower ".contains(it)
                        } ||
                        (
                            candLang == OnlineStreamRepository.TrackLanguage.ENGLISH &&
                                computeOriginalityScore(cand, "") >= 130
                            )
                anchorIsDangdut ->
                    matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_DANGDUT_MARKERS) ||
                        listOf("dangdut", "koplo", "campursari").any { candTextLower.contains(it) }
                else -> true
            }

            bollywoodAllowed &&
                kidsAllowed &&
                beatAllowed &&
                genreCompatible &&
                !blockSaavnForNonIndian &&
                !rejectedMatch &&
                cand.stableId !in refStableIds &&
                !duplicateOfRecent &&
                candCoreTitles.isNotEmpty() &&
                candCoreTitles.none { it in refCoreTitles } &&
                languageCompatible &&
                (cand.durationMs == 0L || cand.durationMs in 45_000L..660_000L)
        }
        val deduped = deduplicateCrossPlatformForQueue(filtered)
        return if (expectedLanguage == OnlineStreamRepository.TrackLanguage.UNKNOWN) deduped
        else deduped.sortedByDescending { if (detectTrackLanguageHint(it) == expectedLanguage) 1 else 0 }
    }

    fun computeHypeQualityScore(track: TrackEntity): Double {
        val lower = "${track.title} ${track.artist} ${track.album}".lowercase()
        var score = if (OnlinePlatform.fromTrack(track) == OnlinePlatform.YOUTUBE) 0.5 else 0.15
        if (listOf("official", "topic", "vevo", "records", "music", "audio").any { lower.contains(it) }) {
            score += 0.65
        }
        if (track.isHiRes) score += 0.45
        else if (track.isLossless) score += 0.30
        else if (track.bitrateKbps >= 256) score += 0.20
        if (listOf("cover", "karaoke", "slowed", "reverb", "nightcore", "8d", "tutorial", "reaction").any { lower.contains(it) }) {
            score -= 1.2
        }
        if (isChildrensOrNoveltyTrack(track)) score -= 5.0
        if (isGenericBackgroundBeatTrack(track)) score -= 3.0
        return score
    }

    private val UNWANTED_SMART_SHUFFLE_TAGS = listOf(
        "slowed", "reverb", "nightcore", "8d audio", "karaoke", "sped up",
        "chipmunk", "reaction", "tutorial", "full album", "mashup",
        "megamix", "1 hour", "breakbeat", "koplo remix", "dj remix"
    )

    fun isAcceptableAiSearchMatch(
        recTitle: String,
        recArtist: String,
        candidate: TrackEntity,
        anchorTrack: TrackEntity
    ): Boolean {
        val cleanRecTitle = cleanRawTrackTitle(recTitle).lowercase().trim()
        val cleanCandTitle = cleanRawTrackTitle(candidate.title).lowercase().trim()
        if (cleanRecTitle.isBlank() || cleanCandTitle.isBlank()) return false

        val anchorLower = "${anchorTrack.title} $recTitle".lowercase()
        val candLower = "${candidate.title} ${candidate.album}".lowercase()
        if (UNWANTED_SMART_SHUFFLE_TAGS.any { candLower.contains(it) && !anchorLower.contains(it) }) return false

        val titleOverlap = tokenOverlapScore(tokenizeForMatch(cleanRecTitle), tokenizeForMatch(cleanCandTitle))
        val titleSubstringMatch = (cleanRecTitle.length >= 4 && cleanCandTitle.contains(cleanRecTitle)) ||
            (cleanCandTitle.length >= 4 && cleanRecTitle.contains(cleanCandTitle))
        if (titleOverlap < 0.50 && !titleSubstringMatch) return false

        val recArtistTokens = tokenizeForMatch(cleanRawArtist(recArtist).lowercase().trim())
        if (recArtistTokens.isNotEmpty() && titleOverlap < 0.85) {
            val candCombinedTokens = tokenizeForMatch("${candidate.artist} ${candidate.title}")
            if (tokenOverlapScore(recArtistTokens, candCombinedTokens) < 0.34) return false
        }
        return true
    }

    fun parseYouTubeSuggestResponse(rawBody: String): List<String> {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank()) return emptyList()
        val jsonText = if (trimmed.startsWith("[")) trimmed else {
            val start = trimmed.indexOf('[')
            val end = trimmed.lastIndexOf(']')
            if (start in 0 until end) trimmed.substring(start, end + 1) else return emptyList()
        }
        return runCatching {
            val root = suggestJsonAdapter.fromJson(jsonText) as? List<*> ?: return@runCatching emptyList()
            val arr = root.getOrNull(1) as? List<*> ?: return@runCatching emptyList()
            buildList {
                for (item in arr) {
                    val text = when (item) {
                        is String -> item
                        is List<*> -> (item.firstOrNull() as? String).orEmpty()
                        else -> ""
                    }.trim()
                    if (text.isNotBlank()) add(unescapeHtmlEntities(text))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun parseJioSaavnSuggestResponse(rawBody: String): List<String> {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank()) return emptyList()
        return runCatching {
            val root = suggestJsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching emptyList()
            val out = mutableListOf<String>()
            ((root["songs"] as? Map<*, *>)?.get("data") as? List<*>)?.take(5)?.forEach { item ->
                val s = item as? Map<*, *> ?: return@forEach
                val title = unescapeHtmlEntities((s["title"] as? String).orEmpty().trim())
                val singers = unescapeHtmlEntities(((s["more_info"] as? Map<*, *>)?.get("primary_artists") as? String).orEmpty().trim())
                if (title.isNotBlank()) out.add(if (singers.isNotBlank()) "$title - $singers" else title)
            }
            ((root["topquery"] as? Map<*, *>)?.get("data") as? List<*>)?.take(3)?.forEach { item ->
                val q = item as? Map<*, *> ?: return@forEach
                val title = unescapeHtmlEntities((q["title"] as? String).orEmpty().trim())
                if (title.isNotBlank()) out.add(title)
            }
            out
        }.getOrDefault(emptyList())
    }

    fun parseItunesSuggestResponse(rawBody: String): List<String> {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank()) return emptyList()
        return runCatching {
            val root = suggestJsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching emptyList()
            val results = root["results"] as? List<*> ?: return@runCatching emptyList()
            buildList {
                for (item in results.take(5)) {
                    val obj = item as? Map<*, *> ?: continue
                    val track = (obj["trackName"] as? String).orEmpty().trim()
                    val artist = (obj["artistName"] as? String).orEmpty().trim()
                    if (track.isNotBlank()) add(if (artist.isNotBlank()) "$track - $artist" else track)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun mergeUniqueSuggestions(prefix: String, vararg lists: List<String>, limit: Int = 7): List<String> {
        val seen = HashSet<String>()
        val merged = mutableListOf<String>()
        val cleanPrefix = prefix.trim().lowercase()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (idx in 0 until maxLen) {
            for (list in lists) {
                if (idx < list.size) {
                    val item = list[idx].trim().replace(Regex("""\s+"""), " ")
                    val key = item.lowercase()
                    if (item.isNotBlank() && key != cleanPrefix && seen.add(key)) {
                        merged.add(item)
                        if (merged.size >= limit) return merged
                    }
                }
            }
        }
        return merged
    }
}
