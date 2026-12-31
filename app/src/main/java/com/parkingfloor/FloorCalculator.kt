package com.parkingfloor

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** 한 지점의 기압 측정. [floor]는 기준층 측정일 때만 의미가 있다. */
data class Reading(val hpa: Double, val at: Long, val floor: Int = 0)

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

    /** 기준 측정과 비교한 높이(1층 바닥 기준, m). */
    fun heightAt(ref: Reading, hpa: Double, place: Place): Double =
        place.heightOf(ref.floor) + heightDiff(ref.hpa, hpa)

    /** 장소의 층별 높이 중 측정값에 가장 가까운 층을 고른다. */
    fun floorAt(ref: Reading, hpa: Double, place: Place): Result {
        val height = heightAt(ref, hpa, place)
        val near = (MIN_FLOOR..MAX_FLOOR).sortedBy { abs(place.heightOf(it) - height) }
        val best = abs(place.heightOf(near[0]) - height)
        val second = abs(place.heightOf(near[1]) - height)
        return Result(near[0], heightDiff(ref.hpa, hpa), best > 0.3 * (best + second))
    }

    /** 내 위치에서 본 차의 층 차이. 예: "차는 2개 층 아래, 약 7m" */
    fun relative(carFloor: Int, carHeightM: Double, myFloor: Int, myHeightM: Double): String {
        val floors = carFloor - myFloor
        if (floors == 0) return "차와 같은 층입니다"
        return "차는 ${abs(floors)}개 층 ${if (floors > 0) "위" else "아래"}, 약 ${abs(carHeightM - myHeightM).roundToInt()}m"
    }

    fun label(index: Int): String = if (index >= 0) "${index + 1}층" else "B${-index}"

    /** "B2로", "B3으로"처럼 읽는 소리에 맞는 조사를 붙인다. */
    fun labelTo(index: Int): String =
        label(index) + if (index >= 0 || -index % 10 in listOf(0, 3, 6)) "으로" else "로"
}
