package com.oblivion.os.input

import kotlin.math.abs
import kotlin.math.min

/** Produces Android wheel-axis units, not pixels. Recipients apply their platform scroll factor. */
class WheelMotion {
    private var direction = 0f
    private var rate = 0f
    private var speed = 1f
    private var acceleration = 1f
    private var smooth = true
    var running = false; private set
    private var pressed = false
    fun start(sign: Float, speed: Float, sensitivity: Float, acceleration: Float, smooth: Boolean): Float {
        direction = if (sign >= 0) 1f else -1f
        this.speed = speed.coerceIn(.5f, 2f) * sensitivity.coerceIn(.5f, 2f)
        this.acceleration = acceleration.coerceIn(.5f, 2f)
        this.smooth = smooth
        rate = 0f; pressed = true; running = true
        return direction * this.speed
    }
    fun release() { pressed = false; if (!smooth || rate == 0f) { rate = 0f; running = false } }
    fun cancel() { pressed = false; rate = 0f; running = false }
    fun tick(elapsedSeconds: Float): Float {
        if (!running) return 0f
        val dt = elapsedSeconds.coerceIn(0f, .05f)
        val target = 8f * speed
        rate = if (pressed) min(target, rate + 20f * acceleration * dt) else (rate - 35f * acceleration * dt).coerceAtLeast(0f)
        if (!pressed && rate == 0f) running = false
        return if (abs(rate) < .0001f) 0f else direction * rate * dt
    }
}
