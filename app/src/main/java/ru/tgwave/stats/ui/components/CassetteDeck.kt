package ru.tgwave.stats.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ru.tgwave.stats.ui.audio.BeatFrame
import ru.tgwave.stats.ui.theme.YandexColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun CassetteDeckView(
    title: String,
    artist: String,
    metaSubtitle: String? = null,
    coverUrl: String?,
    directBitmap: Bitmap? = null,
    accentColor: Color = YandexColors.Yellow,
    secondaryColor: Color = YandexColors.WavePink,
    isPlaying: Boolean,
    progress: Float,
    positionLabel: String,
    durationLabel: String,
    beat: BeatFrame,
    compact: Boolean = false,
    onBitmapLoaded: ((ImageBitmap) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var leftAngleDeg by remember { mutableFloatStateOf(0f) }
    var rightAngleDeg by remember { mutableFloatStateOf(0f) }
    var tapePhase by remember { mutableFloatStateOf(0f) }
    var rollerAngleDeg by remember { mutableFloatStateOf(0f) }
    val latestProgress by rememberUpdatedState(progress)

    val lifecycleOwner = LocalLifecycleOwner.current
    var isStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> isStarted = true
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> isStarted = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isPlaying, isStarted) {
        if (!isPlaying || !isStarted) return@LaunchedEffect
        var lastMs = android.os.SystemClock.elapsedRealtime()
        while (true) {
            kotlinx.coroutines.delay(33L)
            val now = android.os.SystemClock.elapsedRealtime()
            val dt = ((now - lastMs) / 1000f).coerceIn(0f, 0.15f)
            lastMs = now
            val p = latestProgress.coerceIn(0f, 1f)
            // Physically consistent angular speed: smaller tape spool spins faster
            val leftSpeed = 54f + p * 52f
            val rightSpeed = 106f - p * 52f
            leftAngleDeg = (leftAngleDeg + dt * leftSpeed) % 360f
            rightAngleDeg = (rightAngleDeg + dt * rightSpeed) % 360f
            // Constant linear tape speed feeding left → right
            tapePhase = (tapePhase + dt * 0.85f) % 1f
            rollerAngleDeg = (rollerAngleDeg + dt * 210f) % 360f
        }
    }

    val clampedProgress = progress.coerceIn(0f, 1f)
    val shellBorderAlpha = if (isPlaying) 0.22f + beat.kick * 0.28f else 0.16f
    val shellShape = RoundedCornerShape(22.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shellShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF282B36),
                        Color(0xFF191B23),
                        Color(0xFF121319),
                        Color(0xFF0E0F14)
                    )
                )
            )
            .border(1.dp, accentColor.copy(alpha = shellBorderAlpha), shellShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        // Anodized shell detailing: brushed lines, recessed bevel, top specular edge, 4 Phillips screws & side grip notches
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // Fine horizontal brushed-metal texture
            val brushStep = 4.dp.toPx()
            var yLine = brushStep
            while (yLine < h) {
                drawLine(
                    color = Color.White.copy(alpha = 0.015f),
                    start = Offset(0f, yLine),
                    end = Offset(w, yLine),
                    strokeWidth = 0.8f
                )
                yLine += brushStep
            }

            // Subtle top specular bevel
            drawLine(
                brush = Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.10f),
                        Color.Transparent
                    )
                ),
                start = Offset(18.dp.toPx(), 1.dp.toPx()),
                end = Offset(w - 18.dp.toPx(), 1.dp.toPx()),
                strokeWidth = 1.dp.toPx()
            )

            // Recessed inner bezel frame
            drawRoundRect(
                color = Color.White.copy(alpha = 0.06f),
                topLeft = Offset(5.dp.toPx(), 5.dp.toPx()),
                size = Size(w - 10.dp.toPx(), h - 10.dp.toPx()),
                cornerRadius = CornerRadius(17.dp.toPx(), 17.dp.toPx()),
                style = Stroke(width = 0.7.dp.toPx())
            )

            // Subtle side grip notches
            val notchH = 2.dp.toPx()
            val notchW = 3.5.dp.toPx()
            for (i in 0..3) {
                val ny = h * 0.40f + i * 7.dp.toPx()
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.55f),
                    topLeft = Offset(0f, ny),
                    size = Size(notchW, notchH),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.55f),
                    topLeft = Offset(w - notchW, ny),
                    size = Size(notchW, notchH),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
            }

            // 4 corner Phillips screws
            val screwR = 3.1.dp.toPx()
            val inset = 9.5.dp.toPx()
            drawCassetteScrew(Offset(inset, inset), screwR, 18f)
            drawCassetteScrew(Offset(w - inset, inset), screwR, -28f)
            drawCassetteScrew(Offset(inset, h - inset), screwR, 42f)
            drawCassetteScrew(Offset(w - inset, h - inset), screwR, -12f)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 15.dp, vertical = if (compact) 12.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 11.dp)
        ) {
            // Printed cassette sticker label with blurred cover & crisp mini art
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0D0E12))
                    .border(0.8.dp, Color.White.copy(alpha = 0.13f), RoundedCornerShape(14.dp))
            ) {
                ArtworkImage(
                    imageUrl = coverUrl,
                    directBitmap = directBitmap,
                    fallbackTitle = artist,
                    cornerRadius = 0.dp,
                    onBitmapLoaded = onBitmapLoaded,
                    modifier = Modifier
                        .matchParentSize()
                        .blur(18.dp)
                        .alpha(0.38f)
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xDC0C0D12), Color(0xA6101118))
                            )
                        )
                )
                // Fine horizontal vintage label rule lines
                Canvas(modifier = Modifier.matchParentSize()) {
                    val ruleColor = Color.White.copy(alpha = 0.055f)
                    drawLine(
                        color = ruleColor,
                        start = Offset(0f, size.height * 0.36f),
                        end = Offset(size.width, size.height * 0.36f),
                        strokeWidth = 0.6.dp.toPx()
                    )
                    drawLine(
                        color = ruleColor,
                        start = Offset(0f, size.height * 0.72f),
                        end = Offset(size.width, size.height * 0.72f),
                        strokeWidth = 0.6.dp.toPx()
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    // Signature hi-fi top stripe on cassette label
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .background(Brush.horizontalGradient(listOf(accentColor, secondaryColor)))
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ArtworkImage(
                            imageUrl = coverUrl,
                            directBitmap = directBitmap,
                            fallbackTitle = artist,
                            cornerRadius = 8.dp,
                            expandable = true,
                            expandTitle = title,
                            expandSubtitle = artist,
                            modifier = Modifier
                                .size(if (compact) 42.dp else 48.dp)
                                .border(0.6.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "SIDE A · C-90",
                                    color = Color.White.copy(alpha = 0.66f),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.15.sp
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(accentColor.copy(alpha = 0.22f))
                                        .border(0.6.dp, accentColor.copy(alpha = 0.42f), RoundedCornerShape(50))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = if (beat.isLiveAudioFft) "LIVE FFT" else "${beat.effectiveBpm} BPM",
                                        color = accentColor,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = if (compact) 14.sp else 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val artistMeta = if (!metaSubtitle.isNullOrBlank()) {
                                "$artist · $metaSubtitle"
                            } else {
                                artist
                            }
                            Text(
                                text = artistMeta,
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Deep smoked-glass tape transport window with rotating oxide packs, live moving tape ribbon & mechanical spoked reels
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 82.dp else 96.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF050508))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    if (w <= 0f || h <= 0f) return@Canvas

                    val cy = h * 0.45f
                    val leftCenter = Offset(w * 0.25f, cy)
                    val rightCenter = Offset(w * 0.75f, cy)

                    val hubRadius = h * 0.21f
                    val minTapeR = hubRadius * 1.18f
                    val maxTapeR = h * 0.40f

                    // Left reel empties as progress advances; right reel fills
                    val leftTapeR = maxTapeR - (maxTapeR - minTapeR) * clampedProgress
                    val rightTapeR = minTapeR + (maxTapeR - minTapeR) * clampedProgress

                    // Subtle recessed dark-metallic backplate behind spools
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color(0xFF090A0F),
                                Color(0xFF0E0F16),
                                Color(0xFF07070A)
                            )
                        )
                    )

                    // Lower machined-steel guide rollers
                    val rollerY = h * 0.79f
                    val rollerR = h * 0.068f
                    val leftRollerCenter = Offset(w * 0.125f, rollerY)
                    val rightRollerCenter = Offset(w * 0.875f, rollerY)

                    // Visible moving magnetic tape ribbon routed left spool -> left roller -> head bridge -> right roller -> right spool
                    val tapePath = Path().apply {
                        moveTo(leftCenter.x - leftTapeR * 0.82f, leftCenter.y + leftTapeR * 0.56f)
                        lineTo(leftRollerCenter.x - rollerR * 0.72f, leftRollerCenter.y + rollerR * 0.45f)
                        lineTo(leftRollerCenter.x + rollerR * 0.15f, h * 0.865f)
                        lineTo(rightRollerCenter.x - rollerR * 0.15f, h * 0.865f)
                        lineTo(rightRollerCenter.x + rollerR * 0.72f, rightRollerCenter.y + rollerR * 0.45f)
                        lineTo(rightCenter.x + rightTapeR * 0.82f, rightCenter.y + rightTapeR * 0.56f)
                    }

                    // Oxide ribbon body
                    drawPath(
                        path = tapePath,
                        color = Color(0xFF4B342B),
                        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                    // Static specular edge sheen along magnetic ribbon
                    drawPath(
                        path = tapePath,
                        color = Color(0xFF9C7662).copy(alpha = if (isPlaying) 0.60f else 0.34f),
                        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                    )
                    // Animated running gloss dashes along the tape path so tape visibly travels left -> right
                    val dashLen = 8.dp.toPx()
                    val dashGap = 11.dp.toPx()
                    val dashOffset = -tapePhase * (dashLen + dashGap) * 2f
                    drawPath(
                        path = tapePath,
                        color = if (isPlaying) {
                            Color.White.copy(alpha = (0.30f + beat.kick * 0.25f).coerceIn(0f, 0.58f))
                        } else {
                            Color.White.copy(alpha = 0.10f)
                        },
                        style = Stroke(
                            width = 1.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(
                                intervals = floatArrayOf(dashLen, dashGap),
                                phase = dashOffset
                            )
                        )
                    )
                    // Subtle beat-reactive accent reflection on taut lower tape span
                    val spanAlpha = if (isPlaying) (0.20f + beat.kick * 0.34f + beat.snare * 0.16f).coerceIn(0f, 0.75f) else 0.14f
                    drawLine(
                        color = accentColor.copy(alpha = spanAlpha),
                        start = Offset(leftRollerCenter.x + rollerR * 0.15f, h * 0.865f),
                        end = Offset(rightRollerCenter.x - rollerR * 0.15f, h * 0.865f),
                        strokeWidth = 1.3.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // Draw guide rollers with rotating index ticks
                    drawGuideRoller(leftRollerCenter, rollerR, rollerAngleDeg)
                    drawGuideRoller(rightRollerCenter, rollerR, rollerAngleDeg)

                    // Subtle metallic pressure-pad / head bridge in the lower center
                    val padW = w * 0.11f
                    val padH = 5.dp.toPx()
                    drawRoundRect(
                        color = Color(0xFF282B36),
                        topLeft = Offset(w * 0.5f - padW * 0.5f, h * 0.865f - padH - 1.dp.toPx()),
                        size = Size(padW, padH),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                    )
                    drawLine(
                        color = Color(0xFFD2A45E).copy(alpha = 0.78f),
                        start = Offset(w * 0.5f - padW * 0.35f, h * 0.865f - 1.2.dp.toPx()),
                        end = Offset(w * 0.5f + padW * 0.35f, h * 0.865f - 1.2.dp.toPx()),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // Soft beat-reactive radial halo behind spinning reels
                    if (isPlaying && beat.kick > 0.04f) {
                        val haloR = hubRadius * (1.35f + beat.kick * 0.32f)
                        val haloAlpha = (beat.kick * 0.28f).coerceIn(0f, 0.36f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(accentColor.copy(alpha = haloAlpha), Color.Transparent),
                                center = leftCenter,
                                radius = haloR
                            ),
                            radius = haloR,
                            center = leftCenter
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(secondaryColor.copy(alpha = haloAlpha), Color.Transparent),
                                center = rightCenter,
                                radius = haloR
                            ),
                            radius = haloR,
                            center = rightCenter
                        )
                    }

                    // Rotating magnetic oxide tape packs
                    drawTapePack(leftCenter, leftTapeR, hubRadius, leftAngleDeg)
                    drawTapePack(rightCenter, rightTapeR, hubRadius, rightAngleDeg)

                    // Center recessed calibration scale window + progress needle
                    val bridgeStartX = w * 0.405f
                    val bridgeEndX = w * 0.595f
                    val bridgeTopY = h * 0.22f
                    val bridgeH = h * 0.46f
                    drawRoundRect(
                        color = Color(0xFF0C0D13),
                        topLeft = Offset(bridgeStartX, bridgeTopY),
                        size = Size(bridgeEndX - bridgeStartX, bridgeH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.09f),
                        topLeft = Offset(bridgeStartX, bridgeTopY),
                        size = Size(bridgeEndX - bridgeStartX, bridgeH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        style = Stroke(width = 0.7.dp.toPx())
                    )
                    for (tick in 0..8) {
                        val tx = bridgeStartX + 6.dp.toPx() + ((bridgeEndX - bridgeStartX - 12.dp.toPx()) * (tick / 8f))
                        val isMajor = tick % 4 == 0
                        val tickH = if (isMajor) bridgeH * 0.44f else bridgeH * 0.24f
                        drawLine(
                            color = Color.White.copy(alpha = if (isMajor) 0.48f else 0.20f),
                            start = Offset(tx, bridgeTopY + bridgeH * 0.5f - tickH * 0.5f),
                            end = Offset(tx, bridgeTopY + bridgeH * 0.5f + tickH * 0.5f),
                            strokeWidth = if (isMajor) 1.2.dp.toPx() else 0.9.dp.toPx()
                        )
                    }
                    // Thin glowing progress pointer across the scale
                    val ptrX = bridgeStartX + 6.dp.toPx() + (bridgeEndX - bridgeStartX - 12.dp.toPx()) * clampedProgress
                    drawLine(
                        color = accentColor.copy(alpha = 0.95f),
                        start = Offset(ptrX, bridgeTopY + 3.dp.toPx()),
                        end = Offset(ptrX, bridgeTopY + bridgeH - 3.dp.toPx()),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // Dual mechanical spoked reels rotating proportionally to spool load
                    drawMechanicalReel(leftCenter, hubRadius, leftAngleDeg, accentColor)
                    drawMechanicalReel(rightCenter, hubRadius, rightAngleDeg, accentColor)

                    // Top inner recess shadow
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
                            startY = 0f,
                            endY = h * 0.22f
                        )
                    )

                    // Diagonal smoked-glass specular reflection
                    val sheenPath = Path().apply {
                        moveTo(w * 0.08f, 0f)
                        lineTo(w * 0.24f, 0f)
                        lineTo(w * 0.14f, h)
                        lineTo(0f, h)
                        close()
                    }
                    drawPath(sheenPath, color = Color.White.copy(alpha = 0.045f))
                    val sheenPath2 = Path().apply {
                        moveTo(w * 0.62f, 0f)
                        lineTo(w * 0.69f, 0f)
                        lineTo(w * 0.59f, h)
                        lineTo(w * 0.52f, h)
                        close()
                    }
                    drawPath(sheenPath2, color = Color.White.copy(alpha = 0.028f))
                }
            }

            // Recessed chamfered head-bay sill + alignment pin dots + 16-band LED VU meter + digital tape counter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0xFF090A0E))
                    .border(0.7.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(11.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Left alignment pin recess
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E2029))
                        .border(0.6.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                )

                // Segmented Stereo LED VU meter driven by BeatFrame bands & peak caps
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(18.dp)
                ) {
                    val cols = 16
                    val rows = 6
                    val colGap = 3.dp.toPx()
                    val rowGap = 1.6.dp.toPx()
                    val segW = ((size.width - colGap * (cols - 1)) / cols.toFloat()).coerceAtLeast(2f)
                    val segH = ((size.height - rowGap * (rows - 1)) / rows.toFloat()).coerceAtLeast(1.5f)
                    val segRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                    val unlitColor = Color.White.copy(alpha = 0.07f)

                    for (c in 0 until cols) {
                        val pos = (c / (cols - 1).toFloat()) * 11f
                        val i0 = pos.toInt().coerceIn(0, 11)
                        val i1 = (i0 + 1).coerceAtMost(11)
                        val frac = pos - i0
                        val b0 = beat.bands.getOrElse(i0) { 0f }
                        val b1 = beat.bands.getOrElse(i1) { 0f }
                        val level = (b0 + (b1 - b0) * frac).coerceIn(0f, 1f)

                        val p0 = beat.peaks.getOrElse(i0) { level }
                        val p1 = beat.peaks.getOrElse(i1) { level }
                        val peakLevel = (p0 + (p1 - p0) * frac).coerceIn(level, 1f)

                        val litCount = if (isPlaying && level > 0.04f) {
                            (level * rows.toFloat() + 0.35f).toInt().coerceIn(1, rows)
                        } else {
                            0
                        }
                        val peakSeg = if (isPlaying && peakLevel > 0.06f) {
                            (peakLevel * (rows - 0.01f)).toInt().coerceIn(0, rows - 1)
                        } else {
                            -1
                        }

                        val x = c * (segW + colGap)
                        for (seg in 0 until rows) {
                            val y = size.height - (seg + 1) * segH - seg * rowGap
                            val segColor = when {
                                seg == rows - 1 -> YandexColors.WavePink
                                seg == rows - 2 -> YandexColors.Yellow
                                else -> accentColor
                            }
                            val fillColor = when {
                                seg < litCount -> segColor
                                seg == peakSeg -> segColor.copy(alpha = 0.92f)
                                else -> unlitColor
                            }
                            drawRoundRect(
                                color = fillColor,
                                topLeft = Offset(x, y),
                                size = Size(segW, segH),
                                cornerRadius = segRadius
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (isPlaying) YandexColors.WaveEmerald else YandexColors.Yellow.copy(alpha = 0.7f))
                    )
                    Text(
                        text = "$positionLabel / $durationLabel",
                        color = YandexColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                    )
                }

                // Right alignment pin recess
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E2029))
                        .border(0.6.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                )
            }
        }
    }
}

private fun DrawScope.drawCassetteScrew(
    center: Offset,
    radius: Float,
    angleDeg: Float
) {
    drawCircle(
        color = Color(0xFF060609),
        radius = radius * 1.25f,
        center = center
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF7B8092), Color(0xFF393C49), Color(0xFF22242D)),
            center = Offset(center.x - radius * 0.25f, center.y - radius * 0.25f),
            radius = radius * 1.3f
        ),
        radius = radius,
        center = center
    )
    rotate(degrees = angleDeg, pivot = center) {
        val arm = radius * 0.58f
        drawLine(
            color = Color(0xFF14151B),
            start = Offset(center.x - arm, center.y),
            end = Offset(center.x + arm, center.y),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color(0xFF14151B),
            start = Offset(center.x, center.y - arm),
            end = Offset(center.x, center.y + arm),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawGuideRoller(
    center: Offset,
    radius: Float,
    angleDeg: Float
) {
    drawCircle(
        color = Color(0xFF050508),
        radius = radius * 1.18f,
        center = center
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFC6CBD8), Color(0xFF6E7382), Color(0xFF363945)),
            center = Offset(center.x - radius * 0.28f, center.y - radius * 0.28f),
            radius = radius * 1.35f
        ),
        radius = radius,
        center = center
    )
    val rad = angleDeg * (PI / 180.0)
    val markR = radius * 0.58f
    drawCircle(
        color = Color(0xFF1A1B22),
        radius = radius * 0.20f,
        center = Offset(center.x + cos(rad).toFloat() * markR, center.y + sin(rad).toFloat() * markR)
    )
    drawCircle(
        color = Color(0xFF191A22),
        radius = radius * 0.28f,
        center = center
    )
}

private fun DrawScope.drawTapePack(
    center: Offset,
    outerRadius: Float,
    hubRadius: Float,
    angleDeg: Float
) {
    // Rich magnetic oxide pack with radial depth
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF1B1310),
                Color(0xFF3C271F),
                Color(0xFF281A15),
                Color(0xFF473026)
            ),
            center = center,
            radius = outerRadius
        ),
        radius = outerRadius,
        center = center
    )

    // Subtle concentric wound-tape micro-rings
    val ringSpan = (outerRadius - hubRadius).coerceAtLeast(1f)
    for (i in 1..4) {
        val rr = hubRadius + ringSpan * (i / 4.3f)
        drawCircle(
            color = if (i % 2 == 0) Color.White.copy(alpha = 0.055f) else Color.Black.copy(alpha = 0.20f),
            radius = rr,
            center = center,
            style = Stroke(width = 0.8.dp.toPx())
        )
    }

    // Rotating specular sheen arcs locked to angleDeg so the wound tape pack visibly spins
    val ringClip = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(center = center, radius = outerRadius))
    }
    clipPath(ringClip) {
        rotate(degrees = angleDeg, pivot = center) {
            val midR = (outerRadius + hubRadius) * 0.5f
            val bandStroke = (outerRadius - hubRadius) * 0.88f
            for (arcIdx in 0 until 2) {
                val startDeg = arcIdx * 180f + 16f
                drawArc(
                    color = Color(0xFFD99A73).copy(alpha = 0.14f),
                    startAngle = startDeg,
                    sweepAngle = 52f,
                    useCenter = false,
                    topLeft = Offset(center.x - midR, center.y - midR),
                    size = Size(midR * 2f, midR * 2f),
                    style = Stroke(width = bandStroke)
                )
                drawArc(
                    color = Color.Black.copy(alpha = 0.22f),
                    startAngle = startDeg + 88f,
                    sweepAngle = 44f,
                    useCenter = false,
                    topLeft = Offset(center.x - midR, center.y - midR),
                    size = Size(midR * 2f, midR * 2f),
                    style = Stroke(width = bandStroke)
                )
            }
            // Faint wound seam marker rotating with the spool
            val rad = 0.0
            val sx = cos(rad).toFloat()
            val sy = sin(rad).toFloat()
            drawLine(
                color = Color.White.copy(alpha = 0.14f),
                start = Offset(center.x + sx * (hubRadius * 1.04f), center.y + sy * (hubRadius * 1.04f)),
                end = Offset(center.x + sx * (outerRadius * 0.96f), center.y + sy * (outerRadius * 0.96f)),
                strokeWidth = 1.dp.toPx()
            )
        }
    }

    // Crisp outer oxide edge highlight
    drawCircle(
        color = Color(0xFFA07A65).copy(alpha = 0.30f),
        radius = outerRadius,
        center = center,
        style = Stroke(width = 0.9.dp.toPx())
    )
}

private fun DrawScope.drawMechanicalReel(
    center: Offset,
    hubRadius: Float,
    angleDeg: Float,
    accentColor: Color
) {
    // Ivory/metallic outer flange with bevel ring
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFECEFF6), Color(0xFFD0D5E2), Color(0xFFB5BBCB)),
            center = Offset(center.x - hubRadius * 0.22f, center.y - hubRadius * 0.22f),
            radius = hubRadius * 1.25f
        ),
        radius = hubRadius,
        center = center
    )
    drawCircle(
        color = Color.Black.copy(alpha = 0.25f),
        radius = hubRadius,
        center = center,
        style = Stroke(width = 0.8.dp.toPx())
    )

    // 3 rotating studio-style translucent spoke cutouts
    rotate(degrees = angleDeg, pivot = center) {
        val cutoutR = hubRadius * 0.84f
        val cutoutStroke = hubRadius * 0.22f
        for (i in 0 until 3) {
            drawArc(
                color = Color(0xFF171820).copy(alpha = 0.85f),
                startAngle = i * 120f + 12f,
                sweepAngle = 62f,
                useCenter = false,
                topLeft = Offset(center.x - cutoutR, center.y - cutoutR),
                size = Size(cutoutR * 2f, cutoutR * 2f),
                style = Stroke(width = cutoutStroke, cap = StrokeCap.Round)
            )
        }
    }

    // Inner dark socket
    drawCircle(
        color = Color(0xFF0A0A0E),
        radius = hubRadius * 0.68f,
        center = center
    )

    // 6 crisp drive teeth around inner spindle
    val toothInner = hubRadius * 0.34f
    val toothOuter = hubRadius * 0.66f
    for (t in 0 until 6) {
        val rad = (angleDeg + t * 60f) * (PI / 180.0)
        val dx = cos(rad).toFloat()
        val dy = sin(rad).toFloat()
        drawLine(
            color = if (t % 2 == 0) accentColor else Color.White.copy(alpha = 0.90f),
            start = Offset(center.x + dx * toothInner, center.y + dy * toothInner),
            end = Offset(center.x + dx * toothOuter, center.y + dy * toothOuter),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }

    // Brushed center capstan hub
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF3E4250), Color(0xFF1A1C23)),
            center = Offset(center.x - hubRadius * 0.08f, center.y - hubRadius * 0.08f),
            radius = hubRadius * 0.40f
        ),
        radius = hubRadius * 0.34f,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.22f),
        radius = hubRadius * 0.34f,
        center = center,
        style = Stroke(width = 0.7.dp.toPx())
    )
}
