package ru.tgwave.stats.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.tgwave.stats.domain.GenreStat
import ru.tgwave.stats.domain.MediaSourceGroup
import ru.tgwave.stats.domain.PeriodFilter
import ru.tgwave.stats.domain.PeriodReport
import ru.tgwave.stats.domain.PersonalRecords
import ru.tgwave.stats.ui.MainUiState
import ru.tgwave.stats.ui.components.ArtworkImage
import ru.tgwave.stats.ui.components.CrispProgressBar
import ru.tgwave.stats.ui.components.EraTimelineBridgeCard
import ru.tgwave.stats.ui.components.HourlyActivityCard
import ru.tgwave.stats.ui.components.SegmentedWeekdayVuCard
import ru.tgwave.stats.ui.components.TasteAuraHeroCard
import ru.tgwave.stats.ui.components.TasteBalanceGauge
import ru.tgwave.stats.ui.theme.YandexColors
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun TastesScreen(
    state: MainUiState,
    onSelectFilter: (PeriodFilter) -> Unit,
    onSelectSourceFilter: (MediaSourceGroup?) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    onOpenGenre: (String) -> Unit,
    onOpenTrack: (String, String) -> Unit,
    onOpenArtistsChart: () -> Unit,
    onOpenYearsChart: () -> Unit = {},
    onOpenWrapped: () -> Unit,
    onOpenWeekday: (Int) -> Unit = {},
    onOpenDate: (String) -> Unit = {}
) {
    val report = state.report
    var showMonthPicker by remember { mutableStateOf(false) }
    val today = remember { LocalDate.now() }
    val listState = rememberLazyListState()
    val isRecordsVisible by remember {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.any { it.key == "personal_records" }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(YandexColors.Background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Мои вкусы",
                    style = MaterialTheme.typography.displaySmall,
                    color = YandexColors.TextPrimary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    state.selectedSourceFilter?.let { activeSource ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(YandexColors.YellowSoft)
                                .border(0.7.dp, YandexColors.Yellow.copy(alpha = 0.45f), RoundedCornerShape(50))
                                .clickable { onSelectSourceFilter(null) }
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${activeSource.shortLabel} ×",
                                color = YandexColors.Yellow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                    CompactPeriodHeaderPill(
                        label = report.periodLabel,
                        onClick = { showMonthPicker = true }
                    )
                }
            }
        }

        if (state.availableSources.size > 1) {
            item {
                SourceFilterStrip(
                    availableSources = state.availableSources,
                    selectedSource = state.selectedSourceFilter,
                    onSelectSource = onSelectSourceFilter
                )
            }
        }

        // Yandex Music-style multi-radial Genre Taste Aura hero card
        item {
            TasteAuraHeroCard(
                report = report,
                onOpenWrapped = onOpenWrapped
            )
        }

        // Personal records (bento editorial board)
        item(key = "personal_records") {
            PersonalRecordsCard(
                report = report,
                isVisible = isRecordsVisible,
                onOpenDate = onOpenDate,
                onOpenTrack = onOpenTrack
            )
        }

        item {
            GenreDnaCard(
                genres = report.genreStats,
                onOpenGenre = onOpenGenre
            )
        }

        item {
            EraTimelineBridgeCard(
                averageYear = report.averageReleaseYear,
                decadeStats = report.decadeStats,
                releaseYearStats = report.releaseYearStats,
                onOpenYearsChart = onOpenYearsChart
            )
        }

        // Single clear interactive 24h + 4 day-parts histogram (replaces old redundant cards)
        item {
            HourlyActivityCard(
                hourlyMinutes = report.hourlyMinutes,
                dayParts = report.dayParts,
                peakLabel = report.peakDayPeriodLabel,
                title = "Биоритм и часы активности"
            )
        }

        item {
            SegmentedWeekdayVuCard(
                weekdayMinutes = report.weekdayMinutes,
                onOpenWeekday = onOpenWeekday
            )
        }

        item {
            val activeYear = when (val f = state.selectedFilter) {
                is PeriodFilter.Month -> f.year
                is PeriodFilter.Year -> f.year
                PeriodFilter.AllTime -> today.year
            }
            YearlyWaveCard(
                monthlyMinutes = report.monthlyMinutes,
                targetYear = activeYear,
                currentYear = today.year,
                currentMonth = today.monthValue
            )
        }

        item {
            TasteBalanceGauge(
                top3SharePercent = report.top3ArtistsSharePercent,
                newArtistsCount = report.newArtistsCount,
                uniqueArtists = report.uniqueArtists,
                avgCompletionPercent = report.avgCompletionPercent,
                onOpenArtistsChart = onOpenArtistsChart
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showMonthPicker) {
        MonthPickerDialog(
            selectedFilter = state.selectedFilter,
            availableYearMonths = state.availableYearMonths,
            onSelect = { filter ->
                onSelectFilter(filter)
                showMonthPicker = false
            },
            onDismiss = { showMonthPicker = false }
        )
    }
}

@Composable
private fun GenreDnaCard(
    genres: List<GenreStat>,
    onOpenGenre: (String) -> Unit
) {
    val topGenres = remember(genres) { genres.take(6) }
    val mixerGenres = remember(topGenres) { topGenres.take(5) }
    val maxMins = remember(mixerGenres) { (mixerGenres.maxOfOrNull { it.listenedMinutes } ?: 1).coerceAtLeast(1) }
    var showDonut by remember { mutableStateOf(false) }
    var selectedIdx by remember(topGenres) { mutableIntStateOf(0) }
    val activeCount = if (showDonut) topGenres.size else mixerGenres.size
    val safeIdx = if (activeCount == 0) 0 else selectedIdx.coerceIn(0, activeCount - 1)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF13141B))
            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Баланс жанров",
                style = MaterialTheme.typography.titleLarge,
                color = YandexColors.TextPrimary
            )
            if (topGenres.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF0A0B10))
                        .border(0.7.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(false to "Микшер", true to "Круг").forEach { (isDonutTab, label) ->
                        val active = showDonut == isDonutTab
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (active) YandexColors.Yellow else Color.Transparent)
                                .clickable { showDonut = isDonutTab }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (active) YandexColors.OnYellow else YandexColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (topGenres.isEmpty()) {
            Text(
                text = "Когда появятся треки, здесь соберётся микшер твоих жанров.",
                color = YandexColors.TextSecondary,
                fontSize = 14.sp
            )
            return@Column
        }

        AnimatedContent(
            targetState = showDonut,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
            label = "genre_viz_mode"
        ) { donutMode ->
            if (!donutMode) {
                // Recessed Studio 5-Channel Mixing Console Fader Deck (spacious & readable)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF0A0B10))
                        .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    mixerGenres.forEachIndexed { idx, genre ->
                        val color = Color(genre.colorHex)
                        val isSelected = idx == safeIdx
                        val levelFrac = (0.14f + 0.78f * (genre.listenedMinutes.toFloat() / maxMins.toFloat()))
                            .coerceIn(0.14f, 0.92f)

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) color.copy(alpha = 0.10f) else Color.Transparent)
                                .clickable {
                                    if (isSelected) onOpenGenre(genre.genre)
                                    else selectedIdx = idx
                                }
                                .padding(vertical = 6.dp, horizontal = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // High-contrast percentage readout
                            Text(
                                text = "${genre.sharePercent}%",
                                color = if (isSelected) Color.White else color,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                maxLines = 1
                            )

                            // Clean vertical fader track + 5 restrained ticks + 3D machined fader cap
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(102.dp)
                            ) {
                                val cx = size.width * 0.5f
                                val topPad = 9.dp.toPx()
                                val botPad = 9.dp.toPx()
                                val travelH = (size.height - topPad - botPad).coerceAtLeast(1f)

                                // 5 subtle calibration marks
                                for (t in 0..4) {
                                    val ty = topPad + travelH * (t / 4f)
                                    val isMajor = t == 0 || t == 2 || t == 4
                                    val tickLen = if (isMajor) 7.dp.toPx() else 4.dp.toPx()
                                    val tickCol = Color.White.copy(alpha = if (isMajor) 0.24f else 0.10f)
                                    drawLine(
                                        color = tickCol,
                                        start = Offset(cx - 12.dp.toPx() - tickLen, ty),
                                        end = Offset(cx - 12.dp.toPx(), ty),
                                        strokeWidth = 1.dp.toPx()
                                    )
                                    drawLine(
                                        color = tickCol,
                                        start = Offset(cx + 12.dp.toPx(), ty),
                                        end = Offset(cx + 12.dp.toPx() + tickLen, ty),
                                        strokeWidth = 1.dp.toPx()
                                    )
                                }

                                // Deep recessed vertical slot
                                val slotW = 5.dp.toPx()
                                drawRoundRect(
                                    color = Color(0xFF050507),
                                    topLeft = Offset(cx - slotW * 0.5f, topPad),
                                    size = Size(slotW, travelH),
                                    cornerRadius = CornerRadius(slotW * 0.5f, slotW * 0.5f)
                                )

                                val knobY = topPad + travelH * (1f - levelFrac)

                                // Illuminated level fill inside slot
                                val fillH = (topPad + travelH - knobY).coerceAtLeast(2f)
                                drawRoundRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(color, color.copy(alpha = 0.45f)),
                                        startY = knobY,
                                        endY = topPad + travelH
                                    ),
                                    topLeft = Offset(cx - slotW * 0.5f, knobY),
                                    size = Size(slotW, fillH),
                                    cornerRadius = CornerRadius(slotW * 0.5f, slotW * 0.5f)
                                )

                                val capW = 28.dp.toPx()
                                val capH = 16.dp.toPx()
                                if (isSelected) {
                                    drawRoundRect(
                                        color = color.copy(alpha = 0.34f),
                                        topLeft = Offset(cx - capW * 0.5f - 3.dp.toPx(), knobY - capH * 0.5f - 3.dp.toPx()),
                                        size = Size(capW + 6.dp.toPx(), capH + 6.dp.toPx()),
                                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                                    )
                                }

                                // Drop shadow under cap
                                drawRoundRect(
                                    color = Color.Black.copy(alpha = 0.62f),
                                    topLeft = Offset(cx - capW * 0.5f, knobY - capH * 0.5f + 2.dp.toPx()),
                                    size = Size(capW, capH),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )

                                // 3D brushed metallic fader cap
                                drawRoundRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(Color(0xFF474C5D), Color(0xFF22242F), Color(0xFF333746)),
                                        startY = knobY - capH * 0.5f,
                                        endY = knobY + capH * 0.5f
                                    ),
                                    topLeft = Offset(cx - capW * 0.5f, knobY - capH * 0.5f),
                                    size = Size(capW, capH),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )
                                drawRoundRect(
                                    color = if (isSelected) color else Color.White.copy(alpha = 0.24f),
                                    topLeft = Offset(cx - capW * 0.5f, knobY - capH * 0.5f),
                                    size = Size(capW, capH),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                                    style = Stroke(width = 0.9.dp.toPx())
                                )
                                // Center grip line
                                drawLine(
                                    color = if (isSelected) color else Color.White.copy(alpha = 0.92f),
                                    start = Offset(cx - capW * 0.36f, knobY),
                                    end = Offset(cx + capW * 0.36f, knobY),
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }

                            // Readable actual genre name under each fader
                            Text(
                                text = genre.genre,
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.78f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .width(22.dp)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (isSelected) color else Color.Transparent)
                            )
                        }
                    }
                }
            } else {
                GenreDonutPanel(
                    genres = topGenres,
                    selectedIdx = safeIdx,
                    onSelectIdx = { selectedIdx = it },
                    onOpenGenre = onOpenGenre
                )
            }
        }

        // Compact Channel List (up to 6 genres, crisp 4dp left LED strip — selected row highlighted)
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            topGenres.forEachIndexed { idx, genre ->
                val color = Color(genre.colorHex)
                val isSelected = idx == safeIdx
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) color.copy(alpha = 0.14f) else Color(0xFF171821))
                        .border(
                            width = if (isSelected) 1.dp else 0.7.dp,
                            color = if (isSelected) color.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            if (showDonut || idx < mixerGenres.size) selectedIdx = idx
                            onOpenGenre(genre.genre)
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(40.dp)
                            .background(color)
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = genre.genre,
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (genre.topArtistAvatars.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .width((18 + (genre.topArtistAvatars.size - 1) * 9).dp)
                                    .height(18.dp)
                            ) {
                                genre.topArtistAvatars.forEachIndexed { aIdx, url ->
                                    ArtworkImage(
                                        imageUrl = url,
                                        fallbackTitle = genre.genre,
                                        isCircle = true,
                                        modifier = Modifier
                                            .offset(x = (aIdx * 9).dp)
                                            .size(18.dp)
                                            .border(1.dp, Color(0xFF171821), CircleShape)
                                    )
                                }
                            }
                        }
                        Text(
                            text = "${genre.listenedMinutes} мин · ${genre.sharePercent}% ›",
                            color = if (isSelected) color else Color.White.copy(alpha = 0.72f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GenreDonutPanel(
    genres: List<GenreStat>,
    selectedIdx: Int,
    onSelectIdx: (Int) -> Unit,
    onOpenGenre: (String) -> Unit
) {
    val safeIdx = selectedIdx.coerceIn(0, genres.lastIndex)
    val selectedGenre = genres[safeIdx]
    val animatedAccent by animateColorAsState(
        targetValue = Color(selectedGenre.colorHex),
        animationSpec = tween(durationMillis = 260),
        label = "donut_accent"
    )
    val totalMinutes = remember(genres) { genres.sumOf { it.listenedMinutes }.coerceAtLeast(1) }
    val sweeps = remember(genres, totalMinutes) {
        genres.map { (it.listenedMinutes.toFloat() / totalMinutes.toFloat()) * 360f }
    }
    val sweepAnim = remember { Animatable(0f) }

    LaunchedEffect(genres) {
        sweepAnim.snapTo(0f)
        sweepAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 720, easing = FastOutSlowInEasing)
        )
    }

    val targetMidAngle = remember(sweeps, safeIdx) {
        -90f + sweeps.take(safeIdx).sum() + sweeps[safeIdx] * 0.5f
    }
    val indicatorAngle by animateFloatAsState(
        targetValue = targetMidAngle,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "donut_indicator"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0A0B10))
            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(232.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(genres, sweeps, safeIdx) {
                        detectTapGestures { offset ->
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.5f
                            val dx = offset.x - cx
                            val dy = offset.y - cy
                            val dist = sqrt(dx * dx + dy * dy)
                            val ringRadius = (minOf(size.width, size.height) * 0.5f) - 28.dp.toPx()
                            val innerBound = ringRadius - 22.dp.toPx()
                            val outerBound = ringRadius + 28.dp.toPx()
                            if (dist < innerBound || dist > outerBound) return@detectTapGestures

                            val rawDeg = (atan2(dy.toDouble(), dx.toDouble()) * (180.0 / PI)).toFloat()
                            val tapDeg = (rawDeg + 90f + 360f) % 360f
                            var acc = 0f
                            for (i in sweeps.indices) {
                                val nextAcc = acc + sweeps[i]
                                if (tapDeg >= acc && tapDeg <= nextAcc) {
                                    if (i == safeIdx) onOpenGenre(genres[i].genre)
                                    else onSelectIdx(i)
                                    break
                                }
                                acc = nextAcc
                            }
                        }
                    }
            ) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val center = Offset(cx, cy)
                val baseRingRadius = (size.minDimension * 0.5f) - 28.dp.toPx()
                val activeRadius = baseRingRadius + 2.5.dp.toPx()
                val inactiveStroke = 20.dp.toPx()
                val activeStroke = 25.dp.toPx()
                val bezelRadius = baseRingRadius + 19.dp.toPx()
                val accent = animatedAccent
                val sweepProgress = sweepAnim.value

                // 1. Ambient radial aura
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.22f),
                            accent.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.minDimension * 0.5f
                    ),
                    radius = size.minDimension * 0.5f,
                    center = center
                )

                // 2. Outer calibration bezel + 36 micro-ticks + glowing selection dot
                drawCircle(
                    color = Color.White.copy(alpha = 0.08f),
                    radius = bezelRadius,
                    center = center,
                    style = Stroke(width = 0.8.dp.toPx())
                )
                val tickStartR = bezelRadius + 1.5.dp.toPx()
                for (i in 0 until 36) {
                    val isCardinal = i % 9 == 0
                    val tickLen = if (isCardinal) 5.5.dp.toPx() else 3.dp.toPx()
                    val rad = (i * 10.0 - 90.0) * (PI / 180.0)
                    val cosA = cos(rad).toFloat()
                    val sinA = sin(rad).toFloat()
                    drawLine(
                        color = Color.White.copy(alpha = if (isCardinal) 0.28f else 0.11f),
                        start = Offset(cx + cosA * tickStartR, cy + sinA * tickStartR),
                        end = Offset(cx + cosA * (tickStartR + tickLen), cy + sinA * (tickStartR + tickLen)),
                        strokeWidth = if (isCardinal) 1.2.dp.toPx() else 0.8.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                val dotAlpha = ((sweepProgress - 0.5f) * 2f).coerceIn(0f, 1f)
                if (dotAlpha > 0.01f) {
                    val indRad = indicatorAngle * (PI / 180.0)
                    val dotCenter = Offset(
                        cx + cos(indRad).toFloat() * bezelRadius,
                        cy + sin(indRad).toFloat() * bezelRadius
                    )
                    drawCircle(
                        color = accent.copy(alpha = 0.34f * dotAlpha),
                        radius = 7.dp.toPx(),
                        center = dotCenter
                    )
                    drawCircle(
                        color = accent.copy(alpha = dotAlpha),
                        radius = 3.2.dp.toPx(),
                        center = dotCenter
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = dotAlpha),
                        radius = 1.2.dp.toPx(),
                        center = dotCenter
                    )
                }

                // 3. Recessed channel groove + bevel hairlines
                drawCircle(
                    color = Color(0xFF05060A),
                    radius = baseRingRadius,
                    center = center,
                    style = Stroke(width = inactiveStroke + 3.dp.toPx())
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.06f),
                    radius = baseRingRadius + (inactiveStroke + 3.dp.toPx()) * 0.5f,
                    center = center,
                    style = Stroke(width = 0.7.dp.toPx())
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.06f),
                    radius = baseRingRadius - (inactiveStroke + 3.dp.toPx()) * 0.5f,
                    center = center,
                    style = Stroke(width = 0.7.dp.toPx())
                )

                val maxAngle = 360f * sweepProgress
                val activeTopLeft = Offset(cx - activeRadius, cy - activeRadius)
                val activeArcSize = Size(activeRadius * 2f, activeRadius * 2f)
                val baseTopLeft = Offset(cx - baseRingRadius, cy - baseRingRadius)
                val baseArcSize = Size(baseRingRadius * 2f, baseRingRadius * 2f)

                var activeStartDeg = 0f
                var activeVisibleSweep = 0f
                var accStart = 0f
                val sliceBounds = ArrayList<Pair<Float, Float>>(genres.size)
                genres.indices.forEach { idx ->
                    val fullSweep = sweeps[idx]
                    val visibleSweep = (maxAngle - accStart).coerceIn(0f, fullSweep)
                    sliceBounds.add(accStart to visibleSweep)
                    if (idx == safeIdx) {
                        activeStartDeg = accStart
                        activeVisibleSweep = visibleSweep
                    }
                    accStart += fullSweep
                }

                // 4. Active slice soft multi-layer glow (drawn BEFORE slices)
                if (activeVisibleSweep > 0.2f) {
                    val activeColor = Color(genres[safeIdx].colorHex)
                    val glowStart = -90f + activeStartDeg
                    listOf(
                        (activeStroke + 15.dp.toPx()) to 0.07f,
                        (activeStroke + 8.dp.toPx()) to 0.15f,
                        (activeStroke + 3.dp.toPx()) to 0.24f
                    ).forEach { (strokeW, alpha) ->
                        drawArc(
                            color = activeColor.copy(alpha = alpha),
                            startAngle = glowStart,
                            sweepAngle = activeVisibleSweep,
                            useCenter = false,
                            topLeft = activeTopLeft,
                            size = activeArcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Butt)
                        )
                    }
                }

                // 5. Inactive slices with outer glass rim and inner shadow rim
                val inactiveOuterRimR = baseRingRadius + inactiveStroke * 0.5f - 1.dp.toPx()
                val inactiveInnerRimR = baseRingRadius - inactiveStroke * 0.5f + 1.2.dp.toPx()
                val inactiveOuterTL = Offset(cx - inactiveOuterRimR, cy - inactiveOuterRimR)
                val inactiveOuterSize = Size(inactiveOuterRimR * 2f, inactiveOuterRimR * 2f)
                val inactiveInnerTL = Offset(cx - inactiveInnerRimR, cy - inactiveInnerRimR)
                val inactiveInnerSize = Size(inactiveInnerRimR * 2f, inactiveInnerRimR * 2f)

                genres.forEachIndexed { idx, genre ->
                    if (idx == safeIdx) return@forEachIndexed
                    val (startFromTop, visibleSweep) = sliceBounds[idx]
                    if (visibleSweep <= 0.2f) return@forEachIndexed
                    val sliceColor = Color(genre.colorHex)
                    val drawStart = -90f + startFromTop
                    drawArc(
                        color = sliceColor.copy(alpha = 0.74f),
                        startAngle = drawStart,
                        sweepAngle = visibleSweep,
                        useCenter = false,
                        topLeft = baseTopLeft,
                        size = baseArcSize,
                        style = Stroke(width = inactiveStroke, cap = StrokeCap.Butt)
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.18f),
                        startAngle = drawStart,
                        sweepAngle = visibleSweep,
                        useCenter = false,
                        topLeft = inactiveOuterTL,
                        size = inactiveOuterSize,
                        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Butt)
                    )
                    drawArc(
                        color = Color.Black.copy(alpha = 0.34f),
                        startAngle = drawStart,
                        sweepAngle = visibleSweep,
                        useCenter = false,
                        topLeft = inactiveInnerTL,
                        size = inactiveInnerSize,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Butt)
                    )
                }

                // 6. Active slice on top with bright specular rim and inner depth shadow
                if (activeVisibleSweep > 0.2f) {
                    val activeColor = Color(genres[safeIdx].colorHex)
                    val drawStart = -90f + activeStartDeg
                    val activeOuterRimR = activeRadius + activeStroke * 0.5f - 1.2.dp.toPx()
                    val activeInnerRimR = activeRadius - activeStroke * 0.5f + 1.4.dp.toPx()
                    drawArc(
                        color = activeColor,
                        startAngle = drawStart,
                        sweepAngle = activeVisibleSweep,
                        useCenter = false,
                        topLeft = activeTopLeft,
                        size = activeArcSize,
                        style = Stroke(width = activeStroke, cap = StrokeCap.Butt)
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.45f),
                        startAngle = drawStart,
                        sweepAngle = activeVisibleSweep,
                        useCenter = false,
                        topLeft = Offset(cx - activeOuterRimR, cy - activeOuterRimR),
                        size = Size(activeOuterRimR * 2f, activeOuterRimR * 2f),
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Butt)
                    )
                    drawArc(
                        color = Color.Black.copy(alpha = 0.36f),
                        startAngle = drawStart,
                        sweepAngle = activeVisibleSweep,
                        useCenter = false,
                        topLeft = Offset(cx - activeInnerRimR, cy - activeInnerRimR),
                        size = Size(activeInnerRimR * 2f, activeInnerRimR * 2f),
                        style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Butt)
                    )
                }

                // 7. Razor-sharp parallel radial separator cuts
                if (genres.size > 1) {
                    val cutInnerR = baseRingRadius - inactiveStroke * 0.5f - 2.dp.toPx()
                    val cutOuterR = activeRadius + activeStroke * 0.5f + 2.dp.toPx()
                    var boundaryDeg = 0f
                    for (i in genres.indices) {
                        if (boundaryDeg <= maxAngle + 0.5f) {
                            val rad = (boundaryDeg - 90f) * (PI / 180.0)
                            val cosA = cos(rad).toFloat()
                            val sinA = sin(rad).toFloat()
                            drawLine(
                                color = Color(0xFF0A0B10),
                                start = Offset(cx + cosA * cutInnerR, cy + sinA * cutInnerR),
                                end = Offset(cx + cosA * cutOuterR, cy + sinA * cutOuterR),
                                strokeWidth = 3.dp.toPx()
                            )
                        }
                        boundaryDeg += sweeps[i]
                    }
                }
            }

            // Center studio hub medallion
            Box(
                modifier = Modifier
                    .size(130.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF151822), Color(0xFF0B0C12))
                        )
                    )
                    .drawBehind {
                        val r = size.minDimension * 0.5f
                        val c = Offset(size.width * 0.5f, size.height * 0.5f)
                        listOf(0.84f, 0.72f, 0.60f).forEach { factor ->
                            drawCircle(
                                color = Color.White.copy(alpha = 0.035f),
                                radius = r * factor,
                                center = c,
                                style = Stroke(width = 0.7.dp.toPx())
                            )
                        }
                        val specR = r - 1.5.dp.toPx()
                        drawArc(
                            color = Color.White.copy(alpha = 0.14f),
                            startAngle = -150f,
                            sweepAngle = 120f,
                            useCenter = false,
                            topLeft = Offset(c.x - specR, c.y - specR),
                            size = Size(specR * 2f, specR * 2f),
                            style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    .border(1.dp, animatedAccent.copy(alpha = 0.40f), CircleShape)
                    .clickable { onOpenGenre(selectedGenre.genre) },
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = selectedGenre,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    contentAlignment = Alignment.Center,
                    label = "donut_hub_content"
                ) { genre ->
                    val genreColor = Color(genre.colorHex)
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = buildAnnotatedString {
                                withStyle(
                                    SpanStyle(
                                        color = Color.White,
                                        fontSize = 29.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                ) {
                                    append(genre.sharePercent.toString())
                                }
                                withStyle(
                                    SpanStyle(
                                        color = genreColor,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                ) {
                                    append("%")
                                }
                            },
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1
                        )
                        Text(
                            text = genre.genre,
                            color = genreColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            lineHeight = 14.sp,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${genre.listenedMinutes} мин ›",
                            color = YandexColors.TextMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YearlyWaveCard(
    monthlyMinutes: List<Int>,
    targetYear: Int,
    currentYear: Int,
    currentMonth: Int
) {
    val monthsShort = listOf("Янв", "Фев", "Мар", "Апр", "Май", "Июн", "Июл", "Авг", "Сен", "Окт", "Ноя", "Дек")
    val monthsFull = listOf(
        "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
        "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
    )
    val lastMonth = when {
        targetYear > currentYear -> 0
        targetYear == currentYear -> currentMonth.coerceIn(1, 12)
        else -> 12
    }
    val visible = monthlyMinutes.take(lastMonth)
    if (visible.isEmpty()) return

    val maxVal = (visible.maxOrNull() ?: 1).coerceAtLeast(1)
    val peakIdx = remember(visible) {
        visible.indices.maxByOrNull { visible[it] } ?: visible.lastIndex
    }
    var selectedIdx by remember(visible) { mutableIntStateOf(peakIdx) }
    val safeSel = selectedIdx.coerceIn(0, visible.lastIndex)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(YandexColors.Surface)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "По месяцам · $targetYear",
                style = MaterialTheme.typography.titleLarge,
                color = YandexColors.TextPrimary
            )
            if (visible.sum() > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(YandexColors.WaveCyan.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${monthsFull.getOrElse(safeSel) { "" }} · ${visible[safeSel]} мин",
                        color = YandexColors.WaveCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Mirrored Studio Audio-Waveform & Smooth Bezier Sound Envelope
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .pointerInput(visible) {
                    detectTapGestures { offset ->
                        if (visible.size <= 1) {
                            selectedIdx = 0
                            return@detectTapGestures
                        }
                        val pad = 12.dp.toPx()
                        val usableW = (size.width - pad * 2f).coerceAtLeast(10f)
                        val t = ((offset.x - pad) / usableW).coerceIn(0f, 1f)
                        selectedIdx = (t * (visible.size - 1)).roundToInt().coerceIn(0, visible.lastIndex)
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val pad = 12.dp.toPx()
            val usableW = (w - pad * 2f).coerceAtLeast(10f)
            val baseY = h * 0.72f
            val upMaxH = baseY - 12.dp.toPx()
            val downMaxH = (h - baseY) - 6.dp.toPx()

            // Subtle baseline axis
            drawLine(
                color = Color.White.copy(alpha = 0.14f),
                start = Offset(0f, baseY),
                end = Offset(w, baseY),
                strokeWidth = 1.dp.toPx()
            )
            // Studio horizontal guide hairlines
            drawLine(
                color = Color.White.copy(alpha = 0.05f),
                start = Offset(0f, baseY - upMaxH * 0.5f),
                end = Offset(w, baseY - upMaxH * 0.5f),
                strokeWidth = 0.7.dp.toPx()
            )

            val upperPts = visible.mapIndexed { idx, mins ->
                val x = if (visible.size == 1) w / 2f else pad + (idx.toFloat() / (visible.size - 1)) * usableW
                val r = (mins.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                Offset(x, baseY - upMaxH * r)
            }
            val lowerPts = visible.mapIndexed { idx, mins ->
                val x = upperPts[idx].x
                val r = (mins.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                Offset(x, baseY + downMaxH * r * 0.85f)
            }

            if (upperPts.size >= 2) {
                val upPath = Path().apply {
                    moveTo(upperPts.first().x, upperPts.first().y)
                    for (i in 0 until upperPts.lastIndex) {
                        val p0 = upperPts[i]
                        val p1 = upperPts[i + 1]
                        val cx = (p0.x + p1.x) / 2f
                        cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                    }
                }
                val upFill = Path().apply {
                    addPath(upPath)
                    lineTo(upperPts.last().x, baseY)
                    lineTo(upperPts.first().x, baseY)
                    close()
                }
                drawPath(
                    path = upFill,
                    brush = Brush.verticalGradient(
                        colors = listOf(YandexColors.WaveCyan.copy(alpha = 0.42f), YandexColors.WavePink.copy(alpha = 0.14f), Color.Transparent),
                        startY = 10.dp.toPx(),
                        endY = baseY
                    )
                )
                drawPath(
                    path = upPath,
                    brush = Brush.horizontalGradient(listOf(YandexColors.WaveCyan, YandexColors.Yellow)),
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )

                val downPath = Path().apply {
                    moveTo(lowerPts.first().x, lowerPts.first().y)
                    for (i in 0 until lowerPts.lastIndex) {
                        val p0 = lowerPts[i]
                        val p1 = lowerPts[i + 1]
                        val cx = (p0.x + p1.x) / 2f
                        cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                    }
                }
                val downFill = Path().apply {
                    addPath(downPath)
                    lineTo(lowerPts.last().x, baseY)
                    lineTo(lowerPts.first().x, baseY)
                    close()
                }
                drawPath(
                    path = downFill,
                    brush = Brush.verticalGradient(
                        colors = listOf(YandexColors.WaveCyan.copy(alpha = 0.22f), Color.Transparent),
                        startY = baseY,
                        endY = h
                    )
                )
            }

            // Vertical mirrored waveform ticks for each month + selected cursor
            upperPts.forEachIndexed { idx, pt ->
                val isSel = idx == safeSel
                drawLine(
                    color = if (isSel) YandexColors.Yellow else Color.White.copy(alpha = 0.14f),
                    start = Offset(pt.x, pt.y),
                    end = Offset(pt.x, lowerPts[idx].y),
                    strokeWidth = if (isSel) 1.8.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = if (isSel) YandexColors.Yellow else YandexColors.WaveCyan.copy(alpha = 0.85f),
                    radius = if (isSel) 5.dp.toPx() else 2.5.dp.toPx(),
                    center = pt
                )
                if (isSel) {
                    drawCircle(
                        color = YandexColors.Yellow.copy(alpha = 0.28f),
                        radius = 10.dp.toPx(),
                        center = pt
                    )
                    drawCircle(
                        color = Color(0xFF0E0E14),
                        radius = 2.dp.toPx(),
                        center = pt
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            visible.forEachIndexed { idx, _ ->
                val isSel = idx == safeSel
                Text(
                    text = monthsShort.getOrElse(idx) { "" },
                    color = if (isSel) YandexColors.Yellow else YandexColors.TextMuted,
                    fontSize = if (visible.size > 9) 9.sp else 10.sp,
                    fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.Medium,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { selectedIdx = idx }
                        .padding(horizontal = 2.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun PersonalRecordsCard(
    report: PeriodReport,
    isVisible: Boolean,
    onOpenDate: (String) -> Unit,
    onOpenTrack: (String, String) -> Unit
) {
    val records = report.personalRecords
    var hasPlayedFlip by remember(records.peakDayMinutes) { mutableStateOf(false) }
    LaunchedEffect(isVisible, records.peakDayMinutes) {
        if (isVisible && !hasPlayedFlip) {
            hasPlayedFlip = true
        }
    }
    val canOpenPeakDay = !records.peakDayDateIso.isNullOrBlank()
    val canOpenSessionDay = !records.longestSessionDateIso.isNullOrBlank()
    val canOpenDiverseDay = !records.mostDiverseDayDateIso.isNullOrBlank()
    val repeatCover = remember(records.bestSingleDayTrackTitle, report.topTracks) {
        val title = records.bestSingleDayTrackTitle ?: return@remember null
        report.topTracks.firstOrNull { it.title.equals(title, ignoreCase = true) }
            ?.let { it.coverUrl ?: it.artistImageUrl }
    }

    val digitCount = maxOf(3, records.peakDayMinutes.coerceAtLeast(0).toString().length)
    val peakDigits = records.peakDayMinutes.coerceAtLeast(0).toString().padStart(digitCount, '0')
    val peakSubtitle = buildString {
        append(records.peakDayLabel)
        if (records.peakDayPlays > 0) {
            append(" · ")
            append(records.peakDayPlays)
            append(" треков")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF13141B))
            .border(0.8.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(22.dp))
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Личные рекорды",
                    style = MaterialTheme.typography.titleLarge,
                    color = YandexColors.TextPrimary
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.07f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = report.periodLabel,
                        color = YandexColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            // Recessed Mechanical 3D Split-Flap Scoreboard Window (zero scroll callbacks)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF08090D))
                    .border(0.9.dp, YandexColors.Yellow.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                    .clickable(enabled = canOpenPeakDay) {
                        records.peakDayDateIso?.let(onOpenDate)
                    }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(YandexColors.Yellow)
                        )
                        Text(
                            text = "ПИКОВЫЙ ДЕНЬ",
                            color = YandexColors.Yellow,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        )
                    }
                    if (canOpenPeakDay) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(YandexColors.Yellow.copy(alpha = 0.14f))
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "Открыть день ›",
                                color = YandexColors.Yellow,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        peakDigits.forEachIndexed { idx, ch ->
                            SplitFlapDigitTile(
                                targetDigit = ch,
                                triggered = hasPlayedFlip,
                                staggerDelayMs = idx * 80L
                            )
                        }
                        Text(
                            text = "МИН",
                            color = YandexColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp,
                            modifier = Modifier.padding(bottom = 6.dp, start = 2.dp)
                        )
                    }
                    Text(
                        text = peakSubtitle,
                        color = YandexColors.TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 6.dp, start = 8.dp)
                    )
                }
            }

            // Twin Unique Dated Record Modules: Марафон без пауз | Самый разный день
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Left module — МАРАФОН БЕЗ ПАУЗ
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0B0C11))
                        .border(0.8.dp, Color(0xFFFF8C2A).copy(alpha = 0.34f), RoundedCornerShape(14.dp))
                        .clickable(enabled = canOpenSessionDay) {
                            records.longestSessionDateIso?.let(onOpenDate)
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "МАРАФОН БЕЗ ПАУЗ",
                        color = Color(0xFFFF8C2A),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1
                    )
                    Text(
                        text = "${records.longestSessionMinutes} мин",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1
                    )
                    Text(
                        text = "${records.longestSessionTracks} треков подряд",
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (canOpenSessionDay) "${records.longestSessionDateLabel} · Открыть ›" else "самая долгая сессия",
                        color = if (canOpenSessionDay) Color(0xFFFF8C2A) else YandexColors.TextMuted,
                        fontSize = 10.sp,
                        fontWeight = if (canOpenSessionDay) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Right module — САМЫЙ РАЗНЫЙ ДЕНЬ
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0B0C11))
                        .border(0.8.dp, YandexColors.WaveCyan.copy(alpha = 0.32f), RoundedCornerShape(14.dp))
                        .clickable(enabled = canOpenDiverseDay) {
                            records.mostDiverseDayDateIso?.let(onOpenDate)
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "САМЫЙ РАЗНЫЙ ДЕНЬ",
                        color = YandexColors.WaveCyan,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.7.sp,
                        maxLines = 1
                    )
                    Text(
                        text = "${records.mostDiverseDayArtists} арт.",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1
                    )
                    Text(
                        text = records.mostDiverseDayLabel,
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (canOpenDiverseDay) "Открыть день ›" else "за период",
                        color = if (canOpenDiverseDay) YandexColors.WaveCyan else YandexColors.TextMuted,
                        fontSize = 10.sp,
                        fontWeight = if (canOpenDiverseDay) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }

            // Master Track Repeat Strip
            if (!records.bestSingleDayTrackTitle.isNullOrBlank() &&
                !records.bestSingleDayTrackArtist.isNullOrBlank() &&
                records.bestSingleDayTrackPlays >= 2
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0B0C11))
                        .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                        .clickable {
                            onOpenTrack(records.bestSingleDayTrackArtist, records.bestSingleDayTrackTitle)
                        }
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(
                        imageUrl = repeatCover,
                        fallbackTitle = records.bestSingleDayTrackArtist,
                        cornerRadius = 9.dp,
                        modifier = Modifier.size(46.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "РЕКОРД ЗА 1 ДЕНЬ",
                            color = YandexColors.Yellow.copy(alpha = 0.85f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp,
                            maxLines = 1
                        )
                        Text(
                            text = records.bestSingleDayTrackTitle,
                            color = YandexColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = records.bestSingleDayTrackArtist,
                            color = YandexColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(YandexColors.Yellow)
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "×${records.bestSingleDayTrackPlays}",
                            color = YandexColors.OnYellow,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                    }
                Text("›", color = YandexColors.Yellow, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private val TopHalfShape = GenericShape { size, _ ->
    addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height * 0.5f))
}

private val BottomHalfShape = GenericShape { size, _ ->
    addRect(androidx.compose.ui.geometry.Rect(0f, size.height * 0.5f, size.width, size.height))
}

private val TopFlapBrush = Brush.verticalGradient(listOf(Color(0xFF212432), Color(0xFF161822)))
private val BottomFlapBrush = Brush.verticalGradient(listOf(Color(0xFF12141C), Color(0xFF191C27)))

@Composable
private fun SplitFlapDigitTile(
    targetDigit: Char,
    triggered: Boolean,
    staggerDelayMs: Long
) {
    val targetInt = targetDigit.digitToIntOrNull() ?: 0
    val sequence = remember(targetDigit) {
        when {
            targetInt == 0 -> listOf('8', '9', '0')
            targetInt in 1..4 -> (1..targetInt).map { it.digitToChar() }
            else -> (1..4).map { step -> ((targetInt * step + 3) / 4).coerceAtMost(targetInt).digitToChar() }.distinct()
        }
    }
    var currentChar by remember(targetDigit) { mutableStateOf('0') }
    var nextChar by remember(targetDigit) { mutableStateOf('0') }
    var isFlipping by remember(targetDigit) { mutableStateOf(false) }
    val flipProgress = remember(targetDigit) { Animatable(0f) }

    LaunchedEffect(triggered, targetDigit) {
        if (!triggered) {
            currentChar = '0'
            nextChar = '0'
            isFlipping = false
            flipProgress.snapTo(0f)
            return@LaunchedEffect
        }
        currentChar = '0'
        nextChar = '0'
        isFlipping = false
        flipProgress.snapTo(0f)
        delay(staggerDelayMs)
        isFlipping = true
        for (stepChar in sequence) {
            nextChar = stepChar
            flipProgress.snapTo(0f)
            flipProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 125, easing = FastOutSlowInEasing)
            )
            currentChar = stepChar
            flipProgress.snapTo(0f)
        }
        isFlipping = false
    }

    val density = LocalDensity.current.density

    Box(
        modifier = Modifier
            .size(width = 38.dp, height = 52.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0B0C11))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
    ) {
        // Static Top Half (reveals nextChar as top flap folds down)
        FlapHalfFace(
            digit = if (isFlipping) nextChar else currentChar,
            isTop = true,
            modifier = Modifier
                .fillMaxSize()
                .clip(TopHalfShape)
        )

        // Static Bottom Half (shows currentChar until bottom flap lands)
        FlapHalfFace(
            digit = currentChar,
            isTop = false,
            modifier = Modifier
                .fillMaxSize()
                .clip(BottomHalfShape)
        )

        // Moving flaps mounted ONLY during the short flip burst; flipProgress.value read strictly in GPU layer/draw phase
        if (isFlipping) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = flipProgress.value
                        val show = p <= 0.5f
                        alpha = if (show) 1f else 0f
                        if (show) {
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                            rotationX = -p * 180f
                            cameraDistance = 12f * density
                        }
                    }
                    .clip(TopHalfShape)
                    .drawWithContent {
                        drawContent()
                        val p = flipProgress.value
                        if (p <= 0.5f) {
                            drawRect(Color.Black.copy(alpha = (p * 2f) * 0.56f))
                        }
                    }
            ) {
                FlapHalfFace(
                    digit = currentChar,
                    isTop = true,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = flipProgress.value
                        val show = p > 0.5f
                        alpha = if (show) 1f else 0f
                        if (show) {
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                            rotationX = (1f - p) * 180f
                            cameraDistance = 12f * density
                        }
                    }
                    .clip(BottomHalfShape)
                    .drawWithContent {
                        drawContent()
                        val p = flipProgress.value
                        if (p > 0.5f) {
                            drawRect(Color.White.copy(alpha = ((1f - p) * 2f) * 0.22f))
                        }
                    }
            ) {
                FlapHalfFace(
                    digit = nextChar,
                    isTop = false,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Crisp mechanical horizontal slit + tiny left/right hinge pins
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(1.2.dp)
                .background(Color.Black.copy(alpha = 0.85f))
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(width = 2.5.dp, height = 5.dp)
                .background(Color(0xFF474C5D), RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(width = 2.5.dp, height = 5.dp)
                .background(Color(0xFF474C5D), RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp))
        )
    }
}

@Composable
private fun FlapHalfFace(
    digit: Char,
    isTop: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(if (isTop) TopFlapBrush else BottomFlapBrush),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = digit.toString(),
            color = YandexColors.Yellow,
            fontSize = 27.sp,
            fontWeight = FontWeight.Black,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
        )
    }
}
