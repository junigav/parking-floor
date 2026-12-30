package com.parkingfloor

import android.app.Activity
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.TextView
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** 기준층과 주차 지점, 두 순간의 기압만 기록해 층을 계산한다. 화면이 켜진 동안에만 센서를 쓴다. */
class MainActivity : Activity(), SensorEventListener {
    private lateinit var prefs: SharedPreferences
    private lateinit var sensors: SensorManager
    private var barometer: Sensor? = null

    // 최근 2초 표본: (수신 시각, hPa)
    private val samples = ArrayDeque<Pair<Long, Float>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("parking", MODE_PRIVATE)
        sensors = getSystemService(SensorManager::class.java)
        barometer = sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)

        findViewById<View>(R.id.root).setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }

        click(R.id.markPark) { record(PARK) }
        click(R.id.markRef) { record(REF) }
        click(R.id.floorUp) { edit { putInt(ADJUST, prefs.getInt(ADJUST, 0) + 1) } }
        click(R.id.floorDown) { edit { putInt(ADJUST, prefs.getInt(ADJUST, 0) - 1) } }
        click(R.id.refUp) { edit { putInt(REF_FLOOR, (refFloor() + 1).coerceAtMost(99)) } }
        click(R.id.refDown) { edit { putInt(REF_FLOOR, (refFloor() - 1).coerceAtLeast(-10)) } }
        click(R.id.heightUp) { edit { putInt(HEIGHT_CM, (heightCm() + 10).coerceAtMost(600)) } }
        click(R.id.heightDown) { edit { putInt(HEIGHT_CM, (heightCm() - 10).coerceAtLeast(220)) } }
        click(R.id.reset) {
            edit { listOf(PARK, REF).forEach { remove(it); remove(it + AT) }; remove(ADJUST) }
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        samples.clear()
        updateLive()
        barometer?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    override fun onPause() {
        sensors.unregisterListener(this)
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
        samples.addLast(now to event.values[0])
        while (now - samples.first().first > 2000) samples.removeFirst()
        updateLive()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun updateLive() {
        val ready = samples.size >= MIN_SAMPLES
        findViewById<Button>(R.id.markPark).isEnabled = ready
        findViewById<Button>(R.id.markRef).isEnabled = ready
        text(R.id.live, when {
            barometer == null -> "이 기기에는 기압 센서가 없습니다"
            !ready -> "기압 측정 준비 중…"
            else -> String.format(Locale.KOREA, "현재 기압 %.2f hPa", average())
        })
    }

    private fun average() = samples.map { it.second }.average()

    private fun record(key: String) = edit {
        putFloat(key, average().toFloat())
        putLong(key + AT, System.currentTimeMillis())
        remove(ADJUST)
    }

    private fun render() {
        text(R.id.refFloor, FloorCalculator.label(refFloor()))
        text(R.id.height, String.format(Locale.KOREA, "%.1f m", heightCm() / 100.0))

        val hasPark = prefs.contains(PARK)
        val hasRef = prefs.contains(REF)
        val done = hasPark && hasRef
        findViewById<View>(R.id.floorUp).isEnabled = done
        findViewById<View>(R.id.floorDown).isEnabled = done
        if (!done) {
            text(R.id.floor, getString(R.string.floor_unknown))
            text(R.id.status, when {
                hasPark -> "${time(PARK)} 주차 기록됨. 층을 아는 곳에서 기준층 버튼을 누르세요."
                hasRef -> "${time(REF)} 기준층 기록됨. 주차 후 주차 버튼을 누르세요."
                else -> "아직 기록이 없습니다."
            })
            return
        }

        val r = FloorCalculator.carFloor(
            prefs.getFloat(REF, 0f).toDouble(), prefs.getFloat(PARK, 0f).toDouble(),
            refFloor(), heightCm() / 100.0,
        )
        val adjust = prefs.getInt(ADJUST, 0)
        val gapMin = abs(prefs.getLong(PARK + AT, 0) - prefs.getLong(REF + AT, 0)) / 60_000
        text(R.id.floor, FloorCalculator.label(r.floorIndex + adjust))
        text(R.id.status, buildString {
            append("${time(PARK)} 주차 · 기준층과 높이차 ")
            append(String.format(Locale.KOREA, "%+.1f m", r.heightDiffM))
            if (adjust != 0) append("\n직접 수정한 층입니다.")
            else {
                if (r.ambiguous) append("\n층 경계에 가까운 값입니다. 층을 확인해 주세요.")
                if (gapMin > 30) append("\n측정 간격이 ${gapMin}분이라 날씨 변화로 오차가 생길 수 있습니다.")
            }
        })
    }

    private fun refFloor() = prefs.getInt(REF_FLOOR, 0)
    private fun heightCm() = prefs.getInt(HEIGHT_CM, 330)
    private fun time(key: String) =
        DateFormat.format("M/d HH:mm", Date(prefs.getLong(key + AT, 0))).toString()

    private fun edit(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        render()
    }

    private fun click(id: Int, action: () -> Unit) =
        findViewById<Button>(id).setOnClickListener { action() }

    private fun text(id: Int, value: String) {
        findViewById<TextView>(id).text = value
    }

    private companion object {
        const val PARK = "park"
        const val REF = "ref"
        const val AT = "_at"
        const val ADJUST = "adjust"
        const val REF_FLOOR = "ref_floor"
        const val HEIGHT_CM = "height_cm"
        const val MIN_SAMPLES = 5
    }
}
