package com.agentbee.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.agentbee.app.ai.local.LocalModelState
import com.agentbee.app.ai.manager.AssetCategory
import com.agentbee.app.ai.manager.ModelDownloadWorker
import com.agentbee.app.data.local.ConversationEntity
import com.agentbee.app.data.local.MessageEntity
import com.agentbee.app.device.DeviceActionResult
import com.agentbee.app.device.IntentToolRouter
import com.agentbee.app.overlay.FloatingAssistantService
import com.agentbee.app.ui.AgentBeeTheme
import com.agentbee.app.ui.BeePalette
import com.agentbee.app.ui.screens.ChatScreen
import com.agentbee.app.ui.screens.HistoryScreen
import com.agentbee.app.ui.screens.ModelVoiceManagerScreen
import com.agentbee.app.ui.screens.SettingsScreen
import com.agentbee.app.ui.screens.SplashScreen
import com.agentbee.app.ui.screens.VoiceAssistantScreen
import com.agentbee.app.voice.LiveVoiceCallService
import com.agentbee.app.voice.VoiceListenState
import com.agentbee.app.voice.WakeWordForegroundService
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AgentBeeApplication
        setContent {
            AgentBeeRoot(app = app, activity = this)
        }
    }
}

private enum class AppTab(val label: String) {
    CHAT("Chat"), VOICE("Voice"), MODELS("Models"), HISTORY("History"), SETTINGS("Settings")
}

@Composable
private fun AgentBeeRoot(app: AgentBeeApplication, activity: ComponentActivity) {
    val c = app.container
    val scope = rememberCoroutineScope()
    val settings by c.settings.settingsFlow.collectAsState(initial = com.agentbee.app.data.preferences.AgentBeeSettings())
    val localState by c.llamaBridge.state.collectAsState()
    val listenState by c.speechManager.state.collectAsState()
    val isSpeaking by c.ttsManager.isSpeaking.collectAsState()
    val installedAssets by c.modelStorage.observeInstalledAssets().collectAsState(initial = emptyList())

    var showSplash by remember { mutableStateOf(true) }
    var currentTab by remember { mutableStateOf(AppTab.CHAT) }
    var activeConversationId by remember { mutableStateOf<String?>(null) }
    var historySearch by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }
    var voiceTranscript by remember { mutableStateOf("") }
    var voiceReply by remember { mutableStateOf("") }

    val downloadProgress = remember { mutableStateMapOf<String, Int>() }
    val toolRouter = remember { IntentToolRouter(c.deviceControl) }
    var pendingAppMissing by remember { mutableStateOf<DeviceActionResult.AppNotInstalled?>(null) }

    val conversations by (if (historySearch.isBlank()) {
        c.database.chatDao().observeConversations()
    } else {
        c.database.chatDao().searchConversations(historySearch)
    }).collectAsState(initial = emptyList())

    val messages by (activeConversationId?.let { c.database.chatDao().observeMessages(it) } ?: emptyFlow())
        .collectAsState(initial = emptyList())

    val safPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = c.modelStorage.importFromSafUri(uri)
                Toast.makeText(
                    activity,
                    res.fold(
                        onSuccess = { "Imported ${it.name}" },
                        onFailure = { it.message ?: "Import failed" }
                    ),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(activity, "Microphone permission denied", Toast.LENGTH_SHORT).show()
    }

    val locationPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        Toast.makeText(
            activity,
            if (granted) "Location access granted for weather & local search" else "Location permission denied",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun sendUserMessage(prompt: String, speakReply: Boolean = settings.autoSpeakReplies) {
        scope.launch {
            val now = System.currentTimeMillis()
            val convId = activeConversationId ?: UUID.randomUUID().toString().also { newId ->
                activeConversationId = newId
                c.database.chatDao().upsertConversation(
                    ConversationEntity(newId, prompt.take(36), now, now, if (settings.useOnlineAi) "ONLINE" else "LOCAL")
                )
            }
            c.database.chatDao().insertMessage(
                MessageEntity(UUID.randomUUID().toString(), convId, "user", prompt, now, "User")
            )

            // 1. Check real Android device action commands first
            val actionRes = toolRouter.tryExecuteCommand(prompt)
            if (actionRes != null) {
                val text = when (actionRes) {
                    is DeviceActionResult.Success -> actionRes.message
                    is DeviceActionResult.PermissionRequired -> "${actionRes.reason} (Permission: ${actionRes.permissionName})"
                    is DeviceActionResult.AppNotInstalled -> {
                        pendingAppMissing = actionRes
                        if (actionRes.isOnline) {
                            "'${actionRes.appQuery}' is not installed on this device. Tap 'Play Store' below to install it or 'Web' to search online."
                        } else {
                            "'${actionRes.appQuery}' is not installed on this device, and you appear offline. Connect to the internet to install it from Google Play Store."
                        }
                    }
                    is DeviceActionResult.Unsupported -> actionRes.reason
                }
                c.database.chatDao().insertMessage(
                    MessageEntity(UUID.randomUUID().toString(), convId, "assistant", text, System.currentTimeMillis(), "Device Tool")
                )
                if (speakReply) c.ttsManager.speak(text, settings.ttsSpeechRate, settings.ttsPitch)
                return@launch
            }

            // 1b. Quick Weather Search (online + optional device GPS location)
            val weatherCity = toolRouter.parseWeatherQuery(prompt)
            if (weatherCity != null) {
                val coords = c.deviceControl.getLastKnownCoordinates()
                val weatherRes = c.onlineSearch.fetchLiveWeather(
                    cityQuery = weatherCity.ifBlank { null },
                    deviceLat = coords?.first,
                    deviceLon = coords?.second
                )
                val msg = weatherRes.getOrElse { it.message ?: "Unable to fetch weather right now." }
                c.database.chatDao().insertMessage(
                    MessageEntity(UUID.randomUUID().toString(), convId, "assistant", msg, System.currentTimeMillis(), "Online Weather")
                )
                if (speakReply) c.ttsManager.speak(msg, settings.ttsSpeechRate, settings.ttsPitch)
                return@launch
            }

            // 1c. Quick Online Web Search
            val searchQuery = toolRouter.parseWebSearchQuery(prompt)
            if (searchQuery != null) {
                val searchRes = c.onlineSearch.searchWebQuick(searchQuery)
                val msg = searchRes.getOrElse { it.message ?: "Web search unavailable." }
                c.database.chatDao().insertMessage(
                    MessageEntity(UUID.randomUUID().toString(), convId, "assistant", msg, System.currentTimeMillis(), "Web Search")
                )
                if (speakReply) c.ttsManager.speak(msg, settings.ttsSpeechRate, settings.ttsPitch)
                return@launch
            }

            // 2. Stream AI response (Online or Local GGUF)
            isGenerating = true
            val assistantId = UUID.randomUUID().toString()
            val buffer = StringBuilder()
            val engineTag = if (settings.useOnlineAi) settings.onlineModelName else "Local GGUF"
            c.database.chatDao().insertMessage(
                MessageEntity(assistantId, convId, "assistant", "", System.currentTimeMillis(), engineTag)
            )

            c.userMemory.learnFromInteraction(prompt)
            val memoryBlock = c.userMemory.buildMemorySystemBlock()
            val effectiveSystemPrompt = settings.systemPrompt + memoryBlock

            val historyPairs = c.database.chatDao().getMessagesOnce(convId)
                .filter { it.id != assistantId }
                .map { it.role to it.content }

            var lastDbSyncMs = 0L
            val result = if (settings.useOnlineAi) {
                c.onlineClient.streamCompletion(
                    endpointUrl = settings.onlineEndpointUrl,
                    apiKey = c.settings.getApiKey(),
                    model = settings.onlineModelName,
                    systemPrompt = effectiveSystemPrompt,
                    history = historyPairs,
                    userMessage = prompt
                ) { token ->
                    buffer.append(token)
                    val tNow = System.currentTimeMillis()
                    if (tNow - lastDbSyncMs >= 120L) {
                        lastDbSyncMs = tNow
                        val snapshot = buffer.toString()
                        scope.launch {
                            c.database.chatDao().insertMessage(
                                MessageEntity(assistantId, convId, "assistant", snapshot, System.currentTimeMillis(), engineTag)
                            )
                        }
                    }
                }
            } else {
                c.llamaBridge.generateChatReply(
                    systemPrompt = effectiveSystemPrompt,
                    historyPairs = historyPairs,
                    userMessage = prompt
                ) { token ->
                    buffer.append(token)
                    val tNow = System.currentTimeMillis()
                    if (tNow - lastDbSyncMs >= 120L) {
                        lastDbSyncMs = tNow
                        val snapshot = buffer.toString()
                        scope.launch {
                            c.database.chatDao().insertMessage(
                                MessageEntity(assistantId, convId, "assistant", snapshot, System.currentTimeMillis(), engineTag)
                            )
                        }
                    }
                }.map { Unit }
            }

            isGenerating = false
            if (result.isFailure) {
                val err = result.exceptionOrNull()?.message ?: "Generation failed"
                c.database.chatDao().insertMessage(
                    MessageEntity(assistantId, convId, "assistant", err, System.currentTimeMillis(), "Notice")
                )
            } else {
                val finalContent = buffer.toString()
                c.database.chatDao().insertMessage(
                    MessageEntity(assistantId, convId, "assistant", finalContent, System.currentTimeMillis(), engineTag)
                )
                if (speakReply && finalContent.isNotBlank()) {
                    voiceReply = finalContent
                    c.ttsManager.speak(voiceReply, settings.ttsSpeechRate, settings.ttsPitch)
                }
            }
        }
    }

    AgentBeeTheme(useGoldPrimary = settings.accentPreset == "GOLD_AMBER") {
        if (showSplash) {
            SplashScreen(onFinished = { showSplash = false })
        } else {
            Scaffold(
                containerColor = BeePalette.Obsidian,
                bottomBar = {
                    NavigationBar(containerColor = BeePalette.SurfaceDark) {
                        AppTab.entries.forEach { tab ->
                            val icon = when (tab) {
                                AppTab.CHAT -> Icons.Default.Chat
                                AppTab.VOICE -> Icons.Default.Mic
                                AppTab.MODELS -> Icons.Default.Memory
                                AppTab.HISTORY -> Icons.Default.History
                                AppTab.SETTINGS -> Icons.Default.Settings
                            }
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            ) { innerPadding ->
                androidx.compose.foundation.layout.Box(modifier = Modifier.padding(innerPadding)) {
                    when (currentTab) {
                        AppTab.CHAT -> {
                            val modeLabel = when {
                                settings.useOnlineAi -> "Online · ${settings.onlineModelName}"
                                localState is LocalModelState.Ready -> "Local · ${(localState as LocalModelState.Ready).modelName}"
                                localState is LocalModelState.Loading -> "Loading ${(localState as LocalModelState.Loading).modelName}..."
                                else -> "Offline · Load GGUF in Models"
                            }
                            ChatScreen(
                                messages = messages,
                                isGenerating = isGenerating,
                                modeLabel = modeLabel,
                                pendingAppName = pendingAppMissing?.appQuery,
                                pendingAppOnline = pendingAppMissing?.isOnline ?: true,
                                onInstallPlayStore = {
                                    pendingAppMissing?.let { missing ->
                                        c.deviceControl.openPlayStoreForApp(missing.appQuery)
                                        pendingAppMissing = null
                                    }
                                },
                                onSearchAppWeb = {
                                    pendingAppMissing?.let { missing ->
                                        c.deviceControl.openWebsite(missing.webSearchUri)
                                        pendingAppMissing = null
                                    }
                                },
                                onDismissPendingApp = { pendingAppMissing = null },
                                onSend = { sendUserMessage(it) },
                                onStopGenerating = { c.llamaBridge.cancelGeneration(); isGenerating = false },
                                onRegenerate = { msg ->
                                    val prevUser = messages.lastOrNull { it.role == "user" && it.timestamp <= msg.timestamp }
                                    if (prevUser != null) sendUserMessage(prevUser.content)
                                },
                                onOpenVoice = { currentTab = AppTab.VOICE }
                            )
                        }
                        AppTab.VOICE -> {
                            VoiceAssistantScreen(
                                listenState = listenState,
                                isSpeaking = isSpeaking,
                                transcript = voiceTranscript,
                                replyText = voiceReply,
                                wakePhrase = settings.wakeWordPhrase,
                                onToggleListen = {
                                    if (listenState is VoiceListenState.Listening) {
                                        c.speechManager.stopListening()
                                    } else {
                                        if (!c.speechManager.hasMicPermission()) {
                                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            val activeWhisper = installedAssets.firstOrNull {
                                                it.category == AssetCategory.STT_WHISPER.dbCategory && it.isActive
                                            }
                                            if (settings.sttEngine == "WHISPER_LOCAL" && activeWhisper != null) {
                                                c.speechManager.startWhisperCapture(activeWhisper.filePath) { spoken ->
                                                    voiceTranscript = spoken
                                                    sendUserMessage(spoken, speakReply = true)
                                                }
                                            } else {
                                                c.speechManager.startAndroidRecognition(
                                                    onPartial = { voiceTranscript = it },
                                                    onResult = { spoken ->
                                                        voiceTranscript = spoken
                                                        sendUserMessage(spoken, speakReply = true)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                },
                                onStopSpeaking = { c.ttsManager.stop() }
                            )
                        }
                        AppTab.MODELS -> {
                            ModelVoiceManagerScreen(
                                installedAssets = installedAssets,
                                downloadProgress = downloadProgress,
                                localModelState = localState,
                                availableRamMb = c.llamaBridge.getAvailableRamMb(),
                                totalRamMb = c.llamaBridge.getTotalRamMb(),
                                freeStorageMb = c.modelStorage.getFreeStorageBytes() / (1024L * 1024L),
                                onDownloadItem = { item ->
                                    ModelDownloadWorker.enqueue(activity, item.id)
                                    downloadProgress[item.id] = 1
                                    WorkManager.getInstance(activity)
                                        .getWorkInfosForUniqueWorkLiveData("download_${item.id}")
                                        .observe(activity) { infos ->
                                            val info = infos?.firstOrNull() ?: return@observe
                                            val pct = info.progress.getInt(ModelDownloadWorker.KEY_PROGRESS, -1)
                                            if (pct >= 0) downloadProgress[item.id] = pct
                                            if (info.state == WorkInfo.State.SUCCEEDED || info.state == WorkInfo.State.FAILED || info.state == WorkInfo.State.CANCELLED) {
                                                downloadProgress.remove(item.id)
                                            }
                                        }
                                },
                                onCancelDownload = { itemId ->
                                    ModelDownloadWorker.cancel(activity, itemId)
                                    downloadProgress.remove(itemId)
                                },
                                onImportSafFile = { safPicker.launch(arrayOf("*/*")) },
                                onActivateAsset = { asset ->
                                    scope.launch {
                                        c.modelStorage.activateAsset(asset)
                                        if (asset.category == AssetCategory.LLM_GGUF.dbCategory) {
                                            c.llamaBridge.loadModel(
                                                modelName = asset.name,
                                                file = File(asset.filePath),
                                                nCtx = settings.contextTokens,
                                                nThreads = settings.cpuThreads,
                                                lowRamGuard = settings.lowRamMode
                                            )
                                        }
                                    }
                                },
                                onDeactivateCategory = { cat ->
                                    scope.launch {
                                        c.modelStorage.deactivateCategory(cat)
                                        if (cat == AssetCategory.LLM_GGUF) c.llamaBridge.unloadModel()
                                    }
                                },
                                onDeleteAsset = { asset ->
                                    scope.launch {
                                        if (asset.isActive && asset.category == AssetCategory.LLM_GGUF.dbCategory) {
                                            c.llamaBridge.unloadModel()
                                        }
                                        c.modelStorage.deleteAsset(asset)
                                    }
                                },
                                onPreviewTts = {
                                    c.ttsManager.speak(
                                        "Agent Bee voice engine is calibrated and ready.",
                                        settings.ttsSpeechRate,
                                        settings.ttsPitch
                                    )
                                },
                                onTestMic = { currentTab = AppTab.VOICE }
                            )
                        }
                        AppTab.HISTORY -> {
                            HistoryScreen(
                                conversations = conversations,
                                searchQuery = historySearch,
                                onSearchChange = { historySearch = it },
                                onSelectConversation = { id ->
                                    activeConversationId = id
                                    currentTab = AppTab.CHAT
                                },
                                onDeleteConversation = { id ->
                                    scope.launch {
                                        c.database.chatDao().deleteConversation(id)
                                        if (activeConversationId == id) activeConversationId = null
                                    }
                                },
                                onNewChat = {
                                    activeConversationId = null
                                    currentTab = AppTab.CHAT
                                }
                            )
                        }
                        AppTab.SETTINGS -> {
                            val isLiveCallActive by LiveVoiceCallService.isCallActive.collectAsState()
                            val learnedMemories by c.userMemory.observeMemories().collectAsState(initial = emptyList())
                            SettingsScreen(
                                settings = settings,
                                hasSavedApiKey = c.settings.hasApiKey(),
                                isLiveCallActive = isLiveCallActive,
                                learnedMemories = learnedMemories,
                                onDeleteMemory = { id -> scope.launch { c.userMemory.deleteMemory(id) } },
                                onClearMemories = { scope.launch { c.userMemory.clearAll() } },
                                onToggleBoolean = { k, v -> scope.launch { c.settings.updateBoolean(k, v) } },
                                onUpdateString = { k, v -> scope.launch { c.settings.updateString(k, v) } },
                                onUpdateFloat = { k, v -> scope.launch { c.settings.updateFloat(k, v) } },
                                onUpdateInt = { k, v -> scope.launch { c.settings.updateInt(k, v) } },
                                onSaveApiKey = { c.settings.saveApiKey(it) },
                                onClearApiKey = { c.settings.clearApiKey() },
                                onOpenModelManager = { currentTab = AppTab.MODELS },
                                onToggleLiveCall = { enabled ->
                                    if (enabled && !c.speechManager.hasMicPermission()) {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        val svc = Intent(activity, LiveVoiceCallService::class.java)
                                        if (enabled) {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) activity.startForegroundService(svc)
                                            else activity.startService(svc)
                                        } else {
                                            activity.stopService(svc)
                                        }
                                    }
                                },
                                onRequestMicPermission = { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                onRequestLocationPermission = {
                                    locationPermLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                },
                                onRequestOverlayPermission = {
                                    activity.startActivity(
                                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}"))
                                    )
                                },
                                onRequestNotificationAccess = {
                                    activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                },
                                onRequestAccessibilityAccess = {
                                    activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                },
                                onRequestWriteSettings = {
                                    activity.startActivity(
                                        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${activity.packageName}"))
                                    )
                                },
                                onRequestDndAccess = {
                                    activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                                },
                                onRequestBatteryExemption = {
                                    activity.startActivity(
                                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}"))
                                    )
                                },
                                onOpenInternalSetting = { action, label ->
                                    val res = c.deviceControl.openSettingsScreen(action, label)
                                    if (res is DeviceActionResult.Unsupported) {
                                        Toast.makeText(activity, res.reason, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onStartFloatingOverlay = {
                                    if (!Settings.canDrawOverlays(activity)) {
                                        activity.startActivity(
                                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}"))
                                        )
                                    } else {
                                        val svc = Intent(activity, FloatingAssistantService::class.java)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) activity.startForegroundService(svc)
                                        else activity.startService(svc)
                                    }
                                },
                                onToggleWakeWordService = { enabled ->
                                    if (enabled && !c.speechManager.hasMicPermission()) {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        val svc = Intent(activity, WakeWordForegroundService::class.java)
                                            .putExtra(WakeWordForegroundService.EXTRA_WAKE_PHRASE, settings.wakeWordPhrase)
                                        if (enabled) {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) activity.startForegroundService(svc)
                                            else activity.startService(svc)
                                        } else {
                                            activity.stopService(svc)
                                        }
                                    }
                                },
                                onUnloadLocalModel = { scope.launch { c.llamaBridge.unloadModel() } }
                            )
                        }
                    }
                }
            }
        }
    }
}
