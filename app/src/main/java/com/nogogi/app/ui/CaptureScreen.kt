package com.nogogi.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nogogi.app.R
import com.nogogi.app.analyzer.FlagCategory
import com.nogogi.app.analyzer.NormalizedBox
import com.nogogi.app.ocr.ScanLanguage
import com.nogogi.app.ocr.ScanPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot

@Composable
fun CaptureScreen(
    isScanning: Boolean,
    historyCount: Int,
    customEntryCount: Int,
    scanLanguage: ScanLanguage,
    translationReady: Boolean,
    isDownloadingTranslation: Boolean,
    defaultVisibleCategories: Set<FlagCategory>,
    mfdsApiKey: String,
    onSetScanLanguage: (ScanLanguage) -> Unit,
    onSetDefaultVisibleCategories: (Set<FlagCategory>) -> Unit,
    onSetMfdsApiKey: (String) -> Unit,
    onDownloadTranslation: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenCustomDictionary: () -> Unit,
    onOpenBarcodeScanner: () -> Unit,
    onScanBitmap: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var pendingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    ScanPipeline.loadOrientedBitmap(context, uri)
                }
                if (bmp != null) {
                    pendingBitmap = bmp
                } else {
                    Toast.makeText(context, "Could not load selected image", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val currentBitmap = pendingBitmap
        if (currentBitmap != null) {
            CropReviewOverlay(
                bitmap = currentBitmap,
                isScanning = isScanning,
                onCancel = { pendingBitmap = null },
                onConfirmScan = { cropBox ->
                    val cropped = ScanPipeline.cropBitmap(currentBitmap, cropBox)
                    onScanBitmap(cropped)
                }
            )
        } else {
            CameraViewfinder(
                hasCameraPermission = hasCameraPermission,
                historyCount = historyCount,
                scanLanguage = scanLanguage,
                translationReady = translationReady,
                isDownloadingTranslation = isDownloadingTranslation,
                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onToggleLanguage = {
                    val next = if (scanLanguage == ScanLanguage.KOREAN) {
                        ScanLanguage.JAPANESE
                    } else {
                        ScanLanguage.KOREAN
                    }
                    onSetScanLanguage(next)
                },
                onDownloadTranslation = onDownloadTranslation,
                onOpenSettings = { showSettings = true },
                onOpenHistory = onOpenHistory,
                onOpenBarcodeScanner = onOpenBarcodeScanner,
                onPickGallery = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onPhotoCaptured = { bmp -> pendingBitmap = bmp }
            )
        }

        if (isScanning) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Reading ${scanLanguage.displayName} text…",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            customEntryCount = customEntryCount,
            defaultVisibleCategories = defaultVisibleCategories,
            mfdsApiKey = mfdsApiKey,
            onSetDefaultVisibleCategories = onSetDefaultVisibleCategories,
            onSetMfdsApiKey = onSetMfdsApiKey,
            onOpenCustomDictionary = {
                showSettings = false
                onOpenCustomDictionary()
            },
            onDismiss = { showSettings = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsDialog(
    customEntryCount: Int,
    defaultVisibleCategories: Set<FlagCategory>,
    mfdsApiKey: String,
    onSetDefaultVisibleCategories: (Set<FlagCategory>) -> Unit,
    onSetMfdsApiKey: (String) -> Unit,
    onOpenCustomDictionary: () -> Unit,
    onDismiss: () -> Unit
) {
    var keyDraft by remember(mfdsApiKey) { mutableStateOf(mfdsApiKey) }
    val allToggleable = listOf(
        FlagCategory.MEAT to "Meat",
        FlagCategory.FISH to "Fish",
        FlagCategory.CAUTION to "Caution",
        FlagCategory.DAIRY_EGG to "Dairy"
    )

    AlertDialog(
        onDismissRequest = {
            onSetMfdsApiKey(keyDraft.trim())
            onDismiss()
        },
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSetMfdsApiKey(keyDraft.trim())
                            onOpenCustomDictionary()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Book,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Custom Dictionary",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (customEntryCount == 0) {
                                    "Add your own words or import JSON"
                                } else {
                                    "$customEntryCount custom word(s)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider()

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Default Visible Categories",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        allToggleable.forEach { (cat, label) ->
                            val selected = cat in defaultVisibleCategories
                            val color = flagColor(cat)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val updated = if (selected) {
                                        defaultVisibleCategories - cat
                                    } else {
                                        defaultVisibleCategories + cat
                                    }
                                    onSetDefaultVisibleCategories(updated)
                                },
                                label = {
                                    Text(
                                        text = label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                } else {
                                    null
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = color,
                                    selectedLabelColor = Color.White,
                                    selectedLeadingIconColor = Color.White
                                )
                            )
                        }
                    }
                    Text(
                        text = "Applies to every scan by default. You can still toggle categories temporarily on any result screen.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider()

                Text(
                    "Barcode Lookup (Online)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    label = { Text("Food Safety Korea API Key") },
                    placeholder = { Text("Optional (free at foodsafetykorea.go.kr)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Uses Food Safety Korea when set, and falls back to Open Food Facts. English, French, German, and Spanish labels are recognized automatically alongside Korean and Japanese.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSetMfdsApiKey(keyDraft.trim())
                    onDismiss()
                }
            ) {
                Text("Done")
            }
        }
    )
}

@Composable
private fun CameraViewfinder(
    hasCameraPermission: Boolean,
    historyCount: Int,
    scanLanguage: ScanLanguage,
    translationReady: Boolean,
    isDownloadingTranslation: Boolean,
    onRequestPermission: () -> Unit,
    onToggleLanguage: () -> Unit,
    onDownloadTranslation: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenBarcodeScanner: () -> Unit,
    onPickGallery: () -> Unit,
    onPhotoCaptured: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var flashEnabled by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (hasCameraPermission) {
            val previewView = remember { PreviewView(context) }

            DisposableEffect(lifecycleOwner) {
                val providerFuture = ProcessCameraProvider.getInstance(context)
                val executor = ContextCompat.getMainExecutor(context)
                val listener = Runnable {
                    runCatching {
                        val provider = providerFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        provider.unbindAll()
                        camera = provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageCapture
                        )
                    }
                }
                providerFuture.addListener(listener, executor)
                onDispose {
                    runCatching { providerFuture.get().unbindAll() }
                }
            }

            LaunchedEffect(flashEnabled, camera) {
                camera?.cameraControl?.enableTorch(flashEnabled)
            }

            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val frameW = size.width * 0.84f
                val frameH = size.height * 0.44f
                val left = (size.width - frameW) / 2f
                val top = (size.height - frameH) / 2f - 24f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.45f),
                    topLeft = Offset(left, top),
                    size = Size(frameW, frameH),
                    style = Stroke(width = 3f)
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Camera permission is needed to scan labels & menus.",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onRequestPermission) {
                    Text("Allow Camera")
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onPickGallery) {
                    Text("Or pick from Gallery", color = Color.White)
                }
            }
        }

        // Top Bar (lean: app name + offline translation pill + flash + settings)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Separate download icon shown only when the active language's translation pack isn't downloaded yet
                    if (!translationReady || isDownloadingTranslation) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xCC424242),
                            modifier = Modifier.clickable(enabled = !isDownloadingTranslation) {
                                onDownloadTranslation()
                            }
                        ) {
                            Box(
                                modifier = Modifier.padding(8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isDownloadingTranslation) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.CloudDownload,
                                        contentDescription = "Download offline ${scanLanguage.pillLabel} translation",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Language switcher pill (tap to switch KO <-> JP without triggering download)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (translationReady) Color(0xCC1B5E20) else Color(0xCC424242),
                        modifier = Modifier.clickable(enabled = !isDownloadingTranslation) {
                            onToggleLanguage()
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (translationReady) {
                                Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                text = scanLanguage.pillLabel,
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = Color(0x99000000),
                        modifier = Modifier.clickable { onOpenSettings() }
                    ) {
                        Box(modifier = Modifier.padding(8.dp)) {
                            Icon(Icons.Default.Tune, "Settings", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            // Second row: Flash (left, under NoGogi) symmetric with Scan Barcode (right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (hasCameraPermission) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (flashEnabled) Color(0xDDF9A825) else Color(0x99000000),
                        modifier = Modifier.clickable { flashEnabled = !flashEnabled }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (flashEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                contentDescription = "Toggle Flash",
                                tint = if (flashEnabled) Color.Black else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (flashEnabled) "Flash On" else "Flash",
                                color = if (flashEnabled) Color.Black else Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xCC1565C0),
                    modifier = Modifier.clickable { onOpenBarcodeScanner() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.QrCodeScanner, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Scan Barcode",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Bottom Controls (thumb zone: Gallery — Shutter — larger History)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 26.dp)
                .align(Alignment.BottomCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onPickGallery,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
            ) {
                Icon(Icons.Default.PhotoLibrary, "Gallery", tint = Color.White, modifier = Modifier.size(26.dp))
            }

            Box(
                modifier = Modifier
                    .size(78.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable(enabled = hasCameraPermission && !isCapturing) {
                        isCapturing = true
                        val tmpFile = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
                        val outputOpts = ImageCapture.OutputFileOptions.Builder(tmpFile).build()
                        imageCapture.takePicture(
                            outputOpts,
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                    scope.launch {
                                        val bmp = withContext(Dispatchers.IO) {
                                            val loaded = ScanPipeline.loadOrientedBitmap(tmpFile)
                                            tmpFile.delete()
                                            loaded
                                        }
                                        isCapturing = false
                                        if (bmp != null) onPhotoCaptured(bmp)
                                    }
                                }

                                override fun onError(exc: ImageCaptureException) {
                                    isCapturing = false
                                    Toast.makeText(
                                        context,
                                        "Capture failed: ${exc.message}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isCapturing) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                } else {
                    Icon(
                        Icons.Default.CameraAlt,
                        contentDescription = "Capture",
                        tint = Color(0xFF1B5E20),
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            // Larger, thumb-friendly History button with count badge
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .clickable { onOpenHistory() },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.History,
                        contentDescription = "History",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                    if (historyCount > 0) {
                        Text(
                            text = historyCount.toString(),
                            color = Color(0xFFA5D6A7),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

private enum class DragHandle { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE }

@Composable
private fun CropReviewOverlay(
    bitmap: Bitmap,
    isScanning: Boolean,
    onCancel: () -> Unit,
    onConfirmScan: (NormalizedBox) -> Unit
) {
    var left by remember(bitmap) { mutableFloatStateOf(0.06f) }
    var top by remember(bitmap) { mutableFloatStateOf(0.10f) }
    var right by remember(bitmap) { mutableFloatStateOf(0.94f) }
    var bottom by remember(bitmap) { mutableFloatStateOf(0.90f) }

    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val aspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onCancel, enabled = !isScanning) {
                Icon(Icons.Default.Close, "Retake", tint = Color.White)
            }
            Text(
                text = "Crop to ingredients or menu",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium
            )
            IconButton(
                onClick = {
                    left = 0f; top = 0f; right = 1f; bottom = 1f
                },
                enabled = !isScanning
            ) {
                Icon(Icons.Default.CropFree, "Full Image", tint = Color.White)
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 0.75f)
            ) {
                var activeHandle by remember { mutableStateOf<DragHandle?>(null) }

                Image(
                    bitmap = imageBitmap,
                    contentDescription = "Captured photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val nx = offset.x / w
                                    val ny = offset.y / h
                                    val corners = listOf(
                                        DragHandle.TOP_LEFT to Offset(left, top),
                                        DragHandle.TOP_RIGHT to Offset(right, top),
                                        DragHandle.BOTTOM_LEFT to Offset(left, bottom),
                                        DragHandle.BOTTOM_RIGHT to Offset(right, bottom)
                                    )
                                    val nearest = corners.minBy { (_, c) -> hypot(nx - c.x, ny - c.y) }
                                    activeHandle = if (hypot(nx - nearest.second.x, ny - nearest.second.y) < 0.14f) {
                                        nearest.first
                                    } else if (nx in left..right && ny in top..bottom) {
                                        DragHandle.MOVE
                                    } else {
                                        nearest.first
                                    }
                                },
                                onDragEnd = { activeHandle = null },
                                onDragCancel = { activeHandle = null },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val dx = dragAmount.x / w
                                    val dy = dragAmount.y / h
                                    val minGap = 0.12f
                                    when (activeHandle) {
                                        DragHandle.TOP_LEFT -> {
                                            left = (left + dx).coerceIn(0f, right - minGap)
                                            top = (top + dy).coerceIn(0f, bottom - minGap)
                                        }
                                        DragHandle.TOP_RIGHT -> {
                                            right = (right + dx).coerceIn(left + minGap, 1f)
                                            top = (top + dy).coerceIn(0f, bottom - minGap)
                                        }
                                        DragHandle.BOTTOM_LEFT -> {
                                            left = (left + dx).coerceIn(0f, right - minGap)
                                            bottom = (bottom + dy).coerceIn(top + minGap, 1f)
                                        }
                                        DragHandle.BOTTOM_RIGHT -> {
                                            right = (right + dx).coerceIn(left + minGap, 1f)
                                            bottom = (bottom + dy).coerceIn(top + minGap, 1f)
                                        }
                                        DragHandle.MOVE -> {
                                            val boxW = right - left
                                            val boxH = bottom - top
                                            val newL = (left + dx).coerceIn(0f, 1f - boxW)
                                            val newT = (top + dy).coerceIn(0f, 1f - boxH)
                                            left = newL
                                            right = newL + boxW
                                            top = newT
                                            bottom = newT + boxH
                                        }
                                        null -> Unit
                                    }
                                }
                            )
                        }
                ) {
                    val l = left * size.width
                    val t = top * size.height
                    val r = right * size.width
                    val b = bottom * size.height
                    val scrim = Color.Black.copy(alpha = 0.55f)

                    drawRect(scrim, Offset(0f, 0f), Size(size.width, t))
                    drawRect(scrim, Offset(0f, b), Size(size.width, size.height - b))
                    drawRect(scrim, Offset(0f, t), Size(l, b - t))
                    drawRect(scrim, Offset(r, t), Size(size.width - r, b - t))

                    drawRect(
                        color = Color(0xFF81C784),
                        topLeft = Offset(l, t),
                        size = Size(r - l, b - t),
                        style = Stroke(width = 4f)
                    )

                    val handleRadius = 14f
                    listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { pt ->
                        drawCircle(color = Color.White, radius = handleRadius, center = pt)
                        drawCircle(color = Color(0xFF1B5E20), radius = handleRadius - 4f, center = pt)
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                enabled = !isScanning,
                modifier = Modifier.weight(1f)
            ) {
                Text("Retake", color = Color.White)
            }
            Button(
                onClick = { onConfirmScan(NormalizedBox(left, top, right, bottom)) },
                enabled = !isScanning,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                modifier = Modifier.weight(1.6f)
            ) {
                Text("Scan Now", fontWeight = FontWeight.Bold)
            }
        }
    }
}
