package com.example.data.sync

import com.example.domain.engine.SetTimesSchedule
import com.example.domain.engine.setTimesSchedule
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.RoutineWithTagsRelation
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.SyncEntityType
import com.example.data.local.entity.SyncTombstoneEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class CalDavTodoItem(
    val href: String?,
    val syncUuid: String,
    val summary: String,
    val description: String,
    val status: String,
    val dueAtMillis: Long?,
    val completedAtMillis: Long?,
    val lastModifiedMillis: Long,
    val categories: List<String>,
    val profileName: String?,
    val ruleType: ScheduleRuleType?,
    val setTimes: SetTimesSchedule? = null,
    val intervalMinutes: Int?,
    val colorArgb: Long?,
    val iconKey: String?,
    val alertQuality: AlertQuality?,
    val isActive: Boolean?,
)

object ICalVTodoCodec {

    private fun utcFormat(): SimpleDateFormat =
        SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

    fun formatUtcMillis(millis: Long): String = utcFormat().format(Date(millis))

    fun parseUtcTimestamp(raw: String?): Long? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            if (value.endsWith("Z")) {
                utcFormat().parse(value)?.time
            } else if (value.length >= 15 && value.contains("T")) {
                SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US).parse(value.take(15))?.time
            } else if (value.length == 8) {
                SimpleDateFormat("yyyyMMdd", Locale.US).parse(value)?.time
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun encodeVTodo(
        relation: RoutineWithTagsRelation,
        profileName: String,
    ): String {
        val r = relation.routine
        val status = when {
            !r.isActive -> "CANCELLED"
            r.nextDueAtMillis == null && r.lastLoggedAtMillis != null -> "COMPLETED"
            else -> "NEEDS-ACTION"
        }
        val effectiveDue = r.snoozedUntilMillis ?: r.nextDueAtMillis
        val dtStamp = formatUtcMillis(System.currentTimeMillis())
        val lastModified = formatUtcMillis(r.updatedAtMillis.coerceAtLeast(r.createdAtMillis))
        val categories = relation.tags.joinToString(",") { escapeText(it.name) }

        return buildString {
            appendLine("BEGIN:VCALENDAR")
            appendLine("VERSION:2.0")
            appendLine("PRODID:-//Cadence//Routine Tracker//EN")
            appendLine("BEGIN:VTODO")
            appendLine("UID:${r.syncUuid}@cadence.app")
            appendLine("DTSTAMP:$dtStamp")
            appendLine("LAST-MODIFIED:$lastModified")
            appendLine("SUMMARY:${escapeText(r.name)}")
            if (r.notes.isNotBlank()) {
                appendLine("DESCRIPTION:${escapeText(r.notes)}")
            }
            if (effectiveDue != null) {
                appendLine("DUE:$effectiveDue".let { "DUE:${formatUtcMillis(effectiveDue)}" })
            }
            if (r.lastLoggedAtMillis != null) {
                appendLine("COMPLETED:${formatUtcMillis(r.lastLoggedAtMillis)}")
            }
            appendLine("STATUS:$status")
            if (categories.isNotBlank()) {
                appendLine("CATEGORIES:$categories")
            }
            appendLine("X-CADENCE-SYNC-UUID:${r.syncUuid}")
            appendLine("X-CADENCE-PROFILE-NAME:${escapeText(profileName)}")
            appendLine("X-CADENCE-RULE:${r.ruleType.name}")
            if (r.ruleType == ScheduleRuleType.SET_TIMES) {
                r.setTimesSchedule()?.let { appendLine("X-CADENCE-SET-TIMES:${escapeText(it.toJson().toString())}") }
            }
            appendLine("X-CADENCE-INTERVAL:${r.intervalMinutes}")
            appendLine("X-CADENCE-ICON:${r.iconKey}")
            appendLine("X-CADENCE-COLOR:${r.colorArgb}")
            appendLine("X-CADENCE-ALERT:${r.alertQuality.name}")
            appendLine("X-CADENCE-ACTIVE:${r.isActive}")
            appendLine("END:VTODO")
            appendLine("END:VCALENDAR")
        }
    }

    fun parseVTodos(icsContent: String, href: String? = null): List<CalDavTodoItem> {
        val unfoldedLines = unfoldLines(icsContent)
        val results = mutableListOf<CalDavTodoItem>()
        var inTodo = false
        val props = mutableMapOf<String, String>()

        for (line in unfoldedLines) {
            val trimmed = line.trim()
            if (trimmed.equals("BEGIN:VTODO", ignoreCase = true)) {
                inTodo = true
                props.clear()
                continue
            }
            if (trimmed.equals("END:VTODO", ignoreCase = true)) {
                if (inTodo) {
                    buildItem(props, href)?.let { results.add(it) }
                }
                inTodo = false
                props.clear()
                continue
            }
            if (!inTodo) continue
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val rawName = line.substring(0, colonIdx)
            val key = rawName.substringBefore(';').uppercase(Locale.US)
            val value = line.substring(colonIdx + 1)
            props[key] = value
        }
        return results
    }

    private fun buildItem(props: Map<String, String>, href: String?): CalDavTodoItem? {
        val rawUid = props["X-CADENCE-SYNC-UUID"]
            ?: props["UID"]?.substringBefore("@cadence.app")
            ?: return null
        val syncUuid = rawUid.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        if (syncUuid.isBlank()) return null

        val summary = unescapeText(props["SUMMARY"] ?: return null).trim()
        if (summary.isBlank()) return null

        val description = unescapeText(props["DESCRIPTION"] ?: "")
        val status = (props["STATUS"] ?: "NEEDS-ACTION").trim().uppercase(Locale.US)
        val dueMillis = parseUtcTimestamp(props["DUE"])
        val completedMillis = parseUtcTimestamp(props["COMPLETED"])
        val lastModifiedMillis = parseUtcTimestamp(props["LAST-MODIFIED"])
            ?: parseUtcTimestamp(props["DTSTAMP"])
            ?: 0L
        val categories = (props["CATEGORIES"] ?: "")
            .split(",")
            .map { unescapeText(it).trim() }
            .filter { it.isNotEmpty() }

        val setTimes = props["X-CADENCE-SET-TIMES"]?.let { SetTimesSchedule.sanitize(unescapeText(it)) }
        return CalDavTodoItem(
            href = href,
            syncUuid = syncUuid,
            summary = summary,
            description = description,
            status = status,
            dueAtMillis = dueMillis,
            completedAtMillis = completedMillis,
            lastModifiedMillis = lastModifiedMillis,
            categories = categories,
            profileName = props["X-CADENCE-PROFILE-NAME"]?.let(::unescapeText)?.takeIf { it.isNotBlank() },
            ruleType = ScheduleRuleType.entries.firstOrNull { it.name == props["X-CADENCE-RULE"]?.trim() }
                // A rule we can't run without its schedule falls back to On-Demand.
                ?.let { if (it == ScheduleRuleType.SET_TIMES && setTimes == null) ScheduleRuleType.MANUAL_ONLY else it },
            setTimes = setTimes,
            intervalMinutes = props["X-CADENCE-INTERVAL"]?.trim()?.toIntOrNull(),
            colorArgb = props["X-CADENCE-COLOR"]?.trim()?.toLongOrNull(),
            iconKey = props["X-CADENCE-ICON"]?.trim()?.takeIf { it.isNotBlank() },
            alertQuality = AlertQuality.entries.firstOrNull { it.name == props["X-CADENCE-ALERT"]?.trim() },
            isActive = props["X-CADENCE-ACTIVE"]?.trim()?.toBooleanStrictOrNull(),
        )
    }

    private fun unfoldLines(raw: String): List<String> {
        val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")
        val lines = mutableListOf<String>()
        for (line in normalized.split("\n")) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && lines.isNotEmpty()) {
                lines[lines.lastIndex] = lines.last() + line.substring(1)
            } else if (line.isNotEmpty()) {
                lines.add(line)
            }
        }
        return lines
    }

    private fun escapeText(input: String): String =
        input
            .replace("\\", "\\\\")
            .replace("\n", "\\n")
            .replace(",", "\\,")
            .replace(";", "\\;")

    private fun unescapeText(input: String): String =
        input
            .replace("\\n", "\n")
            .replace("\\N", "\n")
            .replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\\\", "\\")
}

class CalDavSyncAdapter(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build(),
) {

    suspend fun testConnection(config: DavConnectionConfig): Result<String> = withContext(Dispatchers.IO) {
        try {
            val targetUrl = resolveCollectionUrl(config)
            val body = """
                <?xml version="1.0" encoding="utf-8" ?>
                <d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">
                  <d:prop>
                    <d:resourcetype/>
                    <d:displayname/>
                  </d:prop>
                </d:propfind>
            """.trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaType())

            val req = Request.Builder()
                .url(targetUrl)
                .method("PROPFIND", body)
                .header("Depth", "0")
                .also { applyAuth(it, config) }
                .build()

            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200, 207 -> Result.success("Connected to CalDAV server (${resp.code})")
                    401, 403 -> Result.failure(IllegalStateException("CalDAV authentication failed (${resp.code})"))
                    else -> Result.failure(IOException("CalDAV server returned ${resp.code}: ${resp.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pullVtodos(config: DavConnectionConfig): Result<List<CalDavTodoItem>> = withContext(Dispatchers.IO) {
        try {
            val collectionUrl = resolveCollectionUrl(config)
            val reportXml = """
                <?xml version="1.0" encoding="utf-8" ?>
                <c:calendar-query xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">
                  <d:prop>
                    <d:getetag/>
                    <c:calendar-data/>
                  </d:prop>
                  <c:filter>
                    <c:comp-filter name="VCALENDAR">
                      <c:comp-filter name="VTODO"/>
                    </c:comp-filter>
                  </c:filter>
                </c:calendar-query>
            """.trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaType())

            val reportReq = Request.Builder()
                .url(collectionUrl)
                .method("REPORT", reportXml)
                .header("Depth", "1")
                .also { applyAuth(it, config) }
                .build()

            client.newCall(reportReq).execute().use { resp ->
                when (resp.code) {
                    200, 207 -> {
                        val xml = resp.body?.string().orEmpty()
                        val calendarBlocks = extractCalendarDataBlocks(xml)
                        val items = calendarBlocks.flatMap { (href, ics) ->
                            ICalVTodoCodec.parseVTodos(ics, href)
                        }
                        Result.success(items)
                    }
                    401, 403 -> Result.failure(IllegalStateException("CalDAV auth failed (${resp.code})"))
                    404 -> Result.success(emptyList())
                    else -> Result.failure(IOException("CalDAV REPORT failed (${resp.code} ${resp.message})"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pushRoutines(
        config: DavConnectionConfig,
        routinesWithTags: List<RoutineWithTagsRelation>,
        profileNamesById: Map<Long, String>,
        tombstones: List<SyncTombstoneEntity>,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val collectionUrl = resolveCollectionUrl(config).trimEnd('/')
            var pushed = 0

            for (relation in routinesWithTags) {
                val r = relation.routine
                val profileName = profileNamesById[r.profileId] ?: "Personal"
                val ics = ICalVTodoCodec.encodeVTodo(relation, profileName)
                val targetUrl = "$collectionUrl/${r.syncUuid}.ics"
                val req = Request.Builder()
                    .url(targetUrl)
                    .put(ics.toRequestBody("text/calendar; charset=utf-8".toMediaType()))
                    .also { applyAuth(it, config) }
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code !in listOf(200, 201, 204)) {
                        return@withContext Result.failure(
                            IOException("Failed uploading ${r.name} (${resp.code} ${resp.message})"),
                        )
                    }
                }
                pushed++
            }

            for (tomb in tombstones.filter { it.entityType == SyncEntityType.ROUTINE }) {
                val delReq = Request.Builder()
                    .url("$collectionUrl/${tomb.syncUuid}.ics")
                    .delete()
                    .also { applyAuth(it, config) }
                    .build()
                runCatching {
                    client.newCall(delReq).execute().close()
                }
            }

            Result.success(pushed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun extractCalendarDataBlocks(xml: String): List<Pair<String?, String>> {
        val responseRegex = Regex("<(?:[a-zA-Z0-9_]+:)?response\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_]+:)?response>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val hrefRegex = Regex("<(?:[a-zA-Z0-9_]+:)?href\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_]+:)?href>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val calDataRegex = Regex("<(?:[a-zA-Z0-9_]+:)?calendar-data\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_]+:)?calendar-data>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

        val list = mutableListOf<Pair<String?, String>>()
        val responses = responseRegex.findAll(xml).toList()
        if (responses.isEmpty()) {
            calDataRegex.findAll(xml).forEach { m ->
                list.add(null to decodeXmlEntities(m.groupValues[1]))
            }
            return list
        }

        for (match in responses) {
            val block = match.groupValues[1]
            val href = hrefRegex.find(block)?.groupValues?.get(1)?.trim()
            val cal = calDataRegex.find(block)?.groupValues?.get(1)?.let(::decodeXmlEntities)
            if (!cal.isNullOrBlank()) {
                list.add(href to cal)
            }
        }
        return list
    }

    private fun decodeXmlEntities(raw: String): String =
        raw.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#13;", "\r")
            .replace("&#10;", "\n")

    private fun resolveCollectionUrl(config: DavConnectionConfig): String {
        val target = config.calDavCollectionUrl.trim().ifBlank { config.serverUrl.trim() }.trimEnd('/')
        require(target.isNotBlank()) { "CalDAV collection URL is required." }
        if (target.startsWith("http://", ignoreCase = true)) {
            require(config.allowInsecureHttp) {
                "HTTPS is required by default. Enable 'Allow local HTTP' in server settings for LAN testing."
            }
        } else {
            require(target.startsWith("https://", ignoreCase = true)) {
                "CalDAV URL must start with https://"
            }
        }
        return target
    }

    private fun applyAuth(builder: Request.Builder, config: DavConnectionConfig) {
        if (config.username.isNotBlank() || config.password.isNotBlank()) {
            builder.header("Authorization", Credentials.basic(config.username, config.password))
        }
    }
}
