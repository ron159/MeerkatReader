package com.capyreader.app.refresher

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.capyreader.app.preferences.AppPreferences
import com.jocmp.capy.Account
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

class FeedIconWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params), KoinComponent {
    override suspend fun doWork(): Result {
        val accountID = inputData.getString("accountID") ?: return Result.failure()
        if (get<AppPreferences>().accountID.get() != accountID) return Result.success()
        val account = get<Account>()
        if (account.id == accountID) account.refreshFeedIcons()
        return Result.success()
    }

    companion object {
        fun enqueue(context: Context, account: Account, preferences: AppPreferences) {
            if (!account.preferences.autoRefreshFeedIcons.get()) return
            val network = if (preferences.refreshOnWiFiOnly.get()) NetworkType.UNMETERED else NetworkType.CONNECTED
            val request = OneTimeWorkRequestBuilder<FeedIconWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
                .setInputData(workDataOf("accountID" to account.id))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "feed-icons-" + account.id, ExistingWorkPolicy.KEEP, request,
            )
        }
    }
}
