package ru.tgwave.stats.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.tgwave.stats.MainActivity
import ru.tgwave.stats.R
import ru.tgwave.stats.data.StatsRepository
import ru.tgwave.stats.data.WidgetSnapshot
import ru.tgwave.stats.domain.LiveNowPlaying
import ru.tgwave.stats.service.TelegramMediaListenerService
import ru.tgwave.stats.ui.components.loadCachedBitmapSync
import ru.tgwave.stats.ui.components.loadImageBitmap

object VolnaWidgetUpdater {

    const val ACTION_PLAY_PAUSE = "ru.tgwave.stats.widget.ACTION_PLAY_PAUSE"
    const val ACTION_NEXT = "ru.tgwave.stats.widget.ACTION_NEXT"
    const val ACTION_PREV = "ru.tgwave.stats.widget.ACTION_PREV"

    const val EXTRA_WIDGET_ACTION = "volna_widget_action"
    const val EXTRA_TRACK_ARTIST = "volna_widget_artist"
    const val EXTRA_TRACK_TITLE = "volna_widget_title"
    const val EXTRA_TRACK_COVER = "volna_widget_cover"
    const val EXTRA_TRACK_DURATION_MS = "volna_widget_duration_ms"
    const val EXTRA_FOLLOW_LIVE = "volna_widget_follow_live"

    const val NAV_OPEN_LYRICS = "open_lyrics"
    const val NAV_OPEN_LYRICS_LATEST = "open_lyrics_latest"
    const val NAV_OPEN_TRACK = "open_track"
    const val NAV_OPEN_HOME = "open_home"
    const val NAV_PIN_DECK = "pin_widget_deck"
    const val NAV_PIN_MINI = "pin_widget_mini"

    private const val REQ_HOME_DECK = 4101
    private const val REQ_TRACK_DECK = 4102
    private const val REQ_LYRICS_DECK = 4103
    private const val REQ_HOME_MINI = 4201
    private const val REQ_TRACK_MINI = 4202
    private const val REQ_LYRICS_MINI = 4203
    private const val REQ_PLAY_PAUSE = 4301
    private const val REQ_PREV = 4302
    private const val REQ_NEXT = 4303

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var updateJob: Job? = null

    @Volatile
    private var lastLiveSignature: String? = null

    @Volatile
    private var lastSessionRefreshMs: Long = 0L

    fun hasAnyWidgets(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        val deckIds = manager.getAppWidgetIds(ComponentName(context, VolnaDeckWidgetProvider::class.java))
        val miniIds = manager.getAppWidgetIds(ComponentName(context, VolnaMiniWidgetProvider::class.java))
        return deckIds.isNotEmpty() || miniIds.isNotEmpty()
    }

    fun onLiveStateChanged(context: Context, nowPlaying: LiveNowPlaying?) {
        val appContext = context.applicationContext
        val signature = buildString {
            append(nowPlaying?.title.orEmpty()).append('|')
            append(nowPlaying?.artist.orEmpty()).append('|')
            append(nowPlaying?.isPlaying ?: false).append('|')
            append(nowPlaying?.packageName.orEmpty()).append('|')
            append(nowPlaying?.coverUrl.orEmpty()).append('|')
            append(nowPlaying?.artistImageUrl.orEmpty()).append('|')
            append(System.identityHashCode(nowPlaying?.coverBitmap))
        }
        if (signature == lastLiveSignature) return
        lastLiveSignature = signature
        if (!hasAnyWidgets(appContext)) return
        requestUpdate(appContext, delayMs = 150L)
    }

    fun requestUpdate(context: Context, delayMs: Long = 220L) {
        val appContext = context.applicationContext
        if (!hasAnyWidgets(appContext)) return
        updateJob?.cancel()
        updateJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            runCatching {
                updateAllWidgetsSync(appContext)
            }
        }
    }

    suspend fun updateAllWidgetsSync(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val deckIds = manager.getAppWidgetIds(ComponentName(appContext, VolnaDeckWidgetProvider::class.java))
        val miniIds = manager.getAppWidgetIds(ComponentName(appContext, VolnaMiniWidgetProvider::class.java))
        if (deckIds.isEmpty() && miniIds.isEmpty()) return

        val repo = StatsRepository.getInstance(appContext)
        if (repo.liveNowPlaying.value == null) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastSessionRefreshMs > 1500L) {
                lastSessionRefreshMs = now
                TelegramMediaListenerService.refreshActiveSessionsNow(appContext)
            }
        }

        val snapshot = repo.loadWidgetSnapshot()
        val rawCover = resolveCoverBitmap(appContext, snapshot)
        val hasTrack = !snapshot.trackTitle.isNullOrBlank()

        for (id in deckIds) {
            val opts = manager.getAppWidgetOptions(id)
            val widthDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320).takeIf { it > 0 } ?: 320
            val heightDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 152).takeIf { it > 0 } ?: 152
            val rendered = VolnaGadgetRenderer.renderDeck4x2(
                context = appContext,
                snapshot = snapshot,
                rawCover = rawCover,
                widthDp = widthDp,
                heightDp = heightDp
            )
            val views = RemoteViews(appContext.packageName, R.layout.widget_volna_deck)
            views.setImageViewBitmap(R.id.widget_gadget_canvas, rendered)

            val homePi = buildActivityPendingIntent(appContext, REQ_HOME_DECK, NAV_OPEN_HOME, snapshot)
            val trackPi = buildActivityPendingIntent(
                appContext,
                REQ_TRACK_DECK,
                if (hasTrack) NAV_OPEN_TRACK else NAV_OPEN_HOME,
                snapshot
            )
            val lyricsPi = buildActivityPendingIntent(
                appContext,
                REQ_LYRICS_DECK,
                if (hasTrack) NAV_OPEN_LYRICS else NAV_OPEN_HOME,
                snapshot
            )

            views.setOnClickPendingIntent(R.id.widget_root, homePi)
            views.setOnClickPendingIntent(R.id.widget_track_area, trackPi)
            views.setOnClickPendingIntent(R.id.widget_btn_prev, buildActionBroadcastIntent(appContext, REQ_PREV, ACTION_PREV))
            views.setOnClickPendingIntent(R.id.widget_btn_play_pause, buildActionBroadcastIntent(appContext, REQ_PLAY_PAUSE, ACTION_PLAY_PAUSE))
            views.setOnClickPendingIntent(R.id.widget_btn_next, buildActionBroadcastIntent(appContext, REQ_NEXT, ACTION_NEXT))
            views.setOnClickPendingIntent(R.id.widget_btn_lyrics, lyricsPi)
            manager.updateAppWidget(id, views)
        }

        for (id in miniIds) {
            val opts = manager.getAppWidgetOptions(id)
            val widthDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 164).takeIf { it > 0 } ?: 164
            val heightDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 164).takeIf { it > 0 } ?: 164
            val rendered = VolnaGadgetRenderer.renderMini2x2(
                context = appContext,
                snapshot = snapshot,
                rawCover = rawCover,
                widthDp = widthDp,
                heightDp = heightDp
            )
            val views = RemoteViews(appContext.packageName, R.layout.widget_volna_mini)
            views.setImageViewBitmap(R.id.widget_gadget_canvas, rendered)

            val homePi = buildActivityPendingIntent(appContext, REQ_HOME_MINI, NAV_OPEN_HOME, snapshot)
            val trackPi = buildActivityPendingIntent(
                appContext,
                REQ_TRACK_MINI,
                if (hasTrack) NAV_OPEN_TRACK else NAV_OPEN_HOME,
                snapshot
            )
            val lyricsPi = buildActivityPendingIntent(
                appContext,
                REQ_LYRICS_MINI,
                if (hasTrack) NAV_OPEN_LYRICS else NAV_OPEN_HOME,
                snapshot
            )

            views.setOnClickPendingIntent(R.id.widget_root, homePi)
            views.setOnClickPendingIntent(R.id.widget_track_area, trackPi)
            views.setOnClickPendingIntent(R.id.widget_btn_play_pause, buildActionBroadcastIntent(appContext, REQ_PLAY_PAUSE, ACTION_PLAY_PAUSE))
            views.setOnClickPendingIntent(R.id.widget_btn_lyrics, lyricsPi)
            manager.updateAppWidget(id, views)
        }
    }

    private suspend fun resolveCoverBitmap(context: Context, snapshot: WidgetSnapshot): Bitmap? {
        val direct = snapshot.coverBitmap
        if (direct != null && !direct.isRecycled) {
            return if (direct.config == Bitmap.Config.HARDWARE) {
                direct.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                direct
            }
        }
        val url = snapshot.coverUrl?.takeIf { it.isNotBlank() } ?: return null
        loadCachedBitmapSync(context.cacheDir, url)?.let { return it }
        if (url.startsWith("http", ignoreCase = true)) {
            val fetched = runCatching {
                loadImageBitmap(url, context.cacheDir)?.asAndroidBitmap()
            }.getOrNull()
            if (fetched != null && !fetched.isRecycled) {
                return if (fetched.config == Bitmap.Config.HARDWARE) {
                    fetched.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    fetched
                }
            }
        }
        return null
    }

    private fun buildActivityPendingIntent(
        context: Context,
        requestCode: Int,
        navAction: String,
        snapshot: WidgetSnapshot
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_WIDGET_ACTION, navAction)
            putExtra(EXTRA_TRACK_ARTIST, snapshot.trackArtist.orEmpty())
            putExtra(EXTRA_TRACK_TITLE, snapshot.trackTitle.orEmpty())
            putExtra(EXTRA_TRACK_COVER, snapshot.coverUrl.orEmpty())
            putExtra(EXTRA_TRACK_DURATION_MS, snapshot.durationMs)
            putExtra(EXTRA_FOLLOW_LIVE, snapshot.isLive)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildActionBroadcastIntent(
        context: Context,
        requestCode: Int,
        action: String
    ): PendingIntent {
        val intent = Intent(context, VolnaDeckWidgetProvider::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
