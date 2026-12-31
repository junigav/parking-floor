package com.parkingfloor

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class Spot(val lat: Double, val lng: Double) {
    fun distanceTo(o: Spot): Double {
        val dLat = Math.toRadians(o.lat - lat)
        val dLng = Math.toRadians(o.lng - lng)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat)) * cos(Math.toRadians(o.lat)) * sin(dLng / 2).pow(2)
        return 2 * 6_371_000.0 * asin(sqrt(a))
    }
}

object Geo {
    private const val NEAR_M = 200.0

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
        return building ?: street ?: line?.removePrefix("대한민국")?.trim()?.takeIf { it.isNotEmpty() }
    }
}
