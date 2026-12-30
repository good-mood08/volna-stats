package ru.tgwave.stats.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.tgwave.stats.MainActivity
import ru.tgwave.stats.data.StatsRepository
import ru.tgwave.stats.data.WidgetSnapshot
import ru.tgwave.stats.service.TelegramMediaListenerService
import ru.tgwave.stats.ui.components.loadCachedBitmapSync
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class VolnaPortalWallpaperService : WallpaperService() {

    companion object {
        const val ACTION_PORTAL_REFRESH = "ru.tgwave.stats.widget.ACTION_PORTAL_REFRESH"

        fun notifyRefresh(context: Context) {
            runCatching {
                context.applicationContext.sendBroadcast(
                    Intent(ACTION_PORTAL_REFRESH).setPackage(context.packageName)
                )
            }
        }
    }

    override fun onCreateEngine(): Engine = PortalEngine()

    private enum class ChoreoMode {
        NONE,
        TRACK_SWAP_OUT,
        TRACK_SWAP_IN,
        TRACK_SWAP_CLOSE,
        FLIP_LIFT,
        FLIP_EDGE_IN,
        FLIP_EDGE_OUT,
        FLIP_DROP,
        FLIP_CLOSE,
        EJECT_OUT,
        INSERT_IN,
        INSERT_CLOSE
    }

    private inner class PortalEngine : Engine(), Choreographer.FrameCallback {

        private val mainHandler = Handler(Looper.getMainLooper())
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val layerCache = VolnaGadgetRenderer.LiveDeckLayerCache()

        private var liveCollectorJob: Job? = null
        private var bgLoadJob: Job? = null
        private var isVisibleSurface = false
        private var choreographerRunning = false
        private var lastFrameNs = 0L

        private var surfaceW = 1080
        private var surfaceH = 2400
        private var xOffset = 0f
        private var xOffsetStep = 0f
        private var initialXOffset: Float? = null
        private var sawScrollMotion = false

        private var appearance = WidgetAppearanceConfig()
        private var portalCfg = WidgetPortalConfig()
        private var rawBgBitmap: Bitmap? = null
        private var scaledBgBitmap: Bitmap? = null
        private var bgFileModifiedMs = -1L

        // Pre-allocated paints & rects (zero per-frame GC allocations)
        private val fallbackGradPaint = Paint()
        private val fallbackGlowPaint = Paint()
        private val dimPaint = Paint()
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x7A000000 }
        private val bgFilterPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val tmpSrcRect = Rect()
        private val tmpDstRect = RectF()
        private val tmpShadowRect = RectF()

        private var snapshot = WidgetSnapshot(
            todayMinutes = 48,
            todayPlays = 9,
            currentStreakDays = 7,
            isLive = false,
            isPlaying = false,
            trackTitle = "На крыше",
            trackArtist = "Partsvaniya",
            sourceLabel = "ЯМ",
            sourcePackage = null,
            coverUrl = null,
            coverBitmap = null,
            durationMs = 210_000L,
            monthMinutes = 360,
            monthKey = "2026-12",
            artistRank = 2,
            artistTotalMinutes = 374,
            artistPlays = 142,
            artistGenre = "инди-поп"
        )
        private var coverBitmap: Bitmap? = null
        private var sideB = false
        private var ejected = false

        // Optimistic Play/Pause for instant < 8ms tactile response
        private var optimisticPlaying: Boolean? = null
        private var optimisticUntilMs = 0L

        // Live 3D simulation state
        private var pocketAngleDeg = 0f
        private var cassOffsetY = 0f
        private var cassFlipDeg = 0f
        private var cassAlpha = 1f
        private var reelAngleDeg = 0f
        private var tp7AngleDeg = 0f
        private var tapePhase = 0f
        private var odoMinutes = 48f
        private var sideProgress = 0f
        private var thumbWheelAngle = 0f
        private var thumbWheelTarget = 0f
        private var pressedKey = -1

        // Timed 3D choreography
        private var choreoMode = ChoreoMode.NONE
        private var choreoTime = 0f
        private var pendingSnapshot: WidgetSnapshot? = null
        private var pendingCover: Bitmap? = null
        private var pendingSideB: Boolean? = null
        private var lastTrackKey: String? = null

        // Touch tracking
        private var activeZone = ZONE_NONE
        private var touchDownX = 0f
        private var touchDownY = 0f
        private var touchLastY = 0f
        private var touchMoved = false

        // Last rendered deck rectangle in surface px (used for exact hit-testing)
        private var lastDeckLeft = 0f
        private var lastDeckTop = 0f
        private var lastDeckScale = 1f
        private var lastPageDelta = 0f

        private val refreshReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == ACTION_PORTAL_REFRESH) {
                    appearance = WidgetPrefs.loadAppearance(applicationContext)
                    portalCfg = WidgetPrefs.loadPortal(applicationContext)
                    reloadBgAsync(forceDecode = true)
                    requestSingleDrawIfIdle()
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)

            appearance = WidgetPrefs.loadAppearance(applicationContext)
            portalCfg = WidgetPrefs.loadPortal(applicationContext)
            sawScrollMotion = WidgetPrefs.isPortalScrollActive(applicationContext)
            updateFallbackShaders(surfaceW.toFloat(), surfaceH.toFloat())
            reloadBgAsync(forceDecode = true)

            sideB = WidgetPrefs.isSideB(applicationContext)
            sideProgress = if (sideB) 1f else 0f
            ejected = WidgetPrefs.isEjected(applicationContext)
            pocketAngleDeg = if (ejected) -42f else -28f
            cassOffsetY = if (ejected) -138f else -8f
            cassAlpha = if (ejected) 0f else 1f

            ContextCompat.registerReceiver(
                applicationContext,
                refreshReceiver,
                IntentFilter(ACTION_PORTAL_REFRESH),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )

            scope.launch {
                val repo = StatsRepository.getInstance(applicationContext)
                loadLatestSnapshot(repo, initial = true)
            }
            startLiveObserver()
        }

        override fun onDestroy() {
            stopLoop()
            mainHandler.removeCallbacksAndMessages(null)
            runCatching { applicationContext.unregisterReceiver(refreshReceiver) }
            liveCollectorJob?.cancel()
            bgLoadJob?.cancel()
            scope.cancel()
            layerCache.recycle()
            scaledBgBitmap?.let { if (!it.isRecycled) it.recycle() }
            scaledBgBitmap = null
            rawBgBitmap?.let { if (!it.isRecycled) it.recycle() }
            rawBgBitmap = null
            super.onDestroy()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceW = max(1, width)
            surfaceH = max(1, height)
            updateFallbackShaders(surfaceW.toFloat(), surfaceH.toFloat())
            rebuildScaledBgAsync()
            requestSingleDrawIfIdle()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            stopLoop()
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            isVisibleSurface = visible
            if (visible) {
                appearance = WidgetPrefs.loadAppearance(applicationContext)
                portalCfg = WidgetPrefs.loadPortal(applicationContext)
                reloadBgAsync(forceDecode = false)
                scope.launch {
                    loadLatestSnapshot(StatsRepository.getInstance(applicationContext), initial = false)
                }
                startLoop()
            } else {
                stopLoop()
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int
        ) {
            this.xOffset = xOffset
            this.xOffsetStep = xOffsetStep
            val initial = initialXOffset
            if (initial == null) {
                initialXOffset = xOffset
            } else if (!sawScrollMotion && abs(xOffset - initial) > 0.02f) {
                sawScrollMotion = true
                WidgetPrefs.setPortalScrollActive(applicationContext, true)
            }
            requestSingleDrawIfIdle()
        }

        override fun onTouchEvent(event: MotionEvent) {
            // Completely ignore touches when swiped onto another page
            if (abs(lastPageDelta) > 0.15f) {
                pressedKey = -1
                activeZone = ZONE_NONE
                return
            }

            val lx = (event.x - lastDeckLeft) / lastDeckScale.coerceAtLeast(0.01f)
            val ly = (event.y - lastDeckTop) / lastDeckScale.coerceAtLeast(0.01f)

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    activeZone = hitTest(lx, ly)
                    touchDownX = event.x
                    touchDownY = event.y
                    touchLastY = event.y
                    touchMoved = false
                    pressedKey = when (activeZone) {
                        ZONE_PREV -> 0
                        ZONE_PLAY -> 1
                        ZONE_NEXT -> 2
                        ZONE_EJECT -> 3
                        ZONE_LYRICS -> 4
                        else -> -1
                    }
                    if (activeZone != ZONE_NONE) {
                        requestSingleDrawIfIdle()
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (activeZone == ZONE_WHEEL) {
                        val dy = event.y - touchLastY
                        if (abs(event.y - touchDownY) > 12f) touchMoved = true
                        touchLastY = event.y
                        thumbWheelTarget += dy * 0.08f
                        thumbWheelAngle = thumbWheelTarget
                        requestSingleDrawIfIdle()
                    } else if (activeZone != ZONE_NONE) {
                        if (hypot(event.x - touchDownX, event.y - touchDownY) > 24f) {
                            activeZone = ZONE_NONE
                            pressedKey = -1
                            requestSingleDrawIfIdle()
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val zone = activeZone
                    val moved = touchMoved
                    activeZone = ZONE_NONE
                    pressedKey = -1
                    if (zone != ZONE_NONE) {
                        handleTap(zone, moved)
                        requestSingleDrawIfIdle()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    activeZone = ZONE_NONE
                    pressedKey = -1
                    requestSingleDrawIfIdle()
                }
            }
        }

        private fun hitTest(lx: Float, ly: Float): Int {
            // Allow gentle thumbwheel margin on the right edge
            if (lx in 350f..386f && ly in 46f..122f) return ZONE_WHEEL
            if (lx !in 0f..370f || ly !in 0f..168f) return ZONE_NONE

            // 4-key transport bar (238..350, 118..158)
            if (ly in 116f..160f && lx in 234f..354f) {
                val u = (lx - 238f) / 112f
                return when {
                    u < 0.24f -> ZONE_PREV
                    u < 0.56f -> ZONE_PLAY
                    u < 0.79f -> ZONE_NEXT
                    else -> ZONE_EJECT
                }
            }

            if (appearance.txtLayout == WidgetTxtLayout.BAR) {
                if (lx in 236f..352f && ly in 88f..116f) return ZONE_LYRICS
                if (lx in 294f..354f && ly in 48f..80f) return ZONE_SIDE
            } else {
                if (lx in 300f..350f && ly in 14f..76f) return ZONE_LYRICS
                if (lx in 292f..354f && ly in 84f..115f) return ZONE_SIDE
            }

            return ZONE_NONE
        }

        private fun effectiveIsPlaying(): Boolean {
            val opt = optimisticPlaying
            if (opt != null) {
                if (SystemClock.elapsedRealtime() < optimisticUntilMs) {
                    return opt
                }
                optimisticPlaying = null
            }
            return snapshot.isLive && snapshot.isPlaying
        }

        private fun handleTap(zone: Int, moved: Boolean) {
            when (zone) {
                ZONE_WHEEL -> {
                    if (!moved) {
                        thumbWheelTarget += 0.48f
                        openApp(VolnaWidgetUpdater.NAV_OPEN_WIDGET_SETTINGS)
                    }
                }
                ZONE_PLAY -> {
                    if (ejected) {
                        startInsertChoreo()
                    } else {
                        val nextPlaying = !effectiveIsPlaying()
                        optimisticPlaying = nextPlaying
                        optimisticUntilMs = SystemClock.elapsedRealtime() + 1600L
                        scope.launch {
                            val handled = TelegramMediaListenerService.togglePlayPause()
                            if (!handled) {
                                TelegramMediaListenerService.refreshActiveSessionsNow(applicationContext)
                            }
                        }
                    }
                }
                ZONE_PREV -> {
                    scope.launch {
                        if (!TelegramMediaListenerService.skipToPrevious()) {
                            TelegramMediaListenerService.refreshActiveSessionsNow(applicationContext)
                        }
                    }
                    if (!ejected && choreoMode == ChoreoMode.NONE) {
                        startSwapChoreo(snapshot, coverBitmap)
                    }
                }
                ZONE_NEXT -> {
                    scope.launch {
                        if (!TelegramMediaListenerService.skipToNext()) {
                            TelegramMediaListenerService.refreshActiveSessionsNow(applicationContext)
                        }
                    }
                    if (!ejected && choreoMode == ChoreoMode.NONE) {
                        startSwapChoreo(snapshot, coverBitmap)
                    }
                }
                ZONE_EJECT -> {
                    if (choreoMode != ChoreoMode.NONE) return
                    if (ejected) {
                        startInsertChoreo()
                    } else {
                        startEjectChoreo()
                    }
                }
                ZONE_SIDE -> {
                    if (choreoMode != ChoreoMode.NONE) return
                    val nextSide = !sideB
                    if (ejected || snapshot.trackTitle.isNullOrBlank()) {
                        sideB = nextSide
                        WidgetPrefs.setSideB(applicationContext, nextSide)
                    } else {
                        pendingSideB = nextSide
                        choreoMode = ChoreoMode.FLIP_LIFT
                        choreoTime = 0f
                    }
                }
                ZONE_LYRICS -> {
                    openApp(
                        if (!snapshot.trackTitle.isNullOrBlank()) VolnaWidgetUpdater.NAV_OPEN_LYRICS
                        else VolnaWidgetUpdater.NAV_OPEN_HOME
                    )
                }
            }
        }

        private fun openApp(navAction: String) {
            val snap = snapshot
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(VolnaWidgetUpdater.EXTRA_WIDGET_ACTION, navAction)
                putExtra(VolnaWidgetUpdater.EXTRA_TRACK_ARTIST, snap.trackArtist.orEmpty())
                putExtra(VolnaWidgetUpdater.EXTRA_TRACK_TITLE, snap.trackTitle.orEmpty())
                putExtra(VolnaWidgetUpdater.EXTRA_TRACK_COVER, snap.coverUrl.orEmpty())
                putExtra(VolnaWidgetUpdater.EXTRA_TRACK_DURATION_MS, snap.durationMs)
                putExtra(VolnaWidgetUpdater.EXTRA_FOLLOW_LIVE, snap.isLive)
            }
            runCatching { startActivity(intent) }
        }

        private fun startSwapChoreo(nextSnap: WidgetSnapshot, nextCover: Bitmap?) {
            pendingSnapshot = nextSnap
            pendingCover = nextCover
            choreoMode = ChoreoMode.TRACK_SWAP_OUT
            choreoTime = 0f
        }

        private fun startEjectChoreo() {
            optimisticPlaying = false
            optimisticUntilMs = SystemClock.elapsedRealtime() + 1600L
            scope.launch {
                val repo = StatsRepository.getInstance(applicationContext)
                if (repo.liveNowPlaying.value?.isPlaying == true) {
                    TelegramMediaListenerService.togglePlayPause()
                }
            }
            choreoMode = ChoreoMode.EJECT_OUT
            choreoTime = 0f
        }

        private fun startInsertChoreo() {
            ejected = false
            WidgetPrefs.setEjected(applicationContext, false)
            cassOffsetY = -138f
            cassAlpha = 0f
            pocketAngleDeg = -36f
            choreoMode = ChoreoMode.INSERT_IN
            choreoTime = 0f
        }

        private fun requestSingleDrawIfIdle() {
            if (!choreographerRunning) {
                mainHandler.post {
                    if (!choreographerRunning && surfaceHolder?.surface?.isValid == true) {
                        drawFrame()
                    }
                }
            }
        }

        private fun startLoop() {
            if (!choreographerRunning) {
                choreographerRunning = true
                lastFrameNs = System.nanoTime()
                Choreographer.getInstance().postFrameCallback(this)
            }
        }

        private fun stopLoop() {
            if (choreographerRunning) {
                choreographerRunning = false
                Choreographer.getInstance().removeFrameCallback(this)
            }
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (!isVisibleSurface || !choreographerRunning) return
            val dt = ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrameNs = frameTimeNanos

            stepPhysics(dt)
            drawFrame()

            Choreographer.getInstance().postFrameCallback(this)
        }

        private fun stepPhysics(dt: Float) {
            val hasTape = !ejected && !snapshot.trackTitle.isNullOrBlank()
            val livePlaying = effectiveIsPlaying()
            val isPlayingNow = hasTape && livePlaying && choreoMode == ChoreoMode.NONE

            // Smooth reel, tape sheen, and TP-7 disc spin ONLY when playing (freezes dead on pause!)
            if (isPlayingNow) {
                reelAngleDeg = (reelAngleDeg - 66.7f * dt) % 360f
                tp7AngleDeg = (tp7AngleDeg + 36f * dt) % 360f
                tapePhase = (tapePhase + 28f * dt) % 1000f
            }

            // Smoothly roll odometer & slider thumb & thumbwheel
            odoMinutes += (snapshot.todayMinutes.toFloat() - odoMinutes) * min(1f, dt * 4.5f)
            val targetSide = if (pendingSideB ?: sideB) 1f else 0f
            sideProgress += (targetSide - sideProgress) * min(1f, dt * 11f)
            thumbWheelAngle += (thumbWheelTarget - thumbWheelAngle) * min(1f, dt * 12f)

            // Timed 3D choreography state machine
            if (choreoMode != ChoreoMode.NONE) {
                choreoTime += dt
                when (choreoMode) {
                    ChoreoMode.TRACK_SWAP_OUT -> {
                        val p = (choreoTime / 0.26f).coerceIn(0f, 1f)
                        val e = p * p
                        pocketAngleDeg = lerp(pocketAngleDeg, -42f, min(1f, dt * 14f))
                        cassOffsetY = lerp(0f, -138f, e)
                        cassAlpha = (1f - (p - 0.35f) / 0.65f).coerceIn(0f, 1f)
                        if (p >= 1f) {
                            pendingSnapshot?.let { snapshot = it }
                            coverBitmap = pendingCover
                            pendingSnapshot = null
                            pendingCover = null
                            ejected = false
                            WidgetPrefs.setEjected(applicationContext, false)
                            cassOffsetY = -138f
                            cassAlpha = 0f
                            choreoMode = ChoreoMode.TRACK_SWAP_IN
                            choreoTime = 0f
                        }
                    }
                    ChoreoMode.TRACK_SWAP_IN -> {
                        val p = (choreoTime / 0.26f).coerceIn(0f, 1f)
                        val e = 1f - (1f - p) * (1f - p) * (1f - p)
                        pocketAngleDeg = lerp(-42f, -34f, p)
                        cassOffsetY = lerp(-138f, 0f, e)
                        cassAlpha = (p / 0.45f).coerceIn(0f, 1f)
                        if (p >= 1f) {
                            cassOffsetY = 0f
                            cassAlpha = 1f
                            choreoMode = ChoreoMode.TRACK_SWAP_CLOSE
                            choreoTime = 0f
                        }
                    }
                    ChoreoMode.TRACK_SWAP_CLOSE -> {
                        val p = (choreoTime / 0.24f).coerceIn(0f, 1f)
                        val targetAngle = if (effectiveIsPlaying()) 0f else -28f
                        val targetY = if (effectiveIsPlaying()) 0f else -8f
                        pocketAngleDeg = lerp(-34f, targetAngle, 1f - (1f - p) * (1f - p))
                        cassOffsetY = lerp(0f, targetY, 1f - (1f - p) * (1f - p))
                        if (p >= 1f) choreoMode = ChoreoMode.NONE
                    }
                    ChoreoMode.FLIP_LIFT -> {
                        val p = (choreoTime / 0.24f).coerceIn(0f, 1f)
                        val e = 1f - (1f - p) * (1f - p)
                        pocketAngleDeg = lerp(pocketAngleDeg, -42f, min(1f, dt * 14f))
                        cassOffsetY = lerp(0f, -108f, e)
                        cassFlipDeg = 0f
                        if (p >= 1f) {
                            choreoMode = ChoreoMode.FLIP_EDGE_IN
                            choreoTime = 0f
                        }
                    }
                    ChoreoMode.FLIP_EDGE_IN -> {
                        val p = (choreoTime / 0.16f).coerceIn(0f, 1f)
                        cassOffsetY = -114f
                        cassFlipDeg = lerp(0f, 90f, p * p)
                        if (p >= 1f) {
                            pendingSideB?.let {
                                sideB = it
                                WidgetPrefs.setSideB(applicationContext, it)
                            }
                            pendingSideB = null
                            cassFlipDeg = -90f
                            choreoMode = ChoreoMode.FLIP_EDGE_OUT
                            choreoTime = 0f
                        }
                    }
                    ChoreoMode.FLIP_EDGE_OUT -> {
                        val p = (choreoTime / 0.16f).coerceIn(0f, 1f)
                        cassOffsetY = -114f
                        cassFlipDeg = lerp(-90f, 0f, 1f - (1f - p) * (1f - p))
                        if (p >= 1f) {
                            cassFlipDeg = 0f
                            choreoMode = ChoreoMode.FLIP_DROP
                            choreoTime = 0f
                        }
                    }
                    ChoreoMode.FLIP_DROP -> {
                        val p = (choreoTime / 0.24f).coerceIn(0f, 1f)
                        val e = 1f - (1f - p) * (1f - p) * (1f - p)
                        pocketAngleDeg = lerp(-42f, -34f, p)
                        cassOffsetY = lerp(-108f, 0f, e)
                        if (p >= 1f) {
                            cassOffsetY = 0f
                            choreoMode = ChoreoMode.FLIP_CLOSE
                            choreoTime = 0f
                        }
                    }
                    ChoreoMode.FLIP_CLOSE -> {
                        val p = (choreoTime / 0.22f).coerceIn(0f, 1f)
                        val targetAngle = if (effectiveIsPlaying()) 0f else -28f
                        val targetY = if (effectiveIsPlaying()) 0f else -8f
                        pocketAngleDeg = lerp(-34f, targetAngle, 1f - (1f - p) * (1f - p))
                        cassOffsetY = lerp(0f, targetY, 1f - (1f - p) * (1f - p))
                        if (p >= 1f) choreoMode = ChoreoMode.NONE
                    }
                    ChoreoMode.EJECT_OUT -> {
                        val p = (choreoTime / 0.28f).coerceIn(0f, 1f)
                        val e = p * p
                        pocketAngleDeg = lerp(pocketAngleDeg, -42f, min(1f, dt * 14f))
                        cassOffsetY = lerp(0f, -138f, e)
                        cassAlpha = (1f - (p - 0.35f) / 0.65f).coerceIn(0f, 1f)
                        if (p >= 1f) {
                            ejected = true
                            WidgetPrefs.setEjected(applicationContext, true)
                            cassAlpha = 0f
                            choreoMode = ChoreoMode.NONE
                        }
                    }
                    ChoreoMode.INSERT_IN -> {
                        val p = (choreoTime / 0.26f).coerceIn(0f, 1f)
                        val e = 1f - (1f - p) * (1f - p) * (1f - p)
                        pocketAngleDeg = lerp(-36f, -30f, p)
                        cassOffsetY = lerp(-138f, 0f, e)
                        cassAlpha = (p / 0.45f).coerceIn(0f, 1f)
                        if (p >= 1f) {
                            cassOffsetY = 0f
                            cassAlpha = 1f
                            choreoMode = ChoreoMode.INSERT_CLOSE
                            choreoTime = 0f
                        }
                    }
                    ChoreoMode.INSERT_CLOSE -> {
                        val p = (choreoTime / 0.24f).coerceIn(0f, 1f)
                        val targetAngle = if (effectiveIsPlaying()) 0f else -28f
                        val targetY = if (effectiveIsPlaying()) 0f else -8f
                        pocketAngleDeg = lerp(-30f, targetAngle, 1f - (1f - p) * (1f - p))
                        cassOffsetY = lerp(0f, targetY, 1f - (1f - p) * (1f - p))
                        if (p >= 1f) choreoMode = ChoreoMode.NONE
                    }
                    ChoreoMode.NONE -> Unit
                }
            } else {
                val targetAngle = when {
                    !hasTape -> -42f
                    isPlayingNow -> 0f
                    else -> -28f
                }
                val targetY = when {
                    !hasTape -> -138f
                    isPlayingNow -> 0f
                    else -> -8f
                }
                val targetAlpha = if (hasTape) 1f else 0f
                val k = min(1f, dt * 10f)
                pocketAngleDeg += (targetAngle - pocketAngleDeg) * k
                cassOffsetY += (targetY - cassOffsetY) * k
                cassAlpha += (targetAlpha - cassAlpha) * k
                cassFlipDeg = 0f
            }
        }

        private fun drawFrame() {
            val holder = surfaceHolder ?: return
            if (!holder.surface.isValid) return
            val canvas: Canvas = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    holder.lockHardwareCanvas()
                } else {
                    holder.lockCanvas()
                }
            } catch (_: Throwable) {
                return
            } ?: return

            try {
                val w = canvas.width.toFloat()
                val h = canvas.height.toFloat()

                // 1. Background (pre-scaled wallpaper with parallax blit, OR cached dark studio gradient)
                val bg = scaledBgBitmap
                if (bg != null && !bg.isRecycled) {
                    val extraW = (bg.width - w.roundToInt()).coerceAtLeast(0)
                    val srcLeft = (extraW * xOffset.coerceIn(0f, 1f)).roundToInt().coerceIn(0, extraW)
                    tmpSrcRect.set(srcLeft, 0, (srcLeft + w.roundToInt()).coerceAtMost(bg.width), min(h.roundToInt(), bg.height))
                    tmpDstRect.set(0f, 0f, w, h)
                    canvas.drawBitmap(bg, tmpSrcRect, tmpDstRect, bgFilterPaint)
                    if (portalCfg.bgDim > 0.005f) {
                        dimPaint.color = Color.argb((portalCfg.bgDim * 255).toInt().coerceIn(0, 180), 0, 0, 0)
                        canvas.drawRect(0f, 0f, w, h, dimPaint)
                    }
                } else {
                    canvas.drawRect(0f, 0f, w, h, fallbackGradPaint)
                    canvas.drawRect(0f, 0f, w, h, fallbackGlowPaint)
                }

                // 2. Strict 1:1 single-page pinning with HyperOS scroll detection fallback
                val pageDelta = when {
                    isPreview -> 0f
                    xOffsetStep in 0.01f..1.001f -> (xOffset / xOffsetStep) - portalCfg.pageIndex.toFloat()
                    sawScrollMotion -> (xOffset * (portalCfg.totalPages.coerceAtLeast(2) - 1).toFloat()) - portalCfg.pageIndex.toFloat()
                    else -> 0f
                }
                lastPageDelta = pageDelta

                if (abs(pageDelta) < 1.05f) {
                    val scale = (w * portalCfg.scale) / VolnaGadgetRenderer.LOGICAL_DECK_BODY_W
                    val bodyW = VolnaGadgetRenderer.LOGICAL_DECK_BODY_W * scale
                    val deckH = VolnaGadgetRenderer.LOGICAL_DECK_H * scale
                    val left = (w - bodyW) * 0.5f - pageDelta * w
                    val top = (h - deckH) * portalCfg.yFraction.coerceIn(0.05f, 0.78f)

                    // Subtle physical ambient drop shadow strictly under deck body
                    val shadowR = 24f * scale
                    tmpShadowRect.set(
                        left + 2f * scale,
                        top + 8f * scale,
                        left + bodyW - 2f * scale,
                        top + deckH + 12f * scale
                    )
                    canvas.drawRoundRect(tmpShadowRect, shadowR, shadowR, shadowPaint)

                    lastDeckLeft = left
                    lastDeckTop = top
                    lastDeckScale = scale

                    val hasTape = !ejected && !snapshot.trackTitle.isNullOrBlank()
                    val isPlayingNow = hasTape && effectiveIsPlaying() && choreoMode == ChoreoMode.NONE
                    val inFrontOfDoor = choreoMode == ChoreoMode.FLIP_LIFT ||
                        choreoMode == ChoreoMode.FLIP_EDGE_IN ||
                        choreoMode == ChoreoMode.FLIP_EDGE_OUT ||
                        choreoMode == ChoreoMode.FLIP_DROP

                    val save = canvas.save()
                    canvas.translate(left, top)
                    canvas.scale(scale, scale)
                    VolnaGadgetRenderer.drawDeck4x2Cached(
                        canvas = canvas,
                        context = applicationContext,
                        cache = layerCache,
                        snapshot = snapshot,
                        rawCover = coverBitmap,
                        config = appearance,
                        sideB = sideB,
                        hasTape = hasTape || choreoMode != ChoreoMode.NONE,
                        isPlayingNow = isPlayingNow,
                        live = VolnaGadgetRenderer.LiveDeckState(
                            pocketAngleDeg = pocketAngleDeg,
                            cassOffsetY = cassOffsetY,
                            cassFlipDeg = cassFlipDeg,
                            cassAlpha = cassAlpha,
                            reelAngleDeg = reelAngleDeg,
                            tp7AngleDeg = tp7AngleDeg,
                            tapePhase = tapePhase,
                            odoMinutes = odoMinutes,
                            sideProgress = sideProgress,
                            thumbWheelAngle = thumbWheelAngle,
                            pressedKey = pressedKey,
                            isInFrontOfDoor = inFrontOfDoor
                        )
                    )
                    canvas.restoreToCount(save)
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }

        private fun updateFallbackShaders(w: Float, h: Float) {
            val fw = w.coerceAtLeast(1f)
            val fh = h.coerceAtLeast(1f)
            fallbackGradPaint.shader = LinearGradient(
                0f, 0f, fw * 0.4f, fh,
                0xFF101114.toInt(), 0xFF07080B.toInt(), Shader.TileMode.CLAMP
            )
            fallbackGlowPaint.shader = RadialGradient(
                fw * 0.25f, fh * 0.22f, fw * 0.85f,
                0x0CFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
            )
        }

        private fun buildScaledCenterCrop(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
            val outW = targetW.coerceAtLeast(1)
            val outH = targetH.coerceAtLeast(1)
            val scale = max(outW.toFloat() / src.width.toFloat(), outH.toFloat() / src.height.toFloat())
            val sw = outW / scale
            val sh = outH / scale
            val srcLeft = ((src.width - sw) * 0.5f).coerceAtLeast(0f)
            val srcTop = ((src.height - sh) * 0.5f).coerceAtLeast(0f)
            val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.drawBitmap(
                src,
                Rect(srcLeft.roundToInt(), srcTop.roundToInt(), (srcLeft + sw).roundToInt(), (srcTop + sh).roundToInt()),
                RectF(0f, 0f, outW.toFloat(), outH.toFloat()),
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
            return out
        }

        private fun reloadBgAsync(forceDecode: Boolean) {
            val file = WidgetPrefs.portalBgFile(applicationContext)
            val exists = file.exists() && file.length() > 128L
            val modTime = if (exists) file.lastModified() else -1L
            if (!forceDecode && modTime == bgFileModifiedMs) {
                return
            }
            val targetW = (surfaceW * 1.08f).toInt().coerceAtLeast(surfaceW).coerceAtLeast(1)
            val targetH = surfaceH.coerceAtLeast(1)
            bgLoadJob?.cancel()
            bgLoadJob = scope.launch {
                val decoded = if (exists) {
                    runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                } else null
                val preScaled = decoded?.let {
                    runCatching { buildScaledCenterCrop(it, targetW, targetH) }.getOrNull()
                }
                withContext(Dispatchers.Main) {
                    bgFileModifiedMs = modTime
                    val oldRaw = rawBgBitmap
                    val oldScaled = scaledBgBitmap
                    rawBgBitmap = decoded
                    scaledBgBitmap = preScaled
                    if (oldScaled != null && oldScaled !== preScaled && !oldScaled.isRecycled) oldScaled.recycle()
                    if (oldRaw != null && oldRaw !== decoded && !oldRaw.isRecycled) oldRaw.recycle()
                    requestSingleDrawIfIdle()
                }
            }
        }

        private fun rebuildScaledBgAsync() {
            val src = rawBgBitmap ?: return
            if (src.isRecycled) return
            val targetW = (surfaceW * 1.08f).toInt().coerceAtLeast(surfaceW).coerceAtLeast(1)
            val targetH = surfaceH.coerceAtLeast(1)
            if (scaledBgBitmap?.let { !it.isRecycled && it.width == targetW && it.height == targetH } == true) {
                return
            }
            bgLoadJob?.cancel()
            bgLoadJob = scope.launch {
                val preScaled = runCatching { buildScaledCenterCrop(src, targetW, targetH) }.getOrNull() ?: return@launch
                withContext(Dispatchers.Main) {
                    if (rawBgBitmap !== src || src.isRecycled) {
                        preScaled.recycle()
                        return@withContext
                    }
                    val oldScaled = scaledBgBitmap
                    scaledBgBitmap = preScaled
                    if (oldScaled != null && oldScaled !== preScaled && !oldScaled.isRecycled) oldScaled.recycle()
                    requestSingleDrawIfIdle()
                }
            }
        }

        private fun startLiveObserver() {
            liveCollectorJob?.cancel()
            liveCollectorJob = scope.launch {
                val repo = StatsRepository.getInstance(applicationContext)
                repo.liveNowPlaying.collectLatest {
                    loadLatestSnapshot(repo, initial = false)
                }
            }
        }

        private suspend fun loadLatestSnapshot(repo: StatsRepository, initial: Boolean) {
            val snap = runCatching { repo.loadWidgetSnapshot() }.getOrNull() ?: return
            val cover = snap.coverBitmap?.takeIf { !it.isRecycled }?.let {
                if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it
            } ?: snap.coverUrl?.takeIf { it.isNotBlank() }?.let { loadCachedBitmapSync(applicationContext.cacheDir, it) }

            val key = "${snap.trackArtist.orEmpty()}—${snap.trackTitle.orEmpty()}"
            withContext(Dispatchers.Main) {
                val realPlaying = snap.isLive && snap.isPlaying
                if (optimisticPlaying != null && realPlaying == optimisticPlaying) {
                    optimisticPlaying = null
                }

                if (initial || lastTrackKey == null) {
                    snapshot = snap
                    coverBitmap = cover
                    odoMinutes = snap.todayMinutes.toFloat()
                    lastTrackKey = key
                } else if (choreoMode == ChoreoMode.TRACK_SWAP_OUT) {
                    pendingSnapshot = snap
                    if (cover != null) pendingCover = cover
                    lastTrackKey = key
                } else if (key != lastTrackKey && !snap.trackTitle.isNullOrBlank() && !ejected && choreoMode == ChoreoMode.NONE) {
                    lastTrackKey = key
                    startSwapChoreo(snap, cover)
                } else {
                    snapshot = snap
                    if (cover != null) coverBitmap = cover
                    lastTrackKey = key
                }
                requestSingleDrawIfIdle()
            }
        }

        private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    }
}

private const val ZONE_NONE = -1
private const val ZONE_WHEEL = 1
private const val ZONE_PREV = 2
private const val ZONE_PLAY = 3
private const val ZONE_NEXT = 4
private const val ZONE_EJECT = 5
private const val ZONE_SIDE = 6
private const val ZONE_LYRICS = 7
