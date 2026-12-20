package com.fridaynight.dancer.game

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hand.HandTrackingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Unified beat input: either controller trigger/A button or a bare-hand pinch
 * fires [onTap] on the main thread. All sources are edge-detected so holding a
 * trigger / pinch does not auto-fire. Every source is optional — the Compose
 * big hit button is the always-available fallback.
 */
class GameInputBridge(
    private val scope: CoroutineScope,
    private val onTap: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var controller: ControllerTrackingProvider? = null
    private var hand: HandTrackingProvider? = null
    private var pinchJob: Job? = null

    @Volatile private var prevButton = false
    @Volatile private var prevPinch = false

    private val actionListener =
        object : ControllerTrackingProvider.ControllerActionListener {
            override fun onControllerAction(data: ControllerActionData) {
                val action = data.right ?: data.left
                val pressed = action?.triggerPressed == true || action?.aButtonPressed == true
                if (pressed && !prevButton) dispatchTap()
                prevButton = pressed
            }
        }

    fun start() {
        runCatching {
            val c = ControllerTrackingProvider()
            c.addControllerActionListener(actionListener)
            c.start()
            controller = c
        }.onFailure { Log.w(TAG, "controller input unavailable: ${it.message}") }

        runCatching {
            val h = HandTrackingProvider()
            h.start()
            hand = h
            pinchJob = scope.launch(Dispatchers.Main.immediate) {
                while (isActive) {
                    runCatching {
                        val d = h.latestData
                        val pinch = maxOf(
                            d?.rightPinch?.pinchValue ?: 0f,
                            d?.leftPinch?.pinchValue ?: 0f,
                        )
                        val pinching = pinch >= PINCH_THRESHOLD
                        if (pinching && !prevPinch) dispatchTap()
                        prevPinch = pinching
                    }
                    delay(POLL_MS)
                }
            }
        }.onFailure { Log.w(TAG, "hand input unavailable: ${it.message}") }
    }

    private fun dispatchTap() {
        main.post { onTap() }
    }

    fun stop() {
        pinchJob?.cancel()
        pinchJob = null
        runCatching { controller?.removeControllerActionListener(actionListener) }
        runCatching { controller?.stop() }
        runCatching { hand?.stop() }
        controller = null
        hand = null
        prevButton = false
        prevPinch = false
    }

    companion object {
        private const val TAG = "FridayInput"
        private const val PINCH_THRESHOLD = 0.7f
        private const val POLL_MS = 18L
    }
}
