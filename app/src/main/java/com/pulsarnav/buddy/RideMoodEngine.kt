package com.pulsarnav.buddy

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.sqrt

enum class BuddyMood {
    HIDDEN,
    IDLE,
    ANGRY,
    BRACING,
    CALM_ECO
}

enum class SensitivityPreset(
    val accelThresholdMs2: Float,
    val brakeThresholdMs2: Float,
    val gpsJumpKmhPerSec: Float,
    val ecoVarianceMaxMs2: Float
) {
    CITY(accelThresholdMs2 = 2.4f, brakeThresholdMs2 = -3.0f, gpsJumpKmhPerSec = 7.5f, ecoVarianceMaxMs2 = 0.70f),
    BALANCED(accelThresholdMs2 = 2.8f, brakeThresholdMs2 = -3.4f, gpsJumpKmhPerSec = 9.0f, ecoVarianceMaxMs2 = 0.55f),
    SPORT(accelThresholdMs2 = 3.5f, brakeThresholdMs2 = -4.2f, gpsJumpKmhPerSec = 11.5f, ecoVarianceMaxMs2 = 0.45f)
}

data class BuddyDisplayState(
    val mood: BuddyMood = BuddyMood.HIDDEN,
    val label: String = "",
    val subLabel: String = "",
    val intensity: Float = 0f,          // 0.0..1.0 animation intensity
    val visibleUntilMs: Long = 0L,
    val triggeredAtMs: Long = 0L,
    val currentSpeedKmh: Float = 0f,
    val forwardAccelMs2: Float = 0f,
    val leanAngleDeg: Float = 0f
)

/**
 * Computes real-time riding dynamics (hard acceleration, hard braking, smooth eco cruising)
 * from Android's IMU sensors and GPS speed, emitting event-based BuddyDisplayState updates.
 *
 * Designed for pocket-carried phones: uses sensor-fused linear acceleration magnitude +
 * GPS speed delta so orientation inside a pocket or tank bag does not break detection.
 */
class RideMoodEngine(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val linearAccelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val _state = MutableStateFlow(BuddyDisplayState())
    val state: StateFlow<BuddyDisplayState> = _state.asStateFlow()

    @Volatile
    var sensitivity: SensitivityPreset = SensitivityPreset.BALANCED

    @Volatile
    var enabled: Boolean = true

    @Volatile
    var alwaysOn: Boolean = true

    // Low-pass filter state to reject road vibrations and potholes
    private var filteredAccelMag = 0f
    private var lastGpsSpeedKmh = 0f
    private var lastGpsTimeMs = 0L
    private var latestLeanDeg = 0f

    // Sustained-event trackers
    private var highAccelStartMs = 0L
    private var hardBrakeStartMs = 0L
    private var smoothEcoStartMs = 0L
    private var lastEcoPopupMs = 0L
    private var lastAngryPopupMs = 0L

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private var isRunning = false

    fun start() {
        if (isRunning) return
        isRunning = true
        linearAccelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        if (!isRunning) return
        isRunning = false
        sensorManager.unregisterListener(this)
        _state.value = BuddyDisplayState(mood = BuddyMood.HIDDEN)
    }

    /**
     * Feed GPS updates from PulsarNav's FusedLocationProviderClient or LocationListener.
     */
    fun onLocationUpdate(location: Location) {
        val now = System.currentTimeMillis()
        val speedKmh = if (location.hasSpeed()) location.speed * 3.6f else 0f
        val dtSec = if (lastGpsTimeMs > 0L) (now - lastGpsTimeMs) / 1000f else 0f

        if (dtSec in 0.25f..3.0f) {
            val gpsAccelKmhPerSec = (speedKmh - lastGpsSpeedKmh) / dtSec
            val gpsAccelMs2 = gpsAccelKmhPerSec / 3.6f
            evaluateDynamics(now, speedKmh, gpsAccelMs2, gpsAccelKmhPerSec)
        } else {
            _state.value = _state.value.copy(currentSpeedKmh = speedKmh)
        }

        lastGpsSpeedKmh = speedKmh
        lastGpsTimeMs = now
    }

    /**
     * Manual test trigger so you can preview animations on the N250 SS TFT while parked.
     */
    fun triggerTestMood(mood: BuddyMood, durationMs: Long = 5000L) {
        val now = System.currentTimeMillis()
        val (label, sub, intensity) = when (mood) {
            BuddyMood.ANGRY -> Triple("FULL SEND!", "+0.42 G", 1.0f)
            BuddyMood.BRACING -> Triple("HARD BRAKE", "-0.48 G", 0.9f)
            BuddyMood.CALM_ECO -> Triple("ECO 40+", "SMOOTH CRUISE", 0.7f)
            BuddyMood.IDLE -> Triple("READY", "CHILLING", 0.3f)
            BuddyMood.HIDDEN -> Triple("", "", 0f)
        }
        _state.value = _state.value.copy(
            mood = mood,
            label = label,
            subLabel = sub,
            intensity = intensity,
            triggeredAtMs = now,
            visibleUntilMs = if (mood == BuddyMood.HIDDEN) 0L else now + durationMs
        )
    }

    /**
     * Call on every TFT frame tick to auto-hide expired event pop-ups.
     */
    fun currentActiveState(nowMs: Long = System.currentTimeMillis()): BuddyDisplayState {
        val current = _state.value
        if (!enabled) {
            return if (current.mood != BuddyMood.HIDDEN) {
                current.copy(mood = BuddyMood.HIDDEN, intensity = 0f, label = "", subLabel = "").also { _state.value = it }
            } else {
                current
            }
        }
        val isEventMood = current.mood == BuddyMood.ANGRY ||
            current.mood == BuddyMood.BRACING ||
            current.mood == BuddyMood.CALM_ECO
        if (isEventMood && nowMs <= current.visibleUntilMs) {
            return current
        }
        return if (alwaysOn) {
            val spd = current.currentSpeedKmh.toInt()
            val idleState = current.copy(
                mood = BuddyMood.IDLE,
                label = if (spd >= 3) "CRUISING" else "READY",
                subLabel = if (spd >= 3) "$spd km/h" else "N250 SS",
                intensity = 0.25f,
                visibleUntilMs = Long.MAX_VALUE
            )
            _state.value = idleState
            idleState
        } else {
            val hidden = current.copy(mood = BuddyMood.HIDDEN, intensity = 0f, label = "", subLabel = "")
            _state.value = hidden
            hidden
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!enabled) return
        val now = System.currentTimeMillis()

        when (event.sensor.type) {
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                // Horizontal-dominant linear acceleration magnitude, smoothed against engine/road buzz
                val rawMag = sqrt(ax * ax + ay * ay + az * az)
                filteredAccelMag = filteredAccelMag * 0.80f + rawMag * 0.20f

                // Track high-G bursts only when moving to avoid pocket handling triggers at stops
                if (lastGpsSpeedKmh >= 8f && filteredAccelMag >= sensitivity.accelThresholdMs2) {
                    if (highAccelStartMs == 0L) highAccelStartMs = now
                } else {
                    highAccelStartMs = 0L
                }
            }

            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                val rollDeg = Math.toDegrees(orientationAngles[2].toDouble()).toFloat()
                latestLeanDeg = latestLeanDeg * 0.85f + rollDeg.coerceIn(-55f, 55f) * 0.15f
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun evaluateDynamics(
        nowMs: Long,
        speedKmh: Float,
        gpsAccelMs2: Float,
        gpsJumpKmhPerSec: Float
    ) {
        if (!enabled) return
        val preset = sensitivity

        // 1. Hard Acceleration -> ANGRY pop-up
        val imuSustainedAccel = highAccelStartMs > 0L && (nowMs - highAccelStartMs) >= 350L
        val gpsHardPull = speedKmh >= 12f && gpsJumpKmhPerSec >= preset.gpsJumpKmhPerSec
        if ((imuSustainedAccel && gpsAccelMs2 > 1.2f) || gpsHardPull) {
            smoothEcoStartMs = 0L
            if (nowMs - lastAngryPopupMs >= 6500L) {
                lastAngryPopupMs = nowMs
                val peakG = maxOf(gpsAccelMs2, filteredAccelMag) / 9.81f
                _state.value = BuddyDisplayState(
                    mood = BuddyMood.ANGRY,
                    label = "FULL SEND!",
                    subLabel = String.format(Locale.US, "+%.2f G", peakG),
                    intensity = (peakG / 0.5f).coerceIn(0.5f, 1.0f),
                    triggeredAtMs = nowMs,
                    visibleUntilMs = nowMs + 4500L,
                    currentSpeedKmh = speedKmh,
                    forwardAccelMs2 = gpsAccelMs2,
                    leanAngleDeg = latestLeanDeg
                )
                return
            }
        }

        // 2. Hard Braking -> BRACING pop-up
        if (speedKmh >= 10f && gpsAccelMs2 <= preset.brakeThresholdMs2) {
            smoothEcoStartMs = 0L
            if (hardBrakeStartMs == 0L) hardBrakeStartMs = nowMs
            if (nowMs - hardBrakeStartMs >= 250L) {
                val brakeG = abs(gpsAccelMs2) / 9.81f
                _state.value = BuddyDisplayState(
                    mood = BuddyMood.BRACING,
                    label = "BRAKING!",
                    subLabel = String.format(Locale.US, "-%.2f G", brakeG),
                    intensity = (brakeG / 0.6f).coerceIn(0.5f, 1.0f),
                    triggeredAtMs = nowMs,
                    visibleUntilMs = nowMs + 3000L,
                    currentSpeedKmh = speedKmh,
                    forwardAccelMs2 = gpsAccelMs2,
                    leanAngleDeg = latestLeanDeg
                )
                return
            }
        } else {
            hardBrakeStartMs = 0L
        }

        // 3. Smooth Eco Cruising (N250 40+ km/l sweet spot: 38..68 km/h, gentle throttle)
        val inEcoSpeedBand = speedKmh in 38f..68f
        val isSmoothThrottle = abs(gpsAccelMs2) <= preset.ecoVarianceMaxMs2 && filteredAccelMag <= 1.2f
        if (inEcoSpeedBand && isSmoothThrottle) {
            if (smoothEcoStartMs == 0L) smoothEcoStartMs = nowMs
            val sustainedEcoMs = nowMs - smoothEcoStartMs
            if (sustainedEcoMs >= 6000L && (nowMs - lastEcoPopupMs) >= 22000L) {
                lastEcoPopupMs = nowMs
                _state.value = BuddyDisplayState(
                    mood = BuddyMood.CALM_ECO,
                    label = "ECO 40+",
                    subLabel = "${speedKmh.toInt()} km/h",
                    intensity = 0.75f,
                    triggeredAtMs = nowMs,
                    visibleUntilMs = nowMs + 5000L,
                    currentSpeedKmh = speedKmh,
                    forwardAccelMs2 = gpsAccelMs2,
                    leanAngleDeg = latestLeanDeg
                )
                return
            }
        } else {
            smoothEcoStartMs = 0L
        }

        // Keep live telemetry fields fresh without overriding an active pop-up
        _state.value = _state.value.copy(
            currentSpeedKmh = speedKmh,
            forwardAccelMs2 = gpsAccelMs2,
            leanAngleDeg = latestLeanDeg
        )
    }
}
