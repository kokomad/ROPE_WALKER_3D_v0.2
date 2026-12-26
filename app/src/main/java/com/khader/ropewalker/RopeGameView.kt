package com.khader.ropewalker

import android.content.Context
import android.opengl.GLSurfaceView

class RopeGameView(context: Context) : GLSurfaceView(context) {
    private val renderer = RopeRenderer()
    init {
        setEGLContextClientVersion(2)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }
    fun load(level: Int, coins: Int) { renderer.load(level, coins) }
    fun setTilt(value: Float) { renderer.tilt = value }
    fun jump() { renderer.requestJump = true }
    fun setCrouching(value: Boolean) { renderer.crouching = value }
    fun restart() { renderer.restart = true }
    fun togglePause() { renderer.pauseToggle = true }
    fun nextLevel() { renderer.nextLevel() }
    fun isFallen() = renderer.fallen
    fun isComplete() = renderer.completed
    fun balanceValue() = renderer.balance
    fun progressPercent() = (renderer.progressValue() * 100).toInt().coerceIn(0, 100)
    fun coins() = renderer.coinCount
    fun level() = renderer.levelNumber
}
