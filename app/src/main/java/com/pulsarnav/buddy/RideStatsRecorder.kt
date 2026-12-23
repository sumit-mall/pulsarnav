package com.pulsarnav.buddy

import android.content.Context
import android.location.Location
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

data class RideSessionStats(
    val id: Long = System.currentTimeMillis(),
    val startTimeMs: Long = System.currentTimeMillis(),
    val endTimeMs: Long = 0L,
    val distanceKm: Float = 0f,
    val durationSec: Long = 0L,
    val topSpeedKmh: Float = 0f,
    val avgSpeedKmh: Float = 0f,
    val bestZeroTo60Sec: Float? = null,
    val bestZeroTo100Sec: Float? = null,
    val peakAccelG: Float = 0f,
    val peakBrakeG: Float = 0f,
    val maxLeftLeanDeg: Float = 0f,
    val maxRightLeanDeg: Float = 0f,
    val ecoPercent: Int = 0,
    val angryCount: Int = 0,
    val estimatedFuelLiters: Float = 0f
)

/**
 * Automatically records detailed per-ride analytics when the bike connects over BLE,
 * saving sessions offline in local JSON (matching PulsarNav's zero-cloud architecture).
 */
class RideStatsRecorder(private val context: Context) {

    private val storageFile = File(context.filesDir, "pulsarnav_ride_stats.json")

    private val _activeSession = MutableStateFlow<RideSessionStats?>(null)
    val activeSession: StateFlow<RideSessionStats?> = _activeSession.asStateFlow()

    private val _history = MutableStateFlow<List<RideSessionStats>>(loadHistory())
    val history: StateFlow<List<RideSessionStats>> = _history.asStateFlow()

    @Volatile
    var baselineMileageKmpl: Float = 40.0f // Updated from PulsarNav's fuel ledger

    private var lastLocation: Location? = null
    private var launchStartMs: Long = 0L
    private var movingSamples = 0
    private var ecoSamples = 0
    private var lastMood: BuddyMood = BuddyMood.HIDDEN

    fun startSession() {
        if (_activeSession.value != null) return
        lastLocation = null
        launchStartMs = 0L
        movingSamples = 0
        ecoSamples = 0
        lastMood = BuddyMood.HIDDEN
        _activeSession.value = RideSessionStats(startTimeMs = System.currentTimeMillis())
    }

    fun onTelemetryTick(location: Location, buddyState: BuddyDisplayState) {
        val current = _activeSession.value ?: return
        val now = System.currentTimeMillis()
        val speedKmh = if (location.hasSpeed()) location.speed * 3.6f else 0f

        var addedKm = 0f
        lastLocation?.let { prev ->
            val meters = prev.distanceTo(location)
            // Reject GPS teleportation spikes
            if (meters in 1.5f..250f) {
                addedKm = meters / 1000f
            }
        }
        lastLocation = location

        // 0-60 and 0-100 km/h split timer
        var best60 = current.bestZeroTo60Sec
        var best100 = current.bestZeroTo100Sec
        if (speedKmh < 3f) {
            launchStartMs = 0L
        } else if (launchStartMs == 0L && speedKmh in 3f..12f) {
            launchStartMs = now
        } else if (launchStartMs > 0L) {
            val elapsedSec = (now - launchStartMs) / 1000f
            if (speedKmh >= 60f && elapsedSec in 1.5f..20f) {
                if (best60 == null || elapsedSec < best60) best60 = elapsedSec
            }
            if (speedKmh >= 100f && elapsedSec in 4.0f..35f) {
                if (best100 == null || elapsedSec < best100) best100 = elapsedSec
                launchStartMs = 0L
            }
        }

        // Eco riding percentage
        if (speedKmh >= 10f) {
            movingSamples++
            if (speedKmh in 38f..68f && abs(buddyState.forwardAccelMs2) <= 0.65f) {
                ecoSamples++
            }
        }

        val totalDistKm = current.distanceKm + addedKm
        val durationSec = ((now - current.startTimeMs) / 1000L).coerceAtLeast(1L)
        val avgKmh = if (durationSec > 5L) (totalDistKm / (durationSec / 3600f)) else speedKmh
        val gVal = buddyState.forwardAccelMs2 / 9.81f
        val newPeakAccel = if (gVal > current.peakAccelG) gVal else current.peakAccelG
        val newPeakBrake = if (gVal < 0f && abs(gVal) > current.peakBrakeG) abs(gVal) else current.peakBrakeG
        val leftLean = if (buddyState.leanAngleDeg < 0f) maxOf(current.maxLeftLeanDeg, abs(buddyState.leanAngleDeg)) else current.maxLeftLeanDeg
        val rightLean = if (buddyState.leanAngleDeg > 0f) maxOf(current.maxRightLeanDeg, buddyState.leanAngleDeg) else current.maxRightLeanDeg
        val ecoPct = if (movingSamples > 0) ((ecoSamples * 100f) / movingSamples).toInt() else 0
        val angryBump = if (buddyState.mood == BuddyMood.ANGRY && lastMood != BuddyMood.ANGRY) 1 else 0
        lastMood = buddyState.mood

        _activeSession.value = current.copy(
            distanceKm = totalDistKm,
            durationSec = durationSec,
            topSpeedKmh = maxOf(current.topSpeedKmh, speedKmh),
            avgSpeedKmh = avgKmh,
            bestZeroTo60Sec = best60,
            bestZeroTo100Sec = best100,
            peakAccelG = newPeakAccel,
            peakBrakeG = newPeakBrake,
            maxLeftLeanDeg = leftLean,
            maxRightLeanDeg = rightLean,
            ecoPercent = ecoPct,
            angryCount = current.angryCount + angryBump,
            estimatedFuelLiters = if (baselineMileageKmpl > 0f) totalDistKm / baselineMileageKmpl else 0f
        )
    }

    fun stopAndSaveSession() {
        val current = _activeSession.value ?: return
        _activeSession.value = null
        // Ignore trivial < 100m bench tests
        if (current.distanceKm < 0.1f) return

        val finished = current.copy(endTimeMs = System.currentTimeMillis())
        val updated = listOf(finished) + _history.value.take(99)
        _history.value = updated
        persistHistory(updated)
    }

    private fun persistHistory(items: List<RideSessionStats>) {
        val arr = JSONArray()
        items.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("startTimeMs", s.startTimeMs)
                put("endTimeMs", s.endTimeMs)
                put("distanceKm", s.distanceKm.toDouble())
                put("durationSec", s.durationSec)
                put("topSpeedKmh", s.topSpeedKmh.toDouble())
                put("avgSpeedKmh", s.avgSpeedKmh.toDouble())
                put("bestZeroTo60Sec", s.bestZeroTo60Sec?.toDouble() ?: JSONObject.NULL)
                put("bestZeroTo100Sec", s.bestZeroTo100Sec?.toDouble() ?: JSONObject.NULL)
                put("peakAccelG", s.peakAccelG.toDouble())
                put("peakBrakeG", s.peakBrakeG.toDouble())
                put("maxLeftLeanDeg", s.maxLeftLeanDeg.toDouble())
                put("maxRightLeanDeg", s.maxRightLeanDeg.toDouble())
                put("ecoPercent", s.ecoPercent)
                put("angryCount", s.angryCount)
                put("estimatedFuelLiters", s.estimatedFuelLiters.toDouble())
            })
        }
        storageFile.writeText(arr.toString())
    }

    private fun loadHistory(): List<RideSessionStats> {
        if (!storageFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(storageFile.readText())
            List(arr.length()) { idx ->
                val o = arr.getJSONObject(idx)
                RideSessionStats(
                    id = o.getLong("id"),
                    startTimeMs = o.getLong("startTimeMs"),
                    endTimeMs = o.optLong("endTimeMs", 0L),
                    distanceKm = o.optDouble("distanceKm", 0.0).toFloat(),
                    durationSec = o.optLong("durationSec", 0L),
                    topSpeedKmh = o.optDouble("topSpeedKmh", 0.0).toFloat(),
                    avgSpeedKmh = o.optDouble("avgSpeedKmh", 0.0).toFloat(),
                    bestZeroTo60Sec = if (o.isNull("bestZeroTo60Sec")) null else o.getDouble("bestZeroTo60Sec").toFloat(),
                    bestZeroTo100Sec = if (o.isNull("bestZeroTo100Sec")) null else o.getDouble("bestZeroTo100Sec").toFloat(),
                    peakAccelG = o.optDouble("peakAccelG", 0.0).toFloat(),
                    peakBrakeG = o.optDouble("peakBrakeG", 0.0).toFloat(),
                    maxLeftLeanDeg = o.optDouble("maxLeftLeanDeg", 0.0).toFloat(),
                    maxRightLeanDeg = o.optDouble("maxRightLeanDeg", 0.0).toFloat(),
                    ecoPercent = o.optInt("ecoPercent", 0),
                    angryCount = o.optInt("angryCount", 0),
                    estimatedFuelLiters = o.optDouble("estimatedFuelLiters", 0.0).toFloat()
                )
            }
        }.getOrDefault(emptyList())
    }
}
