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

enum class PublishTargetType(val label: String) {
    WORDPRESS("워드프레스 (WordPress - 이미지 자동 업로드)"),
    GITHUB("GitHub 블로그 (.md + 이미지 저장소 커밋)"),
    NOTION("Notion (노션 상위 페이지에 하위 문서 생성)")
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
    val notionPageId: String? = null,
    val overwriteExistingNotionPage: Boolean = false,
    val notionParentPageIdOverride: String? = null
)

data class PublishOutcome(
    val success: Boolean,
    val message: String,
    val publishedUrl: String? = null,
    val notionPageId: String? = null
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

    private fun formatExceptionDetail(e: Throwable): String {
        val sb = StringBuilder()
        var cur: Throwable? = e
        var depth = 0
        while (cur != null && depth < 4) {
            if (depth > 0) sb.append("\n원인: ")
            sb.append("${cur.javaClass.simpleName}: ${cur.message ?: "(메시지 없음)"}")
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
                PublishTargetType.NOTION -> publishToNotion(req, onProgress)
            }
        } catch (e: Exception) {
            PublishOutcome(false, formatExceptionDetail(e))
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

    fun testWordPressConnection(): PublishOutcome {
        val siteUrl = normalizeWordPressRoot(EditorSettings.wpSiteUrl)
        val user = EditorSettings.wpUsername.trim()
        val appPass = EditorSettings.wpAppPassword.trim()
        if (siteUrl.isEmpty() || user.isEmpty() || appPass.isEmpty()) {
            return PublishOutcome(false, "워드프레스 사이트 주소, 아이디, 애플리케이션 비밀번호를 먼저 입력하세요.")
        }
        val authHeader = basicAuth(user, appPass)
        var resolvedIpInfo = ""
        return try {
            val host = URL(siteUrl).host
            resolvedIpInfo = try {
                val addrs = InetAddress.getAllByName(host).joinToString(", ") { it.hostAddress ?: "" }
                "DNS($host -> $addrs)"
            } catch (dnsEx: Exception) {
                "DNS 실패($host): ${dnsEx.message}"
            }

            val candidates = listOf(
                "$siteUrl/wp-json/wp/v2/users/me",
                "$siteUrl/?rest_route=/wp/v2/users/me"
            )
            var lastDiag = ""
            for (ep in candidates) {
                val (code, body, finalUrl) = executeRequest("GET", ep, authHeader, null, "application/json", null)
                if (code in 200..299) {
                    val name = try { JSONObject(body).optString("name", user) } catch (_: Exception) { user }
                    return PublishOutcome(true, "연결 성공! 계정: $name\n$resolvedIpInfo\n경로: $finalUrl")
                }
                lastDiag = "HTTP $code [$ep]\n응답: ${body.take(180)}"
                if (code != 404) break
            }
            PublishOutcome(false, "연결 실패 ($resolvedIpInfo)\n$lastDiag")
        } catch (e: Exception) {
            PublishOutcome(false, "접속 실패 [$siteUrl]\n$resolvedIpInfo\n${formatExceptionDetail(e)}")
        }
    }

    fun testGitHubConnection(): PublishOutcome {
        val repo = EditorSettings.ghOwnerRepo.trim().removePrefix("https://github.com/").trim('/')
        val token = EditorSettings.ghToken.trim()
        if (repo.isEmpty() || token.isEmpty()) {
            return PublishOutcome(false, "GitHub 저장소(owner/repo)와 Personal Access Token을 먼저 입력하세요.")
        }
        return try {
            val (code, body, _) = executeRequest(
                "GET",
                "https://api.github.com/repos/$repo",
                "Bearer $token",
                null,
                "application/json",
                null
            )
            if (code in 200..299) {
                val fullName = try { JSONObject(body).optString("full_name", repo) } catch (_: Exception) { repo }
                PublishOutcome(true, "GitHub 연결 성공! 저장소: $fullName")
            } else {
                PublishOutcome(false, "GitHub 연결 실패 (HTTP $code)\n응답: ${body.take(180)}")
            }
        } catch (e: Exception) {
            PublishOutcome(false, "GitHub 접속 실패 [$repo]\n${formatExceptionDetail(e)}")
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

    fun testNotionConnection(): PublishOutcome {
        val token = EditorSettings.notionToken.trim()
        val parentId = normalizeNotionPageId(EditorSettings.notionParentPageId)
        if (token.isEmpty() || parentId.isEmpty()) {
            return PublishOutcome(false, "Notion Integration Token과 상위 Page ID를 먼저 입력하세요.")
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
                notionHeaders
            )
            if (meCode !in 200..299) {
                return PublishOutcome(false, "Notion 토큰 인증 실패 (HTTP $meCode)\n응답: ${meBody.take(180)}")
            }
            val botName = try { JSONObject(meBody).optString("name", "Integration") } catch (_: Exception) { "Integration" }
            val (pageCode, pageBody, _) = executeRequest(
                "GET",
                "https://api.notion.com/v1/pages/$parentId",
                "Bearer $token",
                null,
                "application/json",
                null,
                notionHeaders
            )
            if (pageCode in 200..299) {
                PublishOutcome(true, "Notion 연결 성공!\n통합: $botName\n대상 페이지 접근 권한 확인됨")
            } else {
                PublishOutcome(false, "Notion 페이지 접근 실패 (HTTP $pageCode)\n대상 페이지 우측 상단 ••• > Connections에서 통합을 연결했는지 확인하세요.\n응답: ${pageBody.take(140)}")
            }
        } catch (e: Exception) {
            PublishOutcome(false, "Notion 접속 실패\n${formatExceptionDetail(e)}")
        }
    }

    private fun executeRequest(
        method: String,
        urlString: String,
        authHeader: String?,
        bodyBytes: ByteArray?,
        contentType: String?,
        contentDisposition: String?,
        extraHeaders: Map<String, String> = emptyMap()
    ): Triple<Int, String, String> {
        var currentUrl = urlString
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
                if (authHeader != null) setRequestProperty("Authorization", authHeader)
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
                        currentUrl = URL(url, loc).toString()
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
        throw IllegalStateException("리다이렉트 횟수 초과: $currentUrl")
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
                ?: throw IllegalStateException("이미지 파일을 읽을 수 없습니다: $name")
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
            return PublishOutcome(false, "워드프레스 사이트 주소, 아이디, 애플리케이션 비밀번호를 먼저 설정하세요.")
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

            onProgress("이미지 최적화 중 (${idx + 1}/${images.size})...")
            val resolved = resolveLocalImage(context, imgRef.path, req.webDavFileUrl) ?: continue

            val kb = max(1, resolved.bytes.size / 1024)
            onProgress("이미지 업로드 중 (${idx + 1}/${images.size}, ${kb}KB)...")

            val asciiSafeName = resolved.fileName.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            val disp = """attachment; filename="$asciiSafeName""""
            val mediaEndpoints = listOf("$siteUrl/wp-json/wp/v2/media", "$siteUrl/?rest_route=/wp/v2/media")

            var respJsonStr = ""
            var mediaOk = false
            var lastErr = ""
            for (ep in mediaEndpoints) {
                val (code, body, _) = executeRequest("POST", ep, authHeader, resolved.bytes, resolved.mimeType, disp)
                if (code in 200..299) {
                    respJsonStr = body
                    mediaOk = true
                    break
                }
                lastErr = "HTTP $code [$ep]: ${body.take(150)}"
                if (code != 404) break
            }
            if (!mediaOk) {
                throw IllegalStateException("미디어 업로드 실패 -> $lastErr")
            }

            val sourceUrl = JSONObject(respJsonStr).optString("source_url", "")
            if (sourceUrl.isNotEmpty()) {
                uploadedCache[imgRef.path] = sourceUrl
                processedMd = processedMd.replace(imgRef.path, sourceUrl)
                uploadedCount++
            }
        }

        onProgress("워드프레스 본문 전송 중 ($siteUrl)...")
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
            val (code, body, _) = executeRequest("POST", ep, authHeader, payload, "application/json; charset=utf-8", null)
            if (code in 200..299) {
                postResp = body
                postOk = true
                break
            }
            lastPostErr = "HTTP $code [$ep]: ${body.take(180)}"
            if (code != 404) break
        }
        if (!postOk) {
            throw IllegalStateException("글 게시 실패 -> $lastPostErr")
        }

        val postObj = JSONObject(postResp)
        val link = postObj.optString("link", "")
        val statusLabel = if (req.isDraft) "임시글(Draft)" else "공개 글(Publish)"
        val imgNote = if (uploadedCount > 0) " (이미지 ${uploadedCount}장 업로드 포함)" else ""
        return PublishOutcome(true, "워드프레스 $statusLabel 등록 완료!$imgNote", link.ifEmpty { null })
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
            return PublishOutcome(false, "GitHub 저장소(owner/repo)와 Personal Access Token을 먼저 설정하세요.")
        }

        var processedMd = req.rawMarkdown
        val images = MarkdownConverter.extractImages(processedMd)
        val dateStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        var uploadedImgCount = 0

        for ((idx, imgRef) in images.withIndex()) {
            if (imgRef.path.startsWith("http://", true) || imgRef.path.startsWith("https://", true)) continue
            onProgress("GitHub 이미지 커밋 중 (${idx + 1}/${images.size})...")
            val resolved = resolveLocalImage(context, imgRef.path, req.webDavFileUrl) ?: continue
            val safeName = "${dateStamp}_" + resolved.fileName.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            val repoImgPath = if (imagesDir.isEmpty()) safeName else "$imagesDir/$safeName"

            putGitHubFile(repo, branch, token, repoImgPath, resolved.bytes, "Upload image $safeName")
            processedMd = processedMd.replace(imgRef.path, "/$repoImgPath")
            uploadedImgCount++
        }

        onProgress("GitHub 마크다운 포스트 커밋 중...")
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
            fetchGitHubFileSha(repo, branch, token, candidate) != null
        }

        val respJson = putGitHubFile(
            repo,
            branch,
            token,
            repoPostPath,
            processedMd.toByteArray(Charsets.UTF_8),
            "Publish post: ${req.title}",
            allowOverwrite = allowOverwrite
        )
        val htmlUrl = JSONObject(respJson).optJSONObject("content")?.optString("html_url", "") ?: ""
        val imgNote = if (uploadedImgCount > 0) " (이미지 ${uploadedImgCount}장 포함)" else ""
        return PublishOutcome(true, "GitHub 커밋 완료: $repoPostPath$imgNote", htmlUrl.ifEmpty { null })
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
        repoPath: String
    ): String? {
        val encodedPath = repoPath.split('/').joinToString("/") { WebDavClient.encodeSegment(it) }
        val apiUrl = "https://api.github.com/repos/$repo/contents/$encodedPath?ref=$branch"
        val (getCode, getBody, _) = executeRequest("GET", apiUrl, "Bearer $token", null, null, null)
        return if (getCode == 200) {
            JSONObject(getBody).optString("sha", "").ifEmpty { null }
        } else {
            null
        }
    }

    private fun putGitHubFile(
        repo: String,
        branch: String,
        token: String,
        repoPath: String,
        contentBytes: ByteArray,
        commitMessage: String,
        allowOverwrite: Boolean = true
    ): String {
        val encodedPath = repoPath.split('/').joinToString("/") { WebDavClient.encodeSegment(it) }
        val auth = "Bearer $token"

        val existingSha = if (allowOverwrite) {
            fetchGitHubFileSha(repo, branch, token, repoPath)
        } else {
            null
        }

        val putUrl = "https://api.github.com/repos/$repo/contents/$encodedPath"
        val bodyObj = JSONObject().apply {
            put("message", commitMessage)
            put("content", Base64.encodeToString(contentBytes, Base64.NO_WRAP))
            put("branch", branch)
            if (existingSha != null) put("sha", existingSha)
        }
        val payload = bodyObj.toString().toByteArray(Charsets.UTF_8)

        val (putCode, putResp, _) = executeRequest("PUT", putUrl, auth, payload, "application/json; charset=utf-8", null)
        if (putCode !in 200..299) {
            throw IllegalStateException("GitHub API 오류 (HTTP $putCode): ${putResp.take(150)}")
        }
        return putResp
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

    internal fun publishToNotionWithExecutor(
        req: PublishRequest,
        token: String,
        parentId: String,
        onProgress: (String) -> Unit,
        executor: (method: String, url: String, payloadJson: String?) -> Pair<Int, String>
    ): PublishOutcome {
        val cleanToken = token.trim()
        val cleanParentId = normalizeNotionPageId(parentId)
        if (cleanToken.isEmpty()) {
            return PublishOutcome(false, "Notion Integration Token과 상위 Page ID를 먼저 설정하세요.")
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
                onProgress("Notion 본문 블록 기록 중 (${idx + 1}/${chunksToAppend.size})...")
                val chunkPayload = JSONObject().put("children", chunksToAppend[idx]).toString()
                val (appendCode, appendBody) = executor(
                    "PATCH",
                    "https://api.notion.com/v1/blocks/$pageId/children",
                    chunkPayload
                )
                if (appendCode !in 200..299) {
                    throw IllegalStateException("Notion API 오류 (HTTP $appendCode): ${appendBody.take(160)}")
                }
            }
        }

        fun createNewPage(isFallbackAfter404: Boolean): PublishOutcome {
            if (cleanParentId.isEmpty()) {
                return PublishOutcome(false, "Notion Integration Token과 상위 Page ID를 먼저 설정하세요.")
            }
            onProgress(
                if (isFallbackAfter404) "기존 Notion 페이지를 찾을 수 없어 새 페이지로 생성 중..."
                else "Notion 페이지 블록 변환 및 생성 중..."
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
                throw IllegalStateException("Notion API 오류 (HTTP $code): ${body.take(160)}")
            }
            val respObj = JSONObject(body)
            val createdId = normalizeNotionPageId(respObj.optString("id", ""))
            val pageUrl = respObj.optString("url", "")
            if (chunks.size > 1 && createdId.isNotEmpty()) {
                appendChunks(createdId, chunks, startChunkIndex = 1)
            }
            val msg = if (isFallbackAfter404) {
                "기존 Notion 페이지가 삭제되어 새 페이지로 생성했습니다."
            } else {
                "Notion 새 페이지 생성 완료!"
            }
            return PublishOutcome(
                success = true,
                message = msg,
                publishedUrl = pageUrl.ifEmpty { null },
                notionPageId = createdId.ifEmpty { null }
            )
        }

        val existingPageId = req.notionPageId?.let { normalizeNotionPageId(it) }.orEmpty()
        if (!req.overwriteExistingNotionPage || existingPageId.isEmpty()) {
            return createNewPage(isFallbackAfter404 = false)
        }

        onProgress("기존 Notion 페이지 제목 업데이트 중...")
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
            throw IllegalStateException("Notion API 오류 (HTTP $patchCode): ${patchBody.take(160)}")
        }
        val patchObj = try { JSONObject(patchBody) } catch (_: Exception) { JSONObject() }
        val updatedPageId = normalizeNotionPageId(patchObj.optString("id", existingPageId)).ifEmpty { existingPageId }
        val pageUrl = patchObj.optString("url", "")

        onProgress("기존 Notion 페이지 블록 정리 중...")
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
                throw IllegalStateException("Notion API 오류 (HTTP $getCode): ${getBody.take(160)}")
            }
            val obj = JSONObject(getBody)
            val results = obj.optJSONArray("results")
            if (results != null) {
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

        for ((idx, blkId) in existingBlockIds.withIndex()) {
            if (idx % 10 == 0) {
                onProgress("기존 Notion 블록 삭제 중 (${idx + 1}/${existingBlockIds.size})...")
            }
            val (delCode, delBody) = executor("DELETE", "https://api.notion.com/v1/blocks/$blkId", null)
            if (delCode != 404 && delCode !in 200..299) {
                throw IllegalStateException("Notion 블록 삭제 오류 (HTTP $delCode): ${delBody.take(160)}")
            }
        }

        if (chunks.isNotEmpty()) {
            appendChunks(updatedPageId, chunks, startChunkIndex = 0)
        }

        return PublishOutcome(
            success = true,
            message = "Notion 기존 페이지 업데이트 완료!",
            publishedUrl = pageUrl.ifEmpty { null },
            notionPageId = updatedPageId
        )
    }

    private fun publishToNotion(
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
            onProgress = onProgress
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
                headers
            )
            code to body
        }
    }

    private fun copyAsRichHtml(
        context: Context,
        req: PublishRequest,
        onProgress: (String) -> Unit
    ): PublishOutcome {
        onProgress("HTML 서식 변환 및 클립보드 복사 중...")
        val htmlBody = "<h1>${req.title}</h1>\n" + MarkdownConverter.toHtml(req.rawMarkdown)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newHtmlText(req.title, req.rawMarkdown, htmlBody))
        return PublishOutcome(true, "서식 포함 HTML이 클립보드에 복사되었습니다. 네이버 블로그티스토리 에디터에 그대로 붙여넣으세요.")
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

    fun listGitHubContents(path: String? = null): RemoteFetchResult<List<GitHubContentItem>> {
        val repo = EditorSettings.ghOwnerRepo.trim().removePrefix("https://github.com/").trim('/')
        val token = EditorSettings.ghToken.trim()
        val branch = EditorSettings.ghBranch.trim().ifEmpty { "main" }
        if (repo.isEmpty() || token.isEmpty()) {
            return RemoteFetchResult(false, errorMessage = "GitHub repository and token are not configured.")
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
                mapOf("Accept" to "application/vnd.github+json")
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
                RemoteFetchResult(false, errorMessage = "GitHub API HTTP $code: ${body.take(180)}")
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e))
        }
    }

    fun downloadGitHubFile(item: GitHubContentItem): RemoteFetchResult<String> {
        val repo = EditorSettings.ghOwnerRepo.trim().removePrefix("https://github.com/").trim('/')
        val token = EditorSettings.ghToken.trim()
        val branch = EditorSettings.ghBranch.trim().ifEmpty { "main" }
        if (repo.isEmpty() || token.isEmpty()) {
            return RemoteFetchResult(false, errorMessage = "GitHub repository and token are not configured.")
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
                mapOf("Accept" to "application/vnd.github+json")
            )
            if (code !in 200..299) {
                return RemoteFetchResult(false, errorMessage = "GitHub API HTTP $code: ${body.take(180)}")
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
                    mapOf("Accept" to "*/*")
                )
                if (rawCode in 200..299) {
                    return RemoteFetchResult(true, rawBody)
                }
                return RemoteFetchResult(false, errorMessage = "GitHub raw download HTTP $rawCode: ${rawBody.take(180)}")
            }
            RemoteFetchResult(false, errorMessage = "File content is unavailable.")
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e))
        }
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

    fun parseNotionSearchPagesJson(rawJson: String): List<NotionPageSummary> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()
        val results = JSONObject(trimmed).optJSONArray("results") ?: return emptyList()
        val pages = ArrayList<NotionPageSummary>(results.length())
        for (i in 0 until results.length()) {
            val pageObj = results.optJSONObject(i) ?: continue
            val id = pageObj.optString("id", "")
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
                        val extracted = buildString {
                            if (titleArr != null) {
                                for (j in 0 until titleArr.length()) {
                                    val tItem = titleArr.optJSONObject(j) ?: continue
                                    append(
                                        tItem.optString("plain_text", "").ifEmpty {
                                            tItem.optJSONObject("text")?.optString("content", "") ?: ""
                                        }
                                    )
                                }
                            }
                        }.trim()
                        if (extracted.isNotEmpty()) {
                            title = extracted
                            break
                        }
                    }
                }
            }
            pages.add(
                NotionPageSummary(
                    id = id,
                    title = title.ifEmpty { "Untitled" },
                    lastEditedTime = lastEdited,
                    parentPageId = parentPageId
                )
            )
        }
        return sortNotionPagesAsTree(pages)
    }

    fun sortNotionPagesAsTree(pages: List<NotionPageSummary>): List<NotionPageSummary> {
        if (pages.isEmpty()) return emptyList()
        val byNormalizedId = LinkedHashMap<String, NotionPageSummary>(pages.size)
        for (page in pages) {
            val key = normalizeNotionPageId(page.id)
            if (!byNormalizedId.containsKey(key)) {
                byNormalizedId[key] = page
            }
        }
        val roots = ArrayList<NotionPageSummary>()
        val childrenByParent = HashMap<String, ArrayList<NotionPageSummary>>()
        for ((normId, page) in byNormalizedId) {
            val normParent = page.parentPageId?.let { normalizeNotionPageId(it) }?.ifEmpty { null }
            if (normParent != null && normParent != normId && byNormalizedId.containsKey(normParent)) {
                childrenByParent.getOrPut(normParent) { ArrayList() }.add(page)
            } else {
                roots.add(page)
            }
        }

        val ordered = ArrayList<NotionPageSummary>(byNormalizedId.size)
        val visited = HashSet<String>(byNormalizedId.size)
        fun visit(page: NotionPageSummary, depth: Int) {
            val normId = normalizeNotionPageId(page.id)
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

    fun formatNotionPageTreeLabel(page: NotionPageSummary, includeDate: Boolean = false): String {
        val prefix = if (page.depth > 0) "  ".repeat(page.depth - 1) + "\u2514 " else ""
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
                    val lang = data?.optString("language", "").orEmpty().let {
                        if (it == "plain text") "" else it
                    }
                    val codeText = extractNotionRichText(data?.optJSONArray("rich_text"))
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

    fun listNotionPages(overrideToken: String? = null): RemoteFetchResult<List<NotionPageSummary>> {
        val token = (overrideToken ?: EditorSettings.notionToken).trim()
        if (token.isEmpty()) {
            return RemoteFetchResult(false, errorMessage = "Notion integration token is not configured.")
        }
        return try {
            val payload = JSONObject().apply {
                put("filter", JSONObject().put("value", "page").put("property", "object"))
                put("sort", JSONObject().put("direction", "descending").put("timestamp", "last_edited_time"))
                put("page_size", 100)
            }.toString().toByteArray(Charsets.UTF_8)
            val (code, body, _) = executeRequest(
                "POST",
                "https://api.notion.com/v1/search",
                "Bearer $token",
                payload,
                "application/json; charset=utf-8",
                null,
                mapOf("Notion-Version" to "2022-06-28")
            )
            if (code in 200..299) {
                RemoteFetchResult(true, parseNotionSearchPagesJson(body))
            } else {
                RemoteFetchResult(false, errorMessage = "Notion API HTTP $code: ${body.take(180)}", httpStatusCode = code)
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e))
        }
    }

    fun downloadNotionPageAsMarkdown(pageId: String): RemoteFetchResult<String> {
        val token = EditorSettings.notionToken.trim()
        if (token.isEmpty()) {
            return RemoteFetchResult(false, errorMessage = "Notion integration token is not configured.")
        }
        return try {
            val combined = JSONArray()
            var cursor: String? = null
            var pages = 0
            val headers = mapOf("Notion-Version" to "2022-06-28")
            while (pages < 20) {
                val url = buildString {
                    append("https://api.notion.com/v1/blocks/$pageId/children?page_size=100")
                    val currentCursor = cursor
                    if (!currentCursor.isNullOrEmpty()) {
                        append("&start_cursor=").append(WebDavClient.encodeSegment(currentCursor))
                    }
                }
                val (code, body, _) = executeRequest("GET", url, "Bearer $token", null, "application/json", null, headers)
                if (code !in 200..299) {
                    return RemoteFetchResult(false, errorMessage = "Notion API HTTP $code: ${body.take(180)}")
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
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e))
        }
    }

    internal fun createMissingNotionFoldersWithExecutor(
        rootParentPageId: String,
        folderTitles: List<String>,
        executor: (method: String, url: String, payloadJson: String?) -> Pair<Int, String>
    ): RemoteFetchResult<NotionDefaultFoldersResult> {
        val cleanRootId = normalizeNotionPageId(rootParentPageId)
        if (cleanRootId.isEmpty()) {
            return RemoteFetchResult(false, errorMessage = "Notion parent Page ID is not configured.")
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
                return RemoteFetchResult(false, errorMessage = "Notion API HTTP $code: ${body.take(180)}", httpStatusCode = code)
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
                return RemoteFetchResult(false, errorMessage = "Notion API HTTP $postCode: ${postBody.take(180)}", httpStatusCode = postCode)
            }
            existingChildTitles.add(normalizedKey)
            created.add(title)
        }
        return RemoteFetchResult(true, NotionDefaultFoldersResult(createdTitles = created, skippedTitles = skipped))
    }

    fun createMissingNotionFolders(
        token: String,
        rootParentPageId: String,
        folderTitles: List<String>
    ): RemoteFetchResult<NotionDefaultFoldersResult> {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return RemoteFetchResult(false, errorMessage = "Notion integration token is not configured.")
        }
        val headers = mapOf("Notion-Version" to NOTION_API_VERSION)
        return try {
            createMissingNotionFoldersWithExecutor(
                rootParentPageId = rootParentPageId,
                folderTitles = folderTitles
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
                    headers
                )
                code to body
            }
        } catch (e: Exception) {
            RemoteFetchResult(false, errorMessage = formatExceptionDetail(e))
        }
    }
}