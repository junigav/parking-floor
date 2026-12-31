package com.parkingfloor

import java.net.URLEncoder
import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class Spot(val lat: Double, val lng: Double) {
    /** 북쪽 0도, 시계 방향. */
    fun bearingTo(o: Spot): Double {
        val a = Math.toRadians(lat)
        val b = Math.toRadians(o.lat)
        val d = Math.toRadians(o.lng - lng)
        val deg = Math.toDegrees(atan2(sin(d) * cos(b), cos(a) * sin(b) - sin(a) * cos(b) * cos(d)))
        return (deg + 360) % 360
    }

    fun distanceTo(o: Spot): Double {
        val dLat = Math.toRadians(o.lat - lat)
        val dLng = Math.toRadians(o.lng - lng)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat)) * cos(Math.toRadians(o.lat)) * sin(dLng / 2).pow(2)
        return 2 * 6_371_000.0 * asin(sqrt(a))
    }
}

object Geo {
    /** 이보다 오차가 크면(주로 지하) 거리를 저장하거나 표시하지 않는다. */
    const val MAX_ERROR_M = 30f

    fun compass(bearing: Double): String =
        listOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")[((bearing + 22.5) / 45).toInt() % 8] + "쪽"

    private const val NEAR_M = 200.0

    /** 설치된 지도 앱이 이름표와 함께 표시하는 주소. */
    fun mapUri(spot: Spot, label: String): String {
        val at = String.format(Locale.US, "%.6f,%.6f", spot.lat, spot.lng)
        return "geo:$at?q=$at(${URLEncoder.encode(label, "UTF-8").replace("+", "%20")})"
    }

    /** 200m 안에서 가장 가까운 등록 장소. */
    fun nearest(here: Spot, places: List<Place>): Place? =
        places.filter { it.spot != null }
            .minByOrNull { it.spot!!.distanceTo(here) }
            ?.takeIf { it.spot!!.distanceTo(here) <= NEAR_M }

    /** 건물명 → 도로명+번호 → 전체 주소 순으로 짧은 이름을 고른다. */
    fun suggestName(feature: String?, road: String?, number: String?, line: String?): String? {
        val building = feature?.trim()?.takeIf { f ->
            f.isNotEmpty() && f != road && f != number && !f.matches(Regex("[0-9\\-]+(번지)?")) && !f.contains('+')
        }
        val street = road?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { r -> listOfNotNull(r, number?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" ") }
        return building ?: street ?: trimCountry(line)
    }

    fun trimCountry(line: String?): String? =
        line?.removePrefix("대한민국")?.trim()?.takeIf { it.isNotEmpty() }

    /** 지도 앱에서 복사한 "37.5663, 126.9779" 형식의 좌표. 그 밖의 글자는 null. */
    fun parseSpot(text: String): Spot? {
        val m = Regex("""\(?(-?\d{1,2}\.\d+)\s*[,\s]\s*(-?\d{1,3}\.\d+)\)?""").matchEntire(text.trim()) ?: return null
        val spot = Spot(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
        return spot.takeIf { it.lat in -90.0..90.0 && it.lng in -180.0..180.0 }
    }
}
