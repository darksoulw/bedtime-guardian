package com.bedtimeguardian.core.data.snapshot

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

data class SnapshotManagedApp(
    val packageName: String,
    val label: String,
    val startMinuteOfDay: Int? = null,
    val endMinuteOfDay: Int? = null,
)

/** 当日冻结快照的完整内容。锁定判定只读这份数据，不读实时计划表。 */
data class SnapshotPayload(
    val planDay: String,
    val planId: Long,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val remindLeadMinutes: Int,
    val graceMinutes: Int,
    val managedApps: List<SnapshotManagedApp>,
    val frozenAtMillis: Long,
    val lateFreeze: Boolean,
    val version: Int = CURRENT_VERSION,
) {
    fun isManaged(packageName: String): Boolean =
        managedApps.any { it.packageName == packageName }

    fun appFor(packageName: String): SnapshotManagedApp? =
        managedApps.firstOrNull { it.packageName == packageName }

    companion object {
        const val CURRENT_VERSION = 3
    }
}

object SnapshotJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(payload: SnapshotPayload): String = buildJsonObject {
        put("version", JsonPrimitive(payload.version))
        put("planDay", JsonPrimitive(payload.planDay))
        put("planId", JsonPrimitive(payload.planId))
        put("startMinuteOfDay", JsonPrimitive(payload.startMinuteOfDay))
        put("endMinuteOfDay", JsonPrimitive(payload.endMinuteOfDay))
        put("remindLeadMinutes", JsonPrimitive(payload.remindLeadMinutes))
        put("graceMinutes", JsonPrimitive(payload.graceMinutes))
        put("frozenAtMillis", JsonPrimitive(payload.frozenAtMillis))
        put("lateFreeze", JsonPrimitive(payload.lateFreeze))
        put(
            "managedApps",
            buildJsonArray {
                payload.managedApps.forEach { app ->
                    add(
                        buildJsonObject {
                            put("packageName", JsonPrimitive(app.packageName))
                            put("label", JsonPrimitive(app.label))
                            put(
                                "startMinuteOfDay",
                                app.startMinuteOfDay?.let { JsonPrimitive(it) } ?: JsonNull,
                            )
                            put(
                                "endMinuteOfDay",
                                app.endMinuteOfDay?.let { JsonPrimitive(it) } ?: JsonNull,
                            )
                        },
                    )
                }
            },
        )
    }.toString()

    fun decode(raw: String): SnapshotPayload {
        val root: JsonObject = json.parseToJsonElement(raw).jsonObject
        return SnapshotPayload(
            planDay = root.string("planDay"),
            planId = root.long("planId"),
            startMinuteOfDay = root.int("startMinuteOfDay"),
            endMinuteOfDay = root.int("endMinuteOfDay"),
            remindLeadMinutes = root.int("remindLeadMinutes"),
            graceMinutes = root.int("graceMinutes"),
            managedApps = root.array("managedApps").map { element ->
                val obj = element.jsonObject
                SnapshotManagedApp(
                    packageName = obj.string("packageName"),
                    label = obj.string("label"),
                    startMinuteOfDay = obj.optInt("startMinuteOfDay"),
                    endMinuteOfDay = obj.optInt("endMinuteOfDay"),
                )
            },
            frozenAtMillis = root.long("frozenAtMillis"),
            lateFreeze = root.boolean("lateFreeze"),
            version = root.int("version"),
        )
    }

    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.int

    private fun JsonObject.long(key: String): Long = getValue(key).jsonPrimitive.long

    private fun JsonObject.boolean(key: String): Boolean = getValue(key).jsonPrimitive.boolean

    private fun JsonObject.optInt(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

    private fun JsonObject.array(key: String): JsonArray = getValue(key).jsonArray
}
