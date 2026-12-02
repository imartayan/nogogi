package com.nogogi.app.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.nogogi.app.R
import com.nogogi.app.analyzer.AnalysisResult
import com.nogogi.app.analyzer.FlagCategory
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

object AnnotatedExporter {

    private val meatColor = Color.parseColor("#C62828")
    private val fishColor = Color.parseColor("#1565C0")
    private val cautionColor = Color.parseColor("#D98200")
    private val dairyEggColor = Color.parseColor("#6A1B9A")
    private val safeColor = Color.parseColor("#2E7D32")

    private fun colorFor(flag: FlagCategory): Int = when (flag) {
        FlagCategory.MEAT -> meatColor
        FlagCategory.FISH -> fishColor
        FlagCategory.CAUTION -> cautionColor
        FlagCategory.DAIRY_EGG -> dairyEggColor
        FlagCategory.SAFE -> safeColor
    }

    fun renderAnnotatedBitmap(context: Context, source: Bitmap, result: AnalysisResult): Bitmap {
        val targetW = source.width.coerceIn(1080, 1800)
        val scale = targetW.toFloat() / source.width.coerceAtLeast(1)
        val imgH = (source.height * scale).roundToInt()

        val scaledPhoto = if (scale != 1f) {
            Bitmap.createScaledBitmap(source, targetW, imgH, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        val flaggedLines = result.matches
            .groupBy { it.lineIndex }
            .entries
            .sortedBy { it.key }
            .mapIndexed { idx, entry -> Triple(idx + 1, entry.key, entry.value) }

        val densityScale = targetW / 1080f
        val pad = (28f * densityScale)
        val headerH = (76f * densityScale)
        val rowH = (44f * densityScale)
        val footerBodyH = if (flaggedLines.isEmpty()) {
            (60f * densityScale)
        } else {
            val totalRows = result.matches.size.coerceAtMost(14)
            (totalRows * rowH) + (24f * densityScale)
        }
        val footerH = (headerH + footerBodyH + pad).roundToInt()

        val out = Bitmap.createBitmap(targetW, imgH + footerH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(scaledPhoto, 0f, 0f, null)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f * densityScale
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 22f * densityScale
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        val lineNumberMap = mutableMapOf<Int, Int>()
        for ((badgeNum, lineIdx, lineMatches) in flaggedLines) {
            lineNumberMap[lineIdx] = badgeNum
            val box = lineMatches.firstNotNullOfOrNull { it.box } ?: continue
            val worst = lineMatches.maxOf { it.flag }
            val color = colorFor(worst)

            val rect = RectF(
                (box.left * targetW - 4f * densityScale).coerceAtLeast(0f),
                (box.top * imgH - 4f * densityScale).coerceAtLeast(0f),
                (box.right * targetW + 4f * densityScale).coerceAtMost(targetW.toFloat()),
                (box.bottom * imgH + 4f * densityScale).coerceAtMost(imgH.toFloat())
            )
            fillPaint.color = Color.argb(60, Color.red(color), Color.green(color), Color.blue(color))
            strokePaint.color = color
            canvas.drawRoundRect(rect, 8f * densityScale, 8f * densityScale, fillPaint)
            canvas.drawRoundRect(rect, 8f * densityScale, 8f * densityScale, strokePaint)

            val r = 16f * densityScale
            val cx = (rect.left + r * 0.4f).coerceIn(r, targetW - r)
            val cy = (rect.top - r * 0.2f).coerceIn(r, imgH - r)
            badgeBgPaint.color = color
            canvas.drawCircle(cx, cy, r, badgeBgPaint)
            val textY = cy - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(badgeNum.toString(), cx, textY, badgeTextPaint)
        }

        val bannerColor = when {
            result.meatCount > 0 -> meatColor
            result.fishCount > 0 -> fishColor
            result.cautionCount > 0 -> cautionColor
            else -> safeColor
        }
        val appName = context.getString(R.string.app_name)
        val detectedParts = buildList {
            if (result.meatCount > 0) add("Meat")
            if (result.fishCount > 0) add("Fish")
            if (result.cautionCount > 0) add("Caution")
            if (result.dairyEggCount > 0) add("Dairy/Eggs")
        }
        val bannerTitle = when {
            detectedParts.isEmpty() -> "$appName  •  Vegan & Vegetarian"
            result.isVegetarianSafe -> "$appName  •  Vegetarian (contains Dairy/Eggs)"
            else -> "$appName  •  Contains: ${detectedParts.joinToString(", ")}"
        }
        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bannerColor }
        canvas.drawRect(0f, imgH.toFloat(), targetW.toFloat(), imgH + headerH, bannerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 28f * densityScale
            typeface = Typeface.DEFAULT_BOLD
        }
        val titleY = imgH + headerH / 2f - (titlePaint.descent() + titlePaint.ascent()) / 2f
        canvas.drawText(bannerTitle, pad, titleY, titlePaint)

        val itemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#212121")
            textSize = 26f * densityScale
        }
        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 23f * densityScale
            typeface = Typeface.DEFAULT_BOLD
        }

        var cursorY = imgH + headerH + 40f * densityScale
        if (result.matches.isEmpty()) {
            canvas.drawText("No meat, fish, broth, gelatin, dairy, or eggs detected.", pad, cursorY, itemPaint)
        } else {
            val shown = result.matches.take(14)
            for (m in shown) {
                val num = lineNumberMap[m.lineIndex] ?: 0
                val tag = when (m.flag) {
                    FlagCategory.MEAT -> "[MEAT]"
                    FlagCategory.FISH -> "[FISH]"
                    FlagCategory.CAUTION -> "[CAUTION]"
                    FlagCategory.DAIRY_EGG -> "[DAIRY/EGG]"
                    FlagCategory.SAFE -> "[OK]"
                }
                tagPaint.color = colorFor(m.flag)
                val prefix = "#$num $tag "
                canvas.drawText(prefix, pad, cursorY, tagPaint)
                val prefixW = tagPaint.measureText(prefix)
                val desc = "${m.matchedText} → ${m.english}"
                val maxChars = max(12, ((targetW - pad * 2 - prefixW) / (15f * densityScale)).roundToInt())
                val clipped = if (desc.length > maxChars) desc.take(maxChars - 1) + "…" else desc
                canvas.drawText(clipped, pad + prefixW, cursorY, itemPaint)
                cursorY += rowH
            }
        }

        if (scaledPhoto !== source) scaledPhoto.recycle()
        return out
    }

    fun saveToGallery(context: Context, annotated: Bitmap): Uri? {
        val appName = context.getString(R.string.app_name)
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val filename = "${appName}_$ts.jpg"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$appName")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { out ->
            annotated.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri
    }

    fun share(context: Context, annotated: Bitmap) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val appName = context.getString(R.string.app_name)
        val file = File(exportDir, "${appName}_scan_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { out ->
            annotated.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share annotated scan"))
    }
}
