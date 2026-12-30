package com.malek.voiceagent.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Keeps the last [MAX_ENTRIES] actions in memory and on disk. */
class LogStore(context: Context) {
    private val prefs = context.getSharedPreferences("voice_agent_logs", Context.MODE_PRIVATE)
    private val initial = load()
    private val _entries = MutableStateFlow(initial)
    val entries: StateFlow<List<LogEntry>> = _entries
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1L

    fun add(kind: String, description: String, ok: Boolean) {
        val entry = LogEntry(
            id = nextId++,
            time = System.currentTimeMillis(),
            kind = kind,
            description = description,
            ok = ok
        )
        val next = (listOf(entry) + _entries.value).take(MAX_ENTRIES)
        _entries.value = next
        persist(next)
    }

    fun clear() {
        _entries.value = emptyList()
        prefs.edit().remove(KEY_ENTRIES).apply()
    }

    private fun load(): List<LogEntry> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val list = ArrayList<LogEntry>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                list.add(
                    LogEntry(
                        id = o.optLong("id"),
                        time = o.optLong("time"),
                        kind = o.optString("kind"),
                        description = o.optString("description"),
                        ok = o.optBoolean("ok")
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persist(entries: List<LogEntry>) {
        try {
            val array = JSONArray()
            entries.forEach { e ->
                array.put(
                    JSONObject()
                        .put("id", e.id)
                        .put("time", e.time)
                        .put("kind", e.kind)
                        .put("description", e.description)
                        .put("ok", e.ok)
                )
            }
            prefs.edit().putString(KEY_ENTRIES, array.toString()).apply()
        } catch (e: Exception) {
            // Logging must never crash the agent.
        }
    }

    companion object {
        private const val MAX_ENTRIES = 150
        private const val KEY_ENTRIES = "entries"
    }
}
