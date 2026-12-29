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
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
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

        val coverDeck = renderRoundedCover(
            raw = rawCover,
            fallbackTitle = snapshot.trackArtist ?: snapshot.trackTitle ?: "Волна",
            sizePx = 176,
            radiusPx = 32f
        )
        val coverMini = renderRoundedCover(
            raw = rawCover,
            fallbackTitle = snapshot.trackArtist ?: snapshot.trackTitle ?: "Волна",
            sizePx = 136,
            radiusPx = 26f
        )
        val backdrop = renderBlurredBackdropBitmap(
            rawCover = rawCover,
            fallbackTitle = snapshot.trackArtist ?: snapshot.trackTitle ?: "Волна"
        )

        if (deckIds.isNotEmpty()) {
            val deckViews = buildDeckViews(appContext, snapshot, coverDeck, backdrop)
            manager.updateAppWidget(deckIds, deckViews)
        }
        if (miniIds.isNotEmpty()) {
            val miniViews = buildMiniViews(appContext, snapshot, coverMini, backdrop)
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
            strokeWidth = 1.5f
            color = Color.argb(48, 255, 255, 255)
        }
        canvas.drawRoundRect(
            RectF(0.75f, 0.75f, sizePx - 0.75f, sizePx - 0.75f),
            radiusPx,
            radiusPx,
            strokePaint
        )
        return out
    }

    private fun renderBlurredBackdropBitmap(
        rawCover: Bitmap?,
        fallbackTitle: String
    ): Bitmap {
        val outSize = 192
        val base = if (rawCover != null && !rawCover.isRecycled && rawCover.width > 0 && rawCover.height > 0) {
            val smallSize = 48
            val srcSize = minOf(rawCover.width, rawCover.height)
            val left = (rawCover.width - srcSize) / 2
            val top = (rawCover.height - srcSize) / 2
            val square = Bitmap.createBitmap(smallSize, smallSize, Bitmap.Config.ARGB_8888)
            val sqCanvas = Canvas(square)
            sqCanvas.drawBitmap(
                rawCover,
                Rect(left, top, left + srcSize, top + srcSize),
                Rect(0, 0, smallSize, smallSize),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            val pixels = IntArray(smallSize * smallSize)
            square.getPixels(pixels, 0, smallSize, 0, 0, smallSize, smallSize)
            val blurred = boxBlur2Pass(pixels, smallSize, smallSize, radius = 5)
            // Boost color vibrancy slightly and clamp luminance for moody frosted glass
            val hsv = FloatArray(3)
            for (i in blurred.indices) {
                Color.colorToHSV(blurred[i], hsv)
                hsv[1] = (hsv[1] * 1.28f).coerceIn(0f, 0.90f)
                hsv[2] = hsv[2].coerceIn(0.14f, 0.72f)
                blurred[i] = Color.HSVToColor(255, hsv)
            }
            square.setPixels(blurred, 0, smallSize, 0, 0, smallSize, smallSize)
            val upscaled = Bitmap.createScaledBitmap(square, outSize, outSize, true)
            if (upscaled !== square) square.recycle()
            upscaled
        } else {
            val bmp = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val pair = fallbackGradients[abs(fallbackTitle.hashCode()) % fallbackGradients.size]
            val hsv = FloatArray(3)
            Color.colorToHSV(pair.first, hsv)
            hsv[1] = (hsv[1] * 0.55f).coerceAtMost(0.45f)
            hsv[2] = 0.24f
            val topCol = Color.HSVToColor(255, hsv)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, outSize.toFloat(), outSize.toFloat(),
                    intArrayOf(topCol, Color.parseColor("#FF1E1C28"), Color.parseColor("#FF0F1016")),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, outSize.toFloat(), outSize.toFloat(), bgPaint)
            bmp
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return base
        }

        // Pre-API 31 fallback without android:clipToOutline
        val rounded = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val rCanvas = Canvas(rounded)
        val rect = RectF(0f, 0f, outSize.toFloat(), outSize.toFloat())
        val clip = Path().apply {
            addRoundRect(rect, 26f, 26f, Path.Direction.CW)
        }
        rCanvas.clipPath(clip)
        rCanvas.drawBitmap(base, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        if (rounded !== base) base.recycle()
        return rounded
    }

    private fun boxBlur2Pass(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val pass1 = boxBlurHorizontal(src, w, h, radius)
        val pass2 = boxBlurVertical(pass1, w, h, radius)
        val pass3 = boxBlurHorizontal(pass2, w, h, radius)
        return boxBlurVertical(pass3, w, h, radius)
    }

    private fun boxBlurHorizontal(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val dst = IntArray(src.size)
        val window = radius * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var r = 0
                var g = 0
                var b = 0
                for (dx in -radius..radius) {
                    val px = src[row + (x + dx).coerceIn(0, w - 1)]
                    r += Color.red(px)
                    g += Color.green(px)
                    b += Color.blue(px)
                }
                dst[row + x] = Color.rgb(r / window, g / window, b / window)
            }
        }
        return dst
    }

    private fun boxBlurVertical(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val dst = IntArray(src.size)
        val window = radius * 2 + 1
        for (x in 0 until w) {
            for (y in 0 until h) {
                var r = 0
                var g = 0
                var b = 0
                for (dy in -radius..radius) {
                    val px = src[(y + dy).coerceIn(0, h - 1) * w + x]
                    r += Color.red(px)
                    g += Color.green(px)
                    b += Color.blue(px)
                }
                dst[y * w + x] = Color.rgb(r / window, g / window, b / window)
            }
        }
        return dst
    }
}
