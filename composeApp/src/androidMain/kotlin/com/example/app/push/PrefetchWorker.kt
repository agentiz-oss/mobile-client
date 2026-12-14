package com.example.app.push

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.app.data.initLocalCache

/**
 * Fetches the files a silent `type=prefetch` push named. Runs as a WorkManager job because the
 * messaging service may hold the process for only a few seconds, and because a job can wait for the
 * right network and be retried — which a coroutine inside `onMessageReceived` cannot.
 *
 * Wi-Fi only (`UNMETERED`): a phone should not spend mobile data on files nobody asked to open.
 * A hint is an optimisation, so a failure ends quietly after a few retries; the viewer downloads.
 */
class PrefetchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // The process may have been started by the push alone, with no activity — open the store.
        initLocalCache(applicationContext)
        val data = mapOf(
            Push.KEY_TYPE to "prefetch",
            Push.KEY_TASK to (inputData.getString(Push.KEY_TASK) ?: return Result.success()),
            "files" to (inputData.getString("files") ?: return Result.success()),
        )
        return try {
            handlePrefetchHint(data, budgetMs = 8 * 60_000)
            Result.success()
        } catch (_: Throwable) {
            if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }

    companion object {
        /** Queues a fetch for one task; a newer hint for the same task replaces a waiting one. */
        fun enqueue(context: Context, data: Map<String, String>) {
            val task = data[Push.KEY_TASK] ?: return
            val files = data["files"] ?: return
            val request = OneTimeWorkRequestBuilder<PrefetchWorker>()
                .setInputData(workDataOf(Push.KEY_TASK to task, "files" to files))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("prefetch:$task", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
