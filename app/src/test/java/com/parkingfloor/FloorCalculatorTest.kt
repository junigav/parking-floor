package com.parkingfloor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

class FloorCalculatorTest {
    private val ref = 1013.25
    private fun pressureAt(heightM: Double) = ref * exp(-heightM / 8434.0)

    @Test fun labelsSkipZero() {
        assertEquals("2층", FloorCalculator.label(1))
        assertEquals("1층", FloorCalculator.label(0))
        assertEquals("B1", FloorCalculator.label(-1))
        assertEquals("B3", FloorCalculator.label(-3))
    }

    @Test fun pressureRisesAboutPoint12HpaPerMeterDown() {
        assertEquals(-8.3, FloorCalculator.heightDiff(1013.0, 1014.0), 0.1)
    }

    @Test fun detectsEveryFloorWithSensorNoise() {
        for (floor in -7..10) for (noise in listOf(-0.06, 0.0, 0.06)) {
            val r = FloorCalculator.carFloor(ref, pressureAt(floor * 3.3) + noise, 0, 3.3)
            assertEquals(floor, r.floorIndex)
            assertFalse(r.ambiguous)
        }
    }

    @Test fun referenceNeedNotBeFirstFloor() {
        // 기준 5층(인덱스 4)에서 7개 층 아래 = B3
        val r = FloorCalculator.carFloor(ref, pressureAt(-7 * 3.0), 4, 3.0)
        assertEquals("B3", FloorCalculator.label(r.floorIndex))
    }

    @Test fun flagsHalfwayAsAmbiguous() {
        assertTrue(FloorCalculator.carFloor(ref, pressureAt(-1.45 * 3.3), 0, 3.3).ambiguous)
    }
}
