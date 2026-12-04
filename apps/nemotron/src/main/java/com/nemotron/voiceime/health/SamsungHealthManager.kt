package com.nemotron.voiceime.health

import android.content.Context
import android.app.Activity
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.data.Field
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.LocalDateFilter
import com.samsung.android.sdk.health.data.request.LocalTimeFilter
import com.samsung.android.sdk.health.data.request.Ordering
import com.samsung.android.sdk.health.data.request.ReadDataRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Lee Samsung Health Data SDK directamente y devuelve un snapshot JSON. */
class SamsungHealthManager(context: Context, @Suppress("UNUSED_PARAMETER") scope: CoroutineScope) {
    // Resolve SDK reflection metadata once per transfer, not for every point
    // in the 30-day history. Keep every field and session value unchanged.
    private val pointFields = mutableMapOf<Class<*>, List<java.lang.reflect.Field>>()
    private val sessionMethods = mutableMapOf<Class<*>, MutableMap<String, java.lang.reflect.Method>>()
    // SDK 1.1.0 allocates internal executor pools for every store and has no
    // public close method. Reuse one process-wide store; SDK suspend requests
    // still cancel their own future when the calling coroutine is cancelled.
    private val store = stores.get(context)
    // Samsung Health may keep the last weight measurement for years, while
    // the other streams are intentionally limited to recent data.
    private val bodyCompositionHistorySeconds = 10L * 365L * 24L * 60L * 60L

    // Son tipos que Samsung Health Data SDK expone como registros legibles.
    private val readableTypes: List<DataType> = listOf(
        DataTypes.EXERCISE,
        DataTypes.EXERCISE_LOCATION,
        DataTypes.HEART_RATE,
        DataTypes.STEPS,
        DataTypes.ACTIVITY_SUMMARY,
        DataTypes.FLOORS_CLIMBED,
        DataTypes.SLEEP,
        DataTypes.SLEEP_GOAL,
        DataTypes.STEPS_GOAL,
        DataTypes.ACTIVE_CALORIES_BURNED_GOAL,
        DataTypes.ACTIVE_TIME_GOAL,
        DataTypes.ENERGY_SCORE,
        DataTypes.USER_PROFILE,
        DataTypes.BLOOD_OXYGEN,
        DataTypes.BLOOD_GLUCOSE,
        DataTypes.BLOOD_PRESSURE,
        DataTypes.BODY_COMPOSITION,
        DataTypes.WATER_INTAKE,
        DataTypes.WATER_INTAKE_GOAL,
        DataTypes.NUTRITION,
        DataTypes.NUTRITION_GOAL,
        DataTypes.BODY_TEMPERATURE,
        DataTypes.SKIN_TEMPERATURE,
        DataTypes.SLEEP_APNEA,
        DataTypes.IRREGULAR_HEART_RHYTHM_NOTIFICATION
    )

    private fun permissions(): Set<Permission> = readableTypes
        .map { Permission.of(it, AccessType.READ) }
        .toSet()

    private companion object {
        val stores = HealthStorePool { app, sdkScope -> HealthDataService.getStore(app, sdkScope) }
    }

    fun permissionSetForSetup(): Set<Permission> = permissions()

    suspend fun grantedPermissions(): Set<Permission> = withContext(Dispatchers.IO) {
        store.getGrantedPermissions(permissions())
    }

    suspend fun requestPermissions(
        permissions: Set<Permission>,
        activity: Activity
    ): Set<Permission> = store.requestPermissions(permissions, activity)

    suspend fun readAllData(
        start: Instant,
        end: Instant,
        grantedPermissions: Set<Permission>? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val endLocal = LocalDateTime.ofInstant(end, ZoneId.systemDefault())
        val result = JSONObject()

        val typesToRead = grantedPermissions?.let { granted ->
            readableTypes.filter { Permission.of(it, AccessType.READ) in granted }
        } ?: readableTypes
        for (type in typesToRead) {
            try {
                val typeStart = when (type) {
                    DataTypes.BODY_COMPOSITION -> start.minusSeconds(bodyCompositionHistorySeconds)
                    // Exercise history can become large enough for Samsung's
                    // SDK to time out before today's data can be uploaded.
                    DataTypes.EXERCISE -> maxOf(
                        start,
                        LocalDate.now(ZoneId.systemDefault()).atStartOfDay(ZoneId.systemDefault()).toInstant()
                    )
                    else -> start
                }
                val typeFilter = LocalTimeFilter.of(
                    LocalDateTime.ofInstant(typeStart, ZoneId.systemDefault()), endLocal
                )
                @Suppress("UNCHECKED_CAST")
                val readable = type as DataType.Readable<HealthDataPoint, ReadDataRequest.Builder<HealthDataPoint>>
                @Suppress("UNCHECKED_CAST")
                val builder = readable.readDataRequestBuilder as ReadDataRequest.DualTimeBuilder<HealthDataPoint>
                val timeoutMs = when (type) {
                    DataTypes.EXERCISE -> 15_000L
                    DataTypes.BODY_COMPOSITION -> 5_000L
                    else -> 2_000L
                }
                val response = withTimeoutOrNull(timeoutMs) {
                    store.readData(
                        builder.setLocalTimeFilter(typeFilter).setOrdering(Ordering.ASC).build()
                    )
                }
                if (response == null) {
                    android.util.Log.w("SamsungHealthManager",
                        "Tiempo agotado leyendo ${type.name} tras ${timeoutMs}ms; se omite del snapshot")
                    if (type == DataTypes.EXERCISE) {
                        throw IllegalStateException("Samsung Health no respondió a la consulta de ejercicio")
                    }
                    continue
                }
                val points = JSONArray()
                // Puede haber años de mediciones de peso. El agente necesita
                // el valor más reciente y Firestore limita cada documento a
                // 1 MiB; conservar todo el histórico rompería la subida.
                val dataPoints = if (type == DataTypes.BODY_COMPOSITION) {
                    response.dataList.takeLast(1)
                } else response.dataList
                dataPoints.forEach { points.put(pointToJson(type, it)) }
                result.put(type.name, points)
                if (type == DataTypes.EXERCISE) {
                    android.util.Log.i("SamsungHealthManager", "Ejercicio leído: ${points.length()} registros")
                    // Use Samsung Health's official aggregate for the daily
                    // exercise duration. Session logs omit pauses while full
                    // start/end spans include idle gaps between activity.
                    val today = LocalDate.now(ZoneId.systemDefault())
                    val aggregateRequest = DataType.ExerciseType.TOTAL_DURATION.requestBuilder
                        .setLocalDateFilter(LocalDateFilter.of(today, today.plusDays(1)))
                        .build()
                    val aggregate = withTimeoutOrNull(timeoutMs) {
                        store.aggregateData(aggregateRequest)
                    }
                    val durations = aggregate?.dataList.orEmpty().mapNotNull { it.value }
                    if (durations.isNotEmpty()) {
                        val seconds = durations.sumOf {
                            it.seconds.toDouble() + it.nano / 1_000_000_000.0
                        }
                        result.put("exerciseTotalDurationSeconds", seconds)
                        android.util.Log.i(
                            "SamsungHealthManager",
                            "Duración agregada de ejercicio hoy: ${seconds.toLong()}s (${durations.size} valores)"
                        )
                    } else {
                        android.util.Log.w(
                            "SamsungHealthManager",
                            "Samsung Health no devolvió la duración agregada de ejercicio de hoy"
                        )
                    }
                    // Preserve the historical records when Samsung can return
                    // them quickly; a slow history must not block today's sync.
                    if (typeStart.isAfter(start)) {
                        val history = try {
                            withTimeoutOrNull(5_000L) {
                                val historyFilter = LocalTimeFilter.of(
                                    LocalDateTime.ofInstant(start, ZoneId.systemDefault()),
                                    LocalDateTime.ofInstant(typeStart, ZoneId.systemDefault())
                                )
                                store.readData(
                                    builder.setLocalTimeFilter(historyFilter)
                                        .setOrdering(Ordering.ASC).build()
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            android.util.Log.w("SamsungHealthManager", "Histórico de ejercicio no disponible: ${e.message}")
                            null
                        }
                        if (history != null) {
                            val currentIds = (0 until points.length()).mapNotNull {
                                points.optJSONObject(it)?.optString("uid")
                            }.toHashSet()
                            history.dataList.forEach { point ->
                                if (currentIds.add(point.uid.toString())) points.put(pointToJson(type, point))
                            }
                            android.util.Log.i("SamsungHealthManager", "Histórico de ejercicio: ${history.dataList.size} registros")
                        } else {
                            android.util.Log.w("SamsungHealthManager", "Histórico de ejercicio omitido por tiempo; se conservan los registros de hoy")
                        }
                    }
                }
            } catch (e: Exception) {
                // Unavailable/ungranted types do not prevent the rest of the snapshot,
                // pero dejamos el motivo en log para no ocultar BODY_COMPOSITION.
                android.util.Log.w("SamsungHealthManager",
                    "No se pudo leer ${type.name}: ${e.javaClass.simpleName}: ${e.message}")
                if (e is CancellationException || type == DataTypes.EXERCISE) throw e
            }
        }
        result
    }

    private fun pointToJson(type: DataType, point: HealthDataPoint): JSONObject {
        val out = JSONObject()
        out.put("uid", point.uid)
        out.put("startTime", point.startTime.toString())
        out.put("endTime", point.endTime.toString())
        out.put("dataType", type.name)
        // Los campos públicos del DataType son la forma oficial de extraer valores.
        pointFields.getOrPut(type.javaClass) { type.javaClass.fields
            .filter { it.type == Field::class.java }
            // Samsung exposes SERIES_DATA as a Java object toString with
            // thousands of internal references. It is not useful remotely
            // and can push the Firestore document above 1 MiB.
            .filter { it.name != "SERIES_DATA" } }
            .forEach { field ->
                runCatching {
                    val sdkField = field.get(null) as Field<Any>
                    point.getValue(sdkField)?.let { value ->
                        if (field.name == "SESSIONS" && value is List<*>) {
                            val details = JSONArray()
                            value.forEach { session ->
                                if (session != null) {
                                    val methods = sessionMethods.getOrPut(session.javaClass) { mutableMapOf() }
                                    val call: (String) -> Any? = { name ->
                                        methods.getOrPut(name) { session.javaClass.getMethod(name) }.invoke(session)
                                    }
                                    details.put(JSONObject()
                                        .put("startTime", call("getStartTime").toString())
                                        .put("endTime", call("getEndTime").toString())
                                        .put("durationSeconds", call("getDuration").toString())
                                        .put("distanceMeters", call("getDistance"))
                                        .put("calories", call("getCalories"))
                                        .put("meanHeartRate", call("getMeanHeartRate"))
                                        .put("maxHeartRate", call("getMaxHeartRate"))
                                        .put("meanSpeed", call("getMeanSpeed"))
                                        .put("maxSpeed", call("getMaxSpeed"))
                                        .put("meanCadence", call("getMeanCadence"))
                                        .put("meanPower", call("getMeanPower"))
                                        .put("autoDetected", call("getAutoDetected")))
                                }
                            }
                            out.put("sessionDetails", details)
                        } else out.put(field.name, value.toString())
                    }
                }
            }
        return out
    }
}
