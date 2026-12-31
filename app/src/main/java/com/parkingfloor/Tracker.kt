package com.parkingfloor

import android.annotation.SuppressLint
import android.app.Activity
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build

/** 화면이 켜진 동안 위치와 폰이 향한 방향을 추적한다. */
class Tracker(private val activity: Activity, private val onChange: () -> Unit) : SensorEventListener {
    private val locations = activity.getSystemService(LocationManager::class.java)
    private val sensors = activity.getSystemService(SensorManager::class.java)
    private var last: Location? = null
    private var magnetic: Float? = null

    private val listener = LocationListener { l ->
        val old = last
        // 정확한 위치를 받은 직후의 부정확한 위치는 무시한다
        if (old == null || l.accuracy <= old.accuracy || ageMs(old) > 10_000) {
            last = l
            onChange()
        }
    }

    /** 20초 이내이고 오차가 충분히 작은 위치, 아니면 null. */
    val fix: Location?
        get() = last?.takeIf { it.hasAccuracy() && it.accuracy <= Geo.MAX_ERROR_M && ageMs(it) < 20_000 }

    /** 폰 위쪽이 향한 방위(진북 기준), 나침반이 없으면 null. */
    val heading: Float?
        get() {
            val m = magnetic ?: return null
            val l = last ?: return m
            return m + GeomagneticField(
                l.latitude.toFloat(), l.longitude.toFloat(), l.altitude.toFloat(), l.time,
            ).declination
        }

    @SuppressLint("MissingPermission") // 호출 전에 Locator.permitted 확인
    fun start() {
        stop()
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }
        providers.filter { locations.isProviderEnabled(it) }.forEach { p ->
            try {
                locations.requestLocationUpdates(p, 2000L, 0f, activity.mainExecutor, listener)
            } catch (_: SecurityException) {
                // 대략적 위치만 허용하면 GPS는 쓸 수 없다
            }
        }
        sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() {
        locations.removeUpdates(listener)
        sensors.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val matrix = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        val azimuth = Math.toDegrees(SensorManager.getOrientation(matrix, FloatArray(3))[0].toDouble())
        magnetic = azimuth.toFloat() + (activity.display?.rotation ?: 0) * 90
        onChange()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun ageMs(l: Location) =
        (android.os.SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
}
