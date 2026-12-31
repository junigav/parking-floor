package com.parkingfloor

import kotlin.math.abs
import kotlin.math.ln

/** 층 인덱스는 연속 정수: 2층=1, 1층=0, B1=-1, B2=-2 (0층이 없으므로). */
object FloorCalculator {
    // 15°C 공기의 기압 척도 높이(m)
    private const val SCALE_HEIGHT_M = 8434.0
    const val MIN_FLOOR = -10
    const val MAX_FLOOR = 99

    /** 이보다 오래된 기준 기압은 날씨 변화 때문에 보정에 쓰지 않는다. */
    const val MAX_GAP_MS = 30 * 60_000L

    data class Result(val floorIndex: Int, val heightDiffM: Double, val ambiguous: Boolean)

    /** 기준 지점보다 측정 지점이 얼마나 높은지(m). 낮으면 음수. */
    fun heightDiff(refHpa: Double, hpa: Double): Double = SCALE_HEIGHT_M * ln(refHpa / hpa)

    /** 장소의 층별 높이 중 측정값에 가장 가까운 층을 고른다. */
    fun carFloor(refHpa: Double, parkHpa: Double, place: Place): Result {
        val diff = heightDiff(refHpa, parkHpa)
        val height = place.heightOf(place.refFloor) + diff
        val near = (MIN_FLOOR..MAX_FLOOR).sortedBy { abs(place.heightOf(it) - height) }
        val best = abs(place.heightOf(near[0]) - height)
        val second = abs(place.heightOf(near[1]) - height)
        return Result(near[0], diff, best > 0.3 * (best + second))
    }

    fun label(index: Int): String = if (index >= 0) "${index + 1}층" else "B${-index}"

    /** "B2로", "B3으로"처럼 읽는 소리에 맞는 조사를 붙인다. */
    fun labelTo(index: Int): String =
        label(index) + if (index >= 0 || -index % 10 in listOf(0, 3, 6)) "으로" else "로"
}
