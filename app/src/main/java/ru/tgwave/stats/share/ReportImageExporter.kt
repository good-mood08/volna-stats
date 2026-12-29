package ru.tgwave.stats.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import ru.tgwave.stats.domain.PeriodReport
import ru.tgwave.stats.ui.components.loadCachedBitmapSync
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.sin

enum class WrappedPosterStyle(val label: String) {
    DARK("Тёмная"),
    YELLOW("Жёлтая"),
    NEON("Неон")
}

object ReportImageExporter {

    fun shareReportAsPng(
        context: Context,
        report: PeriodReport,
        style: WrappedPosterStyle = WrappedPosterStyle.DARK
    ) {
        val bitmap = renderStoryPoster(report, context.cacheDir, style)
        val dir = File(context.cacheDir, "shared_reports")
        if (!dir.exists()) dir.mkdirs()
        val outFile = File(dir, "volna_wrapped.png")
        FileOutputStream(outFile).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        bitmap.recycle()

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(
                Intent.EXTRA_TEXT,
                "Моя музыкальная распаковка (${report.periodLabel}) — ${report.totalMinutes} мин. на волне!"
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Поделиться итогами")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    private data class PosterPalette(
        val bgColors: IntArray,
        val frameBg: Int,
        val frameStroke: Int,
        val glow1: Int,
        val glow2: Int,
        val glow3: Int,
        val foilColor: Int,
        val accent: Int,
        val accentFg: Int,
        val primaryText: Int,
        val secondaryText: Int,
        val cardFill: Int,
        val cardStroke: Int,
        val pillBg: Int,
        val notchBg: Int,
        val fmAccent: Int
    )

    private fun paletteFor(style: WrappedPosterStyle): PosterPalette = when (style) {
        WrappedPosterStyle.DARK -> PosterPalette(
            bgColors = intArrayOf(
                Color.parseColor("#0A0A10"),
                Color.parseColor("#161326"),
                Color.parseColor("#09090D")
            ),
            frameBg = Color.argb(235, 16, 15, 24),
            frameStroke = Color.argb(56, 255, 255, 255),
            glow1 = Color.argb(82, 255, 214, 43),
            glow2 = Color.argb(72, 255, 59, 127),
            glow3 = Color.argb(78, 123, 97, 255),
            foilColor = Color.argb(22, 255, 255, 255),
            accent = Color.parseColor("#FFE01B"),
            accentFg = Color.parseColor("#0B0B0F"),
            primaryText = Color.WHITE,
            secondaryText = Color.parseColor("#B2B2C6"),
            cardFill = Color.argb(192, 22, 22, 32),
            cardStroke = Color.argb(38, 255, 255, 255),
            pillBg = Color.argb(28, 255, 255, 255),
            notchBg = Color.parseColor("#09090D"),
            fmAccent = Color.parseColor("#FF8C2A")
        )
        WrappedPosterStyle.YELLOW -> PosterPalette(
            bgColors = intArrayOf(
                Color.parseColor("#FFE838"),
                Color.parseColor("#FFD21F"),
                Color.parseColor("#FFAE00")
            ),
            frameBg = Color.argb(55, 255, 255, 255),
            frameStroke = Color.argb(82, 12, 12, 16),
            glow1 = Color.argb(95, 255, 255, 255),
            glow2 = Color.argb(65, 255, 120, 0),
            glow3 = Color.argb(42, 255, 59, 127),
            foilColor = Color.argb(48, 255, 255, 255),
            accent = Color.parseColor("#0C0C10"),
            accentFg = Color.parseColor("#FFE01B"),
            primaryText = Color.parseColor("#0C0C10"),
            secondaryText = Color.parseColor("#352802"),
            cardFill = Color.argb(232, 16, 16, 22),
            cardStroke = Color.argb(46, 255, 255, 255),
            pillBg = Color.argb(36, 12, 12, 16),
            notchBg = Color.parseColor("#FFB900"),
            fmAccent = Color.parseColor("#FFE01B")
        )
        WrappedPosterStyle.NEON -> PosterPalette(
            bgColors = intArrayOf(
                Color.parseColor("#180830"),
                Color.parseColor("#0C0A24"),
                Color.parseColor("#050712")
            ),
            frameBg = Color.argb(228, 12, 10, 28),
            frameStroke = Color.argb(120, 0, 229, 255),
            glow1 = Color.argb(82, 0, 229, 255),
            glow2 = Color.argb(88, 255, 46, 136),
            glow3 = Color.argb(72, 184, 255, 60),
            foilColor = Color.argb(36, 0, 229, 255),
            accent = Color.parseColor("#B8FF3C"),
            accentFg = Color.parseColor("#090C12"),
            primaryText = Color.WHITE,
            secondaryText = Color.parseColor("#B7CBE6"),
            cardFill = Color.argb(198, 18, 16, 38),
            cardStroke = Color.argb(84, 0, 229, 255),
            pillBg = Color.argb(32, 0, 229, 255),
            notchBg = Color.parseColor("#050712"),
            fmAccent = Color.parseColor("#00E5FF")
        )
    }

    private fun renderStoryPoster(
        report: PeriodReport,
        cacheDir: File,
        posterStyle: WrappedPosterStyle
    ): Bitmap {
        val width = 1080
        val height = 1920
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pal = paletteFor(posterStyle)
        val isYellow = posterStyle == WrappedPosterStyle.YELLOW
        val inCardPrimary = if (isYellow) Color.WHITE else pal.primaryText
        val inCardSecondary = if (isYellow) Color.parseColor("#AAAABB") else pal.secondaryText
        val inCardAccent = if (isYellow) Color.parseColor("#FFE01B") else pal.accent

        // 1. Atmospheric backdrop + ambient glows + diagonal holographic foil beam
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                pal.bgColors, null, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        drawRadialGlow(canvas, width * 0.18f, height * 0.12f, 520f, pal.glow1)
        drawRadialGlow(canvas, width * 0.88f, height * 0.36f, 560f, pal.glow2)
        drawRadialGlow(canvas, width * 0.24f, height * 0.88f, 540f, pal.glow3)

        // Outer collectible edition frame
        val frameRect = RectF(36f, 36f, width - 36f, height - 36f)
        val framePath = Path().apply { addRoundRect(frameRect, 44f, 44f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(framePath)
        canvas.drawRoundRect(frameRect, 44f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.frameBg })

        // Subtle diagonal holographic foil light-beam across card
        val foilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                140f, 0f, 760f, 920f,
                intArrayOf(Color.TRANSPARENT, pal.foilColor, Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(frameRect, foilPaint)
        canvas.restore()

        canvas.drawRoundRect(
            frameRect, 44f, 44f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.frameStroke
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
            }
        )

        val pad = 74f
        val contentW = width - pad * 2f

        // 2. Edition Top Bar: wave mark + VOLNA EDITION · PERIOD  |  #SERIAL pill
        drawWaveEmblemMark(canvas, pad, 76f, barScale = 0.92f)
        val editionText = "VOLNA EDITION  ·  ${report.periodLabel.uppercase()}"
        val editionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.secondaryText
            textSize = 24f
            letterSpacing = 0.08f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(
            TextUtils.ellipsize(editionText, editionPaint, contentW - 220f, TextUtils.TruncateAt.END).toString(),
            pad + 60f,
            108f,
            editionPaint
        )

        val serial = "#${(report.totalPlays * 7 + report.uniqueTracks).toString().padStart(4, '0')}"
        val serialTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.accentFg
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val serW = serialTextPaint.measureText(serial) + 40f
        val serRect = RectF(width - pad - serW, 76f, width - pad, 122f)
        canvas.drawRoundRect(serRect, 23f, 23f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.accent })
        canvas.drawText(serial, serRect.left + 20f, 108f, serialTextPaint)

        // Subtle top divider
        canvas.drawLine(
            pad, 148f, width - pad, 148f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.frameStroke
                strokeWidth = 1.5f
            }
        )

        // 3. Hero Vinyl + Artist Centerpiece
        val topArtist = report.topArtists.firstOrNull()
        val topTrack = report.topTracks.firstOrNull()
        val heroBmp = loadCachedBitmapSync(cacheDir, topArtist?.imageUrl)
            ?: loadCachedBitmapSync(cacheDir, topTrack?.coverUrl ?: topTrack?.artistImageUrl)

        val vinylCx = width - pad - 130f
        val vinylCy = 344f
        drawVinylDisc(canvas, vinylCx, vinylCy, 130f, pal.accent)

        val artistR = 138f
        val artistCx = width - pad - 246f
        val artistCy = 344f
        val artistRect = RectF(artistCx - artistR, artistCy - artistR, artistCx + artistR, artistCy + artistR)
        if (heroBmp != null) {
            drawClippedBitmap(canvas, heroBmp, artistRect, isCircle = true)
        } else {
            drawMonogramCircle(
                canvas,
                artistCx,
                artistCy,
                artistR,
                topArtist?.artistName ?: report.persona.title,
                pal.cardFill,
                inCardAccent
            )
        }
        canvas.drawOval(
            artistRect,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.accent
                style = Paint.Style.STROKE
                strokeWidth = 6f
            }
        )

        // Left hero typography
        val heroTextMaxW = contentW - 415f
        val eyebrowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.accent
            textSize = 24f
            letterSpacing = 0.12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("МОЯ ВОЛНА", pad, 232f, eyebrowPaint)

        val personaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.primaryText
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val personaLines = wrapTextToTwoLines(report.persona.title, personaPaint, heroTextMaxW)
        var py = 290f
        personaLines.forEach { line ->
            canvas.drawText(line, pad, py, personaPaint)
            py += 54f
        }

        val minutesPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.accent
            textSize = 112f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val minY = if (personaLines.size == 1) 402f else 424f
        canvas.drawText("${report.totalMinutes}", pad, minY, minutesPaint)

        val minUnitPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.primaryText
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("минут в эфире", pad, minY + 42f, minUnitPaint)

        val statsSummaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.secondaryText
            textSize = 25f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(
            TextUtils.ellipsize(
                "${report.totalPlays} включений  ·  ${report.uniqueArtists} артистов",
                statsSummaryPaint,
                contentW,
                TextUtils.TruncateAt.END
            ).toString(),
            pad,
            532f,
            statsSummaryPaint
        )

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.cardFill }
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.cardStroke
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val sectionLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inCardAccent
            textSize = 22f
            letterSpacing = 0.08f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        // 4. Visual Top-4 Album Covers Showcase Card
        val coversCardRect = RectF(pad, 566f, width - pad, 926f)
        canvas.drawRoundRect(coversCardRect, 34f, 34f, cardPaint)
        canvas.drawRoundRect(coversCardRect, 34f, 34f, cardStroke)
        canvas.drawText("ВИТРИНА ОБЛОЖЕК  ·  ТОП-4", pad + 32f, 616f, sectionLabelPaint)

        val covGap = 22f
        val covSize = ((contentW - 64f - covGap * 3f) / 4f)
        val covTop = 640f
        val top4 = report.topTracks.take(4)
        for (i in 0 until 4) {
            val left = pad + 32f + i * (covSize + covGap)
            val rect = RectF(left, covTop, left + covSize, covTop + covSize)
            val tr = top4.getOrNull(i)
            val bmp = tr?.let { loadCachedBitmapSync(cacheDir, it.coverUrl ?: it.artistImageUrl) }
            if (bmp != null) {
                drawClippedBitmap(canvas, bmp, rect, isCircle = false, cornerRadius = 22f)
            } else {
                val fbGrad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        intArrayOf(
                            Color.argb(180, 48 + i * 16, 40 + i * 10, 74),
                            Color.argb(220, 20, 20, 30)
                        ),
                        null, Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRoundRect(rect, 22f, 22f, fbGrad)
                val initial = tr?.title?.firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
                val iniPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(180, 255, 255, 255)
                    textSize = 72f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(initial, rect.centerX(), rect.centerY() + 26f, iniPaint)
            }
            canvas.drawRoundRect(
                rect, 22f, 22f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (i == 0) inCardAccent else Color.argb(54, 255, 255, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = if (i == 0) 4f else 1.5f
                }
            )
            // Corner rank badge
            val badgeRect = RectF(left + 10f, covTop + 10f, left + 58f, covTop + 44f)
            canvas.drawRoundRect(badgeRect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(220, 10, 10, 15) })
            val bPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (i == 0) Color.parseColor("#FFE01B") else Color.WHITE
                textSize = 22f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("#${i + 1}", badgeRect.centerX(), badgeRect.centerY() + 8f, bPaint)
        }

        // Featured "ХИТ ПЕРИОДА" row under covers
        if (topTrack != null) {
            val hitY = 890f
            val hitLabel = "ХИТ ПЕРИОДА:"
            val hitLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inCardSecondary
                textSize = 22f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(hitLabel, pad + 32f, hitY, hitLabelPaint)
            val hitLblW = hitLabelPaint.measureText(hitLabel) + 14f

            val playPillText = "${topTrack.playCount}×"
            val playPillTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isYellow) Color.parseColor("#0C0C10") else pal.accentFg
                textSize = 24f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val pillW = playPillTextPaint.measureText(playPillText) + 34f
            val pillRect = RectF(width - pad - 32f - pillW, hitY - 30f, width - pad - 32f, hitY + 12f)
            canvas.drawRoundRect(pillRect, 21f, 21f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inCardAccent })
            canvas.drawText(playPillText, pillRect.left + 17f, hitY - 1f, playPillTextPaint)

            val hitNamePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inCardPrimary
                textSize = 27f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val maxHitW = (pillRect.left - 18f - (pad + 32f + hitLblW)).coerceAtLeast(100f)
            canvas.drawText(
                TextUtils.ellipsize("${topTrack.title} — ${topTrack.artistName}", hitNamePaint, maxHitW, TextUtils.TruncateAt.END).toString(),
                pad + 32f + hitLblW,
                hitY,
                hitNamePaint
            )
        }

        // 5. 2-Column Bento Middle Row (Top Artists | Analog FM & Records)
        val colGap = 24f
        val colW = (contentW - colGap) / 2f
        val bentoTop = 954f
        val bentoBottom = 1384f

        val leftCard = RectF(pad, bentoTop, pad + colW, bentoBottom)
        canvas.drawRoundRect(leftCard, 32f, 32f, cardPaint)
        canvas.drawRoundRect(leftCard, 32f, 32f, cardStroke)
        canvas.drawText("ТОП АРТИСТОВ", leftCard.left + 28f, bentoTop + 50f, sectionLabelPaint)

        val artNamePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inCardPrimary
            textSize = 27f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val artMetaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inCardSecondary
            textSize = 21f
        }
        report.topArtists.take(4).forEachIndexed { idx, artist ->
            val cy = bentoTop + 114f + idx * 84f
            val avR = 26f
            val avCx = leftCard.left + 54f
            val avRect = RectF(avCx - avR, cy - avR, avCx + avR, cy + avR)
            val aBmp = loadCachedBitmapSync(cacheDir, artist.imageUrl)
            if (aBmp != null) {
                drawClippedBitmap(canvas, aBmp, avRect, isCircle = true)
            } else {
                drawMonogramCircle(
                    canvas, avCx, cy, avR, artist.artistName,
                    Color.argb(60, 255, 255, 255), inCardAccent
                )
            }
            val textLeft = avCx + avR + 18f
            val maxNameW = (leftCard.right - 24f - textLeft).coerceAtLeast(80f)
            canvas.drawText(
                TextUtils.ellipsize("${idx + 1}. ${artist.artistName}", artNamePaint, maxNameW, TextUtils.TruncateAt.END).toString(),
                textLeft,
                cy - 2f,
                artNamePaint
            )
            canvas.drawText(
                "${artist.listenedMinutes} мин · ${artist.playCount}×",
                textLeft,
                cy + 24f,
                artMetaPaint
            )
        }

        val rightCard = RectF(leftCard.right + colGap, bentoTop, width - pad, bentoBottom)
        canvas.drawRoundRect(rightCard, 32f, 32f, cardPaint)
        canvas.drawRoundRect(rightCard, 32f, 32f, cardStroke)
        canvas.drawText("ЭФИР И РЕКОРДЫ", rightCard.left + 28f, bentoTop + 50f, sectionLabelPaint)

        // Mini Analog FM Scale
        val fmBox = RectF(rightCard.left + 26f, bentoTop + 76f, rightCard.right - 26f, bentoTop + 168f)
        canvas.drawRoundRect(fmBox, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 10, 10, 14) })
        val avgYear = report.averageReleaseYear
        val fmFreq = if (avgYear != null) {
            88.5f + ((avgYear - 1975).coerceIn(0, 51) / 51f) * 19.4f
        } else 101.4f
        val fmFrac = ((fmFreq - 88f) / 20f).coerceIn(0.06f, 0.94f)
        val scaleLeft = fmBox.left + 18f
        val scaleRight = fmBox.right - 18f
        val needleX = scaleLeft + (scaleRight - scaleLeft) * fmFrac
        val scaleMidY = fmBox.top + 38f

        for (i in 0..20) {
            val tx = scaleLeft + (scaleRight - scaleLeft) * (i / 20f)
            val isMaj = i % 5 == 0
            val th = if (isMaj) 22f else 12f
            canvas.drawLine(
                tx, scaleMidY - th * 0.5f, tx, scaleMidY + th * 0.5f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (abs(tx - needleX) < 28f) inCardAccent else Color.argb(if (isMaj) 130 else 60, 255, 255, 255)
                    strokeWidth = if (isMaj) 2.5f else 1.5f
                }
            )
        }
        canvas.drawLine(
            needleX, fmBox.top + 12f, needleX, scaleMidY + 18f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.fmAccent
                strokeWidth = 4f
                strokeCap = Paint.Cap.ROUND
            }
        )
        val fmReadoutPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inCardAccent
            textSize = 23f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("%.1f FM".format(fmFreq), fmBox.left + 18f, fmBox.bottom - 14f, fmReadoutPaint)
        val yrLabel = if (avgYear != null) "$avgYear г." else "88–108"
        val yrPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inCardPrimary
            textSize = 21f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(yrLabel, fmBox.right - 18f, fmBox.bottom - 14f, yrPaint)

        // Studio readout rows
        val rec = report.personalRecords
        val topSrcName = report.sourceStats.firstOrNull()?.appName ?: "Волна"
        val rows = listOf(
            Triple("ПИКОВЫЙ ДЕНЬ", "${rec.peakDayMinutes} мин", rec.peakDayLabel),
            Triple("МАКС. СЕРИЯ", "${rec.longestStreakDays} дн.", "подряд"),
            Triple("ПЛЕЕР #1", topSrcName, "${report.uniqueTracks} треков")
        )
        rows.forEachIndexed { idx, (lbl, valTxt, subTxt) ->
            val ry = bentoTop + 216f + idx * 72f
            canvas.drawText(
                lbl,
                rightCard.left + 28f,
                ry,
                TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = inCardSecondary
                    textSize = 18f
                    letterSpacing = 0.06f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
            )
            val valPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (idx == 0) inCardAccent else inCardPrimary
                textSize = 28f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inCardSecondary
                textSize = 19f
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText(
                TextUtils.ellipsize(valTxt, valPaint, colW - 180f, TextUtils.TruncateAt.END).toString(),
                rightCard.left + 28f,
                ry + 31f,
                valPaint
            )
            canvas.drawText(
                TextUtils.ellipsize(subTxt, subPaint, 160f, TextUtils.TruncateAt.END).toString(),
                rightCard.right - 26f,
                ry + 28f,
                subPaint
            )
        }

        // 6. Genre DNA Spectrum Card
        val dnaCard = RectF(pad, 1412f, width - pad, 1630f)
        canvas.drawRoundRect(dnaCard, 32f, 32f, cardPaint)
        canvas.drawRoundRect(dnaCard, 32f, 32f, cardStroke)
        canvas.drawText("ЖАНРОВАЯ ДНК", pad + 32f, 1464f, sectionLabelPaint)

        val genres = report.genreStats.take(5)
        if (genres.isNotEmpty()) {
            val barL = pad + 32f
            val barR = width - pad - 32f
            val barT = 1492f
            val barB = 1524f
            val barW = barR - barL
            val totalWeight = genres.sumOf { it.listenedMinutes.coerceAtLeast(1) }.toFloat()
            val barClip = Path().apply {
                addRoundRect(RectF(barL, barT, barR, barB), 16f, 16f, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(barClip)
            var cx = barL
            genres.forEach { g ->
                val sw = (g.listenedMinutes.coerceAtLeast(1) / totalWeight) * barW
                canvas.drawRect(cx, barT, cx + sw + 1.5f, barB, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = g.colorHex.toInt() })
                cx += sw
            }
            canvas.restore()

            // Top-3 genres with color dots & percentages
            val legW = barW / minOf(3, genres.size)
            genres.take(3).forEachIndexed { idx, g ->
                val gx = barL + idx * legW
                canvas.drawCircle(gx + 10f, 1576f, 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = g.colorHex.toInt() })
                val gPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = inCardPrimary
                    textSize = 25f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                canvas.drawText(
                    TextUtils.ellipsize("${g.genre} · ${g.sharePercent}%", gPaint, legW - 36f, TextUtils.TruncateAt.END).toString(),
                    gx + 28f,
                    1585f,
                    gPaint
                )
            }
        } else {
            canvas.drawText(
                "Слушай больше музыки, чтобы раскрыть спектр жанров",
                pad + 32f,
                1550f,
                TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = inCardSecondary
                    textSize = 25f
                }
            )
        }

        // 7. Perforated Souvenir Ticket Stub Footer
        val tearY = 1696f
        canvas.drawLine(
            frameRect.left + 32f, tearY, frameRect.right - 32f, tearY,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.frameStroke
                strokeWidth = 2.5f
                pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
            }
        )
        val notchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.notchBg }
        canvas.drawCircle(frameRect.left, tearY, 22f, notchPaint)
        canvas.drawCircle(frameRect.right, tearY, 22f, notchPaint)

        // 40-bar seeded waveform barcode + track count on left
        val bcColor = if (isYellow) Color.argb(180, 12, 12, 16) else Color.argb(150, 255, 255, 255)
        val bcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bcColor }
        val bcSeed = report.totalMinutes + report.totalPlays * 11
        for (i in 0 until 40) {
            val bh = 14f + (abs(sin((bcSeed + i * 23) * 1.17)) * 34f).toFloat()
            val bx = pad + i * 10.5f
            canvas.drawRoundRect(RectF(bx, 1774f - bh * 0.5f, bx + 5.5f, 1774f + bh * 0.5f), 2.5f, 2.5f, bcPaint)
        }
        val footSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.secondaryText
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("${report.uniqueTracks} треков  ·  ${report.periodLabel}", pad, 1832f, footSubPaint)

        // Right footer brand mark
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.primaryText
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("Волна", width - pad - 62f, 1784f, brandPaint)
        drawWaveEmblemMark(canvas, width - pad - 48f, 1750f, barScale = 0.88f)
        val tagPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.secondaryText
            textSize = 21f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("Музыкальные итоги", width - pad, 1832f, tagPaint)

        return bitmap
    }

    private fun drawVinylDisc(canvas: Canvas, cx: Float, cy: Float, radius: Float, labelColor: Int) {
        canvas.drawCircle(cx, cy, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F0F14") })
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
        }
        for (i in 1..6) {
            canvas.drawCircle(cx, cy, radius * (0.42f + i * 0.088f), groovePaint)
        }
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx - radius, cy - radius, cx + radius, cy + radius,
                intArrayOf(Color.TRANSPARENT, Color.argb(46, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0.25f, 0.5f, 0.75f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius, sheenPaint)
        canvas.drawCircle(cx, cy, radius * 0.30f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = labelColor })
        canvas.drawCircle(cx, cy, radius * 0.08f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F0F14") })
    }

    private fun drawMonogramCircle(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        label: String,
        bgColor: Int,
        accentColor: Int
    ) {
        canvas.drawCircle(cx, cy, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor })
        val ch = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = radius * 0.92f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(ch, cx, cy + radius * 0.32f, p)
    }

    private fun wrapTextToTwoLines(text: String, paint: TextPaint, maxWidth: Float): List<String> {
        if (paint.measureText(text) <= maxWidth) return listOf(text)
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size <= 1) {
            return listOf(TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString())
        }
        var line1 = ""
        var splitIdx = 0
        for (i in words.indices) {
            val cand = if (line1.isEmpty()) words[i] else "$line1 ${words[i]}"
            if (paint.measureText(cand) <= maxWidth) {
                line1 = cand
                splitIdx = i + 1
            } else {
                break
            }
        }
        if (line1.isEmpty()) {
            return listOf(TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString())
        }
        val rest = words.drop(splitIdx).joinToString(" ")
        if (rest.isBlank()) return listOf(line1)
        val line2 = TextUtils.ellipsize(rest, paint, maxWidth, TextUtils.TruncateAt.END).toString()
        return listOf(line1, line2)
    }

    private fun drawRadialGlow(canvas: Canvas, cx: Float, cy: Float, radius: Float, centerColor: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, radius,
                intArrayOf(centerColor, Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius, paint)
    }

    private fun drawWaveEmblemMark(canvas: Canvas, leftX: Float, topY: Float, barScale: Float = 1f) {
        val heights = floatArrayOf(18f, 34f, 48f, 30f, 20f).map { it * barScale }
        val barW = 7f * barScale
        val gap = 4f * barScale
        val maxH = 48f * barScale
        val totalW = heights.size * barW + (heights.size - 1) * gap
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                leftX, topY, leftX + totalW, topY + maxH,
                intArrayOf(
                    Color.parseColor("#FFE01B"),
                    Color.parseColor("#FF5A5F"),
                    Color.parseColor("#9B51E0"),
                    Color.parseColor("#2AABEE")
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        for (i in heights.indices) {
            val h = heights[i]
            val x = leftX + i * (barW + gap)
            val y = topY + (maxH - h) / 2f
            canvas.drawRoundRect(RectF(x, y, x + barW, y + h), 3.5f * barScale, 3.5f * barScale, paint)
        }
    }

    private fun drawClippedBitmap(
        canvas: Canvas,
        bmp: Bitmap,
        dest: RectF,
        isCircle: Boolean,
        cornerRadius: Float = 10f
    ) {
        val side = minOf(bmp.width, bmp.height)
        val sx = (bmp.width - side) / 2
        val sy = (bmp.height - side) / 2
        val src = Rect(sx, sy, sx + side, sy + side)

        canvas.save()
        val path = Path()
        if (isCircle) {
            path.addOval(dest, Path.Direction.CW)
        } else {
            path.addRoundRect(dest, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.clipPath(path)
        canvas.drawBitmap(bmp, src, dest, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
    }
}
