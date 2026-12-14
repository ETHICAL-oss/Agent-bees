package com.agentbee.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.agentbee.app.ai.local.LlamaBridge
import com.agentbee.app.ai.manager.ModelStorageManager
import com.agentbee.app.ai.memory.UserMemoryManager
import com.agentbee.app.ai.online.OnlineAiClient
import com.agentbee.app.ai.online.OnlineSearchClient
import com.agentbee.app.data.local.ChatDatabase
import com.agentbee.app.data.preferences.SettingsRepository
import com.agentbee.app.device.DeviceControlManager
import com.agentbee.app.voice.SpeechRecognitionManager
import com.agentbee.app.voice.TextToSpeechManager

class AgentBeeApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        container = AppContainer(this)
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return

        val wakeChannel = NotificationChannel(
            CHANNEL_WAKE_WORD,
            "Hey Bee Wake Word",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Active while background wake-word listening is enabled"
        }

        val overlayChannel = NotificationChannel(
            CHANNEL_FLOATING_BEE,
            "Floating Agent Bee",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the floating assistant button active"
        }

        val downloadChannel = NotificationChannel(
            CHANNEL_DOWNLOADS,
            "Model & Voice Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progress notifications for AI brain, Whisper, and Piper downloads"
        }

        val liveCallChannel = NotificationChannel(
            CHANNEL_LIVE_CALL,
            "Agent Bee Live Voice Call",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Displays ongoing call controls at the top while talking with Agent Bee"
            setSound(null, null)
        }

        manager.createNotificationChannels(
            listOf(wakeChannel, overlayChannel, downloadChannel, liveCallChannel)
        )
    }

    companion object {
        const val CHANNEL_WAKE_WORD = "agent_bee_wake"
        const val CHANNEL_FLOATING_BEE = "agent_bee_overlay"
        const val CHANNEL_DOWNLOADS = "agent_bee_downloads"
        const val CHANNEL_LIVE_CALL = "agent_bee_live_call"
    }
}

class AppContainer(app: Application) {
    val database: ChatDatabase = ChatDatabase.getInstance(app)
    val settings: SettingsRepository = SettingsRepository(app)
    val llamaBridge: LlamaBridge = LlamaBridge(app)
    val onlineClient: OnlineAiClient = OnlineAiClient(app)
    val onlineSearch: OnlineSearchClient = OnlineSearchClient(app)
    val modelStorage: ModelStorageManager = ModelStorageManager(app, database.installedAssetDao())
    val userMemory: UserMemoryManager = UserMemoryManager(database.userMemoryDao())
    val deviceControl: DeviceControlManager = DeviceControlManager(app)
    val speechManager: SpeechRecognitionManager = SpeechRecognitionManager(app)
    val ttsManager: TextToSpeechManager = TextToSpeechManager(app)
}
