package ru.tgwave.stats.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import ru.tgwave.stats.R
import ru.tgwave.stats.data.WidgetSnapshot
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

object VolnaGadgetRenderer {

    @Volatile
    private var cachedBaseFont: Typeface? = null

    @Volatile
    private var fontLoaded = false

    private val fallbackGradients = listOf(
        Color.parseColor("#FFFED42B") to Color.parseColor("#FFFF6B35"),
        Color.parseColor("#FFFF4D6D") to Color.parseColor("#FF7B61FF"),
        Color.parseColor("#FF00D2FF") to Color.parseColor("#FF7B61FF"),
        Color.parseColor("#FF00E5A3") to Color.parseColor("#FF0099FF"),
        Color.parseColor("#FFC77DFF") to Color.parseColor("#FFFF4D6D"),
        Color.parseColor("#FFFF9F1C") to Color.parseColor("#FFE71D36")
    )

    private fun getOnestFont(context: Context, weight: Int): Typeface {
        if (!fontLoaded) {
            synchronized(this) {
                if (!fontLoaded) {
                    cachedBaseFont = runCatching {
                        ResourcesCompat.getFont(context, R.font.onest_variable)
                    }.getOrNull()
                    fontLoaded = true
                }
            }
        }
        val base = cachedBaseFont
        if (base != null) {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(base, weight.coerceIn(100, 900), false)
            } else {
                Typeface.create(base, if (weight >= 650) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        return if (weight >= 650) Typeface.DEFAULT_BOLD else Typeface.SANS_SERIF
    }

    private fun computeCanvasSize(
        widthDp: Int,
        heightDp: Int,
        defaultAspect: Float,
        minAspect: Float,
        maxAspect: Float,
        maxPixels: Int = 170_000
    ): Pair<Int, Int> {
        val rawAspect = if (widthDp > 0 && heightDp > 0) {
            widthDp.toFloat() / heightDp.toFloat()
        } else {
            defaultAspect
        }
        val aspect = rawAspect.coerceIn(minAspect, maxAspect)
        val height = sqrt(maxPixels.toFloat() / aspect).toInt().coerceIn(220, 460)
        val width = (height * aspect).toInt().coerceIn(220, 680)
        return width to height
    }

    private fun extractAccentColor(bitmap: Bitmap?): Int {
        if (bitmap == null || bitmap.isRecycled) return Color.parseColor("#FFFFE01B")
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
            val hsv = FloatArray(3)
            Color.RGBToHSV(
                (rSum / count).toInt().coerceIn(0, 255),
                (gSum / count).toInt().coerceIn(0, 255),
                (bSum / count).toInt().coerceIn(0, 255),
                hsv
            )
            hsv[1] = hsv[1].coerceIn(0.45f, 0.85f)
            hsv[2] = hsv[2].coerceAtLeast(0.80f)
            Color.HSVToColor(hsv)
        }.getOrDefault(Color.parseColor("#FFFFE01B"))
    }

    fun renderDeck4x2(
        context: Context,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        widthDp: Int,
        heightDp: Int
    ): Bitmap {
        val (wInt, hInt) = computeCanvasSize(
            widthDp = widthDp,
            heightDp = heightDp,
            defaultAspect = 2.15f,
            minAspect = 1.55f,
            maxAspect = 2.60f
        )
        val w = wInt.toFloat()
        val h = hInt.toFloat()
        val bmp = Bitmap.createBitmap(wInt, hInt, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val boldFont = getOnestFont(context, 800)
        val mediumFont = getOnestFont(context, 500)
        val accentColor = extractAccentColor(rawCover)
        val chassisRadius = min(w, h) * 0.145f

        drawAnodizedChassis(canvas, w, h, chassisRadius)

        val padX = w * 0.038f
        val topStripCenterY = h * 0.072f

        // Top hardware silkscreen strip
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = h * 0.044f
            letterSpacing = 0.16f
            color = Color.argb(122, 255, 255, 255)
        }
        val brandFm = brandPaint.fontMetrics
        val brandY = topStripCenterY - (brandFm.ascent + brandFm.descent) * 0.5f
        canvas.drawText("VOLNA · DECK", padX + w * 0.022f, brandY, brandPaint)

        // Right mode LED + tag + 4x1 speaker micro-grille
        val statusColor = when {
            snapshot.isLive && snapshot.isPlaying -> Color.parseColor("#FFFFE01B")
            snapshot.isLive -> Color.parseColor("#FF00D2FF")
            else -> Color.parseColor("#FF60667A")
        }
        val modeTag = when {
            snapshot.isLive && snapshot.isPlaying -> "PLAY"
            snapshot.isLive -> "PAUSE"
            else -> "STBY"
        }
        val grilleRight = w - padX - w * 0.022f
        val dotR = h * 0.0085f
        val dotStep = h * 0.030f
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(56, 255, 255, 255) }
        for (i in 0 until 4) {
            canvas.drawCircle(grilleRight - i * dotStep, topStripCenterY, dotR, dotPaint)
        }

        val modePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = h * 0.040f
            letterSpacing = 0.14f
            textAlign = Paint.Align.RIGHT
            color = statusColor
        }
        val modeFm = modePaint.fontMetrics
        val modeRight = grilleRight - 4 * dotStep - w * 0.015f
        canvas.drawText(modeTag, modeRight, topStripCenterY - (modeFm.ascent + modeFm.descent) * 0.5f, modePaint)

        val ledX = modeRight - modePaint.measureText(modeTag) - h * 0.032f
        drawJewelLed(canvas, ledX, topStripCenterY, h * 0.018f, statusColor, lit = snapshot.isLive)

        // Main upper instrument stage (y = 13.5% .. 60.5%)
        val stageTop = h * 0.135f
        val stageBottom = h * 0.605f
        val stageH = stageBottom - stageTop
        val coverRect = RectF(padX, stageTop, padX + stageH, stageBottom)

        drawAlbumWindow(
            canvas = canvas,
            rect = coverRect,
            coverBitmap = rawCover,
            fallbackTitle = snapshot.trackArtist ?: snapshot.trackTitle ?: "Волна",
            radius = stageH * 0.135f
        )

        val screenGap = w * 0.024f
        val oledRect = RectF(coverRect.right + screenGap, stageTop, w - padX, stageBottom)
        drawRecessedScreen(
            canvas = canvas,
            rect = oledRect,
            radius = stageH * 0.135f,
            accentColor = accentColor,
            isLivePlaying = snapshot.isLive && snapshot.isPlaying
        )

        // OLED inner content
        val oledPadX = oledRect.width() * 0.052f
        val oledInnerLeft = oledRect.left + oledPadX
        val oledInnerRight = oledRect.right - oledPadX
        val oledInnerW = (oledInnerRight - oledInnerLeft).coerceAtLeast(10f)
        val oledH = oledRect.height()

        // OLED row 1: source status (left) + today telemetry (right)
        val srcSuffix = snapshot.sourceLabel?.takeIf { it.isNotBlank() }?.let { " · ${it.uppercase()}" }.orEmpty()
        val oledStatusText = when {
            snapshot.isLive && snapshot.isPlaying -> "● В ЭФИРЕ$srcSuffix"
            snapshot.isLive -> "❚❚ ПАУЗА$srcSuffix"
            !snapshot.trackTitle.isNullOrBlank() -> "■ ПОСЛЕДНИЙ$srcSuffix"
            else -> "■ ОЖИДАНИЕ"
        }
        val telemetryText = buildString {
            append("${snapshot.todayMinutes}м")
            if (snapshot.currentStreakDays > 0) {
                append(" · ${snapshot.currentStreakDays}д")
            } else if (snapshot.todayPlays > 0) {
                append(" · ${snapshot.todayPlays} тр")
            }
        }
        val telPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = oledH * 0.125f
            textAlign = Paint.Align.RIGHT
            color = Color.parseColor("#FFFFE01B")
        }
        val telW = telPaint.measureText(telemetryText)
        val row1Y = oledRect.top + oledH * 0.21f
        canvas.drawText(telemetryText, oledInnerRight, row1Y, telPaint)

        val oledStatusPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = oledH * 0.112f
            letterSpacing = 0.05f
            color = statusColor
        }
        val maxStatusW = (oledInnerW - telW - oledH * 0.14f).coerceAtLeast(20f)
        val clippedStatus = TextUtils.ellipsize(oledStatusText, oledStatusPaint, maxStatusW, TextUtils.TruncateAt.END)
        canvas.drawText(clippedStatus, 0, clippedStatus.length, oledInnerLeft, row1Y, oledStatusPaint)

        // OLED row 2: Track title & Artist
        val titleStr = snapshot.trackTitle?.takeIf { it.isNotBlank() } ?: "Включи музыку"
        val artistStr = snapshot.trackArtist?.takeIf { it.isNotBlank() } ?: "Волна подхватит эфир"

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = oledH * 0.245f
            color = Color.WHITE
        }
        val clippedTitle = TextUtils.ellipsize(titleStr, titlePaint, oledInnerW, TextUtils.TruncateAt.END)
        canvas.drawText(clippedTitle, 0, clippedTitle.length, oledInnerLeft, oledRect.top + oledH * 0.515f, titlePaint)

        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mediumFont
            textSize = oledH * 0.165f
            color = Color.parseColor("#FFA8AEC4")
        }
        val clippedArtist = TextUtils.ellipsize(artistStr, artistPaint, oledInnerW, TextUtils.TruncateAt.END)
        canvas.drawText(clippedArtist, 0, clippedArtist.length, oledInnerLeft, oledRect.top + oledH * 0.72f, artistPaint)

        // OLED row 3: 16-segment VFD level meter
        val baseRatio = (snapshot.todayMinutes / 90f).coerceIn(0f, 0.85f)
        val vfdRatio = if (snapshot.isLive && snapshot.isPlaying) {
            (baseRatio + 0.25f).coerceIn(0.40f, 0.94f)
        } else {
            baseRatio.coerceAtLeast(if (!snapshot.trackTitle.isNullOrBlank()) 0.18f else 0.06f)
        }
        val vfdRect = RectF(
            oledInnerLeft,
            oledRect.bottom - oledH * 0.165f,
            oledInnerRight,
            oledRect.bottom - oledH * 0.095f
        )
        drawVfdMeter(canvas, vfdRect, segments = 16, litRatio = vfdRatio)

        // Bottom Carved Mechanical Key Bay (y = 63.5% .. 93.8%)
        val bayRect = RectF(padX, h * 0.635f, w - padX, h * 0.938f)
        drawKeyBay(canvas, bayRect, radius = bayRect.height() * 0.20f)

        val keyInset = bayRect.height() * 0.08f
        val keyGap = w * 0.014f
        val keysLeft = bayRect.left + keyInset
        val keysRight = bayRect.right - keyInset
        val keysTop = bayRect.top + keyInset
        val keysBottom = bayRect.bottom - keyInset
        val totalKeyW = (keysRight - keysLeft - keyGap * 3f).coerceAtLeast(40f)
        val weights = floatArrayOf(100f, 118f, 100f, 152f)
        val weightSum = weights.sum()

        var cursorX = keysLeft
        val keyRects = Array(4) { i ->
            val kw = totalKeyW * (weights[i] / weightSum)
            val r = RectF(cursorX, keysTop, cursorX + kw, keysBottom)
            cursorX += kw + keyGap
            r
        }

        // Key 1: PREV
        drawPhysicalSquareKey(
            canvas = canvas,
            rect = keyRects[0],
            isYellow = false,
            ledColor = Color.argb(110, 255, 255, 255),
            ledGlow = false
        ) { face ->
            drawPrevGlyph(canvas, face.centerX(), face.centerY() + face.height() * 0.07f, face.height() * 0.34f, Color.parseColor("#FFE6EAF4"))
        }

        // Key 2: PLAY / PAUSE (Safety Yellow!)
        val isPlayingNow = snapshot.isLive && snapshot.isPlaying
        drawPhysicalSquareKey(
            canvas = canvas,
            rect = keyRects[1],
            isYellow = true,
            ledColor = if (isPlayingNow) Color.parseColor("#FFFF4500") else Color.argb(75, 16, 16, 21),
            ledGlow = isPlayingNow
        ) { face ->
            val cx = face.centerX()
            val cy = face.centerY() + face.height() * 0.07f
            val glyphSize = face.height() * 0.38f
            val ink = Color.parseColor("#FF101015")
            if (isPlayingNow) {
                drawPauseGlyph(canvas, cx, cy, glyphSize, ink)
            } else {
                drawPlayGlyph(canvas, cx, cy, glyphSize, ink)
            }
        }

        // Key 3: NEXT
        drawPhysicalSquareKey(
            canvas = canvas,
            rect = keyRects[2],
            isYellow = false,
            ledColor = Color.argb(110, 255, 255, 255),
            ledGlow = false
        ) { face ->
            drawNextGlyph(canvas, face.centerX(), face.centerY() + face.height() * 0.07f, face.height() * 0.34f, Color.parseColor("#FFE6EAF4"))
        }

        // Key 4: LYRICS (Graphite + glowing Volna Yellow LED slit + label)
        drawPhysicalSquareKey(
            canvas = canvas,
            rect = keyRects[3],
            isYellow = false,
            ledColor = Color.parseColor("#FFFFE01B"),
            ledGlow = true
        ) { face ->
            val yellowInk = Color.parseColor("#FFFFE01B")
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = boldFont
                textSize = face.height() * 0.255f
                letterSpacing = 0.06f
                color = yellowInk
            }
            val label = "ТЕКСТ"
            val iconSize = face.height() * 0.30f
            val gap = face.height() * 0.12f
            val textW = labelPaint.measureText(label)
            val totalW = iconSize + gap + textW
            val startX = face.centerX() - totalW * 0.5f
            val cy = face.centerY() + face.height() * 0.08f
            drawLyricsGlyph(canvas, startX + iconSize * 0.5f, cy, iconSize, yellowInk)
            val fm = labelPaint.fontMetrics
            canvas.drawText(label, startX + iconSize + gap, cy - (fm.ascent + fm.descent) * 0.5f, labelPaint)
        }

        return bmp
    }

    fun renderMini2x2(
        context: Context,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        widthDp: Int,
        heightDp: Int
    ): Bitmap {
        val (wInt, hInt) = computeCanvasSize(
            widthDp = widthDp,
            heightDp = heightDp,
            defaultAspect = 1.0f,
            minAspect = 0.85f,
            maxAspect = 1.25f
        )
        val w = wInt.toFloat()
        val h = hInt.toFloat()
        val bmp = Bitmap.createBitmap(wInt, hInt, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val boldFont = getOnestFont(context, 800)
        val mediumFont = getOnestFont(context, 500)
        val accentColor = extractAccentColor(rawCover)
        val chassisRadius = min(w, h) * 0.145f

        drawAnodizedChassis(canvas, w, h, chassisRadius)

        val padX = w * 0.055f
        val topStripCenterY = h * 0.068f
        val statusColor = when {
            snapshot.isLive && snapshot.isPlaying -> Color.parseColor("#FFFFE01B")
            snapshot.isLive -> Color.parseColor("#FF00D2FF")
            else -> Color.parseColor("#FF60667A")
        }

        // Top hardware strip
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = h * 0.042f
            letterSpacing = 0.16f
            color = Color.argb(128, 255, 255, 255)
        }
        val brandFm = brandPaint.fontMetrics
        val brandX = padX + w * 0.032f
        canvas.drawText("VOLNA", brandX, topStripCenterY - (brandFm.ascent + brandFm.descent) * 0.5f, brandPaint)
        drawJewelLed(
            canvas,
            brandX + brandPaint.measureText("VOLNA") + w * 0.030f,
            topStripCenterY,
            h * 0.015f,
            statusColor,
            lit = snapshot.isLive
        )

        val topRightText = if (snapshot.currentStreakDays > 0) {
            "${snapshot.todayMinutes}м · ${snapshot.currentStreakDays}д"
        } else {
            "${snapshot.todayMinutes}м"
        }
        val topRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = h * 0.040f
            textAlign = Paint.Align.RIGHT
            color = Color.parseColor("#CCFFE01B")
        }
        val trFm = topRightPaint.fontMetrics
        canvas.drawText(topRightText, w - padX - w * 0.032f, topStripCenterY - (trFm.ascent + trFm.descent) * 0.5f, topRightPaint)

        // Upper Recessed OLED Instrument Bay (y = 12% .. 64.5%)
        val oledRect = RectF(padX, h * 0.12f, w - padX, h * 0.645f)
        drawRecessedScreen(
            canvas = canvas,
            rect = oledRect,
            radius = oledRect.height() * 0.11f,
            accentColor = accentColor,
            isLivePlaying = snapshot.isLive && snapshot.isPlaying
        )

        val oPad = oledRect.width() * 0.065f
        val innerL = oledRect.left + oPad
        val innerR = oledRect.right - oPad
        val innerW = (innerR - innerL).coerceAtLeast(10f)
        val oTop = oledRect.top + oPad * 0.85f

        // Upper half: square cover + big glowing minutes readout + mini VFD bar
        val coverSize = oledRect.height() * 0.50f
        val coverRect = RectF(innerL, oTop, innerL + coverSize, oTop + coverSize)
        drawAlbumWindow(
            canvas = canvas,
            rect = coverRect,
            coverBitmap = rawCover,
            fallbackTitle = snapshot.trackArtist ?: snapshot.trackTitle ?: "Волна",
            radius = coverSize * 0.16f
        )

        val statLeft = coverRect.right + oPad * 0.8f
        val statRight = innerR
        val statW = (statRight - statLeft).coerceAtLeast(10f)
        val minsStr = snapshot.todayMinutes.toString()
        val minsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = coverSize * 0.44f
            color = Color.WHITE
        }
        val minsW = minsPaint.measureText(minsStr)
        val minsY = coverRect.top + coverSize * 0.46f
        canvas.drawText(minsStr, statLeft, minsY, minsPaint)

        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = coverSize * 0.16f
            color = Color.parseColor("#FF9FA6BC")
        }
        if (statW > minsW + unitPaint.measureText(" МИН")) {
            canvas.drawText("МИН", statLeft + minsW + coverSize * 0.06f, minsY, unitPaint)
        }

        val subStat = when {
            snapshot.currentStreakDays > 0 -> "🔥 ${snapshot.currentStreakDays} дн"
            snapshot.todayPlays > 0 -> "${snapshot.todayPlays} тр."
            else -> "СТАРТ"
        }
        val subStatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = coverSize * 0.175f
            color = Color.parseColor("#FFFFE01B")
        }
        canvas.drawText(subStat, statLeft, coverRect.top + coverSize * 0.72f, subStatPaint)

        val miniVfdRatio = ((snapshot.todayMinutes / 90f) + if (snapshot.isLive && snapshot.isPlaying) 0.25f else 0f)
            .coerceIn(if (!snapshot.trackTitle.isNullOrBlank()) 0.16f else 0.06f, 0.96f)
        drawVfdMeter(
            canvas = canvas,
            rect = RectF(statLeft, coverRect.bottom - coverSize * 0.13f, statRight, coverRect.bottom - coverSize * 0.02f),
            segments = 8,
            litRatio = miniVfdRatio
        )

        // Lower half: Full-width Track Title & Artist
        val titleStr = snapshot.trackTitle?.takeIf { it.isNotBlank() } ?: "Включи музыку"
        val artistStr = snapshot.trackArtist?.takeIf { it.isNotBlank() } ?: "Волна подхватит эфир"

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldFont
            textSize = oledRect.height() * 0.145f
            color = Color.WHITE
        }
        val clippedTitle = TextUtils.ellipsize(titleStr, titlePaint, innerW, TextUtils.TruncateAt.END)
        canvas.drawText(clippedTitle, 0, clippedTitle.length, innerL, oledRect.bottom - oledRect.height() * 0.205f, titlePaint)

        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mediumFont
            textSize = oledRect.height() * 0.105f
            color = Color.parseColor("#FFA8AEC4")
        }
        val clippedArtist = TextUtils.ellipsize(artistStr, artistPaint, innerW, TextUtils.TruncateAt.END)
        canvas.drawText(clippedArtist, 0, clippedArtist.length, innerL, oledRect.bottom - oledRect.height() * 0.078f, artistPaint)

        // Bottom Carved 2-Key Mechanical Bay (y = 67.5% .. 94.5%)
        val bayRect = RectF(padX, h * 0.675f, w - padX, h * 0.945f)
        drawKeyBay(canvas, bayRect, radius = bayRect.height() * 0.20f)

        val keyInset = bayRect.height() * 0.085f
        val keyGap = w * 0.024f
        val keysLeft = bayRect.left + keyInset
        val keysRight = bayRect.right - keyInset
        val keysTop = bayRect.top + keyInset
        val keysBottom = bayRect.bottom - keyInset
        val totalKeyW = (keysRight - keysLeft - keyGap).coerceAtLeast(30f)

        val playW = totalKeyW * (85f / 250f)
        val playRect = RectF(keysLeft, keysTop, keysLeft + playW, keysBottom)
        val lyricsRect = RectF(playRect.right + keyGap, keysTop, keysRight, keysBottom)

        val isPlayingNow = snapshot.isLive && snapshot.isPlaying
        drawPhysicalSquareKey(
            canvas = canvas,
            rect = playRect,
            isYellow = false,
            ledColor = if (isPlayingNow) Color.parseColor("#FFFFE01B") else Color.argb(100, 255, 255, 255),
            ledGlow = isPlayingNow
        ) { face ->
            val cx = face.centerX()
            val cy = face.centerY() + face.height() * 0.07f
            val glyphSize = face.height() * 0.36f
            val yellow = Color.parseColor("#FFFFE01B")
            if (isPlayingNow) {
                drawPauseGlyph(canvas, cx, cy, glyphSize, yellow)
            } else {
                drawPlayGlyph(canvas, cx, cy, glyphSize, yellow)
            }
        }

        drawPhysicalSquareKey(
            canvas = canvas,
            rect = lyricsRect,
            isYellow = true,
            ledColor = Color.argb(85, 16, 16, 21),
            ledGlow = false
        ) { face ->
            val ink = Color.parseColor("#FF101015")
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = boldFont
                textSize = face.height() * 0.27f
                letterSpacing = 0.05f
                color = ink
            }
            val label = "ТЕКСТ"
            val iconSize = face.height() * 0.30f
            val gap = face.height() * 0.10f
            val textW = labelPaint.measureText(label)
            val totalW = iconSize + gap + textW
            val startX = face.centerX() - totalW * 0.5f
            val cy = face.centerY() + face.height() * 0.07f
            drawLyricsGlyph(canvas, startX + iconSize * 0.5f, cy, iconSize, ink)
            val fm = labelPaint.fontMetrics
            canvas.drawText(label, startX + iconSize + gap, cy - (fm.ascent + fm.descent) * 0.5f, labelPaint)
        }

        return bmp
    }

    private fun drawAnodizedChassis(canvas: Canvas, w: Float, h: Float, radius: Float) {
        val outerRect = RectF(0f, 0f, w, h)
        val clipPath = Path().apply {
            addRoundRect(outerRect, radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        // Gunmetal-titanium unibody vertical gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.parseColor("#FF2D313F"),
                    Color.parseColor("#FF1B1E28"),
                    Color.parseColor("#FF12141B"),
                    Color.parseColor("#FF0E1016")
                ),
                floatArrayOf(0f, 0.28f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(outerRect, bgPaint)

        // Subtle horizontal brushed-metal micro-grain
        val grainPaint = Paint().apply {
            color = Color.argb(9, 255, 255, 255)
            strokeWidth = 1f
        }
        var y = 4f
        while (y < h) {
            canvas.drawLine(0f, y, w, y, grainPaint)
            y += 4f
        }

        // Top specular edge bevel
        val topBevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2.2f
            shader = LinearGradient(
                w * 0.08f, 0f, w * 0.92f, 0f,
                intArrayOf(Color.TRANSPARENT, Color.argb(70, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawLine(radius * 0.5f, 1.8f, w - radius * 0.5f, 1.8f, topBevelPaint)

        // Recessed inner perimeter groove
        val grooveInset = min(w, h) * 0.022f
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
            color = Color.argb(20, 255, 255, 255)
        }
        canvas.drawRoundRect(
            RectF(grooveInset, grooveInset, w - grooveInset, h - grooveInset),
            (radius - grooveInset).coerceAtLeast(8f),
            (radius - grooveInset).coerceAtLeast(8f),
            groovePaint
        )

        // 4 machined corner micro-screws
        val screwInset = min(w, h) * 0.056f
        val screwR = min(w, h) * 0.0155f
        drawMachinedScrew(canvas, screwInset, screwInset, screwR)
        drawMachinedScrew(canvas, w - screwInset, screwInset, screwR)
        drawMachinedScrew(canvas, screwInset, h - screwInset, screwR)
        drawMachinedScrew(canvas, w - screwInset, h - screwInset, screwR)

        canvas.restore()

        // Outer metallic hairline rim
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            color = Color.argb(52, 255, 255, 255)
        }
        canvas.drawRoundRect(RectF(0.9f, 0.9f, w - 0.9f, h - 0.9f), radius, radius, rimPaint)
    }

    private fun drawMachinedScrew(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val wellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(145, 0, 0, 0) }
        canvas.drawCircle(cx, cy, r * 1.25f, wellPaint)

        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx - r, cy - r, cx + r, cy + r,
                Color.parseColor("#FF585E70"),
                Color.parseColor("#FF20232D"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, r, headPaint)

        val slotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 10, 11, 16)
            strokeWidth = (r * 0.36f).coerceAtLeast(1f)
            strokeCap = Paint.Cap.ROUND
        }
        val d = r * 0.56f
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, slotPaint)
        canvas.drawLine(cx + d, cy - d, cx - d, cy + d, slotPaint)
    }

    private fun drawJewelLed(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int,
        lit: Boolean
    ) {
        if (lit) {
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.argb(85, Color.red(color), Color.green(color), Color.blue(color))
            }
            canvas.drawCircle(cx, cy, r * 2.0f, haloPaint)
        }
        val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.parseColor("#FF050609") }
        canvas.drawCircle(cx, cy, r * 1.25f, bezelPaint)
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawCircle(cx, cy, r, corePaint)
        if (lit) {
            val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.argb(190, 255, 255, 255) }
            canvas.drawCircle(cx - r * 0.28f, cy - r * 0.28f, r * 0.32f, glintPaint)
        }
    }

    private fun drawRecessedScreen(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        accentColor: Int,
        isLivePlaying: Boolean
    ) {
        val clipPath = Path().apply {
            addRoundRect(rect, radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        // Deep OLED glass base
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF06070B") }
        canvas.drawRect(rect, bgPaint)

        // Soft ambient backlight wash tinted by cover accent
        val washAlpha = if (isLivePlaying) 32 else 18
        val washColor = Color.argb(washAlpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        val washPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                washColor, Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, washPaint)

        // Inner top recessed shadow
        val shadowH = rect.height() * 0.14f
        val topShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, rect.top, 0f, rect.top + shadowH,
                Color.argb(135, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect.left, rect.top, rect.right, rect.top + shadowH, topShadowPaint)

        // Subtle horizontal scanlines
        val scanPaint = Paint().apply {
            color = Color.argb(8, 255, 255, 255)
            strokeWidth = 1f
        }
        var sy = rect.top + 3f
        while (sy < rect.bottom) {
            canvas.drawLine(rect.left, sy, rect.right, sy, scanPaint)
            sy += 3f
        }

        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
            color = Color.argb(38, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
    }

    private fun drawAlbumWindow(
        canvas: Canvas,
        rect: RectF,
        coverBitmap: Bitmap?,
        fallbackTitle: String,
        radius: Float
    ) {
        // Sunken acrylic bay
        val bayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF050609") }
        canvas.drawRoundRect(
            RectF(rect.left - 2f, rect.top - 2f, rect.right + 2f, rect.bottom + 2f),
            radius + 2f,
            radius + 2f,
            bayPaint
        )

        val clipPath = Path().apply {
            addRoundRect(rect, radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        if (coverBitmap != null && !coverBitmap.isRecycled && coverBitmap.width > 0 && coverBitmap.height > 0) {
            val srcSize = min(coverBitmap.width, coverBitmap.height)
            val left = (coverBitmap.width - srcSize) / 2
            val top = (coverBitmap.height - srcSize) / 2
            canvas.drawBitmap(
                coverBitmap,
                Rect(left, top, left + srcSize, top + srcSize),
                rect,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
        } else {
            val pair = fallbackGradients[abs(fallbackTitle.hashCode()) % fallbackGradients.size]
            val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    pair.first, pair.second, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, gradPaint)
            val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = rect.height() * 0.42f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            val fm = notePaint.fontMetrics
            canvas.drawText("♪", rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) * 0.5f, notePaint)
        }

        // Subtle diagonal smoked-acrylic glass reflection sheen
        val sheenPath = Path().apply {
            moveTo(rect.left, rect.top)
            lineTo(rect.left + rect.width() * 0.62f, rect.top)
            lineTo(rect.left, rect.top + rect.height() * 0.58f)
            close()
        }
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left, rect.top, rect.centerX(), rect.centerY(),
                Color.argb(46, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(sheenPath, sheenPaint)

        canvas.restore()

        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.argb(56, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, radius, radius, rimPaint)
    }

    private fun drawVfdMeter(
        canvas: Canvas,
        rect: RectF,
        segments: Int,
        litRatio: Float
    ) {
        val gap = (rect.width() / segments) * 0.28f
        val barW = ((rect.width() - gap * (segments - 1)) / segments).coerceAtLeast(2f)
        val litCount = (litRatio * segments).toInt().coerceIn(0, segments)
        val barR = (rect.height() * 0.35f).coerceAtMost(barW * 0.45f)

        val unlitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(26, 255, 255, 255) }
        val litPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until segments) {
            val left = rect.left + i * (barW + gap)
            val barRect = RectF(left, rect.top, left + barW, rect.bottom)
            if (i < litCount) {
                val frac = i.toFloat() / (segments - 1).coerceAtLeast(1)
                litPaint.color = when {
                    frac >= 0.86f -> Color.parseColor("#FFFF4D4D")
                    frac >= 0.65f -> Color.parseColor("#FFFF8C2A")
                    else -> Color.parseColor("#FFFFE01B")
                }
                canvas.drawRoundRect(barRect, barR, barR, litPaint)
            } else {
                canvas.drawRoundRect(barRect, barR, barR, unlitPaint)
            }
        }
    }

    private fun drawKeyBay(canvas: Canvas, rect: RectF, radius: Float) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF050609") }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
            color = Color.argb(28, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
    }

    private fun drawPhysicalSquareKey(
        canvas: Canvas,
        rect: RectF,
        isYellow: Boolean,
        ledColor: Int,
        ledGlow: Boolean,
        drawGlyph: (RectF) -> Unit
    ) {
        val r = rect.height() * 0.16f
        val wallDepth = (rect.height() * 0.095f).coerceIn(4f, 8f)

        // Cast drop shadow in keywell
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(176, 0, 0, 0) }
        canvas.drawRoundRect(
            RectF(rect.left + 1f, rect.top + 3.5f, rect.right - 1f, rect.bottom + 2f),
            r,
            r,
            shadowPaint
        )

        // Thick extruded 3D lower key wall
        val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isYellow) Color.parseColor("#FF8A6B00") else Color.parseColor("#FF0D0F16")
        }
        canvas.drawRoundRect(rect, r, r, wallPaint)

        // Raised top keycap face
        val faceRect = RectF(rect.left, rect.top, rect.right, rect.bottom - wallDepth)
        val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = if (isYellow) {
                LinearGradient(
                    0f, faceRect.top, 0f, faceRect.bottom,
                    Color.parseColor("#FFFFEA47"),
                    Color.parseColor("#FFE8B800"),
                    Shader.TileMode.CLAMP
                )
            } else {
                LinearGradient(
                    0f, faceRect.top, 0f, faceRect.bottom,
                    Color.parseColor("#FF363B4E"),
                    Color.parseColor("#FF202431"),
                    Shader.TileMode.CLAMP
                )
            }
        }
        canvas.drawRoundRect(faceRect, r, r, facePaint)

        // Top specular catch-light rim
        val topRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 1.6f
            color = if (isYellow) Color.argb(135, 255, 255, 255) else Color.argb(72, 255, 255, 255)
        }
        canvas.drawLine(faceRect.left + r, faceRect.top + 1.2f, faceRect.right - r, faceRect.top + 1.2f, topRimPaint)

        // Hairline side/bottom bevel stroke
        val bevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = if (isYellow) Color.argb(65, 255, 255, 255) else Color.argb(36, 255, 255, 255)
        }
        canvas.drawRoundRect(faceRect, r, r, bevelPaint)

        // Recessed micro-LED slit near top center of keycap
        val slitW = (faceRect.width() * 0.24f).coerceIn(14f, 32f)
        val slitH = (faceRect.height() * 0.055f).coerceIn(2.6f, 4.5f)
        val slitTop = faceRect.top + faceRect.height() * 0.11f
        val slitRect = RectF(
            faceRect.centerX() - slitW * 0.5f,
            slitTop,
            faceRect.centerX() + slitW * 0.5f,
            slitTop + slitH
        )
        if (ledGlow) {
            val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(95, Color.red(ledColor), Color.green(ledColor), Color.blue(ledColor))
            }
            canvas.drawRoundRect(
                RectF(slitRect.left - 4f, slitRect.top - 3f, slitRect.right + 4f, slitRect.bottom + 3f),
                slitH,
                slitH,
                bloomPaint
            )
        }
        val slitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ledColor }
        canvas.drawRoundRect(slitRect, slitH * 0.5f, slitH * 0.5f, slitPaint)

        drawGlyph(faceRect)
    }

    private fun drawPrevGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val h = size * 0.5f
        val barW = size * 0.17f
        val left = cx - size * 0.44f
        canvas.drawRoundRect(RectF(left, cy - h, left + barW, cy + h), barW * 0.3f, barW * 0.3f, paint)
        val tri = Path().apply {
            moveTo(left + barW * 1.15f, cy)
            lineTo(cx + size * 0.46f, cy - h)
            lineTo(cx + size * 0.46f, cy + h)
            close()
        }
        canvas.drawPath(tri, paint)
    }

    private fun drawNextGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val h = size * 0.5f
        val barW = size * 0.17f
        val right = cx + size * 0.44f
        canvas.drawRoundRect(RectF(right - barW, cy - h, right, cy + h), barW * 0.3f, barW * 0.3f, paint)
        val tri = Path().apply {
            moveTo(right - barW * 1.15f, cy)
            lineTo(cx - size * 0.46f, cy - h)
            lineTo(cx - size * 0.46f, cy + h)
            close()
        }
        canvas.drawPath(tri, paint)
    }

    private fun drawPlayGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val h = size * 0.52f
        val shift = size * 0.06f
        val tri = Path().apply {
            moveTo(cx - size * 0.34f + shift, cy - h)
            lineTo(cx + size * 0.44f + shift, cy)
            lineTo(cx - size * 0.34f + shift, cy + h)
            close()
        }
        canvas.drawPath(tri, paint)
    }

    private fun drawPauseGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val h = size * 0.48f
        val barW = size * 0.25f
        val gap = size * 0.18f
        val r = barW * 0.32f
        canvas.drawRoundRect(RectF(cx - gap * 0.5f - barW, cy - h, cx - gap * 0.5f, cy + h), r, r, paint)
        canvas.drawRoundRect(RectF(cx + gap * 0.5f, cy - h, cx + gap * 0.5f + barW, cy + h), r, r, paint)
    }

    private fun drawLyricsGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val barH = size * 0.14f
        val left = cx - size * 0.48f
        canvas.drawRoundRect(RectF(left, cy - size * 0.34f, left + size * 0.58f, cy - size * 0.34f + barH), barH * 0.4f, barH * 0.4f, paint)
        canvas.drawRoundRect(RectF(left, cy - barH * 0.5f, left + size * 0.58f, cy + barH * 0.5f), barH * 0.4f, barH * 0.4f, paint)
        canvas.drawRoundRect(RectF(left, cy + size * 0.22f, left + size * 0.38f, cy + size * 0.22f + barH), barH * 0.4f, barH * 0.4f, paint)

        // Small crisp music note on right
        val stemX = cx + size * 0.32f
        canvas.drawRect(stemX - size * 0.055f, cy - size * 0.36f, stemX + size * 0.055f, cy + size * 0.28f, paint)
        canvas.drawRect(stemX - size * 0.055f, cy - size * 0.36f, stemX + size * 0.22f, cy - size * 0.20f, paint)
        canvas.drawCircle(stemX - size * 0.08f, cy + size * 0.28f, size * 0.15f, paint)
    }
}
