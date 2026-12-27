package com.custom.unlimitededitor

import android.content.Context
import android.util.Base64
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class WebDavItem(
    val name: String,
    val fullUrl: String,
    val isDirectory: Boolean,
    val sizeBytes: Long
)

data class WebDavDownloadResult(
    val bytes: ByteArray,
    val etag: String?
)

object WebDavClient {

    private fun buildAuthHeader(username: String, password: String): String {
        val raw = "$username:$password".toByteArray(Charsets.UTF_8)
        return "Basic " + Base64.encodeToString(raw, Base64.NO_WRAP)
    }

    fun normalizeDirUrl(rawUrl: String): String {
        var trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed = "https://$trimmed"
        }
        return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
    }

    fun encodeSegment(segment: String): String {
        return URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
    }

    fun buildRenamedUrl(sourceUrl: String, newName: String): String {
        val cleanName = newName.trim()
        if (cleanName.isEmpty() || cleanName.contains('/') || cleanName.contains('\\')) {
            throw IllegalArgumentException("Invalid name")
        }
        val isDir = sourceUrl.endsWith("/")
        val trimmed = sourceUrl.trimEnd('/')
        val slashIdx = trimmed.lastIndexOf('/')
        if (slashIdx <= "https://".length) {
            throw IllegalArgumentException("Invalid source URL")
        }
        val base = trimmed.substring(0, slashIdx + 1)
        val encoded = encodeSegment(cleanName)
        return if (isDir) "$base$encoded/" else "$base$encoded"
    }

    fun isInsecureHttpWithCredentials(url: String, username: String, password: String): Boolean =
        url.trim().startsWith("http://", ignoreCase = true) && (username.isNotEmpty() || password.isNotEmpty())

    internal fun createConfiguredSocket(
        host: String,
        port: Int,
        isHttps: Boolean,
        sslSocketFactory: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
    ): Socket {
        if (!isHttps) {
            return Socket(host, port).apply { soTimeout = 15_000 }
        }
        val sslSocket = sslSocketFactory.createSocket(host, port) as SSLSocket
        try {
            sslSocket.soTimeout = 15_000
            val params = sslSocket.sslParameters
            params.endpointIdentificationAlgorithm = "HTTPS"
            sslSocket.sslParameters = params
            sslSocket.startHandshake()
            return sslSocket
        } catch (e: Exception) {
            try { sslSocket.close() } catch (_: Exception) { }
            throw e
        }
    }

    fun deleteResource(
        resourceUrl: String,
        username: String,
        password: String,
        context: Context? = null
    ) {
        val url = URL(resourceUrl)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = 10_000
            readTimeout = 20_000
            if (username.isNotEmpty() || password.isNotEmpty()) {
                setRequestProperty("Authorization", buildAuthHeader(username, password))
            }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val respMsg = conn.responseMessage ?: ""
                val msg = context?.getString(R.string.err_webdav_server_response, "HTTP $code ($respMsg)")
                    ?: "Delete failed HTTP $code ($respMsg)"
                throw IllegalStateException(msg)
            }
        } finally {
            conn.disconnect()
        }
    }

    fun renameResource(
        sourceUrl: String,
        newName: String,
        username: String,
        password: String,
        context: Context? = null
    ): String {
        val destUrl = buildRenamedUrl(sourceUrl, newName)
        if (destUrl == sourceUrl) return destUrl
        val url = URL(sourceUrl)
        val isHttps = url.protocol.equals("https", ignoreCase = true)
        val host = url.host
        val port = if (url.port > 0) url.port else if (isHttps) 443 else 80
        val rawPath: String = try {
            url.toURI().rawPath ?: ""
        } catch (_: Exception) {
            url.path ?: ""
        }
        val path = rawPath.ifEmpty { "/" }

        val socket: Socket = createConfiguredSocket(host, port, isHttps)

        try {
            val sb = StringBuilder()
            sb.append("MOVE ").append(path).append(" HTTP/1.1\r\n")
            sb.append("Host: ").append(host).append(if ((isHttps && port != 443) || (!isHttps && port != 80)) ":$port" else "").append("\r\n")
            sb.append("Destination: ").append(destUrl).append("\r\n")
            sb.append("Overwrite: F\r\n")
            sb.append("Content-Length: 0\r\n")
            if (username.isNotEmpty() || password.isNotEmpty()) {
                sb.append("Authorization: ").append(buildAuthHeader(username, password)).append("\r\n")
            }
            sb.append("Connection: close\r\n\r\n")

            val out = socket.getOutputStream()
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            out.flush()

            val inp = socket.getInputStream()
            val headerBytes = ByteArrayOutputStream()
            var prev3 = 0
            var prev2 = 0
            var prev1 = 0
            while (true) {
                val b = inp.read()
                if (b < 0) break
                headerBytes.write(b)
                if (prev3 == 13 && prev2 == 10 && prev1 == 13 && b == 10) break
                prev3 = prev2; prev2 = prev1; prev1 = b
            }

            val headerStr = headerBytes.toString("ISO-8859-1")
            val statusLine = headerStr.lineSequence().firstOrNull() ?: ""
            val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
            if (statusCode !in 200..299) {
                val msg = context?.getString(R.string.err_webdav_server_response, statusLine)
                    ?: "Server response error: $statusLine"
                throw IllegalStateException(msg)
            }
            return destUrl
        } finally {
            try { socket.close() } catch (_: Exception) { }
        }
    }

    internal fun applyWebDavIfMatch(expectedEtag: String?, setHeader: (String, String) -> Unit) {
        val clean = expectedEtag?.trim()?.takeIf { it.isNotEmpty() } ?: return
        setHeader("If-Match", clean)
    }

    internal fun checkWebDavUploadStatus(code: Int, respMsg: String, context: Context? = null) {
        if (code == 412) {
            val msg = context?.getString(R.string.err_webdav_conflict_412)
                ?: "Conflict (HTTP 412): the remote WebDAV file was modified elsewhere. Reload before saving."
            throw IllegalStateException(msg)
        }
        if (code !in 200..299) {
            val msg = context?.getString(R.string.err_webdav_upload_http, code, respMsg)
                ?: "Upload failed HTTP $code ($respMsg)"
            throw IllegalStateException(msg)
        }
    }

    fun downloadBytesWithEtag(fileUrl: String, username: String, password: String): WebDavDownloadResult {
        val url = URL(fileUrl)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 20_000
            if (username.isNotEmpty() || password.isNotEmpty()) {
                setRequestProperty("Authorization", buildAuthHeader(username, password))
            }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code (${conn.responseMessage})")
            }
            val etag = conn.getHeaderField("ETag")?.trim()?.takeIf { it.isNotEmpty() }
            val bytes = conn.inputStream.use { it.readBytes() }
            return WebDavDownloadResult(bytes, etag)
        } finally {
            conn.disconnect()
        }
    }

    fun downloadBytes(fileUrl: String, username: String, password: String): ByteArray =
        downloadBytesWithEtag(fileUrl, username, password).bytes

    fun uploadBytes(
        fileUrl: String,
        bytes: ByteArray,
        username: String,
        password: String,
        context: Context? = null,
        expectedEtag: String? = null
    ): String? {
        val url = URL(fileUrl)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 20_000
            setFixedLengthStreamingMode(bytes.size)
            setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            if (username.isNotEmpty() || password.isNotEmpty()) {
                setRequestProperty("Authorization", buildAuthHeader(username, password))
            }
            applyWebDavIfMatch(expectedEtag) { k, v -> setRequestProperty(k, v) }
        }
        try {
            conn.outputStream.use { out ->
                out.write(bytes)
                out.flush()
            }
            val code = conn.responseCode
            checkWebDavUploadStatus(code, conn.responseMessage ?: "", context)
            return conn.getHeaderField("ETag")?.trim()?.takeIf { it.isNotEmpty() }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Android HttpURLConnection의 PROPFIND 제한을 우회하기 위한 경량 소켓 기반 PROPFIND(Depth: 1) 요청
     */
    fun listDirectory(
        dirUrl: String,
        username: String,
        password: String,
        context: Context? = null
    ): List<WebDavItem> {
        val normalized = normalizeDirUrl(dirUrl)
        val url = URL(normalized)
        val isHttps = url.protocol.equals("https", ignoreCase = true)
        val host = url.host
        val port = if (url.port > 0) url.port else if (isHttps) 443 else 80
        val rawPath: String = try {
            url.toURI().rawPath ?: ""
        } catch (_: Exception) {
            url.path ?: ""
        }
        val path = rawPath.ifEmpty { "/" }

        val xmlBody = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:">
  <d:prop>
    <d:resourcetype/>
    <d:getcontentlength/>
  </d:prop>
</d:propfind>""".toByteArray(Charsets.UTF_8)

        val socket: Socket = createConfiguredSocket(host, port, isHttps)

        try {
            val sb = StringBuilder()
            sb.append("PROPFIND ").append(path).append(" HTTP/1.1\r\n")
            sb.append("Host: ").append(host).append(if ((isHttps && port != 443) || (!isHttps && port != 80)) ":$port" else "").append("\r\n")
            sb.append("Depth: 1\r\n")
            sb.append("Content-Type: application/xml; charset=utf-8\r\n")
            sb.append("Content-Length: ").append(xmlBody.size).append("\r\n")
            if (username.isNotEmpty() || password.isNotEmpty()) {
                sb.append("Authorization: ").append(buildAuthHeader(username, password)).append("\r\n")
            }
            sb.append("Connection: close\r\n\r\n")

            val out = socket.getOutputStream()
            out.write(sb.toString().toByteArray(Charsets.US_ASCII))
            out.write(xmlBody)
            out.flush()

            val inp = socket.getInputStream()
            val headerBytes = ByteArrayOutputStream()
            var prev3 = 0
            var prev2 = 0
            var prev1 = 0
            while (true) {
                val b = inp.read()
                if (b < 0) break
                headerBytes.write(b)
                if (prev3 == 13 && prev2 == 10 && prev1 == 13 && b == 10) break
                prev3 = prev2; prev2 = prev1; prev1 = b
            }

            val headerStr = headerBytes.toString("ISO-8859-1")
            val statusLine = headerStr.lineSequence().firstOrNull() ?: ""
            val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
            if (statusCode !in 200..299) {
                val msg = context?.getString(R.string.err_webdav_server_response, statusLine)
                    ?: "Server response error: $statusLine"
                throw IllegalStateException(msg)
            }

            val isChunked = headerStr.lines().any {
                it.startsWith("Transfer-Encoding:", ignoreCase = true) && it.contains("chunked", ignoreCase = true)
            }
            val bodyBytes = if (isChunked) readChunkedBody(inp) else inp.readBytes()
            val bodyXml = bodyBytes.toString(Charsets.UTF_8)
            return parseMultiStatusXml(bodyXml, normalized)
        } finally {
            try { socket.close() } catch (_: Exception) { }
        }
    }

    private fun readChunkedBody(inp: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val lineBuf = ByteArrayOutputStream()
            while (true) {
                val b = inp.read()
                if (b < 0 || b == 10) break
                if (b != 13) lineBuf.write(b)
            }
            val sizeHex = lineBuf.toString("ASCII").trim().substringBefore(';')
            if (sizeHex.isEmpty()) continue
            val chunkSize = sizeHex.toIntOrNull(16) ?: break
            if (chunkSize == 0) break
            var remaining = chunkSize
            val buf = ByteArray(4096)
            while (remaining > 0) {
                val read = inp.read(buf, 0, minOf(buf.size, remaining))
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
            inp.read() // \r
            inp.read() // \n
        }
        return out.toByteArray()
    }

    private fun parseMultiStatusXml(xml: String, baseDirUrl: String): List<WebDavItem> {
        val baseUrlObj = URL(baseDirUrl)
        val baseOrigin = "${baseUrlObj.protocol}://${baseUrlObj.host}" +
            if (baseUrlObj.port > 0) ":${baseUrlObj.port}" else ""
        val basePathTrimmed = baseUrlObj.path.trimEnd('/')

        val result = ArrayList<WebDavItem>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))

        var inResponse = false
        var href = ""
        var isCollection = false
        var contentLength = 0L
        var currentTag = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase()
                    currentTag = tag
                    if (tag == "response") {
                        inResponse = true
                        href = ""
                        isCollection = false
                        contentLength = 0L
                    } else if (inResponse && tag == "collection") {
                        isCollection = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inResponse) {
                        val txt = parser.text.trim()
                        if (txt.isNotEmpty()) {
                            when (currentTag) {
                                "href" -> href += txt
                                "getcontentlength" -> contentLength = txt.toLongOrNull() ?: 0L
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase()
                    if (tag == "response" && inResponse) {
                        inResponse = false
                        val fullUrl = when {
                            href.startsWith("http://", true) || href.startsWith("https://", true) -> href
                            href.startsWith("/") -> "$baseOrigin$href"
                            else -> "$baseDirUrl$href"
                        }
                        val itemUrlObj = try { URL(fullUrl) } catch (_: Exception) { null }
                        val itemPathTrimmed = itemUrlObj?.path?.trimEnd('/') ?: ""
                        if (itemPathTrimmed.isNotEmpty() && itemPathTrimmed != basePathTrimmed) {
                            val rawName = itemPathTrimmed.substringAfterLast('/')
                            val decodedName = try {
                                URLDecoder.decode(rawName, "UTF-8")
                            } catch (_: Exception) { rawName }
                            if (decodedName.isNotEmpty()) {
                                val finalUrl = if (isCollection && !fullUrl.endsWith("/")) "$fullUrl/" else fullUrl
                                result.add(WebDavItem(decodedName, finalUrl, isCollection, contentLength))
                            }
                        }
                    }
                    currentTag = ""
                }
            }
            event = parser.next()
        }

        return result.sortedWith(compareBy<WebDavItem> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }
}