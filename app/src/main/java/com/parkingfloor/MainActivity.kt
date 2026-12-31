package com.parkingfloor

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** 기준층과 주차 지점, 두 순간의 기압만 기록해 층을 계산한다. */
class MainActivity : BaseActivity() {
    private lateinit var store: Store
    private lateinit var barometer: Barometer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show(R.layout.activity_main)
        store = Store(this)
        barometer = Barometer(this, ::updateLive)

        click(R.id.place) { choosePlace() }
        click(R.id.managePlace) { startActivity(Intent(this, PlaceActivity::class.java)) }
        click(R.id.markPark) { reading()?.let { store.park = it; store.adjust = 0; render() } }
        click(R.id.markRef) { reading()?.let { store.ref = it; store.adjust = 0; render() } }
        click(R.id.floorUp) { store.adjust += 1; render() }
        click(R.id.floorDown) { store.adjust -= 1; render() }
        click(R.id.saveFloor) { saveFloor() }
        click(R.id.refUp) { moveRef(1) }
        click(R.id.refDown) { moveRef(-1) }
        click(R.id.reset) { store.park = null; store.ref = null; store.adjust = 0; render() }
    }

    override fun onResume() {
        super.onResume()
        render()
        barometer.start()
    }

    override fun onStart() {
        super.onStart()
        findNearby()
    }

    override fun onStop() {
        locator.stop()
        super.onStop()
    }

    override fun onPause() {
        barometer.stop()
        super.onPause()
    }

    private fun reading() = barometer.hpa?.let { Store.Reading(it, System.currentTimeMillis()) }

    private fun updateLive() {
        val ready = barometer.hpa != null
        view(R.id.markPark).isEnabled = ready
        view(R.id.markRef).isEnabled = ready
        text(R.id.live, barometer.statusText)
    }

    private fun choosePlace() {
        val places = store.places()
        val names = places.map { it.name } + listOf("＋ 현재 위치로 새 장소", "＋ 직접 입력해 새 장소")
        AlertDialog.Builder(this).setTitle("장소 선택")
            .setItems(names.toTypedArray()) { _, i ->
                when (i) {
                    in places.indices -> switchTo(places[i])
                    places.size -> suggestPlace("새 장소", "") { name, spot -> store.add(name, spot); placeChanged() }
                    else -> askName("새 장소", "") { store.add(it); placeChanged() }
                }
            }.show()
    }

    private fun switchTo(place: Place) {
        store.select(place.id)
        placeChanged()
    }

    private fun placeChanged() {
        store.adjust = 0
        view(R.id.nearby).visibility = View.GONE
        render()
    }

    /** 권한이 이미 있고 좌표가 저장된 장소가 있을 때만 위치를 확인해 전환을 제안한다. */
    private fun findNearby() {
        view(R.id.nearby).visibility = View.GONE
        if (!locator.permitted || store.places().none { it.spot != null }) return
        locator.locate { here ->
            val near = here?.let { Geo.nearest(it, store.places()) } ?: return@locate
            if (near.id == store.current().id) return@locate
            text(R.id.nearby, "근처 장소: ${near.name} – 눌러서 전환")
            view(R.id.nearby).visibility = View.VISIBLE
            click(R.id.nearby) { switchTo(near) }
        }
    }

    private fun moveRef(delta: Int) {
        val p = store.current()
        val floor = (p.refFloor + delta).coerceIn(FloorCalculator.MIN_FLOOR, FloorCalculator.MAX_FLOOR)
        store.update(p.copy(refFloor = floor))
        store.adjust = 0
        render()
    }

    /** 화면에 표시된(직접 고친) 층을 이번 측정 높이로 장소에 저장한다. */
    private fun saveFloor() {
        val ref = store.ref ?: return
        val park = store.park ?: return
        if (abs(ref.at - park.at) > FloorCalculator.MAX_GAP_MS) {
            toast("두 측정 간격이 30분을 넘어 보정에 쓸 수 없습니다.")
            return
        }
        val place = store.current()
        val result = FloorCalculator.carFloor(ref.hpa, park.hpa, place)
        val floor = result.floorIndex + store.adjust
        val saved = place.calibrate(floor, place.heightOf(place.refFloor) + result.heightDiffM)
        if (saved == null) {
            toast("다른 층의 높이와 맞지 않아 저장하지 않았습니다. 층과 기준층을 확인해 주세요.")
            return
        }
        store.update(saved)
        store.adjust = 0
        toast("${place.name} ${FloorCalculator.label(floor)} 보정값을 저장했습니다.")
        render()
    }

    private fun render() {
        val place = store.current()
        text(R.id.place, "${place.name} ▾")
        text(R.id.refFloor, FloorCalculator.label(place.refFloor))

        val ref = store.ref
        val park = store.park
        val done = ref != null && park != null
        listOf(R.id.floorUp, R.id.floorDown, R.id.saveFloor).forEach { view(it).isEnabled = done }
        text(R.id.saveFloor, getString(R.string.save_floor))
        if (ref == null || park == null) {
            text(R.id.floor, getString(R.string.floor_unknown))
            text(R.id.status, when {
                park != null -> "${time(park)} 주차 기록됨. 층을 아는 곳에서 기준층 버튼을 누르세요."
                ref != null -> "${time(ref)} 기준층 기록됨. 주차 후 주차 버튼을 누르세요."
                else -> "아직 기록이 없습니다."
            })
            return
        }

        val r = FloorCalculator.carFloor(ref.hpa, park.hpa, place)
        val floor = r.floorIndex + store.adjust
        val label = FloorCalculator.label(floor)
        // 1층은 높이의 원점이라 저장할 것이 없다
        view(R.id.saveFloor).isEnabled = floor != 0
        text(R.id.saveFloor, "${FloorCalculator.labelTo(floor)} 보정 저장")
        text(R.id.floor, label)
        text(R.id.status, buildString {
            append("${time(park)} 주차 · 기준층과 높이차 ")
            append(String.format(Locale.KOREA, "%+.1f m", r.heightDiffM))
            when {
                store.adjust != 0 -> append("\n직접 수정한 층입니다. 저장하면 다음부터 반영됩니다.")
                floor in place.measured -> append("\n이 장소의 보정값으로 확인한 층입니다.")
            }
            if (store.adjust == 0 && r.ambiguous) append("\n층 경계에 가까운 값입니다. 층을 확인해 주세요.")
            val gap = abs(park.at - ref.at)
            if (gap > FloorCalculator.MAX_GAP_MS)
                append("\n측정 간격이 ${gap / 60_000}분이라 날씨 변화로 오차가 생길 수 있습니다.")
        })
    }

    private fun time(r: Store.Reading) = DateFormat.format("M/d HH:mm", Date(r.at)).toString()
}
