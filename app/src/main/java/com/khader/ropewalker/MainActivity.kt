package com.khader.ropewalker

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.sqrt

class MainActivity : Activity(), SensorEventListener {
    private lateinit var sensors: SensorManager
    private lateinit var game: RopeGameView
    private lateinit var status: TextView
    private lateinit var progressText: TextView
    private var roll = 0f
    private var neutralRoll = 0f
    private var calibrated = false
    private val standUp = Runnable { game.setCrouching(false) }
    private val prefs by lazy { getSharedPreferences("save", MODE_PRIVATE) }
    private var smoothTilt = 0f
    private var lastUiUpdate = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        game = RopeGameView(this)
        game.load(prefs.getInt("level", 1), prefs.getInt("coins", 0))
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this).apply { fitsSystemWindows = true; addView(game) }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16, 10, 16, 10)
            setBackgroundColor(0xAA071526.toInt())
        }
        status = label("ROPE WALKER 3D  •  أمل الهاتف للموازنة", 16f)
        progressText = label("المرحلة 1  •  التقدم 0%  •  العملات 0", 13f)
        top.addView(status); top.addView(progressText)
        root.addView(top, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(8, 4, 8, 16)
        }
        controls.addView(action("قفز") { game.jump() })
        controls.addView(action("انحناء") {
            game.setCrouching(true)
            controls.removeCallbacks(standUp)
            controls.postDelayed(standUp, 1000)
        })
        controls.addView(action("معايرة") { calibrate() })
        controls.addView(action("التالي") { game.nextLevel() })
        controls.addView(action("إيقاف / متابعة") { game.togglePause() })
        controls.addView(action("إعادة") { game.restart() })
        root.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
    }

    private fun label(value: String, size: Float) = TextView(this).apply {
        text = value; textSize = size; setTextColor(0xFFFFFFFF.toInt())
        setPadding(8, 3, 8, 3); gravity = Gravity.CENTER
    }

    private fun action(title: String, run: () -> Unit) = Button(this).apply {
        text = title; textSize = 12f; setOnClickListener { run() }
    }

    private fun calibrate() {
        neutralRoll = roll
        smoothTilt = 0f
        smoothTilt = 0f
        calibrated = true
        status.text = "تمت المعايرة • حافظ على الهاتف مستقيماً"
    }

    override fun onResume() {
        super.onResume(); game.onResume()
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        sensor?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    override fun onPause() {
        prefs.edit().putInt("level", game.level()).putInt("coins", game.coins()).apply()
        sensors.unregisterListener(this); game.onPause(); super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]; val y = event.values[1]; val z = event.values[2]
        // Landscape phone roll estimate. atan2 avoids the unbounded gyro drift of simple integration.
        @Suppress("DEPRECATION")
        val side = if (windowManager.defaultDisplay.rotation == android.view.Surface.ROTATION_270) -y else y
        val measured = atan2(side, sqrt(x*x + z*z))
        roll = measured
        if (!calibrated) { neutralRoll = measured; calibrated = true }
        val corrected = measured - neutralRoll
        smoothTilt = smoothTilt * 0.82f + corrected * 0.18f
        game.setTilt((smoothTilt * 1.7f).coerceIn(-1.2f, 1.2f))

        val now = System.currentTimeMillis()
        if (now - lastUiUpdate > 120) {
            lastUiUpdate = now
            val balancePercent = ((1f - abs(game.balanceValue())).coerceIn(0f, 1f) * 100).toInt()
            status.text = when {
                game.isFallen() -> "سقطت! اضغط إعادة للمحاولة"
                game.isComplete() -> "أحسنت! أكملت المرحلة • اضغط المرحلة التالية"
                else -> "التوازن $balancePercent%  •  ${if (balancePercent < 35) "خطر!" else "حافظ على هدوئك"}"
            }
            progressText.text = "المرحلة ${game.level()}  •  التقدم ${game.progressPercent()}%  •  العملات ${game.coins()}"
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
