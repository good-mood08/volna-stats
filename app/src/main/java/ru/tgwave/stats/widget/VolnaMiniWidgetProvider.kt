package ru.tgwave.stats.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.tgwave.stats.service.TelegramMediaListenerService

class VolnaMiniWidgetProvider : AppWidgetProvider() {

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
                VolnaWidgetUpdater.updateAllWidgetsSync(appContext, force = true)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onEnabled(context: Context) {
        val appContext = context.applicationContext
        TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
        VolnaWidgetUpdater.requestUpdate(appContext, delayMs = 0L, force = true)
    }

    override fun onDisabled(context: Context) {
        if (!VolnaWidgetUpdater.hasAnyWidgets(context.applicationContext)) {
            VolnaWidgetUpdater.releaseCaches()
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        VolnaWidgetUpdater.requestUpdate(context.applicationContext, delayMs = 0L, force = true)
    }
}
