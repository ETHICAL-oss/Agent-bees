package com.agentbee.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agentbee.app.ai.local.LocalModelState
import com.agentbee.app.ai.manager.AssetCategory
import com.agentbee.app.ai.manager.CatalogModelItem
import com.agentbee.app.ai.manager.ModelCatalog
import com.agentbee.app.data.local.InstalledAssetEntity
import com.agentbee.app.data.local.UserMemoryEntity
import com.agentbee.app.data.preferences.AgentBeeSettings
import com.agentbee.app.ui.BeePalette

@Composable
fun ModelVoiceManagerScreen(
    installedAssets: List<InstalledAssetEntity>,
    downloadProgress: Map<String, Int>,
    localModelState: LocalModelState,
    availableRamMb: Int,
    totalRamMb: Int,
    freeStorageMb: Long,
    onDownloadItem: (CatalogModelItem) -> Unit,
    onCancelDownload: (String) -> Unit,
    onImportSafFile: () -> Unit,
    onActivateAsset: (InstalledAssetEntity) -> Unit,
    onDeactivateCategory: (AssetCategory) -> Unit,
    onDeleteAsset: (InstalledAssetEntity) -> Unit,
    onPreviewTts: () -> Unit,
    onTestMic: () -> Unit
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    val categories = listOf(AssetCategory.LLM_GGUF, AssetCategory.STT_WHISPER, AssetCategory.TTS_PIPER)
    val selectedCategory = categories[tabIndex]

    Column(modifier = Modifier.fillMaxSize().background(BeePalette.Obsidian)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Model & Voice Manager", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = BeePalette.TextPrimary)
                OutlinedButton(onClick = onImportSafFile) {
                    Text("Upload File", color = BeePalette.GoldAccent)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "RAM Free: ${availableRamMb}MB / ${totalRamMb}MB · Storage Free: ${freeStorageMb}MB",
                color = BeePalette.TextMuted,
                fontSize = 12.sp
            )
            if (localModelState is LocalModelState.Ready) {
                Text("Loaded Brain: ${localModelState.modelName}", color = BeePalette.NeonGreen, fontSize = 12.sp)
            } else if (localModelState is LocalModelState.Error) {
                Text(localModelState.message, color = BeePalette.Danger, fontSize = 12.sp)
            }
        }

        TabRow(selectedTabIndex = tabIndex, containerColor = BeePalette.SurfaceDark, contentColor = BeePalette.NeonGreen) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("AI Brain") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Whisper STT") })
            Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text("Piper TTS") })
        }

        val installedForCat = installedAssets.filter { it.category == selectedCategory.dbCategory }
        val catalogForCat = ModelCatalog.entries.filter { it.category == selectedCategory }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (selectedCategory == AssetCategory.STT_WHISPER) {
                        OutlinedButton(onClick = onTestMic) { Text("Test Mic", color = BeePalette.GoldAccent) }
                    }
                    if (selectedCategory == AssetCategory.TTS_PIPER) {
                        OutlinedButton(onClick = onPreviewTts) { Text("Preview Voice", color = BeePalette.GoldAccent) }
                    }
                    OutlinedButton(onClick = { onDeactivateCategory(selectedCategory) }) {
                        Text("Unload / Use Default", color = BeePalette.TextMuted)
                    }
                }
            }

            if (installedForCat.isNotEmpty()) {
                item {
                    Text("Installed Locally", color = BeePalette.GoldAccent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                items(installedForCat, key = { it.id }) { asset ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(BeePalette.SurfaceElevated)
                            .border(1.dp, if (asset.isActive) BeePalette.NeonGreen else BeePalette.BorderHairline, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Text(asset.name, color = BeePalette.TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${asset.architecture} · ${asset.sizeBytes / (1024 * 1024)}MB · ~${asset.ramEstimateMb}MB RAM",
                            color = BeePalette.TextMuted,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onActivateAsset(asset) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (asset.isActive) BeePalette.GoldAccent else BeePalette.NeonGreen,
                                    contentColor = BeePalette.Obsidian
                                )
                            ) {
                                Text(if (asset.isActive) "Active" else "Activate")
                            }
                            OutlinedButton(onClick = { onDeleteAsset(asset) }) {
                                Text("Delete", color = BeePalette.Danger)
                            }
                        }
                    }
                }
            }

            item {
                Text("Trusted Download Catalog", color = BeePalette.NeonGreen, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
            items(catalogForCat, key = { it.id }) { item ->
                val pct = downloadProgress[item.id]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(BeePalette.SurfaceDark)
                        .border(1.dp, BeePalette.BorderHairline, RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Text(item.name, color = BeePalette.TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text("${item.engineLabel} · ${item.approxSizeMb}MB · RAM ~${item.ramRequiredMb}MB", color = BeePalette.GoldAccent, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(item.description, color = BeePalette.TextMuted, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    if (pct != null) {
                        LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Downloading $pct%", color = BeePalette.NeonGreen, fontSize = 12.sp)
                            OutlinedButton(onClick = { onCancelDownload(item.id) }) { Text("Pause / Cancel", color = BeePalette.Danger) }
                        }
                    } else {
                        Button(
                            onClick = { onDownloadItem(item) },
                            colors = ButtonDefaults.buttonColors(containerColor = BeePalette.NeonGreen, contentColor = BeePalette.Obsidian)
                        ) {
                            Text("Download (${item.approxSizeMb}MB)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    settings: AgentBeeSettings,
    hasSavedApiKey: Boolean,
    isLiveCallActive: Boolean,
    learnedMemories: List<UserMemoryEntity>,
    onDeleteMemory: (String) -> Unit,
    onClearMemories: () -> Unit,
    onToggleBoolean: (String, Boolean) -> Unit,
    onUpdateString: (String, String) -> Unit,
    onUpdateFloat: (String, Float) -> Unit,
    onUpdateInt: (String, Int) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onOpenModelManager: () -> Unit,
    onToggleLiveCall: (Boolean) -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationAccess: () -> Unit,
    onRequestAccessibilityAccess: () -> Unit,
    onRequestWriteSettings: () -> Unit,
    onRequestDndAccess: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onOpenInternalSetting: (String, String) -> Unit,
    onStartFloatingOverlay: () -> Unit,
    onToggleWakeWordService: (Boolean) -> Unit,
    onUnloadLocalModel: () -> Unit
) {
    var apiKeyDraft by remember { mutableStateOf("") }
    var endpointDraft by remember(settings.onlineEndpointUrl) { mutableStateOf(settings.onlineEndpointUrl) }
    var modelDraft by remember(settings.onlineModelName) { mutableStateOf(settings.onlineModelName) }
    var wakePhraseDraft by remember(settings.wakeWordPhrase) { mutableStateOf(settings.wakeWordPhrase) }
    var systemPromptDraft by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(BeePalette.Obsidian).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BeePalette.TextPrimary)
        }
        // 1. AI Brain, Downloads & Model Loading
        item {
            SettingsCard("1. AI Brain, Downloads & Model Loading") {
                SettingSwitch("Use Online AI (requires internet)", settings.useOnlineAi) {
                    onToggleBoolean("useOnlineAi", it)
                }
                SettingSwitch("Low-RAM Safety Guard", settings.lowRamMode) {
                    onToggleBoolean("lowRamMode", it)
                }
                Text("Context Tokens: ${settings.contextTokens}", color = BeePalette.TextMuted, fontSize = 12.sp)
                Slider(
                    value = settings.contextTokens.toFloat(),
                    onValueChange = { onUpdateInt("contextTokens", it.toInt()) },
                    valueRange = 512f..4096f
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenModelManager,
                        colors = ButtonDefaults.buttonColors(containerColor = BeePalette.NeonGreen, contentColor = BeePalette.Obsidian)
                    ) {
                        Text("Download / Upload GGUF, STT & TTS")
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onUnloadLocalModel) { Text("Unload Local GGUF & Free RAM", color = BeePalette.GoldAccent) }
            }
        }
        // 2 & 3. Voice Engine & Speech Recognition
        item {
            SettingsCard("2 & 3. Voice Engine & Speech Recognition") {
                val useWhisper = settings.sttEngine == "WHISPER_LOCAL"
                SettingSwitch("Use Offline Whisper STT instead of Android STT", useWhisper) {
                    onUpdateString("sttEngine", if (it) "WHISPER_LOCAL" else "ANDROID_DEFAULT")
                }
                SettingSwitch("Auto-Speak Assistant Replies", settings.autoSpeakReplies) {
                    onToggleBoolean("autoSpeakReplies", it)
                }
                SettingSwitch("GPT-Style Live Call Mode (Top Call Bar + Floating Orb)", isLiveCallActive) {
                    onToggleLiveCall(it)
                }
            }
        }
        // 4. Text-to-Speech
        item {
            SettingsCard("4. Text-to-Speech") {
                val usePiper = settings.ttsEngine == "PIPER_LOCAL"
                SettingSwitch("Prefer Offline Piper Neural Voice", usePiper) {
                    onUpdateString("ttsEngine", if (it) "PIPER_LOCAL" else "ANDROID_DEFAULT")
                }
                Text("Speed: ${"%.2f".format(settings.ttsSpeechRate)}x", color = BeePalette.TextMuted, fontSize = 12.sp)
                Slider(value = settings.ttsSpeechRate, onValueChange = { onUpdateFloat("ttsSpeechRate", it) }, valueRange = 0.6f..1.8f)
                Text("Pitch: ${"%.2f".format(settings.ttsPitch)}", color = BeePalette.TextMuted, fontSize = 12.sp)
                Slider(value = settings.ttsPitch, onValueChange = { onUpdateFloat("ttsPitch", it) }, valueRange = 0.6f..1.5f)
            }
        }
        // 5. Wake Word & Floating Assistant
        item {
            SettingsCard("5. Wake Word & Floating Assistant") {
                SettingSwitch("Background Wake Word Service", settings.wakeWordEnabled) {
                    onToggleBoolean("wakeWordEnabled", it)
                    onToggleWakeWordService(it)
                }
                OutlinedTextField(
                    value = wakePhraseDraft,
                    onValueChange = { wakePhraseDraft = it },
                    label = { Text("Wake Phrase") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onUpdateString("wakeWordPhrase", wakePhraseDraft) }) { Text("Save Phrase") }
                    OutlinedButton(onClick = onStartFloatingOverlay) { Text("Launch Floating Bee", color = BeePalette.GoldAccent) }
                }
                Text(
                    "Note: Screen-off always-listening requires battery optimization exemption and an active microphone foreground service.",
                    color = BeePalette.TextMuted,
                    fontSize = 12.sp
                )
            }
        }
        // 6. Android Permissions, Location & Internal Controls
        item {
            SettingsCard("6. Permissions, Location & Internal Controls") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRequestMicPermission) { Text("Microphone") }
                    OutlinedButton(onClick = onRequestLocationPermission) { Text("Location") }
                    OutlinedButton(onClick = onRequestOverlayPermission) { Text("Overlay") }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRequestNotificationAccess) { Text("Notification Reply") }
                    OutlinedButton(onClick = onRequestAccessibilityAccess) { Text("App UI & Typing") }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRequestWriteSettings) { Text("Brightness") }
                    OutlinedButton(onClick = onRequestDndAccess) { Text("Isolation / DND") }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRequestBatteryExemption) { Text("Battery Unrestricted") }
                }
                Spacer(Modifier.height(8.dp))
                Text("Internal Device Controls", color = BeePalette.NeonGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onOpenInternalSetting("android.settings.LOCATION_SOURCE_SETTINGS", "Location Settings") }) { Text("GPS", fontSize = 11.sp) }
                    OutlinedButton(onClick = { onOpenInternalSetting("android.settings.WIFI_SETTINGS", "Wi-Fi Settings") }) { Text("Wi-Fi", fontSize = 11.sp) }
                    OutlinedButton(onClick = { onOpenInternalSetting("android.settings.BLUETOOTH_SETTINGS", "Bluetooth Settings") }) { Text("Bluetooth", fontSize = 11.sp) }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onOpenInternalSetting("android.settings.DISPLAY_SETTINGS", "Display Settings") }) { Text("Display", fontSize = 11.sp) }
                    OutlinedButton(onClick = { onOpenInternalSetting("android.settings.SOUND_SETTINGS", "Sound Settings") }) { Text("Sound", fontSize = 11.sp) }
                    OutlinedButton(onClick = { onOpenInternalSetting("android.settings.BATTERY_SAVER_SETTINGS", "Battery Settings") }) { Text("Battery", fontSize = 11.sp) }
                }
            }
        }
        // 7. Online AI Configuration
        item {
            SettingsCard("7. Online AI Configuration") {
                OutlinedTextField(value = endpointDraft, onValueChange = { endpointDraft = it }, label = { Text("API Endpoint URL") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = modelDraft, onValueChange = { modelDraft = it }, label = { Text("Model ID") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = { apiKeyDraft = it },
                    label = { Text(if (hasSavedApiKey) "API Key Saved (Enter to replace)" else "API Key (Encrypted)") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        onUpdateString("onlineEndpointUrl", endpointDraft)
                        onUpdateString("onlineModelName", modelDraft)
                        if (apiKeyDraft.isNotBlank()) {
                            onSaveApiKey(apiKeyDraft)
                            apiKeyDraft = ""
                        }
                    }) { Text("Save Online Config") }
                    if (hasSavedApiKey) {
                        OutlinedButton(onClick = onClearApiKey) { Text("Clear Key", color = BeePalette.Danger) }
                    }
                }
            }
        }
        // 8, 9, 10, 11, 12
        item {
            SettingsCard("8 & 9. Theme & Chat Customization") {
                SettingSwitch("Gold Primary Accent Mode", settings.accentPreset == "GOLD_AMBER") {
                    onUpdateString("accentPreset", if (it) "GOLD_AMBER" else "NEON_GREEN")
                }
                OutlinedTextField(
                    value = systemPromptDraft,
                    onValueChange = { systemPromptDraft = it },
                    label = { Text("System Prompt") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Button(onClick = { onUpdateString("systemPrompt", systemPromptDraft) }) { Text("Save System Prompt") }
            }
        }
        item {
            SettingsCard("10. Learned User Memory & Continuity (${learnedMemories.size})") {
                if (learnedMemories.isEmpty()) {
                    Text(
                        "Agent Bee automatically learns your likes, dislikes, habits, and business preferences as you chat.",
                        color = BeePalette.TextMuted,
                        fontSize = 13.sp
                    )
                } else {
                    learnedMemories.take(15).forEach { mem ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("[${mem.category}] ${mem.content}", color = BeePalette.TextPrimary, fontSize = 13.sp)
                                Text("Observed ${mem.reinforcements}x", color = BeePalette.NeonGreen, fontSize = 11.sp)
                            }
                            OutlinedButton(onClick = { onDeleteMemory(mem.id) }) {
                                Text("Forget", color = BeePalette.Danger, fontSize = 11.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = onClearMemories) {
                        Text("Clear All Learned Memory", color = BeePalette.Danger)
                    }
                }
            }
        }
        item {
            SettingsCard("11 & 12. Storage, Privacy & About Agent Bee") {
                Text("• Local models, memory profile, and chat history remain strictly on-device in private app storage.", color = BeePalette.TextMuted, fontSize = 13.sp)
                Text("• API keys are stored via Android Keystore AES-256 EncryptedSharedPreferences and never logged.", color = BeePalette.TextMuted, fontSize = 13.sp)
                Text("• AGENT BEE v1.0.0 · Native Kotlin + Jetpack Compose + llama.cpp + whisper.cpp", color = BeePalette.GoldAccent, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(BeePalette.SurfaceDark)
            .border(1.dp, BeePalette.BorderHairline, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Text(title, color = BeePalette.GoldAccent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = BeePalette.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
