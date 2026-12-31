package com.parkingfloor

import android.content.Context
import org.json.JSONArray

/** 장소 목록과 이번 주차 기록. 모두 이 폰 안에만 저장된다. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("parking", Context.MODE_PRIVATE)

    fun users(): List<String> {
        val json = prefs.getString("users", null) ?: return listOf(Place.DEFAULT_USER)
        val a = JSONArray(json)
        return List(a.length()) { a.getString(it) }
    }

    /** 장소를 설정하는 사용자. 이 사용자의 장소만 보인다. */
    val user: String get() = users().let { all ->
        all.firstOrNull { it == prefs.getString("user", null) } ?: all.first()
    }

    /** 장소가 바뀌므로 이전 장소에서 고친 층수는 버린다. */
    fun selectUser(name: String) {
        prefs.edit().putString("user", name).apply()
        adjust = 0
    }

    /** 사용자마다 장소가 하나 이상 있어야 하므로 기본 장소를 함께 만든다. */
    fun addUser(name: String) {
        val all = allPlaces()
        writeUsers(users() + name)
        write(all + Place(all.maxOf { it.id } + 1, DEFAULT_PLACE, user = name))
        selectUser(name)
    }

    fun renameUser(name: String) {
        val old = user
        val all = allPlaces()
        writeUsers(users().map { if (it == old) name else it })
        write(all.map { if (it.user == old) it.copy(user = name) else it })
        prefs.edit().putString("user", name).apply()
    }

    /** 현재 사용자와 그 사용자의 장소를 지운다. */
    fun deleteUser() {
        val old = user
        val all = allPlaces()
        writeUsers(users() - old)
        write(all.filter { it.user != old })
        selectUser(users().first())
    }

    private fun writeUsers(list: List<String>) =
        prefs.edit().putString("users", JSONArray(list).toString()).apply()

    fun places(): List<Place> = user.let { u -> allPlaces().filter { it.user == u } }

    private fun allPlaces(): List<Place> {
        val json = prefs.getString("places", null) ?: return listOf(Place(1, DEFAULT_PLACE))
        val a = JSONArray(json)
        return List(a.length()) { Place.fromJson(a.getJSONObject(it)) }
    }

    fun current(): Place = places().let { all ->
        val id = prefs.getLong("current", 0)
        all.firstOrNull { it.id == id } ?: all.first()
    }

    fun select(id: Long) = prefs.edit().putLong("current", id).apply()

    fun add(name: String, spot: Spot? = null) {
        val all = allPlaces()
        val place = Place(all.maxOf { it.id } + 1, name, spot = spot, user = user)
        write(all + place)
        select(place.id)
    }

    fun update(place: Place) = write(allPlaces().map { if (it.id == place.id) place else it })

    fun delete(id: Long) = write(allPlaces().filter { it.id != id })

    private fun write(list: List<Place>) =
        prefs.edit().putString("places", JSONArray(list.map { it.toJson() }).toString()).apply()

    /** 가장 최근의 기준층 측정. 지금 내 층을 계산할 때 쓴다. */
    val ref: Reading? get() = read("ref")

    /** 차의 층을 계산한 기준. 나중에 기준층을 다시 재도 바뀌지 않는다. */
    val parkRef: Reading? get() = read("park_ref")
    val park: Reading? get() = read("park")

    fun freshRef(now: Long = System.currentTimeMillis()): Reading? =
        ref?.takeIf { now - it.at in 0..FloorCalculator.MAX_GAP_MS }

    fun markRef(r: Reading) {
        save("ref", r)
        if (park != null && parkRef == null) save("park_ref", r)
    }

    /** 새 주차를 기록한다. 최근 기준층 측정이 없으면 다음 기준층 측정이 기준이 된다. */
    fun markPark(r: Reading) {
        clearParking()
        save("park", r)
        freshRef(r.at)?.let { save("park_ref", it) }
    }

    /** 기준층 숫자를 고친다. 방금 주차에 쓴 측정이라면 차의 기준도 함께 고친다. */
    fun moveRefFloor(floor: Int) {
        update(current().copy(refFloor = floor))
        val r = freshRef() ?: return
        if (parkRef == r) save("park_ref", r.copy(floor = floor))
        if (park == null || parkRef?.at == r.at) save("ref", r.copy(floor = floor))
    }

    fun clearParking() = prefs.edit().apply {
        listOf("park", "park_ref").forEach { k -> remove(k); remove(k + "_at"); remove(k + "_floor") }
        listOf("adjust", "memo", "car_lat", "car_lng").forEach { remove(it) }
    }.apply()

    /** 사용자가 결과를 직접 고친 층수. */
    var adjust: Int
        get() = prefs.getInt("adjust", 0)
        set(v) = prefs.edit().putInt("adjust", v).apply()

    var memo: String
        get() = prefs.getString("memo", null).orEmpty()
        set(v) = prefs.edit().putString("memo", v).apply()

    /** 주차 지점 좌표. 오차가 작을 때만 저장된다. */
    var carSpot: Spot?
        get() = if (!prefs.contains("car_lat")) null
            else Spot(Double.fromBits(prefs.getLong("car_lat", 0)), Double.fromBits(prefs.getLong("car_lng", 0)))
        set(v) = prefs.edit().apply {
            if (v != null) { putLong("car_lat", v.lat.toBits()); putLong("car_lng", v.lng.toBits()) }
        }.apply()

    /** 화면 밝기: UiModeManager의 MODE_NIGHT_* 값. 0은 폰 설정 따름. */
    var nightMode: Int
        get() = prefs.getInt("night_mode", 0)
        set(v) = prefs.edit().putInt("night_mode", v).apply()

    /** 위치 권한은 주차할 때 한 번만 먼저 묻는다. */
    var askedLocation: Boolean
        get() = prefs.getBoolean("asked_location", false)
        set(v) = prefs.edit().putBoolean("asked_location", v).apply()

    private fun read(key: String): Reading? =
        if (!prefs.contains(key)) null
        else Reading(prefs.getFloat(key, 0f).toDouble(), prefs.getLong(key + "_at", 0), prefs.getInt(key + "_floor", 0))

    private fun save(key: String, r: Reading) = prefs.edit()
        .putFloat(key, r.hpa.toFloat()).putLong(key + "_at", r.at).putInt(key + "_floor", r.floor).apply()

    private companion object {
        const val DEFAULT_PLACE = "기본 장소"
    }
}
