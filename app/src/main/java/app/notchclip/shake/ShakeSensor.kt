package app.notchclip.shake

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread

/**
 * Feeds the accelerometer into [ShakeDetector] on a background thread.
 * 50 Hz sampling with a 100 ms batching latency lets the sensor hub buffer samples
 * so the main CPU can sleep between batches. No microphone is involved.
 */
class ShakeSensor(context: Context, private val onShake: () -> Unit) : SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val accel: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var thread: HandlerThread? = null
    val detector = ShakeDetector()
    @Volatile var onLevel: ((Float) -> Unit)? = null

    val isAvailable: Boolean get() = accel != null

    fun setSensitivity(value: Float) = detector.setSensitivity(value)

    fun start() {
        if (thread != null || accel == null) return
        val t = HandlerThread("NotchClipShake").also { it.start() }
        thread = t
        detector.reset()
        sensorManager.registerListener(this, accel, 20_000, 100_000, Handler(t.looper))
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        thread?.quitSafely()
        thread = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        val fired = detector.onSample(v[0], v[1], v[2], event.timestamp)
        onLevel?.invoke(detector.lastMagnitude)
        if (fired) onShake()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
