package com.parkingfloor

import android.content.Context
import org.json.JSONArray

/** 장소 목록과 이번 주차 기록. 모두 이 폰 안에만 저장된다. */
class Store(context: Context) {
    data class Reading(val hpa: Double, val at: Long)

    private val prefs = context.getSharedPreferences("parking", Context.MODE_PRIVATE)

    fun places(): List<Place> {
        val json = prefs.getString("places", null) ?: return listOf(Place(1, "기본 장소"))
        val a = JSONArray(json)
        return List(a.length()) { Place.fromJson(a.getJSONObject(it)) }
    }

    fun current(): Place = places().let { all ->
        val id = prefs.getLong("current", 0)
        all.firstOrNull { it.id == id } ?: all.first()
    }

    fun select(id: Long) = prefs.edit().putLong("current", id).apply()

    fun add(name: String, spot: Spot? = null) {
        val all = places()
        val place = Place(all.maxOf { it.id } + 1, name, spot = spot)
        write(all + place)
        select(place.id)
    }

    fun update(place: Place) = write(places().map { if (it.id == place.id) place else it })

    fun delete(id: Long) = write(places().filter { it.id != id })

    private fun write(list: List<Place>) =
        prefs.edit().putString("places", JSONArray(list.map { it.toJson() }).toString()).apply()

    var ref: Reading?
        get() = read("ref")
        set(v) = save("ref", v)

    var park: Reading?
        get() = read("park")
        set(v) = save("park", v)

    /** 사용자가 결과를 직접 고친 층수. */
    var adjust: Int
        get() = prefs.getInt("adjust", 0)
        set(v) = prefs.edit().putInt("adjust", v).apply()

    private fun read(key: String): Reading? =
        if (!prefs.contains(key)) null
        else Reading(prefs.getFloat(key, 0f).toDouble(), prefs.getLong(key + "_at", 0))

    private fun save(key: String, v: Reading?) = prefs.edit().apply {
        if (v == null) { remove(key); remove(key + "_at") }
        else { putFloat(key, v.hpa.toFloat()); putLong(key + "_at", v.at) }
    }.apply()
}
