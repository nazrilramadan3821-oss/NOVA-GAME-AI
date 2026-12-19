package com.novagame.ai.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Pengaturan fitur dan profil game. Disimpan lokal di perangkat; tidak ada rahasia di sini. */
class Prefs(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("nova_prefs", Context.MODE_PRIVATE)

    var showGraph: Boolean
        get() = sp.getBoolean("show_graph", true)
        set(value) = sp.edit().putBoolean("show_graph", value).apply()

    var showToolsTab: Boolean
        get() = sp.getBoolean("show_tools", true)
        set(value) = sp.edit().putBoolean("show_tools", value).apply()

    var showAiTab: Boolean
        get() = sp.getBoolean("show_ai", true)
        set(value) = sp.edit().putBoolean("show_ai", value).apply()

    var animations: Boolean
        get() = sp.getBoolean("animations", true)
        set(value) = sp.edit().putBoolean("animations", value).apply()

    /** Pilihan sisi widget mini; lihat [DockMode]. */
    var miniSideMode: DockMode
        get() = DockMode.fromName(sp.getString("mini_mode", null))
        set(value) = sp.edit().putString("mini_mode", value.name).apply()

    /** Sisi terakhir tempat widget mini menempel. */
    var miniSide: DockSide
        get() = DockSide.fromName(sp.getString("mini_side", null))
        set(value) = sp.edit().putString("mini_side", value.name).apply()

    /** Posisi vertikal terakhir widget mini, pecahan 0..1 dari tinggi layar. */
    var miniYFraction: Float
        get() = sp.getFloat("mini_y", DockMath.DEFAULT_Y_FRACTION)
        set(value) = sp.edit().putFloat("mini_y", value).apply()

    var activeProfileId: String?
        get() = sp.getString("active_profile", null)
        set(value) = sp.edit().putString("active_profile", value).apply()

    fun profiles(): List<GameProfile> {
        val raw = sp.getString("profiles", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { fromJson(array.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveProfiles(list: List<GameProfile>) {
        val array = JSONArray()
        list.forEach { array.put(toJson(it)) }
        sp.edit().putString("profiles", array.toString()).apply()
    }

    fun activeProfile(): GameProfile? {
        val id = activeProfileId ?: return null
        return profiles().firstOrNull { it.id == id }
    }

    private fun toJson(p: GameProfile) = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        put("pkg", p.packageId ?: JSONObject.NULL)
        put("theme", p.theme.name)
        put("opacity", p.opacityPercent)
        put("collapsed", p.startCollapsed)
    }

    private fun fromJson(o: JSONObject) = GameProfile(
        id = o.getString("id"),
        name = o.getString("name"),
        packageId = if (o.isNull("pkg")) null else o.getString("pkg"),
        theme = NeonTheme.fromName(o.optString("theme")),
        opacityPercent = o.optInt("opacity", 90),
        startCollapsed = o.optBoolean("collapsed", false)
    )
}
