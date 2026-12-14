package com.agentbee.app.ai.memory

import com.agentbee.app.data.local.UserMemoryDao
import com.agentbee.app.data.local.UserMemoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.UUID

class UserMemoryManager(private val memoryDao: UserMemoryDao) {

    fun observeMemories(): Flow<List<UserMemoryEntity>> = memoryDao.observeMemories()

    suspend fun buildMemorySystemBlock(): String = withContext(Dispatchers.IO) {
        val items = memoryDao.getAllOnce().take(30)
        if (items.isEmpty()) return@withContext ""

        val grouped = items.groupBy { it.category }
        buildString {
            append("\n\nCONTINUITY MEMORY ABOUT THIS USER (Always respect these learned traits, preferences, and boundaries across sessions):")
            grouped.forEach { (category, entries) ->
                append("\n[$category]")
                entries.forEach { entry ->
                    append("\n- ${entry.content} (observed ${entry.reinforcements}x)")
                }
            }
        }
    }

    suspend fun learnFromInteraction(userMessage: String) = withContext(Dispatchers.IO) {
        val text = userMessage.trim()
        if (text.length < 4) return@withContext

        val candidates = mutableListOf<Pair<String, String>>()
        val lower = text.lowercase()

        // Explicit Likes
        Regex("(?i)\\b(?:i really like|i like|i love|i enjoy)\\s+([^.!?\n]{3,90})")
            .findAll(text)
            .forEach { candidates.add("LIKE" to "Likes ${it.groupValues[1].trim()}") }

        // Explicit Dislikes / Boundaries ("what I don't like / shouldn't do")
        Regex("(?i)\\b(?:i hate|i dislike|i don't like|do not|don't ever|never|stop)\\s+([^.!?\n]{3,90})")
            .findAll(text)
            .forEach { candidates.add("DISLIKE" to "Dislikes / Avoid: ${it.groupValues[0].trim()}") }

        // Preferences
        Regex("(?i)\\b(?:i prefer|always|please make sure|from now on)\\s+([^.!?\n]{3,90})")
            .findAll(text)
            .forEach { candidates.add("PREFERENCE" to it.groupValues[0].trim()) }

        // Identity / Business Facts
        Regex("(?i)\\b(?:my name is|i am a|i work as|my business is|call me)\\s+([^.!?\n]{2,80})")
            .findAll(text)
            .forEach { candidates.add("FACT" to it.groupValues[0].trim()) }

        // Behavioral habit tracking (routine actions + time of day)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val period = when (hour) {
            in 5..11 -> "morning"
            in 12..16 -> "afternoon"
            in 17..21 -> "evening"
            else -> "night"
        }
        when {
            lower.contains("whatsapp") || lower.contains("facebook") || lower.contains("client") || lower.contains("business") ->
                candidates.add("BEHAVIOR" to "Frequently handles business/client messaging during the $period")
            lower.contains("timer") || lower.contains("alarm") || lower.contains("remind") ->
                candidates.add("BEHAVIOR" to "Uses Agent Bee for scheduling timers/reminders in the $period")
            lower.contains("brightness") || lower.contains("volume") || lower.contains("isolation") ->
                candidates.add("BEHAVIOR" to "Uses hands-free device/environment adjustments in the $period")
        }

        if (candidates.isEmpty()) return@withContext

        val existing = memoryDao.getAllOnce()
        val now = System.currentTimeMillis()
        for ((cat, content) in candidates) {
            val normalized = content.lowercase()
            val match = existing.firstOrNull {
                it.category == cat && (
                    it.content.lowercase() == normalized ||
                        it.content.lowercase().contains(normalized) ||
                        normalized.contains(it.content.lowercase())
                    )
            }
            if (match != null) {
                memoryDao.upsertMemory(
                    match.copy(
                        reinforcements = match.reinforcements + 1,
                        lastObservedAt = now
                    )
                )
            } else {
                memoryDao.upsertMemory(
                    UserMemoryEntity(
                        id = UUID.randomUUID().toString(),
                        category = cat,
                        content = content,
                        reinforcements = 1,
                        createdAt = now,
                        lastObservedAt = now
                    )
                )
            }
        }
    }

    suspend fun addManualMemory(category: String, content: String) = withContext(Dispatchers.IO) {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        memoryDao.upsertMemory(
            UserMemoryEntity(
                id = UUID.randomUUID().toString(),
                category = category,
                content = trimmed,
                reinforcements = 1,
                createdAt = now,
                lastObservedAt = now
            )
        )
    }

    suspend fun deleteMemory(id: String) = withContext(Dispatchers.IO) {
        memoryDao.deleteMemory(id)
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        memoryDao.clearAll()
    }
}
