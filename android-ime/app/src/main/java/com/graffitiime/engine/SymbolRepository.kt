package com.graffitiime.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SymbolCategory(
    val id: String,
    val name: String,
    val symbols: List<String>
)

class SymbolRepository(jsonString: String, private val prefs: android.content.SharedPreferences? = null) {

    companion object {
        private const val KEY_RECENT = "recent_symbols_json"
        private val DEFAULT_RECENT = listOf("，", "。", "？", "！", "「", "」", "（", "）", "、", "…")
    }

    val categories: List<SymbolCategory>
    private val recentSymbols = ArrayList<String>()

    init {
        val root = JSONObject(jsonString)
        val arr = root.getJSONArray("categories")
        val list = ArrayList<SymbolCategory>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val symsArr = o.getJSONArray("symbols")
            val syms = ArrayList<String>(symsArr.length())
            for (j in 0 until symsArr.length()) syms.add(symsArr.getString(j))
            list.add(SymbolCategory(o.getString("id"), o.getString("name"), syms))
        }
        categories = list
        loadRecent()
    }

    private fun loadRecent() {
        recentSymbols.clear()
        val raw = prefs?.getString(KEY_RECENT, null)
        if (raw != null) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) recentSymbols.add(arr.getString(i))
            } catch (_: Exception) {
                recentSymbols.addAll(DEFAULT_RECENT)
            }
        } else {
            recentSymbols.addAll(DEFAULT_RECENT)
        }
    }

    fun getAllTabs(): List<SymbolCategory> {
        return listOf(SymbolCategory("recent", "最近", recentSymbols.toList())) + categories
    }

    fun recordUsage(symbol: String) {
        recentSymbols.remove(symbol)
        recentSymbols.add(0, symbol)
        while (recentSymbols.size > 18) recentSymbols.removeAt(recentSymbols.lastIndex)
        prefs?.edit()?.putString(KEY_RECENT, JSONArray(recentSymbols).toString())?.apply()
    }
}
