package com.nogogi.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.nogogi.app.analyzer.CustomEntry
import com.nogogi.app.analyzer.FlagCategory
import com.nogogi.app.barcode.BarcodeLookupClient
import com.nogogi.app.barcode.BarcodeLookupResult
import com.nogogi.app.ocr.ScanLanguage
import com.nogogi.app.ocr.ScanPipeline
import com.nogogi.app.storage.CustomDictionaryStore
import com.nogogi.app.storage.ScanHistoryStore
import com.nogogi.app.storage.ScanRecord
import com.nogogi.app.ui.BarcodeScreen
import com.nogogi.app.ui.CaptureScreen
import com.nogogi.app.ui.CustomDictionaryScreen
import com.nogogi.app.ui.HistoryScreen
import com.nogogi.app.ui.ResultScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Screen {
    data object Capture : Screen
    data object Barcode : Screen
    data class Result(val record: ScanRecord, val returnToHistory: Boolean) : Screen
    data object History : Screen
    data object CustomDictionary : Screen
}

class MainActivity : ComponentActivity() {

    private lateinit var pipeline: ScanPipeline
    private lateinit var historyStore: ScanHistoryStore
    private lateinit var customDictStore: CustomDictionaryStore
    private val pendingSharedUri = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        pipeline = ScanPipeline(this)
        historyStore = ScanHistoryStore(this)
        customDictStore = CustomDictionaryStore(this)
        pendingSharedUri.value = extractSharedImageUri(intent)
        val prefs = getSharedPreferences("nogogi_prefs", Context.MODE_PRIVATE)

        setContent {
            val colors = lightColorScheme(
                primary = Color(0xFF1B5E20),
                secondary = Color(0xFF388E3C)
            )
            MaterialTheme(colorScheme = colors) {
                val scope = rememberCoroutineScope()
                var screen by remember { mutableStateOf<Screen>(Screen.Capture) }
                var history by remember { mutableStateOf<List<ScanRecord>>(emptyList()) }
                var customEntries by remember { mutableStateOf<List<CustomEntry>>(emptyList()) }
                var customSortOrder by remember { mutableStateOf(customDictStore.sortOrder()) }
                var defaultCustomLang by remember { mutableStateOf(customDictStore.lastLanguage()) }
                var defaultCustomCat by remember { mutableStateOf(customDictStore.lastCategory()) }
                var isScanning by remember { mutableStateOf(false) }
                var translationReady by remember { mutableStateOf(false) }
                var isDownloadingTranslation by remember { mutableStateOf(false) }

                var scanLanguage by remember {
                    mutableStateOf(ScanLanguage.fromCode(prefs.getString("scan_language", "ko")))
                }
                var defaultVisibleCategories by remember {
                    val saved = prefs.getStringSet("default_visible_categories", null)
                    val initial = if (saved == null) {
                        setOf(FlagCategory.MEAT, FlagCategory.FISH, FlagCategory.CAUTION, FlagCategory.DAIRY_EGG)
                    } else {
                        saved.mapNotNull { name ->
                            FlagCategory.fromName(name).takeIf { it != FlagCategory.SAFE }
                        }.toSet()
                    }
                    mutableStateOf(initial)
                }
                fun saveDefaultVisibleCategories(categories: Set<FlagCategory>) {
                    defaultVisibleCategories = categories
                    prefs.edit()
                        .putStringSet("default_visible_categories", categories.map { it.name }.toSet())
                        .apply()
                }
                var mfdsApiKey by remember { mutableStateOf(prefs.getString("mfds_api_key", "") ?: "") }
                var isLookingUpBarcode by remember { mutableStateOf(false) }
                var barcodeError by remember { mutableStateOf<String?>(null) }

                fun scanBitmapNow(bitmap: Bitmap) {
                    if (isScanning) return
                    isScanning = true
                    scope.launch {
                        val start = SystemClock.elapsedRealtime()
                        val outcome = runCatching {
                            val result = pipeline.scanBitmap(
                                bitmap = bitmap,
                                language = scanLanguage
                            )
                            val elapsed = SystemClock.elapsedRealtime() - start
                            withContext(Dispatchers.IO) {
                                historyStore.save(bitmap, result, elapsed)
                            }
                        }
                        isScanning = false
                        outcome.onSuccess { record ->
                            history = listOf(record) + history
                            screen = Screen.Result(record, returnToHistory = false)
                        }.onFailure { err ->
                            Toast.makeText(
                                this@MainActivity,
                                "Scan failed: ${err.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }

                LaunchedEffect(Unit) {
                    history = withContext(Dispatchers.IO) { historyStore.loadAll() }
                    val loadedCustom = withContext(Dispatchers.IO) { customDictStore.loadAll() }
                    customEntries = loadedCustom
                    pipeline.setCustomEntries(loadedCustom)
                }

                LaunchedEffect(scanLanguage) {
                    translationReady = pipeline.isTranslationModelDownloaded(scanLanguage)
                }

                // Automatically scan any image shared from another app via Android Share Sheet
                val sharedUri = pendingSharedUri.value
                LaunchedEffect(sharedUri) {
                    if (sharedUri != null) {
                        pendingSharedUri.value = null
                        screen = Screen.Capture
                        val bmp = withContext(Dispatchers.IO) {
                            ScanPipeline.loadOrientedBitmap(this@MainActivity, sharedUri)
                        }
                        if (bmp != null) {
                            scanBitmapNow(bmp)
                        } else {
                            Toast.makeText(
                                this@MainActivity,
                                "Could not open shared image",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }

                when (val current = screen) {
                    Screen.Capture -> {
                        CaptureScreen(
                            isScanning = isScanning,
                            historyCount = history.size,
                            customEntryCount = customEntries.size,
                            scanLanguage = scanLanguage,
                            translationReady = translationReady,
                            isDownloadingTranslation = isDownloadingTranslation,
                            defaultVisibleCategories = defaultVisibleCategories,
                            mfdsApiKey = mfdsApiKey,
                            onSetScanLanguage = { lang ->
                                scanLanguage = lang
                                prefs.edit().putString("scan_language", lang.code).apply()
                            },
                            onSetDefaultVisibleCategories = ::saveDefaultVisibleCategories,
                            onSetMfdsApiKey = { key ->
                                mfdsApiKey = key
                                prefs.edit().putString("mfds_api_key", key).apply()
                            },
                            onDownloadTranslation = {
                                if (isDownloadingTranslation) return@CaptureScreen
                                isDownloadingTranslation = true
                                val targetLang = scanLanguage
                                scope.launch {
                                    val ok = runCatching { pipeline.downloadTranslationModel(targetLang) }.isSuccess
                                    isDownloadingTranslation = false
                                    translationReady = pipeline.isTranslationModelDownloaded(scanLanguage)
                                    Toast.makeText(
                                        this@MainActivity,
                                        if (ok && translationReady) {
                                            "Offline ${targetLang.pillLabel} translation ready!"
                                        } else {
                                            "Download failed — check internet connection"
                                        },
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onOpenHistory = { screen = Screen.History },
                            onOpenCustomDictionary = { screen = Screen.CustomDictionary },
                            onOpenBarcodeScanner = {
                                barcodeError = null
                                screen = Screen.Barcode
                            },
                            onScanBitmap = { bitmap -> scanBitmapNow(bitmap) }
                        )
                    }

                    Screen.Barcode -> {
                        BackHandler { screen = Screen.Capture }
                        BarcodeScreen(
                            isLookingUp = isLookingUpBarcode,
                            errorMessage = barcodeError,
                            hasMfdsKey = mfdsApiKey.isNotBlank(),
                            onClearError = { barcodeError = null },
                            onBackToOcr = {
                                barcodeError = null
                                screen = Screen.Capture
                            },
                            onLookupBarcode = { code ->
                                if (isLookingUpBarcode) return@BarcodeScreen
                                isLookingUpBarcode = true
                                barcodeError = null
                                scope.launch {
                                    val start = SystemClock.elapsedRealtime()
                                    when (val res = BarcodeLookupClient.lookup(code, mfdsApiKey)) {
                                        is BarcodeLookupResult.Found -> {
                                            val p = res.product
                                            val rawLines = buildList {
                                                if (!p.ingredientsText.isNullOrBlank()) {
                                                    // Split dense comma lists into readable chunks (~4 items per line)
                                                    val parts = p.ingredientsText.split(Regex("[,\\n]+"))
                                                        .map { it.trim() }
                                                        .filter { it.isNotEmpty() }
                                                    parts.chunked(4).forEach { chunk ->
                                                        add(chunk.joinToString(", "))
                                                    }
                                                } else {
                                                    add(p.productName)
                                                }
                                            }
                                            val analysis = pipeline.analyzeRawText(rawLines)
                                            val elapsed = SystemClock.elapsedRealtime() - start
                                            val sourceNote = buildString {
                                                append("${p.source} • ${p.barcode}")
                                                if (!p.brand.isNullOrBlank()) append(" • ${p.brand}")
                                                if (p.ingredientsText.isNullOrBlank()) {
                                                    append(" (no ingredient list — checked name only)")
                                                }
                                            }
                                            val record = withContext(Dispatchers.IO) {
                                                historyStore.save(
                                                    bitmap = null,
                                                    result = analysis,
                                                    durationMs = elapsed,
                                                    title = p.productName,
                                                    sourceLabel = sourceNote
                                                )
                                            }
                                            isLookingUpBarcode = false
                                            history = listOf(record) + history
                                            screen = Screen.Result(record, returnToHistory = false)
                                        }
                                        is BarcodeLookupResult.NotFound -> {
                                            isLookingUpBarcode = false
                                            barcodeError = res.message
                                        }
                                        is BarcodeLookupResult.Error -> {
                                            isLookingUpBarcode = false
                                            barcodeError = res.message
                                        }
                                    }
                                }
                            }
                        )
                    }

                    is Screen.Result -> {
                        BackHandler {
                            screen = if (current.returnToHistory) Screen.History else Screen.Capture
                        }
                        ResultScreen(
                            record = current.record,
                            translationReady = translationReady,
                            defaultVisibleCategories = defaultVisibleCategories,
                            onSaveDefaultVisibleCategories = ::saveDefaultVisibleCategories,
                            onBack = {
                                screen = if (current.returnToHistory) Screen.History else Screen.Capture
                            },
                            onDelete = {
                                val id = current.record.id
                                scope.launch {
                                    withContext(Dispatchers.IO) { historyStore.delete(id) }
                                    history = history.filterNot { it.id == id }
                                    screen = if (current.returnToHistory) Screen.History else Screen.Capture
                                }
                            }
                        )
                    }

                    Screen.History -> {
                        BackHandler { screen = Screen.Capture }
                        HistoryScreen(
                            records = history,
                            onBack = { screen = Screen.Capture },
                            onSelect = { record ->
                                screen = Screen.Result(record, returnToHistory = true)
                            },
                            onDeleteOne = { id ->
                                scope.launch {
                                    withContext(Dispatchers.IO) { historyStore.delete(id) }
                                    history = history.filterNot { it.id == id }
                                }
                            },
                            onClearAll = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { historyStore.clearAll() }
                                    history = emptyList()
                                }
                            }
                        )
                    }

                    Screen.CustomDictionary -> {
                        BackHandler { screen = Screen.Capture }
                        CustomDictionaryScreen(
                            entries = customEntries,
                            sortOrder = customSortOrder,
                            defaultLanguage = defaultCustomLang,
                            defaultCategory = defaultCustomCat,
                            onBack = { screen = Screen.Capture },
                            onSetSortOrder = { order ->
                                customSortOrder = order
                                customDictStore.setSortOrder(order)
                            },
                            onSaveEntry = { entry, isNew ->
                                if (isNew) {
                                    defaultCustomLang = entry.language
                                    defaultCustomCat = entry.category
                                    customDictStore.rememberDefaults(entry.language, entry.category)
                                }
                                scope.launch {
                                    val updated = withContext(Dispatchers.IO) { customDictStore.upsert(entry) }
                                    customEntries = updated
                                    pipeline.setCustomEntries(updated)
                                }
                            },
                            onDeleteEntry = { id ->
                                scope.launch {
                                    val updated = withContext(Dispatchers.IO) { customDictStore.delete(id) }
                                    customEntries = updated
                                    pipeline.setCustomEntries(updated)
                                }
                            },
                            onExportJson = { customDictStore.exportJson() },
                            onImportJson = { jsonText ->
                                val (updated, count) = customDictStore.importJson(jsonText)
                                customEntries = updated
                                pipeline.setCustomEntries(updated)
                                count
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharedImageUri(intent)?.let { pendingSharedUri.value = it }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedImageUri(intent: Intent?): Uri? {
        if (intent?.action != Intent.ACTION_SEND) return null
        if (intent.type?.startsWith("image/") != true) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::pipeline.isInitialized) pipeline.close()
    }
}
