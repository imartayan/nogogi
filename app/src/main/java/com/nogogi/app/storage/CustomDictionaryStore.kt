package com.nogogi.app.storage

import android.content.Context
import com.nogogi.app.analyzer.CustomEntry
import com.nogogi.app.analyzer.EntryLanguage
import com.nogogi.app.analyzer.FlagCategory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class CustomSortOrder(val label: String) {
    LANGUAGE_CATEGORY("Language → Category"),
    CATEGORY_LANGUAGE("Category → Language"),
    MOST_RECENT("Most recent first"),
    ALPHABETICAL("Alphabetical")
}

// ponytail: single JSON file with @Synchronized; switch to SQLite only if custom dictionary reaches thousands of entries
class CustomDictionaryStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "custom_dictionary.json")
    private val prefs = context.applicationContext.getSharedPreferences("nogogi_prefs", Context.MODE_PRIVATE)

    fun lastLanguage(): EntryLanguage =
        EntryLanguage.fromCode(prefs.getString("custom_last_lang", EntryLanguage.KOREAN.code))

    fun lastCategory(): FlagCategory =
        FlagCategory.fromName(prefs.getString("custom_last_cat", FlagCategory.MEAT.name))

    fun sortOrder(): CustomSortOrder =
        runCatching {
            CustomSortOrder.valueOf(prefs.getString("custom_sort_order", CustomSortOrder.LANGUAGE_CATEGORY.name) ?: "")
        }.getOrDefault(CustomSortOrder.LANGUAGE_CATEGORY)

    fun setSortOrder(order: CustomSortOrder) {
        prefs.edit().putString("custom_sort_order", order.name).apply()
    }

    fun rememberDefaults(language: EntryLanguage, category: FlagCategory) {
        prefs.edit()
            .putString("custom_last_lang", language.code)
            .putString("custom_last_cat", category.name)
            .apply()
    }

    @Synchronized
    fun loadAll(): List<CustomEntry> {
        if (!file.exists()) return emptyList()
        return runCatching { parseJson(file.readText()) }
            .getOrDefault(emptyList())
            .sortedEntries()
    }

    @Synchronized
    fun upsert(entry: CustomEntry): List<CustomEntry> {
        val current = loadAll().toMutableList()
        val idx = current.indexOfFirst { it.id == entry.id }
        if (idx >= 0) {
            current[idx] = entry
        } else {
            current.add(entry)
        }
        val sorted = current.sortedEntries()
        writeEntries(sorted)
        return sorted
    }

    @Synchronized
    fun delete(id: String): List<CustomEntry> {
        val updated = loadAll().filterNot { it.id == id }.sortedEntries()
        writeEntries(updated)
        return updated
    }

    @Synchronized
    fun exportJson(): String = toJson(loadAll())

    /**
     * Imports entries from JSON and merges them with existing ones.
     * Matching (language, lowercase trimmed word) updates the existing entry; new words are added.
     * Returns (updatedSortedList, importedCount).
     */
    @Synchronized
    fun importJson(jsonString: String): Pair<List<CustomEntry>, Int> {
        val incoming = parseJson(jsonString)
        val merged = loadAll().associateBy { it.language to it.word.trim().lowercase() }.toMutableMap()
        for (item in incoming) {
            val key = item.language to item.word.trim().lowercase()
            val existing = merged[key]
            merged[key] = if (existing != null) {
                item.copy(id = existing.id)
            } else {
                item
            }
        }
        val sorted = merged.values.toList().sortedEntries()
        writeEntries(sorted)
        return sorted to incoming.size
    }

    private fun writeEntries(entries: List<CustomEntry>) {
        val tmp = File(file.parentFile, "custom_dictionary.json.tmp")
        tmp.writeText(toJson(entries))
        tmp.renameTo(file)
    }

    companion object {
        fun List<CustomEntry>.sortedEntries(
            order: CustomSortOrder = CustomSortOrder.LANGUAGE_CATEGORY
        ): List<CustomEntry> = when (order) {
            CustomSortOrder.LANGUAGE_CATEGORY -> sortedWith(
                compareBy<CustomEntry> { it.language.ordinal }
                    .thenByDescending { it.category.rank }
                    .thenByDescending { it.createdAtMs }
            )
            CustomSortOrder.CATEGORY_LANGUAGE -> sortedWith(
                compareByDescending<CustomEntry> { it.category.rank }
                    .thenBy { it.language.ordinal }
                    .thenByDescending { it.createdAtMs }
            )
            CustomSortOrder.MOST_RECENT -> sortedByDescending { it.createdAtMs }
            CustomSortOrder.ALPHABETICAL -> sortedWith(
                compareBy<CustomEntry> { it.word.lowercase() }
                    .thenBy { it.language.ordinal }
            )
        }

        fun toJson(entries: List<CustomEntry>): String {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(JSONObject().apply {
                    put("id", e.id)
                    put("word", e.word)
                    if (e.translation.isNotBlank()) put("translation", e.translation)
                    put("language", e.language.code)
                    put("category", e.category.name)
                    put("createdAtMs", e.createdAtMs)
                })
            }
            return JSONObject().apply {
                put("version", 1)
                put("entries", arr)
            }.toString(2)
        }

        fun parseJson(jsonString: String): List<CustomEntry> {
            val trimmed = jsonString.trim()
            val arr = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONObject(trimmed).getJSONArray("entries")
            }
            val now = System.currentTimeMillis()
            return buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val word = o.optString("word").trim()
                    if (word.isEmpty()) continue
                    add(
                        CustomEntry(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(12) },
                            word = word,
                            translation = o.optString("translation").trim(),
                            language = EntryLanguage.fromCode(o.optString("language")),
                            category = FlagCategory.fromName(o.optString("category", "CAUTION")),
                            createdAtMs = o.optLong("createdAtMs", now - i)
                        )
                    )
                }
            }
        }
    }
}
