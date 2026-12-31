package com.parkingfloor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import java.util.Locale

/** 최근 2초 기압 평균을 제공한다. 화면이 켜진 동안에만 [start]~[stop] 사이에서 동작한다. */
class Barometer(context: Context, private val onChange: () -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val samples = ArrayDeque<Pair<Long, Float>>()

    /** 표본이 충분할 때의 평균 기압, 아니면 null. */
    val hpa: Double?
        get() = if (samples.size >= 5) samples.map { it.second }.average() else null

    val statusText: String
        get() = when {
            sensor == null -> "이 기기에는 기압 센서가 없습니다"
            else -> hpa?.let { String.format(Locale.KOREA, "현재 기압 %.2f hPa", it) } ?: "기압 측정 준비 중…"
        }

    fun start() {
        samples.clear()
        onChange()
        sensor?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() = manager.unregisterListener(this)

    override fun onSensorChanged(event: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
        samples.addLast(now to event.values[0])
        while (now - samples.first().first > 2000) samples.removeFirst()
        onChange()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
