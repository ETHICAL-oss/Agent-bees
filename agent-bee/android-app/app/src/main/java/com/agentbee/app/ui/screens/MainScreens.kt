package com.agentbee.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agentbee.app.data.local.ConversationEntity
import com.agentbee.app.data.local.MessageEntity
import com.agentbee.app.ui.AnimatedBeeLogo
import com.agentbee.app.ui.BeePalette
import com.agentbee.app.voice.VoiceListenState
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(onFinished: () -> Unit) {
    LaunchedEffect(Unit) {
        delay(1200L)
        onFinished()
    }
    Box(
        modifier = Modifier.fillMaxSize().background(BeePalette.Obsidian),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedBeeLogo(size = 112.dp, isActive = true)
            Spacer(modifier = Modifier.height(20.dp))
            Text("AGENT BEE", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = BeePalette.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            Text("Local & Online AI Personal Assistant", fontSize = 14.sp, color = BeePalette.GoldAccent)
        }
    }
}

@Composable
fun ChatScreen(
    messages: List<MessageEntity>,
    isGenerating: Boolean,
    modeLabel: String,
    pendingAppName: String? = null,
    pendingAppOnline: Boolean = true,
    onInstallPlayStore: () -> Unit = {},
    onSearchAppWeb: () -> Unit = {},
    onDismissPendingApp: () -> Unit = {},
    onSend: (String) -> Unit,
    onStopGenerating: () -> Unit,
    onRegenerate: (MessageEntity) -> Unit,
    onOpenVoice: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize().background(BeePalette.Obsidian)) {
        // Active Engine Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BeePalette.SurfaceDark)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(modeLabel, color = BeePalette.NeonGreen, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (isGenerating) {
                Button(
                    onClick = onStopGenerating,
                    colors = ButtonDefaults.buttonColors(containerColor = BeePalette.Danger)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop")
                    Spacer(Modifier.width(4.dp))
                    Text("Stop")
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AnimatedBeeLogo(size = 76.dp, isActive = false)
                        Spacer(Modifier.height(14.dp))
                        Text("Ready when you are", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = BeePalette.TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text("Ask anything, load a local GGUF brain, or run Android controls like 'Turn on flashlight'.", color = BeePalette.TextMuted, fontSize = 13.sp)
                    }
                }
            }
            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isUser) BeePalette.SurfaceElevated else BeePalette.SurfaceDark)
                        .border(1.dp, if (isUser) BeePalette.GoldAccent.copy(alpha = 0.35f) else BeePalette.BorderHairline, RoundedCornerShape(14.dp))
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (isUser) "You" else "Agent Bee · ${msg.engineTag}",
                            color = if (isUser) BeePalette.GoldAccent else BeePalette.NeonGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row {
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("AgentBee", msg.content))
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = BeePalette.TextMuted, modifier = Modifier.size(16.dp))
                            }
                            if (!isUser) {
                                IconButton(
                                    onClick = { onRegenerate(msg) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Regenerate", tint = BeePalette.TextMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(msg.content, color = BeePalette.TextPrimary, fontSize = 15.sp, lineHeight = 22.sp)
                }
            }
        }

        if (pendingAppName != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BeePalette.SurfaceElevated)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (pendingAppOnline) "'$pendingAppName' not installed" else "'$pendingAppName' missing (Offline)",
                    color = BeePalette.GoldAccent,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                if (pendingAppOnline) {
                    Button(
                        onClick = onInstallPlayStore,
                        colors = ButtonDefaults.buttonColors(containerColor = BeePalette.NeonGreen, contentColor = BeePalette.Obsidian)
                    ) {
                        Text("Play Store", fontSize = 12.sp)
                    }
                    Button(
                        onClick = onSearchAppWeb,
                        colors = ButtonDefaults.buttonColors(containerColor = BeePalette.GoldAccent, contentColor = BeePalette.Obsidian)
                    ) {
                        Text("Web", fontSize = 12.sp)
                    }
                }
                IconButton(onClick = onDismissPendingApp) {
                    Icon(Icons.Default.Delete, contentDescription = "Dismiss", tint = BeePalette.TextMuted)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BeePalette.SurfaceDark)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenVoice) {
                Icon(Icons.Default.Mic, contentDescription = "Voice Input", tint = BeePalette.GoldAccent)
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Message Agent Bee...", color = BeePalette.TextMuted) },
                modifier = Modifier.weight(1f),
                maxLines = 4
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val trimmed = input.trim()
                    if (trimmed.isNotEmpty() && !isGenerating) {
                        input = ""
                        onSend(trimmed)
                    }
                }
            ) {
                Icon(Icons.Default.Send, contentDescription = "Send", tint = BeePalette.NeonGreen)
            }
        }
    }
}

@Composable
fun VoiceAssistantScreen(
    listenState: VoiceListenState,
    isSpeaking: Boolean,
    transcript: String,
    replyText: String,
    wakePhrase: String,
    onToggleListen: () -> Unit,
    onStopSpeaking: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().background(BeePalette.Obsidian).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Voice Assistant", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BeePalette.TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text("Wake word: \"$wakePhrase\"", color = BeePalette.GoldAccent, fontSize = 13.sp)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedBeeLogo(
                size = 136.dp,
                isActive = listenState is VoiceListenState.Listening || isSpeaking
            )
            Spacer(Modifier.height(20.dp))
            val statusLabel = when {
                isSpeaking -> "Speaking response..."
                listenState is VoiceListenState.Listening -> "Listening..."
                listenState is VoiceListenState.Processing -> "Processing speech..."
                listenState is VoiceListenState.Error -> listenState.reason
                else -> "Tap microphone to speak"
            }
            Text(statusLabel, color = BeePalette.NeonGreen, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (transcript.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text("You: $transcript", color = BeePalette.TextPrimary, fontSize = 14.sp)
            }
            if (replyText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(replyText, color = BeePalette.TextMuted, fontSize = 14.sp)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(
                onClick = onToggleListen,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (listenState is VoiceListenState.Listening) BeePalette.Danger else BeePalette.NeonGreen,
                    contentColor = BeePalette.Obsidian
                )
            ) {
                Icon(Icons.Default.Mic, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (listenState is VoiceListenState.Listening) "Stop Listening" else "Speak Now")
            }
            if (isSpeaking) {
                Button(
                    onClick = onStopSpeaking,
                    colors = ButtonDefaults.buttonColors(containerColor = BeePalette.GoldAccent, contentColor = BeePalette.Obsidian)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Stop Speaking")
                }
            }
        }
    }
}

@Composable
fun HistoryScreen(
    conversations: List<ConversationEntity>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onNewChat: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(BeePalette.Obsidian).padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Chat History", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BeePalette.TextPrimary)
            Button(
                onClick = onNewChat,
                colors = ButtonDefaults.buttonColors(containerColor = BeePalette.NeonGreen, contentColor = BeePalette.Obsidian)
            ) {
                Text("New Chat")
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search conversations...", color = BeePalette.TextMuted) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(conversations, key = { it.id }) { conv ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(BeePalette.SurfaceDark)
                        .border(1.dp, BeePalette.BorderHairline, RoundedCornerShape(12.dp))
                        .clickable { onSelectConversation(conv.id) }
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(conv.title, color = BeePalette.TextPrimary, fontWeight = FontWeight.Medium)
                        Text(conv.engineMode, color = BeePalette.TextMuted, fontSize = 12.sp)
                    }
                    IconButton(onClick = { onDeleteConversation(conv.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = BeePalette.Danger)
                    }
                }
            }
        }
    }
}
