package com.agentbee.app.ai.manager

import android.content.Context
import android.net.Uri
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import com.agentbee.app.data.local.InstalledAssetDao
import com.agentbee.app.data.local.InstalledAssetEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID

class ModelStorageManager(
    private val context: Context,
    private val assetDao: InstalledAssetDao
) {

    fun observeInstalledAssets(): Flow<List<InstalledAssetEntity>> = assetDao.observeAllAssets()

    fun getCategoryDir(category: AssetCategory): File {
        val dir = File(context.filesDir, "models/${category.dirName}")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getFreeStorageBytes(): Long {
        val stat = StatFs(context.filesDir.absolutePath)
        return stat.availableBytes
    }

    suspend fun importFromSafUri(uri: Uri, companionUri: Uri? = null): Result<InstalledAssetEntity> =
        withContext(Dispatchers.IO) {
            try {
                val doc = DocumentFile.fromSingleUri(context, uri)
                val fileName = doc?.name ?: "imported_${System.currentTimeMillis()}"
                val lower = fileName.lowercase()

                val category = when {
                    lower.endsWith(".gguf") -> AssetCategory.LLM_GGUF
                    lower.endsWith(".bin") && lower.contains("ggml") || lower.contains("whisper") -> AssetCategory.STT_WHISPER
                    lower.endsWith(".onnx") -> AssetCategory.TTS_PIPER
                    else -> return@withContext Result.failure(
                        IllegalArgumentException("Unsupported model file '$fileName'. Expected .gguf, Whisper ggml .bin, or Piper .onnx")
                    )
                }

                val targetFile = File(getCategoryDir(category), fileName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Cannot open selected SAF URI"))

                if (!validateFileSignature(targetFile, category)) {
                    targetFile.delete()
                    return@withContext Result.failure(
                        IllegalArgumentException("File failed binary header validation for ${category.name}")
                    )
                }

                var companionFilePath: String? = null
                if (category == AssetCategory.TTS_PIPER) {
                    if (companionUri == null) {
                        // Look for already-existing companion .onnx.json in app storage
                        val expectedCompanion = File(getCategoryDir(category), "$fileName.json")
                        if (!expectedCompanion.exists()) {
                            targetFile.delete()
                            return@withContext Result.failure(
                                IllegalArgumentException("Piper .onnx voice requires its companion '$fileName.json' config file.")
                            )
                        }
                        companionFilePath = expectedCompanion.absolutePath
                    } else {
                        val compFile = File(getCategoryDir(category), "$fileName.json")
                        context.contentResolver.openInputStream(companionUri)?.use { input ->
                            FileOutputStream(compFile).use { output -> input.copyTo(output) }
                        }
                        companionFilePath = compFile.absolutePath
                    }
                }

                val sha256 = computeSha256(targetFile)
                val sizeMb = (targetFile.length() / (1024L * 1024L)).toInt()
                val entity = InstalledAssetEntity(
                    id = UUID.randomUUID().toString(),
                    name = fileName,
                    category = category.dbCategory,
                    filePath = targetFile.absolutePath,
                    companionPath = companionFilePath,
                    sizeBytes = targetFile.length(),
                    sha256 = sha256,
                    ramEstimateMb = when (category) {
                        AssetCategory.LLM_GGUF -> (sizeMb * 1.25f).toInt() + 220
                        AssetCategory.STT_WHISPER -> sizeMb + 180
                        AssetCategory.TTS_PIPER -> sizeMb + 120
                    },
                    architecture = when (category) {
                        AssetCategory.LLM_GGUF -> "GGUF"
                        AssetCategory.STT_WHISPER -> "Whisper GGML"
                        AssetCategory.TTS_PIPER -> "Piper ONNX"
                    },
                    isActive = false,
                    installedAt = System.currentTimeMillis()
                )
                assetDao.upsertAsset(entity)
                Result.success(entity)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun validateFileSignature(file: File, category: AssetCategory): Boolean {
        if (!file.exists() || file.length() < 16) return false
        return try {
            FileInputStream(file).use { fis ->
                val header = ByteArray(8)
                if (fis.read(header) < 4) return false
                when (category) {
                    AssetCategory.LLM_GGUF -> {
                        val magic = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
                        magic == 0x46554747 // "GGUF"
                    }
                    AssetCategory.STT_WHISPER -> {
                        val magic = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
                        magic == 0x67676d6c || magic == 0x67676d66 || magic == 0x67676d74 // ggml / ggmf / ggjt
                    }
                    AssetCategory.TTS_PIPER -> {
                        // ONNX protobuf starts with ir_version varint (field 1, wire type 0 -> 0x08)
                        header[0] == 0x08.toByte() || file.length() > 1024 * 1024
                    }
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun activateAsset(asset: InstalledAssetEntity) {
        assetDao.setActiveAsset(asset.category, asset.id)
    }

    suspend fun deactivateCategory(category: AssetCategory) {
        assetDao.deactivateCategory(category.dbCategory)
    }

    suspend fun deleteAsset(asset: InstalledAssetEntity) = withContext(Dispatchers.IO) {
        File(asset.filePath).delete()
        asset.companionPath?.let { File(it).delete() }
        assetDao.deleteAsset(asset.id)
    }
}
