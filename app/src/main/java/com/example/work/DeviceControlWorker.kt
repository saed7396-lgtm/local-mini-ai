package com.example.work

import android.content.Context
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.AppContainer
import com.example.OfflineChatApp
import com.example.devicecontrol.model.DeviceControlPlan
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class DeviceControlWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

  override suspend fun doWork(): Result {
    val rawPlanJson = inputData.getString(KEY_PLAN_JSON).orEmpty()
    if (rawPlanJson.isBlank()) {
      return Result.failure(workDataOf(KEY_RESULT_SUMMARY to "Missing DeviceControlPlan JSON input."))
    }

    val plan =
      runCatching { json.decodeFromString<DeviceControlPlan>(rawPlanJson) }.getOrNull()
        ?: return Result.failure(workDataOf(KEY_RESULT_SUMMARY to "Invalid DeviceControlPlan JSON payload."))

    // Background worker MUST refuse Level 4 or unconfirmed Level 3 tasks silently
    if (plan.blockedReason != null || plan.riskLevel >= 4) {
      return Result.failure(
        workDataOf(KEY_RESULT_SUMMARY to (plan.blockedReason ?: "Level 4 Prohibited task refused in background."))
      )
    }
    val confirmedLevel3 = inputData.getBoolean(KEY_USER_CONFIRMED_LEVEL_3, false)
    if ((plan.riskLevel >= 3 || plan.requiresConfirmation) && !confirmedLevel3) {
      return Result.failure(
        workDataOf(KEY_RESULT_SUMMARY to "Level 3 destructive/sensitive tasks cannot run silently in background without explicit confirmation.")
      )
    }

    return runCatching {
      val appContainer =
        (applicationContext as? OfflineChatApp)?.container ?: AppContainer(applicationContext)
      val report =
        appContainer.deviceControlExecutor.executePlan(
          plan = plan,
          userConfirmedSensitiveActions = confirmedLevel3,
          onProgress = { step, total, label ->
            setProgress(
              workDataOf(
                KEY_PROGRESS_STEP to step,
                KEY_PROGRESS_TOTAL to total,
                KEY_PROGRESS_LABEL to label,
              )
            )
          },
        )
      val reportJson = json.encodeToString(report)
      val outData =
        Data.Builder()
          .putBoolean(KEY_OVERALL_SUCCESS, report.overallSuccess)
          .putString(KEY_RESULT_SUMMARY, report.summary.take(500))
          .putString(KEY_REPORT_JSON, reportJson.take(8000))
          .build()
      if (report.overallSuccess) Result.success(outData) else Result.failure(outData)
    }.getOrElse { err ->
      if (runAttemptCount < 2) Result.retry()
      else Result.failure(workDataOf(KEY_RESULT_SUMMARY to (err.message ?: "Background execution failed.")))
    }
  }

  companion object {
    const val KEY_PLAN_JSON = "plan_json"
    const val KEY_USER_CONFIRMED_LEVEL_3 = "user_confirmed_level_3"
    const val KEY_PROGRESS_STEP = "progress_step"
    const val KEY_PROGRESS_TOTAL = "progress_total"
    const val KEY_PROGRESS_LABEL = "progress_label"
    const val KEY_OVERALL_SUCCESS = "overall_success"
    const val KEY_RESULT_SUMMARY = "result_summary"
    const val KEY_REPORT_JSON = "report_json"
    private const val UNIQUE_WORK_PREFIX = "device_control_job_"

    fun enqueuePlan(
      context: Context,
      plan: DeviceControlPlan,
      userConfirmedLevel3: Boolean = false,
    ): UUID {
      val appCtx = context.applicationContext
      if (!WorkManager.isInitialized()) {
        WorkManager.initialize(appCtx, Configuration.Builder().build())
      }
      val json = Json { encodeDefaults = true }
      val request =
        OneTimeWorkRequestBuilder<DeviceControlWorker>()
          .setInputData(
            workDataOf(
              KEY_PLAN_JSON to json.encodeToString(plan),
              KEY_USER_CONFIRMED_LEVEL_3 to userConfirmedLevel3,
            )
          )
          .addTag("device_control")
          .build()
      WorkManager.getInstance(appCtx).enqueueUniqueWork(
        "$UNIQUE_WORK_PREFIX${plan.planId}",
        ExistingWorkPolicy.REPLACE,
        request,
      )
      return request.id
    }

    fun cancelWork(context: Context, workId: UUID) {
      val appCtx = context.applicationContext
      if (WorkManager.isInitialized()) {
        WorkManager.getInstance(appCtx).cancelWorkById(workId)
      }
    }
  }
}
