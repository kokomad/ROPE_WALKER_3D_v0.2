package com.khader.ropewalker

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Lightweight OpenGL ES prototype renderer. Replace primitive geometry with rigged 3D assets for production. */
class RopeRenderer : GLSurfaceView.Renderer {
    @Volatile var tilt = 0f
    @Volatile var requestJump = false
    @Volatile var crouching = false
    @Volatile var restart = false
    @Volatile var pauseToggle = false
    @Volatile var nextLevelRequested = false
    @Volatile var fallen = false
        private set
    @Volatile var completed = false
        private set
    @Volatile var balance = 0f
        private set
    @Volatile var coinCount = 0
        private set
    @Volatile var levelNumber = 1
        private set

    @Volatile private var progress = 0f
    private var sway = 0f
    private var jumpTimer = 0f
    private var elapsed = 0f
    private var paused = false
    private var lastFrame = 0L
    private val obstacles = floatArrayOf(.25f, .5f, .75f) // .5 = duck, others = jump
    private var program = 0
    private var posHandle = 0
    private var colorHandle = 0
    private var mvpHandle = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private val buffer: FloatBuffer = ByteBuffer.allocateDirect(512).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private val vertexShader = """
        uniform mat4 uMVP;
        attribute vec3 aPosition;
        void main() { gl_Position = uMVP * vec4(aPosition, 1.0); gl_PointSize = 15.0; }
    """
    private val fragmentShader = """
        precision mediump float;
        uniform vec4 uColor;
        void main() { gl_FragColor = uColor; }
    """

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.48f, 0.72f, 0.91f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        val vs = compile(GLES20.GL_VERTEX_SHADER, vertexShader)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragmentShader)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs); GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val link = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, link, 0)
        if (link[0] == 0) throw IllegalStateException("OpenGL shader link failed: ${GLES20.glGetProgramInfoLog(program)}")
        posHandle = GLES20.glGetAttribLocation(program, "aPosition")
        colorHandle = GLES20.glGetUniformLocation(program, "uColor")
        mvpHandle = GLES20.glGetUniformLocation(program, "uMVP")
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val ratio = width.toFloat() / max(1, height)
        Matrix.frustumM(projection, 0, -ratio, ratio, -1f, 1f, 2f, 100f)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1e9f).coerceAtMost(.05f)
        lastFrame = now
        if (pauseToggle) { paused = !paused; pauseToggle = false }
        if (nextLevelRequested) { if (completed) { levelNumber = if (levelNumber >= 60) 1 else levelNumber + 1; resetLevel() }; nextLevelRequested = false }
        if (restart) { resetLevel(); restart = false }
        if (!paused && !fallen && !completed) updateGame(dt)

        Matrix.setLookAtM(view, 0, 0f, 3.6f, 10.5f, 0f, 1.0f, 0f, 0f, 1f, 0f)
        drawSkyAndClouds()
        drawMountains()
        drawRope()
        drawHazards()
        drawCoins()
        drawPlatforms()
        drawPlayer()
        if (fallen) drawFallMarker()
        if (completed) drawFinishMarker()
    }

    private fun updateGame(dt: Float) {
        elapsed += dt
        val wind = sin(elapsed * (1.1f + levelNumber * .08f)) * (0.05f + levelNumber * .012f).coerceAtMost(.42f)
        val target = (tilt * .62f + wind).coerceIn(-1.35f, 1.35f)
        val correction = if (crouching) .045f else .075f
        sway += (target - sway) * (correction * dt * 60f).coerceAtMost(1f)
        balance = abs(sway).coerceIn(0f, 1f)
        if (abs(sway) > .96f) { fallen = true; return }

        if (requestJump) {
            if (jumpTimer <= 0f) jumpTimer = .52f
            requestJump = false
        }
        if (jumpTimer > 0f) jumpTimer = max(0f, jumpTimer - dt)
        
        run {
            val speed = (0.105f - levelNumber * .004f).coerceAtLeast(.065f)
            progress = min(1f, progress + dt * speed * (1f - balance * .42f))
        }
        for ((i, p) in obstacles.withIndex()) {
            if (abs(progress - p) < .01f && (if (i == 1) !crouching else jumpTimer <= 0f)) fallen = true
        }
        while (collected < 8 && progress >= (collected + 1) / 9f) { collected++; coinCount++ }
        if (!fallen && progress >= 1f) completed = true
    }

    private var collected = 0
    fun load(level: Int, coins: Int) { levelNumber = level.coerceIn(1, 60); coinCount = coins }
    private fun resetLevel() {
        if (!completed) coinCount -= collected // retry: give back this attempt's coins
        progress = 0f; sway = 0f; balance = 0f; jumpTimer = 0f; requestJump = false
        fallen = false; completed = false; elapsed = 0f; collected = 0
    }

    fun progressValue() = progress

    fun nextLevel() { nextLevelRequested = true }

    private fun drawSkyAndClouds() {
        val drift = (elapsed * .12f) % 2f
        for (i in 0..3) {
            val x = -7f + i * 4.5f + drift
            line(floatArrayOf(x, 4.2f, -10f, x + 1.3f, 4.2f, -10f), .92f, .96f, 1f, 10f)
        }
    }

    private fun drawMountains() {
        // Distant snow peaks and nearer green ridges.
        triangle(floatArrayOf(-10f,-1.5f,-7f, -6f,5.8f,-9f, -1f,-1.5f,-7f), .43f,.53f,.60f)
        triangle(floatArrayOf(-4f,-1.5f,-10f, 1f,7f,-12f, 6f,-1.5f,-10f), .54f,.62f,.68f)
        triangle(floatArrayOf(2f,-1.5f,-8f, 8f,5.2f,-10f, 13f,-1.5f,-8f), .36f,.48f,.55f)
        triangle(floatArrayOf(-9f,-1.5f,-3f, -6f,2.8f,-4f, -2f,-1.5f,-3f), .13f,.34f,.24f)
        triangle(floatArrayOf(3f,-1.5f,-3f, 7f,3.2f,-4f, 11f,-1.5f,-3f), .15f,.37f,.25f)
    }

    private fun drawRope() {
        val wave = sin(elapsed * 3f) * .045f
        val segments = 24
        for (i in 0 until segments) {
            val x1 = -5f + 10f * i / segments
            val x2 = -5f + 10f * (i + 1) / segments
            val y1 = .15f + sin(i * .35f + elapsed * 2f) * .035f + wave
            val y2 = .15f + sin((i + 1) * .35f + elapsed * 2f) * .035f + wave
            line(floatArrayOf(x1,y1,-1f, x2,y2,-1f), .12f,.075f,.045f, 4f)
        }
        line(floatArrayOf(-5f,-1f,-1f, -5f,.72f,-1f), .30f,.22f,.13f, 5f)
        line(floatArrayOf(5f,-1f,-1f, 5f,.72f,-1f), .30f,.22f,.13f, 5f)
        // Safety side cable, visually thinner than the walking rope.
        line(floatArrayOf(-5f,.48f,-1.1f, 5f,.48f,-1.1f), .42f,.42f,.43f, 2f)
    }

    private fun drawHazards() {
        for ((i, p) in obstacles.withIndex()) {
            val x = -4.5f + p * 9f
            if (i == 1) { // high bar: duck
                line(floatArrayOf(x, 1.15f, -.7f, x, 2.3f, -.7f), .95f, .75f, .1f, 8f)
                line(floatArrayOf(x - .3f, 1.15f, -.7f, x + .3f, 1.15f, -.7f), .9f, .15f, .1f, 12f)
            } else { // low barrier: jump
                triangle(floatArrayOf(x - .18f, .18f, -.7f, x + .18f, .18f, -.7f, x, .62f, -.7f), .95f, .4f, .08f)
            }
        }
    }

    private fun drawCoins() {
        for (i in 0..7) {
            val coinProgress = (i + 1) / 9f
            if (coinProgress < progress) continue
            val x = -4.5f + coinProgress * 9f
            val pulse = .18f + abs(sin(elapsed * 4f + i)) * .08f
            point(floatArrayOf(x, .48f + pulse, -.72f), 1f,.78f,.12f)
        }
    }

    private fun drawPlatforms() {
        triangle(floatArrayOf(-6.3f,-1.2f,0f, -4.4f,-1.2f,0f, -5.2f,.38f,0f), .38f,.29f,.19f)
        triangle(floatArrayOf(4.4f,-1.2f,0f, 6.3f,-1.2f,0f, 5.2f,.38f,0f), .38f,.29f,.19f)
    }

    private fun drawPlayer() {
        val x = -4.5f + progress * 9f
        val ropeY = .18f + sin(progress * 8f + elapsed * 2f) * .035f
        val airborne = if (jumpTimer > 0f) sin((jumpTimer / .52f) * Math.PI).toFloat().coerceAtLeast(0f) * .72f else 0f
        val y = ropeY + (if (crouching) .02f else .25f) + airborne
        val h = if (crouching) .5f else 1f
        val lean = sway * .42f
        val armSpread = if (abs(sway) > .4f) .78f else .62f
        // Stylized articulated adventurer placeholder: torso, head, arms, legs and backpack.
        line(floatArrayOf(x,y-.08f,-.70f, x+lean,y+.66f*h,-.70f), .72f,.13f,.08f, 10f)
        line(floatArrayOf(x+lean,y+.48f*h,-.70f, x-armSpread,y+.30f*h,-.70f), .82f,.61f,.42f, 6f)
        line(floatArrayOf(x+lean,y+.48f*h,-.70f, x+armSpread,y+.30f*h,-.70f), .82f,.61f,.42f, 6f)
        line(floatArrayOf(x,y-.08f,-.70f, x-.24f,y-.62f*h,-.70f), .12f,.13f,.16f, 7f)
        line(floatArrayOf(x,y-.08f,-.70f, x+.24f,y-.62f*h,-.70f), .12f,.13f,.16f, 7f)
        line(floatArrayOf(x-.12f,y+.35f*h,-.78f, x-.34f,y+.20f*h,-.78f), .16f,.25f,.35f, 5f)
        point(floatArrayOf(x+lean,y+.88f*h,-.70f), .88f,.68f,.48f)
    }

    private fun drawFallMarker() {
        line(floatArrayOf(-.8f,1.7f,-.5f, .8f,1.7f,-.5f), .95f,.12f,.08f, 5f)
    }

    private fun drawFinishMarker() {
        line(floatArrayOf(4.7f,.2f,-.8f, 4.7f,1.6f,-.8f), .95f,.92f,.75f, 4f)
        triangle(floatArrayOf(4.7f,1.6f,-.8f, 5.6f,1.35f,-.8f, 4.7f,1.1f,-.8f), .12f,.78f,.38f)
    }

    private fun triangle(v: FloatArray, r: Float, g: Float, b: Float) = draw(v, GLES20.GL_TRIANGLES, r,g,b)
    private fun line(v: FloatArray, r: Float, g: Float, b: Float, width: Float) {
        val dx = v[3] - v[0]; val dy = v[4] - v[1]
        val k = width * .007f / kotlin.math.hypot(dx, dy).coerceAtLeast(.001f)
        val nx = -dy * k; val ny = dx * k
        draw(floatArrayOf(v[0]+nx, v[1]+ny, v[2], v[0]-nx, v[1]-ny, v[2], v[3]+nx, v[4]+ny, v[5], v[3]-nx, v[4]-ny, v[5]),
            GLES20.GL_TRIANGLE_STRIP, r,g,b)
    }
    private fun point(v: FloatArray, r: Float, g: Float, b: Float) {
        val disc = FloatArray(14 * 3)
        for (i in 0 until 14) {
            val angle = (i - 1) * (2 * Math.PI / 12)
            disc[i*3] = v[0] + if (i == 0) 0f else (kotlin.math.cos(angle) * .17).toFloat()
            disc[i*3+1] = v[1] + if (i == 0) 0f else (kotlin.math.sin(angle) * .17).toFloat()
            disc[i*3+2] = v[2]
        }
        draw(disc, GLES20.GL_TRIANGLE_FAN, r,g,b)
    }

    private fun draw(v: FloatArray, mode: Int, r: Float, g: Float, b: Float) {
        buffer.clear(); buffer.put(v); buffer.position(0)
        Matrix.setIdentityM(model, 0)
        Matrix.multiplyMM(mvp,0,view,0,model,0)
        Matrix.multiplyMM(mvp,0,projection,0,mvp,0)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(mvpHandle,1,false,mvp,0)
        GLES20.glUniform4f(colorHandle,r,g,b,1f)
        GLES20.glEnableVertexAttribArray(posHandle)
        GLES20.glVertexAttribPointer(posHandle,3,GLES20.GL_FLOAT,false,0,buffer)
        GLES20.glDrawArrays(mode,0,v.size/3)
        GLES20.glDisableVertexAttribArray(posHandle)
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader,source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader,GLES20.GL_COMPILE_STATUS,status,0)
        if (status[0] == 0) throw IllegalStateException("OpenGL shader compile failed: ${GLES20.glGetShaderInfoLog(shader)}")
        return shader
    }
}
