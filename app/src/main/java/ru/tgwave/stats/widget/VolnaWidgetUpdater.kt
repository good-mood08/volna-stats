package ru.tgwave.stats.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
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
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object VolnaWidgetUpdater {

    const val ACTION_PLAY_PAUSE = "ru.tgwave.stats.widget.ACTION_PLAY_PAUSE"
    const val ACTION_NEXT = "ru.tgwave.stats.widget.ACTION_NEXT"
    const val ACTION_PREV = "ru.tgwave.stats.widget.ACTION_PREV"
    const val ACTION_TOGGLE_SIDE = "ru.tgwave.stats.widget.ACTION_TOGGLE_SIDE"
    const val ACTION_EJECT = "ru.tgwave.stats.widget.ACTION_EJECT"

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
    const val NAV_OPEN_WIDGET_SETTINGS = "open_widget_settings"
    const val NAV_PIN_DECK = "pin_widget_deck"
    const val NAV_PIN_MINI = "pin_widget_mini"

    private const val REQ_LYRICS_DECK = 4103
    private const val REQ_SETTINGS_DECK = 4104
    private const val REQ_SETTINGS_ODO = 4105
    private const val REQ_LYRICS_MINI = 4203
    private const val REQ_SETTINGS_MINI = 4204
    private const val REQ_PLAY_PAUSE = 4301
    private const val REQ_PREV = 4302
    private const val REQ_NEXT = 4303
    private const val REQ_TOGGLE_SIDE = 4304
    private const val REQ_EJECT = 4305

    private const val ANIM_FRAME_MS = 32L
    private const val ANIM_SCALE = 1.5f
    private const val REST_SCALE = 2.0f
    private const val KEEP_PNG_FILES = 3

    private val renderSeq = AtomicInteger(0)
    private val animGeneration = AtomicLong(0L)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val TP7_SLOT_IDS = intArrayOf(
        R.id.widget_spin_tp7_000,
        R.id.widget_spin_tp7_030,
        R.id.widget_spin_tp7_060,
        R.id.widget_spin_tp7_090,
        R.id.widget_spin_tp7_120,
        R.id.widget_spin_tp7_150,
        R.id.widget_spin_tp7_180,
        R.id.widget_spin_tp7_210,
        R.id.widget_spin_tp7_240,
        R.id.widget_spin_tp7_270,
        R.id.widget_spin_tp7_300,
        R.id.widget_spin_tp7_330
    )

    private val deckLayerCache = VolnaGadgetRenderer.LiveDeckLayerCache()
    private val cacheLock = Any()
    private val isAnimating = AtomicBoolean(false)
    private var reusableAnimBmp: Bitmap? = null

    // Cached PendingIntents (eliminates per-frame ActivityManager IPC spam)
    @Volatile private var piPlayPause: PendingIntent? = null
    @Volatile private var piPrev: PendingIntent? = null
    @Volatile private var piNext: PendingIntent? = null
    @Volatile private var piSide: PendingIntent? = null
    @Volatile private var piEject: PendingIntent? = null

    @Volatile private var cachedActivityPiKey: String? = null
    @Volatile private var piLyricsDeck: PendingIntent? = null
    @Volatile private var piSettingsDeck: PendingIntent? = null
    @Volatile private var piSettingsOdo: PendingIntent? = null
    @Volatile private var piLyricsMini: PendingIntent? = null
    @Volatile private var piSettingsMini: PendingIntent? = null

    @Volatile private var cachedLauncherPackages: List<String>? = null
    @Volatile private var cachedSnapshot: WidgetSnapshot? = null
    @Volatile private var cachedCover: Bitmap? = null
    @Volatile private var cachedCoverKey: String? = null
    @Volatile private var previousTrackSnapshot: WidgetSnapshot? = null
    @Volatile private var previousTrackCover: Bitmap? = null

    @Volatile private var lastExpectedPlaying: Boolean? = null
    @Volatile private var lastExpectedPlayingAtMs: Long = 0L
    @Volatile private var lastKnownPlaying: Boolean? = null
    @Volatile private var lastWidgetPlayActionMs: Long = 0L
    @Volatile private var lastWidgetPlayTarget: Boolean? = null

    // Wall-clock spin phase tracking so TP-7 & reels stop where they actually are
    @Volatile private var spinStartedElapsedMs: Long = 0L
    @Volatile private var spinBaseTp7Deg: Float = 0f
    @Volatile private var spinnersCurrentlyActive: Boolean = false
    @Volatile private var frozenTp7AngleDeg: Float = 0f
    @Volatile private var frozenReelAngleDeg: Float = 0f

    @Volatile private var updateJob: Job? = null
    @Volatile private var animJob: Job? = null
    @Volatile private var externalPauseJob: Job? = null
    @Volatile private var pendingRefreshAfterAnim = false

    @Volatile private var lastLiveSignature: String? = null
    @Volatile private var lastRestingSignature: String? = null
    @Volatile private var lastKnownTrackKey: String? = null
    @Volatile private var lastHadLiveSession: Boolean = false
    @Volatile private var lastSessionRefreshMs: Long = 0L

    fun hasAnyWidgets(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        val deckIds = manager.getAppWidgetIds(ComponentName(context, VolnaDeckWidgetProvider::class.java))
        val miniIds = manager.getAppWidgetIds(ComponentName(context, VolnaMiniWidgetProvider::class.java))
        return deckIds.isNotEmpty() || miniIds.isNotEmpty()
    }

    fun releaseCaches() {
        synchronized(cacheLock) {
            deckLayerCache.recycle()
            reusableAnimBmp?.let { if (!it.isRecycled) it.recycle() }
            reusableAnimBmp = null
        }
        lastRestingSignature = null
        lastHadLiveSession = false
        cachedSnapshot = null
        cachedCover = null
        cachedCoverKey = null
        previousTrackSnapshot = null
        previousTrackCover = null
        spinStartedElapsedMs = 0L
        spinBaseTp7Deg = 0f
        spinnersCurrentlyActive = false
        frozenTp7AngleDeg = 0f
        frozenReelAngleDeg = 0f
    }

    private fun resolveAuthoritativePlaying(snapshot: WidgetSnapshot): Boolean =
        TelegramMediaListenerService.isActivePlaybackPlaying() ?: (snapshot.isLive && snapshot.isPlaying)

    private fun captureFrozenSpinAngles() {
        if (spinnersCurrentlyActive && spinStartedElapsedMs > 0L) {
            val elapsedSec = (SystemClock.elapsedRealtime() - spinStartedElapsedMs).coerceAtLeast(0L) / 1000f
            // Match spin_tp7_*.xml (360° / 10s CW) and spin_ccw_5400.xml (360° / 5.4s CCW)
            frozenTp7AngleDeg = ((spinBaseTp7Deg + elapsedSec * 36f) % 360f + 360f) % 360f
            frozenReelAngleDeg = ((-elapsedSec * (360f / 5.4f)) % 360f + 360f) % 360f
            spinnersCurrentlyActive = false
        }
    }

    private fun nextTp7PhaseTarget(fromDeg: Float, minTravelDeg: Float = 10f): Pair<Float, Int> {
        val norm = ((fromDeg % 360f) + 360f) % 360f
        val stepsUp = ceil(((norm + minTravelDeg) / 30f).toDouble()).toInt()
        val slotIdx = ((stepsUp % 12) + 12) % 12
        val delta = stepsUp * 30f - norm
        return delta to slotIdx
    }

    private fun nearestTp7SlotIndex(angleDeg: Float): Int {
        val norm = ((angleDeg % 360f) + 360f) % 360f
        return ((norm / 30f).roundToInt() % 12 + 12) % 12
    }

    private fun nextReelSymmetryDeltaCcw(fromDeg: Float, minTravelDeg: Float = 16f): Float {
        val norm = ((fromDeg % 60f) + 60f) % 60f
        val travel = if (norm >= minTravelDeg) norm else norm + 60f
        return -travel
    }

    private fun normTrackKey(artist: String?, title: String?): String {
        fun clean(s: String?): String = s.orEmpty()
            .lowercase()
            .replace('ё', 'е')
            .replace(Regex("[\\p{Punct}\\s]+"), " ")
            .trim()
        return "${clean(artist)}—${clean(title)}"
    }

    /**
     * Resolves the next Play/Pause target immediately, safely handling rapid double-taps
     * before MediaSession callbacks echo back.
     */
    fun resolveNextPlayTarget(context: Context): Boolean {
        externalPauseJob?.cancel()
        val now = SystemClock.elapsedRealtime()
        val prev = lastExpectedPlaying
        val next = if (prev != null && now - lastExpectedPlayingAtMs < 1200L) {
            !prev
        } else {
            val current = TelegramMediaListenerService.isActivePlaybackPlaying()
                ?: (StatsRepository.getInstance(context.applicationContext).liveNowPlaying.value?.isPlaying == true)
            !current
        }
        lastExpectedPlaying = next
        lastExpectedPlayingAtMs = now
        lastWidgetPlayActionMs = now
        lastWidgetPlayTarget = next
        return next
    }

    @Volatile private var reconcileJob: Job? = null
    @Volatile private var renderedTrackKey: String? = null
    @Volatile private var renderedPlaying: Boolean = false
    @Volatile private var renderedHasTape: Boolean = false

    /**
     * Self-healing sync: after any live-state change, verify that what is actually drawn on the widget
     * (cassette present / track / playing pose) matches the authoritative player state; if an event was
     * dropped (e.g. debounced pause swallowed during another animation) force a full redraw.
     */
    private fun scheduleReconcile(appContext: Context) {
        reconcileJob?.cancel()
        reconcileJob = scope.launch {
            delay(900L)
            var attempt = 0
            while (attempt < 8) {
                if (!hasAnyWidgets(appContext)) return@launch
                if (isAnimating.get()) {
                    attempt++
                    delay(600L)
                    continue
                }
                val live = StatsRepository.getInstance(appContext).liveNowPlaying.value
                val liveOk = live != null && !live.title.isNullOrBlank()
                val expTape = !WidgetPrefs.isEjected(appContext) && liveOk
                val expKey = if (liveOk) normTrackKey(live!!.artist, live.title) else null
                val expPlaying = expTape &&
                    (TelegramMediaListenerService.isActivePlaybackPlaying() ?: live!!.isPlaying)
                val mismatch = expTape != renderedHasTape ||
                    (expTape && (expKey != renderedTrackKey || expPlaying != renderedPlaying))
                if (mismatch) {
                    lastRestingSignature = null
                    runCatching { updateAllWidgetsSync(appContext, force = true) }
                }
                return@launch
            }
        }
    }

    fun onLiveStateChanged(context: Context, nowPlaying: LiveNowPlaying?) {
        val appContext = context.applicationContext
        onLiveStateChangedInternal(appContext, nowPlaying)
        if (hasAnyWidgets(appContext)) scheduleReconcile(appContext)
    }

    private fun onLiveStateChangedInternal(context: Context, nowPlaying: LiveNowPlaying?) {
        val appContext = context.applicationContext
        // Intentionally omit artistImageUrl (widget never draws artist photo, avoids pointless spinner resets)
        val signature = buildString {
            append(nowPlaying?.title.orEmpty()).append('|')
            append(nowPlaying?.artist.orEmpty()).append('|')
            append(nowPlaying?.isPlaying ?: false).append('|')
            append(nowPlaying?.packageName.orEmpty()).append('|')
            append(nowPlaying?.coverUrl.orEmpty()).append('|')
            append(System.identityHashCode(nowPlaying?.coverBitmap))
        }
        if (signature == lastLiveSignature) return
        lastLiveSignature = signature

        val newTrackKey = normTrackKey(nowPlaying?.artist, nowPlaying?.title)

        if (nowPlaying == null) {
            cachedSnapshot = cachedSnapshot?.copy(isLive = false, isPlaying = false)
            lastExpectedPlaying = null
            if (!hasAnyWidgets(appContext)) {
                lastHadLiveSession = false
                lastKnownPlaying = false
                return
            }
            val hadLive = lastHadLiveSession
            val wasPlaying = lastKnownPlaying == true
            lastKnownPlaying = false
            if (isAnimating.get()) {
                pendingRefreshAfterAnim = true
                return
            }
            if (hadLive && !WidgetPrefs.isEjected(appContext)) {
                externalPauseJob?.cancel()
                externalPauseJob = scope.launch {
                    delay(260L)
                    if (isAnimating.get()) return@launch
                    val stillLive = StatsRepository.getInstance(appContext).liveNowPlaying.value
                    if (stillLive == null && !WidgetPrefs.isEjected(appContext)) {
                        lastHadLiveSession = false
                        animJob?.cancel()
                        animJob = scope.launch {
                            playSessionEndedAnimation(appContext, wasPlaying = wasPlaying)
                        }
                    }
                }
            } else {
                lastHadLiveSession = false
                requestUpdate(appContext, delayMs = 200L, force = false)
            }
            return
        }

        // Preserve previous track snapshot before updating cachedSnapshot for smooth auto-swap
        val cur = cachedSnapshot
        val curKey = cur?.let { normTrackKey(it.trackArtist, it.trackTitle) }
        if (cur != null && cur.isLive && !cur.trackTitle.isNullOrBlank() && curKey != newTrackKey && !nowPlaying.title.isNullOrBlank()) {
            previousTrackSnapshot = cur
            previousTrackCover = cachedCover
        }
        if (cur != null) {
            cachedSnapshot = cur.copy(
                isLive = true,
                isPlaying = nowPlaying.isPlaying,
                trackTitle = nowPlaying.title,
                trackArtist = nowPlaying.artist,
                sourcePackage = nowPlaying.packageName,
                coverUrl = nowPlaying.coverUrl ?: cur.coverUrl
            )
        }
        val realPlaying = nowPlaying.isPlaying
        val nowElapsed = SystemClock.elapsedRealtime()
        if (lastExpectedPlaying == realPlaying && nowElapsed - lastExpectedPlayingAtMs < 2000L) {
            lastExpectedPlaying = null
        }

        if (!hasAnyWidgets(appContext)) {
            lastHadLiveSession = !nowPlaying.title.isNullOrBlank()
            return
        }

        if (isAnimating.get()) {
            pendingRefreshAfterAnim = true
            lastKnownTrackKey = newTrackKey
            lastKnownPlaying = realPlaying
            lastHadLiveSession = !nowPlaying.title.isNullOrBlank()
            return
        }

        val wasLive = lastHadLiveSession
        val prevKey = lastKnownTrackKey
        val prevPlaying = lastKnownPlaying
        lastHadLiveSession = !nowPlaying.title.isNullOrBlank()
        lastKnownTrackKey = newTrackKey
        lastKnownPlaying = realPlaying

        val ejectedNow = WidgetPrefs.isEjected(appContext)
        val trackChanged = wasLive &&
            prevKey != null &&
            newTrackKey != prevKey &&
            !nowPlaying.title.isNullOrBlank() &&
            !ejectedNow

        when {
            !wasLive && !ejectedNow && !nowPlaying.title.isNullOrBlank() -> {
                externalPauseJob?.cancel()
                animJob?.cancel()
                animJob = scope.launch {
                    playEjectAnimation(appContext, forceInsert = true, playAfterInsert = realPlaying)
                }
            }
            realPlaying && ejectedNow -> {
                externalPauseJob?.cancel()
                // External Play while ejected: physically insert cassette and lock into playing state
                animJob?.cancel()
                animJob = scope.launch {
                    playEjectAnimation(appContext, forceInsert = true, playAfterInsert = true)
                }
            }
            trackChanged -> {
                externalPauseJob?.cancel()
                animJob?.cancel()
                animJob = scope.launch {
                    playTrackSwapAnimation(appContext, pressedKeyIndex = -1)
                }
            }
            prevPlaying != null && prevPlaying != realPlaying && !ejectedNow -> {
                val isEcho = nowElapsed - lastWidgetPlayActionMs < 1500L && lastWidgetPlayTarget == realPlaying
                if (isEcho) {
                    externalPauseJob?.cancel()
                    requestUpdate(appContext, delayMs = 250L, force = false)
                } else if (!realPlaying) {
                    // Debounce transient Telegram pause/buffer blips on track switch or muted-volume warning
                    externalPauseJob?.cancel()
                    externalPauseJob = scope.launch {
                        delay(260L)
                        if (isAnimating.get()) return@launch
                        val stillPlaying = TelegramMediaListenerService.isActivePlaybackPlaying() == true ||
                            StatsRepository.getInstance(appContext).liveNowPlaying.value?.isPlaying == true
                        if (!stillPlaying && !WidgetPrefs.isEjected(appContext)) {
                            animJob?.cancel()
                            animJob = scope.launch {
                                playPlayPauseAnimation(appContext, targetPlaying = false, triggeredExternally = true)
                            }
                        }
                    }
                } else {
                    externalPauseJob?.cancel()
                    animJob?.cancel()
                    animJob = scope.launch {
                        playPlayPauseAnimation(appContext, targetPlaying = true, triggeredExternally = true)
                    }
                }
            }
            else -> {
                if (realPlaying) externalPauseJob?.cancel()
                requestUpdate(appContext, delayMs = 320L, force = false)
            }
        }
    }

    fun requestUpdate(context: Context, delayMs: Long = 220L, force: Boolean = false) {
        val appContext = context.applicationContext
        if (!hasAnyWidgets(appContext)) return
        if (isAnimating.get()) {
            pendingRefreshAfterAnim = true
            return
        }
        updateJob?.cancel()
        updateJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (isAnimating.get()) {
                pendingRefreshAfterAnim = true
                return@launch
            }
            runCatching {
                updateAllWidgetsSync(appContext, force = force)
            }
        }
    }

    private suspend fun getFastSnapshotAndCover(appContext: Context): Pair<WidgetSnapshot, Bitmap?> {
        val snap = cachedSnapshot
        if (snap != null) {
            return snap to cachedCover
        }
        val repo = StatsRepository.getInstance(appContext)
        val loaded = repo.loadWidgetSnapshot()
        val cover = resolveCoverBitmap(appContext, loaded)
        cachedSnapshot = loaded
        cachedCover = cover
        return loaded to cover
    }

    private fun computeDeckScaleDp(
        manager: AppWidgetManager,
        deckIds: IntArray,
        shortEdgeDp: Float
    ): Float {
        if (deckIds.isEmpty()) return 1f
        val opts = manager.getAppWidgetOptions(deckIds[0])
        val (safeW, safeH) = computeSafeWidgetSize(opts, fallbackW = 320f, fallbackH = 152f, shortEdgeDp = shortEdgeDp)
        return min(
            safeW / VolnaGadgetRenderer.LOGICAL_DECK_W,
            safeH / VolnaGadgetRenderer.LOGICAL_DECK_H
        ).coerceIn(0.55f, 1.35f)
    }

    private fun shortEdgeDpOf(context: Context): Float {
        val dm = context.resources.displayMetrics
        return (min(dm.widthPixels, dm.heightPixels) / dm.density).coerceAtLeast(280f)
    }

    suspend fun playPlayPauseAnimation(
        context: Context,
        targetPlaying: Boolean,
        triggeredExternally: Boolean = false
    ) {
        val appContext = context.applicationContext
        if (!hasAnyWidgets(appContext)) return
        if (WidgetPrefs.isEjected(appContext)) {
            playEjectAnimation(appContext, forceInsert = true, playAfterInsert = targetPlaying)
            return
        }
        lastKnownPlaying = targetPlaying
        if (!triggeredExternally) {
            lastWidgetPlayActionMs = SystemClock.elapsedRealtime()
            lastWidgetPlayTarget = targetPlaying
        }
        val manager = AppWidgetManager.getInstance(appContext)
        val deckIds = manager.getAppWidgetIds(ComponentName(appContext, VolnaDeckWidgetProvider::class.java))
        if (deckIds.isEmpty()) {
            updateAllWidgetsSync(appContext, overridePlaying = targetPlaying, force = true)
            if (!triggeredExternally) requestUpdate(appContext, delayMs = 900L, force = false)
            return
        }

        externalPauseJob?.cancel()
        val myGen = animGeneration.incrementAndGet()
        animJob?.cancel()
        animJob = coroutineContextJob()
        isAnimating.set(true)
        lastRestingSignature = null
        try {
            val (snapshot, rawCover) = getFastSnapshotAndCover(appContext)
            val hasTape = !WidgetPrefs.isEjected(appContext) && snapshot.isLive && !snapshot.trackTitle.isNullOrBlank()
            if (!hasTape) {
                if (animGeneration.get() == myGen) {
                    updateAllWidgetsSync(appContext, overridePlaying = targetPlaying, force = true)
                }
                return
            }
            val config = WidgetPrefs.loadAppearance(appContext)
            val sideB = WidgetPrefs.isSideB(appContext)
            val layoutRes = deckLayoutFor(config)
            val scaleDp = computeDeckScaleDp(manager, deckIds, shortEdgeDpOf(appContext))
            ensureActivityPendingIntents(appContext, snapshot)

            val startAngle = if (targetPlaying) -28f else 0f
            val endAngle = if (targetPlaying) 0f else -28f
            val startY = if (targetPlaying) -8f else 0f
            val endY = if (targetPlaying) 0f else -8f
            val sideProg = if (sideB) 1f else 0f
            val odo = snapshot.todayMinutes.toFloat()

            captureFrozenSpinAngles()
            val startTp7 = frozenTp7AngleDeg
            val startReel = frozenReelAngleDeg
            val targetSlot: Int
            val tp7Delta: Float
            val reelDelta: Float
            if (targetPlaying) {
                val (d, slot) = nextTp7PhaseTarget(startTp7, 10f)
                tp7Delta = d
                targetSlot = slot
                reelDelta = nextReelSymmetryDeltaCcw(startReel, 16f)
            } else {
                tp7Delta = 10f
                targetSlot = -1
                reelDelta = -14f
            }
            val endTp7 = if (targetPlaying) targetSlot * 30f else (startTp7 + 10f) % 360f
            val endReel = if (targetPlaying) 0f else ((startReel + reelDelta) % 360f + 360f) % 360f

            val frames = 8
            var lastFrameStartMs = 0L
            for (i in 0 until frames - 1) {
                if (animGeneration.get() != myGen) return
                lastFrameStartMs = SystemClock.elapsedRealtime()
                val p = (i + 1).toFloat() / frames.toFloat()
                val e = if (targetPlaying) easeOutCubic(p) else easeInOutQuad(p)
                val tp7Ang = (startTp7 + tp7Delta * easeOutCubic(p)) % 360f
                val reelAng = ((startReel + reelDelta * easeOutCubic(p)) % 360f + 360f) % 360f
                val live = VolnaGadgetRenderer.LiveDeckState(
                    pocketAngleDeg = lerp(startAngle, endAngle, e),
                    cassOffsetY = lerp(startY, endY, e),
                    cassAlpha = 1f,
                    reelAngleDeg = reelAng,
                    tp7AngleDeg = tp7Ang,
                    tapePhase = if (targetPlaying) p * 12f else 0f,
                    odoMinutes = odo,
                    sideProgress = sideProg,
                    pressedKey = if (!triggeredExternally && i <= 1) 1 else -1
                )
                pushAnimDeck4x2Frame(
                    appContext, manager, deckIds, layoutRes, scaleDp,
                    snapshot, rawCover, config, sideB, hasTape = true, isPlayingNow = targetPlaying, live = live
                )
                if (i < frames - 2) {
                    val wait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
                    if (wait > 0L) delay(wait)
                }
            }
            if (animGeneration.get() != myGen) return
            frozenTp7AngleDeg = endTp7
            frozenReelAngleDeg = endReel
            val useSpinnersEnd = targetPlaying && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val restBmp = renderRestingDeckBitmap(
                appContext, snapshot, rawCover, config, sideB, hasTape = true, isPlayingNow = targetPlaying, useSpinners = useSpinnersEnd
            )
            val restUriDeferred = scope.async { saveWidgetPngUri(appContext, "deck4x2", restBmp) }
            val restUri = restUriDeferred.await()
            if (animGeneration.get() != myGen) {
                if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                return
            }
            commitRestingDeckFast(
                appContext = appContext,
                manager = manager,
                deckIds = deckIds,
                layoutRes = layoutRes,
                snapshot = snapshot,
                rawCover = rawCover,
                config = config,
                sideB = sideB,
                ejected = false,
                hasTape = true,
                isPlayingNow = targetPlaying,
                startTp7Slot = if (targetPlaying) targetSlot else null,
                restUri = restUri,
                restBmp = restBmp
            )
        } finally {
            if (animGeneration.get() == myGen) {
                finishAnimation(appContext)
                if (!triggeredExternally) {
                    requestUpdate(appContext, delayMs = 900L, force = false)
                }
            }
        }
    }

    suspend fun playSideFlipAnimation(context: Context) {
        val appContext = context.applicationContext
        if (!hasAnyWidgets(appContext)) return
        val nextSide = !WidgetPrefs.isSideB(appContext)
        val manager = AppWidgetManager.getInstance(appContext)
        val deckIds = manager.getAppWidgetIds(ComponentName(appContext, VolnaDeckWidgetProvider::class.java))
        if (deckIds.isEmpty()) {
            WidgetPrefs.setSideB(appContext, nextSide)
            updateAllWidgetsSync(appContext, force = true)
            return
        }

        externalPauseJob?.cancel()
        val myGen = animGeneration.incrementAndGet()
        animJob?.cancel()
        animJob = coroutineContextJob()
        isAnimating.set(true)
        lastRestingSignature = null
        try {
            val (snapshot, rawCover) = getFastSnapshotAndCover(appContext)
            val hasTape = !WidgetPrefs.isEjected(appContext) && snapshot.isLive && !snapshot.trackTitle.isNullOrBlank()
            if (!hasTape) {
                WidgetPrefs.setSideB(appContext, nextSide)
                if (animGeneration.get() == myGen) {
                    updateAllWidgetsSync(appContext, force = true)
                }
                return
            }
            val config = WidgetPrefs.loadAppearance(appContext)
            captureFrozenSpinAngles()
            val startTp7 = frozenTp7AngleDeg
            val startReel = frozenReelAngleDeg
            val isPlaying = resolveAuthoritativePlaying(snapshot)
            val targetSlot: Int
            val tp7Delta: Float
            val reelDelta: Float
            if (isPlaying) {
                val (d, slot) = nextTp7PhaseTarget(startTp7, 16f)
                tp7Delta = d
                targetSlot = slot
                reelDelta = nextReelSymmetryDeltaCcw(startReel, 20f)
            } else {
                tp7Delta = 0f
                targetSlot = -1
                reelDelta = 0f
            }
            val layoutRes = deckLayoutFor(config)
            val scaleDp = computeDeckScaleDp(manager, deckIds, shortEdgeDpOf(appContext))
            ensureActivityPendingIntents(appContext, snapshot)

            synchronized(cacheLock) {
                VolnaGadgetRenderer.prewarmCassetteSide(appContext, deckLayerCache, snapshot, rawCover, nextSide)
            }

            val restAngle = if (isPlaying) 0f else -28f
            val restY = if (isPlaying) 0f else -8f
            val startSideProg = if (nextSide) 0f else 1f
            val endSideProg = if (nextSide) 1f else 0f
            val odo = snapshot.todayMinutes.toFloat()

            var curSideB = !nextSide
            // 12 beats: 0..10 animated (0..1 lift, 2..4 flip to 86°, swap side at 4, 5..7 flip -86°->0°, 8..10 drop), 11 = HD resting commit
            val frames = 12
            var lastFrameStartMs = 0L
            for (i in 0 until frames - 1) {
                if (animGeneration.get() != myGen) return
                lastFrameStartMs = SystemClock.elapsedRealtime()
                val pAll = (i + 1).toFloat() / frames.toFloat()
                val tp7Ang = if (isPlaying) (startTp7 + tp7Delta * pAll) % 360f else startTp7
                val reelAng = if (isPlaying) ((startReel + reelDelta * pAll) % 360f + 360f) % 360f else startReel
                val sideProg = lerp(startSideProg, endSideProg, easeOutCubic((i + 1).toFloat() / 6f))
                val pocketAngle: Float
                val cassY: Float
                val flipDeg: Float
                val inFront: Boolean

                when {
                    i <= 1 -> {
                        val p = (i + 1) / 2f
                        pocketAngle = lerp(restAngle, -42f, easeOutCubic(p))
                        cassY = lerp(restY, -96f, easeOutCubic(p))
                        flipDeg = 0f
                        inFront = true
                    }
                    i <= 4 -> {
                        val p = (i - 1) / 3f
                        pocketAngle = -42f
                        cassY = -96f
                        flipDeg = lerp(0f, 86f, p * p)
                        inFront = true
                        if (i == 4) {
                            WidgetPrefs.setSideB(appContext, nextSide)
                            curSideB = nextSide
                        }
                    }
                    i <= 7 -> {
                        val p = (i - 4) / 3f
                        pocketAngle = -42f
                        cassY = -96f
                        flipDeg = lerp(-86f, 0f, easeOutCubic(p))
                        inFront = true
                    }
                    else -> {
                        val p = (i - 7) / 3f
                        pocketAngle = lerp(-42f, restAngle, p)
                        cassY = lerp(-96f, restY, easeOutCubic(p))
                        flipDeg = 0f
                        inFront = i < 10
                    }
                }

                val live = VolnaGadgetRenderer.LiveDeckState(
                    pocketAngleDeg = pocketAngle,
                    cassOffsetY = cassY,
                    cassFlipDeg = flipDeg,
                    cassAlpha = 1f,
                    reelAngleDeg = reelAng,
                    tp7AngleDeg = tp7Ang,
                    odoMinutes = odo,
                    sideProgress = sideProg,
                    isInFrontOfDoor = inFront
                )
                pushAnimDeck4x2Frame(
                    appContext, manager, deckIds, layoutRes, scaleDp,
                    snapshot, rawCover, config, curSideB, hasTape = true, isPlayingNow = isPlaying, live = live
                )
                if (i < frames - 2) {
                    val wait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
                    if (wait > 0L) delay(wait)
                }
            }
            if (animGeneration.get() != myGen) return
            WidgetPrefs.setSideB(appContext, nextSide)
            if (isPlaying) {
                frozenTp7AngleDeg = targetSlot * 30f
                frozenReelAngleDeg = 0f
            }
            val useSpinnersEnd = isPlaying && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val (restUri, restBmp) = prepareRestingDeckBitmapAndUri(
                appContext, snapshot, rawCover, config, nextSide, hasTape = true, isPlayingNow = isPlaying, useSpinners = useSpinnersEnd
            )
            if (animGeneration.get() != myGen) {
                if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                return
            }
            val finalWait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
            if (finalWait > 0L) delay(finalWait)
            if (animGeneration.get() != myGen) {
                if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                return
            }
            commitRestingDeckFast(
                appContext = appContext,
                manager = manager,
                deckIds = deckIds,
                layoutRes = layoutRes,
                snapshot = snapshot,
                rawCover = rawCover,
                config = config,
                sideB = nextSide,
                ejected = false,
                hasTape = true,
                isPlayingNow = isPlaying,
                startTp7Slot = if (isPlaying) targetSlot else null,
                restUri = restUri,
                restBmp = restBmp
            )
        } finally {
            if (animGeneration.get() == myGen) {
                finishAnimation(appContext)
            }
        }
    }

    suspend fun playEjectAnimation(
        context: Context,
        forceInsert: Boolean = false,
        playAfterInsert: Boolean = false
    ) {
        val appContext = context.applicationContext
        if (!hasAnyWidgets(appContext)) return
        val nextEjected = if (forceInsert) false else !WidgetPrefs.isEjected(appContext)
        val manager = AppWidgetManager.getInstance(appContext)
        val deckIds = manager.getAppWidgetIds(ComponentName(appContext, VolnaDeckWidgetProvider::class.java))

        if (nextEjected) {
            lastKnownPlaying = false
            lastWidgetPlayActionMs = SystemClock.elapsedRealtime()
            lastWidgetPlayTarget = false
            scope.launch {
                TelegramMediaListenerService.pausePlayback()
            }
        } else if (playAfterInsert) {
            lastKnownPlaying = true
            lastWidgetPlayActionMs = SystemClock.elapsedRealtime()
            lastWidgetPlayTarget = true
        }

        if (deckIds.isEmpty()) {
            WidgetPrefs.setEjected(appContext, nextEjected)
            updateAllWidgetsSync(
                appContext,
                overridePlaying = if (nextEjected) false else if (playAfterInsert) true else null,
                force = true
            )
            if (!nextEjected && playAfterInsert) requestUpdate(appContext, delayMs = 900L, force = false)
            return
        }

        externalPauseJob?.cancel()
        val myGen = animGeneration.incrementAndGet()
        animJob?.cancel()
        animJob = coroutineContextJob()
        isAnimating.set(true)
        lastRestingSignature = null
        try {
            val (snapshot, rawCover) = getFastSnapshotAndCover(appContext)
            val config = WidgetPrefs.loadAppearance(appContext)
            val sideB = WidgetPrefs.isSideB(appContext)
            val sideProg = if (sideB) 1f else 0f
            val odo = snapshot.todayMinutes.toFloat()
            captureFrozenSpinAngles()
            val startTp7 = frozenTp7AngleDeg
            val startReel = frozenReelAngleDeg
            val isPlaying = resolveAuthoritativePlaying(snapshot)
            val layoutRes = deckLayoutFor(config)
            val scaleDp = computeDeckScaleDp(manager, deckIds, shortEdgeDpOf(appContext))
            ensureActivityPendingIntents(appContext, snapshot)

            val frames = 8
            if (nextEjected) {
                val startAngle = if (isPlaying) 0f else -28f
                val startY = if (isPlaying) 0f else -8f
                val tp7Delta = if (isPlaying) 10f else 0f
                val reelDelta = if (isPlaying) -14f else 0f
                var lastFrameStartMs = 0L
                for (i in 0 until frames - 1) {
                    if (animGeneration.get() != myGen) return
                    lastFrameStartMs = SystemClock.elapsedRealtime()
                    val p = (i + 1).toFloat() / frames.toFloat()
                    val e = p * p
                    val eCoast = easeOutCubic(p)
                    val live = VolnaGadgetRenderer.LiveDeckState(
                        pocketAngleDeg = lerp(startAngle, -42f, eCoast),
                        cassOffsetY = lerp(startY, -132f, e),
                        cassAlpha = (1f - (p - 0.25f) / 0.75f).coerceIn(0f, 1f),
                        reelAngleDeg = ((startReel + reelDelta * eCoast) % 360f + 360f) % 360f,
                        tp7AngleDeg = (startTp7 + tp7Delta * eCoast) % 360f,
                        odoMinutes = odo,
                        sideProgress = sideProg,
                        pressedKey = if (i <= 1) 3 else -1
                    )
                    pushAnimDeck4x2Frame(
                        appContext, manager, deckIds, layoutRes, scaleDp,
                        snapshot, rawCover, config, sideB, hasTape = snapshot.isLive && !snapshot.trackTitle.isNullOrBlank(), isPlayingNow = false, live = live
                    )
                    if (i < frames - 2) {
                        val wait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
                        if (wait > 0L) delay(wait)
                    }
                }
                if (animGeneration.get() != myGen) return
                frozenTp7AngleDeg = (startTp7 + tp7Delta) % 360f
                frozenReelAngleDeg = ((startReel + reelDelta) % 360f + 360f) % 360f
                WidgetPrefs.setEjected(appContext, true)
                val (restUri, restBmp) = prepareRestingDeckBitmapAndUri(
                    appContext, snapshot, rawCover, config, sideB, hasTape = false, isPlayingNow = false, useSpinners = false
                )
                if (animGeneration.get() != myGen) {
                    if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                    return
                }
                val finalWait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
                if (finalWait > 0L) delay(finalWait)
                if (animGeneration.get() != myGen) {
                    if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                    return
                }
                commitRestingDeckFast(
                    appContext = appContext,
                    manager = manager,
                    deckIds = deckIds,
                    layoutRes = layoutRes,
                    snapshot = snapshot,
                    rawCover = rawCover,
                    config = config,
                    sideB = sideB,
                    ejected = true,
                    hasTape = false,
                    isPlayingNow = false,
                    startTp7Slot = null,
                    restUri = restUri,
                    restBmp = restBmp
                )
            } else {
                WidgetPrefs.setEjected(appContext, false)
                val hasTapeNow = snapshot.isLive && !snapshot.trackTitle.isNullOrBlank()
                if (!hasTapeNow) {
                    val (restUri, restBmp) = prepareRestingDeckBitmapAndUri(
                        appContext, snapshot, rawCover, config, sideB, hasTape = false, isPlayingNow = false, useSpinners = false
                    )
                    if (animGeneration.get() != myGen) {
                        if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                        return
                    }
                    commitRestingDeckFast(
                        appContext = appContext,
                        manager = manager,
                        deckIds = deckIds,
                        layoutRes = layoutRes,
                        snapshot = snapshot,
                        rawCover = rawCover,
                        config = config,
                        sideB = sideB,
                        ejected = false,
                        hasTape = false,
                        isPlayingNow = false,
                        startTp7Slot = null,
                        restUri = restUri,
                        restBmp = restBmp
                    )
                    return
                }
                val targetPlaying = if (playAfterInsert) true else isPlaying
                val targetAngle = if (targetPlaying) 0f else -28f
                val targetY = if (targetPlaying) 0f else -8f
                val targetSlot: Int
                val tp7Delta: Float
                val reelDelta: Float
                if (targetPlaying) {
                    val (d, slot) = nextTp7PhaseTarget(startTp7, 12f)
                    tp7Delta = d
                    targetSlot = slot
                    reelDelta = nextReelSymmetryDeltaCcw(startReel, 16f)
                } else {
                    tp7Delta = 0f
                    targetSlot = -1
                    reelDelta = 0f
                }
                var lastFrameStartMs = 0L
                for (i in 0 until frames - 1) {
                    if (animGeneration.get() != myGen) return
                    lastFrameStartMs = SystemClock.elapsedRealtime()
                    val p = (i + 1).toFloat() / frames.toFloat()
                    val eCoast = easeOutCubic(p)
                    val pocketAngle: Float
                    val cassY: Float
                    val cassAlpha: Float
                    if (p <= 0.7f) {
                        val sp = p / 0.7f
                        pocketAngle = lerp(-40f, -30f, sp)
                        cassY = lerp(-132f, 0f, easeOutCubic(sp))
                        cassAlpha = (sp / 0.4f).coerceIn(0f, 1f)
                    } else {
                        val sp = (p - 0.7f) / 0.3f
                        pocketAngle = lerp(-30f, targetAngle, easeOutCubic(sp))
                        cassY = lerp(0f, targetY, easeOutCubic(sp))
                        cassAlpha = 1f
                    }
                    val live = VolnaGadgetRenderer.LiveDeckState(
                        pocketAngleDeg = pocketAngle,
                        cassOffsetY = cassY,
                        cassAlpha = cassAlpha,
                        reelAngleDeg = if (targetPlaying) ((startReel + reelDelta * eCoast) % 360f + 360f) % 360f else startReel,
                        tp7AngleDeg = if (targetPlaying) (startTp7 + tp7Delta * eCoast) % 360f else startTp7,
                        odoMinutes = odo,
                        sideProgress = sideProg
                    )
                    pushAnimDeck4x2Frame(
                        appContext, manager, deckIds, layoutRes, scaleDp,
                        snapshot, rawCover, config, sideB, hasTape = true, isPlayingNow = targetPlaying, live = live
                    )
                    if (i < frames - 2) {
                        val wait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
                        if (wait > 0L) delay(wait)
                    }
                }
                if (animGeneration.get() != myGen) return
                if (targetPlaying) {
                    frozenTp7AngleDeg = targetSlot * 30f
                    frozenReelAngleDeg = 0f
                }
                val isPlayingEnd = hasTapeNow && (if (playAfterInsert) true else targetPlaying)
                val useSpinnersEnd = isPlayingEnd && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                val (restUri, restBmp) = prepareRestingDeckBitmapAndUri(
                    appContext, snapshot, rawCover, config, sideB, hasTape = hasTapeNow, isPlayingNow = isPlayingEnd, useSpinners = useSpinnersEnd
                )
                if (animGeneration.get() != myGen) {
                    if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                    return
                }
                val finalWait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
                if (finalWait > 0L) delay(finalWait)
                if (animGeneration.get() != myGen) {
                    if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                    return
                }
                commitRestingDeckFast(
                    appContext = appContext,
                    manager = manager,
                    deckIds = deckIds,
                    layoutRes = layoutRes,
                    snapshot = snapshot,
                    rawCover = rawCover,
                    config = config,
                    sideB = sideB,
                    ejected = false,
                    hasTape = hasTapeNow,
                    isPlayingNow = isPlayingEnd,
                    startTp7Slot = if (isPlayingEnd) targetSlot else null,
                    restUri = restUri,
                    restBmp = restBmp
                )
            }
        } finally {
            if (animGeneration.get() == myGen) {
                finishAnimation(appContext)
                if (!nextEjected && playAfterInsert) {
                    requestUpdate(appContext, delayMs = 900L, force = false)
                }
            }
        }
    }

    suspend fun playTrackSwapAnimation(context: Context, pressedKeyIndex: Int) {
        val appContext = context.applicationContext
        if (!hasAnyWidgets(appContext)) return
        val manager = AppWidgetManager.getInstance(appContext)
        val deckIds = manager.getAppWidgetIds(ComponentName(appContext, VolnaDeckWidgetProvider::class.java))
        if (deckIds.isEmpty()) {
            updateAllWidgetsSync(appContext, force = true)
            return
        }

        externalPauseJob?.cancel()
        val myGen = animGeneration.incrementAndGet()
        animJob?.cancel()
        animJob = coroutineContextJob()
        isAnimating.set(true)
        captureFrozenSpinAngles()
        lastRestingSignature = null
        try {
            val isAutoSwap = pressedKeyIndex < 0
            val outPair = if (isAutoSwap && previousTrackSnapshot != null) {
                previousTrackSnapshot!! to previousTrackCover
            } else {
                getFastSnapshotAndCover(appContext)
            }
            val oldSnap = outPair.first
            val oldCover = outPair.second
            val oldTrackKey = "${oldSnap.trackArtist.orEmpty()}—${oldSnap.trackTitle.orEmpty()}"
            previousTrackSnapshot = null
            previousTrackCover = null

            val config = WidgetPrefs.loadAppearance(appContext)
            val sideB = WidgetPrefs.isSideB(appContext)
            val sideProg = if (sideB) 1f else 0f
            val layoutRes = deckLayoutFor(config)
            val scaleDp = computeDeckScaleDp(manager, deckIds, shortEdgeDpOf(appContext))
            ensureActivityPendingIntents(appContext, oldSnap)

            val wasPlaying = resolveAuthoritativePlaying(oldSnap)
            val startAngle = if (wasPlaying) 0f else -28f
            val startY = if (wasPlaying) 0f else -8f
            val startTp7 = frozenTp7AngleDeg
            val startReel = frozenReelAngleDeg
            val liftTp7Delta = if (wasPlaying) 6f else 0f
            val liftReelDelta = if (wasPlaying) -10f else 0f

            // Frames 0..3: lift & fade out old cassette cleanly until bay is open and empty
            for (i in 0..3) {
                if (animGeneration.get() != myGen) return
                val t0 = SystemClock.elapsedRealtime()
                val p = (i + 1) / 4f
                val eCoast = easeOutCubic(p)
                val live = VolnaGadgetRenderer.LiveDeckState(
                    pocketAngleDeg = lerp(startAngle, -42f, eCoast),
                    cassOffsetY = lerp(startY, -132f, p * p),
                    cassAlpha = (1f - (p - 0.15f) / 0.85f).coerceIn(0f, 1f),
                    reelAngleDeg = ((startReel + liftReelDelta * eCoast) % 360f + 360f) % 360f,
                    tp7AngleDeg = (startTp7 + liftTp7Delta * eCoast) % 360f,
                    odoMinutes = oldSnap.todayMinutes.toFloat(),
                    sideProgress = sideProg,
                    pressedKey = if (i <= 1) pressedKeyIndex else -1
                )
                pushAnimDeck4x2Frame(
                    appContext, manager, deckIds, layoutRes, scaleDp,
                    oldSnap, oldCover, config, sideB, hasTape = true, isPlayingNow = false, live = live
                )
                val wait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - t0)
                if (wait > 0L) delay(wait)
            }
            var midTp7 = (startTp7 + liftTp7Delta) % 360f
            var midReel = ((startReel + liftReelDelta) % 360f + 360f) % 360f
            frozenTp7AngleDeg = midTp7
            frozenReelAngleDeg = midReel

            // While pocket is cleanly open & empty, keep TP-7 spinning while waiting for the new track
            val repo = StatsRepository.getInstance(appContext)
            if (pressedKeyIndex >= 0) {
                val deadline = SystemClock.elapsedRealtime() + 450L
                var arrived = false
                while (SystemClock.elapsedRealtime() < deadline) {
                    if (animGeneration.get() != myGen) return
                    val live = repo.liveNowPlaying.value
                    val liveKey = "${live?.artist.orEmpty()}—${live?.title.orEmpty()}"
                    if (live != null && !live.title.isNullOrBlank() && liveKey != oldTrackKey) {
                        arrived = true
                        break
                    }
                    val wt0 = SystemClock.elapsedRealtime()
                    if (wasPlaying) {
                        midTp7 = (midTp7 + 1.3f) % 360f
                        midReel = ((midReel - 2.4f) % 360f + 360f) % 360f
                        val waitLive = VolnaGadgetRenderer.LiveDeckState(
                            pocketAngleDeg = -42f,
                            cassOffsetY = -132f,
                            cassAlpha = 0f,
                            reelAngleDeg = midReel,
                            tp7AngleDeg = midTp7,
                            odoMinutes = oldSnap.todayMinutes.toFloat(),
                            sideProgress = sideProg
                        )
                        pushAnimDeck4x2Frame(
                            appContext, manager, deckIds, layoutRes, scaleDp,
                            oldSnap, oldCover, config, sideB, hasTape = false, isPlayingNow = false, live = waitLive
                        )
                    }
                    val wWait = 36L - (SystemClock.elapsedRealtime() - wt0)
                    if (wWait > 0L) delay(wWait)
                }
                if (arrived) {
                    val live = repo.liveNowPlaying.value
                    if (live != null && live.coverBitmap == null && live.coverUrl.isNullOrBlank()) {
                        repeat(3) {
                            if (animGeneration.get() != myGen) return
                            val wt0 = SystemClock.elapsedRealtime()
                            if (wasPlaying) {
                                midTp7 = (midTp7 + 1.3f) % 360f
                                midReel = ((midReel - 2.4f) % 360f + 360f) % 360f
                                val waitLive = VolnaGadgetRenderer.LiveDeckState(
                                    pocketAngleDeg = -42f,
                                    cassOffsetY = -132f,
                                    cassAlpha = 0f,
                                    reelAngleDeg = midReel,
                                    tp7AngleDeg = midTp7,
                                    odoMinutes = oldSnap.todayMinutes.toFloat(),
                                    sideProgress = sideProg
                                )
                                pushAnimDeck4x2Frame(
                                    appContext, manager, deckIds, layoutRes, scaleDp,
                                    oldSnap, oldCover, config, sideB, hasTape = false, isPlayingNow = false, live = waitLive
                                )
                            }
                            val wWait = 36L - (SystemClock.elapsedRealtime() - wt0)
                            if (wWait > 0L) delay(wWait)
                        }
                    }
                }
            }
            frozenTp7AngleDeg = midTp7
            frozenReelAngleDeg = midReel

            if (animGeneration.get() != myGen) return
            val freshLive = repo.liveNowPlaying.value
            val freshSnap = if (freshLive != null && !freshLive.title.isNullOrBlank()) {
                oldSnap.copy(
                    isLive = true,
                    isPlaying = freshLive.isPlaying,
                    trackTitle = freshLive.title,
                    trackArtist = freshLive.artist,
                    sourcePackage = freshLive.packageName,
                    coverUrl = freshLive.coverUrl ?: oldSnap.coverUrl,
                    coverBitmap = freshLive.coverBitmap,
                    durationMs = freshLive.durationMs
                )
            } else {
                oldSnap
            }
            val freshCover = resolveCoverBitmap(appContext, freshSnap)
            synchronized(cacheLock) {
                VolnaGadgetRenderer.prewarmCassetteSide(appContext, deckLayerCache, freshSnap, freshCover, sideB)
            }
            cachedSnapshot = freshSnap
            cachedCover = freshCover
            lastKnownTrackKey = normTrackKey(freshSnap.trackArtist, freshSnap.trackTitle)
            ensureActivityPendingIntents(appContext, freshSnap)

            // Guard against transient isPlaying=false emitted briefly between Telegram/Yandex tracks
            var nowPlaying = freshSnap.isLive && freshSnap.isPlaying
            if (wasPlaying && !nowPlaying) {
                val playDeadline = SystemClock.elapsedRealtime() + 180L
                while (SystemClock.elapsedRealtime() < playDeadline) {
                    if (animGeneration.get() != myGen) return
                    if (repo.liveNowPlaying.value?.isPlaying == true) {
                        nowPlaying = true
                        break
                    }
                    delay(35L)
                }
            }
            val effectiveEndPlaying = if (wasPlaying) true else nowPlaying
            lastKnownPlaying = effectiveEndPlaying
            if (wasPlaying) {
                lastWidgetPlayActionMs = SystemClock.elapsedRealtime()
                lastWidgetPlayTarget = true
            }
            val endAngle = if (effectiveEndPlaying) 0f else -28f
            val endY = if (effectiveEndPlaying) 0f else -8f
            val hasTape = !WidgetPrefs.isEjected(appContext) && freshSnap.isLive && !freshSnap.trackTitle.isNullOrBlank()
            val targetSlot: Int
            val inTp7Delta: Float
            val inReelDelta: Float
            if (effectiveEndPlaying && hasTape) {
                val (d, slot) = nextTp7PhaseTarget(midTp7, 12f)
                inTp7Delta = d
                targetSlot = slot
                inReelDelta = nextReelSymmetryDeltaCcw(midReel, 16f)
            } else {
                inTp7Delta = 0f
                targetSlot = -1
                inReelDelta = 0f
            }

            var lastFrameStartMs = SystemClock.elapsedRealtime()
            if (hasTape) {
                // 4 drop frames (pTotal = 1/6 .. 4/6)
                for (i in 0..3) {
                    if (animGeneration.get() != myGen) return
                    lastFrameStartMs = SystemClock.elapsedRealtime()
                    val p = (i + 1) / 4f
                    val pTotal = (i + 1) / 6f
                    val eSpin = easeOutCubic(pTotal)
                    val live = VolnaGadgetRenderer.LiveDeckState(
                        pocketAngleDeg = lerp(-42f, -34f, p),
                        cassOffsetY = lerp(-132f, 0f, easeOutCubic(p)),
                        cassAlpha = (p / 0.4f).coerceIn(0f, 1f),
                        reelAngleDeg = if (effectiveEndPlaying) ((midReel + inReelDelta * eSpin) % 360f + 360f) % 360f else midReel,
                        tp7AngleDeg = if (effectiveEndPlaying) (midTp7 + inTp7Delta * eSpin) % 360f else midTp7,
                        odoMinutes = freshSnap.todayMinutes.toFloat(),
                        sideProgress = sideProg
                    )
                    pushAnimDeck4x2Frame(
                        appContext, manager, deckIds, layoutRes, scaleDp,
                        freshSnap, freshCover, config, sideB, hasTape = true, isPlayingNow = effectiveEndPlaying, live = live
                    )
                    val wait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
                    if (wait > 0L) delay(wait)
                }

                // 5th frame: half-close pocket door (pTotal = 5/6) — 6/6 is pre-built HD resting commit
                if (animGeneration.get() != myGen) return
                lastFrameStartMs = SystemClock.elapsedRealtime()
                val eSpin = easeOutCubic(5f / 6f)
                val live = VolnaGadgetRenderer.LiveDeckState(
                    pocketAngleDeg = lerp(-34f, endAngle, 0.5f),
                    cassOffsetY = lerp(0f, endY, 0.5f),
                    cassAlpha = 1f,
                    reelAngleDeg = if (effectiveEndPlaying) ((midReel + inReelDelta * eSpin) % 360f + 360f) % 360f else midReel,
                    tp7AngleDeg = if (effectiveEndPlaying) (midTp7 + inTp7Delta * eSpin) % 360f else midTp7,
                    odoMinutes = freshSnap.todayMinutes.toFloat(),
                    sideProgress = sideProg
                )
                pushAnimDeck4x2Frame(
                    appContext, manager, deckIds, layoutRes, scaleDp,
                    freshSnap, freshCover, config, sideB, hasTape = true, isPlayingNow = effectiveEndPlaying, live = live
                )
            }

            if (animGeneration.get() != myGen) return
            if (effectiveEndPlaying && hasTape) {
                frozenTp7AngleDeg = targetSlot * 30f
                frozenReelAngleDeg = 0f
            } else {
                frozenTp7AngleDeg = midTp7
                frozenReelAngleDeg = midReel
            }
            val finalPlaying = hasTape && effectiveEndPlaying
            val useSpinnersEnd = finalPlaying && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val (restUri, restBmp) = prepareRestingDeckBitmapAndUri(
                appContext, freshSnap, freshCover, config, sideB, hasTape = hasTape, isPlayingNow = finalPlaying, useSpinners = useSpinnersEnd
            )
            if (animGeneration.get() != myGen) {
                if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                return
            }
            if (hasTape) {
                val finalWait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
                if (finalWait > 0L) delay(finalWait)
                if (animGeneration.get() != myGen) {
                    if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                    return
                }
            }
            commitRestingDeckFast(
                appContext = appContext,
                manager = manager,
                deckIds = deckIds,
                layoutRes = layoutRes,
                snapshot = freshSnap,
                rawCover = freshCover,
                config = config,
                sideB = sideB,
                ejected = WidgetPrefs.isEjected(appContext),
                hasTape = hasTape,
                isPlayingNow = finalPlaying,
                startTp7Slot = if (finalPlaying) targetSlot else null,
                restUri = restUri,
                restBmp = restBmp
            )
        } finally {
            if (animGeneration.get() == myGen) {
                finishAnimation(appContext)
                requestUpdate(appContext, delayMs = 900L, force = false)
            }
        }
    }

    private suspend fun playSessionEndedAnimation(context: Context, wasPlaying: Boolean) {
        val appContext = context.applicationContext
        if (!hasAnyWidgets(appContext)) return
        val manager = AppWidgetManager.getInstance(appContext)
        val deckIds = manager.getAppWidgetIds(ComponentName(appContext, VolnaDeckWidgetProvider::class.java))
        if (deckIds.isEmpty()) {
            updateAllWidgetsSync(appContext, overridePlaying = false, force = true)
            return
        }
        val myGen = animGeneration.incrementAndGet()
        animJob?.cancel()
        animJob = coroutineContextJob()
        isAnimating.set(true)
        lastRestingSignature = null
        try {
            val (snapshot, rawCover) = getFastSnapshotAndCover(appContext)
            val config = WidgetPrefs.loadAppearance(appContext)
            val sideB = WidgetPrefs.isSideB(appContext)
            val sideProg = if (sideB) 1f else 0f
            val odo = snapshot.todayMinutes.toFloat()
            captureFrozenSpinAngles()
            val startTp7 = frozenTp7AngleDeg
            val startReel = frozenReelAngleDeg
            val tp7Delta = if (wasPlaying) 10f else 0f
            val reelDelta = if (wasPlaying) -14f else 0f
            val startAngle = if (wasPlaying) 0f else -28f
            val startY = if (wasPlaying) 0f else -8f
            val layoutRes = deckLayoutFor(config)
            val scaleDp = computeDeckScaleDp(manager, deckIds, shortEdgeDpOf(appContext))
            ensureActivityPendingIntents(appContext, snapshot.copy(isLive = false, isPlaying = false))

            val frames = 8
            var lastFrameStartMs = 0L
            for (i in 0 until frames - 1) {
                if (animGeneration.get() != myGen) return
                lastFrameStartMs = SystemClock.elapsedRealtime()
                val p = (i + 1).toFloat() / frames.toFloat()
                val e = p * p
                val eCoast = easeOutCubic(p)
                val live = VolnaGadgetRenderer.LiveDeckState(
                    pocketAngleDeg = lerp(startAngle, -42f, eCoast),
                    cassOffsetY = lerp(startY, -132f, e),
                    cassAlpha = (1f - (p - 0.25f) / 0.75f).coerceIn(0f, 1f),
                    reelAngleDeg = ((startReel + reelDelta * eCoast) % 360f + 360f) % 360f,
                    tp7AngleDeg = (startTp7 + tp7Delta * eCoast) % 360f,
                    odoMinutes = odo,
                    sideProgress = sideProg
                )
                pushAnimDeck4x2Frame(
                    appContext, manager, deckIds, layoutRes, scaleDp,
                    snapshot, rawCover, config, sideB,
                    hasTape = !snapshot.trackTitle.isNullOrBlank(),
                    isPlayingNow = false,
                    live = live
                )
                if (i < frames - 2) {
                    val wait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
                    if (wait > 0L) delay(wait)
                }
            }
            if (animGeneration.get() != myGen) return
            frozenTp7AngleDeg = (startTp7 + tp7Delta) % 360f
            frozenReelAngleDeg = ((startReel + reelDelta) % 360f + 360f) % 360f
            val emptySnap = snapshot.copy(isLive = false, isPlaying = false)
            cachedSnapshot = emptySnap
            val (restUri, restBmp) = prepareRestingDeckBitmapAndUri(
                appContext, emptySnap, rawCover, config, sideB, hasTape = false, isPlayingNow = false, useSpinners = false
            )
            if (animGeneration.get() != myGen) {
                if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                return
            }
            val finalWait = ANIM_FRAME_MS - (SystemClock.elapsedRealtime() - lastFrameStartMs)
            if (finalWait > 0L) delay(finalWait)
            if (animGeneration.get() != myGen) {
                if (restUri != null && !restBmp.isRecycled) restBmp.recycle()
                return
            }
            commitRestingDeckFast(
                appContext = appContext,
                manager = manager,
                deckIds = deckIds,
                layoutRes = layoutRes,
                snapshot = emptySnap,
                rawCover = rawCover,
                config = config,
                sideB = sideB,
                ejected = WidgetPrefs.isEjected(appContext),
                hasTape = false,
                isPlayingNow = false,
                startTp7Slot = null,
                restUri = restUri,
                restBmp = restBmp
            )
        } finally {
            if (animGeneration.get() == myGen) {
                finishAnimation(appContext)
            }
        }
    }

    private fun finishAnimation(appContext: Context) {
        isAnimating.set(false)
        if (pendingRefreshAfterAnim) {
            pendingRefreshAfterAnim = false
            requestUpdate(appContext, delayMs = 200L, force = false)
        }
    }

    private fun deckLayoutFor(config: WidgetAppearanceConfig): Int =
        if (config.txtLayout == WidgetTxtLayout.BAR) R.layout.widget_volna_deck
        else R.layout.widget_volna_deck_side

    private fun getOrCreateReusableAnimBmp(): Bitmap {
        val w = (VolnaGadgetRenderer.LOGICAL_DECK_W * ANIM_SCALE).roundToInt().coerceAtLeast(1)
        val h = (VolnaGadgetRenderer.LOGICAL_DECK_H * ANIM_SCALE).roundToInt().coerceAtLeast(1)
        val existing = reusableAnimBmp
        if (existing != null && !existing.isRecycled && existing.width == w && existing.height == h) {
            return existing
        }
        if (existing != null && !existing.isRecycled) existing.recycle()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { reusableAnimBmp = it }
    }

    /**
     * Constant-size (~546 KB at 1.5x) single-call frame replacement via updateAppWidget().
     * Unlike partiallyUpdateAppWidget(), this replaces the previous RemoteViews completely
     * so system_server never accumulates bitmaps past the 1 MB Binder limit.
     */
    private fun pushAnimDeck4x2Frame(
        appContext: Context,
        manager: AppWidgetManager,
        deckIds: IntArray,
        deckLayoutRes: Int,
        scaleDp: Float,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        hasTape: Boolean,
        isPlayingNow: Boolean,
        live: VolnaGadgetRenderer.LiveDeckState
    ) {
        val bmp = synchronized(cacheLock) {
            val target = getOrCreateReusableAnimBmp()
            VolnaGadgetRenderer.renderLiveDeck4x2Into(
                target = target,
                context = appContext,
                cache = deckLayerCache,
                snapshot = snapshot,
                rawCover = rawCover,
                config = config,
                sideB = sideB,
                hasTape = hasTape,
                isPlayingNow = isPlayingNow,
                hideStaticSpinners = false,
                live = live,
                scale = ANIM_SCALE
            )
            target
        }

        val v = RemoteViews(appContext.packageName, deckLayoutRes)
        v.setImageViewBitmap(R.id.widget_gadget_canvas, bmp)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            v.setViewLayoutWidth(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_DECK_W * scaleDp, TypedValue.COMPLEX_UNIT_DIP)
            v.setViewLayoutHeight(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_DECK_H * scaleDp, TypedValue.COMPLEX_UNIT_DIP)
            positionSpinners(
                views = v,
                show = false,
                hubVariant = VolnaGadgetRenderer.ReelHubVariant.LIGHT,
                scaleDp = scaleDp,
                reelLCx = VolnaGadgetRenderer.DECK_REEL_L_CX,
                reelRCx = VolnaGadgetRenderer.DECK_REEL_R_CX,
                reelCy = VolnaGadgetRenderer.DECK_REEL_CY,
                reelSize = VolnaGadgetRenderer.DECK_REEL_SIZE,
                tp7Cx = VolnaGadgetRenderer.DECK_TP7_CX,
                tp7Cy = VolnaGadgetRenderer.DECK_TP7_CY,
                tp7Size = VolnaGadgetRenderer.DECK_TP7_SIZE
            )
        }
        spinnersCurrentlyActive = false
        bindDeckClickIntentsCached(appContext, v)
        manager.updateAppWidget(deckIds, v)
    }

    private fun ensureBroadcastPendingIntents(context: Context) {
        if (piPlayPause == null) piPlayPause = buildActionBroadcastIntent(context, REQ_PLAY_PAUSE, ACTION_PLAY_PAUSE)
        if (piPrev == null) piPrev = buildActionBroadcastIntent(context, REQ_PREV, ACTION_PREV)
        if (piNext == null) piNext = buildActionBroadcastIntent(context, REQ_NEXT, ACTION_NEXT)
        if (piSide == null) piSide = buildActionBroadcastIntent(context, REQ_TOGGLE_SIDE, ACTION_TOGGLE_SIDE)
        if (piEject == null) piEject = buildActionBroadcastIntent(context, REQ_EJECT, ACTION_EJECT)
    }

    private fun ensureActivityPendingIntents(context: Context, snapshot: WidgetSnapshot) {
        val hasTrack = !snapshot.trackTitle.isNullOrBlank()
        val key = "${snapshot.trackArtist.orEmpty()}|${snapshot.trackTitle.orEmpty()}|${snapshot.isLive}|$hasTrack"
        if (key == cachedActivityPiKey && piLyricsDeck != null && piSettingsDeck != null && piSettingsOdo != null) {
            return
        }
        cachedActivityPiKey = key
        val navLyrics = if (hasTrack) NAV_OPEN_LYRICS else NAV_OPEN_HOME
        piLyricsDeck = buildActivityPendingIntent(context, REQ_LYRICS_DECK, navLyrics, snapshot)
        piSettingsDeck = buildActivityPendingIntent(context, REQ_SETTINGS_DECK, NAV_OPEN_WIDGET_SETTINGS, snapshot)
        piSettingsOdo = buildActivityPendingIntent(context, REQ_SETTINGS_ODO, NAV_OPEN_WIDGET_SETTINGS, snapshot)
        piLyricsMini = buildActivityPendingIntent(context, REQ_LYRICS_MINI, navLyrics, snapshot)
        piSettingsMini = buildActivityPendingIntent(context, REQ_SETTINGS_MINI, NAV_OPEN_WIDGET_SETTINGS, snapshot)
    }

    private fun bindDeckClickIntentsCached(context: Context, v: RemoteViews) {
        ensureBroadcastPendingIntents(context)
        piSettingsDeck?.let { v.setOnClickPendingIntent(R.id.widget_btn_wheel, it) }
        piSettingsOdo?.let { v.setOnClickPendingIntent(R.id.widget_btn_settings_odo, it) }
        piSide?.let { v.setOnClickPendingIntent(R.id.widget_btn_side, it) }
        piPrev?.let { v.setOnClickPendingIntent(R.id.widget_btn_prev, it) }
        piPlayPause?.let { v.setOnClickPendingIntent(R.id.widget_btn_play_pause, it) }
        piNext?.let { v.setOnClickPendingIntent(R.id.widget_btn_next, it) }
        piEject?.let { v.setOnClickPendingIntent(R.id.widget_btn_eject, it) }
        piLyricsDeck?.let { v.setOnClickPendingIntent(R.id.widget_btn_lyrics, it) }
    }

    private fun bindMiniClickIntentsCached(context: Context, v: RemoteViews) {
        ensureBroadcastPendingIntents(context)
        piSettingsMini?.let { v.setOnClickPendingIntent(R.id.widget_btn_wheel, it) }
        piSide?.let { v.setOnClickPendingIntent(R.id.widget_btn_side, it) }
        piPlayPause?.let { v.setOnClickPendingIntent(R.id.widget_btn_play_pause, it) }
        piLyricsMini?.let { v.setOnClickPendingIntent(R.id.widget_btn_lyrics, it) }
        piEject?.let { v.setOnClickPendingIntent(R.id.widget_btn_eject, it) }
    }

    private fun buildRestingSignature(
        deckIds: IntArray,
        miniIds: IntArray,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        ejected: Boolean,
        hasTape: Boolean,
        isPlayingNow: Boolean,
        trackKey: String,
        todayMinutes: Int,
        wearStage: WidgetWearStage,
        stableCoverKey: String,
        useSpinners: Boolean
    ): String {
        // Skip routine 1-minute odometer-only redraws while GPU spinners are active so TP-7 & reels never reset mid-song
        val odoKey = if (useSpinners) "playing" else todayMinutes.toString()
        return "${deckIds.joinToString(",")}|${miniIds.joinToString(",")}|${config.theme.id}|${config.keyStyle.id}|${config.txtLayout.id}|$sideB|$ejected|$hasTape|$isPlayingNow|$trackKey|$odoKey|${wearStage.id}|$stableCoverKey"
    }

    private fun renderRestingDeckBitmap(
        appContext: Context,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        hasTape: Boolean,
        isPlayingNow: Boolean,
        useSpinners: Boolean
    ): Bitmap {
        val restLive = when {
            !hasTape -> VolnaGadgetRenderer.LiveDeckState(
                pocketAngleDeg = -42f,
                cassOffsetY = -138f,
                cassAlpha = 0f,
                reelAngleDeg = frozenReelAngleDeg,
                tp7AngleDeg = frozenTp7AngleDeg,
                odoMinutes = snapshot.todayMinutes.toFloat(),
                sideProgress = if (sideB) 1f else 0f
            )
            isPlayingNow -> VolnaGadgetRenderer.LiveDeckState(
                pocketAngleDeg = 0f,
                cassOffsetY = 0f,
                cassAlpha = 1f,
                odoMinutes = snapshot.todayMinutes.toFloat(),
                sideProgress = if (sideB) 1f else 0f
            )
            else -> VolnaGadgetRenderer.LiveDeckState(
                pocketAngleDeg = -28f,
                cassOffsetY = -8f,
                cassAlpha = 1f,
                reelAngleDeg = frozenReelAngleDeg,
                tp7AngleDeg = frozenTp7AngleDeg,
                odoMinutes = snapshot.todayMinutes.toFloat(),
                sideProgress = if (sideB) 1f else 0f
            )
        }
        return synchronized(cacheLock) {
            VolnaGadgetRenderer.renderLiveDeck4x2Bitmap(
                context = appContext,
                cache = deckLayerCache,
                snapshot = snapshot,
                rawCover = rawCover,
                config = config,
                sideB = sideB,
                hasTape = hasTape,
                isPlayingNow = isPlayingNow,
                hideStaticSpinners = useSpinners,
                live = restLive,
                scale = REST_SCALE
            )
        }
    }

    private fun prepareRestingDeckBitmapAndUri(
        appContext: Context,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        hasTape: Boolean,
        isPlayingNow: Boolean,
        useSpinners: Boolean
    ): Pair<Uri?, Bitmap> {
        val deckBmp = renderRestingDeckBitmap(
            appContext, snapshot, rawCover, config, sideB, hasTape, isPlayingNow, useSpinners
        )
        val deckUri = saveWidgetPngUri(appContext, "deck4x2", deckBmp)
        return deckUri to deckBmp
    }

    private fun commitRestingDeckFast(
        appContext: Context,
        manager: AppWidgetManager,
        deckIds: IntArray,
        layoutRes: Int,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        ejected: Boolean,
        hasTape: Boolean,
        isPlayingNow: Boolean,
        startTp7Slot: Int?,
        restUri: Uri?,
        restBmp: Bitmap
    ) {
        val useSpinners = isPlayingNow && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val hubVariant = VolnaGadgetRenderer.hubVariantForTrack(snapshot.trackArtist, snapshot.trackTitle)
        val wearStage = WidgetWearStage.fromMonthMinutes(snapshot.monthMinutes)
        val stableCoverKey = if (rawCover != null && !rawCover.isRecycled) (cachedCoverKey ?: "none") else "none"
        val trackKey = normTrackKey(snapshot.trackArtist, snapshot.trackTitle)
        val miniIds = manager.getAppWidgetIds(ComponentName(appContext, VolnaMiniWidgetProvider::class.java))

        lastRestingSignature = buildRestingSignature(
            deckIds = deckIds,
            miniIds = miniIds,
            config = config,
            sideB = sideB,
            ejected = ejected,
            hasTape = hasTape,
            isPlayingNow = isPlayingNow,
            trackKey = trackKey,
            todayMinutes = snapshot.todayMinutes,
            wearStage = wearStage,
            stableCoverKey = stableCoverKey,
            useSpinners = useSpinners
        )
        lastKnownPlaying = isPlayingNow
        renderedTrackKey = trackKey
        renderedPlaying = isPlayingNow
        renderedHasTape = hasTape

        val activeTp7Slot = if (useSpinners) {
            val slot = startTp7Slot ?: nearestTp7SlotIndex(frozenTp7AngleDeg)
            spinBaseTp7Deg = slot * 30f
            spinStartedElapsedMs = SystemClock.elapsedRealtime()
            spinnersCurrentlyActive = true
            slot
        } else {
            spinnersCurrentlyActive = false
            0
        }

        val shortEdgeDp = shortEdgeDpOf(appContext)
        for (id in deckIds) {
            val opts = manager.getAppWidgetOptions(id)
            val (safeW, safeH) = computeSafeWidgetSize(opts, fallbackW = 320f, fallbackH = 152f, shortEdgeDp = shortEdgeDp)
            val v = RemoteViews(appContext.packageName, layoutRes)
            bindWidgetImage(v, restUri, restBmp)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val s = min(
                    safeW / VolnaGadgetRenderer.LOGICAL_DECK_W,
                    safeH / VolnaGadgetRenderer.LOGICAL_DECK_H
                ).coerceIn(0.55f, 1.35f)
                v.setViewLayoutWidth(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_DECK_W * s, TypedValue.COMPLEX_UNIT_DIP)
                v.setViewLayoutHeight(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_DECK_H * s, TypedValue.COMPLEX_UNIT_DIP)
                positionSpinners(
                    views = v,
                    show = useSpinners,
                    hubVariant = hubVariant,
                    scaleDp = s,
                    reelLCx = VolnaGadgetRenderer.DECK_REEL_L_CX,
                    reelRCx = VolnaGadgetRenderer.DECK_REEL_R_CX,
                    reelCy = VolnaGadgetRenderer.DECK_REEL_CY,
                    reelSize = VolnaGadgetRenderer.DECK_REEL_SIZE,
                    tp7Cx = VolnaGadgetRenderer.DECK_TP7_CX,
                    tp7Cy = VolnaGadgetRenderer.DECK_TP7_CY,
                    tp7Size = VolnaGadgetRenderer.DECK_TP7_SIZE,
                    tp7SlotIndex = activeTp7Slot,
                    showTapeFlow = hasTape,
                    sideB = sideB,
                    tapeLeftDp = 21f,
                    tapeTopDp = 23f,
                    tapeWidthDp = 190f,
                    tapeHeightDp = 118f
                )
            }
            bindDeckClickIntentsCached(appContext, v)
            manager.updateAppWidget(id, v)
        }
        if (restUri != null && !restBmp.isRecycled) restBmp.recycle()

        if (miniIds.isNotEmpty()) {
            scope.launch {
                runCatching {
                    updateMiniWidgetsAsync(
                        appContext = appContext,
                        manager = manager,
                        miniIds = miniIds,
                        snapshot = snapshot,
                        rawCover = rawCover,
                        config = config,
                        sideB = sideB,
                        ejected = ejected || !hasTape,
                        isPlayingNow = isPlayingNow,
                        useSpinners = useSpinners,
                        hubVariant = hubVariant,
                        shortEdgeDp = shortEdgeDp,
                        activeTp7Slot = activeTp7Slot
                    )
                }
            }
        }
        if (hasTape) {
            scope.launch {
                if (!isAnimating.get()) {
                    synchronized(cacheLock) {
                        VolnaGadgetRenderer.prewarmCassetteSide(appContext, deckLayerCache, snapshot, rawCover, !sideB)
                    }
                }
            }
        }
    }

    private fun updateMiniWidgetsAsync(
        appContext: Context,
        manager: AppWidgetManager,
        miniIds: IntArray,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        ejected: Boolean,
        isPlayingNow: Boolean,
        useSpinners: Boolean,
        hubVariant: VolnaGadgetRenderer.ReelHubVariant,
        shortEdgeDp: Float,
        activeTp7Slot: Int
    ) {
        val miniBmp = VolnaGadgetRenderer.renderMini2x2(
            context = appContext,
            snapshot = snapshot,
            rawCover = rawCover,
            config = config,
            sideB = sideB,
            ejected = ejected,
            animPhase = WidgetAnimPhase.IDLE,
            hideStaticSpinners = useSpinners,
            scale = REST_SCALE,
            tp7AngleDeg = if (useSpinners) 0f else frozenTp7AngleDeg,
            reelAngleDeg = if (useSpinners) 0f else frozenReelAngleDeg
        )
        val miniUri = saveWidgetPngUri(appContext, "mini2x2", miniBmp)
        for (id in miniIds) {
            val opts = manager.getAppWidgetOptions(id)
            val (safeW, safeH) = computeSafeWidgetSize(opts, fallbackW = 164f, fallbackH = 164f, shortEdgeDp = shortEdgeDp)
            val v = RemoteViews(appContext.packageName, R.layout.widget_volna_mini)
            bindWidgetImage(v, miniUri, miniBmp)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val s = min(
                    safeW / VolnaGadgetRenderer.LOGICAL_MINI_W,
                    safeH / VolnaGadgetRenderer.LOGICAL_MINI_H
                ).coerceIn(0.55f, 1.35f)
                v.setViewLayoutWidth(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_MINI_W * s, TypedValue.COMPLEX_UNIT_DIP)
                v.setViewLayoutHeight(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_MINI_H * s, TypedValue.COMPLEX_UNIT_DIP)
                positionSpinners(
                    views = v,
                    show = useSpinners,
                    hubVariant = hubVariant,
                    scaleDp = s,
                    reelLCx = VolnaGadgetRenderer.MINI_REEL_L_CX,
                    reelRCx = VolnaGadgetRenderer.MINI_REEL_R_CX,
                    reelCy = VolnaGadgetRenderer.MINI_REEL_CY,
                    reelSize = VolnaGadgetRenderer.MINI_REEL_SIZE,
                    tp7Cx = VolnaGadgetRenderer.MINI_TP7_CX,
                    tp7Cy = VolnaGadgetRenderer.MINI_TP7_CY,
                    tp7Size = VolnaGadgetRenderer.MINI_TP7_SIZE,
                    tp7SlotIndex = activeTp7Slot,
                    showTapeFlow = useSpinners,
                    sideB = sideB,
                    tapeLeftDp = 18f,
                    tapeTopDp = 18f,
                    tapeWidthDp = 132f,
                    tapeHeightDp = 78f
                )
            }
            bindMiniClickIntentsCached(appContext, v)
            manager.updateAppWidget(id, v)
        }
        if (miniUri != null && !miniBmp.isRecycled) miniBmp.recycle()
    }

    suspend fun updateAllWidgetsSync(
        context: Context,
        animPhase: WidgetAnimPhase = WidgetAnimPhase.IDLE,
        overridePlaying: Boolean? = null,
        force: Boolean = false,
        startTp7Slot: Int? = null
    ) {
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
        val trackKey = normTrackKey(snapshot.trackArtist, snapshot.trackTitle)
        lastKnownTrackKey = trackKey
        val rawCover = resolveCoverBitmap(appContext, snapshot)
        cachedSnapshot = snapshot
        cachedCover = rawCover

        val hasTrack = !snapshot.trackTitle.isNullOrBlank()
        val config = WidgetPrefs.loadAppearance(appContext)
        val sideB = WidgetPrefs.isSideB(appContext)
        val ejected = WidgetPrefs.isEjected(appContext)
        val hasLiveSession = snapshot.isLive && hasTrack
        lastHadLiveSession = hasLiveSession
        val hasTape = !ejected && hasLiveSession
        val effectivePlaying = overridePlaying ?: if (snapshot.isLive) {
            TelegramMediaListenerService.isActivePlaybackPlaying() ?: snapshot.isPlaying
        } else {
            false
        }
        val isPlayingNow = hasTape && effectivePlaying && animPhase == WidgetAnimPhase.IDLE
        val useSpinners = isPlayingNow && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val hubVariant = VolnaGadgetRenderer.hubVariantForTrack(snapshot.trackArtist, snapshot.trackTitle)
        val wearStage = WidgetWearStage.fromMonthMinutes(snapshot.monthMinutes)
        val stableCoverKey = if (rawCover != null && !rawCover.isRecycled) (cachedCoverKey ?: "none") else "none"

        // Deduplicate identical resting updates BEFORE mutating wall-clock spin anchors
        val restingSig = buildRestingSignature(
            deckIds = deckIds,
            miniIds = miniIds,
            config = config,
            sideB = sideB,
            ejected = ejected,
            hasTape = hasTape,
            isPlayingNow = isPlayingNow,
            trackKey = trackKey,
            todayMinutes = snapshot.todayMinutes,
            wearStage = wearStage,
            stableCoverKey = stableCoverKey,
            useSpinners = useSpinners
        )
        if (!force && animPhase == WidgetAnimPhase.IDLE && restingSig == lastRestingSignature) {
            return
        }
        if (animPhase == WidgetAnimPhase.IDLE) {
            lastRestingSignature = restingSig
            lastKnownPlaying = isPlayingNow
            renderedTrackKey = trackKey
            renderedPlaying = isPlayingNow
            renderedHasTape = hasTape
        }
        val activeTp7Slot = if (useSpinners) {
            val slot = startTp7Slot ?: run {
                captureFrozenSpinAngles()
                nearestTp7SlotIndex(frozenTp7AngleDeg)
            }
            spinBaseTp7Deg = slot * 30f
            spinStartedElapsedMs = SystemClock.elapsedRealtime()
            spinnersCurrentlyActive = true
            slot
        } else {
            spinnersCurrentlyActive = false
            0
        }

        ensureActivityPendingIntents(appContext, snapshot)
        val deckLayoutRes = deckLayoutFor(config)
        val shortEdgeDp = shortEdgeDpOf(appContext)

        if (deckIds.isNotEmpty()) {
            val deckBmp = if (animPhase == WidgetAnimPhase.IDLE) {
                val restLive = when {
                    !hasTape -> VolnaGadgetRenderer.LiveDeckState(
                        pocketAngleDeg = -42f,
                        cassOffsetY = -138f,
                        cassAlpha = 0f,
                        reelAngleDeg = frozenReelAngleDeg,
                        tp7AngleDeg = frozenTp7AngleDeg,
                        odoMinutes = snapshot.todayMinutes.toFloat(),
                        sideProgress = if (sideB) 1f else 0f
                    )
                    isPlayingNow -> VolnaGadgetRenderer.LiveDeckState(
                        pocketAngleDeg = 0f,
                        cassOffsetY = 0f,
                        cassAlpha = 1f,
                        odoMinutes = snapshot.todayMinutes.toFloat(),
                        sideProgress = if (sideB) 1f else 0f
                    )
                    else -> VolnaGadgetRenderer.LiveDeckState(
                        pocketAngleDeg = -28f,
                        cassOffsetY = -8f,
                        cassAlpha = 1f,
                        reelAngleDeg = frozenReelAngleDeg,
                        tp7AngleDeg = frozenTp7AngleDeg,
                        odoMinutes = snapshot.todayMinutes.toFloat(),
                        sideProgress = if (sideB) 1f else 0f
                    )
                }
                synchronized(cacheLock) {
                    VolnaGadgetRenderer.renderLiveDeck4x2Bitmap(
                        context = appContext,
                        cache = deckLayerCache,
                        snapshot = snapshot,
                        rawCover = rawCover,
                        config = config,
                        sideB = sideB,
                        hasTape = hasTape,
                        isPlayingNow = isPlayingNow,
                        hideStaticSpinners = useSpinners,
                        live = restLive,
                        scale = REST_SCALE
                    )
                }
            } else {
                VolnaGadgetRenderer.renderDeck4x2(
                    context = appContext,
                    snapshot = snapshot,
                    rawCover = rawCover,
                    config = config,
                    sideB = sideB,
                    ejected = ejected,
                    animPhase = animPhase,
                    hideStaticSpinners = useSpinners,
                    scale = REST_SCALE,
                    tp7AngleDeg = frozenTp7AngleDeg,
                    reelAngleDeg = frozenReelAngleDeg
                )
            }
            val deckUri = saveWidgetPngUri(appContext, "deck4x2", deckBmp)

            for (id in deckIds) {
                val opts = manager.getAppWidgetOptions(id)
                val (safeW, safeH) = computeSafeWidgetSize(opts, fallbackW = 320f, fallbackH = 152f, shortEdgeDp = shortEdgeDp)
                val v = RemoteViews(appContext.packageName, deckLayoutRes)
                bindWidgetImage(v, deckUri, deckBmp)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val s = min(
                        safeW / VolnaGadgetRenderer.LOGICAL_DECK_W,
                        safeH / VolnaGadgetRenderer.LOGICAL_DECK_H
                    ).coerceIn(0.55f, 1.35f)
                    v.setViewLayoutWidth(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_DECK_W * s, TypedValue.COMPLEX_UNIT_DIP)
                    v.setViewLayoutHeight(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_DECK_H * s, TypedValue.COMPLEX_UNIT_DIP)
                    positionSpinners(
                        views = v,
                        show = useSpinners,
                        hubVariant = hubVariant,
                        scaleDp = s,
                        reelLCx = VolnaGadgetRenderer.DECK_REEL_L_CX,
                        reelRCx = VolnaGadgetRenderer.DECK_REEL_R_CX,
                        reelCy = VolnaGadgetRenderer.DECK_REEL_CY,
                        reelSize = VolnaGadgetRenderer.DECK_REEL_SIZE,
                        tp7Cx = VolnaGadgetRenderer.DECK_TP7_CX,
                        tp7Cy = VolnaGadgetRenderer.DECK_TP7_CY,
                        tp7Size = VolnaGadgetRenderer.DECK_TP7_SIZE,
                        tp7SlotIndex = activeTp7Slot,
                        showTapeFlow = hasTape,
                        sideB = sideB,
                        tapeLeftDp = 21f,
                        tapeTopDp = 23f,
                        tapeWidthDp = 190f,
                        tapeHeightDp = 118f
                    )
                }

                bindDeckClickIntentsCached(appContext, v)
                manager.updateAppWidget(id, v)
            }
            if (deckUri != null && !deckBmp.isRecycled) deckBmp.recycle()

            if (hasTape && !isAnimating.get()) {
                synchronized(cacheLock) {
                    VolnaGadgetRenderer.prewarmCassetteSide(appContext, deckLayerCache, snapshot, rawCover, !sideB)
                }
            }
        }

        if (miniIds.isNotEmpty()) {
            val miniBmp = VolnaGadgetRenderer.renderMini2x2(
                context = appContext,
                snapshot = snapshot,
                rawCover = rawCover,
                config = config,
                sideB = sideB,
                ejected = ejected || !hasTape,
                animPhase = animPhase,
                hideStaticSpinners = useSpinners,
                scale = REST_SCALE,
                tp7AngleDeg = if (useSpinners) 0f else frozenTp7AngleDeg,
                reelAngleDeg = if (useSpinners) 0f else frozenReelAngleDeg
            )
            val miniUri = saveWidgetPngUri(appContext, "mini2x2", miniBmp)

            for (id in miniIds) {
                val opts = manager.getAppWidgetOptions(id)
                val (safeW, safeH) = computeSafeWidgetSize(opts, fallbackW = 164f, fallbackH = 164f, shortEdgeDp = shortEdgeDp)
                val v = RemoteViews(appContext.packageName, R.layout.widget_volna_mini)
                bindWidgetImage(v, miniUri, miniBmp)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val s = min(
                        safeW / VolnaGadgetRenderer.LOGICAL_MINI_W,
                        safeH / VolnaGadgetRenderer.LOGICAL_MINI_H
                    ).coerceIn(0.55f, 1.35f)
                    v.setViewLayoutWidth(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_MINI_W * s, TypedValue.COMPLEX_UNIT_DIP)
                    v.setViewLayoutHeight(R.id.widget_deck_box, VolnaGadgetRenderer.LOGICAL_MINI_H * s, TypedValue.COMPLEX_UNIT_DIP)
                    positionSpinners(
                        views = v,
                        show = useSpinners,
                        hubVariant = hubVariant,
                        scaleDp = s,
                        reelLCx = VolnaGadgetRenderer.MINI_REEL_L_CX,
                        reelRCx = VolnaGadgetRenderer.MINI_REEL_R_CX,
                        reelCy = VolnaGadgetRenderer.MINI_REEL_CY,
                        reelSize = VolnaGadgetRenderer.MINI_REEL_SIZE,
                        tp7Cx = VolnaGadgetRenderer.MINI_TP7_CX,
                        tp7Cy = VolnaGadgetRenderer.MINI_TP7_CY,
                        tp7Size = VolnaGadgetRenderer.MINI_TP7_SIZE,
                        tp7SlotIndex = activeTp7Slot,
                        showTapeFlow = useSpinners,
                        sideB = sideB,
                        tapeLeftDp = 18f,
                        tapeTopDp = 18f,
                        tapeWidthDp = 132f,
                        tapeHeightDp = 78f
                    )
                }

                bindMiniClickIntentsCached(appContext, v)
                manager.updateAppWidget(id, v)
            }
            if (miniUri != null && !miniBmp.isRecycled) miniBmp.recycle()
        }
    }

    private fun computeSafeWidgetSize(
        opts: Bundle,
        fallbackW: Float,
        fallbackH: Float,
        shortEdgeDp: Float
    ): Pair<Float, Float> {
        val portraitMaxW = (shortEdgeDp - 24f).coerceAtLeast(160f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sizes: ArrayList<SizeF>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                opts.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            } else {
                @Suppress("DEPRECATION")
                opts.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            }
            val valid = sizes?.filter { it.width > 0f && it.height > 0f }.orEmpty()
            if (valid.isNotEmpty()) {
                val chosen = valid.firstOrNull { it.width <= shortEdgeDp }
                    ?: valid.minByOrNull { it.width }
                    ?: valid.first()
                val safeW = (chosen.width - 6f).coerceIn(120f, portraitMaxW)
                val safeH = (chosen.height - 4f).coerceAtLeast(96f)
                return safeW to safeH
            }
        }
        val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 }?.toFloat() ?: fallbackW
        val maxH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).takeIf { it > 0 }?.toFloat() ?: fallbackH
        val safeW = (minW - 6f).coerceIn(120f, portraitMaxW)
        val safeH = (maxH - 4f).coerceAtLeast(96f)
        return safeW to safeH
    }

    private fun positionSpinners(
        views: RemoteViews,
        show: Boolean,
        hubVariant: VolnaGadgetRenderer.ReelHubVariant,
        scaleDp: Float,
        reelLCx: Float,
        reelRCx: Float,
        reelCy: Float,
        reelSize: Float,
        tp7Cx: Float,
        tp7Cy: Float,
        tp7Size: Float,
        tp7SlotIndex: Int = 0,
        showTapeFlow: Boolean = false,
        sideB: Boolean = false,
        tapeLeftDp: Float = 21f,
        tapeTopDp: Float = 23f,
        tapeWidthDp: Float = 190f,
        tapeHeightDp: Float = 118f
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val reels = intArrayOf(
            R.id.widget_spin_reel_l_light,
            R.id.widget_spin_reel_r_light,
            R.id.widget_spin_reel_l_gunmetal,
            R.id.widget_spin_reel_r_gunmetal,
            R.id.widget_spin_reel_l_dark,
            R.id.widget_spin_reel_r_dark
        )
        for (id in reels) views.setViewVisibility(id, View.GONE)
        for (id in TP7_SLOT_IDS) views.setViewVisibility(id, View.GONE)
        views.setViewVisibility(R.id.widget_spin_tape_a, View.GONE)
        views.setViewVisibility(R.id.widget_spin_tape_b, View.GONE)
        if (!show) return

        val (rLeftId, rRightId) = when (hubVariant) {
            VolnaGadgetRenderer.ReelHubVariant.LIGHT -> R.id.widget_spin_reel_l_light to R.id.widget_spin_reel_r_light
            VolnaGadgetRenderer.ReelHubVariant.GUNMETAL -> R.id.widget_spin_reel_l_gunmetal to R.id.widget_spin_reel_r_gunmetal
            VolnaGadgetRenderer.ReelHubVariant.DARK -> R.id.widget_spin_reel_l_dark to R.id.widget_spin_reel_r_dark
        }
        val tp7Id = TP7_SLOT_IDS[tp7SlotIndex.coerceIn(0, TP7_SLOT_IDS.lastIndex)]

        fun place(viewId: Int, cx: Float, cy: Float, size: Float) {
            val wDp = size * scaleDp
            val leftDp = (cx - size * 0.5f) * scaleDp
            val topDp = (cy - size * 0.5f) * scaleDp
            views.setViewVisibility(viewId, View.VISIBLE)
            views.setViewLayoutWidth(viewId, wDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(viewId, wDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutMargin(viewId, RemoteViews.MARGIN_START, leftDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutMargin(viewId, RemoteViews.MARGIN_TOP, topDp, TypedValue.COMPLEX_UNIT_DIP)
        }

        if (showTapeFlow) {
            val tapeId = if (sideB) R.id.widget_spin_tape_b else R.id.widget_spin_tape_a
            views.setViewVisibility(tapeId, View.VISIBLE)
            views.setViewLayoutWidth(tapeId, tapeWidthDp * scaleDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(tapeId, tapeHeightDp * scaleDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutMargin(tapeId, RemoteViews.MARGIN_START, tapeLeftDp * scaleDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutMargin(tapeId, RemoteViews.MARGIN_TOP, tapeTopDp * scaleDp, TypedValue.COMPLEX_UNIT_DIP)
        }
        place(rLeftId, reelLCx, reelCy, reelSize)
        place(rRightId, reelRCx, reelCy, reelSize)
        place(tp7Id, tp7Cx, tp7Cy, tp7Size)
    }

    private fun saveWidgetPngUri(context: Context, key: String, bitmap: Bitmap): Uri? {
        return runCatching {
            val dir = File(context.cacheDir, "widget_renders").apply { mkdirs() }
            val ts = System.currentTimeMillis()
            val seq = renderSeq.incrementAndGet()
            val useWebp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            val ext = if (useWebp) "webp" else "png"
            val outFile = File(dir, "${key}_${ts}_${seq}.$ext")
            FileOutputStream(outFile).use { fos ->
                if (useWebp) {
                    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, fos)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
            }
            if (!outFile.exists() || outFile.length() < 256L) return@runCatching null
            // Keep the 3 most recent renders and NEVER delete the freshly written file
            val prefix = "${key}_"
            val older = dir.listFiles { f ->
                f.name.startsWith(prefix) && (f.name.endsWith(".webp") || f.name.endsWith(".png")) && f.name != outFile.name
            }?.sortedByDescending { it.lastModified() }.orEmpty()
            if (older.size >= KEEP_PNG_FILES) {
                older.drop(KEEP_PNG_FILES - 1).forEach { old -> runCatching { old.delete() } }
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            grantUriToLaunchers(context, uri)
            uri
        }.getOrNull()
    }

    private fun grantUriToLaunchers(context: Context, uri: Uri) {
        val packages = cachedLauncherPackages ?: run {
            val set = linkedSetOf("com.android.systemui")
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager.queryIntentActivities(homeIntent, 0)
            for (ri in resolved) {
                ri.activityInfo?.packageName?.let { set.add(it) }
            }
            set.toList().also { cachedLauncherPackages = it }
        }
        for (pkg in packages) {
            runCatching {
                context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private fun bindWidgetImage(views: RemoteViews, uri: Uri?, fullBitmap: Bitmap) {
        if (uri != null) {
            views.setImageViewUri(R.id.widget_gadget_canvas, uri)
        } else {
            val px = fullBitmap.width * fullBitmap.height
            val safe = if (px > 180_000) {
                val factor = sqrt(180_000.0 / px.toDouble()).toFloat()
                Bitmap.createScaledBitmap(
                    fullBitmap,
                    (fullBitmap.width * factor).roundToInt().coerceAtLeast(1),
                    (fullBitmap.height * factor).roundToInt().coerceAtLeast(1),
                    true
                )
            } else {
                fullBitmap
            }
            views.setImageViewBitmap(R.id.widget_gadget_canvas, safe)
        }
    }

    private suspend fun resolveCoverBitmap(context: Context, snapshot: WidgetSnapshot): Bitmap? {
        val direct = snapshot.coverBitmap?.takeIf { !it.isRecycled }
        val url = snapshot.coverUrl?.takeIf { it.isNotBlank() }
        val key = when {
            direct != null -> "bmp:${System.identityHashCode(direct)}"
            url != null -> "url:$url"
            else -> "none"
        }
        if (key == "none") {
            cachedCoverKey = null
            cachedCover = null
            return null
        }
        if (key == cachedCoverKey) {
            val existing = cachedCover?.takeIf { !it.isRecycled }
            if (existing != null) return existing
        }

        val resolved: Bitmap? = when {
            direct != null -> if (direct.config == Bitmap.Config.HARDWARE) {
                direct.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                direct
            }
            url != null -> loadCachedBitmapSync(context.cacheDir, url) ?: if (url.startsWith("http", ignoreCase = true)) {
                val fetched = runCatching {
                    loadImageBitmap(url, context.cacheDir)?.asAndroidBitmap()
                }.getOrNull()
                if (fetched != null && !fetched.isRecycled) {
                    if (fetched.config == Bitmap.Config.HARDWARE) {
                        fetched.copy(Bitmap.Config.ARGB_8888, false)
                    } else {
                        fetched
                    }
                } else {
                    null
                }
            } else {
                null
            }
            else -> null
        }
        if (resolved != null && !resolved.isRecycled) {
            cachedCoverKey = key
            cachedCover = resolved
            return resolved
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

    private suspend fun coroutineContextJob(): Job? = kotlin.coroutines.coroutineContext[Job]

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun easeOutCubic(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return 1f - u * u * u
    }

    private fun easeInOutQuad(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) 2f * x * x else 1f - (-2f * x + 2f).let { it * it } / 2f
    }
}
