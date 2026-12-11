package com.example.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

data class WebDavPullResult(
    val snapshot: CadenceSyncSnapshot?,
    val etag: String?,
)

class WebDavSyncAdapter(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build(),
) {

    suspend fun testConnection(config: DavConnectionConfig): Result<String> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = validateAndNormalizeBaseUrl(config)
            val propfindBody = """
                <?xml version="1.0" encoding="utf-8" ?>
                <d:propfind xmlns:d="DAV:">
                  <d:prop><d:resourcetype/></d:prop>
                </d:propfind>
            """.trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaType())

            val reqBuilder = Request.Builder()
                .url(baseUrl)
                .method("PROPFIND", propfindBody)
                .header("Depth", "0")
                .header("Accept", "application/xml, text/xml")
            applyBasicAuth(reqBuilder, config)

            client.newCall(reqBuilder.build()).execute().use { resp ->
                when (resp.code) {
                    200, 204, 207 -> Result.success("Connected to WebDAV server (${resp.code})")
                    401, 403 -> Result.failure(IllegalStateException("Authentication failed (${resp.code}). Check username & app password."))
                    405 -> {
                        // Some minimal DAV servers prefer OPTIONS
                        val optReq = Request.Builder().url(baseUrl).method("OPTIONS", null).also {
                            applyBasicAuth(it, config)
                        }.build()
                        client.newCall(optReq).execute().use { optResp ->
                            if (optResp.isSuccessful) Result.success("Connected to WebDAV server")
                            else Result.failure(IOException("Server rejected WebDAV check (${optResp.code})"))
                        }
                    }
                    else -> Result.failure(IOException("Unexpected WebDAV status ${resp.code}: ${resp.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pullSnapshot(config: DavConnectionConfig): Result<WebDavPullResult> = withContext(Dispatchers.IO) {
        try {
            val fileUrl = buildTargetFileUrl(config)
            val req = Request.Builder()
                .url(fileUrl)
                .get()
                .header("Accept", "application/json")
                .also { applyBasicAuth(it, config) }
                .build()

            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200 -> {
                        val body = resp.body?.string().orEmpty()
                        if (body.isBlank()) {
                            Result.success(WebDavPullResult(snapshot = null, etag = resp.header("ETag")))
                        } else {
                            val decoded = BackupJsonCodec.decode(body)
                            Result.success(WebDavPullResult(snapshot = decoded, etag = resp.header("ETag")))
                        }
                    }
                    404 -> Result.success(WebDavPullResult(snapshot = null, etag = null))
                    401, 403 -> Result.failure(IllegalStateException("WebDAV auth error (${resp.code})"))
                    else -> Result.failure(IOException("WebDAV pull failed (${resp.code} ${resp.message})"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pushSnapshot(
        config: DavConnectionConfig,
        snapshot: CadenceSyncSnapshot,
    ): Result<String?> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = validateAndNormalizeBaseUrl(config)
            val cleanRelPath = normalizeRemotePath(config.webDavRemotePath)
            ensureParentDirectories(baseUrl, cleanRelPath, config)

            val fileUrl = "$baseUrl$cleanRelPath"
            val jsonBody = BackupJsonCodec.encode(snapshot, pretty = false)
                .toRequestBody("application/json; charset=utf-8".toMediaType())

            val req = Request.Builder()
                .url(fileUrl)
                .put(jsonBody)
                .also { applyBasicAuth(it, config) }
                .build()

            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful || resp.code == 201 || resp.code == 204) {
                    Result.success(resp.header("ETag"))
                } else if (resp.code == 401 || resp.code == 403) {
                    Result.failure(IllegalStateException("WebDAV write unauthorized (${resp.code})"))
                } else {
                    Result.failure(IOException("WebDAV upload failed (${resp.code} ${resp.message})"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun ensureParentDirectories(
        baseUrl: String,
        remoteFilePath: String,
        config: DavConnectionConfig,
    ) {
        val segments = remoteFilePath.trimStart('/').split('/').filter { it.isNotBlank() }
        if (segments.size <= 1) return
        var cumulative = baseUrl
        for (i in 0 until segments.size - 1) {
            cumulative = "$cumulative/${segments[i]}"
            val mkcolReq = Request.Builder()
                .url("$cumulative/")
                .method("MKCOL", ByteArray(0).toRequestBody(null))
                .also { applyBasicAuth(it, config) }
                .build()
            runCatching {
                client.newCall(mkcolReq).execute().close()
            }
        }
    }

    private fun validateAndNormalizeBaseUrl(config: DavConnectionConfig): String {
        val raw = config.serverUrl.trim().trimEnd('/')
        require(raw.isNotBlank()) { "WebDAV server URL is required." }
        if (raw.startsWith("http://", ignoreCase = true)) {
            require(config.allowInsecureHttp) {
                "HTTPS is required by default. Enable 'Allow local HTTP' in server settings for LAN testing."
            }
        } else {
            require(raw.startsWith("https://", ignoreCase = true)) {
                "Server URL must start with https://"
            }
        }
        return raw
    }

    private fun normalizeRemotePath(remotePath: String): String {
        val cleaned = remotePath.trim().ifBlank { "/cadence/cadence-sync.json" }
        return if (cleaned.startsWith("/")) cleaned else "/$cleaned"
    }

    private fun buildTargetFileUrl(config: DavConnectionConfig): String {
        val base = validateAndNormalizeBaseUrl(config)
        val rel = normalizeRemotePath(config.webDavRemotePath)
        return "$base$rel"
    }

    private fun applyBasicAuth(builder: Request.Builder, config: DavConnectionConfig) {
        if (config.username.isNotBlank() || config.password.isNotBlank()) {
            builder.header("Authorization", Credentials.basic(config.username, config.password))
        }
    }
}
