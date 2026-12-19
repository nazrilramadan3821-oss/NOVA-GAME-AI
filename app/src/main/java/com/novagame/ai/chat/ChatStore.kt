package com.novagame.ai.chat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ChatMessage(val fromUser: Boolean, val text: String)

/** Riwayat percakapan lokal (maksimal 40 pesan terakhir). */
class ChatStore(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("nova_chat", Context.MODE_PRIVATE)

    fun load(): List<ChatMessage> {
        val raw = sp.getString("messages", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map {
                val o = array.getJSONObject(it)
                ChatMessage(o.getBoolean("u"), o.getString("t"))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun add(message: ChatMessage) {
        val all = (load() + message).takeLast(40)
        val array = JSONArray()
        all.forEach { array.put(JSONObject().put("u", it.fromUser).put("t", it.text)) }
        sp.edit().putString("messages", array.toString()).apply()
    }

    fun clear() {
        sp.edit().remove("messages").apply()
    }
}
