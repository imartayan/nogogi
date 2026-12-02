package com.nogogi.app.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.nogogi.app.analyzer.AnalysisResult
import com.nogogi.app.analyzer.CustomEntry
import com.nogogi.app.analyzer.IngredientAnalyzer
import com.nogogi.app.analyzer.NormalizedBox
import com.nogogi.app.analyzer.OcrLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

enum class ScanLanguage(
    val code: String,
    val displayName: String,
    val pillLabel: String,
    val mlKitLang: String
) {
    KOREAN("ko", "Korean", "KR→EN", TranslateLanguage.KOREAN),
    JAPANESE("ja", "Japanese", "JP→EN", TranslateLanguage.JAPANESE);

    companion object {
        fun fromCode(code: String?): ScanLanguage =
            entries.firstOrNull { it.code == code } ?: KOREAN
    }
}

class ScanPipeline(context: Context) {

    private val appContext = context.applicationContext

    private val builtInDictionaryJsons: List<String> by lazy {
        val dir = "dictionaries"
        appContext.assets.list(dir)
            .orEmpty()
            .filter { it.endsWith(".json") }
            .sorted()
            .map { name ->
                appContext.assets.open("$dir/$name").bufferedReader().use { it.readText() }
            }
    }

    @Volatile
    private var customEntries: List<CustomEntry> = emptyList()

    @Volatile
    private var cachedAnalyzer: IngredientAnalyzer? = null

    private fun currentAnalyzer(): IngredientAnalyzer {
        return cachedAnalyzer ?: synchronized(this) {
            cachedAnalyzer ?: IngredientAnalyzer.fromJsonFiles(builtInDictionaryJsons, customEntries).also {
                cachedAnalyzer = it
            }
        }
    }

    fun setCustomEntries(entries: List<CustomEntry>) {
        synchronized(this) {
            customEntries = entries
            cachedAnalyzer = null
        }
    }

    private val koRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    private val jaRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    private val koTranslator: Translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.KOREAN)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build()
        )
    }

    private val jaTranslator: Translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.JAPANESE)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build()
        )
    }

    suspend fun isTranslationModelDownloaded(language: ScanLanguage): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val model = TranslateRemoteModel.Builder(language.mlKitLang).build()
            RemoteModelManager.getInstance().isModelDownloaded(model).await()
        }.getOrDefault(false)
    }

    suspend fun downloadTranslationModel(language: ScanLanguage) = withContext(Dispatchers.IO) {
        val conditions = DownloadConditions.Builder().build()
        translatorFor(language).downloadModelIfNeeded(conditions).await()
    }

    suspend fun scanBitmap(
        bitmap: Bitmap,
        language: ScanLanguage = ScanLanguage.KOREAN
    ): AnalysisResult = withContext(Dispatchers.Default) {
        val recognizer = when (language) {
            ScanLanguage.KOREAN -> koRecognizer
            ScanLanguage.JAPANESE -> jaRecognizer
        }
        val image = InputImage.fromBitmap(bitmap, 0)
        val visionText = recognizer.process(image).await()

        val w = bitmap.width.toFloat().coerceAtLeast(1f)
        val h = bitmap.height.toFloat().coerceAtLeast(1f)

        val rawLines = mutableListOf<OcrLine>()
        var idx = 0
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val text = line.text.trim()
                if (text.isEmpty()) continue
                val box = line.boundingBox?.let { r ->
                    NormalizedBox(
                        left = (r.left / w).coerceIn(0f, 1f),
                        top = (r.top / h).coerceIn(0f, 1f),
                        right = (r.right / w).coerceIn(0f, 1f),
                        bottom = (r.bottom / h).coerceIn(0f, 1f)
                    )
                }
                rawLines += OcrLine(index = idx++, text = text, box = box)
            }
        }

        analyzeLines(rawLines)
    }

    suspend fun analyzeRawText(rawLines: List<String>): AnalysisResult =
        withContext(Dispatchers.Default) {
            val ocrLines = rawLines
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapIndexed { idx, text -> OcrLine(index = idx, text = text, box = null) }
            analyzeLines(ocrLines)
        }

    private suspend fun analyzeLines(rawLines: List<OcrLine>): AnalysisResult {
        val hasKo = rawLines.any { containsHangul(it.text) }
        val hasJa = rawLines.any { containsJapanese(it.text) }
        val koReady = hasKo && isTranslationModelDownloaded(ScanLanguage.KOREAN)
        val jaReady = hasJa && isTranslationModelDownloaded(ScanLanguage.JAPANESE)

        val translatedLines = if (koReady || jaReady) {
            rawLines.map { line ->
                val translator = when {
                    koReady && containsHangul(line.text) -> koTranslator
                    jaReady && containsJapanese(line.text) -> jaTranslator
                    else -> null
                }
                if (translator != null) {
                    val en = runCatching { translator.translate(line.text).await() }.getOrNull()
                    line.copy(translatedEn = en)
                } else {
                    line
                }
            }
        } else {
            rawLines
        }
        return currentAnalyzer().analyze(translatedLines)
    }

    private fun translatorFor(language: ScanLanguage): Translator = when (language) {
        ScanLanguage.KOREAN -> koTranslator
        ScanLanguage.JAPANESE -> jaTranslator
    }

    private fun containsHangul(text: String): Boolean =
        text.any { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E' }

    private fun containsJapanese(text: String): Boolean =
        text.any { it in '\u3040'..'\u30FF' || it in '\u4E00'..'\u9FFF' }

    fun close() {
        runCatching { koRecognizer.close() }
        runCatching { jaRecognizer.close() }
        runCatching { koTranslator.close() }
        runCatching { jaTranslator.close() }
    }

    companion object {
        fun loadOrientedBitmap(context: Context, uri: Uri, maxSide: Int = 1800): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxSide)
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null

            val orientation = context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            return applyOrientation(raw, orientation)
        }

        fun loadOrientedBitmap(file: File, maxSide: Int = 1800): Bitmap? {
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxSide)
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            val orientation = ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            return applyOrientation(raw, orientation)
        }

        fun cropBitmap(source: Bitmap, box: NormalizedBox): Bitmap {
            val left = (box.left.coerceIn(0f, 1f) * source.width).roundToInt()
            val top = (box.top.coerceIn(0f, 1f) * source.height).roundToInt()
            val right = (box.right.coerceIn(0f, 1f) * source.width).roundToInt()
            val bottom = (box.bottom.coerceIn(0f, 1f) * source.height).roundToInt()
            val width = (right - left).coerceAtLeast(1).coerceAtMost(source.width - left)
            val height = (bottom - top).coerceAtLeast(1).coerceAtMost(source.height - top)
            return Bitmap.createBitmap(source, left, top, width, height)
        }

        private fun computeSampleSize(w: Int, h: Int, maxSide: Int): Int {
            var sample = 1
            val longest = max(w, h)
            while (longest / (sample * 2) >= maxSide) {
                sample *= 2
            }
            return sample
        }

        private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                else -> return bitmap
            }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            return rotated
        }
    }
}
