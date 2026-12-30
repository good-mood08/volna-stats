package ru.tgwave.stats.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.tgwave.stats.data.StatsRepository
import ru.tgwave.stats.service.TelegramMediaListenerService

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

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        when (intent.action) {
            VolnaWidgetUpdater.ACTION_PLAY_PAUSE -> {
                val pending = goAsync()
                receiverScope.launch {
                    try {
                        if (StatsRepository.getInstance(appContext).liveNowPlaying.value == null) {
                            TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                            delay(150L)
                            if (StatsRepository.getInstance(appContext).liveNowPlaying.value == null) {
                                VolnaWidgetUpdater.updateAllWidgetsSync(appContext, force = true)
                                return@launch
                            }
                        }
                        val isEjected = WidgetPrefs.isEjected(appContext)
                        if (isEjected) {
                            launch {
                                if (!TelegramMediaListenerService.setPlaybackPlaying(true)) {
                                    TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                                    delay(180L)
                                    TelegramMediaListenerService.setPlaybackPlaying(true)
                                }
                            }
                            VolnaWidgetUpdater.playEjectAnimation(appContext, forceInsert = true, playAfterInsert = true)
                        } else {
                            val targetPlaying = VolnaWidgetUpdater.resolveNextPlayTarget(appContext)
                            launch {
                                if (!TelegramMediaListenerService.setPlaybackPlaying(targetPlaying)) {
                                    TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                                    delay(180L)
                                    TelegramMediaListenerService.setPlaybackPlaying(targetPlaying)
                                }
                            }
                            VolnaWidgetUpdater.playPlayPauseAnimation(appContext, targetPlaying)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
            VolnaWidgetUpdater.ACTION_NEXT -> {
                val pending = goAsync()
                receiverScope.launch {
                    try {
                        if (StatsRepository.getInstance(appContext).liveNowPlaying.value == null) {
                            TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                            delay(150L)
                            if (StatsRepository.getInstance(appContext).liveNowPlaying.value == null) {
                                VolnaWidgetUpdater.updateAllWidgetsSync(appContext, force = true)
                                return@launch
                            }
                        }
                        launch {
                            if (!TelegramMediaListenerService.skipToNext()) {
                                TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                            }
                        }
                        VolnaWidgetUpdater.playTrackSwapAnimation(appContext, pressedKeyIndex = 2)
                    } finally {
                        pending.finish()
                    }
                }
            }
            VolnaWidgetUpdater.ACTION_PREV -> {
                val pending = goAsync()
                receiverScope.launch {
                    try {
                        if (StatsRepository.getInstance(appContext).liveNowPlaying.value == null) {
                            TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                            delay(150L)
                            if (StatsRepository.getInstance(appContext).liveNowPlaying.value == null) {
                                VolnaWidgetUpdater.updateAllWidgetsSync(appContext, force = true)
                                return@launch
                            }
                        }
                        launch {
                            if (!TelegramMediaListenerService.skipToPrevious()) {
                                TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                            }
                        }
                        VolnaWidgetUpdater.playTrackSwapAnimation(appContext, pressedKeyIndex = 0)
                    } finally {
                        pending.finish()
                    }
                }
            }
            VolnaWidgetUpdater.ACTION_TOGGLE_SIDE -> {
                val pending = goAsync()
                receiverScope.launch {
                    try {
                        VolnaWidgetUpdater.playSideFlipAnimation(appContext)
                    } finally {
                        pending.finish()
                    }
                }
            }
            VolnaWidgetUpdater.ACTION_EJECT -> {
                val pending = goAsync()
                receiverScope.launch {
                    try {
                        if (StatsRepository.getInstance(appContext).liveNowPlaying.value == null) {
                            TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
                            delay(150L)
                            if (StatsRepository.getInstance(appContext).liveNowPlaying.value == null) {
                                VolnaWidgetUpdater.updateAllWidgetsSync(appContext, force = true)
                                return@launch
                            }
                        }
                        VolnaWidgetUpdater.playEjectAnimation(appContext)
                    } finally {
                        pending.finish()
                    }
                }
            }
            else -> super.onReceive(context, intent)
        }
    }
}
