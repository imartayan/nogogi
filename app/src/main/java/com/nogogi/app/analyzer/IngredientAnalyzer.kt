package com.nogogi.app.analyzer

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

enum class FlagCategory(val rank: Int, val label: String) {
    SAFE(0, "SAFE"),
    DAIRY_EGG(1, "DAIRY / EGG"),
    CAUTION(2, "CAUTION"),
    FISH(3, "FISH"),
    MEAT(4, "MEAT");

    companion object {
        fun fromName(raw: String?): FlagCategory =
            entries.firstOrNull { it.name == raw } ?: SAFE
    }
}

/**
 * Primary CJK OCR languages first (Korean, Japanese), followed alphabetically by
 * automatic Latin languages (English, French, German, Spanish).
 */
enum class EntryLanguage(val code: String, val label: String, val isCjk: Boolean) {
    KOREAN("ko", "Korean", true),
    JAPANESE("ja", "Japanese", true),
    ENGLISH("en", "English", false),
    FRENCH("fr", "French", false),
    GERMAN("de", "German", false),
    SPANISH("es", "Spanish", false),
    OTHER("other", "Other", false);

    companion object {
        fun fromCode(code: String?): EntryLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: KOREAN
    }
}

data class CustomEntry(
    val id: String,
    val word: String,
    val translation: String = "",
    val language: EntryLanguage,
    val category: FlagCategory,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class NormalizedBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class OcrLine(
    val index: Int,
    val text: String,
    val box: NormalizedBox?,
    val translatedEn: String? = null
)

data class DictionaryTerm(
    val text: String,
    val en: String,
    val flag: FlagCategory,
    val note: String? = null,
    val exactToken: Boolean = false
)

private data class LatinTerm(
    val phrase: String,
    val flag: FlagCategory,
    val regex: Regex,
    val customLabel: String? = null
)

data class IngredientMatch(
    val lineIndex: Int,
    val matchedText: String,
    val english: String,
    val flag: FlagCategory,
    val note: String? = null,
    val fromTranslationFallback: Boolean = false,
    val box: NormalizedBox? = null
)

data class AnalysisResult(
    val status: FlagCategory,
    val matches: List<IngredientMatch>,
    val lines: List<OcrLine>,
    val ignoredFacilityLines: Set<Int>
) {
    val meatCount: Int get() = matches.count { it.flag == FlagCategory.MEAT }
    val fishCount: Int get() = matches.count { it.flag == FlagCategory.FISH }
    val cautionCount: Int get() = matches.count { it.flag == FlagCategory.CAUTION }
    val dairyEggCount: Int get() = matches.count { it.flag == FlagCategory.DAIRY_EGG }
    val isVegetarianSafe: Boolean get() = meatCount == 0 && fishCount == 0 && cautionCount == 0
    val isVeganSafe: Boolean get() = isVegetarianSafe && dairyEggCount == 0
}

class IngredientAnalyzer private constructor(
    private val clauseStartersNormalized: List<String>,
    private val safeCompounds: List<String>,
    private val facilityMarkersNormalized: List<String>,
    private val cjkTerms: List<DictionaryTerm>,
    private val latinSafeRegexes: List<Regex>,
    private val latinTerms: List<LatinTerm>
) {
    fun analyze(lines: List<OcrLine>): AnalysisResult {
        val (ignoredSpansByLine, fullyIgnoredLines) = detectFacilitySpans(lines)
        val allMatches = mutableListOf<IngredientMatch>()

        for (line in lines) {
            if (line.index in fullyIgnoredLines) continue
            val maskedSpans = ignoredSpansByLine[line.index].orEmpty()

            val cjkMatches = matchCjkLine(line, maskedSpans)
            val directLatinMatches = matchLatinDirect(line, maskedSpans)

            if (cjkMatches.isNotEmpty() || directLatinMatches.isNotEmpty()) {
                allMatches += cjkMatches
                allMatches += directLatinMatches
            } else if (!line.translatedEn.isNullOrBlank()) {
                allMatches += matchTranslationFallback(line)
            }
        }

        val deduped = allMatches
            .distinctBy { it.lineIndex to it.matchedText.lowercase() }
            .sortedWith(compareByDescending<IngredientMatch> { it.flag.rank }.thenBy { it.lineIndex })

        val overall = deduped.maxOfOrNull { it.flag } ?: FlagCategory.SAFE
        return AnalysisResult(
            status = overall,
            matches = deduped,
            lines = lines,
            ignoredFacilityLines = fullyIgnoredLines
        )
    }

    private fun detectFacilitySpans(lines: List<OcrLine>): Pair<Map<Int, List<IntRange>>, Set<Int>> {
        if (lines.isEmpty()) return emptyMap<Int, List<IntRange>>() to emptySet()

        val sb = StringBuilder()
        val lineSpans = mutableListOf<Triple<Int, Int, Int>>()
        for (line in lines) {
            val start = sb.length
            sb.append(line.text)
            val end = sb.length
            lineSpans += Triple(line.index, start, end)
            sb.append(' ')
        }
        val joined = sb.toString()

        val clauseRanges = mutableListOf<IntRange>()
        var clauseStart = 0
        var i = 0
        while (i < joined.length) {
            val ch = joined[i]
            val hasWordBefore = (clauseStart until i).any { isWordChar(joined[it]) }
            val startsNewClause = (ch == '•' || ch == '※' || ch == '★' || ch == '▶') ||
                (hasWordBefore && matchesClauseStarterAt(joined, i))
            if (startsNewClause && i > clauseStart) {
                clauseRanges += clauseStart until i
                clauseStart = i
            } else if (ch == '.' || ch == '。' || ch == '!' || ch == '?' || ch == ';') {
                clauseRanges += clauseStart..i
                clauseStart = i + 1
            }
            i++
        }
        if (clauseStart < joined.length) {
            clauseRanges += clauseStart until joined.length
        }

        val maskedByLine = mutableMapOf<Int, MutableList<IntRange>>()
        for (range in clauseRanges) {
            val clauseNorm = normalizeLatin(joined.substring(range.first, range.last + 1))
            if (facilityMarkersNormalized.any { clauseNorm.contains(it) }) {
                for ((lineIndex, lStart, lEnd) in lineSpans) {
                    val overlapStart = maxOf(lStart, range.first)
                    val overlapEnd = minOf(lEnd - 1, range.last)
                    if (overlapStart <= overlapEnd) {
                        val localRange = (overlapStart - lStart)..(overlapEnd - lStart)
                        maskedByLine.getOrPut(lineIndex) { mutableListOf() }.add(localRange)
                    }
                }
            }
        }

        val fullyIgnored = mutableSetOf<Int>()
        for (line in lines) {
            val spans = maskedByLine[line.index] ?: continue
            val masked = BooleanArray(line.text.length)
            for (r in spans) {
                for (k in r.first.coerceAtLeast(0)..r.last.coerceAtMost(masked.lastIndex)) {
                    masked[k] = true
                }
            }
            val anyUnmaskedContent = line.text.indices.any { idx -> !masked[idx] && isWordChar(line.text[idx]) }
            if (!anyUnmaskedContent) {
                fullyIgnored += line.index
            }
        }

        return maskedByLine to fullyIgnored
    }

    private fun matchesClauseStarterAt(joined: String, index: Int): Boolean {
        val windowEnd = (index + 24).coerceAtMost(joined.length)
        val snippet = normalizeLatin(joined.substring(index, windowEnd))
        return clauseStartersNormalized.any { snippet.startsWith(it) }
    }

    private fun matchCjkLine(
        line: OcrLine,
        maskedSpans: List<IntRange>
    ): List<IngredientMatch> {
        val text = line.text
        if (text.isBlank()) return emptyList()

        val consumed = BooleanArray(text.length)
        for (r in maskedSpans) {
            for (k in r.first.coerceAtLeast(0)..r.last.coerceAtMost(consumed.lastIndex)) consumed[k] = true
        }
        for (safe in safeCompounds) {
            var pos = text.indexOf(safe)
            while (pos >= 0) {
                for (k in pos until pos + safe.length) consumed[k] = true
                pos = text.indexOf(safe, pos + safe.length)
            }
        }

        val found = mutableListOf<IngredientMatch>()
        for (term in cjkTerms) {
            var searchFrom = 0
            while (searchFrom < text.length) {
                val pos = text.indexOf(term.text, searchFrom)
                if (pos < 0) break
                val end = pos + term.text.length
                val overlapsConsumed = (pos until end).any { consumed[it] }
                val boundaryOk = !term.exactToken || isStandaloneToken(text, pos, end)

                if (!overlapsConsumed && boundaryOk) {
                    for (k in pos until end) consumed[k] = true
                    found += IngredientMatch(
                        lineIndex = line.index,
                        matchedText = term.text,
                        english = term.en,
                        flag = term.flag,
                        note = term.note,
                        fromTranslationFallback = false,
                        box = line.box
                    )
                }
                searchFrom = pos + 1
            }
        }
        return found
    }

    private fun matchLatinDirect(
        line: OcrLine,
        maskedSpans: List<IntRange>
    ): List<IngredientMatch> {
        val raw = line.text
        if (raw.none { isLatinLetter(it) }) return emptyList()

        val chars = raw.toCharArray()
        for (r in maskedSpans) {
            for (k in r.first.coerceAtLeast(0)..r.last.coerceAtMost(chars.lastIndex)) chars[k] = ' '
        }
        val norm = normalizeLatin(String(chars))
        val consumed = BooleanArray(norm.length)

        for (safeRegex in latinSafeRegexes) {
            for (m in safeRegex.findAll(norm)) {
                for (k in m.range) consumed[k] = true
            }
        }

        val found = mutableListOf<IngredientMatch>()
        for (term in latinTerms) {
            for (m in term.regex.findAll(norm)) {
                if (m.range.any { consumed[it] }) continue
                for (k in m.range) consumed[k] = true
                val label = term.customLabel?.takeIf { it.isNotBlank() } ?: when (term.flag) {
                    FlagCategory.MEAT -> "Meat ingredient"
                    FlagCategory.FISH -> "Fish / seafood ingredient"
                    FlagCategory.CAUTION -> "Broth / gelatin / caution"
                    FlagCategory.DAIRY_EGG -> "Dairy / egg / honey"
                    FlagCategory.SAFE -> ""
                }
                found += IngredientMatch(
                    lineIndex = line.index,
                    matchedText = m.value.trim(),
                    english = label,
                    flag = term.flag,
                    note = null,
                    fromTranslationFallback = false,
                    box = line.box
                )
            }
        }
        return found
    }

    private fun matchTranslationFallback(line: OcrLine): List<IngredientMatch> {
        val en = line.translatedEn ?: return emptyList()
        val norm = normalizeLatin(en)
        val consumed = BooleanArray(norm.length)
        for (safeRegex in latinSafeRegexes) {
            for (m in safeRegex.findAll(norm)) {
                for (k in m.range) consumed[k] = true
            }
        }

        val hits = mutableListOf<IngredientMatch>()
        for (term in latinTerms) {
            for (m in term.regex.findAll(norm)) {
                if (m.range.any { consumed[it] }) continue
                for (k in m.range) consumed[k] = true
                val flag = if (term.flag == FlagCategory.DAIRY_EGG) FlagCategory.DAIRY_EGG else FlagCategory.CAUTION
                val desc = if (flag == FlagCategory.DAIRY_EGG) {
                    "Translation mentions \"${term.phrase}\" (dairy / egg / honey)"
                } else {
                    "Translation mentions \"${term.phrase}\" (double-check)"
                }
                hits += IngredientMatch(
                    lineIndex = line.index,
                    matchedText = line.text.trim(),
                    english = desc,
                    flag = flag,
                    note = en.trim(),
                    fromTranslationFallback = true,
                    box = line.box
                )
            }
        }
        return hits
    }

    private fun isStandaloneToken(text: String, start: Int, end: Int): Boolean {
        val beforeOk = start == 0 || !isWordChar(text[start - 1])
        val afterOk = end == text.length || !isWordChar(text[end])
        return beforeOk && afterOk
    }

    private fun isWordChar(ch: Char): Boolean = ch.isLetterOrDigit() || isCjkOrHangul(ch)

    private fun isLatinLetter(ch: Char): Boolean = ch.isLetter() && !isCjkOrHangul(ch)

    private fun isCjkOrHangul(ch: Char): Boolean =
        ch in '\uAC00'..'\uD7A3' ||
            ch in '\u3131'..'\u318E' ||
            ch in '\u3040'..'\u30FF' ||
            ch in '\u4E00'..'\u9FFF'

    companion object {
        private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")

        internal fun normalizeLatin(input: String): String {
            val ligatures = input.lowercase()
                .replace("œ", "oe")
                .replace("æ", "ae")
                .replace("ß", "ss")
            val decomposed = Normalizer.normalize(ligatures, Normalizer.Form.NFD)
            return combiningMarksRegex.replace(decomposed, "")
        }

        /**
         * Loads any number of per-language JSON files from assets/dictionaries/.
         * Adding a new Latin language requires only dropping a new <lang>.json file there.
         */
        fun fromJsonFiles(
            jsonStrings: List<String>,
            customEntries: List<CustomEntry> = emptyList()
        ): IngredientAnalyzer {
            val clauseStarters = mutableListOf<String>()
            val facilityMarkers = mutableListOf<String>()
            val cjkSafe = mutableListOf<String>()
            val cjkBuiltIn = mutableListOf<DictionaryTerm>()
            val latinSafe = mutableListOf<String>()
            val latinBuiltIn = mutableListOf<LatinTerm>()

            for (raw in jsonStrings) {
                val obj = JSONObject(raw)
                obj.optJSONArray("clause_starters")?.let { clauseStarters += readStringList(it) }
                obj.optJSONArray("facility_markers")?.let { facilityMarkers += readStringList(it) }

                when (obj.optString("script", "latin")) {
                    "cjk" -> {
                        obj.optJSONArray("safe_compounds")?.let { cjkSafe += readStringList(it) }
                        obj.optJSONArray("terms")?.let { cjkBuiltIn += readTerms(it) }
                    }
                    else -> {
                        obj.optJSONArray("safe_phrases")?.let { latinSafe += readStringList(it) }
                        obj.optJSONArray("meat")?.let { latinBuiltIn += buildLatinTerms(it, FlagCategory.MEAT) }
                        obj.optJSONArray("fish")?.let { latinBuiltIn += buildLatinTerms(it, FlagCategory.FISH) }
                        obj.optJSONArray("caution")?.let { latinBuiltIn += buildLatinTerms(it, FlagCategory.CAUTION) }
                        obj.optJSONArray("dairy_egg")?.let { latinBuiltIn += buildLatinTerms(it, FlagCategory.DAIRY_EGG) }
                    }
                }
            }

            // Custom entries take precedence over built-in entries of equal length
            val customCjkSafe = customEntries
                .filter { it.language.isCjk && it.category == FlagCategory.SAFE && it.word.isNotBlank() }
                .map { it.word.trim() }

            val customCjkTerms = customEntries
                .filter { it.language.isCjk && it.category != FlagCategory.SAFE && it.word.isNotBlank() }
                .map { e ->
                    DictionaryTerm(
                        text = e.word.trim(),
                        en = e.translation.trim().ifEmpty { "Custom (${e.category.label})" },
                        flag = e.category,
                        note = "Custom dictionary"
                    )
                }

            val customLatinSafe = customEntries
                .filter { !it.language.isCjk && it.category == FlagCategory.SAFE && it.word.isNotBlank() }
                .map { it.word.trim() }

            val customLatinTerms = customEntries
                .filter { !it.language.isCjk && it.category != FlagCategory.SAFE && it.word.isNotBlank() }
                .map { e ->
                    val phrase = normalizeLatin(e.word.trim())
                    LatinTerm(
                        phrase = phrase,
                        flag = e.category,
                        regex = Regex("""\b${Regex.escape(phrase)}\b"""),
                        customLabel = e.translation.trim().ifEmpty { null }
                    )
                }

            val mergedLatinSafe = (customLatinSafe + latinSafe)
                .map(::normalizeLatin)
                .distinct()
                .sortedByDescending { it.length }
                .map { phrase -> Regex("""\b${Regex.escape(phrase)}\b""") }

            val mergedLatinTerms = (customLatinTerms + latinBuiltIn)
                .distinctBy { it.phrase }
                .sortedByDescending { it.phrase.length }

            return IngredientAnalyzer(
                clauseStartersNormalized = clauseStarters.map(::normalizeLatin).distinct(),
                safeCompounds = (customCjkSafe + cjkSafe).distinct().sortedByDescending { it.length },
                facilityMarkersNormalized = facilityMarkers.map(::normalizeLatin).distinct(),
                cjkTerms = (customCjkTerms + cjkBuiltIn).sortedByDescending { it.text.length },
                latinSafeRegexes = mergedLatinSafe,
                latinTerms = mergedLatinTerms
            )
        }

        private fun readStringList(arr: JSONArray): List<String> = buildList {
            for (i in 0 until arr.length()) add(arr.getString(i))
        }

        private fun readTerms(arr: JSONArray): List<DictionaryTerm> = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    DictionaryTerm(
                        text = obj.getString("text"),
                        en = obj.getString("en"),
                        flag = FlagCategory.fromName(obj.getString("category")),
                        note = if (obj.has("note") && !obj.isNull("note")) obj.getString("note") else null,
                        exactToken = obj.optBoolean("exactToken", false)
                    )
                )
            }
        }

        private fun buildLatinTerms(arr: JSONArray, flag: FlagCategory): List<LatinTerm> = buildList {
            for (i in 0 until arr.length()) {
                val phrase = normalizeLatin(arr.getString(i))
                add(
                    LatinTerm(
                        phrase = phrase,
                        flag = flag,
                        regex = Regex("""\b${Regex.escape(phrase)}\b""")
                    )
                )
            }
        }
    }
}
