package ru.tgwave.stats.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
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
import kotlin.math.abs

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

    private val fallbackGradients = listOf(
        Color.parseColor("#FFFED42B") to Color.parseColor("#FFFF6B35"),
        Color.parseColor("#FFFF4D6D") to Color.parseColor("#FF7B61FF"),
        Color.parseColor("#FF00D2FF") to Color.parseColor("#FF7B61FF"),
        Color.parseColor("#FF00E5A3") to Color.parseColor("#FF0099FF"),
        Color.parseColor("#FFC77DFF") to Color.parseColor("#FFFF4D6D"),
        Color.parseColor("#FFFF9F1C") to Color.parseColor("#FFE71D36")
    )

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
        val accentColor = if (rawCover != null) extractAccentColor(rawCover) else Color.parseColor("#FFFFE01B")

        val coverDeck = renderRoundedCover(
            raw = rawCover,
            fallbackTitle = snapshot.trackArtist ?: snapshot.trackTitle ?: "Волна",
            sizePx = 160,
            radiusPx = 28f
        )
        val coverMini = renderRoundedCover(
            raw = rawCover,
            fallbackTitle = snapshot.trackArtist ?: snapshot.trackTitle ?: "Волна",
            sizePx = 120,
            radiusPx = 24f
        )
        val glowAlpha = if (snapshot.isLive && snapshot.isPlaying) 68 else 46
        val chassisDeck = renderDeckChassisBitmap(
            width = 540,
            height = 260,
            cornerRadiusPx = 42f,
            accentColor = accentColor,
            glowAlpha = glowAlpha,
            glowCenterX = 0.14f,
            glowCenterY = 0.36f,
            showSpeakerGrille = true
        )
        val chassisMini = renderDeckChassisBitmap(
            width = 320,
            height = 320,
            cornerRadiusPx = 46f,
            accentColor = accentColor,
            glowAlpha = glowAlpha,
            glowCenterX = 0.24f,
            glowCenterY = 0.24f,
            showSpeakerGrille = false
        )

        if (deckIds.isNotEmpty()) {
            val deckViews = buildDeckViews(appContext, snapshot, coverDeck, chassisDeck)
            manager.updateAppWidget(deckIds, deckViews)
        }
        if (miniIds.isNotEmpty()) {
            val miniViews = buildMiniViews(appContext, snapshot, coverMini, chassisMini)
            manager.updateAppWidget(miniIds, miniViews)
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

    private fun buildDeckViews(
        context: Context,
        snapshot: WidgetSnapshot,
        coverBitmap: Bitmap,
        chassisBitmap: Bitmap
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_volna_deck)
        views.setImageViewBitmap(R.id.widget_ambient_glow, chassisBitmap)
        views.setImageViewBitmap(R.id.widget_cover, coverBitmap)

        val hasTrack = !snapshot.trackTitle.isNullOrBlank()
        val sourceSuffix = snapshot.sourceLabel?.takeIf { it.isNotBlank() }?.let { " · ${it.uppercase()}" }.orEmpty()

        when {
            snapshot.isLive && snapshot.isPlaying -> {
                views.setImageViewResource(R.id.widget_status_led, R.drawable.widget_led_live)
                views.setTextViewText(R.id.widget_status_text, "В ЭФИРЕ$sourceSuffix")
                views.setTextColor(R.id.widget_status_text, Color.parseColor("#FFFFE01B"))
            }
            snapshot.isLive -> {
                views.setImageViewResource(R.id.widget_status_led, R.drawable.widget_led_paused)
                views.setTextViewText(R.id.widget_status_text, "НА ПАУЗЕ$sourceSuffix")
                views.setTextColor(R.id.widget_status_text, Color.parseColor("#FF00D2FF"))
            }
            hasTrack -> {
                views.setImageViewResource(R.id.widget_status_led, R.drawable.widget_led_idle)
                views.setTextViewText(R.id.widget_status_text, "ПОСЛЕДНИЙ ТРЕК$sourceSuffix")
                views.setTextColor(R.id.widget_status_text, Color.parseColor("#FF9FA4B5"))
            }
            else -> {
                views.setImageViewResource(R.id.widget_status_led, R.drawable.widget_led_idle)
                views.setTextViewText(R.id.widget_status_text, "ВОЛНА")
                views.setTextColor(R.id.widget_status_text, Color.parseColor("#FF9FA4B5"))
            }
        }

        views.setTextViewText(R.id.widget_today_minutes, "${snapshot.todayMinutes} мин")
        bindStreakPill(views, snapshot)

        views.setTextViewText(
            R.id.widget_track_title,
            snapshot.trackTitle?.takeIf { it.isNotBlank() } ?: "Включи музыку"
        )
        views.setTextViewText(
            R.id.widget_track_artist,
            snapshot.trackArtist?.takeIf { it.isNotBlank() } ?: "Волна подхватит эфир"
        )

        views.setImageViewResource(
            R.id.widget_play_pause_icon,
            if (snapshot.isLive && snapshot.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
        )

        val homePi = buildActivityPendingIntent(context, REQ_HOME_DECK, NAV_OPEN_HOME, snapshot)
        val trackPi = buildActivityPendingIntent(
            context,
            REQ_TRACK_DECK,
            if (hasTrack) NAV_OPEN_TRACK else NAV_OPEN_HOME,
            snapshot
        )
        val lyricsPi = buildActivityPendingIntent(
            context,
            REQ_LYRICS_DECK,
            if (hasTrack) NAV_OPEN_LYRICS else NAV_OPEN_HOME,
            snapshot
        )

        views.setOnClickPendingIntent(R.id.widget_root, homePi)
        views.setOnClickPendingIntent(R.id.widget_header, homePi)
        views.setOnClickPendingIntent(R.id.widget_track_area, trackPi)
        views.setOnClickPendingIntent(R.id.widget_btn_lyrics, lyricsPi)
        views.setOnClickPendingIntent(R.id.widget_btn_prev, buildActionBroadcastIntent(context, REQ_PREV, ACTION_PREV))
        views.setOnClickPendingIntent(R.id.widget_btn_play_pause, buildActionBroadcastIntent(context, REQ_PLAY_PAUSE, ACTION_PLAY_PAUSE))
        views.setOnClickPendingIntent(R.id.widget_btn_next, buildActionBroadcastIntent(context, REQ_NEXT, ACTION_NEXT))
        return views
    }

    private fun buildMiniViews(
        context: Context,
        snapshot: WidgetSnapshot,
        coverBitmap: Bitmap,
        chassisBitmap: Bitmap
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_volna_mini)
        views.setImageViewBitmap(R.id.widget_ambient_glow, chassisBitmap)
        views.setImageViewBitmap(R.id.widget_cover, coverBitmap)

        val hasTrack = !snapshot.trackTitle.isNullOrBlank()
        views.setImageViewResource(
            R.id.widget_status_led,
            when {
                snapshot.isLive && snapshot.isPlaying -> R.drawable.widget_led_live
                snapshot.isLive -> R.drawable.widget_led_paused
                else -> R.drawable.widget_led_idle
            }
        )

        views.setTextViewText(R.id.widget_today_minutes, "${snapshot.todayMinutes} мин")
        bindStreakPill(views, snapshot)

        views.setTextViewText(
            R.id.widget_track_title,
            snapshot.trackTitle?.takeIf { it.isNotBlank() } ?: "Включи музыку"
        )
        views.setTextViewText(
            R.id.widget_track_artist,
            snapshot.trackArtist?.takeIf { it.isNotBlank() } ?: "Волна"
        )

        views.setImageViewResource(
            R.id.widget_play_pause_icon,
            if (snapshot.isLive && snapshot.isPlaying) R.drawable.ic_widget_pause_light else R.drawable.ic_widget_play_light
        )

        val homePi = buildActivityPendingIntent(context, REQ_HOME_MINI, NAV_OPEN_HOME, snapshot)
        val trackPi = buildActivityPendingIntent(
            context,
            REQ_TRACK_MINI,
            if (hasTrack) NAV_OPEN_TRACK else NAV_OPEN_HOME,
            snapshot
        )
        val lyricsPi = buildActivityPendingIntent(
            context,
            REQ_LYRICS_MINI,
            if (hasTrack) NAV_OPEN_LYRICS else NAV_OPEN_HOME,
            snapshot
        )

        views.setOnClickPendingIntent(R.id.widget_root, homePi)
        views.setOnClickPendingIntent(R.id.widget_header, homePi)
        views.setOnClickPendingIntent(R.id.widget_track_area, trackPi)
        views.setOnClickPendingIntent(R.id.widget_btn_lyrics, lyricsPi)
        views.setOnClickPendingIntent(R.id.widget_btn_play_pause, buildActionBroadcastIntent(context, REQ_PLAY_PAUSE, ACTION_PLAY_PAUSE))
        return views
    }

    private fun bindStreakPill(views: RemoteViews, snapshot: WidgetSnapshot) {
        when {
            snapshot.currentStreakDays > 0 -> {
                views.setViewVisibility(R.id.widget_streak_pill, View.VISIBLE)
                views.setViewVisibility(R.id.widget_streak_icon, View.VISIBLE)
                views.setTextViewText(R.id.widget_streak_text, "${snapshot.currentStreakDays} дн")
                views.setTextColor(R.id.widget_streak_text, Color.parseColor("#FFFFE01B"))
            }
            snapshot.todayPlays > 0 -> {
                views.setViewVisibility(R.id.widget_streak_pill, View.VISIBLE)
                views.setViewVisibility(R.id.widget_streak_icon, View.GONE)
                views.setTextViewText(R.id.widget_streak_text, "${snapshot.todayPlays} тр.")
                views.setTextColor(R.id.widget_streak_text, Color.parseColor("#FFE6E8F0"))
            }
            else -> {
                views.setViewVisibility(R.id.widget_streak_pill, View.GONE)
            }
        }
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

    private fun renderRoundedCover(
        raw: Bitmap?,
        fallbackTitle: String,
        sizePx: Int,
        radiusPx: Float
    ): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        val clipPath = Path().apply {
            addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)
        }

        if (raw != null && !raw.isRecycled && raw.width > 0 && raw.height > 0) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.save()
            canvas.clipPath(clipPath)
            val srcSize = minOf(raw.width, raw.height)
            val left = (raw.width - srcSize) / 2
            val top = (raw.height - srcSize) / 2
            val srcRect = Rect(left, top, left + srcSize, top + srcSize)
            canvas.drawBitmap(raw, srcRect, rect, paint)
            canvas.restore()
        } else {
            val pair = fallbackGradients[abs(fallbackTitle.hashCode()) % fallbackGradients.size]
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
                    pair.first, pair.second, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(rect, radiusPx, radiusPx, bgPaint)

            val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = sizePx * 0.42f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            val fm = notePaint.fontMetrics
            val cy = sizePx * 0.5f - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText("♪", sizePx * 0.5f, cy, notePaint)
        }

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(58, 255, 255, 255)
        }
        canvas.drawRoundRect(
            RectF(1.25f, 1.25f, sizePx - 1.25f, sizePx - 1.25f),
            radiusPx,
            radiusPx,
            strokePaint
        )
        return out
    }

    private fun extractAccentColor(bitmap: Bitmap): Int {
        return runCatching {
            val tiny = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0L
            for (y in 0 until tiny.height) {
                for (x in 0 until tiny.width) {
                    val px = tiny.getPixel(x, y)
                    rSum += Color.red(px)
                    gSum += Color.green(px)
                    bSum += Color.blue(px)
                    count++
                }
            }
            if (tiny !== bitmap) tiny.recycle()
            if (count == 0L) return Color.parseColor("#FFFFE01B")
            val r = (rSum / count).toInt().coerceIn(0, 255)
            val g = (gSum / count).toInt().coerceIn(0, 255)
            val b = (bSum / count).toInt().coerceIn(0, 255)
            val hsv = FloatArray(3)
            Color.RGBToHSV(r, g, b, hsv)
            hsv[1] = hsv[1].coerceAtLeast(0.45f).coerceAtMost(0.85f)
            hsv[2] = hsv[2].coerceAtLeast(0.78f)
            Color.HSVToColor(hsv)
        }.getOrDefault(Color.parseColor("#FFFFE01B"))
    }

    private fun renderDeckChassisBitmap(
        width: Int,
        height: Int,
        cornerRadiusPx: Float,
        accentColor: Int,
        glowAlpha: Int,
        glowCenterX: Float,
        glowCenterY: Float,
        showSpeakerGrille: Boolean
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val maskPath = Path().apply {
            addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
        }
        canvas.clipPath(maskPath)

        // Base deep obsidian anodized gradient
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                Color.parseColor("#FF181A24"),
                Color.parseColor("#FF0D0E14"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, basePaint)

        // Cover-tinted radial glow radiating from behind artwork
        val primaryGlow = Color.argb(
            glowAlpha.coerceIn(0, 95),
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor)
        )
        val midGlow = Color.argb(
            (glowAlpha / 3).coerceIn(0, 40),
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor)
        )
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                width * glowCenterX,
                height * glowCenterY,
                maxOf(width, height) * 0.62f,
                intArrayOf(primaryGlow, midGlow, Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, glowPaint)

        // Subtle machined top specular catch-light
        val specPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            shader = LinearGradient(
                width * 0.1f, 0f, width * 0.9f, 0f,
                intArrayOf(Color.TRANSPARENT, Color.argb(46, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawLine(cornerRadiusPx, 2f, width - cornerRadiusPx, 2f, specPaint)

        // Subtle 5x2 micro speaker-dot grille (Braun / Teenage Engineering detail)
        if (showSpeakerGrille) {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(28, 255, 255, 255)
            }
            val startX = width - 78f
            val startY = 104f
            val stepX = 11f
            val stepY = 10f
            for (row in 0 until 2) {
                for (col in 0 until 5) {
                    canvas.drawCircle(startX + col * stepX, startY + row * stepY, 2.1f, dotPaint)
                }
            }
        }

        // Outer hairline metallic frame
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(34, 255, 255, 255)
        }
        canvas.drawRoundRect(
            RectF(1f, 1f, width - 1f, height - 1f),
            cornerRadiusPx,
            cornerRadiusPx,
            borderPaint
        )
        return out
    }
}
