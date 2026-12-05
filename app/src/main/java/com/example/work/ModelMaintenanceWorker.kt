package com.example.work

import android.content.Context
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.database.OfflineChatDatabase
import com.example.data.repositories.ModelRepository
import java.util.concurrent.TimeUnit

class ModelMaintenanceWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    return runCatching {
      val db = OfflineChatDatabase.getInstance(applicationContext)
      val repo = ModelRepository(applicationContext, db.localModelDao())
      repo.discoverLocalModels()
      Result.success()
    }.getOrElse { Result.retry() }
  }

  companion object {
    private const val WORK_NAME = "offline_chat_model_maintenance"

    fun schedule(context: Context) {
      runCatching {
        val appCtx = context.applicationContext
        if (!WorkManager.isInitialized()) {
          WorkManager.initialize(appCtx, Configuration.Builder().build())
        }
        val request =
          PeriodicWorkRequestBuilder<ModelMaintenanceWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(appCtx).enqueueUniquePeriodicWork(
          WORK_NAME,
          ExistingPeriodicWorkPolicy.KEEP,
          request,
        )
      }
    }
  }
}
