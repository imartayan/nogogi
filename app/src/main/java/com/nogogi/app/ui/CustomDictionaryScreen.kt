package com.nogogi.app.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Egg
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.SetMeal
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nogogi.app.analyzer.CustomEntry
import com.nogogi.app.analyzer.EntryLanguage
import com.nogogi.app.analyzer.FlagCategory
import com.nogogi.app.storage.CustomDictionaryStore.Companion.sortedEntries
import com.nogogi.app.storage.CustomSortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private fun categoryIcon(flag: FlagCategory): ImageVector = when (flag) {
    FlagCategory.MEAT -> Icons.Default.Restaurant
    FlagCategory.FISH -> Icons.Default.SetMeal
    FlagCategory.CAUTION -> Icons.Default.Warning
    FlagCategory.DAIRY_EGG -> Icons.Default.Egg
    FlagCategory.SAFE -> Icons.Default.Verified
}

private fun categoryShortLabel(flag: FlagCategory): String = when (flag) {
    FlagCategory.MEAT -> "Meat"
    FlagCategory.FISH -> "Fish"
    FlagCategory.CAUTION -> "Caution"
    FlagCategory.DAIRY_EGG -> "Dairy / Egg"
    FlagCategory.SAFE -> "Safe"
}

private val orderedCategories = listOf(
    FlagCategory.MEAT,
    FlagCategory.FISH,
    FlagCategory.CAUTION,
    FlagCategory.DAIRY_EGG,
    FlagCategory.SAFE
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomDictionaryScreen(
    entries: List<CustomEntry>,
    sortOrder: CustomSortOrder,
    defaultLanguage: EntryLanguage,
    defaultCategory: FlagCategory,
    onBack: () -> Unit,
    onSetSortOrder: (CustomSortOrder) -> Unit,
    onSaveEntry: (entry: CustomEntry, isNew: Boolean) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onExportJson: () -> String,
    onImportJson: (String) -> Int
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var editingEntry by remember { mutableStateOf<CustomEntry?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = onExportJson()
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                Toast.makeText(
                    context,
                    if (ok) "Exported ${entries.size} custom entries" else "Export failed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                            ?: error("Could not read file")
                        onImportJson(text)
                    }
                }
                result.onSuccess { count ->
                    Toast.makeText(context, "Imported $count entry(ies)", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, "Import failed: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val sortedEntries = remember(entries, sortOrder) { entries.sortedEntries(sortOrder) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Custom Dictionary") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort order")
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            CustomSortOrder.entries.forEach { order ->
                                val selected = sortOrder == order
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = order.label,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    trailingIcon = if (selected) {
                                        {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        showSortMenu = false
                                        onSetSortOrder(order)
                                    }
                                )
                            }
                        }
                    }
                    TextButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                    ) {
                        Text("Import")
                    }
                    TextButton(
                        enabled = entries.isNotEmpty(),
                        onClick = { exportLauncher.launch("nogogi_custom_dictionary.json") }
                    ) {
                        Text("Export")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingEntry = null
                    showAddDialog = true
                },
                containerColor = Color(0xFF1B5E20),
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add custom word")
            }
        }
    ) { padding ->
        if (sortedEntries.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Default.Book,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "No custom words yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Tap + to add regional ingredients, dishes, or safe whitelisted words — or Import a JSON file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (sortOrder) {
                    CustomSortOrder.LANGUAGE_CATEGORY -> {
                        sortedEntries.groupBy { it.language }.forEach { (language, langEntries) ->
                            item(key = "hdr_lang_${language.code}") {
                                Text(
                                    text = "${language.label.uppercase()} (${langEntries.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                                )
                            }
                            items(langEntries, key = { it.id }) { entry ->
                                CustomEntryRow(
                                    entry = entry,
                                    showLanguageBadge = false,
                                    onEdit = {
                                        editingEntry = entry
                                        showAddDialog = true
                                    },
                                    onDelete = { onDeleteEntry(entry.id) }
                                )
                            }
                        }
                    }

                    CustomSortOrder.CATEGORY_LANGUAGE -> {
                        sortedEntries.groupBy { it.category }.forEach { (cat, catEntries) ->
                            item(key = "hdr_cat_${cat.name}") {
                                Text(
                                    text = "${categoryShortLabel(cat).uppercase()} (${catEntries.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = flagColor(cat),
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                                )
                            }
                            items(catEntries, key = { it.id }) { entry ->
                                CustomEntryRow(
                                    entry = entry,
                                    showLanguageBadge = true,
                                    onEdit = {
                                        editingEntry = entry
                                        showAddDialog = true
                                    },
                                    onDelete = { onDeleteEntry(entry.id) }
                                )
                            }
                        }
                    }

                    CustomSortOrder.MOST_RECENT, CustomSortOrder.ALPHABETICAL -> {
                        items(sortedEntries, key = { it.id }) { entry ->
                            CustomEntryRow(
                                entry = entry,
                                showLanguageBadge = true,
                                onEdit = {
                                    editingEntry = entry
                                    showAddDialog = true
                                },
                                onDelete = { onDeleteEntry(entry.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        val current = editingEntry
        CustomEntryDialog(
            initialEntry = current,
            defaultLanguage = current?.language ?: defaultLanguage,
            defaultCategory = current?.category ?: defaultCategory,
            onDismiss = { showAddDialog = false },
            onSave = { word, translation, language, category ->
                val isNew = current == null
                val saved = CustomEntry(
                    id = current?.id ?: UUID.randomUUID().toString().take(12),
                    word = word.trim(),
                    translation = translation.trim(),
                    language = language,
                    category = category,
                    createdAtMs = current?.createdAtMs ?: System.currentTimeMillis()
                )
                showAddDialog = false
                onSaveEntry(saved, isNew)
            }
        )
    }
}

@Composable
private fun CustomEntryRow(
    entry: CustomEntry,
    showLanguageBadge: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = flagColor(entry.category)

    Card(
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(accent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = categoryIcon(entry.category),
                    contentDescription = entry.category.label,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = entry.word,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(color = accent.copy(alpha = 0.14f), shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = categoryShortLabel(entry.category),
                            color = accent,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (showLanguageBadge) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = entry.language.label,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (entry.translation.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = entry.translation,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete entry",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomEntryDialog(
    initialEntry: CustomEntry?,
    defaultLanguage: EntryLanguage,
    defaultCategory: FlagCategory,
    onDismiss: () -> Unit,
    onSave: (word: String, translation: String, language: EntryLanguage, category: FlagCategory) -> Unit
) {
    var word by remember(initialEntry) { mutableStateOf(initialEntry?.word ?: "") }
    var translation by remember(initialEntry) { mutableStateOf(initialEntry?.translation ?: "") }
    var language by remember(initialEntry, defaultLanguage) { mutableStateOf(defaultLanguage) }
    var category by remember(initialEntry, defaultCategory) { mutableStateOf(defaultCategory) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialEntry == null) "Add Custom Word" else "Edit Custom Word") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = word,
                    onValueChange = { word = it },
                    label = { Text("Word or phrase") },
                    placeholder = { Text("e.g. 항정살, トビコ, guanciale") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = translation,
                    onValueChange = { translation = it },
                    label = { Text("English meaning / note (optional)") },
                    placeholder = { Text("e.g. Pork jowl") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Category", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        orderedCategories.forEach { cat ->
                            val selected = category == cat
                            val color = flagColor(cat)
                            FilterChip(
                                selected = selected,
                                onClick = { category = cat },
                                label = {
                                    Text(
                                        categoryShortLabel(cat),
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = categoryIcon(cat),
                                        contentDescription = null,
                                        tint = if (selected) Color.White else color,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = color,
                                    selectedLabelColor = Color.White,
                                    selectedLeadingIconColor = Color.White
                                )
                            )
                        }
                    }
                    if (category == FlagCategory.SAFE) {
                        Text(
                            text = "Safe words act as a whitelist (overrides false positives).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Language", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EntryLanguage.entries.forEach { lang ->
                            val selected = language == lang
                            FilterChip(
                                selected = selected,
                                onClick = { language = lang },
                                label = {
                                    Text(
                                        lang.label,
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
                                    selectedContainerColor = Color(0xFF1B5E20),
                                    selectedLabelColor = Color.White,
                                    selectedLeadingIconColor = Color.White
                                )
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = word.isNotBlank(),
                onClick = { onSave(word, translation, language, category) }
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
