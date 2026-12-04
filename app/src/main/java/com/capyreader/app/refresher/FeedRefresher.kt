package com.capyreader.app.refresher

import android.content.Context
import com.capyreader.app.ai.ArticleAiPreviewWorker
import com.capyreader.app.ai.ArticleAiRuleWorker
import com.capyreader.app.ai.canRunBackgroundPreviews
import com.capyreader.app.articleimages.ArticleImageCacheCleaner
import com.capyreader.app.articleimages.ArticleImagePreloader
import com.capyreader.app.common.isOnWifi
import com.capyreader.app.notifications.NotificationHelper
import com.capyreader.app.preferences.AppPreferences
import com.capyreader.app.ui.widget.WidgetUpdater
import com.jocmp.capy.Account
import com.jocmp.capy.common.TimeHelpers
import com.jocmp.capy.logging.CapyLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent

class FeedRefresher(
    private val account: Account,
    private val appContext: Context,
    private val notificationHelper: NotificationHelper,
    private val appPreferences: AppPreferences,
    private val articleImagePreloader: ArticleImagePreloader,
    private val articleImageCacheCleaner: ArticleImageCacheCleaner,
) : KoinComponent {
    suspend fun refresh() {
        if (appPreferences.refreshOnWiFiOnly.get() && !appContext.isOnWifi()) {
            CapyLog.info("refresh_skipped_mobile", mapOf("type" to "background"))
            return
        }

        val since = TimeHelpers.nowUTC()

        return withContext(Dispatchers.IO) {
            val refreshSucceeded = account.refresh().isSuccess
            FeedIconWorker.enqueue(appContext, account, appPreferences)
            articleImageCacheCleaner.cleanup()
            articleImagePreloader.enqueue()
            enqueueAiPreviewWorker()
            if (refreshSucceeded) {
                ArticleAiRuleWorker.enqueueIfEligible(
                    context = appContext,
                    appPreferences = appPreferences,
                    rules = { account.preferences.automationRules.get() },
                )
            }
            notificationHelper.notify(since = since)
            WidgetUpdater.update(appContext)
        }
    }

    private fun enqueueAiPreviewWorker() {
        val aiOptions = appPreferences.aiOptions
        if (!aiOptions.canRunBackgroundPreviews()) {
            return
        }

        ArticleAiPreviewWorker.enqueue(
            context = appContext,
            wiFiOnly = aiOptions.backgroundPreviewsOnWiFiOnly.get(),
            requiresCharging = aiOptions.backgroundPreviewsRequireCharging.get(),
        )
    }
}
