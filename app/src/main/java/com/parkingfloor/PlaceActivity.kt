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

        click(R.id.user) { chooseUser() }
        click(R.id.rename) {
            askName("장소 이름", store.current().name) { n -> change { it.copy(name = n) } }
        }
        click(R.id.suggest) {
            suggestPlace("장소 이름", store.current().name) { n, s -> change { it.copy(name = n, spot = s) } }
        }
        click(R.id.search) {
            searchPlace("장소 이름") { n, s -> change { it.copy(name = n, spot = s) } }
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
                store.markRef(Reading(it, System.currentTimeMillis(), store.current().refFloor))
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

    /** 최근 기준층 기압 대비 현재 위치의 높이(1층 바닥 기준). */
    private fun currentHeight(): Double? {
        val ref = store.freshRef() ?: return null
        val hpa = barometer.hpa ?: return null
        return FloorCalculator.heightAt(ref, hpa, store.current())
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
        text(R.id.user, "사용자: ${p.user} ▾")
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
            list.addView(Button(this, null, 0, R.style.Btn).apply {
                text = "${FloorCalculator.label(f)}   ${meters(h)}"
                textSize = 17f
                setOnClickListener { confirmRemove(f) }
            })
        }
        updateLive()
    }

    private fun chooseUser() {
        val users = store.users()
        val actions = listOf("＋ 새 사용자", "'${store.user}' 이름 변경") +
            if (users.size > 1) listOf("'${store.user}' 삭제") else emptyList()
        AlertDialog.Builder(this).setTitle("장소를 설정하는 사용자")
            .setItems((users + actions).toTypedArray()) { _, i ->
                when (i - users.size) {
                    0 -> askUser("새 사용자", "") { n -> confirmSwitch { store.addUser(n) } }
                    1 -> askUser("사용자 이름", store.user) { store.renameUser(it); render() }
                    2 -> confirmDeleteUser()
                    else -> if (users[i] != store.user) confirmSwitch { store.selectUser(users[i]) }
                }
            }.show()
    }

    private fun askUser(title: String, initial: String, onOk: (String) -> Unit) =
        askName(title, initial, "예: 아빠, 엄마") { n ->
            if (n != initial && n in store.users()) toast("이미 있는 사용자입니다.") else onOk(n)
        }

    /** 차의 층은 현재 장소의 층고로 계산하므로, 주차 중이면 바뀔 수 있음을 먼저 알린다. */
    private fun confirmSwitch(action: () -> Unit) {
        val run = { action(); render() }
        if (store.park == null) return run()
        AlertDialog.Builder(this)
            .setMessage("주차 기록은 그대로 두고, 차의 층을 바꾼 사용자의 장소 기준으로 다시 계산합니다. 바꿀까요?")
            .setPositiveButton("바꾸기") { _, _ -> run() }
            .setNegativeButton("취소", null).show()
    }

    private fun confirmDeleteUser() {
        AlertDialog.Builder(this)
            .setMessage("'${store.user}' 사용자와 등록한 장소 ${store.places().size}곳, 층 보정값을 모두 삭제할까요?")
            .setPositiveButton("삭제") { _, _ -> store.deleteUser(); render() }
            .setNegativeButton("취소", null).show()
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
