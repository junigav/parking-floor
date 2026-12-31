package com.parkingfloor

import android.app.AlertDialog
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import java.util.Locale

/** 현재 장소의 이름, 지하·지상 층고, 층별 실측 높이를 관리한다. */
class PlaceActivity : BaseActivity() {
    private lateinit var store: Store
    private lateinit var barometer: Barometer
    private var floor = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show(R.layout.activity_place)
        store = Store(this)
        barometer = Barometer(this, ::updateLive)
        floor = savedInstanceState?.getInt("floor") ?: -1

        click(R.id.rename) {
            askName("장소 이름", store.current().name) { n -> change { it.copy(name = n) } }
        }
        click(R.id.suggest) {
            suggestPlace("장소 이름", store.current().name) { n, s -> change { it.copy(name = n, spot = s) } }
        }
        click(R.id.delete) { confirmDelete() }
        click(R.id.basementUp) { change { it.copy(basementCm = (it.basementCm + 10).coerceAtMost(600)) } }
        click(R.id.basementDown) { change { it.copy(basementCm = (it.basementCm - 10).coerceAtLeast(220)) } }
        click(R.id.groundUp) { change { it.copy(groundCm = (it.groundCm + 10).coerceAtMost(600)) } }
        click(R.id.groundDown) { change { it.copy(groundCm = (it.groundCm - 10).coerceAtLeast(220)) } }
        click(R.id.calUp) { moveFloor(1) }
        click(R.id.calDown) { moveFloor(-1) }
        click(R.id.markRef) {
            barometer.hpa?.let {
                store.ref = Store.Reading(it, System.currentTimeMillis())
                store.park = null // 이전 주차 기록은 새 기준과 비교할 수 없다
                store.adjust = 0
                render()
            }
        }
        click(R.id.saveFloor) { save() }
        click(R.id.back) { finish() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("floor", floor)
    }

    override fun onResume() {
        super.onResume()
        render()
        barometer.start()
    }

    override fun onPause() {
        barometer.stop()
        super.onPause()
    }

    private fun change(block: (Place) -> Place) {
        store.update(block(store.current()))
        render()
    }

    /** 1층은 높이의 원점이므로 건너뛴다. */
    private fun moveFloor(delta: Int) {
        val next = if (floor + delta == 0) delta else floor + delta
        floor = next.coerceIn(FloorCalculator.MIN_FLOOR, FloorCalculator.MAX_FLOOR)
        render()
    }

    private fun freshRef() =
        store.ref?.takeIf { System.currentTimeMillis() - it.at in 0..FloorCalculator.MAX_GAP_MS }

    /** 최근 기준층 기압 대비 현재 위치의 높이(1층 바닥 기준). */
    private fun currentHeight(): Double? {
        val ref = freshRef() ?: return null
        val hpa = barometer.hpa ?: return null
        val p = store.current()
        return p.heightOf(p.refFloor) + FloorCalculator.heightDiff(ref.hpa, hpa)
    }

    private fun save() {
        val height = currentHeight() ?: return
        val saved = store.current().calibrate(floor, height)
        if (saved == null) toast("다른 층의 높이와 맞지 않아 저장하지 않았습니다. 층을 확인해 주세요.")
        else {
            store.update(saved)
            toast("${FloorCalculator.label(floor)} 높이를 저장했습니다.")
            render()
        }
    }

    private fun updateLive() {
        val height = currentHeight()
        view(R.id.markRef).isEnabled = barometer.hpa != null
        view(R.id.saveFloor).isEnabled = height != null
        text(R.id.live, when {
            barometer.hpa == null -> barometer.statusText
            height == null -> "먼저 ${FloorCalculator.label(store.current().refFloor)}에서 기준층을 측정하세요. 30분 동안 유효합니다."
            else -> "현재 높이 ${meters(height)} (1층 기준)"
        })
    }

    private fun render() {
        val p = store.current()
        text(R.id.title, p.name)
        text(R.id.spot, getString(if (p.spot == null) R.string.spot_none else R.string.spot_saved))
        text(R.id.basement, String.format(Locale.KOREA, "%.1f m", p.basementCm / 100.0))
        text(R.id.ground, String.format(Locale.KOREA, "%.1f m", p.groundCm / 100.0))
        text(R.id.calFloor, FloorCalculator.label(floor))
        text(R.id.markRef, "${FloorCalculator.label(p.refFloor)}에서 기준층 측정")
        text(R.id.saveFloor, "지금 위치를 ${FloorCalculator.labelTo(floor)} 저장")
        view(R.id.delete).isEnabled = store.places().size > 1

        val list = findViewById<LinearLayout>(R.id.saved)
        list.removeAllViews()
        text(R.id.savedTitle, if (p.measured.isEmpty()) "저장된 층이 없습니다. 지금은 층고로 추정합니다."
            else "저장된 층 (누르면 삭제)")
        p.measured.toSortedMap(reverseOrder()).forEach { (f, h) ->
            list.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = "${FloorCalculator.label(f)}   ${meters(h)}"
                textSize = 17f
                setOnClickListener { confirmRemove(f) }
            })
        }
        updateLive()
    }

    private fun confirmRemove(f: Int) {
        AlertDialog.Builder(this).setMessage("${FloorCalculator.label(f)} 보정값을 삭제할까요?")
            .setPositiveButton("삭제") { _, _ -> change { it.copy(measured = it.measured - f) } }
            .setNegativeButton("취소", null).show()
    }

    private fun confirmDelete() {
        val p = store.current()
        AlertDialog.Builder(this).setMessage("'${p.name}' 장소와 저장된 층 보정값을 삭제할까요?")
            .setPositiveButton("삭제") { _, _ -> store.delete(p.id); store.adjust = 0; finish() }
            .setNegativeButton("취소", null).show()
    }

    private fun meters(h: Double) = String.format(Locale.KOREA, "%+.1f m", h)
}
