package com.example.data.sync

import com.example.domain.engine.SetTimesSchedule
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.SyncEntityType
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

object BackupJsonCodec {

    fun encode(snapshot: CadenceSyncSnapshot, pretty: Boolean = true): String {
        val root = JSONObject().apply {
            put("schemaVersion", snapshot.schemaVersion)
            put("exportedAtMillis", snapshot.exportedAtMillis)
            put("deviceId", snapshot.deviceId)

            snapshot.settings?.let { s ->
                put(
                    "settings",
                    JSONObject().apply {
                        put("themePreference", s.themePreference)
                        put("useDynamicColor", s.useDynamicColor)
                        put("notificationsEnabled", s.notificationsEnabled)
                        put("defaultLeadMinutes", s.defaultLeadMinutes)
                        put("defaultSnoozeMinutes", s.defaultSnoozeMinutes)
                        put("quietHoursEnabled", s.quietHoursEnabled)
                        put("quietStartMinutes", s.quietStartMinutes)
                        put("quietEndMinutes", s.quietEndMinutes)
                        put("use24HourFormat", s.use24HourFormat)
                        put("showSecondsInTimers", s.showSecondsInTimers)
                        if (s.activeProfileSyncUuid != null) {
                            put("activeProfileSyncUuid", s.activeProfileSyncUuid)
                        }
                    },
                )
            }

            put(
                "profiles",
                JSONArray().apply {
                    snapshot.profiles.forEach { p ->
                        put(
                            JSONObject().apply {
                                put("syncUuid", p.syncUuid)
                                put("name", p.name)
                                put("iconKey", p.iconKey)
                                put("colorArgb", p.colorArgb)
                                if (p.packKey != null) put("packKey", p.packKey)
                                put("createdAtMillis", p.createdAtMillis)
                                put("updatedAtMillis", p.updatedAtMillis)
                                put("isShared", p.isShared)
                                if (p.ownerUid != null) put("ownerUid", p.ownerUid)
                                if (p.inviteCode != null) put("inviteCode", p.inviteCode)
                                if (p.memberUids.isNotEmpty()) {
                                    put("memberUids", JSONArray(p.memberUids))
                                }
                                if (p.memberNames.isNotEmpty()) {
                                    put(
                                        "memberNames",
                                        JSONObject().apply {
                                            p.memberNames.forEach { (uid, memberName) ->
                                                put(uid, memberName)
                                            }
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )

            put(
                "tags",
                JSONArray().apply {
                    snapshot.tags.forEach { t ->
                        put(
                            JSONObject().apply {
                                put("syncUuid", t.syncUuid)
                                put("profileSyncUuid", t.profileSyncUuid)
                                put("name", t.name)
                                put("colorArgb", t.colorArgb)
                                put("iconKey", t.iconKey)
                                put("updatedAtMillis", t.updatedAtMillis)
                            },
                        )
                    }
                },
            )

            put(
                "routines",
                JSONArray().apply {
                    snapshot.routines.forEach { r ->
                        put(
                            JSONObject().apply {
                                put("syncUuid", r.syncUuid)
                                put("profileSyncUuid", r.profileSyncUuid)
                                put("name", r.name)
                                put("notes", r.notes)
                                put("iconKey", r.iconKey)
                                put("colorArgb", r.colorArgb)
                                put("ruleType", r.ruleType.name)
                                r.setTimes?.let { put("setTimes", it.toJson()) }
                                put("intervalMinutes", r.intervalMinutes)
                                put("loopWindowStartMinutes", r.loopWindowStartMinutes)
                                put("loopWindowEndMinutes", r.loopWindowEndMinutes)
                                if (r.dependsOnSyncUuid != null) put("dependsOnSyncUuid", r.dependsOnSyncUuid)
                                put("dependencyDelayMinutes", r.dependencyDelayMinutes)
                                put("reminderEnabled", r.reminderEnabled)
                                put("alertQuality", r.alertQuality.name)
                                put("reminderOffsetMinutes", r.reminderOffsetMinutes)
                                put("customReminderText", r.customReminderText)
                                put("isActive", r.isActive)
                                if (r.nextDueAtMillis != null) put("nextDueAtMillis", r.nextDueAtMillis)
                                if (r.lastLoggedAtMillis != null) put("lastLoggedAtMillis", r.lastLoggedAtMillis)
                                if (r.snoozedUntilMillis != null) put("snoozedUntilMillis", r.snoozedUntilMillis)
                                put("tagSyncUuids", JSONArray(r.tagSyncUuids))
                                put("createdAtMillis", r.createdAtMillis)
                                put("updatedAtMillis", r.updatedAtMillis)
                            },
                        )
                    }
                },
            )

            put(
                "eventLogs",
                JSONArray().apply {
                    snapshot.eventLogs.forEach { l ->
                        put(
                            JSONObject().apply {
                                put("syncUuid", l.syncUuid)
                                put("profileSyncUuid", l.profileSyncUuid)
                                if (l.routineSyncUuid != null) put("routineSyncUuid", l.routineSyncUuid)
                                put("routineNameSnapshot", l.routineNameSnapshot)
                                put("routineIconSnapshot", l.routineIconSnapshot)
                                put("routineColorArgb", l.routineColorArgb)
                                put("loggedAtMillis", l.loggedAtMillis)
                                if (l.elapsedSincePreviousMillis != null) {
                                    put("elapsedSincePreviousMillis", l.elapsedSincePreviousMillis)
                                }
                                if (l.triggeredByRoutineName != null) {
                                    put("triggeredByRoutineName", l.triggeredByRoutineName)
                                }
                                put("triggeredDownstreamNames", l.triggeredDownstreamNames)
                                put("tagSyncUuidsCsv", l.tagSyncUuidsCsv)
                                put("note", l.note)
                                if (l.loggedByUid != null) put("loggedByUid", l.loggedByUid)
                                if (l.loggedByName != null) put("loggedByName", l.loggedByName)
                                put("updatedAtMillis", l.updatedAtMillis)
                            },
                        )
                    }
                },
            )

            put(
                "tombstones",
                JSONArray().apply {
                    snapshot.tombstones.forEach { tomb ->
                        put(
                            JSONObject().apply {
                                put("syncUuid", tomb.syncUuid)
                                put("entityType", tomb.entityType.name)
                                put("deletedAtMillis", tomb.deletedAtMillis)
                            },
                        )
                    }
                },
            )
        }
        return if (pretty) root.toString(2) else root.toString()
    }

    fun writeToStream(snapshot: CadenceSyncSnapshot, outputStream: OutputStream) {
        val json = encode(snapshot, pretty = true)
        outputStream.writer(StandardCharsets.UTF_8).use { writer ->
            writer.write(json)
            writer.flush()
        }
    }

    fun decode(rawJson: String): CadenceSyncSnapshot {
        val root = JSONObject(rawJson)
        val schemaVersion = root.optInt("schemaVersion", 0)
        require(schemaVersion >= 1) { "Unsupported or missing Cadence backup schemaVersion." }
        require(root.has("profiles") || root.has("routines")) {
            "File does not appear to be a valid Cadence backup."
        }

        val settingsObj = root.optJSONObject("settings")
        val settings = settingsObj?.let { s ->
            PortableSettingsPayload(
                themePreference = s.optString("themePreference", "SYSTEM"),
                useDynamicColor = s.optBoolean("useDynamicColor", false),
                notificationsEnabled = s.optBoolean("notificationsEnabled", true),
                defaultLeadMinutes = s.optInt("defaultLeadMinutes", 0),
                defaultSnoozeMinutes = s.optInt("defaultSnoozeMinutes", 15),
                quietHoursEnabled = s.optBoolean("quietHoursEnabled", false),
                quietStartMinutes = s.optInt("quietStartMinutes", 22 * 60),
                quietEndMinutes = s.optInt("quietEndMinutes", 7 * 60),
                use24HourFormat = s.optBoolean("use24HourFormat", false),
                showSecondsInTimers = s.optBoolean("showSecondsInTimers", true),
                activeProfileSyncUuid = s.optNullableString("activeProfileSyncUuid"),
            )
        }

        val profilesArr = root.optJSONArray("profiles") ?: JSONArray()
        val profiles = buildList {
            for (i in 0 until profilesArr.length()) {
                val o = profilesArr.getJSONObject(i)
                val syncUuid = o.optString("syncUuid").trim()
                val name = o.optString("name").trim()
                if (syncUuid.isBlank() || name.isBlank()) continue
                val memberUidsJson = o.optJSONArray("memberUids") ?: JSONArray()
                val memberUids = buildList {
                    for (j in 0 until memberUidsJson.length()) {
                        val uid = memberUidsJson.optString(j).trim()
                        if (uid.isNotBlank()) add(uid)
                    }
                }.distinct()
                val memberNamesObj = o.optJSONObject("memberNames")
                val memberNames = buildMap {
                    if (memberNamesObj != null) {
                        val keys = memberNamesObj.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            val value = memberNamesObj.optString(key, "").trim()
                            if (key.isNotBlank() && value.isNotEmpty()) put(key, value)
                        }
                    }
                }
                add(
                    SyncProfileRecord(
                        syncUuid = syncUuid,
                        name = name,
                        iconKey = o.optString("iconKey", "schedule"),
                        colorArgb = o.optLong("colorArgb", 4281031502L),
                        packKey = o.optNullableString("packKey"),
                        createdAtMillis = o.optLong("createdAtMillis", 0L),
                        updatedAtMillis = o.optLong("updatedAtMillis", 0L),
                        isShared = o.optBoolean("isShared", false),
                        ownerUid = o.optNullableString("ownerUid"),
                        inviteCode = o.optNullableString("inviteCode"),
                        memberUids = memberUids,
                        memberNames = memberNames,
                    ),
                )
            }
        }

        val tagsArr = root.optJSONArray("tags") ?: JSONArray()
        val tags = buildList {
            for (i in 0 until tagsArr.length()) {
                val o = tagsArr.getJSONObject(i)
                val syncUuid = o.optString("syncUuid").trim()
                val profileSyncUuid = o.optString("profileSyncUuid").trim()
                val name = o.optString("name").trim()
                if (syncUuid.isBlank() || profileSyncUuid.isBlank() || name.isBlank()) continue
                add(
                    SyncTagRecord(
                        syncUuid = syncUuid,
                        profileSyncUuid = profileSyncUuid,
                        name = name,
                        colorArgb = o.optLong("colorArgb", 4281031502L),
                        iconKey = o.optString("iconKey", "label"),
                        updatedAtMillis = o.optLong("updatedAtMillis", 0L),
                    ),
                )
            }
        }

        val routinesArr = root.optJSONArray("routines") ?: JSONArray()
        val routines = buildList {
            for (i in 0 until routinesArr.length()) {
                val o = routinesArr.getJSONObject(i)
                val syncUuid = o.optString("syncUuid").trim()
                val profileSyncUuid = o.optString("profileSyncUuid").trim()
                val name = o.optString("name").trim()
                if (syncUuid.isBlank() || profileSyncUuid.isBlank() || name.isBlank()) continue

                val tagsJson = o.optJSONArray("tagSyncUuids") ?: JSONArray()
                val tagSyncUuids = buildList {
                    for (j in 0 until tagsJson.length()) {
                        val tid = tagsJson.optString(j).trim()
                        if (tid.isNotBlank()) add(tid)
                    }
                }
                val setTimes = SetTimesSchedule.sanitize(o.optJSONObject("setTimes"))
                val ruleType = (
                    ScheduleRuleType.entries.firstOrNull { it.name == o.optString("ruleType") }
                        ?: ScheduleRuleType.AFTER_COMPLETION
                    // A rule we can't run without its schedule falls back to On-Demand.
                    ).let { if (it == ScheduleRuleType.SET_TIMES && setTimes == null) ScheduleRuleType.MANUAL_ONLY else it }
                val alertQuality = AlertQuality.entries.firstOrNull {
                    it.name == o.optString("alertQuality")
                } ?: AlertQuality.STANDARD_NOTIFICATION

                add(
                    SyncRoutineRecord(
                        syncUuid = syncUuid,
                        profileSyncUuid = profileSyncUuid,
                        name = name,
                        notes = o.optString("notes", ""),
                        iconKey = o.optString("iconKey", "schedule"),
                        colorArgb = o.optLong("colorArgb", 4281031502L),
                        ruleType = ruleType,
                        intervalMinutes = o.optInt("intervalMinutes", 180).coerceAtLeast(1),
                        loopWindowStartMinutes = o.optInt("loopWindowStartMinutes", 7 * 60).coerceIn(0, 1439),
                        loopWindowEndMinutes = o.optInt("loopWindowEndMinutes", 21 * 60).coerceIn(0, 1439),
                        dependsOnSyncUuid = o.optNullableString("dependsOnSyncUuid"),
                        dependencyDelayMinutes = o.optInt("dependencyDelayMinutes", 0).coerceAtLeast(0),
                        reminderEnabled = o.optBoolean("reminderEnabled", true),
                        alertQuality = alertQuality,
                        reminderOffsetMinutes = o.optInt("reminderOffsetMinutes", 0).coerceAtLeast(0),
                        customReminderText = o.optString("customReminderText", ""),
                        isActive = o.optBoolean("isActive", true),
                        nextDueAtMillis = o.optNullableLong("nextDueAtMillis"),
                        lastLoggedAtMillis = o.optNullableLong("lastLoggedAtMillis"),
                        snoozedUntilMillis = o.optNullableLong("snoozedUntilMillis"),
                        tagSyncUuids = tagSyncUuids,
                        createdAtMillis = o.optLong("createdAtMillis", 0L),
                        updatedAtMillis = o.optLong("updatedAtMillis", 0L),
                        setTimes = setTimes,
                    ),
                )
            }
        }

        val logsArr = root.optJSONArray("eventLogs") ?: JSONArray()
        val eventLogs = buildList {
            for (i in 0 until logsArr.length()) {
                val o = logsArr.getJSONObject(i)
                val syncUuid = o.optString("syncUuid").trim()
                val profileSyncUuid = o.optString("profileSyncUuid").trim()
                if (syncUuid.isBlank() || profileSyncUuid.isBlank()) continue
                add(
                    SyncEventLogRecord(
                        syncUuid = syncUuid,
                        profileSyncUuid = profileSyncUuid,
                        routineSyncUuid = o.optNullableString("routineSyncUuid"),
                        routineNameSnapshot = o.optString("routineNameSnapshot", "Routine"),
                        routineIconSnapshot = o.optString("routineIconSnapshot", "schedule"),
                        routineColorArgb = o.optLong("routineColorArgb", 4281031502L),
                        loggedAtMillis = o.optLong("loggedAtMillis", 0L),
                        elapsedSincePreviousMillis = o.optNullableLong("elapsedSincePreviousMillis"),
                        triggeredByRoutineName = o.optNullableString("triggeredByRoutineName"),
                        triggeredDownstreamNames = o.optString("triggeredDownstreamNames", ""),
                        tagSyncUuidsCsv = o.optString("tagSyncUuidsCsv", ""),
                        note = o.optString("note", ""),
                        loggedByUid = o.optNullableString("loggedByUid"),
                        loggedByName = o.optNullableString("loggedByName"),
                        updatedAtMillis = o.optLong("updatedAtMillis", 0L),
                    ),
                )
            }
        }

        val tombsArr = root.optJSONArray("tombstones") ?: JSONArray()
        val tombstones = buildList {
            for (i in 0 until tombsArr.length()) {
                val o = tombsArr.getJSONObject(i)
                val syncUuid = o.optString("syncUuid").trim()
                val entityType = SyncEntityType.entries.firstOrNull {
                    it.name == o.optString("entityType")
                } ?: continue
                if (syncUuid.isBlank()) continue
                add(
                    SyncTombstoneRecord(
                        syncUuid = syncUuid,
                        entityType = entityType,
                        deletedAtMillis = o.optLong("deletedAtMillis", 0L),
                    ),
                )
            }
        }

        return CadenceSyncSnapshot(
            schemaVersion = schemaVersion,
            exportedAtMillis = root.optLong("exportedAtMillis", System.currentTimeMillis()),
            deviceId = root.optString("deviceId", ""),
            settings = settings,
            profiles = profiles,
            tags = tags,
            routines = routines,
            eventLogs = eventLogs,
            tombstones = tombstones,
        )
    }

    fun readPreviewFromStream(displayName: String, inputStream: InputStream): BackupPreview {
        val raw = inputStream.reader(StandardCharsets.UTF_8).use { it.readText() }
        val snapshot = decode(raw)
        return BackupPreview(
            displayName = displayName,
            schemaVersion = snapshot.schemaVersion,
            exportedAtMillis = snapshot.exportedAtMillis,
            profileCount = snapshot.profiles.size,
            routineCount = snapshot.routines.size,
            tagCount = snapshot.tags.size,
            logCount = snapshot.eventLogs.size,
            snapshot = snapshot,
        )
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "").trim()
        return value.takeIf { it.isNotEmpty() }
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key)
    }
}
