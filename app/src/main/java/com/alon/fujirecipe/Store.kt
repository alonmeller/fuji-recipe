package com.alon.fujirecipe

import android.content.Context
import org.json.JSONArray

class Store(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("fujirecipe", Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString("apiKey", "") ?: ""
        set(v) { prefs.edit().putString("apiKey", v).apply() }

    var model: String
        get() = prefs.getString("model", "claude-sonnet-5-5") ?: "claude-sonnet-5-5"
        set(v) { prefs.edit().putString("model", v).apply() }

    var useAi: Boolean
        get() = prefs.getBoolean("useAi", false)
        set(v) { prefs.edit().putBoolean("useAi", v).apply() }

    fun load(): MutableList<Recipe> {
        val arr = JSONArray(prefs.getString("recipes", "[]") ?: "[]")
        val out = mutableListOf<Recipe>()
        for (i in 0 until arr.length()) out += Recipe.fromJson(arr.getJSONObject(i))
        return out
    }

    fun save(list: List<Recipe>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("recipes", arr.toString()).apply()
    }

    /** Assign a slot, clearing it from any other recipe. */
    fun assignSlot(list: MutableList<Recipe>, recipe: Recipe, slot: String) {
        list.forEach { if (it.slot == slot && it.id != recipe.id) it.slot = "" }
        recipe.slot = slot
        save(list)
    }
}
