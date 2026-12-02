package com.nogogi.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nogogi.app.analyzer.AnalysisResult
import com.nogogi.app.analyzer.FlagCategory
import com.nogogi.app.analyzer.IngredientMatch
import com.nogogi.app.export.AnnotatedExporter
import com.nogogi.app.storage.ScanRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val MeatRed = Color(0xFFC62828)
private val FishBlue = Color(0xFF1565C0)
private val CautionAmber = Color(0xFFD98200)
private val DairyPurple = Color(0xFF6A1B9A)
private val SafeGreen = Color(0xFF2E7D32)
private val NeutralSlate = Color(0xFF455A64)

internal fun flagColor(flag: FlagCategory): Color = when (flag) {
    FlagCategory.MEAT -> MeatRed
    FlagCategory.FISH -> FishBlue
    FlagCategory.CAUTION -> CautionAmber
    FlagCategory.DAIRY_EGG -> DairyPurple
    FlagCategory.SAFE -> SafeGreen
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ResultScreen(
    record: ScanRecord,
    translationReady: Boolean,
    defaultVisibleCategories: Set<FlagCategory>,
    onSaveDefaultVisibleCategories: (Set<FlagCategory>) -> Unit,
    onBack: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(record.imagePath) { mutableStateOf<Bitmap?>(null) }
    var showRawText by remember { mutableStateOf(record.result.matches.isEmpty() || record.imagePath == null) }
    var isExporting by remember { mutableStateOf(false) }
    var showZoomViewer by remember { mutableStateOf(false) }
    var focusedLineIndex by remember { mutableStateOf<Int?>(null) }
    var jumpRequestId by remember { mutableIntStateOf(0) }

    // Ephemeral per-scan category visibility, initialized from global defaults on each scan
    var visibleCategories by remember(record.id, defaultVisibleCategories) {
        mutableStateOf(defaultVisibleCategories)
    }

    LaunchedEffect(record.imagePath) {
        val path = record.imagePath
        bitmap = if (path != null) {
            withContext(Dispatchers.IO) {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
            }
        } else {
            null
        }
    }

    val fullResult = record.result
    val visibleMatches = remember(fullResult, visibleCategories) {
        fullResult.matches.filter { it.flag in visibleCategories }
    }
    val filteredResult = remember(fullResult, visibleMatches) {
        fullResult.copy(
            status = visibleMatches.maxOfOrNull { it.flag } ?: FlagCategory.SAFE,
            matches = visibleMatches
        )
    }
    val noTextFound = fullResult.lines.isEmpty()

    val lineNumberMap = remember(visibleMatches) {
        visibleMatches
            .map { it.lineIndex }
            .distinct()
            .sorted()
            .withIndex()
            .associate { (idx, lineIdx) -> lineIdx to (idx + 1) }
    }
    val lineWorstFlagMap = remember(visibleMatches) {
        visibleMatches.groupBy { it.lineIndex }.mapValues { (_, list) -> list.maxOf { it.flag } }
    }
    val groupedByLine = remember(visibleMatches) {
        visibleMatches.groupBy { it.lineIndex }
    }
    val lineRequesters = remember(fullResult) {
        fullResult.lines.associate { it.index to BringIntoViewRequester() }
    }

    // Wait a frame after expanding raw text so the target line is composed, then scroll it into view
    LaunchedEffect(jumpRequestId) {
        val target = focusedLineIndex ?: return@LaunchedEffect
        if (jumpRequestId == 0) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        lineRequesters[target]?.bringIntoView()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Scan Result") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (bitmap != null) {
                            IconButton(
                                enabled = !isExporting,
                                onClick = {
                                    val src = bitmap ?: return@IconButton
                                    isExporting = true
                                    scope.launch {
                                        val saved = withContext(Dispatchers.IO) {
                                            val rendered = AnnotatedExporter.renderAnnotatedBitmap(context, src, filteredResult)
                                            val uri = AnnotatedExporter.saveToGallery(context, rendered)
                                            rendered.recycle()
                                            uri
                                        }
                                        isExporting = false
                                        Toast.makeText(
                                            context,
                                            if (saved != null) "Saved annotated scan to Gallery" else "Failed to save",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            ) {
                                Icon(Icons.Default.SaveAlt, contentDescription = "Save Annotated Image")
                            }
                            IconButton(
                                enabled = !isExporting,
                                onClick = {
                                    val src = bitmap ?: return@IconButton
                                    isExporting = true
                                    scope.launch {
                                        val rendered = withContext(Dispatchers.IO) {
                                            AnnotatedExporter.renderAnnotatedBitmap(context, src, filteredResult)
                                        }
                                        isExporting = false
                                        AnnotatedExporter.share(context, rendered)
                                        rendered.recycle()
                                    }
                                }
                            ) {
                                Icon(Icons.Default.Share, contentDescription = "Share Annotated Image")
                            }
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Scan")
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatusBanner(
                    result = filteredResult,
                    noTextFound = noTextFound,
                    durationMs = record.durationMs
                )

                if (!noTextFound) {
                    CategorySummaryRow(
                        fullResult = fullResult,
                        visibleCategories = visibleCategories,
                        onToggleCategory = { cat ->
                            visibleCategories = if (cat in visibleCategories) {
                                visibleCategories - cat
                            } else {
                                visibleCategories + cat
                            }
                        }
                    )

                    if (visibleCategories != defaultVisibleCategories) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { visibleCategories = defaultVisibleCategories }) {
                                Text("Reset", style = MaterialTheme.typography.labelMedium)
                            }
                            TextButton(
                                onClick = {
                                    onSaveDefaultVisibleCategories(visibleCategories)
                                    Toast.makeText(context, "Saved as default categories", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text(
                                    "Save as global default",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                if (!record.title.isNullOrBlank()) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.QrCode2,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = record.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (!record.sourceLabel.isNullOrBlank()) {
                                    Text(
                                        text = record.sourceLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Tappable Annotated Image Preview
                val bmp = bitmap
                if (bmp != null) {
                    val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                    val imgBmp = remember(bmp) { bmp.asImageBitmap() }

                    Card(
                        shape = RoundedCornerShape(12.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.clickable { showZoomViewer = true }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspect)
                        ) {
                            AnnotatedImageCanvas(
                                imageBitmap = imgBmp,
                                groupedByLine = groupedByLine,
                                lineNumberMap = lineNumberMap,
                                modifier = Modifier.fillMaxSize()
                            )

                            Surface(
                                color = Color(0x99000000),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.ZoomIn,
                                        contentDescription = "Zoom",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Tap to zoom",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }

                // Detected Ingredients List (tapping jumps to the matching translation line below)
                val hiddenCount = fullResult.matches.size - visibleMatches.size
                if (visibleMatches.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Detected Ingredients (${visibleMatches.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (hiddenCount > 0) "$hiddenCount hidden • Tap to jump" else "Tap to jump to line",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    visibleMatches.forEach { match ->
                        MatchCard(
                            match = match,
                            badgeNumber = lineNumberMap[match.lineIndex] ?: 0,
                            onClick = {
                                showRawText = true
                                focusedLineIndex = match.lineIndex
                                jumpRequestId++
                            }
                        )
                    }
                } else if (!noTextFound) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        val msg = if (hiddenCount > 0) {
                            "No matches in enabled categories ($hiddenCount item(s) in hidden categories). Tap a crossed-out category above to reveal them."
                        } else {
                            "No meat, fish, broth, gelatin, dairy, or eggs found in ${fullResult.lines.size} scanned line(s). Check the raw text below to confirm OCR read cleanly."
                        }
                        Text(
                            text = msg,
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF1B5E20)
                        )
                    }
                }

                // Expandable Full Text & Translation Breakdown
                if (!noTextFound) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showRawText = !showRawText }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Ingredients & Translation (${fullResult.lines.size} lines)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (!translationReady && fullResult.lines.none { it.translatedEn != null }) {
                                        Text(
                                            text = "Tip: Tap the download icon on the camera screen for offline translations",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    if (showRawText) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = "Toggle raw text"
                                )
                            }

                            if (showRawText) {
                                HorizontalDivider()
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    fullResult.lines.forEach { line ->
                                        val isIgnoredFacility = line.index in fullResult.ignoredFacilityLines
                                        val badge = lineNumberMap[line.index]
                                        val lineColor = lineWorstFlagMap[line.index]?.let(::flagColor) ?: MeatRed
                                        val isFocused = focusedLineIndex == line.index
                                        val requester = lineRequesters[line.index]

                                        val rowModifier = Modifier
                                            .fillMaxWidth()
                                            .then(if (requester != null) Modifier.bringIntoViewRequester(requester) else Modifier)
                                            .clip(RoundedCornerShape(8.dp))
                                            .then(
                                                if (isFocused) {
                                                    Modifier
                                                        .background(lineColor.copy(alpha = 0.14f))
                                                        .border(1.5.dp, lineColor, RoundedCornerShape(8.dp))
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .padding(horizontal = 8.dp, vertical = 6.dp)

                                        Column(modifier = rowModifier) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (badge != null) {
                                                    Text(
                                                        text = "#$badge ",
                                                        fontWeight = FontWeight.Bold,
                                                        color = lineColor,
                                                        style = MaterialTheme.typography.bodyMedium
                                                    )
                                                }
                                                Text(
                                                    text = line.text,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = if (isIgnoredFacility) {
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
                                                )
                                            }
                                            if (isIgnoredFacility) {
                                                Text(
                                                    text = "Ignored cross-contamination / facility notice",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else if (!line.translatedEn.isNullOrBlank()) {
                                                Text(
                                                    text = "→ ${line.translatedEn}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = if (isFocused) FontWeight.Medium else FontWeight.Normal,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full-screen pinch-to-zoom viewer
        val bmp = bitmap
        if (showZoomViewer && bmp != null) {
            BackHandler { showZoomViewer = false }
            ZoomablePhotoOverlay(
                bitmap = bmp,
                groupedByLine = groupedByLine,
                lineNumberMap = lineNumberMap,
                onDismiss = { showZoomViewer = false }
            )
        }
    }
}

@Composable
private fun AnnotatedImageCanvas(
    imageBitmap: ImageBitmap,
    groupedByLine: Map<Int, List<IngredientMatch>>,
    lineNumberMap: Map<Int, Int>,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "Scanned image",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val textPaint = android.graphics.Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = 26f
                isAntiAlias = true
                isFakeBoldText = true
                textAlign = android.graphics.Paint.Align.CENTER
            }
            for ((lineIdx, matches) in groupedByLine) {
                val box = matches.firstNotNullOfOrNull { it.box } ?: continue
                val worst = matches.maxOf { it.flag }
                val color = flagColor(worst)
                val l = box.left * size.width
                val t = box.top * size.height
                val r = box.right * size.width
                val b = box.bottom * size.height

                drawRoundRect(
                    color = color.copy(alpha = 0.24f),
                    topLeft = Offset(l, t),
                    size = Size(r - l, b - t),
                    cornerRadius = CornerRadius(6f, 6f)
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(l, t),
                    size = Size(r - l, b - t),
                    cornerRadius = CornerRadius(6f, 6f),
                    style = Stroke(width = 4f)
                )

                val num = lineNumberMap[lineIdx] ?: continue
                val badgeR = 18f
                val cx = (l + 8f).coerceIn(badgeR, size.width - badgeR)
                val cy = (t - 4f).coerceIn(badgeR, size.height - badgeR)
                drawCircle(color = color, radius = badgeR, center = Offset(cx, cy))
                val ty = cy - (textPaint.descent() + textPaint.ascent()) / 2f
                drawContext.canvas.nativeCanvas.drawText(num.toString(), cx, ty, textPaint)
            }
        }
    }
}

@Composable
private fun ZoomablePhotoOverlay(
    bitmap: Bitmap,
    groupedByLine: Map<Int, List<IngredientMatch>>,
    lineNumberMap: Map<Int, Int>,
    onDismiss: () -> Unit
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val aspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()

    // Start slightly zoomed in (1.5x) on tap so tapping immediately helps read tiny labels
    var scale by remember { mutableFloatStateOf(1.5f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 6f)
                    val maxX = (size.width * (newScale - 1f)) / 2f
                    val maxY = (size.height * (newScale - 1f)) / 2f
                    scale = newScale
                    offset = if (newScale <= 1.01f) {
                        Offset.Zero
                    } else {
                        Offset(
                            x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                            y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                        )
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        AnnotatedImageCanvas(
            imageBitmap = imageBitmap,
            groupedByLine = groupedByLine,
            lineNumberMap = lineNumberMap,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 0.7f)
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = Color(0x99000000),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.clickable {
                    scale = 1f
                    offset = Offset.Zero
                }
            ) {
                Text(
                    text = String.format("%.1fx  •  Pinch or double-tap", scale),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close zoom", tint = Color.White)
            }
        }
    }
}

@Composable
private fun CategorySummaryRow(
    fullResult: AnalysisResult,
    visibleCategories: Set<FlagCategory>,
    onToggleCategory: (FlagCategory) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CategoryChip(
            label = "Meat",
            count = fullResult.meatCount,
            enabled = FlagCategory.MEAT in visibleCategories,
            activeColor = MeatRed,
            onClick = { onToggleCategory(FlagCategory.MEAT) },
            modifier = Modifier.weight(1f)
        )
        CategoryChip(
            label = "Fish",
            count = fullResult.fishCount,
            enabled = FlagCategory.FISH in visibleCategories,
            activeColor = FishBlue,
            onClick = { onToggleCategory(FlagCategory.FISH) },
            modifier = Modifier.weight(1f)
        )
        CategoryChip(
            label = "Caution",
            count = fullResult.cautionCount,
            enabled = FlagCategory.CAUTION in visibleCategories,
            activeColor = CautionAmber,
            onClick = { onToggleCategory(FlagCategory.CAUTION) },
            modifier = Modifier.weight(1f)
        )
        CategoryChip(
            label = "Dairy",
            count = fullResult.dairyEggCount,
            enabled = FlagCategory.DAIRY_EGG in visibleCategories,
            activeColor = DairyPurple,
            onClick = { onToggleCategory(FlagCategory.DAIRY_EGG) },
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Distinct 3-state visual language:
 * 1) Enabled & detected: solid category color fill + bold white label with count.
 * 2) Enabled & undetected: light gray fill + green checkmark + dark label.
 * 3) Disabled (hidden): subtle outlined transparent surface + VisibilityOff icon + strikethrough label.
 */
@Composable
private fun CategoryChip(
    label: String,
    count: Int,
    enabled: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val detected = count > 0
    val bg = when {
        !enabled -> Color.Transparent
        detected -> activeColor
        else -> Color(0xFFF1F3F4)
    }
    val fg = when {
        !enabled -> Color(0xFF9AA0A6)
        detected -> Color.White
        else -> Color(0xFF3C4043)
    }
    val borderMod = if (!enabled) {
        Modifier.border(
            width = 1.dp,
            color = if (detected) activeColor.copy(alpha = 0.45f) else Color(0xFFDADCE0),
            shape = RoundedCornerShape(10.dp)
        )
    } else {
        Modifier
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .then(borderMod)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                !enabled -> {
                    Icon(
                        Icons.Default.VisibilityOff,
                        contentDescription = "Hidden",
                        tint = if (detected) activeColor.copy(alpha = 0.65f) else Color(0xFF9AA0A6),
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                }
                !detected -> {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "None detected",
                        tint = SafeGreen,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                }
            }
            Text(
                text = if (detected) "$label ($count)" else label,
                color = fg,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (enabled && detected) FontWeight.Bold else FontWeight.Medium,
                textDecoration = if (!enabled) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatusBanner(
    result: AnalysisResult,
    noTextFound: Boolean,
    durationMs: Long
) {
    val bgColor = when {
        noTextFound -> NeutralSlate
        result.meatCount > 0 -> MeatRed
        result.fishCount > 0 -> FishBlue
        result.cautionCount > 0 -> CautionAmber
        else -> SafeGreen
    }
    val icon = when {
        noTextFound -> Icons.AutoMirrored.Filled.HelpOutline
        result.meatCount > 0 || result.fishCount > 0 -> Icons.Default.Cancel
        result.cautionCount > 0 -> Icons.Default.Warning
        else -> Icons.Default.CheckCircle
    }
    val title = when {
        noTextFound -> "No text detected"
        result.meatCount > 0 && result.fishCount > 0 -> "Contains Meat & Fish"
        result.meatCount > 0 -> "Contains Meat"
        result.fishCount > 0 -> "Contains Fish / Seafood"
        result.cautionCount > 0 -> "Caution (Broth / Ambiguous)"
        result.dairyEggCount > 0 -> "Vegetarian (contains dairy / eggs)"
        else -> "Vegetarian & Vegan"
    }
    val subtitle = when {
        noTextFound -> "Try moving closer, improving light, or cropping tightly around the text."
        result.isVeganSafe -> "No meat, fish, broth, gelatin, dairy, or eggs detected"
        result.isVegetarianSafe -> "No meat, fish, or broth; dairy/eggs/honey highlighted in purple"
        else -> buildList {
            if (result.meatCount > 0) add("${result.meatCount} meat")
            if (result.fishCount > 0) add("${result.fishCount} fish")
            if (result.cautionCount > 0) add("${result.cautionCount} caution")
            if (result.dairyEggCount > 0) add("${result.dairyEggCount} dairy/egg")
        }.joinToString(" • ")
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.92f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (durationMs > 0) {
                Text(
                    text = String.format("%.1fs", durationMs / 1000f),
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun MatchCard(
    match: IngredientMatch,
    badgeNumber: Int,
    onClick: () -> Unit
) {
    val accent = flagColor(match.flag)

    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.09f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .background(accent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeNumber.toString(),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = match.matchedText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(color = accent, shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = match.flag.label,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = match.english,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!match.note.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = match.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
