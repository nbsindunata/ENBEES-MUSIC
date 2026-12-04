package com.example.data.online

import java.net.URI
import java.security.MessageDigest

/**
 * Pure Kotlin helper for normalizing YouTube session cookies (Cookie header or Netscape cookies.txt)
 * and generating YouTube's `SAPISIDHASH` / `SAPISID1PHASH` / `SAPISID3PHASH` Authorization headers.
 */
object YouTubeAuthHelper {

    private val AUTH_COOKIE_NAMES = setOf(
        "SAPISID",
        "__Secure-3PAPISID",
        "__Secure-1PAPISID",
        "SID",
        "__Secure-3PSID",
        "__Secure-1PSID"
    )

    private val SAPISID_COOKIE_NAMES = listOf(
        "SAPISID",
        "__Secure-3PAPISID",
        "__Secure-1PAPISID"
    )

    fun normalizeCookieInput(rawInput: String?): String {
        val raw = rawInput?.trim().orEmpty()
        if (raw.isBlank()) return ""

        val pairs = linkedMapOf<String, String>()

        // Detect Netscape cookies.txt format (tab-separated 7 columns per line)
        val lines = raw.lines()
        val looksLikeNetscape = lines.any { line ->
            val trimmed = line.trim()
            trimmed.isNotEmpty() && !trimmed.startsWith("#") && trimmed.split('\t').size >= 7
        }

        if (looksLikeNetscape) {
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                // Skip pure comments unless #HttpOnly_ prefix
                val effectiveLine = if (trimmed.startsWith("#HttpOnly_", ignoreCase = true)) {
                    trimmed.removePrefix("#HttpOnly_")
                } else if (trimmed.startsWith("#")) {
                    continue
                } else {
                    trimmed
                }
                val cols = effectiveLine.split('\t')
                if (cols.size >= 7) {
                    val domain = cols[0].trim().lowercase()
                    if (domain.contains("youtube.com") || domain.contains("google.com")) {
                        val name = cols[5].trim()
                        val value = cols[6].trim()
                        if (name.isNotBlank() && value.isNotBlank()) {
                            pairs[name] = value
                        }
                    }
                }
            }
        } else {
            // Strip accidental "Cookie:" header prefix
            val cleaned = raw
                .replace(Regex("""^(?:cookie\s*:\s*)""", RegexOption.IGNORE_CASE), "")
                .replace("\r", " ")
                .replace("\n", "; ")
            cleaned.split(';').forEach { segment ->
                val idx = segment.indexOf('=')
                if (idx > 0) {
                    val name = segment.substring(0, idx).trim()
                    val value = segment.substring(idx + 1).trim()
                    if (name.isNotBlank() && value.isNotBlank() && !name.contains(" ")) {
                        pairs[name] = value
                    }
                }
            }
        }

        return pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun parseCookieMap(rawCookies: String?): Map<String, String> {
        val normalized = normalizeCookieInput(rawCookies)
        if (normalized.isBlank()) return emptyMap()
        val map = linkedMapOf<String, String>()
        normalized.split(';').forEach { segment ->
            val idx = segment.indexOf('=')
            if (idx > 0) {
                val k = segment.substring(0, idx).trim()
                val v = segment.substring(idx + 1).trim()
                if (k.isNotBlank() && v.isNotBlank()) {
                    map[k] = v
                }
            }
        }
        return map
    }

    fun extractCookieValue(rawCookies: String?, cookieName: String): String? {
        return parseCookieMap(rawCookies)[cookieName]?.takeIf { it.isNotBlank() }
    }

    fun hasValidYouTubeAuthCookies(rawCookies: String?): Boolean {
        val map = parseCookieMap(rawCookies)
        if (map.isEmpty()) return false
        val hasSapisid = SAPISID_COOKIE_NAMES.any { !map[it].isNullOrBlank() }
        val hasSid = AUTH_COOKIE_NAMES.any { !map[it].isNullOrBlank() }
        return hasSapisid || (hasSid && map.size >= 2)
    }

    fun mergeCookieStrings(vararg cookieStrings: String?): String {
        val merged = linkedMapOf<String, String>()
        for (raw in cookieStrings) {
            parseCookieMap(raw).forEach { (k, v) ->
                merged[k] = v
            }
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun buildSapisidAuthorizationHeader(
        rawCookies: String?,
        origin: String = "https://www.youtube.com",
        timestampSec: Long = System.currentTimeMillis() / 1000L
    ): String? {
        val map = parseCookieMap(rawCookies)
        if (map.isEmpty()) return null

        val sapisid = map["SAPISID"]
            ?: map["__Secure-3PAPISID"]
            ?: map["__Secure-1PAPISID"]
            ?: return null
        val sapisid1p = map["__Secure-1PAPISID"]
        val sapisid3p = map["__Secure-3PAPISID"]

        val parts = mutableListOf<String>()
        parts.add("SAPISIDHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid $origin")}")
        if (!sapisid1p.isNullOrBlank()) {
            parts.add("SAPISID1PHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid1p $origin")}")
        }
        if (!sapisid3p.isNullOrBlank()) {
            parts.add("SAPISID3PHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid3p $origin")}")
        }
        return parts.joinToString(" ")
    }

    fun isYouTubeHost(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        return host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtu.be" ||
            host.endsWith(".youtu.be") ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
    }

    fun isYouTubeApiHost(url: String?): Boolean {
        if (isYouTubeHost(url)) return true
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        return host == "youtubei.googleapis.com" || host == "www.googleapis.com"
    }

    fun isGoogleVideoHost(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        return host == "googlevideo.com" || host.endsWith(".googlevideo.com")
    }

    enum class CipherOpType { REVERSE, SPLICE, SWAP }

    data class CipherOp(val type: CipherOpType, val param: Int = 0)

    /**
     * Parses YouTube player `base.js` signature deciphering function and its helper object
     * into deterministic operations (`reverse`, `splice`, `swap`).
     */
    fun parseCipherOperations(playerJs: String): List<CipherOp> {
        if (playerJs.isBlank()) return emptyList()

        // Match classic & modern player JS decipher entrypoints:
        // e.g. Xx=function(a){a=a.split("");Yx.aa(a,3);Yx.bb(a,19);return a.join("")}
        val funcPatterns = listOf(
            Regex("""[A-Za-z0-9_$]+\s*=\s*function\s*\(\s*a\s*\)\s*\{\s*a\s*=\s*a\.split\(\s*""\s*\)\s*;([^}]+?)\s*return\s+a\.join\(\s*""\s*\)\s*\}"""),
            Regex("""function\s+[A-Za-z0-9_$]+\s*\(\s*a\s*\)\s*\{\s*a\s*=\s*a\.split\(\s*""\s*\)\s*;([^}]+?)\s*return\s+a\.join\(\s*""\s*\)\s*\}""")
        )
        val body = funcPatterns.firstNotNullOfOrNull { it.find(playerJs)?.groupValues?.getOrNull(1) }
            ?: return emptyList()

        val callRegex = Regex("""([A-Za-z0-9_$]+)(?:\.([A-Za-z0-9_$]+)|\["([^"]+)"\]|\['([^']+)'\])\(\s*a\s*(?:,\s*(\d+)\s*)?\)""")
        val calls = callRegex.findAll(body).toList()
        if (calls.isEmpty()) return emptyList()

        val helperObjName = calls.first().groupValues[1]
        val escapedObj = Regex.escape(helperObjName)
        val helperObjRegex = Regex("""var\s+$escapedObj\s*=\s*\{([\s\S]*?)\}\s*;""")
        val helperBody = helperObjRegex.find(playerJs)?.groupValues?.getOrNull(1) ?: return emptyList()

        val methodTypes = mutableMapOf<String, CipherOpType>()
        val methodDefRegex = Regex("""([A-Za-z0-9_$]+)\s*:\s*function\s*\([^)]*\)\s*\{([^}]*)\}""")
        for (m in methodDefRegex.findAll(helperBody)) {
            val mName = m.groupValues[1]
            val mBody = m.groupValues[2]
            val opType = when {
                mBody.contains("reverse", ignoreCase = true) -> CipherOpType.REVERSE
                mBody.contains("splice", ignoreCase = true) -> CipherOpType.SPLICE
                mBody.contains("length", ignoreCase = true) || mBody.contains("%") -> CipherOpType.SWAP
                else -> null
            }
            if (opType != null) {
                methodTypes[mName] = opType
            }
        }

        val ops = mutableListOf<CipherOp>()
        for (c in calls) {
            if (c.groupValues[1] != helperObjName) continue
            val mName = c.groupValues[2].ifBlank { c.groupValues[3] }.ifBlank { c.groupValues[4] }
            val param = c.groupValues[5].toIntOrNull() ?: 0
            val opType = methodTypes[mName] ?: return emptyList()
            ops.add(CipherOp(opType, param))
        }
        return ops
    }

    fun applyCipherOperations(signature: String, ops: List<CipherOp>): String {
        if (signature.isEmpty() || ops.isEmpty()) return signature
        val chars = signature.toMutableList()
        for (op in ops) {
            when (op.type) {
                CipherOpType.REVERSE -> chars.reverse()
                CipherOpType.SPLICE -> {
                    val count = op.param.coerceIn(0, chars.size)
                    repeat(count) { if (chars.isNotEmpty()) chars.removeAt(0) }
                }
                CipherOpType.SWAP -> {
                    if (chars.isNotEmpty()) {
                        val idx = op.param % chars.size
                        val tmp = chars[0]
                        chars[0] = chars[idx]
                        chars[idx] = tmp
                    }
                }
            }
        }
        return chars.joinToString("")
    }

    fun parseFormEncodedParams(raw: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        raw.split('&').forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val key = runCatching {
                    java.net.URLDecoder.decode(part.substring(0, idx), "UTF-8")
                }.getOrDefault(part.substring(0, idx))
                val value = runCatching {
                    java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                }.getOrDefault(part.substring(idx + 1))
                map[key] = value
            }
        }
        return map
    }

    private fun sha1Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
