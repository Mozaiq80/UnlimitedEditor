package com.custom.unlimitededitor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

enum class PublishTargetType(val labelResId: Int) {
    WORDPRESS(R.string.publish_target_wordpress),
    GITHUB(R.string.publish_target_github),
    NOTION(R.string.publish_target_notion)
}

data class ResolvedImageData(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray
)

data class PublishRequest(
    val target: PublishTargetType,
    val title: String,
    val rawMarkdown: String,
    val originalFileName: String,
    val isDraft: Boolean,
    val webDavFileUrl: String?,
    val remoteGitHubPath: String? = null,
    val expectedGitHubSha: String? = null,
    val notionPageId: String? = null,
    val overwriteExistingNotionPage: Boolean = false,
    val notionParentPageIdOverride: String? = null
)

enum class NotionPublishAction {
    CREATED_NEW,
    UPDATED_EXISTING,
    RECREATED_AFTER_404
}

data class PublishOutcome(
    val success: Boolean,
    val message: String,
    val publishedUrl: String? = null,
    val notionPageId: String? = null,
    val notionAction: NotionPublishAction? = null,
    val gitHubSha: String? = null
)

data class GitHubContentItem(
    val name: String,
    val path: String,
    val type: String,
    val size: Long = 0L,
    val downloadUrl: String? = null,
    val sha: String = ""
)

data class NotionPageSummary(
    val id: String,
    val title: String,
    val lastEditedTime: String,
    val parentPageId: String? = null,
    val depth: Int = 0
)

data class NotionDefaultFoldersResult(
    val createdTitles: List<String>,
    val skippedTitles: List<String>
)

data class RemoteFetchResult<T>(
    val success: Boolean,
    val data: T? = null,
    val errorMessage: String? = null,
    val httpStatusCode: Int? = null
)

object PublishManager {

    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 TextEdit/1.0"

    private fun tr(context: Context?, resId: Int, fallback: String, vararg args: Any): String {
        return if (context != null) {
            if (args.isEmpty()) context.getString(resId) else context.getString(resId, *args)
        } else {
            if (args.isEmpty()) fallback else String.format(Locale.US, fallback, *args)
        }
    }

    private fun formatExceptionDetail(e: Throwable, context: Context? = null): String {
        val sb = StringBuilder()
        var cur: Throwable? = e
        var depth = 0
        val noMsg = tr(context, R.string.publish_err_no_message, "(no message)")
        while (cur != null && depth < 4) {
            val line = "${cur.javaClass.simpleName}: ${cur.message ?: noMsg}"
            if (depth > 0) {
                sb.append("\n").append(tr(context, R.string.publish_err_cause, "Cause: %1\$s", line))
            } else {
                sb.append(line)
            }
            cur = cur.cause
            depth++
        }
        return sb.toString()
    }

    fun publish(
        context: Context,
        req: PublishRequest,
        onProgress: (String) -> Unit
    ): PublishOutcome {
        return try {
            when (req.target) {
                PublishTargetType.WORDPRESS -> publishToWordPress(context, req, onProgress)
                PublishTargetType.GITHUB -> publishToGitHub(context, req, onProgress)
                PublishTargetType.NOTION -> publishToNotion(context, req, onProgress)
            }
        } catch (e: Exception) {
            PublishOutcome(false, formatExceptionDetail(e, context))
        }
    }

    fun normalizeWordPressRoot(raw: String): String {
        var s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) {
            s = "https://$s"
        }
        s = s.replace(Regex("""/(wp-admin|wp-login\.php|wp-json).*$""", RegexOption.IGNORE_CASE), "")
        return s.trimEnd('/')
    }

    fun testWordPressConnection(
        context: Context,
        siteUrlOverride: String? = null,
        usernameOverride: String? = null,
        appPasswordOverride: String? = null
    ): PublishOutcome {
        val siteUrl = normalizeWordPressRoot(siteUrlOverride ?: EditorSettings.wpSiteUrl)
        val user = (usernameOverride ?: EditorSettings.wpUsername).trim()
        val appPass = (appPasswordOverride ?: EditorSettings.wpAppPassword).trim()
        if (siteUrl.isEmpty() || user.isEmpty() || appPass.isEmpty()) {
            return PublishOutcome(false, context.getString(R.string.publish_wp_config_required))
        }
        val authHeader = basicAuth(user, appPass)
        var resolvedIpInfo = ""
        return try {
            val host = URL(siteUrl).host
            resolvedIpInfo = try {
                val addrs = InetAddress.getAllByName(host).joinToString(", ") { it.hostAddress ?: "" }
                "DNS($host -> $addrs)"
            } catch (dnsEx: Exception) {
                context.getString(R.string.publish_dns_failed, host, dnsEx.message ?: "")
            }

            val candidates = listOf(
                "$siteUrl/wp-json/wp/v2/users/me",
                "$siteUrl/?rest_route=/wp/v2/users/me"
            )
            var lastDiag = ""
            for (ep in candidates) {
                val (code, body, finalUrl) = executeRequest("GET", ep, authHeader, null, "application/json", null, context = context)
                if (code in 200..299) {
                    val name = try { JSONObject(body).optString("name", user) } catch (_: Exception) { user }
                    return PublishOutcome(
                        true,
                        context.getString(R.string.publish_wp_conn_success, name, resolvedIpInfo, finalUrl)
                    )
                }
                lastDiag = context.getString(R.string.publish_http_response_diag, code, ep, body.take(180))
                if (code != 404) break
            }
            PublishOutcome(false, context.getString(R.string.publish_wp_conn_failed, resolvedIpInfo, lastDiag))
        } catch (e: Exception) {
            PublishOutcome(
                false,
                context.getString(
                    R.string.publish_wp_access_failed,
                    siteUrl,
                    resolvedIpInfo,
                    formatExceptionDetail(e, context)
                )
            )
        }
    }

    fun testGitHubConnection(
        context: Context,
        repoOverride: String? = null,
        tokenOverride: String? = null
    ): PublishOutcome {
        val repo = (repoOverride ?: EditorSettings.ghOwnerRepo).trim().removePrefix("https://github.com/").trim('/')
        val token = (tokenOverride ?: EditorSettings.ghToken).trim()
        if (repo.isEmpty() || token.isEmpty()) {
            return PublishOutcome(false, context.getString(R.string.publish_gh_config_required))
        }
        return try {
            val (code, body, _) = executeRequest(
                "GET",
                "https://api.github.com/repos/$repo",
                "Bearer $token",
                null,
                "application/json",
                null,
                context = context
            )
            if (code in 200..299) {
                val fullName = try { JSONObject(body).optString("full_name", repo) } catch (_: Exception) { repo }
                PublishOutcome(true, context.getString(R.string.publish_gh_conn_success, fullName))
            } else {
                PublishOutcome(false, context.getString(R.string.publish_gh_conn_failed, code, body.take(180)))
            }
        } catch (e: Exception) {
            PublishOutcome(
                false,
                context.getString(R.string.publish_gh_access_failed, repo, formatExceptionDetail(e, context))
            )
        }
    }

    private val NOTION_UUID_REGEX = Regex(
        """(?i)(?:^|[^0-9a-f])([0-9a-f]{8})-([0-9a-f]{4})-([0-9a-f]{4})-([0-9a-f]{4})-([0-9a-f]{12})(?:$|[^0-9a-f])"""
    )
    private val NOTION_HEX32_REGEX = Regex(
        """(?i)(?:^|[^0-9a-f])([0-9a-f]{32})(?:$|[^0-9a-f])"""
    )
    private val NOTION_QUERY_P_REGEX = Regex(
        """(?i)[?&]p=([0-9a-f]{32}|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})(?:[&#]|$)"""
    )

    fun isValidNotionHexId(value: String): Boolean {
        return value.length == 32 && value.all { it in '0'..'9' || it in 'a'..'f' }
    }

    fun normalizeNotionPageId(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""

        val peekMatch = NOTION_QUERY_P_REGEX.find(trimmed)
        if (peekMatch != null) {
            return peekMatch.groupValues[1].replace("-", "").lowercase(Locale.US)
        }

        val candidate = trimmed.substringBefore('#').substringBefore('?')

        val uuidMatch = NOTION_UUID_REGEX.findAll(candidate).lastOrNull()
        if (uuidMatch != null) {
            return (uuidMatch.groupValues[1] +
                uuidMatch.groupValues[2] +
                uuidMatch.groupValues[3] +
                uuidMatch.groupValues[4] +
                uuidMatch.groupValues[5]).lowercase(Locale.US)
        }

        val hexMatch = NOTION_HEX32_REGEX.findAll(candidate).lastOrNull()
        if (hexMatch != null) {
            return hexMatch.groupValues[1].lowercase(Locale.US)
        }

        return trimmed
    }

    fun testNotionConnection(
        context: Context,
        tokenOverride: String? = null,
        parentIdOverride: String? = null
    ): PublishOutcome {
        val token = (tokenOverride ?: EditorSettings.notionToken).trim()
        val parentId = normalizeNotionPageId(parentIdOverride ?: EditorSettings.notionParentPageId)
        if (token.isEmpty() || parentId.isEmpty()) {
            return PublishOutcome(false, context.getString(R.string.publish_notion_config_required))
        }
        val notionHeaders = mapOf("Notion-Version" to "2022-06-28")
        return try {
            val (meCode, meBody, _) = executeRequest(
                "GET",
                "https://api.notion.com/v1/users/me",
                "Bearer $token",
                null,
                "application/json",
                null,
                notionHeaders,
                context = context
            )
            if (meCode !in 200..299) {
                return PublishOutcome(
                    false,
                    context.getString(R.string.publish_notion_auth_failed, meCode, meBody.take(180))
                )
            }
            val botName = try { JSONObject(meBody).optString("name", "Integration") } catch (_: Exception) { "Integration" }
            val (pageCode, pageBody, _) = executeRequest(
                "GET",
                "https://api.notion.com/v1/pages/$parentId",
                "Bearer $token",
                null,
                "application/json",
                null,
                notionHeaders,
                context = context
            )
            if (pageCode in 200..299) {
                PublishOutcome(true, context.getString(R.string.publish_notion_conn_success, botName))
            } else {
                PublishOutcome(
                    false,
                    context.getString(R.string.publish_notion_page_access_failed, pageCode, pageBody.take(140))
                )
            }
        } catch (e: Exception) {
            PublishOutcome(
                false,
                context.getString(R.string.publish_notion_access_failed, formatExceptionDetail(e, context))
            )
        }
    }

    internal fun shouldForwardAuthOnRedirect(fromUrl: URL, toUrl: URL): Boolean {
        val fromPort = if (fromUrl.port > 0) fromUrl.port else fromUrl.defaultPort
        val toPort = if (toUrl.port > 0) toUrl.port else toUrl.defaultPort
        return fromUrl.protocol.equals(toUrl.protocol, ignoreCase = true) &&
            fromUrl.host.equals(toUrl.host, ignoreCase = true) &&
            fromPort == toPort
    }

    private fun executeRequest(
        method: String,
        urlString: String,
        authHeader: String?,
        bodyBytes: ByteArray?,
        contentType: String?,
        contentDisposition: String?,
        extraHeaders: Map<String, String> = emptyMap(),
        context: Context? = null
    ): Triple<Int, String, String> {
        var currentUrl = urlString
        var currentAuth = authHeader
        var redirects = 0
        while (redirects < 5) {
            val url = URL(currentUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = method
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
                if (currentAuth != null) setRequestProperty("Authorization", currentAuth)
                if (contentType != null) setRequestProperty("Content-Type", contentType)
                if (contentDisposition != null) setRequestProperty("Content-Disposition", contentDisposition)
                for ((k, v) in extraHeaders) setRequestProperty(k, v)
                if (bodyBytes != null) {
                    doOutput = true
                    setFixedLengthStreamingMode(bodyBytes.size)
                }
            }
            try {
                if (bodyBytes != null) {
                    conn.outputStream.use { it.write(bodyBytes); it.flush() }
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                    if (!loc.isNullOrBlank()) {
                        val nextUrl = URL(url, loc)
                        if (!shouldForwardAuthOnRedirect(url, nextUrl)) {
                            currentAuth = null
                        }
                        currentUrl = nextUrl.toString()
                        redirects++
                        continue
                    }
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                return Triple(code, respBody, currentUrl)
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException(
            tr(context, R.string.publish_err_too_many_redirects, "Too many redirects: %1\$s", currentUrl)
        )
    }

    private fun optimizeImageForWeb(raw: ResolvedImageData): ResolvedImageData {
        if (raw.mimeType.equals("image/gif", true) || raw.mimeType.equals("image/svg+xml", true)) {
            return raw
        }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw.bytes, 0, raw.bytes.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return raw

            val maxDim = 1600
            if (max(srcW, srcH) <= maxDim && raw.bytes.size <= 900_000) {
                return raw
            }

            var sampleSize = 1
            while (max(srcW / sampleSize, srcH / sampleSize) > maxDim * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeByteArray(raw.bytes, 0, raw.bytes.size, decodeOpts) ?: return raw

            val curMax = max(decoded.width, decoded.height)
            val scaled = if (curMax > maxDim) {
                val ratio = maxDim.toFloat() / curMax.toFloat()
                val dstW = max(1, (decoded.width * ratio).roundToInt())
                val dstH = max(1, (decoded.height * ratio).roundToInt())
                Bitmap.createScaledBitmap(decoded, dstW, dstH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            scaled.recycle()

            val jpgName = raw.fileName.substringBeforeLast('.') + ".jpg"
            ResolvedImageData(jpgName, "image/jpeg", out.toByteArray())
        } catch (_: Exception) {
            raw
        }
    }

    private fun resolveLocalImage(context: Context, rawPath: String, webDavFileUrl: String?): ResolvedImageData? {
        if (rawPath.startsWith("http://", true) || rawPath.startsWith("https://", true)) return null

        if (rawPath.startsWith("content://") || rawPath.startsWith("file://")) {
            val uri = Uri.parse(rawPath)
            var name = "image_${System.currentTimeMillis()}.jpg"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) {
                    name = c.getString(idx) ?: name
                }
            }
            val mime = context.contentResolver.getType(uri) ?: guessMimeFromName(name)
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException(context.getString(R.string.publish_err_cannot_read_image, name))
            return optimizeImageForWeb(ResolvedImageData(name, mime, bytes))
        }

        if (!webDavFileUrl.isNullOrBlank()) {
            val baseDir = webDavFileUrl.substringBeforeLast('/') + "/"
            val cleanRel = rawPath.removePrefix("./")
            val encodedRel = cleanRel.split('/').joinToString("/") { WebDavClient.encodeSegment(it) }
            val targetUrl = "$baseDir$encodedRel"
            val name = cleanRel.substringAfterLast('/')
            val bytes = WebDavClient.downloadBytes(
                targetUrl,
                EditorSettings.webDavUsername,
                EditorSettings.webDavPassword
            )
            return optimizeImageForWeb(ResolvedImageData(name, guessMimeFromName(name), bytes))
        }

        return null
    }

    private fun guessMimeFromName(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            else -> "image/jpeg"
        }
    }

    private fun basicAuth(user: String, pass: String): String {
        return "Basic " + Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    private fun publishToWordPress(
        context: Context,
        req: PublishRequest,
        onProgress: (String) -> Unit
    ): PublishOutcome {
        val siteUrl = normalizeWordPressRoot(EditorSettings.wpSiteUrl)
        val user = EditorSettings.wpUsername.trim()
        val appPass = EditorSettings.wpAppPassword.trim()
        if (siteUrl.isEmpty() || user.isEmpty() || appPass.isEmpty()) {
            return PublishOutcome(false, context.getString(R.string.publish_wp_config_required))
        }

        val authHeader = basicAuth(user, appPass)
        var processedMd = req.rawMarkdown
        val images = MarkdownConverter.extractImages(processedMd)
        val uploadedCache = HashMap<String, String>()
        var uploadedCount = 0

        for ((idx, imgRef) in images.withIndex()) {
            if (imgRef.path.startsWith("http://", true) || imgRef.path.startsWith("https://", true)) continue
            val cachedUrl = uploadedCache[imgRef.path]
            if (cachedUrl != null) {
                processedMd = processedMd.replace(imgRef.path, cachedUrl)
                continue
            }

            onProgress(context.getString(R.string.publish_progress_optimizing_image, idx + 1, images.size))
            val resolved = resolveLocalImage(context, imgRef.path, req.webDavFileUrl) ?: continue

            val kb = max(1, resolved.bytes.size / 1024)
            onProgress(context.getString(R.string.publish_progress_uploading_image, idx + 1, images.size, kb))

            val asciiSafeName = resolved.fileName.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            val disp = """attachment; filename="$asciiSafeName""""
            val mediaEndpoints = listOf("$siteUrl/wp-json/wp/v2/media", "$siteUrl/?rest_route=/wp/v2/media")

            var respJsonStr = ""
            var mediaOk = false
            var lastErr = ""
            for (ep in mediaEndpoints) {
                val (code, body, _) = executeRequest("POST", ep, authHeader, resolved.bytes, resolved.mimeType, disp, context = context)
                if (code in 200..299) {
                    respJsonStr = body
                    mediaOk = true
                    break
                }
                lastErr = "HTTP $code [$ep]: ${body.take(150)}"
                if (code != 404) break
            }
            if (!mediaOk) {
                throw IllegalStateException(context.getString(R.string.publish_wp_media_upload_failed, lastErr))
            }

            val sourceUrl = JSONObject(respJsonStr).optString("source_url", "")
            if (sourceUrl.isNotEmpty()) {
                uploadedCache[imgRef.path] = sourceUrl
                processedMd = processedMd.replace(imgRef.path, sourceUrl)
                uploadedCount++
            }
        }

        onProgress(context.getString(R.string.publish_wp_sending_post, siteUrl))
        val htmlBody = MarkdownConverter.toHtml(processedMd)
        val payload = JSONObject().apply {
            put("title", req.title)
            put("content", htmlBody)
            put("status", if (req.isDraft) "draft" else "publish")
        }.toString().toByteArray(Charsets.UTF_8)

        val postEndpoints = listOf("$siteUrl/wp-json/wp/v2/posts", "$siteUrl/?rest_route=/wp/v2/posts")
        var postResp = ""
        var postOk = false
        var lastPostErr = ""
        for (ep in postEndpoints) {
            val (code, body, _) = executeRequest("POST", ep, authHeader, payload, "application/json; charset=utf-8", null, context = context)
            if (code in 200..299) {
                postResp = body
                postOk = true
                break
            }
            lastPostErr = "HTTP $code [$ep]: ${body.take(180)}"
            if (code != 404) break
        }
        if (!postOk) {
            throw IllegalStateException(context.getString(R.string.publish_wp_post_failed, lastPostErr))
        }

        val postObj = JSONObject(postResp)
        val link = postObj.optString("link", "")
        val statusLabel = context.getString(if (req.isDraft) R.string.publish_wp_status_draft else R.string.publish_wp_status_publish)
        val imgNote = if (uploadedCount > 0) " " + context.getString(R.string.publish_wp_image_note, uploadedCount) else ""
        return PublishOutcome(true, context.getString(R.string.publish_wp_complete, statusLabel, imgNote), link.ifEmpty { null })
    }

    private fun publishToGitHub(
        context: Context,
        req: PublishRequest,
        onProgress: (String) -> Unit
    ): PublishOutcome {
        val repo = EditorSettings.ghOwnerRepo.trim().trim('/')
        val token = EditorSettings.ghToken.trim()
        val branch = EditorSettings.ghBranch.trim().ifEmpty { "main" }
        val postsDir = EditorSettings.ghPostsDir.trim().trim('/')
        val imagesDir = EditorSettings.ghImagesDir.trim().trim('/')

        if (repo.isEmpty() || token.isEmpty()) {
            return PublishOutcome(false, context.getString(R.string.publish_gh_config_required))
        }

        var processedMd = req.rawMarkdown
        val images = MarkdownConverter.extractImages(processedMd)
        val dateStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        var uploadedImgCount = 0

        for ((idx, imgRef) in images.withIndex()) {
            if (imgRef.path.startsWith("http://", true) || imgRef.path.startsWith("https://", true)) continue
            onProgress(context.getString(R.string.publish_gh_committing_image, idx + 1, images.size))
            val resolved = resolveLocalImage(context, imgRef.path, req.webDavFileUrl) ?: continue
            val safeName = "${dateStamp}_" + resolved.fileName.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            val repoImgPath = if (imagesDir.isEmpty()) safeName else "$imagesDir/$safeName"

            putGitHubFile(repo, branch, token, repoImgPath, resolved.bytes, "Upload image $safeName", context = context)
            processedMd = processedMd.replace(imgRef.path, "/$repoImgPath")
            uploadedImgCount++
        }

        onProgress(context.getString(R.string.publish_gh_committing_post))
        val now = Date()
        val datePrefix = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
        val timeSuffix = SimpleDateFormat("HHmmss", Locale.US).format(now)
        val (repoPostPath, allowOverwrite) = buildGitHubPostPath(
            postsDir = postsDir,
            title = req.title,
            datePrefix = datePrefix,
            timeSuffix = timeSuffix,
            remoteGitHubPath = req.remoteGitHubPath
        ) { candidate ->
            fetchGitHubFileSha(repo, branch, token, candidate, context) != null
        }

        val respJson = putGitHubFile(
            repo,
            branch,
            token,
            repoPostPath,
            processedMd.toByteArray(Charsets.UTF_8),
            "Publish post: ${req.title}",
            allowOverwrite = allowOverwrite,
            context = context,
            expectedSha = req.expectedGitHubSha
        )
        val contentObj = JSONObject(respJson).optJSONObject("content")
        val htmlUrl = contentObj?.optString("html_url", "") ?: ""
        val newSha = contentObj?.optString("sha", "")?.ifEmpty { null }
        val imgNote = if (uploadedImgCount > 0) " " + context.getString(R.string.publish_gh_image_note, uploadedImgCount) else ""
        return PublishOutcome(
            success = true,
            message = context.getString(R.string.publish_gh_complete, repoPostPath, imgNote),
            publishedUrl = htmlUrl.ifEmpty { null },
            gitHubSha = newSha
        )
    }

    fun buildGitHubPostPath(
        postsDir: String,
        title: String,
        datePrefix: String,
        timeSuffix: String,
        remoteGitHubPath: String? = null,
        pathExists: (String) -> Boolean
    ): Pair<String, Boolean> {
        if (!remoteGitHubPath.isNullOrBlank()) {
            return remoteGitHubPath.trim().trim('/') to true
        }
        val cleanDir = postsDir.trim().trim('/')
        val slug = title.trim()
            .replace(Regex("""[^\w가-힣-]+"""), "-")
            .replace(Regex("""-{2,}"""), "-")
            .trim('-')
            .ifEmpty { "post" }
        val baseName = "$datePrefix-$slug"
        val candidate = if (cleanDir.isEmpty()) "$baseName.md" else "$cleanDir/$baseName.md"
        if (!pathExists(candidate)) {
            return candidate to false
        }
        val uniqueName = "$baseName-$timeSuffix.md"
        val uniquePath = if (cleanDir.isEmpty()) uniqueName else "$cleanDir/$uniqueName"
        return uniquePath to false
    }

    private fun fetchGitHubFileSha(
        repo: String,
        branch: String,
        token: String,
        repoPath: String,
        context: Context? = null
    ): String? {
        val encodedPath = repoPath.split('/').joinToString("/") { WebDavClient.encodeSegment(it) }
        val apiUrl = "https://api.github.com/repos/$repo/contents/$encodedPath?ref=$branch"
        val (getCode, getBody, _) = executeRequest("GET", apiUrl, "Bearer $token", null, null, null, context = context)
        return if (getCode == 200) {
            JSONObject(getBody).optString("sha", "").ifEmpty { null }
        } else {
            null
        }
    }

    internal fun putGitHubFileWithExecutor(
        repo: String,
        branch: String,
        repoPath: String,
        contentBytes: ByteArray,
        commitMessage: String,
        expectedSha: String? = null,
        allowOverwrite: Boolean = true,
        context: Context? = null,
        base64Encoder: (ByteArray) -> String = { Base64.encodeToString(it, Base64.NO_WRAP) },
        executor: (method: String, url: String, payloadBytes: ByteArray?) -> Pair<Int, String>
    ): Pair<String, String?> {
        val encodedPath = repoPath.split('/').joinToString("/") { WebDavClient.encodeSegment(it) }
        val cleanExpectedSha = expectedSha?.trim()?.takeIf { it.isNotEmpty() }

        val shaToUse = when {
            cleanExpectedSha != null -> cleanExpectedSha
            allowOverwrite -> {
                val getUrl = "https://api.github.com/repos/$repo/contents/$encodedPath?ref=$branch"
                val (getCode, getBody) = executor("GET", getUrl, null)
                if (getCode == 200) JSONObject(getBody).optString("sha", "").ifEmpty { null } else null
            }
            else -> null
        }

        val putUrl = "https://api.github.com/repos/$repo/contents/$encodedPath"
        val bodyObj = JSONObject().apply {
            put("message", commitMessage)
            put("content", base64Encoder(contentBytes))
            put("branch", branch)
            if (shaToUse != null) put("sha", shaToUse)
        }
        val payload = bodyObj.toString().toByteArray(Charsets.UTF_8)

        val (putCode, putResp) = executor("PUT", putUrl, payload)
        if (cleanExpectedSha != null && (putCode == 409 || putCode == 422)) {
            throw IllegalStateException(
                tr(
                    context,
                    R.string.publish_gh_conflict_error,
                    "Conflict (HTTP %1\$d): the remote GitHub file changed since you opened it. Reload from source before saving.",
                    putCode
                )
            )
        }
        if (putCode !in 200..299) {
            throw IllegalStateException(
                tr(context, R.string.publish_gh_api_error, "GitHub API error (HTTP %1\$d): %2\$s", putCode, putResp.take(150))
            )
        }
        val newSha = try {
            JSONObject(putResp).optJSONObject("content")?.optString("sha", "")?.ifEmpty { null }
        } catch (_: Exception) {
            null
        }
        return putResp to newSha
    }

    private fun putGitHubFile(
        repo: String,
        branch: String,
        token: String,
        repoPath: String,
        contentBytes: ByteArray,
        commitMessage: String,
        allowOverwrite: Boolean = true,
        context: Context? = null,
        expectedSha: String? = null
    ): String {
        val auth = "Bearer $token"
        val (resp, _) = putGitHubFileWithExecutor(
            repo = repo,
            branch = branch,
            repoPath = repoPath,
            contentBytes = contentBytes,
            commitMessage = commitMessage,
            expectedSha = expectedSha,
            allowOverwrite = allowOverwrite,
            context = context
        ) { method, url, payloadBytes ->
            val ct = if (payloadBytes != null) "application/json; charset=utf-8" else null
            val (code, body, _) = executeRequest(method, url, auth, payloadBytes, ct, null, context = context)
            code to body
        }
        return resp
    }

    private const val NOTION_API_VERSION = "2022-06-28"
    private const val NOTION_BLOCK_CHUNK_SIZE = 100

    fun chunkNotionBlocks(blocks: List<JSONObject>, chunkSize: Int = NOTION_BLOCK_CHUNK_SIZE): List<JSONArray> {
        val safeSize = chunkSize.coerceAtLeast(1)
        if (blocks.isEmpty()) return emptyList()
        val chunks = ArrayList<JSONArray>((blocks.size + safeSize - 1) / safeSize)
        var i = 0
        while (i < blocks.size) {
            val end = minOf(i + safeSize, blocks.size)
            val arr = JSONArray()
            for (j in i until end) {
                arr.put(blocks[j])
            }
            chunks.add(arr)
            i = end
        }
        return chunks
    }

    private val SUPPORTED_NOTION_OVERWRITE_BLOCK_TYPES = setOf(
        "heading_1", "heading_2", "heading_3", "paragraph",
        "bulleted_list_item", "numbered_list_item", "to_do",
        "code", "quote", "divider"
    )

    internal fun findUnsupportedNotionBlock(results: JSONArray): String? {
        for (i in 0 until results.length()) {
            val blk = results.optJSONObject(i) ?: continue
            if (blk.optBoolean("archived", false) || blk.optBoolean("in_trash", false)) continue
            val type = blk.optString("type", "").trim()
            if (type.isNotEmpty() && type !in SUPPORTED_NOTION_OVERWRITE_BLOCK_TYPES) {
                return type
            }
            if (blk.optBoolean("has_children", false)) {
                return "${type.ifEmpty { "block" }}(children)"
            }
        }
        return null
    }

    internal fun publishToNotionWithExecutor(
        req: PublishRequest,
        token: String,
        parentId: String,
        onProgress: (String) -> Unit,
        context: Context? = null,
        executor: (method: String, url: String, payloadJson: String?) -> Pair<Int, String>
    ): PublishOutcome {
        val cleanToken = token.trim()
        val cleanParentId = normalizeNotionPageId(
            req.notionParentPageIdOverride?.takeIf { it.isNotBlank() } ?: parentId
        )
        if (cleanToken.isEmpty()) {
            return PublishOutcome(
                false,
                tr(context, R.string.publish_notion_config_required, "Please configure Notion Integration Token and parent Page ID first.")
            )
        }

        val blockList = MarkdownConverter.toNotionBlockList(req.rawMarkdown)
        val chunks = chunkNotionBlocks(blockList, NOTION_BLOCK_CHUNK_SIZE)

        fun buildTitleProperties(): JSONObject {
            return JSONObject().put(
                "title",
                JSONObject().put(
                    "title",
                    JSONArray().put(
                        JSONObject().put("text", JSONObject().put("content", req.title))
                    )
                )
            )
        }

        fun appendChunks(pageId: String, chunksToAppend: List<JSONArray>, startChunkIndex: Int) {
            for (idx in startChunkIndex until chunksToAppend.size) {
                onProgress(
                    tr(
                        context,
                        R.string.publish_notion_writing_blocks,
                        "Writing Notion blocks (%1\$d/%2\$d)...",
                        idx + 1,
                        chunksToAppend.size
                    )
                )
                val chunkPayload = JSONObject().put("children", chunksToAppend[idx]).toString()
                val (appendCode, appendBody) = executor(
                    "PATCH",
                    "https://api.notion.com/v1/blocks/$pageId/children",
                    chunkPayload
                )
                if (appendCode !in 200..299) {
                    throw IllegalStateException(
                        tr(
                            context,
                            R.string.publish_notion_api_error,
                            "Notion API error (HTTP %1\$d): %2\$s",
                            appendCode,
                            appendBody.take(160)
                        )
                    )
                }
            }
        }

        fun createNewPage(isFallbackAfter404: Boolean): PublishOutcome {
            if (cleanParentId.isEmpty()) {
                return PublishOutcome(
                    false,
                    tr(context, R.string.publish_notion_config_required, "Please configure Notion Integration Token and parent Page ID first.")
                )
            }
            onProgress(
                if (isFallbackAfter404) {
                    tr(context, R.string.publish_notion_fallback_creating, "Existing Notion page not found; creating a new page...")
                } else {
                    tr(context, R.string.publish_notion_creating_page, "Converting blocks and creating Notion page...")
                }
            )
            val firstChunk = chunks.firstOrNull() ?: JSONArray()
            val payloadObj = JSONObject().apply {
                put("parent", JSONObject().put("page_id", cleanParentId))
                put("properties", buildTitleProperties())
                if (firstChunk.length() > 0) {
                    put("children", firstChunk)
                }
            }
            val (code, body) = executor("POST", "https://api.notion.com/v1/pages", payloadObj.toString())
            if (code !in 200..299) {
                throw IllegalStateException(
                    tr(context, R.string.publish_notion_api_error, "Notion API error (HTTP %1\$d): %2\$s", code, body.take(160))
                )
            }
            val respObj = JSONObject(body)
            val createdId = normalizeNotionPageId(respObj.optString("id", ""))
            val pageUrl = respObj.optString("url", "")
            if (chunks.size > 1 && createdId.isNotEmpty()) {
                appendChunks(createdId, chunks, startChunkIndex = 1)
            }
            val msg = if (isFallbackAfter404) {
                tr(context, R.string.publish_notion_fallback_created, "Existing Notion page was deleted; created a new page instead.")
            } else {
                tr(context, R.string.publish_notion_created, "New Notion page created!")
            }
            return PublishOutcome(
                success = true,
                message = msg,
                publishedUrl = pageUrl.ifEmpty { null },
                notionPageId = createdId.ifEmpty { null },
                notionAction = if (isFallbackAfter404) {
                    NotionPublishAction.RECREATED_AFTER_404
                } else {
                    NotionPublishAction.CREATED_NEW
                }
            )
        }

        val existingPageId = req.notionPageId?.let { normalizeNotionPageId(it) }.orEmpty()
        if (!req.overwriteExistingNotionPage || existingPageId.isEmpty()) {
            return createNewPage(isFallbackAfter404 = false)
        }

        onProgress(tr(context, R.string.publish_notion_updating_title, "Updating existing Notion page title..."))
        val patchTitlePayload = JSONObject().put("properties", buildTitleProperties()).toString()
        val (patchCode, patchBody) = executor(
            "PATCH",
            "https://api.notion.com/v1/pages/$existingPageId",
            patchTitlePayload
        )
        if (patchCode == 404) {
            return createNewPage(isFallbackAfter404 = true)
        }
        if (patchCode !in 200..299) {
            throw IllegalStateException(
                tr(context, R.string.publish_notion_api_error, "Notion API error (HTTP %1\$d): %2\$s", patchCode, patchBody.take(160))
            )
        }
        val patchObj = try { JSONObject(patchBody) } catch (_: Exception) { JSONObject() }
        val updatedPageId = normalizeNotionPageId(patchObj.optString("id", existingPageId)).ifEmpty { existingPageId }
        val pageUrl = patchObj.optString("url", "")

        onProgress(tr(context, R.string.publish_notion_clearing_blocks, "Clearing existing Notion page blocks..."))
        val existingBlockIds = ArrayList<String>()
        var cursor: String? = null
        var pageCount = 0
        while (pageCount < 20) {
            val url = buildString {
                append("https://api.notion.com/v1/blocks/$updatedPageId/children?page_size=100")
                val cur = cursor
                if (!cur.isNullOrEmpty()) {
                    append("&start_cursor=").append(WebDavClient.encodeSegment(cur))
                }
            }
            val (getCode, getBody) = executor("GET", url, null)
            if (getCode == 404) {
                return createNewPage(isFallbackAfter404 = true)
            }
            if (getCode !in 200..299) {
                throw IllegalStateException(
                    tr(context, R.string.publish_notion_api_error, "Notion API error (HTTP %1\$d): %2\$s", getCode, getBody.take(160))
                )
            }
            val obj = JSONObject(getBody)
            val results = obj.optJSONArray("results")
            if (results != null) {
                val offending = findUnsupportedNotionBlock(results)
                if (offending != null) {
                    return PublishOutcome(
                        success = false,
                        message = tr(
                            context,
                            R.string.publish_notion_unsupported_blocks_blocked,
                            "Overwrite stopped to prevent data loss: this Notion page contains unsupported blocks or nested children (%1\$s). Publish as a new page instead.",
                            offending
                        )
                    )
                }
                for (i in 0 until results.length()) {
                    val blk = results.optJSONObject(i) ?: continue
                    if (blk.optBoolean("archived", false) || blk.optBoolean("in_trash", false)) continue
                    val blkId = blk.optString("id", "").trim()
                    if (blkId.isNotEmpty()) existingBlockIds.add(blkId)
                }
            }
            val hasMore = obj.optBoolean("has_more", false)
            val nextCursor = if (obj.isNull("next_cursor")) "" else obj.optString("next_cursor", "")
            if (!hasMore || nextCursor.isEmpty()) break
            cursor = nextCursor
            pageCount++
        }

        if (chunks.isNotEmpty()) {
            appendChunks(updatedPageId, chunks, startChunkIndex = 0)
        }

        for ((idx, blkId) in existingBlockIds.withIndex()) {
            if (idx % 10 == 0) {
                onProgress(
                    tr(
                        context,
                        R.string.publish_notion_deleting_blocks,
                        "Deleting existing Notion blocks (%1\$d/%2\$d)...",
                        idx + 1,
                        existingBlockIds.size
                    )
                )
            }
            val (delCode, delBody) = executor("DELETE", "https://api.notion.com/v1/blocks/$blkId", null)
            if (delCode != 404 && delCode !in 200..299) {
                throw IllegalStateException(
                    tr(
                        context,
                        R.string.publish_notion_delete_block_error,
                        "Notion block delete error (HTTP %1\$d): %2\$s",
                        delCode,
                        delBody.take(160)
                    )
                )
            }
        }

        return PublishOutcome(
            success = true,
            message = tr(context, R.string.publish_notion_updated, "Existing Notion page updated!"),
            publishedUrl = pageUrl.ifEmpty { null },
            notionPageId = updatedPageId,
            notionAction = NotionPublishAction.UPDATED_EXISTING
        )
    }

    private fun publishToNotion(
        context: Context,
        req: PublishRequest,
        onProgress: (String) -> Unit
    ): PublishOutcome {
        val token = EditorSettings.notionToken.trim()
        val parentId = normalizeNotionPageId(
            req.notionParentPageIdOverride?.takeIf { it.isNotBlank() } ?: EditorSettings.notionParentPageId
        )
        val headers = mapOf("Notion-Version" to NOTION_API_VERSION)
        return publishToNotionWithExecutor(
            req = req,
            token = token,
            parentId = parentId,
            onProgress = onProgress,
            context = context
        ) { method, url, payloadJson ->
            val bodyBytes = payloadJson?.toByteArray(Charsets.UTF_8)
            val contentType = if (bodyBytes != null) "application/json; charset=utf-8" else "application/json"
            val (code, body, _) = executeRequest(
                method,
                url,
                "Bearer $token",
                bodyBytes,
                contentType,
                null,
                headers,
                context = context
            )
            code to body
        }
    }

    fun buildRichHtmlForClipboard(title: String, rawMarkdown: String): String {
        return "<h1>${MarkdownConverter.escapeHtmlText(title)}</h1>\n" + MarkdownConverter.toHtml(rawMarkdown)
    }

    internal fun copyAsRichHtml(
        context: Context,
        req: PublishRequest,
        onProgress: (String) -> Unit
    ): PublishOutcome {
        onProgress(context.getString(R.string.publish_html_converting))
        val htmlBody = buildRichHtmlForClipboard(req.title, req.rawMarkdown)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newHtmlText(req.title, req.rawMarkdown, htmlBody))
        return PublishOutcome(true, context.getString(R.string.publish_html_copied))
    }

    fun decodeBase64ToUtf8(encoded: String): String {
        val clean = buildString(encoded.length) {
            for (ch in encoded) {
                if (!ch.isWhitespace()) append(ch)
            }
        }
        if (clean.isEmpty()) return ""
        val out = ByteArrayOutputStream(clean.length * 3 / 4)
        var buffer = 0
        var bitsLeft = 0
        for (ch in clean) {
            if (ch == '=') break
            val val6 = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '+' -> 62
                '/' -> 63
                else -> continue
            }
            buffer = (buffer shl 6) or val6
            bitsLeft += 6
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                out.write((buffer shr bitsLeft) and 0xFF)
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    fun parseGitHubContentsJson(rawJson: String): List<GitHubContentItem> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()
        val arr = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> JSONArray().put(JSONObject(trimmed))
            else -> return emptyList()
        }
        val items = ArrayList<GitHubContentItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name", "")
            val path = obj.optString("path", name)
            val type = obj.optString("type", "file")
            val size = obj.optLong("size", 0L)
            val downloadUrl = if (obj.isNull("download_url")) {
                null
            } else {
                obj.optString("download_url", "").ifEmpty { null }
            }
            val sha = obj.optString("sha", "")
            if (name.isNotEmpty()) {
                items.add(GitHubContentItem(name, path, type, size, downloadUrl, sha))
            }
        }
        return items.sortedWith(
            compareBy<GitHubContentItem> { if (it.type == "dir") 0 else 1 }
                .thenBy { it.name.lowercase(Locale.US) }
        )
    }

    fun listGitHubContents(path: String? = null, context: Context? = null): RemoteFetchResult<List<GitHubContentItem>> {
        val repo = EditorSettings.ghOwnerRepo.trim().removePrefix("https://github.com/").trim('/')
        val token = EditorSettings.ghToken.trim()
        val branch = EditorSettings.ghBranch.trim().ifEmpty { "main" }
        if (repo.isEmpty() || token.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_github_not_configured, "Please configure GitHub repository and token first.")
            )
        }

        fun fetchDir(targetPath: String): Triple<Int, String, String> {
            val encodedPath = if (targetPath.isEmpty()) {
                ""
            } else {
                "/" + targetPath.split('/').filter { it.isNotEmpty() }.joinToString("/") { WebDavClient.encodeSegment(it) }
            }
            val url = "https://api.github.com/repos/$repo/contents$encodedPath?ref=${WebDavClient.encodeSegment(branch)}"
            return executeRequest(
                "GET",
                url,
                "Bearer $token",
                null,
                null,
                null,
                mapOf("Accept" to "application/vnd.github+json"),
                context = context
            )
        }

        return try {
            val targetPath = (path ?: EditorSettings.ghPostsDir).trim('/')
            var (code, body, _) = fetchDir(targetPath)
            if (path == null && targetPath.isNotEmpty() && code == 404) {
                val rootRes = fetchDir("")
                code = rootRes.first
                body = rootRes.second
            }
            if (code in 200..299) {
                RemoteFetchResult(true, parseGitHubContentsJson(body))
            } else {
                RemoteFetchResult(
                    false,
                    errorMessage = tr(context, R.string.publish_gh_api_error, "GitHub API error (HTTP %1\$d): %2\$s", code, body.take(180))
                )
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e, context))
        }
    }

    fun downloadGitHubFile(item: GitHubContentItem, context: Context? = null): RemoteFetchResult<String> {
        val repo = EditorSettings.ghOwnerRepo.trim().removePrefix("https://github.com/").trim('/')
        val token = EditorSettings.ghToken.trim()
        val branch = EditorSettings.ghBranch.trim().ifEmpty { "main" }
        if (repo.isEmpty() || token.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_github_not_configured, "Please configure GitHub repository and token first.")
            )
        }
        return try {
            val encodedPath = item.path.trim('/').split('/').filter { it.isNotEmpty() }
                .joinToString("/") { WebDavClient.encodeSegment(it) }
            val apiUrl = "https://api.github.com/repos/$repo/contents/$encodedPath?ref=${WebDavClient.encodeSegment(branch)}"
            val (code, body, _) = executeRequest(
                "GET",
                apiUrl,
                "Bearer $token",
                null,
                null,
                null,
                mapOf("Accept" to "application/vnd.github+json"),
                context = context
            )
            if (code !in 200..299) {
                return RemoteFetchResult(
                    false,
                    errorMessage = tr(context, R.string.publish_gh_api_error, "GitHub API error (HTTP %1\$d): %2\$s", code, body.take(180))
                )
            }
            val obj = JSONObject(body)
            val encoding = obj.optString("encoding", "")
            val content = obj.optString("content", "")
            if (encoding == "base64" && content.isNotEmpty()) {
                return RemoteFetchResult(true, decodeBase64ToUtf8(content))
            }
            val dlUrl = if (obj.isNull("download_url")) {
                item.downloadUrl
            } else {
                obj.optString("download_url", "").ifEmpty { item.downloadUrl }
            }
            if (!dlUrl.isNullOrBlank()) {
                val (rawCode, rawBody, _) = executeRequest(
                    "GET",
                    dlUrl,
                    "Bearer $token",
                    null,
                    null,
                    null,
                    mapOf("Accept" to "*/*"),
                    context = context
                )
                if (rawCode in 200..299) {
                    return RemoteFetchResult(true, rawBody)
                }
                return RemoteFetchResult(
                    false,
                    errorMessage = tr(context, R.string.publish_gh_raw_download_error, "GitHub raw download HTTP %1\$d: %2\$s", rawCode, rawBody.take(180))
                )
            }
            RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.err_remote_file_unavailable, "File content is unavailable.")
            )
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e, context))
        }
    }

    private fun extractNotionPlainText(arr: JSONArray?): String {
        if (arr == null) return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val raw = item.optString("plain_text", "").ifEmpty {
                item.optJSONObject("text")?.optString("content", "") ?: ""
            }
            if (raw.isNotEmpty()) sb.append(raw)
        }
        return sb.toString()
    }

    private fun extractNotionRichText(arr: JSONArray?): String {
        if (arr == null) return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val raw = item.optString("plain_text", "").ifEmpty {
                item.optJSONObject("text")?.optString("content", "") ?: ""
            }
            if (raw.isEmpty()) continue
            if (raw.isBlank()) {
                sb.append(raw)
                continue
            }
            var formatted = raw
            val ann = item.optJSONObject("annotations")
            if (ann != null) {
                if (ann.optBoolean("code", false)) formatted = "`$formatted`"
                if (ann.optBoolean("bold", false)) formatted = "**$formatted**"
                if (ann.optBoolean("italic", false)) formatted = "*$formatted*"
                if (ann.optBoolean("strikethrough", false)) formatted = "~~$formatted~~"
            }
            val href = if (item.isNull("href")) "" else item.optString("href", "")
            if (href.isNotEmpty()) {
                formatted = "[$formatted]($href)"
            }
            sb.append(formatted)
        }
        return sb.toString()
    }

    private fun parseNotionSearchResultsArray(results: JSONArray, out: MutableList<NotionPageSummary>) {
        for (i in 0 until results.length()) {
            val pageObj = results.optJSONObject(i) ?: continue
            if (pageObj.optBoolean("archived", false) || pageObj.optBoolean("in_trash", false)) continue
            val rawId = if (pageObj.isNull("id")) "" else pageObj.optString("id", "")
            val id = normalizeNotionPageId(rawId)
            if (id.isEmpty()) continue
            val lastEdited = pageObj.optString("last_edited_time", "")
            val parentObj = pageObj.optJSONObject("parent")
            val rawParentId = if (parentObj != null && !parentObj.isNull("page_id")) {
                parentObj.optString("page_id", "")
            } else {
                ""
            }
            val parentPageId = normalizeNotionPageId(rawParentId).ifEmpty { null }
            var title = ""
            val props = pageObj.optJSONObject("properties")
            if (props != null) {
                val keys = props.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val propObj = props.optJSONObject(key) ?: continue
                    if (propObj.optString("type", "") == "title") {
                        val titleArr = propObj.optJSONArray("title")
                        val extracted = extractNotionPlainText(titleArr).trim()
                        if (extracted.isNotEmpty()) {
                            title = extracted
                            break
                        }
                    }
                }
            }
            out.add(
                NotionPageSummary(
                    id = id,
                    title = title.ifEmpty { "Untitled" },
                    lastEditedTime = lastEdited,
                    parentPageId = parentPageId
                )
            )
        }
    }

    fun parseNotionSearchPagesJson(rawJson: String): List<NotionPageSummary> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()
        val results = JSONObject(trimmed).optJSONArray("results") ?: return emptyList()
        val pages = ArrayList<NotionPageSummary>(results.length())
        parseNotionSearchResultsArray(results, pages)
        return sortNotionPagesAsTree(pages)
    }

    fun sortNotionPagesAsTree(pages: List<NotionPageSummary>): List<NotionPageSummary> {
        if (pages.isEmpty()) return emptyList()
        val byNormalizedId = LinkedHashMap<String, NotionPageSummary>(pages.size)
        for (page in pages) {
            val key = normalizeNotionPageId(page.id)
            if (key.isEmpty()) continue
            val normParent = page.parentPageId?.let { normalizeNotionPageId(it) }?.ifEmpty { null }
            if (!byNormalizedId.containsKey(key)) {
                byNormalizedId[key] = page.copy(id = key, parentPageId = normParent)
            }
        }
        val roots = ArrayList<NotionPageSummary>()
        val childrenByParent = HashMap<String, ArrayList<NotionPageSummary>>()
        for ((normId, page) in byNormalizedId) {
            val normParent = page.parentPageId
            if (normParent != null && normParent != normId && byNormalizedId.containsKey(normParent)) {
                childrenByParent.getOrPut(normParent) { ArrayList() }.add(page)
            } else {
                roots.add(page)
            }
        }

        val ordered = ArrayList<NotionPageSummary>(byNormalizedId.size)
        val visited = HashSet<String>(byNormalizedId.size)
        fun visit(page: NotionPageSummary, depth: Int) {
            val normId = page.id
            if (!visited.add(normId)) return
            ordered.add(page.copy(depth = depth))
            val children = childrenByParent[normId] ?: return
            for (child in children) {
                visit(child, depth + 1)
            }
        }
        for (root in roots) {
            visit(root, 0)
        }
        for ((normId, page) in byNormalizedId) {
            if (!visited.contains(normId)) {
                visit(page, 0)
            }
        }
        return ordered
    }

    fun formatNotionTreePrefix(depth: Int): String = when {
        depth <= 0 -> ""
        depth == 1 -> "\u2514 "
        else -> "    ".repeat(minOf(depth - 1, 5)) + "\u2514 "
    }

    fun formatNotionPageTreeLabel(page: NotionPageSummary, includeDate: Boolean = false): String {
        val prefix = formatNotionTreePrefix(page.depth)
        val datePart = if (includeDate) page.lastEditedTime.take(10) else ""
        return if (datePart.isNotEmpty()) {
            "$prefix${page.title} ($datePart)"
        } else {
            "$prefix${page.title}"
        }
    }

    fun notionBlocksToMarkdown(rawJson: String): String {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return ""
        val blocks = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> JSONObject(trimmed).optJSONArray("results") ?: JSONArray()
            else -> return ""
        }
        val lines = ArrayList<String>(blocks.length())
        var numberedIndex = 0
        for (i in 0 until blocks.length()) {
            val block = blocks.optJSONObject(i) ?: continue
            val type = block.optString("type", "")
            if (type != "numbered_list_item") {
                numberedIndex = 0
            }
            val data = block.optJSONObject(type)
            when (type) {
                "heading_1" -> lines.add("# ${extractNotionRichText(data?.optJSONArray("rich_text"))}")
                "heading_2" -> lines.add("## ${extractNotionRichText(data?.optJSONArray("rich_text"))}")
                "heading_3" -> lines.add("### ${extractNotionRichText(data?.optJSONArray("rich_text"))}")
                "paragraph" -> lines.add(extractNotionRichText(data?.optJSONArray("rich_text")))
                "bulleted_list_item" -> lines.add("- ${extractNotionRichText(data?.optJSONArray("rich_text"))}")
                "numbered_list_item" -> {
                    numberedIndex++
                    lines.add("$numberedIndex. ${extractNotionRichText(data?.optJSONArray("rich_text"))}")
                }
                "to_do" -> {
                    val checked = data?.optBoolean("checked", false) ?: false
                    val prefix = if (checked) "- [x] " else "- [ ] "
                    lines.add(prefix + extractNotionRichText(data?.optJSONArray("rich_text")))
                }
                "code" -> {
                    val rawLang = if (data == null || data.isNull("language")) {
                        ""
                    } else {
                        data.optString("language", "")
                    }
                    val lang = rawLang.trim().lowercase(Locale.US).let {
                        if (it.isEmpty() || it == "plain text") "" else it
                    }
                    val codeText = extractNotionPlainText(data?.optJSONArray("rich_text"))
                    lines.add("```$lang\n$codeText\n```")
                }
                "quote" -> {
                    val quoteText = extractNotionRichText(data?.optJSONArray("rich_text"))
                    lines.add(quoteText.lines().joinToString("\n") { "> $it" })
                }
                "divider" -> lines.add("---")
            }
        }
        return lines.joinToString("\n")
    }

    internal fun listNotionPagesWithExecutor(
        context: Context? = null,
        executor: (method: String, url: String, payloadJson: String?) -> Pair<Int, String>
    ): RemoteFetchResult<List<NotionPageSummary>> {
        val allPages = ArrayList<NotionPageSummary>()
        var cursor: String? = null
        var pageCount = 0
        while (pageCount < 20) {
            val payloadObj = JSONObject().apply {
                put("filter", JSONObject().put("value", "page").put("property", "object"))
                put("sort", JSONObject().put("direction", "descending").put("timestamp", "last_edited_time"))
                put("page_size", 100)
                val currentCursor = cursor
                if (!currentCursor.isNullOrEmpty()) {
                    put("start_cursor", currentCursor)
                }
            }
            val (code, body) = executor("POST", "https://api.notion.com/v1/search", payloadObj.toString())
            if (code !in 200..299) {
                return RemoteFetchResult(
                    false,
                    errorMessage = tr(context, R.string.publish_notion_api_error, "Notion API error (HTTP %1\$d): %2\$s", code, body.take(180)),
                    httpStatusCode = code
                )
            }
            val obj = JSONObject(body)
            val results = obj.optJSONArray("results")
            if (results != null) {
                parseNotionSearchResultsArray(results, allPages)
            }
            val hasMore = obj.optBoolean("has_more", false)
            val nextCursor = if (obj.isNull("next_cursor")) "" else obj.optString("next_cursor", "")
            if (!hasMore || nextCursor.isEmpty() || nextCursor == cursor) break
            cursor = nextCursor
            pageCount++
        }
        return RemoteFetchResult(true, sortNotionPagesAsTree(allPages))
    }

    fun listNotionPages(overrideToken: String? = null, context: Context? = null): RemoteFetchResult<List<NotionPageSummary>> {
        val token = (overrideToken ?: EditorSettings.notionToken).trim()
        if (token.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_notion_not_configured, "Please configure Notion integration token first.")
            )
        }
        val headers = mapOf("Notion-Version" to NOTION_API_VERSION)
        return try {
            listNotionPagesWithExecutor(context = context) { method, url, payloadJson ->
                val bodyBytes = payloadJson?.toByteArray(Charsets.UTF_8)
                val (code, body, _) = executeRequest(
                    method,
                    url,
                    "Bearer $token",
                    bodyBytes,
                    "application/json; charset=utf-8",
                    null,
                    headers,
                    context = context
                )
                code to body
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e, context))
        }
    }

    fun downloadNotionPageAsMarkdown(pageId: String, context: Context? = null): RemoteFetchResult<String> {
        val token = EditorSettings.notionToken.trim()
        if (token.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_notion_not_configured, "Please configure Notion integration token first.")
            )
        }
        val cleanPageId = normalizeNotionPageId(pageId).ifEmpty { pageId.trim() }
        return try {
            val combined = JSONArray()
            var cursor: String? = null
            var pages = 0
            val headers = mapOf("Notion-Version" to "2022-06-28")
            while (pages < 20) {
                val url = buildString {
                    append("https://api.notion.com/v1/blocks/$cleanPageId/children?page_size=100")
                    val currentCursor = cursor
                    if (!currentCursor.isNullOrEmpty()) {
                        append("&start_cursor=").append(WebDavClient.encodeSegment(currentCursor))
                    }
                }
                val (code, body, _) = executeRequest("GET", url, "Bearer $token", null, "application/json", null, headers, context = context)
                if (code !in 200..299) {
                    return RemoteFetchResult(
                        false,
                        errorMessage = tr(context, R.string.publish_notion_api_error, "Notion API error (HTTP %1\$d): %2\$s", code, body.take(180))
                    )
                }
                val obj = JSONObject(body)
                val results = obj.optJSONArray("results")
                if (results != null) {
                    for (i in 0 until results.length()) {
                        combined.put(results.get(i))
                    }
                }
                val hasMore = obj.optBoolean("has_more", false)
                val nextCursor = if (obj.isNull("next_cursor")) "" else obj.optString("next_cursor", "")
                if (!hasMore || nextCursor.isEmpty()) break
                cursor = nextCursor
                pages++
            }
            RemoteFetchResult(true, notionBlocksToMarkdown(combined.toString()))
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e, context))
        }
    }

    internal fun createMissingNotionFoldersWithExecutor(
        rootParentPageId: String,
        folderTitles: List<String>,
        context: Context? = null,
        executor: (method: String, url: String, payloadJson: String?) -> Pair<Int, String>
    ): RemoteFetchResult<NotionDefaultFoldersResult> {
        val cleanRootId = normalizeNotionPageId(rootParentPageId)
        if (cleanRootId.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_notion_parent_required, "Please select or enter a Notion Parent Page ID first.")
            )
        }
        val existingChildTitles = HashSet<String>()
        var cursor: String? = null
        var pageCount = 0
        while (pageCount < 20) {
            val url = buildString {
                append("https://api.notion.com/v1/blocks/$cleanRootId/children?page_size=100")
                val cur = cursor
                if (!cur.isNullOrEmpty()) {
                    append("&start_cursor=").append(WebDavClient.encodeSegment(cur))
                }
            }
            val (code, body) = executor("GET", url, null)
            if (code !in 200..299) {
                return RemoteFetchResult(
                    false,
                    errorMessage = tr(context, R.string.publish_notion_api_error, "Notion API error (HTTP %1\$d): %2\$s", code, body.take(180)),
                    httpStatusCode = code
                )
            }
            val obj = JSONObject(body)
            val results = obj.optJSONArray("results")
            if (results != null) {
                for (i in 0 until results.length()) {
                    val blk = results.optJSONObject(i) ?: continue
                    if (blk.optBoolean("archived", false) || blk.optBoolean("in_trash", false)) continue
                    if (blk.optString("type", "") == "child_page") {
                        val title = blk.optJSONObject("child_page")?.optString("title", "")?.trim().orEmpty()
                        if (title.isNotEmpty()) {
                            existingChildTitles.add(title.lowercase(Locale.ROOT))
                        }
                    }
                }
            }
            val hasMore = obj.optBoolean("has_more", false)
            val nextCursor = if (obj.isNull("next_cursor")) "" else obj.optString("next_cursor", "")
            if (!hasMore || nextCursor.isEmpty()) break
            cursor = nextCursor
            pageCount++
        }

        val created = ArrayList<String>()
        val skipped = ArrayList<String>()
        for (rawTitle in folderTitles) {
            val title = rawTitle.trim()
            if (title.isEmpty()) continue
            val normalizedKey = title.lowercase(Locale.ROOT)
            if (existingChildTitles.contains(normalizedKey)) {
                skipped.add(title)
                continue
            }
            val payload = JSONObject().apply {
                put("parent", JSONObject().put("page_id", cleanRootId))
                put(
                    "properties",
                    JSONObject().put(
                        "title",
                        JSONObject().put(
                            "title",
                            JSONArray().put(
                                JSONObject().put("text", JSONObject().put("content", title))
                            )
                        )
                    )
                )
            }.toString()
            val (postCode, postBody) = executor("POST", "https://api.notion.com/v1/pages", payload)
            if (postCode !in 200..299) {
                return RemoteFetchResult(
                    false,
                    errorMessage = tr(context, R.string.publish_notion_api_error, "Notion API error (HTTP %1\$d): %2\$s", postCode, postBody.take(180)),
                    httpStatusCode = postCode
                )
            }
            existingChildTitles.add(normalizedKey)
            created.add(title)
        }
        return RemoteFetchResult(true, NotionDefaultFoldersResult(createdTitles = created, skippedTitles = skipped))
    }

    fun createMissingNotionFolders(
        token: String,
        rootParentPageId: String,
        folderTitles: List<String>,
        context: Context? = null
    ): RemoteFetchResult<NotionDefaultFoldersResult> {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_notion_not_configured, "Please configure Notion integration token first.")
            )
        }
        val headers = mapOf("Notion-Version" to NOTION_API_VERSION)
        return try {
            createMissingNotionFoldersWithExecutor(
                rootParentPageId = rootParentPageId,
                folderTitles = folderTitles,
                context = context
            ) { method, url, payloadJson ->
                val bodyBytes = payloadJson?.toByteArray(Charsets.UTF_8)
                val contentType = if (bodyBytes != null) "application/json; charset=utf-8" else "application/json"
                val (code, body, _) = executeRequest(
                    method,
                    url,
                    "Bearer $cleanToken",
                    bodyBytes,
                    contentType,
                    null,
                    headers,
                    context = context
                )
                code to body
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e, context))
        }
    }

    internal fun renameNotionPageWithExecutor(
        pageId: String,
        newTitle: String,
        context: Context? = null,
        executor: (method: String, url: String, payloadJson: String?) -> Pair<Int, String>
    ): RemoteFetchResult<String> {
        val cleanId = normalizeNotionPageId(pageId)
        val cleanTitle = newTitle.trim()
        if (cleanId.isEmpty() || cleanTitle.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.err_invalid_remote_name, "Please enter a valid name without '/'.")
            )
        }
        val payload = JSONObject().put(
            "properties",
            JSONObject().put(
                "title",
                JSONObject().put(
                    "title",
                    JSONArray().put(
                        JSONObject().put("text", JSONObject().put("content", cleanTitle))
                    )
                )
            )
        ).toString()
        val (code, body) = executor("PATCH", "https://api.notion.com/v1/pages/$cleanId", payload)
        return if (code in 200..299) {
            RemoteFetchResult(true, cleanTitle)
        } else {
            RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.publish_notion_api_error, "Notion API error (HTTP %1\$d): %2\$s", code, body.take(160)),
                httpStatusCode = code
            )
        }
    }

    fun renameNotionPage(pageId: String, newTitle: String, context: Context? = null): RemoteFetchResult<String> {
        val token = EditorSettings.notionToken.trim()
        if (token.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_notion_not_configured, "Please configure Notion integration token first.")
            )
        }
        val headers = mapOf("Notion-Version" to NOTION_API_VERSION)
        return try {
            renameNotionPageWithExecutor(pageId, newTitle, context) { method, url, payloadJson ->
                val bodyBytes = payloadJson?.toByteArray(Charsets.UTF_8)
                val (code, body, _) = executeRequest(
                    method,
                    url,
                    "Bearer $token",
                    bodyBytes,
                    "application/json; charset=utf-8",
                    null,
                    headers,
                    context = context
                )
                code to body
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e, context))
        }
    }

    internal fun deleteNotionPageWithExecutor(
        pageId: String,
        context: Context? = null,
        executor: (method: String, url: String, payloadJson: String?) -> Pair<Int, String>
    ): RemoteFetchResult<Unit> {
        val cleanId = normalizeNotionPageId(pageId)
        if (cleanId.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.err_unknown, "Unknown error")
            )
        }
        val payload = JSONObject().put("archived", true).toString()
        val (code, body) = executor("PATCH", "https://api.notion.com/v1/pages/$cleanId", payload)
        return if (code in 200..299) {
            RemoteFetchResult(true, Unit)
        } else {
            RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.publish_notion_api_error, "Notion API error (HTTP %1\$d): %2\$s", code, body.take(160)),
                httpStatusCode = code
            )
        }
    }

    fun deleteNotionPage(pageId: String, context: Context? = null): RemoteFetchResult<Unit> {
        val token = EditorSettings.notionToken.trim()
        if (token.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_notion_not_configured, "Please configure Notion integration token first.")
            )
        }
        val headers = mapOf("Notion-Version" to NOTION_API_VERSION)
        return try {
            deleteNotionPageWithExecutor(pageId, context) { method, url, payloadJson ->
                val bodyBytes = payloadJson?.toByteArray(Charsets.UTF_8)
                val (code, body, _) = executeRequest(
                    method,
                    url,
                    "Bearer $token",
                    bodyBytes,
                    "application/json; charset=utf-8",
                    null,
                    headers,
                    context = context
                )
                code to body
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e, context))
        }
    }

    private fun encodeGitHubPath(repoPath: String): String =
        repoPath.trim('/').split('/').filter { it.isNotEmpty() }.joinToString("/") { WebDavClient.encodeSegment(it) }

    internal fun deleteGitHubFileWithExecutor(
        repo: String,
        branch: String,
        item: GitHubContentItem,
        context: Context? = null,
        executor: (method: String, url: String, payloadJson: String?) -> Pair<Int, String>
    ): RemoteFetchResult<Unit> {
        val cleanRepo = repo.trim().removePrefix("https://github.com/").trim('/')
        val cleanBranch = branch.trim().ifEmpty { "main" }
        val cleanPath = item.path.trim('/')
        if (cleanRepo.isEmpty() || cleanPath.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_github_not_configured, "Please configure GitHub repository and token first.")
            )
        }
        val encodedPath = encodeGitHubPath(cleanPath)
        val encodedBranch = WebDavClient.encodeSegment(cleanBranch)
        var resolvedSha = item.sha.trim()
        if (resolvedSha.isEmpty()) {
            val (getCode, getBody) = executor("GET", "https://api.github.com/repos/$cleanRepo/contents/$encodedPath?ref=$encodedBranch", null)
            if (getCode !in 200..299) {
                return RemoteFetchResult(
                    false,
                    errorMessage = tr(context, R.string.publish_gh_api_error, "GitHub API error (HTTP %1\$d): %2\$s", getCode, getBody.take(180)),
                    httpStatusCode = getCode
                )
            }
            resolvedSha = JSONObject(getBody).optString("sha", "").trim()
        }
        if (resolvedSha.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.err_remote_file_unavailable, "File content is unavailable.")
            )
        }
        val deletePayload = JSONObject().apply {
            put("message", "Delete $cleanPath")
            put("sha", resolvedSha)
            put("branch", cleanBranch)
        }.toString()
        val (delCode, delBody) = executor("DELETE", "https://api.github.com/repos/$cleanRepo/contents/$encodedPath", deletePayload)
        return if (delCode in 200..299) {
            RemoteFetchResult(true, Unit)
        } else {
            RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.publish_gh_delete_failed, "Failed to delete GitHub file (HTTP %1\$d): %2\$s", delCode, delBody.take(180)),
                httpStatusCode = delCode
            )
        }
    }

    fun deleteGitHubFile(item: GitHubContentItem, context: Context? = null): RemoteFetchResult<Unit> {
        val repo = EditorSettings.ghOwnerRepo.trim().removePrefix("https://github.com/").trim('/')
        val token = EditorSettings.ghToken.trim()
        val branch = EditorSettings.ghBranch.trim().ifEmpty { "main" }
        if (repo.isEmpty() || token.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_github_not_configured, "Please configure GitHub repository and token first.")
            )
        }
        val headers = mapOf("Accept" to "application/vnd.github+json")
        return try {
            deleteGitHubFileWithExecutor(repo, branch, item, context) { method, url, payloadJson ->
                val bodyBytes = payloadJson?.toByteArray(Charsets.UTF_8)
                val contentType = if (bodyBytes != null) "application/json; charset=utf-8" else null
                val (code, body, _) = executeRequest(
                    method,
                    url,
                    "Bearer $token",
                    bodyBytes,
                    contentType,
                    null,
                    headers,
                    context = context
                )
                code to body
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e, context))
        }
    }

    internal fun renameGitHubFileWithExecutor(
        repo: String,
        branch: String,
        item: GitHubContentItem,
        newName: String,
        context: Context? = null,
        executor: (method: String, url: String, payloadJson: String?) -> Pair<Int, String>
    ): RemoteFetchResult<String> {
        val cleanRepo = repo.trim().removePrefix("https://github.com/").trim('/')
        val cleanBranch = branch.trim().ifEmpty { "main" }
        val cleanOldPath = item.path.trim('/')
        val cleanNewName = newName.trim()
        if (cleanNewName.isEmpty() || cleanNewName.contains('/') || cleanNewName.contains('\\')) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.err_invalid_remote_name, "Please enter a valid name without '/'.")
            )
        }
        val parentDir = cleanOldPath.substringBeforeLast('/', "")
        val newPath = if (parentDir.isEmpty()) cleanNewName else "$parentDir/$cleanNewName"
        if (newPath == cleanOldPath) {
            return RemoteFetchResult(true, newPath)
        }
        val encodedOldPath = encodeGitHubPath(cleanOldPath)
        val encodedNewPath = encodeGitHubPath(newPath)
        val encodedBranch = WebDavClient.encodeSegment(cleanBranch)

        val (getCode, getBody) = executor("GET", "https://api.github.com/repos/$cleanRepo/contents/$encodedOldPath?ref=$encodedBranch", null)
        if (getCode !in 200..299) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.publish_gh_api_error, "GitHub API error (HTTP %1\$d): %2\$s", getCode, getBody.take(180)),
                httpStatusCode = getCode
            )
        }
        val getObj = JSONObject(getBody)
        val resolvedSha = getObj.optString("sha", item.sha).trim()
        var cleanBase64 = ""
        if (getObj.optString("encoding", "") == "base64") {
            cleanBase64 = getObj.optString("content", "").filterNot { it.isWhitespace() }
        }
        if (cleanBase64.isEmpty()) {
            val dlUrl = if (getObj.isNull("download_url")) {
                item.downloadUrl
            } else {
                getObj.optString("download_url", "").ifEmpty { item.downloadUrl }
            }
            if (!dlUrl.isNullOrBlank()) {
                val (rawCode, rawBody) = executor("GET", dlUrl, null)
                if (rawCode in 200..299) {
                    cleanBase64 = Base64.encodeToString(rawBody.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                }
            }
        }
        if (resolvedSha.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.err_remote_file_unavailable, "File content is unavailable.")
            )
        }

        val putPayload = JSONObject().apply {
            put("message", "Rename $cleanOldPath to $newPath")
            put("content", cleanBase64)
            put("branch", cleanBranch)
        }.toString()
        val (putCode, putBody) = executor("PUT", "https://api.github.com/repos/$cleanRepo/contents/$encodedNewPath", putPayload)
        if (putCode !in 200..299) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.publish_gh_api_error, "GitHub API error (HTTP %1\$d): %2\$s", putCode, putBody.take(180)),
                httpStatusCode = putCode
            )
        }

        val deletePayload = JSONObject().apply {
            put("message", "Rename $cleanOldPath to $newPath (remove old)")
            put("sha", resolvedSha)
            put("branch", cleanBranch)
        }.toString()
        val (delCode, delBody) = executor("DELETE", "https://api.github.com/repos/$cleanRepo/contents/$encodedOldPath", deletePayload)
        if (delCode !in 200..299) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.publish_gh_delete_failed, "Failed to delete GitHub file (HTTP %1\$d): %2\$s", delCode, delBody.take(180)),
                httpStatusCode = delCode
            )
        }
        return RemoteFetchResult(true, newPath)
    }

    fun renameGitHubFile(item: GitHubContentItem, newName: String, context: Context? = null): RemoteFetchResult<String> {
        val repo = EditorSettings.ghOwnerRepo.trim().removePrefix("https://github.com/").trim('/')
        val token = EditorSettings.ghToken.trim()
        val branch = EditorSettings.ghBranch.trim().ifEmpty { "main" }
        if (repo.isEmpty() || token.isEmpty()) {
            return RemoteFetchResult(
                false,
                errorMessage = tr(context, R.string.toast_github_not_configured, "Please configure GitHub repository and token first.")
            )
        }
        val headers = mapOf("Accept" to "application/vnd.github+json")
        return try {
            renameGitHubFileWithExecutor(repo, branch, item, newName, context) { method, url, payloadJson ->
                val bodyBytes = payloadJson?.toByteArray(Charsets.UTF_8)
                val contentType = if (bodyBytes != null) "application/json; charset=utf-8" else null
                val (code, body, _) = executeRequest(
                    method,
                    url,
                    "Bearer $token",
                    bodyBytes,
                    contentType,
                    null,
                    headers,
                    context = context
                )
                code to body
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e, context))
        }
    }
}