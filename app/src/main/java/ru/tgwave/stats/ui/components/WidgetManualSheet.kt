package ru.tgwave.stats.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.tgwave.stats.data.StatsRepository
import ru.tgwave.stats.data.WidgetSnapshot
import ru.tgwave.stats.ui.theme.YandexColors
import ru.tgwave.stats.widget.VolnaGadgetRenderer
import ru.tgwave.stats.widget.WidgetAppearanceConfig
import ru.tgwave.stats.widget.WidgetKeyStyle
import ru.tgwave.stats.widget.WidgetPortalConfig
import ru.tgwave.stats.widget.WidgetTheme
import ru.tgwave.stats.widget.WidgetTxtLayout
import ru.tgwave.stats.widget.WidgetWearStage

private enum class WidgetGuideZone(val label: String, val hint: String) {
    CASSETTE(
        label = "Кассета",
        hint = "Откидывается в 3D на паузе, выезжает по Eject и переворачивается на сторону B. Скин выпадает случайно для каждой песни."
    ),
    SIDE_AB(
        label = "A / B",
        hint = "Переключатель переворачивает кассету на сторону B со статистикой по артисту."
    ),
    LYRICS(
        label = "Текст",
        hint = "Кнопка сразу открывает текст песни, которая сейчас играет."
    ),
    WHEEL(
        label = "Крутилка",
        hint = "Колёсико на правом краю открывает эти настройки прямо с рабочего стола."
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WidgetManualSheet(
    config: WidgetAppearanceConfig,
    portalConfig: WidgetPortalConfig = WidgetPortalConfig(),
    monthMinutes: Int,
    onUpdateConfig: (WidgetAppearanceConfig) -> Unit,
    onUpdatePortalConfig: (WidgetPortalConfig) -> Unit = {},
    onActivateLivePortal: () -> Unit = {},
    onPickPortalBg: () -> Unit = {},
    onClearPortalBg: () -> Unit = {},
    onPinDeckWidget: () -> Unit,
    onPinMiniWidget: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activeZone by remember { mutableStateOf(WidgetGuideZone.CASSETTE) }
    val previewSideB = activeZone == WidgetGuideZone.SIDE_AB

    LaunchedEffect(config, monthMinutes, previewSideB) {
        previewBitmap = withContext(Dispatchers.IO) {
            val baseSnap = runCatching {
                StatsRepository.getInstance(context).loadWidgetSnapshot()
            }.getOrNull() ?: WidgetSnapshot(
                todayMinutes = 48,
                todayPlays = 9,
                currentStreakDays = 7,
                isLive = true,
                isPlaying = true,
                trackTitle = "На крыше",
                trackArtist = "Partsvaniya",
                sourceLabel = "ЯМ",
                sourcePackage = null,
                coverUrl = null,
                coverBitmap = null,
                durationMs = 210_000L,
                monthMinutes = monthMinutes,
                monthKey = "2026-12",
                artistRank = 2,
                artistTotalMinutes = 374,
                artistPlays = 142,
                artistGenre = "инди-поп"
            )
            val snap = baseSnap.copy(
                isLive = true,
                isPlaying = true,
                monthMinutes = monthMinutes,
                trackTitle = baseSnap.trackTitle?.takeIf { it.isNotBlank() } ?: "На крыше",
                trackArtist = baseSnap.trackArtist?.takeIf { it.isNotBlank() } ?: "Partsvaniya"
            )
            val cover = snap.coverBitmap?.takeIf { !it.isRecycled }
                ?: snap.coverUrl?.takeIf { it.isNotBlank() }?.let { loadCachedBitmapSync(context.cacheDir, it) }
            VolnaGadgetRenderer.renderDeck4x2(
                context = context,
                snapshot = snap,
                rawCover = cover,
                config = config,
                sideB = previewSideB,
                ejected = false,
                scale = 3.0f
            )
        }
    }

    val activeWear = WidgetWearStage.fromMonthMinutes(monthMinutes)
    val hPart = monthMinutes / 60
    val mPart = monthMinutes % 60
    val monthText = if (hPart > 0) "$hPart ч $mPart м" else "$mPart м"
    val lineCol = Color.White.copy(alpha = 0.06f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(YandexColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Simple native top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(YandexColors.Surface)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.Back,
                        contentDescription = "Назад",
                        tint = YandexColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Виджет",
                        color = YandexColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Волна · 4×2 и 2×2",
                        color = YandexColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Live preview + interactive guide chips
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(YandexColors.Surface)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Превью 4×2",
                            color = YandexColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable {
                                    activeZone = if (previewSideB) WidgetGuideZone.CASSETTE else WidgetGuideZone.SIDE_AB
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (previewSideB) "Сторона B" else "Сторона A",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = YandexColors.Yellow
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(2.18f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF0A0B0F)),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = previewBitmap
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Превью виджета Волна",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize().padding(6.dp)
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WidgetGuideZone.entries.forEach { zone ->
                            val selected = activeZone == zone
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) YandexColors.Yellow else Color.White.copy(alpha = 0.06f))
                                    .border(
                                        0.8.dp,
                                        if (selected) YandexColors.Yellow else Color.White.copy(alpha = 0.12f),
                                        RoundedCornerShape(50)
                                    )
                                    .clickable { activeZone = zone }
                                    .padding(horizontal = 11.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = zone.label,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) YandexColors.OnYellow else YandexColors.TextPrimary
                                )
                            }
                        }
                    }

                    Text(
                        text = activeZone.hint,
                        color = YandexColors.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }

                // Compact appearance card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(YandexColors.Surface)
                ) {
                    SettingRow(label = "Корпус") {
                        WidgetTheme.entries.forEach { t ->
                            val swatch = when (t) {
                                WidgetTheme.BRAUN -> Color(0xFFD8D4CA)
                                WidgetTheme.TITAN -> Color(0xFF2C303A)
                                WidgetTheme.SONY -> Color(0xFF2C5B8E)
                            }
                            OptionPill(
                                label = t.label,
                                selected = config.theme == t,
                                swatchColor = swatch,
                                onClick = { onUpdateConfig(config.copy(theme = t)) }
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.6.dp, color = lineCol)
                    SettingRow(label = "Кнопки") {
                        WidgetKeyStyle.entries.forEach { k ->
                            OptionPill(
                                label = k.label,
                                selected = config.keyStyle == k,
                                onClick = { onUpdateConfig(config.copy(keyStyle = k)) }
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.6.dp, color = lineCol)
                    SettingRow(label = "Кнопка текста") {
                        WidgetTxtLayout.entries.forEach { l ->
                            OptionPill(
                                label = l.label,
                                selected = config.txtLayout == l,
                                onClick = { onUpdateConfig(config.copy(txtLayout = l)) }
                            )
                        }
                    }
                }

                // Read-only monthly wear card (no click handlers)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(YandexColors.Surface)
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Износ за месяц",
                            color = YandexColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "$monthText · ${activeWear.label}",
                            color = YandexColors.Yellow,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WidgetWearStage.entries.forEach { st ->
                            val isCur = st == activeWear
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isCur) YandexColors.YellowSoft else Color.White.copy(alpha = 0.04f))
                                    .border(
                                        0.8.dp,
                                        if (isCur) YandexColors.Yellow else Color.White.copy(alpha = 0.08f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .padding(horizontal = 7.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = st.rangeLabel,
                                    color = if (isCur) YandexColors.Yellow.copy(alpha = 0.85f) else YandexColors.TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                                Text(
                                    text = st.label,
                                    color = if (isCur) YandexColors.Yellow else YandexColors.TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Text(
                        text = "Корпус стирается сам от часов прослушивания за месяц. Первого числа снова чистый.",
                        color = YandexColors.TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }

                // Primary placement card: real grid-pinned 4x2 & 2x2 widgets with 3D tap choreography
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(YandexColors.Surface)
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Поставить на рабочий стол",
                            color = YandexColors.TextPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Живёт в сетке на своей странице и уезжает при свайпе как обычный виджет — с 3D-анимациями крышки, переворота A/B, Eject и вращением катушек.",
                            color = YandexColors.TextSecondary,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }

                    Button(
                        onClick = onPinDeckWidget,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = YandexColors.Yellow,
                            contentColor = YandexColors.OnYellow
                        ),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Поставить виджет 4×2", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    }

                    OutlinedButton(
                        onClick = onPinMiniWidget,
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Поставить мини 2×2", color = YandexColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingRow(
    label: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            color = YandexColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun OptionPill(
    label: String,
    selected: Boolean,
    swatchColor: Color? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) YandexColors.Yellow else Color.White.copy(alpha = 0.06f))
            .border(
                0.8.dp,
                if (selected) YandexColors.Yellow else Color.White.copy(alpha = 0.14f),
                RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (swatchColor != null) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(
                        0.7.dp,
                        if (selected) YandexColors.OnYellow.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.28f),
                        CircleShape
                    )
            )
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) YandexColors.OnYellow else YandexColors.TextPrimary,
            maxLines = 1
        )
    }
}
