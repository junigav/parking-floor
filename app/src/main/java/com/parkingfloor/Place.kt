package com.parkingfloor

import org.json.JSONObject

/**
 * 자주 가는 장소. [measured]는 실측한 층의 높이(1층 바닥 기준, m)이며
 * 실측하지 않은 층은 [heightOf]가 추정한다.
 */
data class Place(
    val id: Long,
    val name: String,
    val refFloor: Int = 0,
    val basementCm: Int = 330,
    val groundCm: Int = 330,
    val measured: Map<Int, Double> = emptyMap(),
    val spot: Spot? = null,
    /** 이 장소를 등록한 사용자. */
    val user: String = DEFAULT_USER,
) {
    private val known = (measured + (0 to 0.0)).toSortedMap()

    /** 실측값 → 양쪽 실측층 사이 보간 → 지하/지상 층고로 연장 순으로 구한다. */
    fun heightOf(floor: Int): Double {
        known[floor]?.let { return it }
        val below = known.keys.lastOrNull { it < floor }
        val above = known.keys.firstOrNull { it > floor }
        return when {
            below == null -> known.getValue(above!!) - (above - floor) * basementCm / 100.0
            above == null -> known.getValue(below) + (floor - below) * groundCm / 100.0
            else -> {
                val low = known.getValue(below)
                low + (known.getValue(above) - low) * (floor - below) / (above - below)
            }
        }
    }

    /** [floor]층 높이를 저장한다. 이웃 실측층과 층당 1.5m 이상 차이나지 않으면 잘못된 측정으로 보고 null. */
    fun calibrate(floor: Int, heightM: Double): Place? {
        if (floor == 0) return null // 1층은 높이의 원점
        val others = known - floor
        val ok = others.all { (f, h) ->
            if (f < floor) heightM - h >= (floor - f) * MIN_GAP_M else h - heightM >= (f - floor) * MIN_GAP_M
        }
        return if (ok) copy(measured = measured + (floor to heightM)) else null
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("user", user).put("refFloor", refFloor)
        .put("basementCm", basementCm).put("groundCm", groundCm)
        .put("measured", JSONObject().also { o -> measured.forEach { (f, h) -> o.put(f.toString(), h) } })
        .also { o -> spot?.let { o.put("lat", it.lat).put("lng", it.lng) } }

    companion object {
        const val DEFAULT_USER = "기본 사용자"
        private const val MIN_GAP_M = 1.5

        fun fromJson(o: JSONObject): Place {
            val m = o.getJSONObject("measured")
            return Place(
                o.getLong("id"), o.getString("name"), o.getInt("refFloor"),
                o.getInt("basementCm"), o.getInt("groundCm"),
                m.keys().asSequence().associate { it.toInt() to m.getDouble(it) },
                if (o.has("lat")) Spot(o.getDouble("lat"), o.getDouble("lng")) else null,
                o.optString("user", DEFAULT_USER),
            )
        }
    }
}
