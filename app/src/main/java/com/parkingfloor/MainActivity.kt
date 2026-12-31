package com.parkingfloor

import android.app.AlertDialog
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.text.format.DateFormat
import android.view.View
import android.widget.ImageView
import java.io.IOException
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

/** 주차 지점과 기준층의 기압으로 차의 층을 구하고, 지금 위치에서 차까지를 안내한다. */
class MainActivity : BaseActivity() {
    private lateinit var store: Store
    private lateinit var barometer: Barometer
    private lateinit var tracker: Tracker

    /** 이 시각까지 정확한 위치를 받으면 주차 지점으로 저장한다. */
    private var waitSpotUntil = 0L
    private var shownPhoto = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show(R.layout.activity_main)
        store = Store(this)
        barometer = Barometer(this, ::updateLive)
        tracker = Tracker(this, ::updateDistance)

        click(R.id.place) { choosePlace() }
        click(R.id.managePlace) { startActivity(Intent(this, PlaceActivity::class.java)) }
        click(R.id.markPark) { confirmClear("이전 주차 기록을 지우고 여기로 바꿀까요?", ::markPark) }
        click(R.id.markRef) { reading()?.let { store.markRef(it); render(); showResult() } }
        click(R.id.floorUp) { store.adjust += 1; render() }
        click(R.id.floorDown) { store.adjust -= 1; render() }
        click(R.id.saveFloor) { saveFloor() }
        click(R.id.refUp) { moveRef(1) }
        click(R.id.refDown) { moveRef(-1) }
        click(R.id.editMemo) {
            ask("기둥 번호나 메모", store.memo, "예: B2 C-14") { store.memo = it; render() }
        }
        click(R.id.openMap) { openMap() }
        click(R.id.takePhoto) { takePhoto() }
        click(R.id.photo) { showPhoto() }
        // 앱별 밝기 설정은 Android 12부터 가능. 그 아래는 폰 설정을 따른다
        if (Build.VERSION.SDK_INT >= 31) click(R.id.nightMode) {
            val next = when (store.nightMode) {
                UiModeManager.MODE_NIGHT_AUTO -> UiModeManager.MODE_NIGHT_YES
                UiModeManager.MODE_NIGHT_YES -> UiModeManager.MODE_NIGHT_NO
                else -> UiModeManager.MODE_NIGHT_AUTO
            }
            store.nightMode = next
            getSystemService(UiModeManager::class.java).setApplicationNightMode(next)
            render()
        } else visible(R.id.nightMode, false)
        click(R.id.reset) {
            confirmClear("주차 기록과 메모, 사진을 지울까요?") {
                store.clearParking()
                Photo.file(this).delete()
                render()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        findNearby()
    }

    override fun onStop() {
        locator.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        render()
        barometer.start()
        if (locator.permitted) tracker.start()
    }

    override fun onPause() {
        barometer.stop()
        tracker.stop()
        super.onPause()
    }

    private fun reading() =
        barometer.hpa?.let { Reading(it, System.currentTimeMillis(), store.current().refFloor) }

    /** 지울 주차 기록이 있을 때만 확인한다. */
    private fun confirmClear(message: String, action: () -> Unit) {
        if (store.park == null) return action()
        AlertDialog.Builder(this).setMessage(message)
            .setPositiveButton("확인") { _, _ -> action() }
            .setNegativeButton("취소", null).show()
    }

    private fun markPark() {
        store.markPark(reading() ?: return)
        Photo.file(this).delete()
        waitSpotUntil = SystemClock.elapsedRealtime() + 20_000
        render()
        showResult()
        if (!locator.permitted && !store.askedLocation) {
            store.askedLocation = true
            askLocation { granted ->
                if (granted) {
                    waitSpotUntil = SystemClock.elapsedRealtime() + 20_000
                    tracker.start()
                }
            }
        }
    }

    /** 결과인 층 숫자가 보이도록 맨 위로 올린다. */
    private fun showResult() = view(R.id.root).let { it.post { it.scrollTo(0, 0) } }

    private fun updateLive() {
        val ready = barometer.hpa != null
        view(R.id.markPark).isEnabled = ready
        view(R.id.markRef).isEnabled = ready
        text(R.id.live, barometer.statusText)
        updateRelative()
    }

    /** 지금 있는 층과 차의 층 차이. 최근 30분 안의 기준층 측정이 있어야 한다. */
    private fun updateRelative() {
        val park = store.park ?: return
        val parkRef = store.parkRef ?: return
        val place = store.current()
        val ref = store.freshRef()
        val hpa = barometer.hpa
        text(R.id.relFloor, when {
            ref == null -> "아래에서 지금 있는 층을 맞추고 기준층을 누르면 층 차이가 나옵니다."
            hpa == null -> "측정 중…"
            else -> FloorCalculator.relative(
                FloorCalculator.floorAt(parkRef, park.hpa, place).floorIndex + store.adjust,
                FloorCalculator.heightAt(parkRef, park.hpa, place),
                FloorCalculator.floorAt(ref, hpa, place).floorIndex,
                FloorCalculator.heightAt(ref, hpa, place),
            )
        })
    }

    /** 야외처럼 위치 오차가 작을 때만 직선거리와 방향을 보인다. */
    private fun updateDistance() {
        val fix = tracker.fix
        val here = fix?.let { Spot(it.latitude, it.longitude) }
        if (here != null && store.park != null && store.carSpot == null &&
            SystemClock.elapsedRealtime() < waitSpotUntil
        ) {
            store.carSpot = here
            renderMap()
        }

        val car = store.carSpot
        val arrow = view(R.id.arrow)
        view(R.id.distanceRow).visibility = if (car == null) View.GONE else View.VISIBLE
        if (car == null) return
        if (here == null) {
            arrow.visibility = View.GONE
            text(R.id.distance, "위치 오차가 커서 거리를 표시하지 않습니다.")
            return
        }
        val meters = here.distanceTo(car)
        val error = fix.accuracy.roundToInt()
        if (meters <= fix.accuracy) {
            arrow.visibility = View.GONE
            text(R.id.distance, "주차 지점 근처입니다 (오차 약 ${error}m)")
            return
        }
        val bearing = here.bearingTo(car)
        val heading = tracker.heading
        arrow.visibility = if (heading == null) View.GONE else View.VISIBLE
        if (heading != null) {
            val angle = bearing.toFloat() - heading
            if (abs(angle - arrow.rotation) > 2) arrow.rotation = angle
        }
        text(R.id.distance, "${Geo.compass(bearing)}으로 직선거리 약 ${meters.roundToInt()}m (오차 약 ${error}m)")
    }

    /** 차 좌표가 있으면 차, 없으면(주로 지하) 등록한 장소의 위치와 이름표. */
    private fun mapTarget(): Pair<Spot, String>? {
        val place = store.current()
        store.carSpot?.let { return it to "내 차" }
        return place.spot?.let { it to place.name }
    }

    private fun renderMap() {
        visible(R.id.openMap, mapTarget() != null)
        text(R.id.openMap, if (store.carSpot != null) "차 위치를 지도에서 보기" else "이 장소를 지도에서 보기")
    }

    private fun openMap() {
        val (spot, label) = mapTarget() ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Geo.mapUri(spot, label))))
        } catch (_: ActivityNotFoundException) {
            toast("지도 앱을 찾지 못했습니다.")
        }
    }

    private fun choosePlace() {
        val places = store.places()
        val names = places.map { it.name } + listOf("＋ 현재 위치로 새 장소", "＋ 주소로 찾아 새 장소", "＋ 직접 입력해 새 장소")
        AlertDialog.Builder(this).setTitle("장소 선택")
            .setItems(names.toTypedArray()) { _, i ->
                when (i) {
                    in places.indices -> switchTo(places[i])
                    places.size -> suggestPlace("새 장소", "") { name, spot -> store.add(name, spot); placeChanged() }
                    places.size + 1 -> searchPlace("새 장소") { name, spot -> store.add(name, spot); placeChanged() }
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
        store.moveRefFloor(
            (store.current().refFloor + delta).coerceIn(FloorCalculator.MIN_FLOOR, FloorCalculator.MAX_FLOOR))
        render()
    }

    /** 직접 고친 층을 이번 측정 높이로 장소에 저장한다. */
    private fun saveFloor() {
        val ref = store.parkRef ?: return
        val park = store.park ?: return
        if (abs(ref.at - park.at) > FloorCalculator.MAX_GAP_MS) {
            toast("두 측정 간격이 30분을 넘어 보정에 쓸 수 없습니다.")
            return
        }
        val place = store.current()
        val floor = FloorCalculator.floorAt(ref, park.hpa, place).floorIndex + store.adjust
        val saved = place.calibrate(floor, FloorCalculator.heightAt(ref, park.hpa, place))
        if (saved == null) {
            toast("다른 층의 높이와 맞지 않아 저장하지 않았습니다. 층과 기준층을 확인해 주세요.")
            return
        }
        store.update(saved)
        store.adjust = 0
        toast("${place.name} ${FloorCalculator.label(floor)} 보정값을 저장했습니다.")
        render()
    }

    private fun takePhoto() {
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, Photo.captureUri)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri("", Photo.captureUri)
        try {
            startActivityForResult(intent, REQ_PHOTO)
        } catch (_: ActivityNotFoundException) {
            toast("카메라 앱을 찾지 못했습니다.")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO) return
        val temp = Photo.temp(this)
        if (resultCode == RESULT_OK && temp.length() > 0) temp.renameTo(Photo.file(this)) else temp.delete()
        render()
    }

    /** 사진은 크기가 커서 백그라운드에서 읽고 화면에만 메인 스레드에서 넣는다. */
    private fun loadPhoto(into: ImageView, maxPx: Int) {
        val file = Photo.file(this)
        thread {
            val image = try {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { d, info, _ ->
                    d.setTargetSampleSize((maxOf(info.size.width, info.size.height) / maxPx).coerceAtLeast(1))
                }
            } catch (_: IOException) {
                null
            }
            runOnUiThread { into.setImageDrawable(image) }
        }
    }

    private fun showPhoto() {
        val image = ImageView(this).apply { adjustViewBounds = true }
        loadPhoto(image, 2000)
        AlertDialog.Builder(this).setView(image).setPositiveButton("닫기", null).show()
    }

    /** 사진이 바뀌었을 때만 다시 읽는다. */
    private fun renderPhoto() {
        val version = Photo.file(this).lastModified() // 파일이 없으면 0
        visible(R.id.photo, version != 0L)
        if (version == shownPhoto) return
        shownPhoto = version
        val view = findViewById<ImageView>(R.id.photo)
        if (version == 0L) view.setImageDrawable(null) else loadPhoto(view, 1000)
    }

    private fun visible(id: Int, on: Boolean) { view(id).visibility = if (on) View.VISIBLE else View.GONE }

    private fun render() {
        val place = store.current()
        val refLabel = FloorCalculator.label(place.refFloor)
        text(R.id.place, if (store.users().size > 1) "${place.name} · ${place.user} ▾" else "${place.name} ▾")
        text(R.id.refFloor, refLabel)
        text(R.id.markRef, "지금 ${refLabel}에 있어요")

        text(R.id.nightMode, when (store.nightMode) {
            UiModeManager.MODE_NIGHT_YES -> "화면: 어둡게"
            UiModeManager.MODE_NIGHT_NO -> "화면: 밝게"
            else -> "화면: 폰 설정 따름"
        })

        val park = store.park
        val ref = store.parkRef
        val done = park != null && ref != null
        visible(R.id.toCar, done)
        visible(R.id.fix, done)
        visible(R.id.notes, park != null)
        visible(R.id.memo, store.memo.isNotEmpty())
        text(R.id.memo, store.memo)
        renderPhoto()
        renderMap()

        if (park == null || ref == null) {
            visible(R.id.chip, false)
            text(R.id.floor, getString(R.string.floor_unknown))
            val fresh = store.freshRef()
            text(R.id.status, when {
                park != null -> "${time(park)} 주차 기록됨. 층을 아는 곳에서 기준층을 누르세요."
                fresh != null -> "${time(fresh)} ${FloorCalculator.label(fresh.floor)} 측정됨. 주차 후 주차 버튼을 누르세요."
                else -> "아직 주차 기록이 없습니다."
            })
            return
        }

        val r = FloorCalculator.floorAt(ref, park.hpa, place)
        val floor = r.floorIndex + store.adjust
        text(R.id.floor, FloorCalculator.label(floor))
        // 1층은 높이의 원점이라 저장할 것이 없다
        visible(R.id.saveFloor, store.adjust != 0 && floor != 0)
        text(R.id.saveFloor, "${FloorCalculator.labelTo(floor)} 보정 저장")
        val meters = String.format(Locale.KOREA, "%.1fm", abs(r.heightDiffM))
        text(R.id.status, "${time(park)} 주차, ${FloorCalculator.label(ref.floor)}보다 $meters " +
            if (r.heightDiffM < 0) "아래" else "위")

        val gap = abs(park.at - ref.at)
        val chip = when {
            store.adjust != 0 -> "직접 고친 층. 저장하면 다음부터 반영됩니다"
            gap > FloorCalculator.MAX_GAP_MS -> "측정 간격 ${gap / 60_000}분: 날씨로 오차가 있을 수 있음"
            r.ambiguous -> "층 경계에 가까움: 층을 확인하세요"
            floor in place.measured -> "보정값으로 확인한 층"
            else -> null
        }
        visible(R.id.chip, chip != null)
        text(R.id.chip, chip.orEmpty())
        updateRelative()
        updateDistance()
    }

    private fun time(r: Reading) = DateFormat.format("M/d HH:mm", Date(r.at)).toString()

    private companion object {
        const val REQ_PHOTO = 2
    }
}
