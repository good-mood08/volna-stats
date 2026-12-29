package ru.tgwave.stats.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.tgwave.stats.MainActivity
import ru.tgwave.stats.data.StatsRepository
import ru.tgwave.stats.service.TelegramMediaListenerService
import ru.tgwave.stats.service.TrackLaunchHelper

class VolnaDeckWidgetProvider : AppWidgetProvider() {

    private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val appContext = context.applicationContext
        TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
        val pending = goAsync()
        receiverScope.launch {
            try {
                VolnaWidgetUpdater.updateAllWidgetsSync(appContext)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onEnabled(context: Context) {
        val appContext = context.applicationContext
        TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
        VolnaWidgetUpdater.requestUpdate(appContext, delayMs = 0L)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        VolnaWidgetUpdater.requestUpdate(context.applicationContext, delayMs = 0L)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        when (intent.action) {
            VolnaWidgetUpdater.ACTION_PLAY_PAUSE -> {
                val handled = TelegramMediaListenerService.togglePlayPause()
                if (handled) {
                    VolnaWidgetUpdater.requestUpdate(appContext, delayMs = 350L)
                } else {
                    TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                    val pending = goAsync()
                    receiverScope.launch {
                        try {
                            val repo = StatsRepository.getInstance(appContext)
                            val snap = repo.loadWidgetSnapshot()
                            if (!snap.trackTitle.isNullOrBlank()) {
                                TrackLaunchHelper.openTrack(
                                    context = appContext,
                                    artist = snap.trackArtist.orEmpty(),
                                    title = snap.trackTitle,
                                    preferredPackage = snap.sourcePackage,
                                    telegramBotUsername = repo.telegramMusicBot.value
                                )
                            } else {
                                val openApp = Intent(appContext, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                }
                                runCatching { appContext.startActivity(openApp) }
                            }
                            VolnaWidgetUpdater.requestUpdate(appContext, delayMs = 350L)
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
            VolnaWidgetUpdater.ACTION_NEXT -> {
                if (!TelegramMediaListenerService.skipToNext()) {
                    TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                }
                VolnaWidgetUpdater.requestUpdate(appContext, delayMs = 350L)
            }
            VolnaWidgetUpdater.ACTION_PREV -> {
                if (!TelegramMediaListenerService.skipToPrevious()) {
                    TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                }
                VolnaWidgetUpdater.requestUpdate(appContext, delayMs = 350L)
            }
            else -> super.onReceive(context, intent)
        }
    }
}
