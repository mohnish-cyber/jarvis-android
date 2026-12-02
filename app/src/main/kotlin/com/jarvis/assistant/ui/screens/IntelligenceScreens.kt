package com.jarvis.assistant.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.ui.components.HudCard
import com.jarvis.assistant.ui.components.HudScreenScaffold
import com.jarvis.assistant.ui.components.OfflineOnlineBadge
import com.jarvis.assistant.ui.theme.JarvisColors
import com.jarvis.assistant.ui.viewmodel.JarvisViewModel
import com.jarvis.core.domain.model.*
import kotlinx.coroutines.launch

/** Screen 12: Persistent Memory & Knowledge Graph Dashboard */
@Composable
fun MemoryDashboardScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val entities by viewModel.knowledgeEntities.collectAsStateWithLifecycle()
    val relations by viewModel.knowledgeRelations.collectAsStateWithLifecycle()
    val shortTerm by viewModel.shortTermContext.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<MemoryCategory?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var exportedJson by remember { mutableStateOf<String?>(null) }

    val filtered = remember(memories, searchQuery, selectedCategory) {
        memories.filter { m ->
            (selectedCategory == null || m.category == selectedCategory) &&
                (searchQuery.isBlank() || m.title.contains(searchQuery, true) || m.content.contains(searchQuery, true))
        }
    }

    HudScreenScaffold(
        title = "MEMORY & GRAPH",
        subtitle = "${memories.size} Memories • ${entities.size} Graph Entities",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop,
        actions = {
            IconButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add Memory", tint = JarvisColors.NeonCyan)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search by keyword, category, project, person...") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { scope.launch { exportedJson = viewModel.exportMemoriesJson() } }) { Text("Export JSON", fontSize = 11.sp) }
                OutlinedButton(onClick = viewModel::wipeAllMemories) { Text("Wipe All", fontSize = 11.sp, color = JarvisColors.CrimsonDanger) }
                FilterChip(selected = selectedCategory == null, onClick = { selectedCategory = null }, label = { Text("All", fontSize = 11.sp) })
                FilterChip(selected = selectedCategory == MemoryCategory.PREFERENCE, onClick = { selectedCategory = MemoryCategory.PREFERENCE }, label = { Text("Prefs", fontSize = 11.sp) })
                FilterChip(selected = selectedCategory == MemoryCategory.PROJECT, onClick = { selectedCategory = MemoryCategory.PROJECT }, label = { Text("Projects", fontSize = 11.sp) })
            }

            if (shortTerm.isNotEmpty()) {
                HudCard {
                    Text("SHORT-TERM WORKING CONTEXT (${shortTerm.size})", style = MaterialTheme.typography.labelMedium)
                    shortTerm.takeLast(3).forEach { Text("• $it", fontSize = 11.sp, color = JarvisColors.TextSecondary) }
                }
            }

            if (entities.isNotEmpty()) {
                HudCard {
                    Text("KNOWLEDGE GRAPH (${entities.size} entities • ${relations.size} links)", style = MaterialTheme.typography.labelMedium)
                    val entityMap = entities.associateBy { it.id }
                    relations.take(5).forEach { r ->
                        val s = entityMap[r.sourceEntityId]?.name ?: "?"
                        val t = entityMap[r.targetEntityId]?.name ?: "?"
                        Text("  $s —[${r.relationType}]→ $t", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = JarvisColors.SoftCyan)
                    }
                }
            }

            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { item ->
                    HudCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("[${item.category.displayName}] ${item.title}", fontWeight = FontWeight.Bold, color = JarvisColors.NeonCyan, modifier = Modifier.weight(1f))
                            IconButton(onClick = { viewModel.deleteMemory(item.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = JarvisColors.CrimsonDanger)
                            }
                        }
                        Text(item.content, fontSize = 13.sp)
                        if (item.isEncrypted) {
                            Text("AES-256-GCM Encrypted", fontSize = 10.sp, color = JarvisColors.EmeraldOk, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var title by remember { mutableStateOf("") }
        var content by remember { mutableStateOf("") }
        var category by remember { mutableStateOf(MemoryCategory.FACT) }
        var encrypt by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Persistent Memory") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") })
                    OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("Memory Content (no passwords/OTPs)") })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = encrypt, onCheckedChange = { encrypt = it })
                        Text("Encrypt with Android Keystore", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (content.isNotBlank()) {
                        viewModel.addOrUpdateMemory(
                            MemoryItem(title = title.ifBlank { content.take(40) }, content = content, category = category),
                            encrypt = encrypt
                        )
                        showAddDialog = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }

    exportedJson?.let { raw ->
        AlertDialog(
            onDismissRequest = { exportedJson = null },
            title = { Text("Exported Memories JSON") },
            text = { Text(raw.take(2000), fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
            confirmButton = { Button(onClick = { exportedJson = null }) { Text("Close") } }
        )
    }
}

/** Screen 13: AI Model Manager (Offline LLMs + Vosk Offline STT) */
@Composable
fun AiModelManagerScreen(
    viewModel: JarvisViewModel,
    onImportLocalModelFile: () -> Unit,
    onBack: () -> Unit
) {
    val hw by viewModel.hardware.collectAsStateWithLifecycle()
    val llmStatus by viewModel.localLlmStatus.collectAsStateWithLifecycle()
    val downloads by viewModel.modelDownloads.collectAsStateWithLifecycle()
    val catalog = viewModel.container.modelCatalog.catalog
    val importedFiles = remember(downloads, llmStatus) { viewModel.container.modelCatalog.listImportedLocalFiles() }

    HudScreenScaffold(
        title = "AI MODEL MANAGER",
        subtitle = "On-Device LLMs (Gemma/Qwen/SmolLM/Llama) & Vosk STT",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop,
        actions = {
            IconButton(onClick = onImportLocalModelFile) {
                Icon(Icons.Default.UploadFile, contentDescription = "Import Local Model", tint = JarvisColors.NeonCyan)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                HudCard(borderColor = if (llmStatus.isLoaded) JarvisColors.EmeraldOk else JarvisColors.ElectricBlue) {
                    Text("ACTIVE ON-DEVICE RUNTIME: ${llmStatus.runtimeName}", fontWeight = FontWeight.Bold, color = JarvisColors.NeonCyan)
                    Text(
                        if (llmStatus.isLoaded) "Loaded: ${llmStatus.loadedModelName}" else "No local LLM loaded (0 MB VRAM/RAM used).",
                        fontSize = 12.sp
                    )
                    Text("Device: ${hw.totalRamMb} MB RAM (${hw.availableRamMb} MB free) • ${hw.freeStorageMb} MB free storage • 64-bit: ${hw.is64Bit}", fontSize = 11.sp, color = JarvisColors.TextSecondary)
                    llmStatus.lastError?.let { Text("Last error: $it", fontSize = 11.sp, color = JarvisColors.AmberWarn) }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onImportLocalModelFile) { Text("Import .task/.bin File") }
                        if (llmStatus.isLoaded) {
                            OutlinedButton(onClick = viewModel::unloadLocalModel) { Text("Unload Model") }
                        }
                    }
                }
            }

            if (importedFiles.isNotEmpty()) {
                item {
                    HudCard {
                        Text("LOCAL INSTALLED MODEL FILES (${importedFiles.size})", style = MaterialTheme.typography.labelMedium)
                        importedFiles.forEach { file ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${file.name} (${file.length() / (1024 * 1024)} MB)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Button(onClick = { viewModel.loadLocalModel(file) }) { Text("Load", fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }

            items(catalog, key = { it.id }) { spec ->
                val compat = spec.evaluateCompatibility(hw)
                val installedFile = viewModel.container.modelCatalog.getInstalledModelFile(spec)
                val dl = downloads[spec.id]
                val compatColor = when (compat) {
                    ModelCompatibility.COMPATIBLE -> JarvisColors.EmeraldOk
                    ModelCompatibility.TIGHT_RAM -> JarvisColors.AmberWarn
                    else -> JarvisColors.CrimsonDanger
                }
                HudCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(spec.name, fontWeight = FontWeight.Bold, color = JarvisColors.NeonCyan, modifier = Modifier.weight(1f))
                        OfflineOnlineBadge(isOffline = true, label = spec.family)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(spec.description, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Storage: ${spec.sizeMb} MB • Est. RAM: ${spec.estimatedRamMb} MB • License: ${spec.license}", fontSize = 11.sp, color = JarvisColors.TextSecondary)
                    Text("Hardware Check: ${compat.name}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = compatColor)

                    if (dl != null && dl.isDownloading) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(progress = { dl.fraction }, modifier = Modifier.fillMaxWidth(), color = JarvisColors.NeonCyan)
                        Text(dl.statusText, fontSize = 11.sp, color = JarvisColors.SoftCyan)
                    } else if (dl?.error != null) {
                        Text("Error: ${dl.error}", fontSize = 11.sp, color = JarvisColors.CrimsonDanger)
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (installedFile == null) {
                            Button(onClick = { viewModel.downloadModel(spec) }) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Download (${spec.sizeMb} MB)", fontSize = 12.sp)
                            }
                        } else {
                            if (!spec.isSpeechModel && spec.format == "mediapipe-task") {
                                Button(onClick = { viewModel.loadLocalModel(installedFile) }) { Text("Load Model", fontSize = 12.sp) }
                            } else {
                                Text("Installed ✓", color = JarvisColors.EmeraldOk, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterVertically))
                            }
                            OutlinedButton(onClick = { viewModel.deleteModel(spec) }) { Text("Delete", fontSize = 12.sp, color = JarvisColors.CrimsonDanger) }
                        }
                    }
                }
            }
        }
    }
}

/** Screen 14: API Provider Settings (Keystore-backed, $0 default spending limit, explicit cloud opt-in) */
@Composable
fun ApiProviderSettingsScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val configs by viewModel.providerConfigs.collectAsStateWithLifecycle()
    var editingConfig by remember { mutableStateOf<AiProviderConfig?>(null) }

    HudScreenScaffold(
        title = "AI PROVIDERS & ROUTING",
        subtitle = "Keys Stored in Android Keystore • Zero Embedded Secrets",
        isOfflineFeature = settings.localOnlyMode,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                HudCard {
                    Text("CLOUD CONSENT & ROUTING POLICY", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Local-Only Privacy Mode", fontWeight = FontWeight.SemiBold)
                            Text("Blocks all cloud AI providers.", fontSize = 11.sp, color = JarvisColors.TextSecondary)
                        }
                        Switch(checked = settings.localOnlyMode, onCheckedChange = { v ->
                            viewModel.updateSettings { viewModel.container.preferences.setLocalOnlyMode(v) }
                        })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Allow Cloud Fallback (Explicit Consent)", fontWeight = FontWeight.SemiBold)
                            Text("Off by default — JARVIS never auto-switches from local to cloud without permission.", fontSize = 11.sp, color = JarvisColors.TextSecondary)
                        }
                        Switch(checked = settings.allowCloudFallback, enabled = !settings.localOnlyMode, onCheckedChange = { v ->
                            viewModel.updateSettings { viewModel.container.preferences.setAllowCloudFallback(v) }
                        })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Route Complex Reasoning Online", fontWeight = FontWeight.SemiBold)
                            Text("Uses configured online provider for long reasoning queries.", fontSize = 11.sp, color = JarvisColors.TextSecondary)
                        }
                        Switch(checked = settings.preferOnlineForComplex, enabled = !settings.localOnlyMode, onCheckedChange = { v ->
                            viewModel.updateSettings { viewModel.container.preferences.setPreferOnlineComplex(v) }
                        })
                    }
                }
            }

            items(configs, key = { it.providerType.name }) { cfg ->
                val isActive = settings.activeProvider == cfg.providerType
                val (statusLabel, statusColor) = when {
                    cfg.providerType.isLocal -> "LOCAL RUNTIME" to JarvisColors.SoftCyan
                    cfg.connectionState == ProviderConnectionState.CONNECTED -> "CONNECTED ✓" to JarvisColors.EmeraldOk
                    cfg.connectionState == ProviderConnectionState.CONFIGURED_UNTESTED -> "CONFIGURED (UNTESTED)" to JarvisColors.AmberWarn
                    cfg.connectionState == ProviderConnectionState.ERROR -> "CONNECTION ERROR" to JarvisColors.CrimsonDanger
                    else -> "NOT CONFIGURED" to JarvisColors.TextSecondary
                }
                HudCard(borderColor = if (isActive) JarvisColors.NeonCyan else JarvisColors.BorderCyan) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(cfg.providerType.displayName, fontWeight = FontWeight.Bold, color = JarvisColors.NeonCyan, modifier = Modifier.weight(1f))
                        OfflineOnlineBadge(isOffline = cfg.providerType.isLocal)
                    }
                    Spacer(Modifier.height(3.dp))
                    Text("Status: $statusLabel • Enabled: ${if (cfg.enabled) "Yes" else "No"}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = statusColor, fontFamily = FontFamily.Monospace)
                    Text("Model: ${cfg.modelName} • Key: ${if (cfg.hasApiKey) "Stored in Keystore" else "Not set"}", fontSize = 12.sp)
                    Text("Usage: ${cfg.totalRequests} reqs / ${cfg.totalTokens} tokens • Spend cap: \$${String.format("%.2f", cfg.monthlySpendingLimitUsd)}", fontSize = 11.sp, color = JarvisColors.TextSecondary)
                    cfg.lastError?.let { Text("Notice: $it", fontSize = 11.sp, color = JarvisColors.AmberWarn) }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = { editingConfig = cfg },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text("Config", fontSize = 11.sp, maxLines = 1) }
                        if (!cfg.providerType.isLocal) {
                            OutlinedButton(
                                onClick = { viewModel.discoverProviderModels(cfg.providerType) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) { Text("Discover", fontSize = 11.sp, maxLines = 1) }
                        }
                        OutlinedButton(
                            onClick = { viewModel.testProviderConnection(cfg.providerType) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text("Test", fontSize = 11.sp, maxLines = 1) }
                        if (!isActive) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.updateSettings { viewModel.container.preferences.setActiveProvider(cfg.providerType) }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) { Text("Use", fontSize = 11.sp, maxLines = 1) }
                        } else {
                            Text("ACTIVE", color = JarvisColors.EmeraldOk, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterVertically))
                        }
                    }
                }
            }
        }
    }

    editingConfig?.let { cfg ->
        val liveCfg = configs.firstOrNull { it.providerType == cfg.providerType } ?: cfg
        var enabled by remember(cfg) { mutableStateOf(cfg.enabled) }
        var baseUrl by remember(cfg) { mutableStateOf(cfg.baseUrl) }
        var model by remember(cfg) { mutableStateOf(cfg.modelName) }
        var apiKey by remember(cfg) { mutableStateOf("") }
        var limitText by remember(cfg) { mutableStateOf(cfg.monthlySpendingLimitUsd.toString()) }

        AlertDialog(
            onDismissRequest = { editingConfig = null },
            title = { Text(cfg.providerType.displayName) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Enabled")
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }
                    OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Endpoint Base URL") }, singleLine = true)
                    OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model ID") }, singleLine = true)
                    if (!cfg.providerType.isLocal) {
                        OutlinedButton(onClick = { viewModel.discoverProviderModels(cfg.providerType) }) {
                            Text("Discover Active Models", fontSize = 12.sp)
                        }
                        if (liveCfg.discoveredModels.isNotEmpty()) {
                            Text("Tap a discovered model:", fontSize = 11.sp, color = JarvisColors.SoftCyan)
                            liveCfg.discoveredModels.take(8).forEach { mId ->
                                TextButton(
                                    onClick = { model = mId },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(if (model == mId) "✓ $mId" else mId, fontSize = 11.sp)
                                }
                            }
                        }
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text(if (cfg.hasApiKey) "Replace API Key (leave blank to keep)" else "API Key (Keystore Encrypted)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true
                        )
                        OutlinedTextField(value = limitText, onValueChange = { limitText = it }, label = { Text("Monthly Spending Cap USD (default 0.0)") }, singleLine = true)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val updated = cfg.copy(
                        enabled = enabled,
                        baseUrl = baseUrl.trim(),
                        modelName = model.trim(),
                        monthlySpendingLimitUsd = limitText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    )
                    viewModel.saveProviderConfig(updated, apiKey.takeIf { it.isNotBlank() })
                    editingConfig = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingConfig = null }) { Text("Cancel") } }
        )
    }
}

/** Screen 15: Personal Productivity & Proactive Daily Briefing Dashboard */
@Composable
fun ProductivityDashboardScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val briefing by viewModel.dailyBriefing.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val goals by viewModel.goals.collectAsStateWithLifecycle()
    val diary by viewModel.diaryEntries.collectAsStateWithLifecycle()

    var newTask by remember { mutableStateOf("") }
    var newGoal by remember { mutableStateOf("") }
    var diaryText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { viewModel.refreshDailyBriefing() }

    HudScreenScaffold(
        title = "PRODUCTIVITY & BRIEFING",
        subtitle = "Opt-In Proactive Assistant • Calendar, Tasks, Goals & Diary",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HudCard(borderColor = JarvisColors.NeonCyan) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("DAILY BRIEFING", style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = viewModel::refreshDailyBriefing) { Text("Refresh") }
                }
                briefing?.let { b ->
                    Text(b.greeting, fontWeight = FontWeight.Bold)
                    Text("• ${b.batterySummary}", fontSize = 12.sp)
                    Text("• ${b.notes}", fontSize = 12.sp, color = JarvisColors.SoftCyan)
                    if (b.upcomingEvents.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Calendar Events (Next 24h):", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = JarvisColors.EmeraldOk)
                        b.upcomingEvents.forEach { ev -> Text("  • ${ev.title}", fontSize = 12.sp) }
                    }
                    if (b.suggestedWorkflows.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Suggested Automations:", fontSize = 11.sp, color = JarvisColors.AmberWarn)
                        b.suggestedWorkflows.forEach { s -> Text("  › $s", fontSize = 12.sp) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Proactive Opt-In Routines", fontSize = 12.sp)
                    Switch(checked = settings.proactiveAssistantOptIn, onCheckedChange = { v ->
                        viewModel.updateSettings { viewModel.container.preferences.setProactiveOptIn(v) }
                    })
                }
            }

            HudCard {
                Text("TASKS & STUDY REMINDERS (${tasks.count { !it.isCompleted }} pending)", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newTask, onValueChange = { newTask = it }, placeholder = { Text("Add task or reminder...") }, modifier = Modifier.weight(1f), singleLine = true)
                    Button(onClick = { viewModel.addTask(newTask); newTask = "" }) { Text("Add") }
                }
                Spacer(Modifier.height(6.dp))
                tasks.forEach { task ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = task.isCompleted, onCheckedChange = { viewModel.toggleTaskDone(task) })
                        Text(task.title, modifier = Modifier.weight(1f), fontSize = 13.sp)
                        IconButton(onClick = { viewModel.deleteTask(task.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = JarvisColors.CrimsonDanger)
                        }
                    }
                }
            }

            HudCard {
                Text("PERSONAL GOALS (${goals.size})", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newGoal, onValueChange = { newGoal = it }, placeholder = { Text("Add personal goal...") }, modifier = Modifier.weight(1f), singleLine = true)
                    Button(onClick = { viewModel.addGoal(newGoal, ""); newGoal = "" }) { Text("Add") }
                }
                goals.forEach { goal ->
                    Spacer(Modifier.height(6.dp))
                    Text("${goal.title} (${goal.progressPercent}%)", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Slider(
                        value = goal.progressPercent.toFloat(),
                        onValueChange = { viewModel.updateGoalProgress(goal, it.toInt()) },
                        valueRange = 0f..100f
                    )
                }
            }

            HudCard {
                Text("DAILY DIARY (${diary.size} entries)", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = diaryText, onValueChange = { diaryText = it }, placeholder = { Text("Write today's summary...") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Button(onClick = { viewModel.saveTodayDiary(diaryText, "Focused"); diaryText = "" }) { Text("Save Today's Diary") }
                diary.take(4).forEach { entry ->
                    Spacer(Modifier.height(6.dp))
                    Text("${entry.dateKey} (${entry.mood}): ${entry.summary}", fontSize = 12.sp, color = JarvisColors.SoftCyan)
                }
            }
        }
    }
}
