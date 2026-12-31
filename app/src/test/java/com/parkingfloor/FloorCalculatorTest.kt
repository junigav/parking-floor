package com.parkingfloor

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

class FloorCalculatorTest {
    private val ref = 1013.25
    private val plain = Place(1, "기본")
    private fun pressureAt(heightM: Double) = ref * exp(-heightM / 8434.0)
    private fun floorAt(heightM: Double, place: Place) =
        FloorCalculator.floorAt(Reading(ref, 0, place.refFloor), pressureAt(heightM), place)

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
            val r = FloorCalculator.floorAt(Reading(ref, 0), pressureAt(floor * 3.3) + noise, plain)
            assertEquals(floor, r.floorIndex)
            assertFalse(r.ambiguous)
        }
    }

    @Test fun referenceNeedNotBeFirstFloor() {
        // 기준 5층(인덱스 4)에서 7개 층 아래 = B3
        assertEquals(-3, floorAt(-7 * 3.3, plain.copy(refFloor = 4)).floorIndex)
    }

    @Test fun flagsHalfwayAsAmbiguous() = assertTrue(floorAt(-1.45 * 3.3, plain).ambiguous)

    @Test fun basementAndGroundUseOwnHeights() {
        val p = plain.copy(basementCm = 400, groundCm = 300)
        assertEquals(-8.0, p.heightOf(-2), 1e-9)
        assertEquals(6.0, p.heightOf(2), 1e-9)
    }

    @Test fun calibrationFixesUnevenBuilding() {
        // B1이 6m 아래: 보정 전에는 B2로 오인
        assertEquals(-2, floorAt(-6.0, plain).floorIndex)
        val p = plain.calibrate(-1, -6.0)!!
        assertEquals(-1, floorAt(-6.0, p).floorIndex)
        assertEquals(-2, floorAt(-9.3, p).floorIndex) // 아래층은 보정된 층부터 이어서 추정
    }

    @Test fun interpolatesBetweenMeasuredFloors() {
        val p = plain.calibrate(-1, -5.0)!!.calibrate(-3, -13.0)!!
        assertEquals(-9.0, p.heightOf(-2), 1e-9)
    }

    @Test fun rejectsImpossibleCalibration() {
        val p = plain.calibrate(-1, -4.0)!!
        assertNull(p.calibrate(-2, -4.5)) // B1과 거의 같은 높이
        assertNull(p.calibrate(1, -3.0)) // 2층이 1층보다 낮음
        assertNull(p.calibrate(0, 0.0)) // 1층은 원점
        assertNotNull(p.calibrate(-1, -4.4)) // 같은 층 재보정은 허용
    }

    @Test fun placeSurvivesSaveAndLoad() {
        val p = Place(7, "회사", 2, 410, 290, mapOf(-2 to -8.25, 3 to 9.5))
        assertEquals(p, Place.fromJson(JSONObject(p.toJson().toString())))
    }

    @Test fun placeKeepsSpotAndReadsOldFormat() {
        val p = Place(8, "집", spot = Spot(37.5663, 126.9779))
        assertEquals(p, Place.fromJson(JSONObject(p.toJson().toString())))
        assertNull(Place.fromJson(JSONObject(plain.toJson().toString())).spot)
    }

    @Test fun placeKeepsUserAndReadsOldFormat() {
        val p = Place(9, "집", user = "아빠")
        assertEquals(p, Place.fromJson(JSONObject(p.toJson().toString())))
        val old = plain.toJson().apply { remove("user") }
        assertEquals(Place.DEFAULT_USER, Place.fromJson(old).user)
    }

    @Test fun picksNearestPlaceWithin200m() {
        val here = Spot(37.5663, 126.9779)
        val near = Place(2, "시청", spot = Spot(37.5670, 126.9779)) // 약 78m
        val far = Place(3, "멀리", spot = Spot(37.5763, 126.9779)) // 약 1.1km
        assertEquals(near, Geo.nearest(here, listOf(plain, far, near)))
        assertNull(Geo.nearest(here, listOf(plain, far)))
    }

    @Test fun suggestsShortName() {
        assertEquals("세종대로 110", Geo.suggestName("110", "세종대로", "110", null))
        assertEquals("서울시청", Geo.suggestName("서울시청", "세종대로", "110", null))
        assertEquals("서울특별시 중구", Geo.suggestName(null, null, null, "대한민국 서울특별시 중구"))
        assertNull(Geo.suggestName(null, null, null, null))
    }

    @Test fun readsCoordinatesCopiedFromMap() {
        val spot = Spot(37.5663, 126.9779)
        listOf("37.5663, 126.9779", " (37.5663,126.9779) ", "37.5663 126.9779")
            .forEach { assertEquals(spot, Geo.parseSpot(it)) }
        listOf("세종대로 110", "110 12", "95.1, 126.9", "").forEach { assertNull(Geo.parseSpot(it)) }
    }

    @Test fun describesCarFromWhereIAm() {
        assertEquals("차는 2개 층 아래, 약 7m", FloorCalculator.relative(-2, -6.6, 0, 0.0))
        assertEquals("차는 3개 층 위, 약 10m", FloorCalculator.relative(1, 3.3, -2, -6.6))
        assertEquals("차와 같은 층입니다", FloorCalculator.relative(-2, -6.6, -2, -6.4))
    }

    @Test fun reMeasuringOnAnotherFloorKeepsRelativeCorrect() {
        // 주차는 1층 기준으로 B2, 날씨로 기압이 3hPa 내려간 뒤 3층에서 기준을 다시 잰 경우
        val car = FloorCalculator.heightAt(Reading(ref, 0, 0), pressureAt(-6.6), plain)
        val now = Reading(pressureAt(6.6) - 3, 1, 2)
        val me = FloorCalculator.heightAt(now, now.hpa, plain)
        assertEquals("차는 4개 층 아래, 약 13m",
            FloorCalculator.relative(-2, car, FloorCalculator.floorAt(now, now.hpa, plain).floorIndex, me))
    }

    @Test fun bearingAndCompass() {
        val here = Spot(37.5663, 126.9779)
        assertEquals(0.0, here.bearingTo(Spot(37.5763, 126.9779)), 0.1)
        assertEquals(90.0, here.bearingTo(Spot(37.5663, 126.9879)), 0.1)
        assertEquals("북쪽", Geo.compass(350.0))
        assertEquals("남서쪽", Geo.compass(225.0))
    }

    @Test fun mapUriEscapesLabel() {
        assertEquals("geo:37.566300,126.977900?q=37.566300,126.977900(A%20%26%20B%28%EC%B0%A8%29)",
            Geo.mapUri(Spot(37.5663, 126.9779), "A & B(차)"))
    }

    @Test fun particleFollowsSound() {
        assertEquals("B1로", FloorCalculator.labelTo(-1))
        assertEquals("B3으로", FloorCalculator.labelTo(-3))
        assertEquals("2층으로", FloorCalculator.labelTo(1))
    }
}
