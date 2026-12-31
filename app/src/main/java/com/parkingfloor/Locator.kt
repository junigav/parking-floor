package com.parkingfloor

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.IOException
import java.util.Locale
import kotlin.concurrent.thread

/** 주소 검색 결과. */
data class Found(val name: String, val address: String, val spot: Spot)

/** 현재 위치를 한 번 구하고 주소 이름으로 바꾼다. 모든 콜백은 메인 스레드에서 한 번만 불린다. */
class Locator(private val activity: Activity) {
    private val manager = activity.getSystemService(LocationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var cancel: CancellationSignal? = null

    val permitted: Boolean
        get() = fine || activity.checkSelfPermission(ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED

    private val fine: Boolean
        get() = activity.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED

    /** 최대 15초 측정하고, 실패하면 10분 이내의 최근 위치를 쓴다. */
    @SuppressLint("MissingPermission") // permitted에서 확인
    fun locate(onResult: (Spot?) -> Unit) {
        stop()
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            if (fine) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { manager.isProviderEnabled(it) }
        if (!permitted || providers.isEmpty()) return onResult(null)

        val signal = CancellationSignal()
        cancel = signal
        var pending = providers.size
        fun finish(location: Location?) {
            if (cancel !== signal) return // 이미 끝났거나 중단됨
            stop()
            val best = location ?: providers.mapNotNull { manager.getLastKnownLocation(it) }
                .filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < RECENT_NS }
                .maxByOrNull { it.elapsedRealtimeNanos }
            onResult(best?.let { Spot(it.latitude, it.longitude) })
        }
        providers.forEach { p ->
            manager.getCurrentLocation(p, signal, activity.mainExecutor) { location ->
                pending--
                if (location != null || pending == 0) finish(location)
            }
        }
        main.postDelayed({ finish(null) }, signal, TIMEOUT_MS)
    }

    fun stop() {
        val signal = cancel ?: return
        cancel = null
        main.removeCallbacksAndMessages(signal)
        signal.cancel()
    }

    /** 좌표를 폰의 주소 변환 서비스로 보내 이름을 받는다. 인터넷이 없으면 null. */
    fun nameOf(spot: Spot, onResult: (String?) -> Unit) = geocode(
        { g, l -> g.getFromLocation(spot.lat, spot.lng, 1, l) },
        { g -> @Suppress("DEPRECATION") g.getFromLocation(spot.lat, spot.lng, 1) },
    ) { list -> onResult(list?.firstOrNull()?.let(::shortName)) }

    /** 입력한 주소나 건물명을 폰의 주소 변환 서비스로 보내 찾는다. 연결 실패는 null, 결과 없음은 빈 목록. */
    fun search(query: String, onResult: (List<Found>?) -> Unit) = geocode(
        { g, l -> g.getFromLocationName(query, MAX_FOUND, l) },
        { g -> @Suppress("DEPRECATION") g.getFromLocationName(query, MAX_FOUND) },
    ) { list ->
        onResult(list?.filter { it.hasLatitude() && it.hasLongitude() }?.map {
            val name = shortName(it) ?: query
            Found(name, Geo.trimCountry(it.getAddressLine(0)) ?: name, Spot(it.latitude, it.longitude))
        }?.distinctBy { it.address })
    }

    private fun shortName(a: Address) =
        Geo.suggestName(a.featureName, a.thoroughfare, a.subThoroughfare, a.getAddressLine(0))

    private fun geocode(
        async: (Geocoder, Geocoder.GeocodeListener) -> Unit,
        blocking: (Geocoder) -> List<Address>?,
        onResult: (List<Address>?) -> Unit,
    ) {
        if (!Geocoder.isPresent()) return onResult(null)
        var done = false
        fun finish(list: List<Address>?) = main.post {
            if (done) return@post
            done = true
            onResult(list)
        }
        main.postDelayed({ finish(null) }, 10_000)
        val geocoder = Geocoder(activity, Locale.KOREA)
        if (Build.VERSION.SDK_INT >= 33) {
            async(geocoder, object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<Address>) { finish(addresses) }
                override fun onError(errorMessage: String?) { finish(null) }
            })
        } else thread {
            finish(try { blocking(geocoder).orEmpty() } catch (_: IOException) { null })
        }
    }

    private companion object {
        const val MAX_FOUND = 5
        const val TIMEOUT_MS = 15_000L
        const val RECENT_NS = 10 * 60 * 1_000_000_000L
    }
}
