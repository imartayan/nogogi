package com.nogogi.app.storage

import android.content.Context
import android.graphics.Bitmap
import com.nogogi.app.analyzer.AnalysisResult
import com.nogogi.app.analyzer.FlagCategory
import com.nogogi.app.analyzer.IngredientMatch
import com.nogogi.app.analyzer.NormalizedBox
import com.nogogi.app.analyzer.OcrLine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class ScanRecord(
    val id: String,
    val timestampMs: Long,
    val imagePath: String?,
    val result: AnalysisResult,
    val durationMs: Long,
    val title: String? = null,
    val sourceLabel: String? = null
)

// ponytail: single JSON index file + local JPEGs with @Synchronized; switch to SQLite only if history grows past hundreds of scans
class ScanHistoryStore(context: Context) {

    private val dir = File(context.applicationContext.filesDir, "scans").apply { mkdirs() }
    private val indexFile = File(dir, "index.json")

    @Synchronized
    fun save(
        bitmap: Bitmap?,
        result: AnalysisResult,
        durationMs: Long,
        title: String? = null,
        sourceLabel: String? = null
    ): ScanRecord {
        val id = UUID.randomUUID().toString().take(12)
        val imagePath = if (bitmap != null) {
            val imageFile = File(dir, "$id.jpg")
            FileOutputStream(imageFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            imageFile.absolutePath
        } else {
            null
        }
        val record = ScanRecord(
            id = id,
            timestampMs = System.currentTimeMillis(),
            imagePath = imagePath,
            result = result,
            durationMs = durationMs,
            title = title,
            sourceLabel = sourceLabel
        )
        val all = loadAll().toMutableList()
        all.add(0, record)
        writeIndex(all)
        return record
    }

    @Synchronized
    fun loadAll(): List<ScanRecord> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    add(parseRecord(arr.getJSONObject(i)))
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun delete(id: String) {
        val all = loadAll()
        all.firstOrNull { it.id == id }?.imagePath?.let { File(it).delete() }
        writeIndex(all.filterNot { it.id == id })
    }

    @Synchronized
    fun clearAll() {
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun writeIndex(records: List<ScanRecord>) {
        val arr = JSONArray()
        records.forEach { arr.put(serializeRecord(it)) }
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(indexFile)
    }

    private fun serializeRecord(r: ScanRecord): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("timestampMs", r.timestampMs)
        if (r.imagePath != null) put("imagePath", r.imagePath)
        put("durationMs", r.durationMs)
        if (r.title != null) put("title", r.title)
        if (r.sourceLabel != null) put("sourceLabel", r.sourceLabel)
        put("status", r.result.status.name)
        put("ignoredFacilityLines", JSONArray(r.result.ignoredFacilityLines.toList()))
        put("lines", JSONArray().apply {
            r.result.lines.forEach { line ->
                put(JSONObject().apply {
                    put("index", line.index)
                    put("text", line.text)
                    if (line.translatedEn != null) put("translatedEn", line.translatedEn)
                    if (line.box != null) put("box", serializeBox(line.box))
                })
            }
        })
        put("matches", JSONArray().apply {
            r.result.matches.forEach { m ->
                put(JSONObject().apply {
                    put("lineIndex", m.lineIndex)
                    put("matchedText", m.matchedText)
                    put("english", m.english)
                    put("flag", m.flag.name)
                    if (m.note != null) put("note", m.note)
                    put("fromTranslationFallback", m.fromTranslationFallback)
                    if (m.box != null) put("box", serializeBox(m.box))
                })
            }
        })
    }

    private fun parseRecord(obj: JSONObject): ScanRecord {
        val linesArr = obj.getJSONArray("lines")
        val lines = buildList {
            for (i in 0 until linesArr.length()) {
                val lo = linesArr.getJSONObject(i)
                add(
                    OcrLine(
                        index = lo.getInt("index"),
                        text = lo.getString("text"),
                        box = lo.optJSONObject("box")?.let(::parseBox),
                        translatedEn = lo.optString("translatedEn").ifEmpty { null }
                    )
                )
            }
        }
        val matchesArr = obj.getJSONArray("matches")
        val matches = buildList {
            for (i in 0 until matchesArr.length()) {
                val mo = matchesArr.getJSONObject(i)
                add(
                    IngredientMatch(
                        lineIndex = mo.getInt("lineIndex"),
                        matchedText = mo.getString("matchedText"),
                        english = mo.getString("english"),
                        flag = FlagCategory.fromName(mo.getString("flag")),
                        note = mo.optString("note").ifEmpty { null },
                        fromTranslationFallback = mo.optBoolean("fromTranslationFallback", false),
                        box = mo.optJSONObject("box")?.let(::parseBox)
                    )
                )
            }
        }
        val ignoredArr = obj.optJSONArray("ignoredFacilityLines")
        val ignored = buildSet {
            if (ignoredArr != null) {
                for (i in 0 until ignoredArr.length()) add(ignoredArr.getInt(i))
            }
        }
        val status = matches.maxOfOrNull { it.flag }
            ?: FlagCategory.fromName(obj.optString("status", "SAFE"))
        return ScanRecord(
            id = obj.getString("id"),
            timestampMs = obj.getLong("timestampMs"),
            imagePath = obj.optString("imagePath").ifEmpty { null },
            durationMs = obj.optLong("durationMs", 0L),
            title = obj.optString("title").ifEmpty { null },
            sourceLabel = obj.optString("sourceLabel").ifEmpty { null },
            result = AnalysisResult(
                status = status,
                matches = matches,
                lines = lines,
                ignoredFacilityLines = ignored
            )
        )
    }

    private fun serializeBox(b: NormalizedBox): JSONObject = JSONObject().apply {
        put("l", b.left.toDouble())
        put("t", b.top.toDouble())
        put("r", b.right.toDouble())
        put("b", b.bottom.toDouble())
    }

    private fun parseBox(o: JSONObject): NormalizedBox = NormalizedBox(
        left = o.getDouble("l").toFloat(),
        top = o.getDouble("t").toFloat(),
        right = o.getDouble("r").toFloat(),
        bottom = o.getDouble("b").toFloat()
    )
}
