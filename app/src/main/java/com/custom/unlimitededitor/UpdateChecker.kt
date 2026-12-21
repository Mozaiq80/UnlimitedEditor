package com.custom.unlimitededitor

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val htmlUrl: String,
    val body: String
)

object UpdateChecker {
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/Mozaiq80/UnlimitedEditor/releases/latest"
    const val CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000

    fun normalizeVersionTag(tag: String): String =
        tag.trim().removePrefix("v").removePrefix("V")

    fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
        val latestParts = parseNumericVersion(latestTag) ?: return false
        val currentParts = parseNumericVersion(currentVersion) ?: return false
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }

    private fun parseNumericVersion(raw: String): List<Int>? {
        val core = normalizeVersionTag(raw).substringBefore('-').trim()
        if (core.isEmpty()) return null
        val segments = core.split('.')
        if (segments.isEmpty()) return null
        val numbers = ArrayList<Int>(segments.size)
        for (seg in segments) {
            if (seg.isEmpty()) return null
            val num = seg.toIntOrNull() ?: return null
            if (num < 0) return null
            numbers.add(num)
        }
        return numbers
    }

    fun shouldRunAutoCheck(autoCheckEnabled: Boolean, lastCheckTimeMs: Long, nowMs: Long): Boolean =
        autoCheckEnabled && (lastCheckTimeMs <= 0L || (nowMs - lastCheckTimeMs) >= CHECK_INTERVAL_MS)

    fun shouldNotifyUpdate(
        latestTag: String,
        currentVersion: String,
        skippedVersion: String,
        isManual: Boolean
    ): Boolean {
        if (!isNewerVersion(latestTag, currentVersion)) return false
        if (isManual) return true
        return !(skippedVersion.isNotBlank() &&
            normalizeVersionTag(skippedVersion).equals(normalizeVersionTag(latestTag), ignoreCase = true))
    }

    fun parseLatestReleaseJson(jsonText: String): ReleaseInfo? {
        return try {
            val obj = JSONObject(jsonText)
            val tagName = obj.optString("tag_name", "").trim()
            val htmlUrl = obj.optString("html_url", "").trim()
            val body = obj.optString("body", "").trim()
            if (tagName.isEmpty() || htmlUrl.isEmpty() || !htmlUrl.startsWith("https://")) {
                return null
            }
            ReleaseInfo(
                tagName = tagName,
                versionName = normalizeVersionTag(tagName),
                htmlUrl = htmlUrl,
                body = body
            )
        } catch (_: Exception) {
            null
        }
    }

    fun summarizeReleaseBody(body: String, maxChars: Int = 600, maxLines: Int = 12): String {
        val normalized = body.replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) return ""
        val lines = normalized.split('\n')
        val limitedLines = if (lines.size > maxLines) lines.take(maxLines) else lines
        val joined = limitedLines.joinToString("\n").trimEnd()
        val wasLineTruncated = lines.size > maxLines
        return when {
            joined.length > maxChars -> joined.take(maxChars).trimEnd() + "\u2026"
            wasLineTruncated -> joined + "\u2026"
            else -> joined
        }
    }

    fun fetchLatestRelease(apiUrl: String = LATEST_RELEASE_API_URL): ReleaseInfo? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "TextEdit/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code !in 200..299) return null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseLatestReleaseJson(text)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
