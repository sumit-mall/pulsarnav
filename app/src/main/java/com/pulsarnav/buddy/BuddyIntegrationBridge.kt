package com.pulsarnav.buddy

import android.content.Context
import android.graphics.Canvas
import android.location.Location

/**
 * Single-entry singleton facade that wires RideMoodEngine, BuddyOverlayRenderer,
 * and RideStatsRecorder into PulsarNav with minimal edits to existing files.
 */
object BuddyIntegrationBridge {

    @Volatile
    private var moodEngine: RideMoodEngine? = null

    @Volatile
    private var statsRecorder: RideStatsRecorder? = null

    private val renderer = BuddyOverlayRenderer()

    @Volatile
    var standaloneDarkMode: Boolean = false

    fun init(context: Context) {
        val appCtx = context.applicationContext
        if (moodEngine == null) {
            moodEngine = RideMoodEngine(appCtx)
        }
        if (statsRecorder == null) {
            statsRecorder = RideStatsRecorder(appCtx)
        }
    }

    fun engine(): RideMoodEngine? = moodEngine
    fun recorder(): RideStatsRecorder? = statsRecorder

    /** Call when BikeBleForegroundService connects to PULSAR6051. */
    fun onBikeConnected(context: Context) {
        init(context)
        moodEngine?.start()
        statsRecorder?.startSession()
    }

    /** Call when BikeBleForegroundService disconnects from PULSAR6051. */
    fun onBikeDisconnected() {
        moodEngine?.stop()
        statsRecorder?.stopAndSaveSession()
    }

    /** Call from PulsarNav's GPS location callback. */
    fun onGpsLocation(location: Location) {
        val engine = moodEngine ?: return
        engine.onLocationUpdate(location)
        statsRecorder?.onTelemetryTick(location, engine.currentActiveState())
    }

    /**
     * Call inside TftCockpitDisplayController or TftWifiMirrorManager right before
     * compressing the 800x480 Bitmap to JPEG for UDP 5556 streaming.
     */
    fun renderOverlayIfVisible(canvas: Canvas) {
        val engine = moodEngine ?: return
        val state = engine.currentActiveState()
        renderer.draw(
            canvas = canvas,
            state = state,
            standaloneDarkMode = standaloneDarkMode
        )
    }

    /** Trigger a parked preview animation on the TFT. */
    fun triggerTestMood(mood: BuddyMood) {
        moodEngine?.triggerTestMood(mood)
    }
}
