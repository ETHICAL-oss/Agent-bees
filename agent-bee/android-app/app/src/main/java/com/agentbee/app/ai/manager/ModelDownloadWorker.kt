package com.agentbee.app.ai.manager

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.agentbee.app.AgentBeeApplication
import com.agentbee.app.data.local.ChatDatabase
import com.agentbee.app.data.local.InstalledAssetEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val itemId = inputData.getString(KEY_ITEM_ID) ?: return@withContext Result.failure()
        val item = ModelCatalog.entries.find { it.id == itemId }
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Model not found in catalog"))

        val database = ChatDatabase.getInstance(applicationContext)
        val storage = ModelStorageManager(applicationContext, database.installedAssetDao())

        val requiredBytes = item.approxSizeMb.toLong() * 1024L * 1024L
        if (storage.getFreeStorageBytes() < requiredBytes + 128L * 1024L * 1024L) {
            return@withContext Result.failure(
                workDataOf(KEY_ERROR to "Insufficient internal storage space for ${item.name}")
            )
        }

        setForeground(createForegroundInfo(item.name, 0))

        val destDir = storage.getCategoryDir(item.category)
        val tempFile = File(destDir, "${item.fileName}.part")
        val targetFile = File(destDir, item.fileName)

        return@withContext try {
            fetchWithRangeResume(item.downloadUrl, tempFile) { percent ->
                setProgress(workDataOf(KEY_PROGRESS to percent, KEY_ITEM_ID to itemId))
                setForeground(createForegroundInfo(item.name, percent))
            }

            if (!storage.validateFileSignature(tempFile, item.category)) {
                tempFile.delete()
                return@withContext Result.failure(
                    workDataOf(KEY_ERROR to "Integrity verification failed for ${item.fileName}")
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            var companionPath: String? = null
            if (item.companionDownloadUrl != null && item.companionFileName != null) {
                val companionTarget = File(destDir, item.companionFileName)
                val companionTemp = File(destDir, "${item.companionFileName}.part")
                fetchWithRangeResume(item.companionDownloadUrl, companionTemp) {}
                companionTemp.renameTo(companionTarget)
                companionPath = companionTarget.absolutePath
            }

            val digest = storage.computeSha256(targetFile)
            database.installedAssetDao().upsertAsset(
                InstalledAssetEntity(
                    id = item.id,
                    name = item.name,
                    category = item.category.dbCategory,
                    filePath = targetFile.absolutePath,
                    companionPath = companionPath,
                    sizeBytes = targetFile.length(),
                    sha256 = digest,
                    ramEstimateMb = item.ramRequiredMb,
                    architecture = item.architecture,
                    isActive = false,
                    installedAt = System.currentTimeMillis()
                )
            )
            Result.success(workDataOf(KEY_ITEM_ID to itemId))
        } catch (ex: Exception) {
            Result.failure(workDataOf(KEY_ERROR to (ex.message ?: "Download failed")))
        }
    }

    private suspend fun fetchWithRangeResume(
        url: String,
        partialFile: File,
        onPercent: suspend (Int) -> Unit
    ) {
        val resumeOffset = if (partialFile.exists()) partialFile.length() else 0L
        val requestBuilder = Request.Builder().url(url)
        if (resumeOffset > 0L) {
            requestBuilder.addHeader("Range", "bytes=$resumeOffset-")
        }

        httpClient.newCall(requestBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                throw IllegalStateException("HTTP ${resp.code} while fetching asset")
            }

            val resuming = resp.code == 206
            val body = resp.body ?: throw IllegalStateException("Response body missing")
            val remainingLength = body.contentLength()
            val expectedTotal = if (resuming && remainingLength > 0) resumeOffset + remainingLength else remainingLength
            var bytesWritten = if (resuming) resumeOffset else 0L

            FileOutputStream(partialFile, resuming).use { out ->
                body.byteStream().use { stream ->
                    val chunk = ByteArray(32 * 1024)
                    var lastEmitMs = 0L
                    while (!isStopped) {
                        val readCount = stream.read(chunk)
                        if (readCount <= 0) break
                        out.write(chunk, 0, readCount)
                        bytesWritten += readCount
                        val now = System.currentTimeMillis()
                        if (expectedTotal > 0 && now - lastEmitMs > 350L) {
                            lastEmitMs = now
                            val pct = ((bytesWritten * 100L) / expectedTotal).toInt().coerceIn(0, 100)
                            onPercent(pct)
                        }
                    }
                }
            }

            if (isStopped) {
                throw InterruptedException("Paused or cancelled by user")
            }
            onPercent(100)
        }
    }

    private fun createForegroundInfo(title: String, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, AgentBeeApplication.CHANNEL_DOWNLOADS)
            .setContentTitle("Agent Bee · $title")
            .setContentText("Downloading $progress%")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setProgress(100, progress, progress == 0)
            .build()

        return ForegroundInfo(
            title.hashCode(),
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    companion object {
        const val KEY_ITEM_ID = "item_id"
        const val KEY_PROGRESS = "progress"
        const val KEY_ERROR = "error"

        fun enqueue(context: Context, itemId: String) {
            val work = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setInputData(Data.Builder().putString(KEY_ITEM_ID, itemId).build())
                .addTag("download_$itemId")
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "download_$itemId",
                ExistingWorkPolicy.REPLACE,
                work
            )
        }

        fun cancel(context: Context, itemId: String) {
            WorkManager.getInstance(context).cancelUniqueWork("download_$itemId")
        }
    }
}
