package com.parkingfloor

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** 층 인덱스는 연속 정수: 2층=1, 1층=0, B1=-1, B2=-2 (0층이 없으므로). */
object FloorCalculator {
    // 15°C 공기의 기압 척도 높이(m)
    private const val SCALE_HEIGHT_M = 8434.0

    data class Result(val floorIndex: Int, val heightDiffM: Double, val ambiguous: Boolean)

    /** 기준 지점보다 주차 지점이 얼마나 높은지(m). 낮으면 음수. */
    fun heightDiff(refHpa: Double, parkHpa: Double): Double = SCALE_HEIGHT_M * ln(refHpa / parkHpa)

    fun carFloor(refHpa: Double, parkHpa: Double, refFloor: Int, floorHeightM: Double): Result {
        val diff = heightDiff(refHpa, parkHpa)
        val floors = diff / floorHeightM
        val rounded = floors.roundToInt()
        return Result(refFloor + rounded, diff, abs(floors - rounded) > 0.3)
    }

    fun label(index: Int): String = if (index >= 0) "${index + 1}층" else "B${-index}"
}
