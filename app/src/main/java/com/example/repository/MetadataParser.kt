package com.example.repository

import com.example.data.local.TrackEntity

data class ParsedTrackMetadata(
    val trueTitle: String,
    val trueArtist: String,
    val normalizedIdentityKey: String,
    val artistWasDerived: Boolean = false,
    val uploaderIgnored: Boolean = false
)

object MetadataParser {

    private val PLACEHOLDER_ARTISTS = setOf(
        "artis tidak diketahui",
        "unknown artist",
        "artis online",
        "artis ccmixter",
        "koleksi pilihan",
        "various artists",
        "unknown",
        "bandcamp artist",
        "internet archive",
        "youtube",
        "soundcloud",
        "audius"
    )

    private val GENERIC_UPLOADER_KEYWORDS = setOf(
        "lirik", "lyrics", "lyric", "musik", "music", "musikindo", "lagu",
        "channel", "hits", "indo", "archive", "collection", "record", "records",
        "entertainment", "studio", "tv", "radio", "cover", "karaoke",
        "official", "vevo", "visualizer", "playlist", "compilation"
    )

    private val NOISE_PARENS_REGEX = Regex(
        """\s*\([^)]*(?:official|audio|video|klip|lirik|lyric|lyrics|hd|4k|uhd|hq|full\s*album|remaster|visualizer|mv|live|version|radio\s*edit|cover|feat\.?|ft\.?)[^)]*\)""",
        RegexOption.IGNORE_CASE
    )
    private val SQUARE_BRACKETS_REGEX = Regex("""\s*\[[^]]*]""")
    private val TRAILING_NOISE_SEGMENT_REGEX = Regex(
        """\s*(?:\||//)\s*(?:official(?:\s+music)?\s+video|official\s+audio|official\s+lyric(?:s)?(?:\s+video)?|official\s+mv|video\s*klip|full\s*album|lirik(?:\s+lagu)?|lyrics?|audio|hd|4k|uhd|hq|mv|visualizer|live).*$""",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_NOISE_WORDS_REGEX = Regex(
        """(?:\s+[-–—]\s*|\s+)(?:official\s+music\s+video|official\s+video|official\s+audio|official\s+mv|video\s*klip|full\s*album|lirik\s+lagu|lyrics\s+video|lyric\s+video|4k\s*uhd|hd\s*4k|hd|4k|hq|uhd)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val STANDALONE_NOISE_TAG_REGEX = Regex(
        """\b(?:video\s*klip|full\s*album|official\s+video|official\s+audio|official\s+music\s+video|4k|uhd|hq|hd)\b""",
        RegexOption.IGNORE_CASE
    )
    private val FEAT_TAIL_REGEX = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private val ARTIST_COLLAB_TAIL_REGEX = Regex("""\s+(?:feat\.?|ft\.?|featuring|x|&|,)\s+.*$""", RegexOption.IGNORE_CASE)
    private val SEPARATOR_SPLIT_REGEX = Regex("""^(.+?)\s+(?:-|–|—|\||//)\s+(.+)$""")
    private val FILE_EXT_REGEX = Regex("""\.(mp3|flac|wav|m4a|ogg|aac|opus)$""", RegexOption.IGNORE_CASE)
    private val TRACK_NUMBER_PREFIX_REGEX = Regex("""^\d{1,3}\s*[.\-_)]\s+""")
    private val OST_TAIL_REGEX = Regex("""\s+OST\.?\s+.*$""", RegexOption.IGNORE_CASE)
    private val TOPIC_SUFFIX_REGEX = Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE)

    fun isTopicChannel(uploader: String): Boolean =
        TOPIC_SUFFIX_REGEX.containsMatchIn(uploader.trim())

    fun isGenericUploader(rawUploader: String): Boolean {
        val trimmed = rawUploader.trim()
        if (trimmed.isBlank()) return true
        if (isTopicChannel(trimmed)) {
            val base = trimmed.replace(TOPIC_SUFFIX_REGEX, "").trim()
            return base.isBlank() || base.lowercase() in PLACEHOLDER_ARTISTS
        }
        val lower = trimmed.lowercase()
        if (lower in PLACEHOLDER_ARTISTS) return true

        val tokens = lower.replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return true
        return tokens.any { token ->
            token in GENERIC_UPLOADER_KEYWORDS ||
                GENERIC_UPLOADER_KEYWORDS.any { kw ->
                    kw.length >= 4 && token.contains(kw)
                }
        }
    }

    fun cleanUploaderArtist(rawUploader: String): String {
        val trimmed = rawUploader.trim()
        if (trimmed.isBlank()) return ""
        if (isTopicChannel(trimmed)) {
            val topicArtist = trimmed.replace(TOPIC_SUFFIX_REGEX, "")
                .replace(Regex("""\s+"""), " ")
                .trim()
            return if (topicArtist.lowercase() in PLACEHOLDER_ARTISTS) "" else topicArtist
        }
        if (isGenericUploader(trimmed)) return ""
        return trimmed
            .replace(ARTIST_COLLAB_TAIL_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun cleanRawTitle(rawTitle: String): String {
        if (rawTitle.isBlank()) return ""
        var cleaned = rawTitle
            .replace(FILE_EXT_REGEX, "")
            .replace(TRACK_NUMBER_PREFIX_REGEX, "")
            .replace(SQUARE_BRACKETS_REGEX, "")
            .replace(TRAILING_NOISE_SEGMENT_REGEX, "")
            .replace(OST_TAIL_REGEX, "")
            .replace(NOISE_PARENS_REGEX, "")
            .replace(FEAT_TAIL_REGEX, "")
            .replace(Regex("""\s*\([^)]*\)"""), "")
            .replace('_', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()

        // Strip trailing noise tags (may appear stacked, e.g. "... Official Audio HD")
        repeat(2) {
            cleaned = cleaned.replace(TRAILING_NOISE_WORDS_REGEX, "").trim()
        }
        if (cleaned.isNotBlank()) {
            val withoutInlineTags = cleaned.replace(STANDALONE_NOISE_TAG_REGEX, " ")
                .replace(Regex("""\s+"""), " ")
                .trim(' ', '-', '–', '—', '|', '/', ',')
            if (withoutInlineTags.isNotBlank()) {
                cleaned = withoutInlineTags
            }
        }
        return cleaned.ifBlank { rawTitle.trim() }
    }

    fun parse(rawTitle: String, rawArtist: String): ParsedTrackMetadata {
        val cleanedTitle = cleanRawTitle(rawTitle)
        val uploaderIsTopic = isTopicChannel(rawArtist)
        val uploaderIgnored = !uploaderIsTopic && isGenericUploader(rawArtist)
        val validUploaderArtist = cleanUploaderArtist(rawArtist)

        val splitMatch = SEPARATOR_SPLIT_REGEX.find(cleanedTitle)
        if (splitMatch != null) {
            val leftRaw = splitMatch.groupValues[1].trim()
            val rightRaw = splitMatch.groupValues[2].trim()
            if (leftRaw.isNotBlank() && rightRaw.isNotBlank()) {
                val leftNorm = normalize(leftRaw)
                val rightNorm = normalize(rightRaw)
                val uploaderNorm = normalize(validUploaderArtist)

                val uploaderMatchesRight = uploaderNorm.isNotBlank() &&
                    (rightNorm == uploaderNorm || rightNorm.contains(uploaderNorm) || uploaderNorm.contains(rightNorm)) &&
                    leftNorm != uploaderNorm

                val resolvedArtist: String
                val resolvedTitle: String
                if (uploaderMatchesRight) {
                    resolvedArtist = validUploaderArtist.ifBlank { rightRaw }
                    resolvedTitle = cleanRawTitle(leftRaw)
                } else {
                    val leftIsGenericWord = isGenericUploader(leftRaw) && !isLikelyRealBandName(leftRaw)
                    if (!leftIsGenericWord) {
                        resolvedArtist = leftRaw
                            .replace(ARTIST_COLLAB_TAIL_REGEX, "")
                            .replace(Regex("""\s+"""), " ")
                            .trim()
                        resolvedTitle = cleanRawTitle(rightRaw)
                    } else {
                        resolvedArtist = validUploaderArtist
                        resolvedTitle = cleanedTitle
                    }
                }

                val key = buildIdentityKey(resolvedArtist, resolvedTitle)
                return ParsedTrackMetadata(
                    trueTitle = resolvedTitle.ifBlank { cleanedTitle },
                    trueArtist = resolvedArtist,
                    normalizedIdentityKey = key,
                    artistWasDerived = resolvedArtist.isNotBlank(),
                    uploaderIgnored = uploaderIgnored
                )
            }
        }

        val finalArtist = validUploaderArtist
        return ParsedTrackMetadata(
            trueTitle = cleanedTitle,
            trueArtist = finalArtist,
            normalizedIdentityKey = buildIdentityKey(finalArtist, cleanedTitle),
            artistWasDerived = false,
            uploaderIgnored = uploaderIgnored
        )
    }

    fun parse(track: TrackEntity): ParsedTrackMetadata = parse(track.title, track.artist)

    fun displayTitle(track: TrackEntity): String =
        parse(track).trueTitle.ifBlank { track.title.trim() }

    fun displayArtist(track: TrackEntity): String {
        val parsed = parse(track)
        if (parsed.trueArtist.isNotBlank()) return parsed.trueArtist
        val raw = track.artist.trim()
        return if (raw.isBlank() || parsed.uploaderIgnored || raw.lowercase() in PLACEHOLDER_ARTISTS) {
            if (track.isOnlineStream) track.album.takeIf { it.isNotBlank() } ?: "Artis Online"
            else "Artis Tidak Diketahui"
        } else {
            raw
        }
    }

    fun normalize(value: String): String {
        return value
            .lowercase()
            .replace(Regex("""\b(?:official|video|lyric|lyrics|lirik|audio|mv|hd|hq|4k|uhd|live|acoustic|remastered|remaster|full|song|clip|music|version|topic|klip|album)\b"""), " ")
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun buildIdentityKey(trueArtist: String, trueTitle: String): String =
        "${normalize(trueArtist)}_${normalize(trueTitle)}"

    private fun isLikelyRealBandName(candidate: String): Boolean {
        val tokens = candidate.lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
        // Keep bands like "Dewa 19", "Ungu", "Slank", "Tulus", "Sheila On 7" unless exclusively uploader noise
        val strictUploaderOnly = setOf("lirik", "lyrics", "channel", "karaoke", "cover", "archive", "collection")
        return tokens.isNotEmpty() && tokens.none { it in strictUploaderOnly }
    }
}
