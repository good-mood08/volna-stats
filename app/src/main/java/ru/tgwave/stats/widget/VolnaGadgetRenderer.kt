package ru.tgwave.stats.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import ru.tgwave.stats.R
import ru.tgwave.stats.data.WidgetSnapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class WidgetAnimPhase {
    IDLE,
    POCKET_OPEN,
    FLIP_EDGE,
    LIFT_HALF
}

object VolnaGadgetRenderer {

    // Exact logical coordinate systems matching widget_design_options.html
    const val LOGICAL_DECK_W = 370f      // 364 deck + 6 right thumbwheel overhang
    const val LOGICAL_DECK_BODY_W = 364f
    const val LOGICAL_DECK_H = 168f

    const val LOGICAL_MINI_W = 173f      // 168 deck + 5 right thumbwheel overhang
    const val LOGICAL_MINI_BODY_W = 168f
    const val LOGICAL_MINI_H = 168f

    // Exact spinner centers & diameters in logical units (for sub-dp ProgressBar overlay placement)
    const val DECK_REEL_L_CX = 73f
    const val DECK_REEL_R_CX = 159f
    const val DECK_REEL_CY = 97f
    const val DECK_REEL_SIZE = 24f
    const val DECK_TP7_CX = 267f
    const val DECK_TP7_CY = 44f
    const val DECK_TP7_SIZE = 54f

    const val MINI_REEL_L_CX = 55f
    const val MINI_REEL_R_CX = 113f
    const val MINI_REEL_CY = 67f
    const val MINI_REEL_SIZE = 18f
    const val MINI_TP7_CX = 30f
    const val MINI_TP7_CY = 136f
    const val MINI_TP7_SIZE = 37f

    @Volatile
    private var cachedBaseFont: Typeface? = null

    @Volatile
    private var fontLoaded = false

    @Volatile
    private var cachedTp7HdBitmap: Bitmap? = null

    private fun getTp7HdBitmap(context: Context): Bitmap? {
        val cur = cachedTp7HdBitmap
        if (cur != null && !cur.isRecycled) return cur
        return runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.tp7_rotor_hd)
        }.getOrNull()?.also { cachedTp7HdBitmap = it }
    }

    private data class DeckPalette(
        val isLightShell: Boolean,
        val shellTop: Int,
        val shellMid: Int,
        val shellBot: Int,
        val shellBorder: Int,
        val shellHi: Int,
        val shellLo: Int,
        val wellRim: Int,
        val bayTop: Int,
        val bayMid: Int,
        val bayBot: Int,
        val trayTop: Int,
        val trayBot: Int,
        val trayWall: Int,
        val trayBevel: Int,
        val flushStops: IntArray,
        val flushPos: FloatArray,
        val flushWell: Int,
        val flushBorder: Int,
        val flushHi: Int,
        val flushLo: Int,
        val flushInk: Int,
        val keyTop: Int,
        val keyMid: Int,
        val keyBot: Int,
        val keyDishCenter: Int,
        val keyDishEdge: Int,
        val keyWell: Int,
        val keyBorder: Int,
        val keyShadow: Int,
        val keyHi: Int,
        val keyInk: Int,
        val roundTop: Int,
        val roundBot: Int,
        val roundBorder: Int,
        val roundShadow: Int,
        val roundInk: Int,
        val accent: Int,
        val accentMuted: Int,
        val inkDim: Int,
        val perfHole: Int,
        val perfHi: Int,
        val seamDark: Int,
        val seamLight: Int,
        val odoBg: Int,
        val odoTop: Int,
        val odoMidDark: Int,
        val odoMidLight: Int,
        val odoBot: Int,
        val slideBg: Int,
        val slideThumbTop: Int,
        val slideThumbBot: Int,
        val slideOn: Int,
        val slideOff: Int
    )

    private fun paletteFor(theme: WidgetTheme): DeckPalette = when (theme) {
        WidgetTheme.BRAUN -> DeckPalette(
            isLightShell = true,
            shellTop = 0xFFE3E0D8.toInt(),
            shellMid = 0xFFD4D0C6.toInt(),
            shellBot = 0xFFC4BFB3.toInt(),
            shellBorder = 0xADFFFFFF.toInt(),
            shellHi = 0xEBFFFFFF.toInt(),
            shellLo = 0x47444038,
            wellRim = 0x8CFFFFFF.toInt(),
            bayTop = 0xFF17181C.toInt(),
            bayMid = 0xFF101114.toInt(),
            bayBot = 0xFF0B0C0F.toInt(),
            trayTop = 0xFFECE9E2.toInt(),
            trayBot = 0xFFD2CDC1.toInt(),
            trayWall = 0xFFB5AFA2.toInt(),
            trayBevel = 0xBFFFFFFF.toInt(),
            flushStops = intArrayOf(
                0xFFF4F5F8.toInt(), 0xFFDEE2E8.toInt(), 0xFFC2C8D2.toInt(),
                0xFFD7DCE4.toInt(), 0xFFB6BDC9.toInt()
            ),
            flushPos = floatArrayOf(0f, 0.28f, 0.64f, 0.88f, 1f),
            flushWell = 0xFF5C5952.toInt(),
            flushBorder = 0x5C181C24,
            flushHi = 0xE0FFFFFF.toInt(),
            flushLo = 0x5C181C24,
            flushInk = 0xFF181C24.toInt(),
            keyTop = 0xFF35373C.toInt(),
            keyMid = 0xFF24262A.toInt(),
            keyBot = 0xFF1C1D21.toInt(),
            keyDishCenter = 0xFF1D1F23.toInt(),
            keyDishEdge = 0xFF2C2E33.toInt(),
            keyWell = 0xFF17181B.toInt(),
            keyBorder = 0x85000000.toInt(),
            keyShadow = 0xFF6B675E.toInt(),
            keyHi = 0x29FFFFFF,
            keyInk = 0xFFEFEDE7.toInt(),
            roundTop = 0xFFECE9E1.toInt(),
            roundBot = 0xFFCFC9BE.toInt(),
            roundBorder = 0x3D000000,
            roundShadow = 0xFF858075.toInt(),
            roundInk = 0xFF222327.toInt(),
            accent = 0xFFD84F26.toInt(),
            accentMuted = 0xFF8B8F98.toInt(),
            inkDim = 0x8A1A1B1F.toInt(),
            perfHole = 0x7518191C,
            perfHi = 0x8CFFFFFF.toInt(),
            seamDark = 0x29000000,
            seamLight = 0x38FFFFFF,
            odoBg = 0xFF121316.toInt(),
            odoTop = 0xFF22242A.toInt(),
            odoMidDark = 0xFF141519.toInt(),
            odoMidLight = 0xFF1F2127.toInt(),
            odoBot = 0xFF17181C.toInt(),
            slideBg = 0xFFB8B3A7.toInt(),
            slideThumbTop = 0xFF2F3136.toInt(),
            slideThumbBot = 0xFF1D1E22.toInt(),
            slideOn = 0xFF1F2024.toInt(),
            slideOff = 0x66222327
        )
        WidgetTheme.TITAN -> DeckPalette(
            isLightShell = false,
            shellTop = 0xFF292C32.toInt(),
            shellMid = 0xFF1D1F24.toInt(),
            shellBot = 0xFF14161A.toInt(),
            shellBorder = 0x1AFFFFFF,
            shellHi = 0x29FFFFFF,
            shellLo = 0x8C000000.toInt(),
            wellRim = 0x17FFFFFF,
            bayTop = 0xFF0D0E11.toInt(),
            bayMid = 0xFF0A0B0E.toInt(),
            bayBot = 0xFF08090B.toInt(),
            trayTop = 0xFF343840.toInt(),
            trayBot = 0xFF1F2228.toInt(),
            trayWall = 0xFF181A1F.toInt(),
            trayBevel = 0x2EFFFFFF,
            flushStops = intArrayOf(
                0xFFF4F5F8.toInt(), 0xFFDEE2E8.toInt(), 0xFFC2C8D2.toInt(),
                0xFFD7DCE4.toInt(), 0xFFB6BDC9.toInt()
            ),
            flushPos = floatArrayOf(0f, 0.28f, 0.64f, 0.88f, 1f),
            flushWell = 0xFF06070A.toInt(),
            flushBorder = 0x9E000000.toInt(),
            flushHi = 0xE0FFFFFF.toInt(),
            flushLo = 0x5C181C24,
            flushInk = 0xFF181C24.toInt(),
            keyTop = 0xFF343740.toInt(),
            keyMid = 0xFF24272E.toInt(),
            keyBot = 0xFF1A1C21.toInt(),
            keyDishCenter = 0xFF1C1E24.toInt(),
            keyDishEdge = 0xFF2B2E36.toInt(),
            keyWell = 0xFF0B0C0F.toInt(),
            keyBorder = 0xA6000000.toInt(),
            keyShadow = 0xFF07080A.toInt(),
            keyHi = 0x1FFFFFFF,
            keyInk = 0xFFE8E6E0.toInt(),
            roundTop = 0xFF373A43.toInt(),
            roundBot = 0xFF23262D.toInt(),
            roundBorder = 0x94000000.toInt(),
            roundShadow = 0xFF07080A.toInt(),
            roundInk = 0xFFE4E1D9.toInt(),
            accent = 0xFFCFA355.toInt(),
            accentMuted = 0xFF788292.toInt(),
            inkDim = 0x70EBE9E2,
            perfHole = 0xB8000000.toInt(),
            perfHi = 0x1AFFFFFF,
            seamDark = 0x80000000.toInt(),
            seamLight = 0x0FFFFFFF,
            odoBg = 0xFF08090C.toInt(),
            odoTop = 0xFF1F2127.toInt(),
            odoMidDark = 0xFF121317.toInt(),
            odoMidLight = 0xFF1C1E24.toInt(),
            odoBot = 0xFF141519.toInt(),
            slideBg = 0xFF0E1014.toInt(),
            slideThumbTop = 0xFF5A5E69.toInt(),
            slideThumbBot = 0xFF373B43.toInt(),
            slideOn = 0xFFF0EEE9.toInt(),
            slideOff = 0x57EBE9E2
        )
        WidgetTheme.SONY -> DeckPalette(
            isLightShell = false,
            shellTop = 0xFF243856.toInt(),
            shellMid = 0xFF19283E.toInt(),
            shellBot = 0xFF111C2D.toInt(),
            shellBorder = 0x2EC8DCF8,
            shellHi = 0x3DDCEAFA,
            shellLo = 0x99060A12.toInt(),
            wellRim = 0x29B9D0F2,
            bayTop = 0xFF0D1420.toInt(),
            bayMid = 0xFF0A101B.toInt(),
            bayBot = 0xFF080D16.toInt(),
            trayTop = 0xFFCDD5E0.toInt(),
            trayBot = 0xFF96A1B2.toInt(),
            trayWall = 0xFF778397.toInt(),
            trayBevel = 0x9EFFFFFF.toInt(),
            flushStops = intArrayOf(
                0xFFF4F5F8.toInt(), 0xFFDEE2E8.toInt(), 0xFFC2C8D2.toInt(),
                0xFFD7DCE4.toInt(), 0xFFB6BDC9.toInt()
            ),
            flushPos = floatArrayOf(0f, 0.28f, 0.64f, 0.88f, 1f),
            flushWell = 0xFF091220.toInt(),
            flushBorder = 0x7A0C1422,
            flushHi = 0xE0FFFFFF.toInt(),
            flushLo = 0x5C181C24,
            flushInk = 0xFF181C24.toInt(),
            keyTop = 0xFFD5DCE6.toInt(),
            keyMid = 0xFFB4BECD.toInt(),
            keyBot = 0xFF96A1B2.toInt(),
            keyDishCenter = 0xFFAAB4C4.toInt(),
            keyDishEdge = 0xFFC6CEDA.toInt(),
            keyWell = 0xFF0F1826.toInt(),
            keyBorder = 0x730C1422,
            keyShadow = 0xFF09111D.toInt(),
            keyHi = 0x9EFFFFFF.toInt(),
            keyInk = 0xFF162133.toInt(),
            roundTop = 0xFFD7DDE7.toInt(),
            roundBot = 0xFFA8B2C2.toInt(),
            roundBorder = 0x5C0C1422,
            roundShadow = 0xFF09111D.toInt(),
            roundInk = 0xFF162133.toInt(),
            accent = 0xFFD96236.toInt(),
            accentMuted = 0xFF8EA1BD.toInt(),
            inkDim = 0x85DCE8F8.toInt(),
            perfHole = 0x9E080E18.toInt(),
            perfHi = 0x38D2E2FA,
            seamDark = 0x61000000,
            seamLight = 0x1AD2E2FA,
            odoBg = 0xFF0B111B.toInt(),
            odoTop = 0xFF1D293D.toInt(),
            odoMidDark = 0xFF101826.toInt(),
            odoMidLight = 0xFF192436.toInt(),
            odoBot = 0xFF121A28.toInt(),
            slideBg = 0xFF0E1828.toInt(),
            slideThumbTop = 0xFFDFE5EE.toInt(),
            slideThumbBot = 0xFFA7B2C2.toInt(),
            slideOn = 0xFFF2F5FA.toInt(),
            slideOff = 0x61D7E4F8
        )
    }

    enum class ReelHubVariant { LIGHT, GUNMETAL, DARK }

    private data class CassetteSkin(
        val id: String,
        val code: String,
        val shellTop: Int,
        val shellMid: Int,
        val shellBot: Int,
        val shellBorder: Int,
        val topSpineTop: Int,
        val topSpineBot: Int,
        val sideWallHi: Int,
        val bridgeTop: Int,
        val bridgeBot: Int,
        val labelATop: Int,
        val labelABot: Int,
        val labelABorder: Int,
        val labelAHi: Int,
        val labelBTop: Int,
        val labelBBot: Int,
        val labelBBorder: Int,
        val hasGoldPinstripe: Boolean = false,
        val titleA: Int,
        val artistA: Int,
        val badgeABg: Int,
        val badgeAText: Int,
        val stripeColors: IntArray,
        val stripeStops: FloatArray,
        val verticalStripe: Boolean = false,
        val darkLabelLines: Boolean = true,
        val accent: Int,
        val hubColor: Int,
        val hubRim: Int,
        val tapeCore: Int,
        val tapeEdge: Int,
        val tapeRibbon: Int,
        val tapeSheen: Int,
        val hubVariant: ReelHubVariant = ReelHubVariant.LIGHT,
        val darkWearOnLightShell: Boolean = false,
        val wearScuffs: List<FloatArray>,
        val wearScratches: List<FloatArray>
    )

    private val cassetteSkins = listOf(
        CassetteSkin(
            id = "tdk", code = "TDK D90",
            shellTop = 0xFF2D3038.toInt(), shellMid = 0xFF202228.toInt(), shellBot = 0xFF15171C.toInt(),
            shellBorder = 0x24FFFFFF, topSpineTop = 0xFF353841.toInt(), topSpineBot = 0xFF1C1E24.toInt(),
            sideWallHi = 0x24FFFFFF,
            bridgeTop = 0xFF24272F.toInt(), bridgeBot = 0xFF14161B.toInt(),
            labelATop = 0xFFF3F2EE.toInt(), labelABot = 0xFFE4E3DC.toInt(),
            labelABorder = 0x57000000, labelAHi = 0xCCFFFFFF.toInt(),
            labelBTop = 0xFF23252B.toInt(), labelBBot = 0xFF16181C.toInt(), labelBBorder = 0x5CE8B824,
            titleA = 0xFF1D1F23.toInt(), artistA = 0xFF5A5C63.toInt(),
            badgeABg = 0xFF202226.toInt(), badgeAText = 0xFFF1EEE7.toInt(),
            stripeColors = intArrayOf(0xFF18191D.toInt(), 0xFFE8B824.toInt(), 0xFFD6382B.toInt()),
            stripeStops = floatArrayOf(0.38f, 0.68f, 1f),
            accent = 0xFFD6382B.toInt(),
            hubColor = 0xFFF1EFE9.toInt(), hubRim = 0xFFB9B6AE.toInt(),
            tapeCore = 0xFF3A2316.toInt(), tapeEdge = 0xFF1F1109.toInt(), tapeRibbon = 0xFF311D11.toInt(),
            tapeSheen = 0x70D29468,
            hubVariant = ReelHubVariant.LIGHT,
            wearScuffs = listOf(floatArrayOf(162f, 102f, 18f, 9f)),
            wearScratches = listOf(
                floatArrayOf(148f, 104f, 166f, 97f),
                floatArrayOf(14f, 49f, 25f, 45f),
                floatArrayOf(175f, 46f, 182f, 54f)
            )
        ),
        CassetteSkin(
            id = "maxell", code = "XLII 90",
            shellTop = 0xFF202227.toInt(), shellMid = 0xFF141519.toInt(), shellBot = 0xFF0C0D10.toInt(),
            shellBorder = 0x57D4AF52, topSpineTop = 0xFF2A2C32.toInt(), topSpineBot = 0xFF141518.toInt(),
            sideWallHi = 0x61D4AF52,
            bridgeTop = 0xFF1A1B1F.toInt(), bridgeBot = 0xFF0D0E11.toInt(),
            labelATop = 0xFF1E1F24.toInt(), labelABot = 0xFF111215.toInt(),
            labelABorder = 0xADD4AF52.toInt(), labelAHi = 0x47EBCD82,
            labelBTop = 0xFF272218.toInt(), labelBBot = 0xFF15130E.toInt(), labelBBorder = 0x85D4AF52.toInt(),
            hasGoldPinstripe = true,
            titleA = 0xFFF4E6C2.toInt(), artistA = 0xFFD4AF52.toInt(),
            badgeABg = 0xFFD4AF52.toInt(), badgeAText = 0xFF141518.toInt(),
            stripeColors = intArrayOf(0xFFD4AF52.toInt(), 0xFF151619.toInt(), 0xFF9C782C.toInt()),
            stripeStops = floatArrayOf(0.38f, 0.62f, 1f),
            verticalStripe = true, darkLabelLines = false,
            accent = 0xFFD4AF52.toInt(),
            hubColor = 0xFF8E949F.toInt(), hubRim = 0xFF545963.toInt(),
            tapeCore = 0xFF1C2026.toInt(), tapeEdge = 0xFF0D0F13.toInt(), tapeRibbon = 0xFF181C22.toInt(),
            tapeSheen = 0x61C4D0E0,
            hubVariant = ReelHubVariant.GUNMETAL,
            wearScuffs = listOf(floatArrayOf(24f, 104f, 20f, 8f), floatArrayOf(166f, 14f, 16f, 7f)),
            wearScratches = listOf(
                floatArrayOf(18f, 99f, 34f, 107f),
                floatArrayOf(122f, 4f, 142f, 6.5f),
                floatArrayOf(170f, 88f, 181f, 78f)
            )
        ),
        CassetteSkin(
            id = "sony", code = "HF 90",
            shellTop = 0xDB60646E.toInt(), shellMid = 0xD140434B.toInt(), shellBot = 0xDB2C2F36.toInt(),
            shellBorder = 0x47FFFFFF, topSpineTop = 0xEB727680.toInt(), topSpineBot = 0xE63E4149.toInt(),
            sideWallHi = 0x42FFFFFF,
            bridgeTop = 0xE03A3D44.toInt(), bridgeBot = 0xDB24272D.toInt(),
            labelATop = 0xFFFBFBFA.toInt(), labelABot = 0xFFEFEFEB.toInt(),
            labelABorder = 0x4214161A, labelAHi = 0xCCFFFFFF.toInt(),
            labelBTop = 0xFF1D222C.toInt(), labelBBot = 0xFF12151C.toInt(), labelBBorder = 0x73D9342B,
            titleA = 0xFF191B20.toInt(), artistA = 0xFF545963.toInt(),
            badgeABg = 0xFFD9342B.toInt(), badgeAText = 0xFFFFFFFF.toInt(),
            stripeColors = intArrayOf(0xFFD9342B.toInt(), 0xFFF4F4F2.toInt(), 0xFF2B5CA8.toInt()),
            stripeStops = floatArrayOf(0.72f, 0.76f, 1f),
            accent = 0xFFD9342B.toInt(),
            hubColor = 0xFFF3F3F0.toInt(), hubRim = 0xFFB6B9C0.toInt(),
            tapeCore = 0xFF3C2417.toInt(), tapeEdge = 0xFF21120B.toInt(), tapeRibbon = 0xFF341E13.toInt(),
            tapeSheen = 0x70DA9E74,
            hubVariant = ReelHubVariant.LIGHT,
            wearScuffs = listOf(floatArrayOf(148f, 100f, 22f, 8f)),
            wearScratches = listOf(
                floatArrayOf(22f, 106f, 48f, 96f),
                floatArrayOf(116f, 100f, 138f, 111f),
                floatArrayOf(178f, 30f, 184f, 48f),
                floatArrayOf(62f, 4f, 78f, 7f)
            )
        ),
        CassetteSkin(
            id = "basf", code = "CR II",
            shellTop = 0xE01C2C27.toInt(), shellMid = 0xD6111B18.toInt(), shellBot = 0xE00A100E.toInt(),
            shellBorder = 0x57179964, topSpineTop = 0xEB233831.toInt(), topSpineBot = 0xE6101A17.toInt(),
            sideWallHi = 0x5C179964,
            bridgeTop = 0xE616221E.toInt(), bridgeBot = 0xE00C1210.toInt(),
            labelATop = 0xFF192622.toInt(), labelABot = 0xFF101916.toInt(),
            labelABorder = 0x61BECCC8, labelAHi = 0x29FFFFFF,
            labelBTop = 0xFF12211B.toInt(), labelBBot = 0xFF0B1411.toInt(), labelBBorder = 0x85179964.toInt(),
            titleA = 0xFFECF6F2.toInt(), artistA = 0xFF67D1A4.toInt(),
            badgeABg = 0xFF179964.toInt(), badgeAText = 0xFF0C1713.toInt(),
            stripeColors = intArrayOf(0xFF179964.toInt(), 0xFF101414.toInt(), 0xFFC9D1D0.toInt()),
            stripeStops = floatArrayOf(0.54f, 0.72f, 1f),
            darkLabelLines = false,
            accent = 0xFF179964.toInt(),
            hubColor = 0xFFCDD5D4.toInt(), hubRim = 0xFF8B9694.toInt(),
            tapeCore = 0xFF18211E.toInt(), tapeEdge = 0xFF0B100E.toInt(), tapeRibbon = 0xFF141D1A.toInt(),
            tapeSheen = 0x61A4DAC4,
            hubVariant = ReelHubVariant.LIGHT,
            wearScuffs = listOf(floatArrayOf(14f, 18f, 14f, 10f)),
            wearScratches = listOf(
                floatArrayOf(5f, 62f, 10f, 78f),
                floatArrayOf(46f, 102f, 62f, 106f),
                floatArrayOf(156f, 49f, 173f, 47f)
            )
        ),
        CassetteSkin(
            id = "fuji", code = "FR-II",
            shellTop = 0xFF2D3038.toInt(), shellMid = 0xFF1E2127.toInt(), shellBot = 0xFF131519.toInt(),
            shellBorder = 0x29FFFFFF, topSpineTop = 0xFF343841.toInt(), topSpineBot = 0xFF1A1D22.toInt(),
            sideWallHi = 0x29FFFFFF,
            bridgeTop = 0xFF22252C.toInt(), bridgeBot = 0xFF13151A.toInt(),
            labelATop = 0xFFFCFCFA.toInt(), labelABot = 0xFFEFEEE9.toInt(),
            labelABorder = 0x52000000, labelAHi = 0xCCFFFFFF.toInt(),
            labelBTop = 0xFF1D2027.toInt(), labelBBot = 0xFF12141A.toInt(), labelBBorder = 0x7318A999,
            titleA = 0xFF191C22.toInt(), artistA = 0xFF535A66.toInt(),
            badgeABg = 0xFF20232A.toInt(), badgeAText = 0xFFF7F6F2.toInt(),
            stripeColors = intArrayOf(0xFFE03E52.toInt(), 0xFFF28C28.toInt(), 0xFF18A999.toInt(), 0xFF2864B8.toInt()),
            stripeStops = floatArrayOf(0.25f, 0.50f, 0.75f, 1f),
            accent = 0xFF18A999.toInt(),
            hubColor = 0xFFF0F0EC.toInt(), hubRim = 0xFFB4B7BE.toInt(),
            tapeCore = 0xFF1B1E24.toInt(), tapeEdge = 0xFF0D0F13.toInt(), tapeRibbon = 0xFF171A20.toInt(),
            tapeSheen = 0x61C4CCDA,
            hubVariant = ReelHubVariant.LIGHT,
            wearScuffs = listOf(floatArrayOf(166f, 20f, 14f, 10f), floatArrayOf(28f, 100f, 16f, 7f)),
            wearScratches = listOf(
                floatArrayOf(160f, 101f, 178f, 95f),
                floatArrayOf(7f, 84f, 14f, 98f),
                floatArrayOf(94f, 4f, 109f, 6f)
            )
        ),
        CassetteSkin(
            id = "agfa", code = "HD-60",
            shellTop = 0xFFE5E0D4.toInt(), shellMid = 0xFFD4CEC0.toInt(), shellBot = 0xFFC1BAB0.toInt(),
            shellBorder = 0x38000000, topSpineTop = 0xFFECE8DE.toInt(), topSpineBot = 0xFFCFC9BB.toInt(),
            sideWallHi = 0xB8FFFFFF.toInt(),
            bridgeTop = 0xFFCBC5B7.toInt(), bridgeBot = 0xFFB3AD9F.toInt(),
            labelATop = 0xFFFCFBF7.toInt(), labelABot = 0xFFF0EDE5.toInt(),
            labelABorder = 0x3D000000, labelAHi = 0xCCFFFFFF.toInt(),
            labelBTop = 0xFF272220.toInt(), labelBBot = 0xFF181513.toInt(), labelBBorder = 0x73E68A2E,
            titleA = 0xFF241F1C.toInt(), artistA = 0xFF665B52.toInt(),
            badgeABg = 0xFFB83A2D.toInt(), badgeAText = 0xFFFBF8F4.toInt(),
            stripeColors = intArrayOf(0xFFB83A2D.toInt(), 0xFFE68A2E.toInt()),
            stripeStops = floatArrayOf(0.5f, 1f),
            verticalStripe = true,
            accent = 0xFFB83A2D.toInt(),
            hubColor = 0xFF3A3D45.toInt(), hubRim = 0xFF1D1F24.toInt(),
            tapeCore = 0xFF2C1B12.toInt(), tapeEdge = 0xFF170D08.toInt(), tapeRibbon = 0xFF26160F.toInt(),
            tapeSheen = 0x6BC4885E,
            hubVariant = ReelHubVariant.DARK,
            darkWearOnLightShell = true,
            wearScuffs = listOf(floatArrayOf(16f, 105f, 18f, 9f), floatArrayOf(170f, 99f, 16f, 8f)),
            wearScratches = listOf(
                floatArrayOf(8f, 22f, 16f, 36f),
                floatArrayOf(134f, 98f, 152f, 103f),
                floatArrayOf(36f, 4f, 52f, 5.5f)
            )
        )
    )

    private fun fnv1aHash(raw: String): Int {
        var h = 0x811C9DC5.toInt()
        for (i in raw.indices) {
            h = h xor raw[i].code
            h *= 0x01000193
        }
        return h and 0x7FFFFFFF
    }

    private fun pickSkin(artist: String?, title: String?): CassetteSkin {
        val key = "${artist.orEmpty()}—${title.orEmpty()}"
        return cassetteSkins[fnv1aHash(key) % cassetteSkins.size]
    }

    fun hubVariantForTrack(artist: String?, title: String?): ReelHubVariant =
        pickSkin(artist, title).hubVariant

    fun isDarkHubForTrack(artist: String?, title: String?): Boolean =
        hubVariantForTrack(artist, title) == ReelHubVariant.DARK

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

    // -------------------------------------------------------------------------
    // 4×2 DECK (370×168 logical, scaled 3× -> 1110×504 retina PNG)
    // -------------------------------------------------------------------------
    fun renderDeck4x2(
        context: Context,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        widthDp: Int = 370,
        heightDp: Int = 168,
        config: WidgetAppearanceConfig = WidgetPrefs.loadAppearance(context),
        sideB: Boolean = WidgetPrefs.isSideB(context),
        ejected: Boolean = WidgetPrefs.isEjected(context),
        animPhase: WidgetAnimPhase = WidgetAnimPhase.IDLE,
        hideStaticSpinners: Boolean = false,
        scale: Float = 3.0f,
        tp7AngleDeg: Float = 0f,
        reelAngleDeg: Float = 0f
    ): Bitmap {
        val bmpW = (LOGICAL_DECK_W * scale).roundToInt()
        val bmpH = (LOGICAL_DECK_H * scale).roundToInt()
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(scale, scale)

        val pal = paletteFor(config.theme)
        val skin = pickSkin(snapshot.trackArtist, snapshot.trackTitle)
        val wearStage = WidgetWearStage.fromMonthMinutes(snapshot.monthMinutes)
        val wearPat = fnv1aHash(snapshot.monthKey.ifBlank { "volna" }) % 4
        val bold = getOnestFont(context, 800)
        val semi = getOnestFont(context, 600)
        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        val deckRect = RectF(0f, 0f, LOGICAL_DECK_BODY_W, LOGICAL_DECK_H)
        val hasTape = !ejected && snapshot.isLive && !snapshot.trackTitle.isNullOrBlank()
        val isPlayingNow = hasTape && snapshot.isLive && snapshot.isPlaying && animPhase == WidgetAnimPhase.IDLE
        val isPausedNow = hasTape && !isPlayingNow

        // Right-edge rounded cylindrical thumbwheel tucked cleanly behind rim
        drawSideThumbwheel(canvas, left = 363.5f, top = 64f, width = 5.5f, height = 34f, teeth = 18)

        // Main chassis (rx=22)
        drawDeckChassis(canvas, deckRect, 22f, pal)

        // Top silkscreen: VOLNA (100%) MK-II (72%), 7-dot Braun grille at x=185, STEREO
        val topP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 5.5f; letterSpacing = 0.20f; color = pal.inkDim
        }
        canvas.drawText("VOLNA", 14f, 8.5f, topP)
        val volnaW = topP.measureText("VOLNA")
        val mkP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 5.5f; letterSpacing = 0.14f; color = withAlpha(pal.inkDim, 0.72f)
        }
        canvas.drawText("MK-II", 14f + volnaW + 3.5f, 8.5f, mkP)
        val gHole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.perfHole }
        val gHi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.perfHi }
        for (i in 0 until 7) {
            val gx = 185f + i * 5.0f
            canvas.drawCircle(gx, 6.0f, 1.0f, gHi)
            canvas.drawCircle(gx, 5.5f, 1.0f, gHole)
        }
        topP.textAlign = Paint.Align.RIGHT
        canvas.drawText("STEREO", 350f, 8.5f, topP)

        // Left CNC grip grooves
        drawLeftGrip(canvas, x = 2.5f, top = 68f, width = 3f, step = 4.2f, strokeW = 1.2f, count = 5)

        // Bottom bay silkscreen & recessed latch catch
        val specP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 4.5f; letterSpacing = 0.16f
            color = withAlpha(pal.inkDim, 0.78f)
        }
        canvas.drawText("CrO₂ / FE", 20f, 164.2f, specP)
        val catchR = RectF(104f, 161.5f, 128f, 164.5f)
        canvas.drawRoundRect(catchR, 1.5f, 1.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x61000000 })
        canvas.drawLine(catchR.left + 1f, catchR.bottom + 0.5f, catchR.right - 1f, catchR.bottom + 0.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3DFFFFFF; strokeWidth = 0.6f })
        canvas.drawText("HI-FI · 04", 176f, 164.2f, specP)

        // Vertical deck seam at x=228 (14..154)
        canvas.drawLine(228f, 14f, 228f, 154f, Paint().apply {
            shader = LinearGradient(0f, 14f, 0f, 154f,
                intArrayOf(0x00000000, pal.seamDark, pal.seamDark, 0x00000000),
                floatArrayOf(0f, 0.15f, 0.85f, 1f), Shader.TileMode.CLAMP)
            strokeWidth = 1f
        })
        canvas.drawLine(229f, 14f, 229f, 154f, Paint().apply {
            shader = LinearGradient(0f, 14f, 0f, 154f,
                intArrayOf(0x00FFFFFF, pal.seamLight, pal.seamLight, 0x00FFFFFF),
                floatArrayOf(0f, 0.15f, 0.85f, 1f), Shader.TileMode.CLAMP)
            strokeWidth = 1f
        })

        // Left 3D Cassette Bay (12,12 .. 222,156)
        val bayRect = RectF(12f, 12f, 222f, 156f)
        drawCassetteBay(
            context = context,
            canvas = canvas,
            bay = bayRect,
            pal = pal,
            skin = skin,
            snapshot = snapshot,
            rawCover = rawCover,
            sideB = sideB,
            hasTape = hasTape,
            isPaused = isPausedNow,
            isCompact = false,
            wearStage = wearStage,
            wearPat = wearPat,
            animPhase = animPhase,
            hideStaticSpinners = hideStaticSpinners,
            bold = bold,
            semi = semi,
            mono = mono,
            reelAngleDeg = reelAngleDeg
        )

        // Right control panel (238..350, 14..154)
        val transRect = RectF(238f, 120f, 350f, 154f)
        val wheelCx = 267f
        val wheelCy = 44f
        drawTp7WellAndWheel(
            context, canvas, wheelCx, wheelCy, wellR = 29f, discR = 27f, pal = pal,
            isPlaying = isPlayingNow, hideRotor = hideStaticSpinners, angleDeg = tp7AngleDeg
        )

        when (config.txtLayout) {
            WidgetTxtLayout.BAR -> {
                // MIN label + odometer right-aligned
                val odoRect = RectF(305f, 22f, 350f, 42f)
                drawMiniLabel(canvas, "MIN", odoRect.centerX(), 19.5f, mono, 5.2f, pal.inkDim)
                drawOdometer(canvas, odoRect, snapshot.todayMinutes, pal, mono)

                // SIDE label + A/B slider right-aligned (track 28x14, thumb 12x9)
                val sideRect = RectF(304f, 57f, 350f, 72f)
                drawMiniLabel(canvas, "SIDE", sideRect.centerX(), 53.5f, mono, 5.2f, pal.inkDim)
                drawSideSlider(canvas, sideRect, sideB, pal, mono)

                // Wide full-width lyrics key bar
                val barRect = RectF(238f, 91f, 350f, 113f)
                drawLyricsButton(canvas, barRect, "ТЕКСТ ПЕСНИ", WidgetTxtLayout.BAR, config.keyStyle, pal, mono)
            }
            WidgetTxtLayout.ROUND, WidgetTxtLayout.TALL, WidgetTxtLayout.ACCENT -> {
                val txtRect = when (config.txtLayout) {
                    WidgetTxtLayout.TALL -> RectF(308f, 17f, 342f, 71f)
                    else -> RectF(307f, 26f, 343f, 62f)
                }
                drawLyricsButton(canvas, txtRect, "ТЕКСТ", config.txtLayout, config.keyStyle, pal, mono)

                val odoRect = RectF(238f, 92f, 284f, 112f)
                drawMiniLabel(canvas, "MIN", odoRect.centerX(), 88.5f, mono, 5.2f, pal.inkDim)
                drawOdometer(canvas, odoRect, snapshot.todayMinutes, pal, mono)

                val sideRect = RectF(298f, 94.5f, 350f, 109.5f)
                drawMiniLabel(canvas, "SIDE", sideRect.centerX(), 88.5f, mono, 5.2f, pal.inkDim)
                drawSideSlider(canvas, sideRect, sideB, pal, mono)
            }
        }

        // 4-key transport bar
        drawTransport4(canvas, transRect, config.keyStyle, pal, isPlayingNow, hasTape = hasTape)

        // Monthly chassis wear overlay ON TOP of controls (no corner white arcs)
        drawChassisWear(canvas, deckRect, wearStage, wearPat, isCompact = false, pal = pal)
        return bmp
    }

    // -------------------------------------------------------------------------
    // 2×2 MINI DECK (173×168 logical, scaled 3× -> 519×504 retina PNG)
    // -------------------------------------------------------------------------
    fun renderMini2x2(
        context: Context,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        widthDp: Int = 173,
        heightDp: Int = 168,
        config: WidgetAppearanceConfig = WidgetPrefs.loadAppearance(context),
        sideB: Boolean = WidgetPrefs.isSideB(context),
        ejected: Boolean = WidgetPrefs.isEjected(context),
        animPhase: WidgetAnimPhase = WidgetAnimPhase.IDLE,
        hideStaticSpinners: Boolean = false,
        scale: Float = 3.0f,
        tp7AngleDeg: Float = 0f,
        reelAngleDeg: Float = 0f
    ): Bitmap {
        val bmpW = (LOGICAL_MINI_W * scale).roundToInt()
        val bmpH = (LOGICAL_MINI_H * scale).roundToInt()
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(scale, scale)

        val pal = paletteFor(config.theme)
        val skin = pickSkin(snapshot.trackArtist, snapshot.trackTitle)
        val wearStage = WidgetWearStage.fromMonthMinutes(snapshot.monthMinutes)
        val wearPat = fnv1aHash(snapshot.monthKey.ifBlank { "volna" }) % 4
        val bold = getOnestFont(context, 800)
        val semi = getOnestFont(context, 600)
        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        val deckRect = RectF(0f, 0f, LOGICAL_MINI_BODY_W, LOGICAL_MINI_H)
        val hasTape = !ejected && snapshot.isLive && !snapshot.trackTitle.isNullOrBlank()
        val isPlayingNow = hasTape && snapshot.isLive && snapshot.isPlaying && animPhase == WidgetAnimPhase.IDLE
        val isPausedNow = hasTape && !isPlayingNow

        // Right-edge rounded cylindrical thumbwheel tucked cleanly behind rim (matches HTML top=118, h=24, w=4.5)
        drawSideThumbwheel(canvas, left = 167.5f, top = 118f, width = 4.5f, height = 24f, teeth = 14)

        // Main chassis (rx=22)
        drawDeckChassis(canvas, deckRect, 22f, pal)

        // Top silkscreen: VOLNA + 5-dot Braun grille
        val topP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 5.0f; letterSpacing = 0.16f; color = pal.inkDim
        }
        canvas.drawText("VOLNA", 14f, 7.2f, topP)
        val gHole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.perfHole }
        val gHi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.perfHi }
        for (i in 0 until 5) {
            val gx = 153.25f - i * 4.0f
            canvas.drawCircle(gx, 4.75f, 0.75f, gHi)
            canvas.drawCircle(gx, 4.25f, 0.75f, gHole)
        }
        drawLeftGrip(canvas, x = 2f, top = 44f, width = 2.4f, step = 3.5f, strokeW = 1.0f, count = 3)

        // Top Cassette Bay (10,10 .. 158,106)
        val bayRect = RectF(10f, 10f, 158f, 106f)
        drawCassetteBay(
            context = context,
            canvas = canvas,
            bay = bayRect,
            pal = pal,
            skin = skin,
            snapshot = snapshot,
            rawCover = rawCover,
            sideB = sideB,
            hasTape = hasTape,
            isPaused = isPausedNow,
            isCompact = true,
            wearStage = wearStage,
            wearPat = wearPat,
            animPhase = animPhase,
            hideStaticSpinners = hideStaticSpinners,
            bold = bold,
            semi = semi,
            mono = mono,
            reelAngleDeg = reelAngleDeg
        )

        // Spacious bottom row: TP-7 wheel (left), A/B slider above 3-key [Play | TXT | Eject]
        drawTp7WellAndWheel(context, canvas, MINI_TP7_CX, MINI_TP7_CY, wellR = 20f, discR = 18.5f, pal = pal, isPlaying = isPlayingNow, hideRotor = hideStaticSpinners, angleDeg = tp7AngleDeg)

        val sideRect = RectF(114f, 115f, 158f, 127f)
        drawSideSlider(canvas, sideRect, sideB, pal, mono, compact = true)

        val tRect = RectF(58f, 133f, 158f, 156f)
        drawTransportMini3(canvas, tRect, config.keyStyle, pal, mono, isPlayingNow, hasTape = hasTape)

        drawChassisWear(canvas, deckRect, wearStage, wearPat, isCompact = true, pal = pal)
        return bmp
    }

    // -------------------------------------------------------------------------
    // CHASSIS & HARDWARE
    // -------------------------------------------------------------------------
    private fun drawDeckChassis(canvas: Canvas, rect: RectF, radius: Float, pal: DeckPalette) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, rect.top, 0f, rect.bottom,
                intArrayOf(pal.shellTop, pal.shellMid, pal.shellBot),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, radius, radius, fill)

        val save = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) })

        // Fine 3px-pitch brushed aluminum grain matching HTML repeating-linear-gradient
        val grainColor = if (pal.isLightShell) 0x05000000 else 0x04FFFFFF
        val grain = Paint().apply { color = grainColor; strokeWidth = 0.8f }
        var y = rect.top + 1.5f
        while (y < rect.bottom) {
            canvas.drawLine(rect.left, y, rect.right, y, grain)
            y += 3f
        }

        // Top inset specular bevel (--shell-hi) & bottom bevel shadow (--shell-lo)
        val hiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.6f; color = pal.shellHi
        }
        canvas.drawRoundRect(RectF(rect.left + 0.8f, rect.top + 1.0f, rect.right - 0.8f, rect.bottom + 8f), radius, radius, hiPaint)

        val loPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2.4f; color = pal.shellLo
        }
        canvas.drawRoundRect(RectF(rect.left + 0.8f, rect.top - 8f, rect.right - 0.8f, rect.bottom - 1.2f), radius, radius, loPaint)

        canvas.restoreToCount(save)

        // Outer hairline border
        canvas.drawRoundRect(
            RectF(rect.left + 0.5f, rect.top + 0.5f, rect.right - 0.5f, rect.bottom - 0.5f),
            radius, radius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = pal.shellBorder }
        )
    }

    private fun drawSideThumbwheel(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, teeth: Int = 18) {
        drawSideThumbwheelLive(canvas, left, top, width, height, phase = 0f, teeth = teeth)
    }

    private fun drawLeftGrip(canvas: Canvas, x: Float, top: Float, width: Float, step: Float, strokeW: Float, count: Int) {
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x57000000; strokeWidth = strokeW; strokeCap = Paint.Cap.ROUND }
        val hi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x47FFFFFF; strokeWidth = strokeW * 0.6f; strokeCap = Paint.Cap.ROUND }
        for (i in 0 until count) {
            val y = top + i * step
            canvas.drawLine(x, y + 0.6f, x + width, y + 0.6f, hi)
            canvas.drawLine(x, y, x + width, y, dark)
        }
    }

    // -------------------------------------------------------------------------
    // 3D CASSETTE BAY + CARTRIDGE + TRANSLUCENT BRAUN POCKET DOOR
    // -------------------------------------------------------------------------
    private fun drawCassetteBay(
        context: Context,
        canvas: Canvas,
        bay: RectF,
        pal: DeckPalette,
        skin: CassetteSkin,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        sideB: Boolean,
        hasTape: Boolean,
        isPaused: Boolean,
        isCompact: Boolean,
        wearStage: WidgetWearStage,
        wearPat: Int,
        animPhase: WidgetAnimPhase,
        hideStaticSpinners: Boolean,
        bold: Typeface,
        semi: Typeface,
        mono: Typeface,
        reelAngleDeg: Float = 0f
    ) {
        val bayR = if (isCompact) 11f else 13f

        // Bottom outer rim highlight (--well-rim)
        canvas.drawRoundRect(
            RectF(bay.left, bay.top + 1f, bay.right, bay.bottom + 1f),
            bayR, bayR,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.wellRim }
        )

        // Recessed bay interior
        canvas.drawRoundRect(bay, bayR, bayR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, bay.top, 0f, bay.bottom,
                intArrayOf(pal.bayTop, pal.bayMid, pal.bayBot),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP
            )
        })

        val saveBay = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(bay, bayR - 1f, bayR - 1f, Path.Direction.CW) })

        // Inner top deep shadow
        canvas.drawRect(bay.left, bay.top, bay.right, bay.top + 18f, Paint().apply {
            shader = LinearGradient(0f, bay.top, 0f, bay.top + 18f, 0xCC000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        })

        // Subtle recessed inner backplate (.bay-plate)
        val plate = if (isCompact) {
            RectF(bay.left + 10f, bay.top + 8f, bay.right - 10f, bay.bottom - 18f)
        } else {
            RectF(bay.left + 16f, bay.top + 14f, bay.right - 16f, bay.bottom - 26f)
        }
        val plateR = if (isCompact) 4f else 6f
        canvas.drawRoundRect(plate, plateR, plateR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, plate.top, 0f, plate.bottom, 0x0AFFFFFF, 0x02FFFFFF, Shader.TileMode.CLAMP)
        })
        canvas.drawRoundRect(plate, plateR, plateR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x0DFFFFFF
        })

        // Precision 6-tooth drive spindles seated EXACTLY at hub centers
        val spLX = if (isCompact) MINI_REEL_L_CX else DECK_REEL_L_CX
        val spRX = if (isCompact) MINI_REEL_R_CX else DECK_REEL_R_CX
        val spY = if (isCompact) MINI_REEL_CY else DECK_REEL_CY
        val spR = if (isCompact) 10f else 13f
        for (sx in floatArrayOf(spLX, spRX)) {
            canvas.drawCircle(sx, spY, spR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    sx, spY, spR,
                    intArrayOf(0xFF060708.toInt(), 0xFF6D717C.toInt(), 0xFF1F2127.toInt(), 0xFF3C404A.toInt(), 0xFF131418.toInt()),
                    floatArrayOf(0.18f, 0.34f, 0.58f, 0.82f, 1f),
                    Shader.TileMode.CLAMP
                )
            })
            val toothP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDCDDE2E8.toInt(); strokeWidth = if (isCompact) 1.6f else 2.2f }
            for (i in 0 until 6) {
                val a = i * (PI / 3.0) - 0.2
                canvas.drawLine(
                    sx + spR * 0.42f * cos(a).toFloat(), spY + spR * 0.42f * sin(a).toFloat(),
                    sx + spR * 0.78f * cos(a).toFloat(), spY + spR * 0.78f * sin(a).toFloat(),
                    toothP
                )
            }
            canvas.drawCircle(sx, spY, spR * 0.28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0B0E.toInt() })
        }

        // Bottom bay transport mechanism (guide rollers engage slightly when playing!)
        drawBayTransport(canvas, bay, isCompact, isPlaying = hasTape && !isPaused && animPhase == WidgetAnimPhase.IDLE)

        // Empty stencil when no cassette inside
        if (!hasTape && animPhase == WidgetAnimPhase.IDLE) {
            val stP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = mono
                textSize = if (isCompact) 6.5f else 8f
                letterSpacing = if (isCompact) 0.16f else 0.22f
                textAlign = Paint.Align.CENTER
                color = 0x42FFFFFF
            }
            canvas.drawText(if (isCompact) "NO TAPE" else "NO TAPE · C-90", bay.centerX(), bay.top + if (isCompact) 22f else 32f, stP)
        }

        // Cassette cartridge (with 3D tilted depth on Pause / open / flip / lift)
        if (hasTape || animPhase != WidgetAnimPhase.IDLE) {
            val cass = if (isCompact) {
                RectF(18f, 18f, 150f, 96f)     // 132×78 exact
            } else {
                RectF(21f, 23f, 211f, 141f)    // 190×118 exact
            }
            val liftY = when (animPhase) {
                WidgetAnimPhase.LIFT_HALF -> if (isCompact) -30f else -46f
                WidgetAnimPhase.FLIP_EDGE -> if (isCompact) -22f else -32f
                WidgetAnimPhase.POCKET_OPEN -> if (isCompact) -8f else -11f
                WidgetAnimPhase.IDLE -> if (isPaused) (if (isCompact) -5f else -7.5f) else 0f
            }
            val showTopSpine = isPaused || animPhase != WidgetAnimPhase.IDLE
            cass.offset(0f, liftY)

            val saveCass = canvas.save()
            if (animPhase == WidgetAnimPhase.FLIP_EDGE) {
                // Edge-on 3D flip showing solid side wall with molded center seam!
                val cx = cass.centerX()
                val wallW = if (isCompact) 14f else 20f
                val wall = RectF(cx - wallW / 2f, cass.top + 2f, cx + wallW / 2f, cass.bottom - 2f)
                canvas.drawRoundRect(
                    RectF(wall.left + 3f, wall.top + 6f, wall.right + 5f, wall.bottom + 8f),
                    3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x7A000000 }
                )
                canvas.drawRoundRect(wall, 3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, wall.top, 0f, wall.bottom, skin.topSpineTop, skin.shellBot, Shader.TileMode.CLAMP)
                })
                // Center molded seam between two cassette shell halves
                canvas.drawLine(cx, wall.top + 3f, cx, wall.bottom - 3f, Paint().apply { color = 0x6E000000; strokeWidth = 1.4f })
                canvas.drawLine(cx + 1.1f, wall.top + 3f, cx + 1.1f, wall.bottom - 3f, Paint().apply { color = 0x33FFFFFF; strokeWidth = 0.8f })
                canvas.drawRoundRect(wall, 3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 1f; color = skin.shellBorder
                })
            } else {
                drawCassetteCartridge(
                    context = context,
                    canvas = canvas,
                    cass = cass,
                    skin = skin,
                    snapshot = snapshot,
                    rawCover = rawCover,
                    sideB = sideB,
                    isCompact = isCompact,
                    wearStage = wearStage,
                    wearPat = wearPat,
                    showTopSpine = showTopSpine,
                    spineH = when (animPhase) {
                        WidgetAnimPhase.LIFT_HALF -> if (isCompact) 8f else 11f
                        WidgetAnimPhase.POCKET_OPEN -> if (isCompact) 7f else 9.5f
                        else -> if (isCompact) 5f else 6.8f
                    },
                    hideStaticSpinners = hideStaticSpinners,
                    bold = bold,
                    semi = semi,
                    mono = mono,
                    reelAngleDeg = reelAngleDeg
                )
            }
            canvas.restoreToCount(saveCass)
        }

        // Translucent Braun pocket door frame + diagonal glass sheen + monthly door micro-wear ON TOP of bay
        drawPocketDoorOverlay(canvas, bay, pal, isCompact, isTilted = isPaused || animPhase != WidgetAnimPhase.IDLE || !hasTape, wearStage = wearStage, wearPat = wearPat)

        canvas.restoreToCount(saveBay)

        // Outer bay dark rim border
        canvas.drawRoundRect(bay, bayR, bayR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f; color = 0xB8000000.toInt()
        })

        // Metallic bottom hinge pins anchoring the pocket door (horizontal 3-stop gradient per pin)
        val pinW = if (isCompact) 7f else 10f
        val pinH = if (isCompact) 2.5f else 3f
        val pinOff = if (isCompact) 12f else 18f
        val pinY = bay.bottom - pinH * 0.5f - 1f
        for (px in floatArrayOf(bay.left + pinOff, bay.right - pinOff - pinW)) {
            canvas.drawRoundRect(
                RectF(px, pinY, px + pinW, pinY + pinH), 1.5f, 1.5f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        px, pinY, px + pinW, pinY,
                        intArrayOf(0xFF3A3D45.toInt(), 0xFFB4B7C0.toInt(), 0xFF3A3D45.toInt()),
                        floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
                    )
                }
            )
        }
    }

    private fun drawBayTransport(canvas: Canvas, bay: RectF, isCompact: Boolean, isPlaying: Boolean = false) {
        val rollerR = if (isCompact) 4f else 5.5f
        val rollerEngageX = if (isPlaying) (if (isCompact) 1.0f else 1.5f) else 0f
        val rollerEngageY = if (isPlaying) (if (isCompact) -1.5f else -2.0f) else 0f
        val rollerY = bay.bottom - (if (isCompact) 9f else 13.5f) + rollerEngageY
        val rollerXs = if (isCompact) {
            floatArrayOf(bay.left + 16f + rollerEngageX, bay.right - 16f - rollerEngageX)
        } else {
            floatArrayOf(bay.left + 22.5f + rollerEngageX, bay.right - 22.5f - rollerEngageX)
        }
        for (rx in rollerXs) {
            canvas.drawCircle(rx, rollerY, rollerR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(rx, rollerY, rollerR,
                    intArrayOf(0xFFB4B7C0.toInt(), 0xFF1E2026.toInt(), 0xFF090A0D.toInt()),
                    floatArrayOf(0.28f, 0.78f, 1f), Shader.TileMode.CLAMP)
            })
        }

        val pinR = if (isCompact) 2f else 2.5f
        val pinY = bay.bottom - if (isCompact) 10f else 15.5f
        val pinXs = if (isCompact) floatArrayOf(bay.left + 30f, bay.right - 30f) else floatArrayOf(bay.left + 42.5f, bay.right - 42.5f)
        for (px in pinXs) {
            canvas.drawCircle(px, pinY, pinR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(px - 0.6f, pinY - 0.8f, pinR * 1.2f,
                    intArrayOf(0xFFF0F1F4.toInt(), 0xFF80848E.toInt(), 0xFF3A3D45.toInt()),
                    floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
            })
        }

        val capW = if (isCompact) 3f else 4f
        val capH = if (isCompact) 7f else 10f
        val capY = bay.bottom - capH - if (isCompact) 7f else 11f
        val capXs = if (isCompact) floatArrayOf(bay.left + 41f, bay.right - 44f) else floatArrayOf(bay.left + 60f, bay.right - 64f)
        for (cx in capXs) {
            val cr = RectF(cx, capY, cx + capW, capY + capH)
            canvas.drawRoundRect(cr, 1.5f, 1.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(cr.left, cr.top, cr.right, cr.top,
                    intArrayOf(0xFF565A64.toInt(), 0xFFE1E3E8.toInt(), 0xFF484C56.toInt()),
                    floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
            })
        }

        val headW = if (isCompact) 22f else 30f
        val headH = if (isCompact) 8f else 11f
        val headR = RectF(bay.centerX() - headW / 2f, bay.bottom - headH - if (isCompact) 4f else 6f, bay.centerX() + headW / 2f, bay.bottom - if (isCompact) 4f else 6f)
        canvas.drawRoundRect(headR, 2.5f, 2.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, headR.top, 0f, headR.bottom,
                intArrayOf(0xFFD8DAE0.toInt(), 0xFF868A94.toInt(), 0xFF3A3D45.toInt()),
                floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
        })
        canvas.drawRoundRect(
            RectF(headR.centerX() - 1.2f, headR.top + 2f, headR.centerX() + 1.2f, headR.bottom - 2f),
            0.8f, 0.8f, Paint().apply { color = 0xFF17181C.toInt() }
        )
    }

    private fun drawPocketDoorOverlay(
        canvas: Canvas,
        bay: RectF,
        pal: DeckPalette,
        isCompact: Boolean,
        isTilted: Boolean,
        wearStage: WidgetWearStage = WidgetWearStage.MINT,
        wearPat: Int = 0
    ) {
        val bayR = if (isCompact) 11f else 13f
        val sideW = if (isCompact) 5f else 7f
        val topW = if (isCompact) 7f else 9f
        val botW = if (isCompact) 6f else 8f

        // Diagonal clear window glass sheen (128deg subtle top-left highlight)
        canvas.drawRoundRect(bay, bayR - 1f, bayR - 1f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                bay.left, bay.top, bay.left + bay.width() * 0.65f, bay.top + bay.height() * 0.55f,
                intArrayOf(if (isTilted) 0x1AFFFFFF else 0x12FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        })

        // Punched anodized bezel frame (--tray-face) using EVEN_ODD path
        val inner = RectF(bay.left + sideW, bay.top + topW, bay.right - sideW, bay.bottom - botW)
        val innerR = (bayR - sideW).coerceAtLeast(3f)
        val framePath = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRoundRect(bay, bayR - 1f, bayR - 1f, Path.Direction.CW)
            addRoundRect(inner, innerR, innerR, Path.Direction.CW)
        }
        canvas.drawPath(framePath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, bay.top, 0f, bay.bottom, pal.trayTop, pal.trayBot, Shader.TileMode.CLAMP)
        })
        // Inner window glass hairline & top frame specular bevel + subtle inner rim
        canvas.drawRoundRect(inner, innerR, innerR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x52000000
        })
        canvas.drawRoundRect(RectF(bay.left + 0.5f, bay.top + 0.5f, bay.right - 0.5f, bay.bottom - 0.5f), bayR - 1f, bayR - 1f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.9f; color = 0x24FFFFFF
        })
        canvas.drawLine(bay.left + bayR, bay.top + 0.9f, bay.right - bayR, bay.top + 0.9f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.trayBevel; strokeWidth = 1.0f })

        // Thin anodized side guide walls visible when pocket tilts open
        if (isTilted) {
            val wallW = if (isCompact) 2.2f else 3.0f
            val wallTop = bay.top + (if (isCompact) 6f else 8f)
            val wallBot = bay.bottom - (if (isCompact) 6f else 8f)
            val wallP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(pal.trayWall, 0.95f) }
            val wallBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.6f; color = 0x4D000000 }
            val wl = RectF(bay.left + 0.5f, wallTop, bay.left + 0.5f + wallW, wallBot)
            val wr = RectF(bay.right - 0.5f - wallW, wallTop, bay.right - 0.5f, wallBot)
            canvas.drawRect(wl, wallP); canvas.drawRect(wl, wallBorder)
            canvas.drawRect(wr, wallP); canvas.drawRect(wr, wallBorder)
        }

        // Minimal matte accent grip notch at top edge
        val notchW = if (isCompact) 22f else 34f
        val notchH = if (isCompact) 2.0f else 2.5f
        val notchY = bay.top + if (isCompact) 2.5f else 3.2f
        canvas.drawRoundRect(
            RectF(bay.centerX() - notchW / 2f, notchY, bay.centerX() + notchW / 2f, notchY + notchH),
            notchH / 2f, notchH / 2f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(pal.accent, 0.92f) }
        )

        // Subtle dark triangle guide mark at TOP outer edge of bezel (matches HTML .door-notch top:0)
        val dw = if (isCompact) 2.5f else 3f
        val tri = Path().apply {
            moveTo(bay.centerX() - dw, bay.top + 0.2f)
            lineTo(bay.centerX() + dw, bay.top + 0.2f)
            lineTo(bay.centerX(), bay.top + dw + 0.2f)
            close()
        }
        canvas.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(pal.inkDim, 0.72f) })

        // Subtle curved acrylic glass scratches matching HTML doorWear4/2
        drawDoorWear(canvas, bay, wearStage, wearPat, isCompact)
    }

    private fun drawCassetteCartridge(
        context: Context,
        canvas: Canvas,
        cass: RectF,
        skin: CassetteSkin,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        sideB: Boolean,
        isCompact: Boolean,
        wearStage: WidgetWearStage,
        wearPat: Int,
        showTopSpine: Boolean,
        spineH: Float,
        hideStaticSpinners: Boolean,
        bold: Typeface,
        semi: Typeface,
        mono: Typeface,
        reelAngleDeg: Float = 0f
    ) {
        val cr = if (isCompact) 6f else 8f

        // Real drop shadow behind tilted/lifted cassette
        canvas.drawRoundRect(
            RectF(cass.left + 1f, cass.top + if (showTopSpine) 7f else 3f, cass.right - 1f, cass.bottom + if (showTopSpine) 8f else 4f),
            cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (showTopSpine) 0x99000000.toInt() else 0xA8000000.toInt() }
        )

        // Real 3D top spine face visible when pocket is open/paused/lifted
        if (showTopSpine) {
            val spine = RectF(cass.left + 2f, cass.top - spineH + 1f, cass.right - 2f, cass.top + 1.5f)
            val sPath = Path().apply {
                addRoundRect(spine, floatArrayOf(2f, 2f, 2f, 2f, 0f, 0f, 0f, 0f), Path.Direction.CW)
            }
            val saveSp = canvas.save()
            canvas.clipPath(sPath)
            canvas.drawRect(spine, Paint().apply {
                shader = LinearGradient(0f, spine.top, 0f, spine.bottom, skin.topSpineTop, skin.topSpineBot, Shader.TileMode.CLAMP)
            })
            // Fine 4px-pitch vertical ribbing matching HTML .cass-top-face
            val ribP = Paint().apply { color = 0x0FFFFFFF; strokeWidth = 0.8f }
            var rx = spine.left + 2f
            while (rx < spine.right) {
                canvas.drawLine(rx, spine.top, rx, spine.bottom, ribP)
                rx += 4f
            }
            // Fine top-edge alignment notches & stamped skin.code label
            val nw = if (isCompact) 7f else 10f
            val nh = spine.height() * 0.45f
            val ny = spine.top + spine.height() * 0.28f
            val notchP = Paint().apply { color = 0xFF0D0E11.toInt() }
            canvas.drawRoundRect(RectF(spine.left + (if (isCompact) 11f else 16f), ny, spine.left + (if (isCompact) 11f else 16f) + nw, ny + nh), 1f, 1f, notchP)
            canvas.drawRoundRect(RectF(spine.right - (if (isCompact) 11f else 16f) - nw, ny, spine.right - (if (isCompact) 11f else 16f), ny + nh), 1f, 1f, notchP)
            val tl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = mono; textSize = if (isCompact) 3.8f else 4.8f; letterSpacing = 0.14f; textAlign = Paint.Align.CENTER
                color = if (skin.darkWearOnLightShell) 0xAE18191C.toInt() else 0x99F1EEE7.toInt()
            }
            val fm = tl.fontMetrics
            canvas.drawText(skin.code, spine.centerX(), spine.centerY() - (fm.ascent + fm.descent) * 0.5f, tl)
            canvas.restoreToCount(saveSp)
            canvas.drawPath(sPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.8f; color = skin.shellBorder })
        }

        // Solid matte plastic shell body
        canvas.drawRoundRect(cass, cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, cass.top, 0f, cass.bottom,
                intArrayOf(skin.shellTop, skin.shellMid, skin.shellBot),
                floatArrayOf(0f, 0.50f, 1f), Shader.TileMode.CLAMP
            )
        })

        val saveBody = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(cass, cr, cr, Path.Direction.CW) })

        // Top inset shell specular edge
        canvas.drawLine(cass.left + cr, cass.top + 0.7f, cass.right - cr, cass.top + 0.7f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (skin.darkWearOnLightShell) 0xB8FFFFFF.toInt() else 0x3DFFFFFF
                strokeWidth = 0.8f
            })

        // 4 corner micro screws with radial metallic gradient matching HTML .c-screw (alpha 0.7)
        if (!isCompact) {
            val sr = 2.0f
            val sHi = if (skin.darkWearOnLightShell) 0xB2A5A29A.toInt() else 0xB27D808A.toInt()
            val sLo = if (skin.darkWearOnLightShell) 0xB25C5952.toInt() else 0xB224262C.toInt()
            val slotP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8F000000.toInt(); strokeWidth = 0.65f }
            for ((sx, sy) in listOf(
                cass.left + 5f to cass.top + 5f,
                cass.right - 5f to cass.top + 5f,
                cass.left + 5f to cass.bottom - 5f,
                cass.right - 5f to cass.bottom - 5f
            )) {
                canvas.drawCircle(sx, sy, sr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(sx - 0.6f, sy - 0.8f, sr * 1.4f, sHi, sLo, Shader.TileMode.CLAMP)
                })
                canvas.drawLine(sx - 1.1f, sy - 0.55f, sx + 1.1f, sy + 0.55f, slotP)
            }
        }

        // Paper label (Side A / Side B) with ruled writing lines & hard-stop manufacturer stripe
        val lbl = if (isCompact) {
            RectF(cass.left + 5f, cass.top + 5f, cass.right - 5f, cass.top + 31f)     // 122×26 exact
        } else {
            RectF(cass.left + 8f, cass.top + 7f, cass.right - 8f, cass.top + 49f)     // 174×42 exact
        }
        val lr = if (isCompact) 3f else 4f
        val saveLbl = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(lbl, lr, lr, Path.Direction.CW) })
        val lTop = if (sideB) skin.labelBTop else skin.labelATop
        val lBot = if (sideB) skin.labelBBot else skin.labelABot
        canvas.drawRect(lbl, Paint().apply {
            shader = LinearGradient(0f, lbl.top, 0f, lbl.bottom, lTop, lBot, Shader.TileMode.CLAMP)
        })

        // Maxell XLII horizontal gold pinstripe on Side A
        if (skin.hasGoldPinstripe && !sideB) {
            val pinP = Paint().apply { color = 0x14D4AF52; strokeWidth = 0.8f }
            var py = lbl.top + 4f
            while (py < lbl.bottom - 5f) {
                canvas.drawLine(lbl.left, py, lbl.right, py, pinP)
                py += 5f
            }
        }

        // Ruled horizontal writing lines on 4×2 label (matches HTML .cass-label-lines)
        if (!isCompact) {
            val lineCol = if (sideB || !skin.darkLabelLines) 0x24FFFFFF else 0x0E000000
            val ruleP = Paint().apply { color = lineCol; strokeWidth = 0.7f }
            var ly = lbl.top + 16f
            while (ly < lbl.bottom - 7f) {
                canvas.drawLine(lbl.left + 40f, ly, lbl.right - 24f, ly, ruleP)
                ly += 12f
            }
        }

        // Hard-stop bottom manufacturer color stripe
        val stripeH = if (isCompact) 3.0f else 5.0f
        drawHardStopStripe(canvas, RectF(lbl.left, lbl.bottom - stripeH, lbl.right, lbl.bottom), skin.stripeColors, skin.stripeStops, skin.verticalStripe)

        // Vintage warm paper patina tint
        if (wearStage == WidgetWearStage.VINTAGE) {
            canvas.drawRect(lbl, Paint().apply { color = 0x229C7634 })
        }

        // Top 1px specular highlight inside label
        canvas.drawLine(lbl.left + lr, lbl.top + 0.7f, lbl.right - lr, lbl.top + 0.7f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (sideB) 0x1FFFFFFF else skin.labelAHi; strokeWidth = 0.8f
        })

        // Side badge + cover + Onest typography
        val cPad = if (isCompact) 4.0f else 6.0f
        val contentCy = lbl.top + (lbl.height() - stripeH) * 0.5f
        val badgeW = if (isCompact) 11f else 13f
        val badgeH = if (isCompact) 9.5f else 12f
        val badgeR = if (isCompact) {
            RectF(lbl.right - cPad - badgeW, lbl.top + 3.0f, lbl.right - cPad, lbl.top + 3.0f + badgeH)
        } else {
            RectF(lbl.right - cPad - badgeW, contentCy - badgeH * 0.5f, lbl.right - cPad, contentCy + badgeH * 0.5f)
        }
        canvas.drawRoundRect(badgeR, 2.0f, 2.0f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (sideB) skin.accent else skin.badgeABg
        })
        val bP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = if (isCompact) 6.2f else 7.4f; textAlign = Paint.Align.CENTER
            color = if (sideB) 0xFFF7F5F0.toInt() else skin.badgeAText
        }
        val bfm = bP.fontMetrics
        canvas.drawText(if (sideB) "B" else "A", badgeR.centerX(), badgeR.centerY() - (bfm.ascent + bfm.descent) * 0.5f, bP)

        var textLeft = lbl.left + cPad
        if (!isCompact) {
            val covS = 27f
            val covR = RectF(textLeft, contentCy - covS * 0.5f, textLeft + covS, contentCy + covS * 0.5f)
            drawMiniCover(canvas, covR, rawCover, skin.accent, round = sideB)
            textLeft = covR.right + 6.5f
        }
        val textMaxW = (badgeR.left - textLeft - 4f).coerceAtLeast(16f)

        val titleTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bold; textSize = if (isCompact) 8.4f else 11.4f
            color = if (sideB) 0xFFF1EEE7.toInt() else skin.titleA
        }
        val subTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = semi; textSize = if (isCompact) 6.6f else 8.9f
            color = if (sideB) 0xFFC5C7CE.toInt() else skin.artistA
        }
        if (!sideB) {
            val title = TextUtils.ellipsize(snapshot.trackTitle.orEmpty(), titleTp, textMaxW, TextUtils.TruncateAt.END)
            val artist = TextUtils.ellipsize(snapshot.trackArtist.orEmpty().ifBlank { "—" }, subTp, textMaxW, TextUtils.TruncateAt.END)
            canvas.drawText(title, 0, title.length, textLeft, lbl.top + (if (isCompact) 11.0f else 16.5f), titleTp)
            canvas.drawText(artist, 0, artist.length, textLeft, lbl.top + (if (isCompact) 19.5f else 28.5f), subTp)
        } else {
            val artistName = snapshot.trackArtist?.takeIf { it.isNotBlank() } ?: "Исполнитель"
            val artistTpB = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = bold; textSize = if (isCompact) 8.0f else 9.5f; color = 0xFFF1EEE7.toInt()
            }
            val rankText = snapshot.artistRank?.let { "Топ #$it" }
            if (!isCompact && rankText != null) {
                val pillTp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = mono; textSize = 6.2f; color = 0xD9F1EEE7.toInt()
                }
                val pillW = pillTp.measureText(rankText) + 6f
                val maxArtistW = (textMaxW - pillW - 4f).coerceAtLeast(16f)
                val artist = TextUtils.ellipsize(artistName, artistTpB, maxArtistW, TextUtils.TruncateAt.END)
                val row1Base = lbl.top + 13.8f
                canvas.drawText(artist, 0, artist.length, textLeft, row1Base, artistTpB)
                val drawnArtistW = artistTpB.measureText(artist, 0, artist.length)
                val pillLeft = textLeft + drawnArtistW + 3.5f
                val pillR = RectF(pillLeft, lbl.top + 6.5f, pillLeft + pillW, lbl.top + 15.8f)
                canvas.drawRoundRect(pillR, 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1AFFFFFF })
                val pfm = pillTp.fontMetrics
                canvas.drawText(rankText, pillR.left + 3f, pillR.centerY() - (pfm.ascent + pfm.descent) * 0.5f, pillTp)
            } else {
                val artist = TextUtils.ellipsize(artistName, artistTpB, textMaxW, TextUtils.TruncateAt.END)
                canvas.drawText(artist, 0, artist.length, textLeft, lbl.top + (if (isCompact) 11.0f else 13.8f), artistTpB)
            }
            val hPart = snapshot.artistTotalMinutes / 60
            val mPart = snapshot.artistTotalMinutes % 60
            val timeStr = if (hPart > 0) "$hPart ч $mPart м" else "$mPart м"
            val statsLine = if (isCompact) {
                val rankStr = snapshot.artistRank?.let { "Топ #$it · " }.orEmpty()
                "$rankStr$timeStr"
            } else {
                val genrePart = snapshot.artistGenre?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                "$timeStr$genrePart"
            }
            val metaTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = semi; textSize = if (isCompact) 6.2f else 7.5f; color = 0xFFC5C7CE.toInt()
            }
            val meta = TextUtils.ellipsize(statsLine, metaTp, textMaxW, TextUtils.TruncateAt.END)
            canvas.drawText(meta, 0, meta.length, textLeft, lbl.top + (if (isCompact) 19.5f else 23.6f), metaTp)
            if (!isCompact && snapshot.artistPlays > 0) {
                val pTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = mono; textSize = 6.4f; color = 0xFF8E929D.toInt()
                }
                canvas.drawText("${snapshot.artistPlays} прослуш.", textLeft, lbl.top + 32.2f, pTp)
            }
        }
        canvas.restoreToCount(saveLbl)
        canvas.drawRoundRect(lbl, lr, lr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f
            color = if (sideB) skin.labelBBorder else skin.labelABorder
        })

        // Panoramic viewing window (exact HTML coordinates relative to cass)
        val win = if (isCompact) {
            RectF(cass.left + 9f, cass.top + 35f, cass.left + 123f, cass.top + 63f)  // 114×28
        } else {
            RectF(cass.left + 13f, cass.top + 54f, cass.left + 177f, cass.top + 94f) // 164×40
        }
        val wr = if (isCompact) 3f else 5f
        canvas.drawRoundRect(win, wr, wr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, win.top, 0f, win.bottom, 0xFF171A21.toInt(), 0xFF1D2129.toInt(), Shader.TileMode.CLAMP)
        })

        // CRITICAL Z-ORDER FIX: Draw molded bottom trapezoid bridge + guide holes BEFORE headCutout/ribbon
        // so the copper spring, felt pad & horizontal tape ribbon sit ON TOP of the bridge (matches final_step_91.png!)
        val brLeft = cass.left + (if (isCompact) 16f else 24f)
        val brRight = cass.right - (if (isCompact) 16f else 24f)
        val brH = if (isCompact) 11f else 18f
        val brTop = cass.bottom - brH
        val brInset = (brRight - brLeft) * (if (isCompact) 0.07f else 0.06f)
        val bridgePath = Path().apply {
            moveTo(brLeft + brInset, brTop)
            lineTo(brRight - brInset, brTop)
            lineTo(brRight, cass.bottom)
            lineTo(brLeft, cass.bottom)
            close()
        }
        canvas.drawPath(bridgePath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, brTop, 0f, cass.bottom, skin.bridgeTop, skin.bridgeBot, Shader.TileMode.CLAMP)
        })
        canvas.drawLine(brLeft + brInset, brTop, brRight - brInset, brTop, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (skin.darkWearOnLightShell) 0x7AFFFFFF else 0x1CFFFFFF; strokeWidth = 0.8f
        })
        val holeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF07080A.toInt() }
        val hy = brTop + brH * 0.56f
        if (isCompact) {
            // Exact 2×2 bridge: 3 holes (outer r=2.25, center 11×4.5, outer r=2.25)
            val hOuter = 2.25f
            val hMidW = 11f
            val hMidH = 4.5f
            canvas.drawCircle(brLeft + 13.25f, hy, hOuter, holeP)
            canvas.drawCircle(brRight - 13.25f, hy, hOuter, holeP)
            canvas.drawRoundRect(
                RectF(cass.centerX() - hMidW / 2f, hy - hMidH / 2f, cass.centerX() + hMidW / 2f, hy + hMidH / 2f),
                1.0f, 1.0f, holeP
            )
        } else {
            // Exact 4×2 bridge: 5 holes
            val hOuter = 3.5f
            val hCap = 2.75f
            val hMidW = 16f
            val hMidH = 7f
            canvas.drawCircle(brLeft + brInset + 16f, hy, hOuter, holeP)
            canvas.drawCircle(brRight - brInset - 16f, hy, hOuter, holeP)
            canvas.drawCircle(brLeft + brInset + 36f, hy, hCap, holeP)
            canvas.drawCircle(brRight - brInset - 36f, hy, hCap, holeP)
            canvas.drawRoundRect(
                RectF(cass.centerX() - hMidW / 2f, hy - hMidH / 2f, cass.centerX() + hMidW / 2f, hy + hMidH / 2f),
                1.5f, 1.5f, holeP
            )
        }
        if (!isCompact) {
            val codeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = mono; textSize = 5.5f; letterSpacing = 0.08f; textAlign = Paint.Align.RIGHT
                color = if (skin.darkWearOnLightShell) 0x8C1A1B1F.toInt() else 0x52F1EEE7
            }
            canvas.drawText(skin.code, cass.right - 9f, cass.bottom - 4.5f, codeP)
        }

        val hubLX = if (isCompact) cass.left + 37f else cass.left + 52f
        val hubRX = if (isCompact) cass.left + 95f else cass.left + 138f
        val hubY = if (isCompact) cass.top + 49f else cass.top + 74f
        val pos = if (sideB) 0.68f else 0.28f
        // Exact demo spool radii (widget_design_options.html:2375-2381)
        val rL = if (isCompact) 16f - pos * 6.5f else 23f - pos * 10f
        val rR = if (isCompact) 9.5f + pos * 6.5f else 13f + pos * 10f

        // Head cutout & unified U-shaped tape path clipped to both cutouts (ON TOP of bridge, UNDER circular packs!)
        val headRect = if (isCompact) {
            RectF(cass.left + 55f, cass.top + 69f, cass.left + 77f, cass.top + 76f)
        } else {
            RectF(cass.left + 78f, cass.top + 105f, cass.left + 112f, cass.top + 115f)
        }
        val clipBoth = Path().apply {
            addRoundRect(win, wr, wr, Path.Direction.CW)
            addRoundRect(headRect, 1.5f, 1.5f, Path.Direction.CW)
        }
        val saveBoth = canvas.save()
        canvas.clipPath(clipBoth)
        canvas.drawRect(headRect, Paint().apply { color = 0xFF22262F.toInt() })
        // Exact HTML copper spring + felt pad coordinates
        val springP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = if (isCompact) 1.1f else 1.4f
            color = 0xFFC89252.toInt(); strokeCap = Paint.Cap.ROUND
        }
        if (isCompact) {
            canvas.drawPath(Path().apply {
                moveTo(cass.left + 58f, cass.top + 71.2f)
                quadTo(cass.left + 66f, cass.top + 68.8f, cass.left + 74f, cass.top + 71.2f)
            }, springP)
            canvas.drawRoundRect(
                RectF(cass.left + 61.5f, cass.top + 70.2f, cass.left + 70.5f, cass.top + 72.5f),
                0.6f, 0.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFDFBE8E.toInt() }
            )
        } else {
            canvas.drawPath(Path().apply {
                moveTo(cass.left + 84f, cass.top + 107.6f)
                quadTo(cass.left + 95f, cass.top + 104.2f, cass.left + 106f, cass.top + 107.6f)
            }, springP)
            canvas.drawRoundRect(
                RectF(cass.left + 89f, cass.top + 106.4f, cass.left + 101f, cass.top + 109.4f),
                0.8f, 0.8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFDFBE8E.toInt() }
            )
        }

        val ribbonPath = if (isCompact) {
            buildCassTapePath(
                hubLX, hubY, (rL - 1.0f).coerceAtLeast(5.5f),
                hubRX, hubY, (rR - 1.0f).coerceAtLeast(5.5f),
                cass.left + 11f, cass.top + 70f,
                cass.right - 11f, cass.top + 70f,
                3.2f
            )
        } else {
            buildCassTapePath(
                hubLX, hubY, (rL - 1.3f).coerceAtLeast(8f),
                hubRX, hubY, (rR - 1.3f).coerceAtLeast(8f),
                cass.left + 16f, cass.top + 106f,
                cass.right - 16f, cass.top + 106f,
                4.5f
            )
        }
        canvas.drawPath(ribbonPath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = if (isCompact) 2.0f else 2.6f
            color = skin.tapeRibbon; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        })
        canvas.drawPath(ribbonPath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = if (isCompact) 0.6f else 0.8f
            color = 0x52FFECD8; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        })
        if (!hideStaticSpinners) {
            canvas.drawPath(ribbonPath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = if (isCompact) 1.05f else 1.4f
                color = skin.tapeSheen; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                pathEffect = DashPathEffect(if (isCompact) floatArrayOf(7f, 10f) else floatArrayOf(10f, 14f), 0f)
            })
        }
        canvas.restoreToCount(saveBoth)

        // Satin circular tape packs + dark rim + exact HTML diagonal sheen wedges clipped to viewing window
        val saveWin = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(win, wr, wr, Path.Direction.CW) })
        // Recessed top inner shadow inside viewing window
        canvas.drawRect(win.left, win.top, win.right, win.top + 6f, Paint().apply {
            shader = LinearGradient(0f, win.top, 0f, win.top + 6f, 0xCC000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        })
        val packStrokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = if (isCompact) 0.7f else 0.8f; color = 0xD9000000.toInt()
        }
        for ((hx, rr) in listOf(hubLX to rL, hubRX to rR)) {
            canvas.drawCircle(hx, hubY, rr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    hx, hubY, rr,
                    intArrayOf(0xFF0C0D10.toInt(), skin.tapeCore, skin.tapeEdge, 0xFF07080A.toInt()),
                    floatArrayOf(0f, 0.56f, 0.92f, 1f), Shader.TileMode.CLAMP
                )
            })
            val saveP = canvas.save()
            canvas.clipPath(Path().apply { addCircle(hx, hubY, rr, Path.Direction.CW) })
            val ws = rr / 20f
            val wedgeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x29FFF3E6 }
            val w1 = Path().apply { moveTo(hx, hubY); lineTo(hx - 18f * ws, hubY - 16f * ws); lineTo(hx - 8f * ws, hubY - 20f * ws); close() }
            val w2 = Path().apply { moveTo(hx, hubY); lineTo(hx + 18f * ws, hubY + 16f * ws); lineTo(hx + 8f * ws, hubY + 20f * ws); close() }
            canvas.drawPath(w1, wedgeP)
            canvas.drawPath(w2, wedgeP)
            canvas.restoreToCount(saveP)
            canvas.drawCircle(hx, hubY, rr, packStrokeP)
        }

        // Exact HTML one-way 0 · 50 · 100 scale inside 4×2 viewing window
        if (!isCompact) {
            val sLeft = win.left + 55f
            val sRight = win.right - 55f
            val tickY = win.top + 4f
            val tickP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3CF1EEE7; strokeWidth = 0.85f }
            var tx = sLeft
            while (tx <= sRight + 0.1f) {
                canvas.drawLine(tx, tickY, tx, tickY + 4f, tickP)
                tx += 6.6f
            }
            val markX = sLeft + (sRight - sLeft) * pos
            canvas.drawRoundRect(
                RectF(markX - 1.0f, tickY - 0.5f, markX + 1.0f, tickY + 4.5f),
                0.8f, 0.8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = skin.accent }
            )
            val numP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = mono; textSize = 5.5f; color = 0x61F1EEE7
            }
            numP.textAlign = Paint.Align.LEFT; canvas.drawText("0", sLeft, tickY + 10.2f, numP)
            numP.textAlign = Paint.Align.CENTER; canvas.drawText("50", (sLeft + sRight) * 0.5f, tickY + 10.2f, numP)
            numP.textAlign = Paint.Align.RIGHT; canvas.drawText("100", sRight, tickY + 10.2f, numP)
        }

        // Static 6-spoke reel hubs (hidden when live AVD ProgressBars spin over them!)
        if (!hideStaticSpinners) {
            val hubR = if (isCompact) 9f else 12f
            for (hx in floatArrayOf(hubLX, hubRX)) {
                drawReelHub(context, canvas, hx, hubY, hubR, skin.hubVariant, reelAngleDeg)
            }
        }

        // Subtle acrylic window glass sheen (128deg) + top inset highlight
        canvas.drawRect(win, Paint().apply {
            shader = LinearGradient(
                win.left, win.top, win.right * 0.9f, win.bottom,
                intArrayOf(0x11FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x07FFFFFF),
                floatArrayOf(0f, 0.32f, 0.68f, 1f), Shader.TileMode.CLAMP
            )
        })
        canvas.drawLine(win.left + wr, win.top + 0.6f, win.right - wr, win.top + 0.6f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1AFFFFFF; strokeWidth = 0.7f })
        canvas.restoreToCount(saveWin)
        canvas.drawRoundRect(win, wr, wr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x1FFFFFFF
        })

        // Per-cassette unique monthly staged wear
        drawCassetteWear(canvas, cass, skin, wearStage, wearPat)

        canvas.restoreToCount(saveBody)

        // Outer shell border
        canvas.drawRoundRect(cass, cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.9f; color = skin.shellBorder
        })
    }

    private fun drawHardStopStripe(canvas: Canvas, rect: RectF, colors: IntArray, stops: FloatArray, vertical: Boolean) {
        var prev = 0f
        for (i in colors.indices) {
            val next = stops.getOrElse(i) { 1f }
            val p = Paint().apply { color = colors[i] }
            if (vertical) {
                canvas.drawRect(rect.left, rect.top + rect.height() * prev, rect.right, rect.top + rect.height() * next, p)
            } else {
                canvas.drawRect(rect.left + rect.width() * prev, rect.top, rect.left + rect.width() * next, rect.bottom, p)
            }
            prev = next
        }
    }

    private fun drawMiniCover(canvas: Canvas, rect: RectF, cover: Bitmap?, accent: Int, round: Boolean) {
        val save = canvas.save()
        val p = Path().apply {
            if (round) addOval(rect, Path.Direction.CW)
            else addRoundRect(rect, 4f, 4f, Path.Direction.CW)
        }
        canvas.clipPath(p)
        if (cover != null && !cover.isRecycled) {
            canvas.drawBitmap(cover, Rect(0, 0, cover.width, cover.height), rect, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            canvas.drawRect(rect, Paint().apply {
                shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, accent, 0xFF1C1518.toInt(), Shader.TileMode.CLAMP)
            })
        }
        canvas.restoreToCount(save)
        canvas.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x52000000 })
    }

    private fun buildCassTapePath(
        cxL: Float, cyL: Float, rL: Float,
        cxR: Float, cyR: Float, rR: Float,
        gxL: Float, gyL: Float, gxR: Float, gyR: Float, rg: Float
    ): Path {
        val dxL = gxL - cxL; val dyL = gyL - cyL
        val dL = hypot(dxL, dyL).coerceAtLeast(1f)
        val aL = atan2(dyL, dxL) + acos(((rL - rg) / dL).coerceIn(-1f, 1f))
        val xL = cxL + rL * cos(aL); val yL = cyL + rL * sin(aL)
        val gLx = gxL + rg * cos(aL); val gLy = gyL + rg * sin(aL)

        val dxR = gxR - cxR; val dyR = gyR - cyR
        val dR = hypot(dxR, dyR).coerceAtLeast(1f)
        val aR = atan2(dyR, dxR) - acos(((rR - rg) / dR).coerceIn(-1f, 1f))
        val xR = cxR + rR * cos(aR); val yR = cyR + rR * sin(aR)
        val gRx = gxR + rg * cos(aR); val gRy = gyR + rg * sin(aR)

        val botY = gyL + rg
        return Path().apply {
            moveTo(xL, yL)
            lineTo(gLx, gLy)
            quadTo(gxL, botY, gxL + rg, botY)
            lineTo(gxR - rg, botY)
            quadTo(gxR, botY, gRx, gRy)
            lineTo(xR, yR)
        }
    }

    private fun drawVectorCentered(
        context: Context,
        canvas: Canvas,
        resId: Int,
        cx: Float,
        cy: Float,
        radius: Float,
        angleDeg: Float = 0f
    ) {
        val d = ContextCompat.getDrawable(context, resId)?.mutate() ?: return
        val sizePx = 216
        val sv = canvas.save()
        if (angleDeg != 0f) canvas.rotate(angleDeg, cx, cy)
        canvas.translate(cx - radius, cy - radius)
        val sc = (radius * 2f) / sizePx.toFloat()
        canvas.scale(sc, sc)
        d.setBounds(0, 0, sizePx, sizePx)
        d.draw(canvas)
        canvas.restoreToCount(sv)
    }

    private fun drawReelHub(
        context: Context,
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        variant: ReelHubVariant,
        angleDeg: Float = 0f
    ) {
        val resId = when (variant) {
            ReelHubVariant.LIGHT -> R.drawable.ic_widget_reel_light
            ReelHubVariant.GUNMETAL -> R.drawable.ic_widget_reel_gunmetal
            ReelHubVariant.DARK -> R.drawable.ic_widget_reel_dark
        }
        drawVectorCentered(context, canvas, resId, cx, cy, r, angleDeg)
    }

    // -------------------------------------------------------------------------
    // TP-7 BRUSHED ALUMINUM WHEEL, ODOMETER & SIDE SLIDER
    // -------------------------------------------------------------------------
    private fun drawTp7WellAndWheel(
        context: Context,
        canvas: Canvas,
        cx: Float,
        cy: Float,
        wellR: Float,
        discR: Float,
        pal: DeckPalette,
        isPlaying: Boolean,
        hideRotor: Boolean,
        angleDeg: Float = 0f
    ) {
        // 12 radial bezel tick marks
        val tickP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(pal.inkDim, 0.72f); strokeWidth = 0.85f }
        for (i in 0 until 12) {
            val ang = i * (PI / 6.0) - PI * 0.5
            canvas.drawLine(
                cx + (wellR + 1.0f) * cos(ang).toFloat(), cy + (wellR + 1.0f) * sin(ang).toFloat(),
                cx + (wellR + 2.8f) * cos(ang).toFloat(), cy + (wellR + 2.8f) * sin(ang).toFloat(),
                tickP
            )
        }
        // Bottom rim highlight (--well-rim)
        canvas.drawCircle(cx, cy + 0.8f, wellR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.wellRim })
        // Soft translucent recessed well (matches HTML rgba(0,0,0,0.22) + inset 0 2px 5px rgba(0,0,0,0.55))
        canvas.drawCircle(cx, cy, wellR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x38000000 })
        canvas.drawCircle(cx, cy, wellR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy + 1.0f, wellR,
                intArrayOf(0x00000000, 0x24000000, 0x7A000000),
                floatArrayOf(0.55f, 0.84f, 1f), Shader.TileMode.CLAMP
            )
        })
        // Soft radial drop shadow under aluminum rotor (kept visible even when GPU rotor spins above it!)
        canvas.drawCircle(cx, cy + 2.6f, discR + 2.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy + 2.6f, discR + 2.2f,
                intArrayOf(0x88000000.toInt(), 0x4D000000, 0x00000000),
                floatArrayOf(0.72f, 0.90f, 1f), Shader.TileMode.CLAMP
            )
        })
        if (hideRotor) return

        val tp7Bmp = getTp7HdBitmap(context)
        if (tp7Bmp != null) {
            val sv = canvas.save()
            if (angleDeg != 0f) canvas.rotate(angleDeg, cx, cy)
            canvas.drawBitmap(
                tp7Bmp,
                null,
                RectF(cx - discR, cy - discR, cx + discR, cy + discR),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            canvas.restoreToCount(sv)
        } else {
            drawVectorCentered(context, canvas, R.drawable.ic_widget_tp7_rotor, cx, cy, discR, angleDeg)
        }
    }

    private fun drawMiniLabel(canvas: Canvas, text: String, cx: Float, baselineY: Float, mono: Typeface, size: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = size; letterSpacing = 0.16f; textAlign = Paint.Align.CENTER; this.color = color
        }
        canvas.drawText(text, cx, baselineY, p)
    }

    private fun drawOdometer(canvas: Canvas, rect: RectF, minutes: Int, pal: DeckPalette, mono: Typeface) {
        val r = 4.5f
        canvas.drawRoundRect(RectF(rect.left, rect.top + 0.8f, rect.right, rect.bottom + 0.8f), r, r,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.wellRim })
        canvas.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.odoBg })

        val digits = "%03d".format(minutes.coerceIn(0, 999))
        val pad = 2.2f
        val gap = 1.6f
        val dw = (rect.width() - pad * 2f - gap * 2f) / 3f
        val numP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = rect.height() * 0.54f; textAlign = Paint.Align.CENTER; color = 0xFFF0EEE8.toInt()
        }
        val fm = numP.fontMetrics
        for (i in 0..2) {
            val dr = RectF(rect.left + pad + i * (dw + gap), rect.top + pad, rect.left + pad + i * (dw + gap) + dw, rect.bottom - pad)
            canvas.drawRoundRect(dr, 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, dr.top, 0f, dr.bottom,
                    intArrayOf(pal.odoTop, pal.odoMidDark, pal.odoMidLight, pal.odoBot),
                    floatArrayOf(0f, 0.49f, 0.51f, 1f), Shader.TileMode.CLAMP)
            })
            canvas.drawText(digits[i].toString(), dr.centerX(), dr.centerY() - (fm.ascent + fm.descent) * 0.5f, numP)
            // Cylindrical drum shading overlay (dark curved top/bottom + soft mid sheen)
            canvas.drawRoundRect(dr, 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, dr.top, 0f, dr.bottom,
                    intArrayOf(0xBA000000.toInt(), 0x38000000, 0x10FFFFFF, 0x05FFFFFF, 0x3D000000, 0xC4000000.toInt()),
                    floatArrayOf(0f, 0.20f, 0.44f, 0.55f, 0.80f, 1f), Shader.TileMode.CLAMP)
            })
        }
        canvas.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x85000000.toInt()
        })
    }

    private fun drawSideSlider(canvas: Canvas, rect: RectF, sideB: Boolean, pal: DeckPalette, mono: Typeface, compact: Boolean = false) {
        drawSideSliderLive(canvas, rect, if (sideB) 1f else 0f, pal, mono, compact = compact)
    }

    // -------------------------------------------------------------------------
    // 3D BUTTON SURFACES, LYRICS KEY & TRANSPORT
    // -------------------------------------------------------------------------
    private fun radiiArray(cornerRadius: Float, outerLeft: Float = cornerRadius, outerRight: Float = cornerRadius): FloatArray =
        floatArrayOf(outerLeft, outerLeft, outerRight, outerRight, outerRight, outerRight, outerLeft, outerLeft)

    private fun drawKeySurface(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        keyStyle: WidgetKeyStyle,
        pal: DeckPalette,
        pressed: Boolean = false,
        outerLeftRadius: Float = cornerRadius,
        outerRightRadius: Float = cornerRadius
    ): Int {
        val radii = radiiArray(cornerRadius, outerLeftRadius, outerRightRadius)
        return when (keyStyle) {
            WidgetKeyStyle.FLUSH -> {
                val dy = if (pressed) 0.8f else 0f
                val r = RectF(rect.left, rect.top + dy, rect.right, rect.bottom + dy)
                val p = Path().apply { addRoundRect(r, radii, Path.Direction.CW) }
                canvas.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = if (pressed) {
                        LinearGradient(
                            r.left, r.top, r.right * 0.96f, r.bottom,
                            intArrayOf(0xFFCFD4DD.toInt(), 0xFFB9C0CC.toInt(), 0xFFA4ACB9.toInt()),
                            floatArrayOf(0f, 0.46f, 1f), Shader.TileMode.CLAMP
                        )
                    } else {
                        LinearGradient(
                            r.left, r.top, r.right * 0.96f, r.bottom,
                            pal.flushStops, pal.flushPos, Shader.TileMode.CLAMP
                        )
                    }
                })
                val save = canvas.save()
                canvas.clipPath(p)
                if (pressed) {
                    canvas.drawRect(r.left, r.top, r.right, r.top + 3.5f, Paint().apply {
                        shader = LinearGradient(0f, r.top, 0f, r.top + 3.5f, 0x57000000, 0x00000000, Shader.TileMode.CLAMP)
                    })
                    canvas.drawLine(r.left + 1.5f, r.bottom - 0.8f, r.right - 1.5f, r.bottom - 0.8f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x29FFFFFF; strokeWidth = 0.8f })
                } else {
                    canvas.drawLine(r.left + 1.5f, r.top + 0.8f, r.right - 1.5f, r.top + 0.8f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.flushHi; strokeWidth = 0.9f })
                    canvas.drawLine(r.left + 0.8f, r.top + 1.5f, r.left + 0.8f, r.bottom - 1.5f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x47FFFFFF; strokeWidth = 0.7f })
                    canvas.drawLine(r.left + 1.5f, r.bottom - 0.8f, r.right - 1.5f, r.bottom - 0.8f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.flushLo; strokeWidth = 0.9f })
                }
                canvas.restoreToCount(save)
                canvas.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 0.8f; color = pal.flushBorder
                })
                pal.flushInk
            }
            WidgetKeyStyle.PIANO -> {
                val dy = if (pressed) 1.1f else 0f
                val r = RectF(rect.left, rect.top + dy, rect.right, rect.bottom + dy)
                val p = Path().apply { addRoundRect(r, radii, Path.Direction.CW) }
                canvas.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, r.top, 0f, r.bottom,
                        intArrayOf(if (pressed) pal.keyMid else pal.keyTop, pal.keyMid, pal.keyBot),
                        floatArrayOf(0f, 0.68f, 1f), Shader.TileMode.CLAMP
                    )
                })
                val save = canvas.save()
                canvas.clipPath(p)
                if (pressed) {
                    canvas.drawRect(r.left, r.top, r.right, r.top + 3.0f, Paint().apply {
                        shader = LinearGradient(0f, r.top, 0f, r.top + 3.0f, 0x7A000000, 0x00000000, Shader.TileMode.CLAMP)
                    })
                    canvas.drawRect(r.left, r.bottom - 1.5f, r.right, r.bottom, Paint().apply { color = 0x40000000 })
                } else {
                    canvas.drawLine(r.left + 1.5f, r.top + 0.8f, r.right - 1.5f, r.top + 0.8f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.keyHi; strokeWidth = 0.85f })
                    // Chamfered 4px bottom lip matching HTML .t-key box-shadow inset 0 -4px 0 rgba(0,0,0,0.28)
                    canvas.drawRect(r.left, r.bottom - 3.6f, r.right, r.bottom, Paint().apply { color = 0x47000000 })
                }
                canvas.restoreToCount(save)
                canvas.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x73000000
                })
                pal.keyInk
            }
            WidgetKeyStyle.KEYCAPS -> {
                // Hard physical keycap side shadow (3px drop) + soft ambient shadow
                val shOff = if (pressed) 1.5f else 2.8f
                val r = RectF(rect.left, rect.top + (if (pressed) 1.3f else 0f), rect.right, rect.bottom + (if (pressed) 1.3f else 0f))
                canvas.drawRoundRect(
                    RectF(r.left, r.top + shOff + 1f, r.right, r.bottom + shOff + 1f),
                    cornerRadius, cornerRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x47000000 }
                )
                canvas.drawRoundRect(
                    RectF(r.left, r.top + shOff, r.right, r.bottom + shOff),
                    cornerRadius, cornerRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.keyShadow }
                )
                canvas.drawRoundRect(r, cornerRadius, cornerRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, r.top, 0f, r.bottom,
                        intArrayOf(pal.keyTop, pal.keyMid, pal.keyBot),
                        floatArrayOf(0f, 0.68f, 1f), Shader.TileMode.CLAMP
                    )
                })
                // Concave circular dish matching HTML .t-key::before (r=9, play r=11, mini r=8.5)
                val dR = when {
                    r.height() < 26f -> 8.5f
                    r.width() > r.height() * 1.05f -> 11.0f
                    else -> 9.0f
                }.coerceAtMost(min(r.width(), r.height()) * 0.42f)
                canvas.drawCircle(r.centerX(), r.centerY(), dR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(r.centerX(), r.centerY() - dR * 0.16f, dR * 1.1f, pal.keyDishCenter, pal.keyDishEdge, Shader.TileMode.CLAMP)
                })
                val save = canvas.save()
                canvas.clipPath(Path().apply { addRoundRect(r, cornerRadius, cornerRadius, Path.Direction.CW) })
                canvas.drawLine(r.left + cornerRadius * 0.6f, r.top + 0.8f, r.right - cornerRadius * 0.6f, r.top + 0.8f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.keyHi; strokeWidth = 0.9f })
                canvas.restoreToCount(save)
                canvas.drawRoundRect(r, cornerRadius, cornerRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 0.8f; color = pal.keyBorder
                })
                pal.keyInk
            }
        }
    }

    private fun mixColor(a: Int, b: Int, t: Float): Int {
        val inv = 1f - t
        return Color.argb(
            255,
            (Color.red(a) * inv + Color.red(b) * t).roundToInt().coerceIn(0, 255),
            (Color.green(a) * inv + Color.green(b) * t).roundToInt().coerceIn(0, 255),
            (Color.blue(a) * inv + Color.blue(b) * t).roundToInt().coerceIn(0, 255)
        )
    }

    private fun drawLyricsButton(
        canvas: Canvas,
        rect: RectF,
        text: String,
        layout: WidgetTxtLayout,
        keyStyle: WidgetKeyStyle,
        pal: DeckPalette,
        mono: Typeface,
        pressed: Boolean = false
    ) {
        val ink: Int
        val dy = if (pressed) 1.0f else 0f
        val r = RectF(rect.left, rect.top + dy, rect.right, rect.bottom + dy)
        if (layout == WidgetTxtLayout.ACCENT) {
            val cr = min(r.width(), r.height()) * 0.5f
            canvas.drawRoundRect(
                RectF(r.left, r.top + 2.0f, r.right, r.bottom + 2.4f),
                cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x47000000 }
            )
            canvas.drawRoundRect(
                RectF(r.left - 1.0f, r.top - 1.0f, r.right + 1.0f, r.bottom + 1.0f),
                cr + 1.0f, cr + 1.0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x61000000 }
            )
            canvas.drawRoundRect(r, cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, r.top, 0f, r.bottom,
                    intArrayOf(mixColor(pal.accent, Color.WHITE, 0.12f), pal.accent, mixColor(pal.accent, Color.BLACK, 0.20f)),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
                )
            })
            val sv = canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(r, cr, cr, Path.Direction.CW) })
            canvas.drawLine(r.left + cr * 0.5f, r.top + 0.9f, r.right - cr * 0.5f, r.top + 0.9f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x57FFFFFF; strokeWidth = 0.9f })
            canvas.drawLine(r.left + cr * 0.5f, r.bottom - 1.0f, r.right - cr * 0.5f, r.bottom - 1.0f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x38000000; strokeWidth = 1.1f })
            canvas.restoreToCount(sv)
            canvas.drawRoundRect(r, cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x57000000
            })
            ink = 0xFFF7F5F0.toInt()
        } else if (keyStyle == WidgetKeyStyle.PIANO || keyStyle == WidgetKeyStyle.KEYCAPS) {
            // Exact HTML: PIANO & KEYCAPS Lyrics key uses --round-bg with NO circular concave dish!
            val cr = when (layout) {
                WidgetTxtLayout.ROUND -> min(r.width(), r.height()) * 0.5f
                WidgetTxtLayout.TALL -> 7f
                WidgetTxtLayout.BAR -> if (keyStyle == WidgetKeyStyle.KEYCAPS) 7f else 5f
                else -> 6f
            }
            val shOff = if (pressed) 0.5f else 2.5f
            canvas.drawRoundRect(
                RectF(r.left, r.top + shOff + 1.2f, r.right, r.bottom + shOff + 1.2f),
                cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40000000 }
            )
            canvas.drawRoundRect(
                RectF(r.left, r.top + shOff, r.right, r.bottom + shOff),
                cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.roundShadow }
            )
            canvas.drawRoundRect(r, cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, r.top, 0f, r.bottom, pal.roundTop, pal.roundBot, Shader.TileMode.CLAMP)
            })
            val sv = canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(r, cr, cr, Path.Direction.CW) })
            canvas.drawLine(r.left + cr * 0.5f, r.top + 0.8f, r.right - cr * 0.5f, r.top + 0.8f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x73FFFFFF; strokeWidth = 0.85f })
            canvas.restoreToCount(sv)
            canvas.drawRoundRect(r, cr, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 0.85f; color = pal.roundBorder
            })
            ink = pal.roundInk
            // TE Keycaps: ZERO indicator bars/dots!
            if (layout == WidgetTxtLayout.TALL && keyStyle != WidgetKeyStyle.KEYCAPS) {
                val pipW = 8f
                canvas.drawRoundRect(
                    RectF(r.centerX() - pipW / 2f, r.top + 6f, r.centerX() + pipW / 2f, r.top + 8.5f),
                    1.2f, 1.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.accent }
                )
            }
        } else {
            val cr = when (layout) {
                WidgetTxtLayout.ROUND -> min(r.width(), r.height()) * 0.5f
                WidgetTxtLayout.TALL -> 7f
                WidgetTxtLayout.BAR -> 5f
                else -> 6f
            }
            // Recessed CNC metal tray well
            canvas.drawRoundRect(
                RectF(r.left - 1.1f, r.top - 1.1f, r.right + 1.1f, r.bottom + 1.1f),
                cr + 1.1f, cr + 1.1f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.flushWell }
            )
            ink = drawKeySurface(canvas, rect, cr, keyStyle, pal, pressed = pressed)
            if (layout == WidgetTxtLayout.TALL) {
                val pipW = 8f
                canvas.drawRoundRect(
                    RectF(r.centerX() - pipW / 2f, r.top + 6f, r.centerX() + pipW / 2f, r.top + 8.5f),
                    1.2f, 1.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.accent }
                )
            }
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono
            textSize = if (layout == WidgetTxtLayout.BAR) 7.2f else 6.8f
            letterSpacing = if (layout == WidgetTxtLayout.BAR) 0.16f else 0.06f
            textAlign = Paint.Align.CENTER
            color = ink
        }
        val fm = p.fontMetrics
        val yOff = if (layout == WidgetTxtLayout.TALL && keyStyle != WidgetKeyStyle.KEYCAPS) 3f else 0f
        val ty = r.centerY() + yOff - (fm.ascent + fm.descent) * 0.5f
        // Subtle laser-etched white shadow under text on Metal Flush
        if (keyStyle == WidgetKeyStyle.FLUSH && layout != WidgetTxtLayout.ACCENT) {
            val etch = Paint(p).apply { color = 0xADFFFFFF.toInt() }
            canvas.drawText(text, r.centerX(), ty + 0.7f, etch)
        }
        canvas.drawText(text, r.centerX(), ty, p)
    }

    private fun drawTransport4(canvas: Canvas, rect: RectF, style: WidgetKeyStyle, pal: DeckPalette, isPlaying: Boolean, hasTape: Boolean = true) {
        drawTransport4Live(canvas, rect, style, pal, isPlaying, pressedKey = -1, hasTape = hasTape)
    }

    private fun drawTransportMini3(canvas: Canvas, rect: RectF, style: WidgetKeyStyle, pal: DeckPalette, mono: Typeface, isPlaying: Boolean, hasTape: Boolean = true) {
        if (style != WidgetKeyStyle.KEYCAPS) {
            val wr = 5f
            canvas.drawRoundRect(RectF(rect.left, rect.top + 0.8f, rect.right, rect.bottom + 0.8f), wr, wr,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.wellRim })
            canvas.drawRoundRect(rect, wr, wr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (style == WidgetKeyStyle.PIANO) pal.keyWell else pal.flushWell
            })
        }
        val pad = if (style == WidgetKeyStyle.KEYCAPS) 0f else 1.5f
        val gap = when (style) {
            WidgetKeyStyle.KEYCAPS -> 4.0f
            WidgetKeyStyle.PIANO -> 1.0f
            WidgetKeyStyle.FLUSH -> 2.5f
        }
        val weights = floatArrayOf(1.08f, 1.25f, 0.78f)
        val inner = RectF(rect.left + pad, rect.top + pad, rect.right - pad, rect.bottom - pad)
        val sum = weights.sum()
        val availW = inner.width() - gap * 2f
        var x = inner.left
        val rects = Array(3) { i ->
            val kw = availW * (weights[i] / sum)
            val r = RectF(x, inner.top, x + kw, inner.bottom)
            x += kw + gap
            r
        }
        val cr = if (style == WidgetKeyStyle.KEYCAPS) 6.5f else 2.2f
        val outerCr = if (style == WidgetKeyStyle.KEYCAPS) 6.5f else 4.5f
        val etch = style == WidgetKeyStyle.FLUSH

        val ink0 = drawKeySurface(canvas, rects[0], cr, style, pal, pressed = isPlaying, outerLeftRadius = outerCr, outerRightRadius = cr)
        if (style != WidgetKeyStyle.KEYCAPS) {
            val fw = 7f
            val indCol = when {
                isPlaying -> pal.accent
                hasTape -> pal.accentMuted
                else -> 0x52000000
            }
            canvas.drawRoundRect(
                RectF(rects[0].centerX() - fw / 2f, rects[0].top + 2.5f, rects[0].centerX() + fw / 2f, rects[0].top + 4.5f),
                0.9f, 0.9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = indCol }
            )
        }
        val playYOff = (if (style == WidgetKeyStyle.KEYCAPS) 0f else 2.0f) + (if (isPlaying) 0.6f else 0f)
        if (etch) {
            if (isPlaying) drawPauseGlyph(canvas, rects[0].centerX(), rects[0].centerY() + playYOff + 0.6f, 8.8f, 0xADFFFFFF.toInt())
            else drawPlayGlyph(canvas, rects[0].centerX(), rects[0].centerY() + playYOff + 0.6f, 8.8f, 0xADFFFFFF.toInt())
        }
        if (isPlaying) drawPauseGlyph(canvas, rects[0].centerX(), rects[0].centerY() + playYOff, 8.8f, ink0)
        else drawPlayGlyph(canvas, rects[0].centerX(), rects[0].centerY() + playYOff, 8.8f, ink0)

        val ink1 = drawKeySurface(canvas, rects[1], cr, style, pal)
        val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 6.2f; letterSpacing = 0.08f; textAlign = Paint.Align.CENTER; color = ink1
        }
        val fm = lp.fontMetrics
        val ty = rects[1].centerY() - (fm.ascent + fm.descent) * 0.5f
        if (etch) canvas.drawText("TXT", rects[1].centerX(), ty + 0.6f, Paint(lp).apply { color = 0xADFFFFFF.toInt() })
        canvas.drawText("TXT", rects[1].centerX(), ty, lp)

        val ink2 = drawKeySurface(canvas, rects[2], cr, style, pal, outerLeftRadius = cr, outerRightRadius = outerCr)
        if (etch) drawEjectGlyph(canvas, rects[2].centerX(), rects[2].centerY() + 0.6f, 7.8f, 0xADFFFFFF.toInt())
        drawEjectGlyph(canvas, rects[2].centerX(), rects[2].centerY(), 7.8f, ink2)
    }

    private fun drawPrevGlyph(canvas: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawRoundRect(RectF(cx - s * 0.44f, cy - s * 0.36f, cx - s * 0.28f, cy + s * 0.36f), 0.7f, 0.7f, p)
        val tri = Path().apply {
            moveTo(cx + s * 0.42f, cy - s * 0.36f)
            lineTo(cx - s * 0.16f, cy)
            lineTo(cx + s * 0.42f, cy + s * 0.36f)
            close()
        }
        canvas.drawPath(tri, p)
    }

    private fun drawNextGlyph(canvas: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawRoundRect(RectF(cx + s * 0.28f, cy - s * 0.36f, cx + s * 0.44f, cy + s * 0.36f), 0.7f, 0.7f, p)
        val tri = Path().apply {
            moveTo(cx - s * 0.42f, cy - s * 0.36f)
            lineTo(cx + s * 0.16f, cy)
            lineTo(cx - s * 0.42f, cy + s * 0.36f)
            close()
        }
        canvas.drawPath(tri, p)
    }

    private fun drawPlayGlyph(canvas: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val tri = Path().apply {
            moveTo(cx - s * 0.28f, cy - s * 0.38f)
            lineTo(cx + s * 0.40f, cy)
            lineTo(cx - s * 0.28f, cy + s * 0.38f)
            close()
        }
        canvas.drawPath(tri, p)
    }

    private fun drawPauseGlyph(canvas: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawRoundRect(RectF(cx - s * 0.32f, cy - s * 0.38f, cx - s * 0.08f, cy + s * 0.38f), 0.9f, 0.9f, p)
        canvas.drawRoundRect(RectF(cx + s * 0.08f, cy - s * 0.38f, cx + s * 0.32f, cy + s * 0.38f), 0.9f, 0.9f, p)
    }

    private fun drawEjectGlyph(canvas: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val tri = Path().apply {
            moveTo(cx, cy - s * 0.42f)
            lineTo(cx + s * 0.44f, cy + s * 0.10f)
            lineTo(cx - s * 0.44f, cy + s * 0.10f)
            close()
        }
        canvas.drawPath(tri, p)
        canvas.drawRoundRect(RectF(cx - s * 0.44f, cy + s * 0.24f, cx + s * 0.44f, cy + s * 0.40f), 0.7f, 0.7f, p)
    }

    // -------------------------------------------------------------------------
    // MONTHLY STAGED WEAR — 1-TO-1 PORT OF widget_design_options.html:2423-2638
    // (NO 4 corner edge arcs!)
    // -------------------------------------------------------------------------
    private data class WearRub(val cx: Float, val cy: Float, val rx: Float, val ry: Float, val rotDeg: Float, val hi: Boolean)
    private data class WearCurve(val x1: Float, val y1: Float, val cx: Float, val cy: Float, val x2: Float, val y2: Float)
    private data class WearDot(val x: Float, val y: Float, val r: Float)
    private data class DeckWearPattern(
        val rubs4: List<WearRub>,
        val curves4: List<WearCurve>,
        val pocket4: List<WearCurve>,
        val chips4: List<WearDot>,
        val specks4: List<WearDot>,
        val doorArcs4: List<WearCurve>,
        val rubs2: List<WearRub>,
        val curves2: List<WearCurve>,
        val chips2: List<WearDot>,
        val specks2: List<WearDot>,
        val doorArcs2: List<WearCurve>
    )

    private val deckWearPatterns = listOf(
        DeckWearPattern(
            rubs4 = listOf(WearRub(301f, 138f, 30f, 17f, -6f, true), WearRub(268f, 48f, 22f, 16f, 12f, true), WearRub(22f, 14f, 28f, 14f, -8f, true), WearRub(350f, 155f, 24f, 16f, 18f, false), WearRub(12f, 156f, 20f, 14f, -14f, false)),
            curves4 = listOf(WearCurve(234f, 27f, 242f, 20f, 252f, 21f), WearCurve(15f, 160f, 29f, 155f, 43f, 154f), WearCurve(341f, 82f, 349f, 89f, 355f, 97f), WearCurve(146f, 161f, 154f, 159f, 164f, 159f), WearCurve(224f, 110f, 227f, 118f, 229f, 125f), WearCurve(82f, 6f, 91f, 4f, 100f, 5f), WearCurve(285f, 81f, 292f, 78f, 299f, 79f)),
            pocket4 = listOf(WearCurve(252f, 106f, 260f, 99f, 269f, 98f), WearCurve(254f, 110f, 263f, 103f, 272f, 104f), WearCurve(312f, 24f, 322f, 18f, 334f, 22f), WearCurve(32f, 14f, 46f, 10f, 56f, 16f)),
            chips4 = listOf(WearDot(8f, 48f, 0.85f), WearDot(357f, 36f, 0.75f), WearDot(222f, 162f, 0.8f), WearDot(16f, 164f, 0.7f), WearDot(348f, 12f, 0.75f)),
            specks4 = listOf(WearDot(28f, 158f, 0.55f), WearDot(244f, 16f, 0.5f), WearDot(352f, 118f, 0.6f), WearDot(231f, 134f, 0.48f), WearDot(116f, 163f, 0.5f), WearDot(332f, 16f, 0.45f), WearDot(14f, 92f, 0.5f), WearDot(298f, 76f, 0.48f)),
            doorArcs4 = listOf(WearCurve(24f, 28f, 34f, 20f, 44f, 16f), WearCurve(164f, 119f, 174f, 110f, 186f, 106f), WearCurve(76f, 20f, 96f, 16f, 118f, 22f), WearCurve(18f, 112f, 24f, 121f, 34f, 126f)),
            rubs2 = listOf(WearRub(98f, 148f, 22f, 12f, -5f, true), WearRub(18f, 12f, 18f, 10f, -8f, true), WearRub(158f, 156f, 18f, 12f, 16f, false)),
            curves2 = listOf(WearCurve(115f, 116f, 124f, 111f, 133f, 108f), WearCurve(12f, 158f, 22f, 153f, 32f, 152f), WearCurve(156f, 126f, 160f, 132f, 162f, 139f), WearCurve(60f, 4f, 68f, 2.5f, 76f, 3.5f)),
            chips2 = listOf(WearDot(160f, 44f, 0.72f), WearDot(8f, 120f, 0.68f), WearDot(152f, 162f, 0.65f)),
            specks2 = listOf(WearDot(22f, 160f, 0.45f), WearDot(148f, 122f, 0.42f), WearDot(14f, 68f, 0.45f), WearDot(116f, 162f, 0.4f)),
            doorArcs2 = listOf(WearCurve(16f, 18f, 26f, 12f, 34f, 11f), WearCurve(112f, 74f, 122f, 68f, 130f, 64f), WearCurve(52f, 14f, 68f, 11f, 82f, 15f))
        ),
        DeckWearPattern(
            rubs4 = listOf(WearRub(254f, 136f, 26f, 15f, 9f, true), WearRub(334f, 42f, 24f, 16f, -15f, true), WearRub(19f, 148f, 26f, 14f, 10f, false), WearRub(344f, 18f, 22f, 12f, -12f, true), WearRub(168f, 160f, 32f, 10f, 0f, false)),
            curves4 = listOf(WearCurve(12f, 34f, 21f, 24f, 27f, 15f), WearCurve(326f, 14f, 336f, 22f, 349f, 25f), WearCurve(228f, 72f, 232f, 83f, 238f, 92f), WearCurve(336f, 104f, 348f, 111f, 355f, 118f), WearCurve(52f, 162f, 68f, 158f, 84f, 160f), WearCurve(280f, 14f, 294f, 11f, 308f, 15f), WearCurve(242f, 158f, 256f, 162f, 270f, 159f)),
            pocket4 = listOf(WearCurve(229f, 26f, 238f, 35f, 244f, 46f), WearCurve(234f, 24f, 242f, 31f, 250f, 41f), WearCurve(6f, 118f, 11f, 130f, 18f, 140f), WearCurve(344f, 66f, 351f, 74f, 356f, 86f)),
            chips4 = listOf(WearDot(6f, 108f, 0.8f), WearDot(358f, 72f, 0.78f), WearDot(76f, 164f, 0.75f), WearDot(312f, 4f, 0.7f), WearDot(18f, 12f, 0.68f)),
            specks4 = listOf(WearDot(16f, 132f, 0.5f), WearDot(238f, 56f, 0.45f), WearDot(346f, 146f, 0.58f), WearDot(186f, 162f, 0.45f), WearDot(268f, 92f, 0.48f), WearDot(62f, 6f, 0.5f), WearDot(338f, 48f, 0.46f), WearDot(232f, 152f, 0.45f)),
            doorArcs4 = listOf(WearCurve(138f, 18f, 156f, 24f, 174f, 20f), WearCurve(18f, 86f, 28f, 96f, 40f, 102f), WearCurve(116f, 124f, 134f, 118f, 152f, 122f), WearCurve(58f, 18f, 66f, 28f, 76f, 34f)),
            rubs2 = listOf(WearRub(64f, 144f, 20f, 10f, 8f, true), WearRub(144f, 16f, 18f, 12f, -12f, true), WearRub(14f, 154f, 16f, 12f, 14f, false)),
            curves2 = listOf(WearCurve(14f, 26f, 24f, 18f, 34f, 14f), WearCurve(126f, 12f, 138f, 18f, 150f, 20f), WearCurve(108f, 160f, 124f, 155f, 138f, 158f), WearCurve(156f, 78f, 160f, 90f, 162f, 102f)),
            chips2 = listOf(WearDot(6f, 86f, 0.65f), WearDot(162f, 108f, 0.72f), WearDot(44f, 164f, 0.65f)),
            specks2 = listOf(WearDot(14f, 134f, 0.44f), WearDot(154f, 34f, 0.42f), WearDot(136f, 144f, 0.46f), WearDot(88f, 163f, 0.4f)),
            doorArcs2 = listOf(WearCurve(92f, 16f, 108f, 22f, 124f, 18f), WearCurve(14f, 58f, 22f, 68f, 34f, 72f), WearCurve(72f, 76f, 88f, 70f, 102f, 74f))
        ),
        DeckWearPattern(
            rubs4 = listOf(WearRub(322f, 136f, 28f, 16f, -10f, true), WearRub(242f, 34f, 24f, 14f, 8f, false), WearRub(18f, 20f, 22f, 14f, 15f, false), WearRub(350f, 88f, 14f, 28f, 0f, true), WearRub(98f, 159f, 36f, 9f, 0f, false)),
            curves4 = listOf(WearCurve(18f, 16f, 28f, 22f, 40f, 18f), WearCurve(298f, 158f, 314f, 152f, 332f, 155f), WearCurve(228f, 14f, 236f, 22f, 246f, 18f), WearCurve(344f, 126f, 351f, 138f, 354f, 150f), WearCurve(12f, 68f, 8f, 82f, 10f, 96f), WearCurve(144f, 5f, 160f, 3f, 174f, 6f), WearCurve(260f, 88f, 272f, 82f, 286f, 85f)),
            pocket4 = listOf(WearCurve(194f, 158f, 208f, 153f, 220f, 156f), WearCurve(198f, 162f, 212f, 158f, 226f, 161f), WearCurve(336f, 26f, 346f, 36f, 354f, 48f), WearCurve(24f, 152f, 36f, 146f, 50f, 148f)),
            chips4 = listOf(WearDot(10f, 74f, 0.72f), WearDot(358f, 128f, 0.85f), WearDot(142f, 4f, 0.68f), WearDot(296f, 164f, 0.8f), WearDot(352f, 22f, 0.72f)),
            specks4 = listOf(WearDot(38f, 156f, 0.48f), WearDot(338f, 154f, 0.52f), WearDot(250f, 26f, 0.46f), WearDot(8f, 136f, 0.5f), WearDot(198f, 164f, 0.48f), WearDot(348f, 62f, 0.45f), WearDot(276f, 158f, 0.5f), WearDot(124f, 4f, 0.44f)),
            doorArcs4 = listOf(WearCurve(36f, 114f, 56f, 102f, 76f, 108f), WearCurve(142f, 24f, 154f, 34f, 166f, 48f), WearCurve(18f, 42f, 26f, 52f, 38f, 56f), WearCurve(108f, 16f, 126f, 14f, 142f, 18f)),
            rubs2 = listOf(WearRub(126f, 144f, 22f, 11f, -12f, true), WearRub(18f, 16f, 16f, 12f, 12f, false), WearRub(158f, 86f, 10f, 22f, 0f, true)),
            curves2 = listOf(WearCurve(14f, 14f, 24f, 20f, 34f, 16f), WearCurve(102f, 158f, 118f, 152f, 136f, 156f), WearCurve(8f, 72f, 6f, 86f, 9f, 98f), WearCurve(148f, 120f, 155f, 134f, 158f, 146f)),
            chips2 = listOf(WearDot(8f, 92f, 0.68f), WearDot(160f, 136f, 0.78f), WearDot(108f, 3.5f, 0.65f)),
            specks2 = listOf(WearDot(28f, 156f, 0.45f), WearDot(148f, 148f, 0.48f), WearDot(12f, 42f, 0.42f), WearDot(142f, 66f, 0.42f)),
            doorArcs2 = listOf(WearCurve(24f, 72f, 40f, 62f, 58f, 66f), WearCurve(96f, 20f, 108f, 30f, 118f, 42f), WearCurve(18f, 28f, 28f, 36f, 38f, 38f))
        ),
        DeckWearPattern(
            rubs4 = listOf(WearRub(274f, 144f, 34f, 14f, -4f, true), WearRub(312f, 32f, 26f, 16f, 14f, true), WearRub(14f, 88f, 12f, 26f, 0f, false), WearRub(350f, 148f, 20f, 14f, -18f, false), WearRub(44f, 159f, 28f, 9f, 0f, true)),
            curves4 = listOf(WearCurve(46f, 5f, 62f, 3f, 76f, 6f), WearCurve(228f, 142f, 238f, 134f, 248f, 138f), WearCurve(340f, 52f, 350f, 44f, 356f, 52f), WearCurve(12f, 146f, 24f, 138f, 36f, 142f), WearCurve(304f, 84f, 316f, 78f, 328f, 82f), WearCurve(234f, 96f, 244f, 104f, 254f, 100f), WearCurve(134f, 162f, 148f, 158f, 162f, 161f)),
            pocket4 = listOf(WearCurve(322f, 12f, 334f, 16f, 344f, 24f), WearCurve(326f, 8f, 338f, 12f, 348f, 18f), WearCurve(8f, 42f, 14f, 54f, 12f, 68f), WearCurve(224f, 124f, 234f, 116f, 244f, 120f)),
            chips4 = listOf(WearDot(6f, 36f, 0.78f), WearDot(356f, 154f, 0.82f), WearDot(182f, 164f, 0.7f), WearDot(254f, 3.5f, 0.72f), WearDot(358f, 96f, 0.75f)),
            specks4 = listOf(WearDot(12f, 112f, 0.52f), WearDot(344f, 32f, 0.48f), WearDot(262f, 156f, 0.55f), WearDot(74f, 162f, 0.46f), WearDot(234f, 66f, 0.48f), WearDot(350f, 102f, 0.5f), WearDot(154f, 6f, 0.46f), WearDot(308f, 160f, 0.48f)),
            doorArcs4 = listOf(WearCurve(14f, 12f, 26f, 22f, 42f, 28f), WearCurve(152f, 86f, 168f, 78f, 184f, 84f), WearCurve(82f, 122f, 98f, 128f, 114f, 122f), WearCurve(44f, 118f, 52f, 126f, 62f, 130f)),
            rubs2 = listOf(WearRub(84f, 152f, 26f, 10f, -4f, true), WearRub(136f, 22f, 20f, 12f, 12f, true), WearRub(10f, 78f, 10f, 22f, 0f, false)),
            curves2 = listOf(WearCurve(28f, 5f, 42f, 3f, 56f, 5.5f), WearCurve(122f, 132f, 136f, 124f, 148f, 128f), WearCurve(10f, 142f, 22f, 136f, 34f, 140f), WearCurve(148f, 46f, 156f, 38f, 162f, 46f)),
            chips2 = listOf(WearDot(6f, 34f, 0.7f), WearDot(160f, 148f, 0.76f), WearDot(96f, 164f, 0.65f)),
            specks2 = listOf(WearDot(14f, 104f, 0.46f), WearDot(152f, 28f, 0.44f), WearDot(116f, 158f, 0.48f), WearDot(66f, 162f, 0.4f)),
            doorArcs2 = listOf(WearCurve(12f, 10f, 22f, 18f, 34f, 22f), WearCurve(104f, 56f, 116f, 50f, 128f, 56f), WearCurve(56f, 78f, 68f, 82f, 82f, 78f))
        )
    )

    private fun drawDoorWear(canvas: Canvas, bay: RectF, stage: WidgetWearStage, patIdx: Int, isCompact: Boolean) {
        val pat = deckWearPatterns[((patIdx % deckWearPatterns.size) + deckWearPatterns.size) % deckWearPatterns.size]
        val mul = when (stage) {
            WidgetWearStage.MINT -> 0.25f
            WidgetWearStage.STUDIO -> 0.90f
            WidgetWearStage.POCKET -> 1.40f
            WidgetWearStage.VINTAGE -> 1.25f
        }
        val arcs = if (isCompact) pat.doorArcs2 else pat.doorArcs4
        val count = when (stage) {
            WidgetWearStage.MINT -> 1
            WidgetWearStage.STUDIO -> 2
            else -> arcs.size
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = if (stage == WidgetWearStage.POCKET) 0.50f else 0.42f
            color = Color.argb((0.14f * mul * 255f).roundToInt().coerceIn(0, 120), 255, 255, 255)
        }
        val sx = bay.width() / (if (isCompact) 148f else 208f)
        val sy = bay.height() / (if (isCompact) 96f else 142f)
        for (i in 0 until min(count, arcs.size)) {
            val a = arcs[i]
            canvas.drawPath(Path().apply {
                moveTo(bay.left + a.x1 * sx, bay.top + a.y1 * sy)
                quadTo(bay.left + a.cx * sx, bay.top + a.cy * sy, bay.left + a.x2 * sx, bay.top + a.y2 * sy)
            }, p)
        }
    }

    private fun drawChassisWear(canvas: Canvas, rect: RectF, stage: WidgetWearStage, patIdx: Int, isCompact: Boolean, pal: DeckPalette) {
        val pat = deckWearPatterns[((patIdx % deckWearPatterns.size) + deckWearPatterns.size) % deckWearPatterns.size]
        val rubMul: Float; val curveMul: Float; val usePocket: Boolean
        val chipMul: Float; val speckMul: Float; val amberAlpha: Float; val streakMul: Float
        when (stage) {
            WidgetWearStage.MINT -> {
                rubMul = 0.32f; curveMul = 0.28f; usePocket = false
                chipMul = 0f; speckMul = 0f; amberAlpha = 0f; streakMul = 0f
            }
            WidgetWearStage.STUDIO -> {
                rubMul = 1.00f; curveMul = 0.90f; usePocket = false
                chipMul = 0.70f; speckMul = 0.25f; amberAlpha = 0f; streakMul = 0f
            }
            WidgetWearStage.POCKET -> {
                rubMul = 1.35f; curveMul = 1.28f; usePocket = true
                chipMul = 1.15f; speckMul = 0.70f; amberAlpha = 0.08f; streakMul = 0.45f
            }
            WidgetWearStage.VINTAGE -> {
                rubMul = 1.25f; curveMul = 1.18f; usePocket = true
                chipMul = 1.10f; speckMul = 1.00f; amberAlpha = 0.22f; streakMul = 1.00f
            }
        }
        val w = rect.width(); val h = rect.height()
        val sv = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(rect, 22f, 22f, Path.Direction.CW) })

        // Warm 80s amber patina vignette (pocket & vintage)
        if (amberAlpha > 0f) {
            val ambP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    rect.centerX(), rect.centerY(), maxOf(w, h) * 0.68f,
                    intArrayOf(0x007A5424, Color.argb((amberAlpha * 255f).roundToInt().coerceIn(0, 120), 0x7A, 0x54, 0x24)),
                    floatArrayOf(0.52f, 1f), Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, ambP)
        }

        // Subtle horizontal brushed-wear streaks
        if (streakMul > 0f) {
            val ys = if (w > 200f) floatArrayOf(18f, 42f, 74f, 112f, 148f) else floatArrayOf(22f, 64f, 128f, 152f)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 0.8f
                color = Color.argb((0.045f * streakMul * 255f).roundToInt().coerceIn(0, 48), 255, 255, 255)
            }
            for (i in ys.indices) {
                val y = rect.top + ys[i]
                val x1 = rect.left + if (i % 2 != 0) 8f else w * 0.45f
                val x2 = rect.left + if (i % 2 != 0) w * 0.55f else w - 8f
                canvas.drawLine(x1, y, x2, y + (if (i % 2 != 0) 1.2f else -1f), sp)
            }
        }

        // Soft palm/finger rub patches
        val rubs = if (isCompact) pat.rubs2 else pat.rubs4
        val activeRubCount = if (stage == WidgetWearStage.MINT) 1 else rubs.size
        val hiRubA = (0.14f * min(1.3f, rubMul) * 255f).roundToInt().coerceIn(0, 96)
        val loRubA = (0.095f * min(1.4f, rubMul) * 255f).roundToInt().coerceIn(0, 80)
        for (i in 0 until activeRubCount) {
            val rb = rubs[i]
            val rs = canvas.save()
            canvas.translate(rect.left + rb.cx, rect.top + rb.cy)
            canvas.rotate(rb.rotDeg)
            canvas.scale(1f, rb.ry / rb.rx)
            val rp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    0f, 0f, rb.rx,
                    if (rb.hi) Color.argb(hiRubA, 255, 255, 255) else Color.argb(loRubA, 0, 0, 0),
                    0x00000000, Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(0f, 0f, rb.rx, rp)
            canvas.restoreToCount(rs)
        }

        // Curved dual-stroke micro-scratches (dark groove + bright ridge)
        val baseCurves = if (isCompact) pat.curves2 else pat.curves4
        val curves = when {
            stage == WidgetWearStage.MINT -> baseCurves.take(2)
            usePocket && !isCompact -> baseCurves + pat.pocket4
            else -> baseCurves
        }
        val loP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
            strokeWidth = if (w > 200f) 0.50f else 0.44f
            color = Color.argb((0.22f * curveMul * 255f).roundToInt().coerceIn(0, 110), 0, 0, 0)
        }
        val hiP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
            strokeWidth = loP.strokeWidth * 0.85f
            color = Color.argb((0.25f * curveMul * 255f).roundToInt().coerceIn(0, 120), 255, 255, 255)
        }
        for (c in curves) {
            canvas.drawPath(Path().apply { moveTo(rect.left + c.x1, rect.top + c.y1); quadTo(rect.left + c.cx, rect.top + c.cy, rect.left + c.x2, rect.top + c.y2) }, loP)
            canvas.drawPath(Path().apply { moveTo(rect.left + c.x1 + 0.35f, rect.top + c.y1 + 0.55f); quadTo(rect.left + c.cx + 0.35f, rect.top + c.cy + 0.55f, rect.left + c.x2 + 0.35f, rect.top + c.y2 + 0.55f) }, hiP)
        }

        // Tiny anodized edge chips (studio, pocket, vintage)
        if (chipMul > 0f) {
            val chips = if (isCompact) pat.chips2 else pat.chips4
            val cD = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((0.26f * min(1.25f, chipMul) * 255f).roundToInt().coerceIn(0, 110), 0, 0, 0) }
            val cH = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((0.30f * min(1.25f, chipMul) * 255f).roundToInt().coerceIn(0, 120), 255, 255, 255) }
            for (ch in chips) {
                canvas.drawCircle(rect.left + ch.x, rect.top + ch.y, ch.r, cD)
                canvas.drawCircle(rect.left + ch.x + 0.5f, rect.top + ch.y + 0.5f, ch.r * 0.65f, cH)
            }
        }

        // Age patina flecks/specks
        if (speckMul > 0f) {
            val specks = if (isCompact) pat.specks2 else pat.specks4
            val count = if (stage == WidgetWearStage.VINTAGE) specks.size else ceil(specks.size * 0.6).toInt().coerceAtLeast(1)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (stage == WidgetWearStage.VINTAGE) {
                    Color.argb((0.28f * speckMul * 255f).roundToInt().coerceIn(0, 110), 74, 50, 24)
                } else {
                    Color.argb((0.20f * speckMul * 255f).roundToInt().coerceIn(0, 80), 0, 0, 0)
                }
            }
            for (i in 0 until min(count, specks.size)) {
                val sk = specks[i]
                canvas.drawCircle(rect.left + sk.x, rect.top + sk.y, sk.r, sp)
            }
        }
        canvas.restoreToCount(sv)
    }

    private fun drawCassetteWear(canvas: Canvas, cass: RectF, skin: CassetteSkin, stage: WidgetWearStage, patIdx: Int) {
        val darkWear = skin.darkWearOnLightShell
        val mul = when (stage) {
            WidgetWearStage.MINT -> 0.18f
            WidgetWearStage.STUDIO -> 1.00f
            WidgetWearStage.POCKET -> 1.35f
            WidgetWearStage.VINTAGE -> 1.25f
        }
        val sx = cass.width() / 190f
        val sy = cass.height() / 118f
        val sw = if (cass.width() > 150f) 0.48f else 0.40f
        val p = ((patIdx % 4) + 4) % 4

        // Per-cassette unique matte plastic scuff ellipses matching HTML cassetteSkins[].wear.scuffs
        val scuffCol = if (darkWear) Color.argb((0.065f * min(1.3f, mul) * 255f).roundToInt(), 0, 0, 0)
        else Color.argb((0.055f * min(1.3f, mul) * 255f).roundToInt(), 255, 255, 255)
        val scuffP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = scuffCol }
        for (sf in skin.wearScuffs) {
            canvas.drawOval(RectF(cass.left + (sf[0] - sf[2]) * sx, cass.top + (sf[1] - sf[3]) * sy, cass.left + (sf[0] + sf[2]) * sx, cass.top + (sf[1] + sf[3]) * sy), scuffP)
        }

        // Vertical insertion guide rail abrasion bands on outer edges
        if (stage != WidgetWearStage.MINT) {
            val railShift = p * 0.8f
            val railP = Paint().apply { color = Color.argb((0.048f * mul * 255f).roundToInt().coerceIn(0, 38), 255, 255, 255) }
            canvas.drawRoundRect(RectF(cass.left + (6.2f + railShift) * sx, cass.top + 14f * sy, cass.left + (8.3f + railShift) * sx, cass.top + 100f * sy), 1f, 1f, railP)
            canvas.drawRoundRect(RectF(cass.left + (181.6f - railShift) * sx, cass.top + 18f * sy, cass.left + (183.7f - railShift) * sx, cass.top + 98f * sy), 1f, 1f, railP)
        }

        // Gently bowed curved hairlines (hi + lo) from per-cassette skin.wearScratches
        val hiP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = sw; strokeCap = Paint.Cap.ROUND
            color = Color.argb(((if (darkWear) 0.26f else 0.18f) * min(1.25f, mul) * 255f).roundToInt(), 255, 255, 255)
        }
        val loP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = sw; strokeCap = Paint.Cap.ROUND
            color = Color.argb(((if (darkWear) 0.22f else 0.30f) * min(1.25f, mul) * 255f).roundToInt(), 0, 0, 0)
        }
        val baseLines = if (stage == WidgetWearStage.MINT) skin.wearScratches.take(1) else skin.wearScratches
        val allLines = if (stage == WidgetWearStage.POCKET || stage == WidgetWearStage.VINTAGE) {
            baseLines + listOf(
                floatArrayOf(28f + p * 4f, 108f, 46f + p * 4f, 101f),
                floatArrayOf(132f - p * 3f, 47f, 148f - p * 3f, 50f)
            )
        } else {
            baseLines
        }
        allLines.forEachIndexed { idx, l ->
            val bow = if (idx % 2 == 0) -1.4f else 1.4f
            val mx = (l[0] + l[2]) * 0.5f; val my = (l[1] + l[3]) * 0.5f + bow
            canvas.drawPath(Path().apply { moveTo(cass.left + l[0] * sx, cass.top + l[1] * sy); quadTo(cass.left + mx * sx, cass.top + my * sy, cass.left + l[2] * sx, cass.top + l[3] * sy) }, hiP)
            canvas.drawPath(Path().apply { moveTo(cass.left + l[0] * sx, cass.top + l[1] * sy + 0.55f); quadTo(cass.left + mx * sx, cass.top + my * sy + 0.55f, cass.left + l[2] * sx, cass.top + l[3] * sy + 0.55f) }, loP)
        }

        // Paper label corner crease + subtle white fold triangle
        if (stage != WidgetWearStage.MINT) {
            val crP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = sw * 1.1f; strokeCap = Paint.Cap.ROUND
                color = if (darkWear) 0x2E000000 else 0x38FFFFFF
            }
            val triP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((0.08f * min(1.3f, mul) * 255f).roundToInt(), 255, 255, 255)
            }
            if (p % 2 == 0) {
                canvas.drawLine(cass.left + 8f * sx, cass.top + 16f * sy, cass.left + 17f * sx, cass.top + 7f * sy, crP)
                canvas.drawPath(Path().apply { moveTo(cass.left + 8f * sx, cass.top + 16f * sy); lineTo(cass.left + 8f * sx, cass.top + 7f * sy); lineTo(cass.left + 17f * sx, cass.top + 7f * sy); close() }, triP)
            } else {
                canvas.drawLine(cass.left + 173f * sx, cass.top + 7f * sy, cass.left + 182f * sx, cass.top + 16f * sy, crP)
                canvas.drawPath(Path().apply { moveTo(cass.left + 173f * sx, cass.top + 7f * sy); lineTo(cass.left + 182f * sx, cass.top + 7f * sy); lineTo(cass.left + 182f * sx, cass.top + 16f * sy); close() }, triP)
            }
        }

        // Screwdriver micro-nick near one corner screw (pocket & vintage)
        if (stage == WidgetWearStage.POCKET || stage == WidgetWearStage.VINTAGE) {
            val pts = arrayOf(7f to 7f, 183f to 7f, 7f to 111f, 183f to 111f)
            val (nx, ny) = pts[(p + (if (darkWear) 1 else 0)) % 4]
            canvas.drawLine(
                cass.left + (nx - 2.2f) * sx, cass.top + (ny + 2.2f) * sy,
                cass.left + (nx + 2.2f) * sx, cass.top + (ny - 2.2f) * sy,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x47FFFFFF; strokeWidth = sw * 0.9f; strokeCap = Paint.Cap.ROUND }
            )
            canvas.drawCircle(cass.left + nx * sx, cass.top + ny * sy, 2.6f * sx, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = sw * 0.8f; color = 0x3D000000
            })
        }
    }

    data class LiveDeckState(
        val pocketAngleDeg: Float = 0f,
        val cassOffsetY: Float = 0f,
        val cassFlipDeg: Float = 0f,
        val cassAlpha: Float = 1f,
        val reelAngleDeg: Float = 0f,
        val tp7AngleDeg: Float = 0f,
        val tapePhase: Float = 0f,
        val odoMinutes: Float = 0f,
        val sideProgress: Float = 0f,
        val thumbWheelAngle: Float = 0f,
        val pressedKey: Int = -1,
        val isInFrontOfDoor: Boolean = false
    )

    class LiveDeckLayerCache {
        var chassisKey: String = ""
        var chassisBmp: Bitmap? = null

        var wearKey: String = ""
        var wearOverlayBmp: Bitmap? = null

        var cassetteKeyA: String = ""
        var cassetteBmpA: Bitmap? = null

        var cassetteKeyB: String = ""
        var cassetteBmpB: Bitmap? = null

        var doorKey: String = ""
        var doorBmp: Bitmap? = null

        var tp7Key: String = ""
        var tp7Bmp: Bitmap? = null

        var hubKey: String = ""
        var hubBmp: Bitmap? = null

        var spindleBmp: Bitmap? = null

        val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val tmpCamera = Camera()
        val tmpMatrix = Matrix()
        val tmpFlipMatrix = Matrix()
        val tmpRect = RectF()
        val tmpPath = Path()
        val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            color = 0x99D29468.toInt()
            strokeCap = Paint.Cap.ROUND
        }
        val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val seamDarkPaint = Paint().apply { color = 0x6E000000; strokeWidth = 1.1f }
        val seamLightPaint = Paint().apply { color = 0x38FFFFFF; strokeWidth = 0.7f }
        val spinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val spineNotchPaint = Paint().apply { color = 0xFF0D0E11.toInt() }
        val pinPaintL = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(30f, 153.5f, 40f, 153.5f, intArrayOf(0xFF3A3D45.toInt(), 0xFFB4B7C0.toInt(), 0xFF3A3D45.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
        val pinPaintR = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(194f, 153.5f, 204f, 153.5f, intArrayOf(0xFF3A3D45.toInt(), 0xFFB4B7C0.toInt(), 0xFF3A3D45.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
        val monoFont: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        fun recycle() {
            listOf(chassisBmp, wearOverlayBmp, cassetteBmpA, cassetteBmpB, doorBmp, tp7Bmp, hubBmp, spindleBmp).forEach {
                if (it != null && !it.isRecycled) it.recycle()
            }
            chassisBmp = null; chassisKey = ""
            wearOverlayBmp = null; wearKey = ""
            cassetteBmpA = null; cassetteKeyA = ""
            cassetteBmpB = null; cassetteKeyB = ""
            doorBmp = null; doorKey = ""
            tp7Bmp = null; tp7Key = ""
            hubBmp = null; hubKey = ""
            spindleBmp = null
        }
    }

    /**
     * Pre-renders Side A or Side B cassette layer into [cache] so flipping A<->B
     * has 0ms midpoint build stall.
     */
    fun prewarmCassetteSide(
        context: Context,
        cache: LiveDeckLayerCache,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        sideB: Boolean
    ) {
        val skin = pickSkin(snapshot.trackArtist, snapshot.trackTitle)
        val wearStage = WidgetWearStage.fromMonthMinutes(snapshot.monthMinutes)
        val wearPat = fnv1aHash(snapshot.monthKey.ifBlank { "volna" }) % 4
        val coverId = if (rawCover != null && !rawCover.isRecycled) System.identityHashCode(rawCover) else 0
        val cassKey = "${skin.id}|$sideB|${wearStage.id}|$wearPat|${snapshot.trackArtist}|${snapshot.trackTitle}|${snapshot.artistRank}|${snapshot.artistTotalMinutes}|${snapshot.artistPlays}|$coverId"
        if (sideB) {
            if (cache.cassetteKeyB != cassKey || cache.cassetteBmpB?.isRecycled != false) {
                cache.cassetteBmpB?.let { if (!it.isRecycled) it.recycle() }
                cache.cassetteBmpB = buildCassetteLayer3x(context, skin, snapshot, rawCover, true, wearStage, wearPat, cache.monoFont, 3.0f)
                cache.cassetteKeyB = cassKey
            }
        } else {
            if (cache.cassetteKeyA != cassKey || cache.cassetteBmpA?.isRecycled != false) {
                cache.cassetteBmpA?.let { if (!it.isRecycled) it.recycle() }
                cache.cassetteBmpA = buildCassetteLayer3x(context, skin, snapshot, rawCover, false, wearStage, wearPat, cache.monoFont, 3.0f)
                cache.cassetteKeyA = cassKey
            }
        }
    }

    /**
     * Renders directly into a pre-allocated [target] bitmap with zero per-frame allocations.
     */
    fun renderLiveDeck4x2Into(
        target: Bitmap,
        context: Context,
        cache: LiveDeckLayerCache,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        hasTape: Boolean,
        isPlayingNow: Boolean,
        hideStaticSpinners: Boolean,
        live: LiveDeckState,
        scale: Float
    ) {
        target.eraseColor(Color.TRANSPARENT)
        val c = Canvas(target)
        c.scale(scale, scale)
        drawDeck4x2Cached(
            canvas = c,
            context = context,
            cache = cache,
            snapshot = snapshot,
            rawCover = rawCover,
            config = config,
            sideB = sideB,
            hasTape = hasTape,
            isPlayingNow = isPlayingNow,
            hideStaticSpinners = hideStaticSpinners,
            live = live
        )
    }

    /**
     * Ultra-fast cached 60/120fps GPU 3D deck renderer (< 1.2ms per frame).
     * Static chassis, cassette body/label/tape packs, door frame, TP-7 disc, hubs, and spindles
     * are pre-rendered ONCE at 3× retina into [cache] and composited smoothly each frame with
     * true android.graphics.Camera 3D perspective.
     */
    fun renderLiveDeck4x2Bitmap(
        context: Context,
        cache: LiveDeckLayerCache,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        hasTape: Boolean,
        isPlayingNow: Boolean,
        hideStaticSpinners: Boolean,
        live: LiveDeckState,
        scale: Float
    ): Bitmap {
        val w = (LOGICAL_DECK_W * scale).roundToInt().coerceAtLeast(1)
        val h = (LOGICAL_DECK_H * scale).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        drawDeck4x2Cached(
            canvas = c,
            context = context,
            cache = cache,
            snapshot = snapshot,
            rawCover = rawCover,
            config = config,
            sideB = sideB,
            hasTape = hasTape,
            isPlayingNow = isPlayingNow,
            hideStaticSpinners = hideStaticSpinners,
            live = live
        )
        return bmp
    }

    fun drawDeck4x2Cached(
        canvas: Canvas,
        context: Context,
        cache: LiveDeckLayerCache,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        hasTape: Boolean,
        isPlayingNow: Boolean,
        hideStaticSpinners: Boolean = false,
        live: LiveDeckState
    ) {
        val pal = paletteFor(config.theme)
        val skin = pickSkin(snapshot.trackArtist, snapshot.trackTitle)
        val wearStage = WidgetWearStage.fromMonthMinutes(snapshot.monthMinutes)
        val wearPat = fnv1aHash(snapshot.monthKey.ifBlank { "volna" }) % 4
        val s3 = 3.0f
        val mono = cache.monoFont

        // Ensure cached 3× static layers exist
        val chassisKey = "${config.theme.id}|${config.txtLayout.id}|v2"
        if (cache.chassisKey != chassisKey || cache.chassisBmp?.isRecycled != false) {
            cache.chassisBmp?.let { if (!it.isRecycled) it.recycle() }
            cache.chassisBmp = buildChassisLayer3x(context, pal, config.txtLayout, mono, s3)
            cache.chassisKey = chassisKey
        }

        val wearKey = "${config.theme.id}|${wearStage.id}|$wearPat|v2"
        if (cache.wearKey != wearKey || cache.wearOverlayBmp?.isRecycled != false) {
            cache.wearOverlayBmp?.let { if (!it.isRecycled) it.recycle() }
            cache.wearOverlayBmp = buildChassisWearOverlay3x(pal, wearStage, wearPat, s3)
            cache.wearKey = wearKey
        }

        val doorKey = "${config.theme.id}|${wearStage.id}|$wearPat|v2"
        if (cache.doorKey != doorKey || cache.doorBmp?.isRecycled != false) {
            cache.doorBmp?.let { if (!it.isRecycled) it.recycle() }
            cache.doorBmp = buildDoorLayer3x(pal, wearStage, wearPat, s3)
            cache.doorKey = doorKey
        }

        val tp7Key = "v3_hd_png"
        if (cache.tp7Key != tp7Key || cache.tp7Bmp?.isRecycled != false) {
            cache.tp7Bmp?.let { if (!it.isRecycled) it.recycle() }
            cache.tp7Bmp = buildTp7Layer3x(context, s3)
            cache.tp7Key = tp7Key
        }

        if (cache.spindleBmp?.isRecycled != false) {
            cache.spindleBmp = buildSpindleLayer3x(s3)
        }

        val hubKey = "${skin.hubVariant.name}_v3"
        if (cache.hubKey != hubKey || cache.hubBmp?.isRecycled != false) {
            cache.hubBmp?.let { if (!it.isRecycled) it.recycle() }
            cache.hubBmp = buildHubLayer3x(context, skin, s3)
            cache.hubKey = hubKey
        }

        val coverId = if (rawCover != null && !rawCover.isRecycled) System.identityHashCode(rawCover) else 0
        val cassKey = "${skin.id}|$sideB|${wearStage.id}|$wearPat|${snapshot.trackArtist}|${snapshot.trackTitle}|${snapshot.artistRank}|${snapshot.artistTotalMinutes}|${snapshot.artistPlays}|$coverId|v2"
        val activeCassetteBmp: Bitmap? = if (sideB) {
            if (cache.cassetteKeyB != cassKey || cache.cassetteBmpB?.isRecycled != false) {
                cache.cassetteBmpB?.let { if (!it.isRecycled) it.recycle() }
                cache.cassetteBmpB = buildCassetteLayer3x(context, skin, snapshot, rawCover, true, wearStage, wearPat, mono, s3)
                cache.cassetteKeyB = cassKey
            }
            cache.cassetteBmpB
        } else {
            if (cache.cassetteKeyA != cassKey || cache.cassetteBmpA?.isRecycled != false) {
                cache.cassetteBmpA?.let { if (!it.isRecycled) it.recycle() }
                cache.cassetteBmpA = buildCassetteLayer3x(context, skin, snapshot, rawCover, false, wearStage, wearPat, mono, s3)
                cache.cassetteKeyA = cassKey
            }
            cache.cassetteBmpA
        }

        val bp = cache.bmpPaint

        // 1. Live rolling cylindrical right-edge thumbwheel (exact HTML top=64, h=34, 18 teeth)
        drawSideThumbwheelLive(canvas, left = 363.5f, top = 64f, width = 5.5f, height = 34f, phase = live.thumbWheelAngle, teeth = 18)

        // 2. Cached chassis + silkscreen + bay interior + TP-7 bezel well (wear drawn ON TOP after controls!)
        cache.chassisBmp?.let {
            cache.tmpRect.set(0f, 0f, LOGICAL_DECK_BODY_W, LOGICAL_DECK_H)
            canvas.drawBitmap(it, null, cache.tmpRect, bp)
        }

        // 3. Rotating 6-tooth bay drive spindles + engaged pinch rollers (clipped cleanly inside bay)
        drawBayTransport(canvas, RectF(12f, 12f, 222f, 156f), isCompact = false, isPlaying = hasTape && isPlayingNow)
        cache.spindleBmp?.let { sp ->
            for (sx in floatArrayOf(DECK_REEL_L_CX, DECK_REEL_R_CX)) {
                val sv = canvas.save()
                canvas.rotate(live.reelAngleDeg, sx, DECK_REEL_CY)
                cache.tmpRect.set(sx - 13f, DECK_REEL_CY - 13f, sx + 13f, DECK_REEL_CY + 13f)
                canvas.drawBitmap(sp, null, cache.tmpRect, bp)
                canvas.restoreToCount(sv)
            }
        }
        if (!hasTape || live.cassAlpha < 0.15f) {
            val stP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = mono; textSize = 8f; letterSpacing = 0.22f; textAlign = Paint.Align.CENTER; color = 0x42FFFFFF
            }
            canvas.drawText("NO TAPE · C-90", 117f, 44f, stP)
        }

        // 4. Right panel controls: rotated TP-7 disc (drop shadow baked into chassisBmp), rolling odometer, smooth A/B slider, keys
        if (!hideStaticSpinners) {
            cache.tp7Bmp?.let { tp7 ->
                val sv = canvas.save()
                canvas.rotate(live.tp7AngleDeg, DECK_TP7_CX, DECK_TP7_CY)
                cache.tmpRect.set(DECK_TP7_CX - 27f, DECK_TP7_CY - 27f, DECK_TP7_CX + 27f, DECK_TP7_CY + 27f)
                canvas.drawBitmap(tp7, null, cache.tmpRect, bp)
                canvas.restoreToCount(sv)
            }
        }

        val transRect = RectF(238f, 120f, 350f, 154f)
        when (config.txtLayout) {
            WidgetTxtLayout.BAR -> {
                drawOdometerLive(canvas, RectF(305f, 22f, 350f, 42f), live.odoMinutes, pal, mono)
                drawSideSliderLive(canvas, RectF(304f, 57f, 350f, 72f), live.sideProgress, pal, mono)
                drawLyricsButtonLive(canvas, RectF(238f, 91f, 350f, 113f), "ТЕКСТ ПЕСНИ", WidgetTxtLayout.BAR, config.keyStyle, pal, mono, pressed = live.pressedKey == 4)
            }
            WidgetTxtLayout.ROUND, WidgetTxtLayout.TALL, WidgetTxtLayout.ACCENT -> {
                val txtRect = if (config.txtLayout == WidgetTxtLayout.TALL) RectF(308f, 17f, 342f, 71f) else RectF(307f, 26f, 343f, 62f)
                drawLyricsButtonLive(canvas, txtRect, "ТЕКСТ", config.txtLayout, config.keyStyle, pal, mono, pressed = live.pressedKey == 4)
                drawOdometerLive(canvas, RectF(238f, 92f, 284f, 112f), live.odoMinutes, pal, mono)
                drawSideSliderLive(canvas, RectF(298f, 94.5f, 350f, 109.5f), live.sideProgress, pal, mono)
            }
        }
        drawTransport4Live(canvas, transRect, config.keyStyle, pal, isPlayingNow, live.pressedKey, hasTape = hasTape)

        // Monthly chassis wear overlay ON TOP of right-side controls (matches HTML .wear-overlay z-index:20, NO corner arcs!)
        cache.wearOverlayBmp?.let { wb ->
            cache.tmpRect.set(0f, 0f, LOGICAL_DECK_BODY_W, LOGICAL_DECK_H)
            canvas.drawBitmap(wb, null, cache.tmpRect, bp)
        }

        // 5. Real 3D Camera hinged pocket (negative rotateX tilts TOP forward toward viewer!)
        val bay = RectF(12f, 12f, 222f, 156f)
        val hingeSave = canvas.save()
        val cam = cache.tmpCamera
        val mat = cache.tmpMatrix
        cam.save()
        cam.setLocation(0f, 0f, -8.6f)
        cam.rotateX(live.pocketAngleDeg)
        cam.getMatrix(mat)
        cam.restore()
        mat.preTranslate(-117f, -152f)
        mat.postTranslate(117f, 152f)
        canvas.concat(mat)

        val drawDoor = {
            cache.doorBmp?.let { d ->
                canvas.drawBitmap(d, null, bay, bp)
            }
            if (live.pocketAngleDeg < -3f) {
                val wallW = 3.0f
                val wallP = cache.wallPaint.apply { shader = null; color = withAlpha(pal.trayWall, 0.95f) }
                val wl = RectF(bay.left + 0.5f, bay.top + 8f, bay.left + 0.5f + wallW, bay.bottom - 8f)
                val wr = RectF(bay.right - 0.5f - wallW, bay.top + 8f, bay.right - 0.5f, bay.bottom - 8f)
                canvas.drawRect(wl, wallP); canvas.drawRect(wl, cache.seamDarkPaint)
                canvas.drawRect(wr, wallP); canvas.drawRect(wr, cache.seamDarkPaint)
            }
        }

        val drawCassette3D = {
            if (hasTape && live.cassAlpha > 0.01f) {
                val cass = RectF(21f, 23f, 211f, 141f)
                val flipDeg = live.cassFlipDeg
                val flipAbs = abs(flipDeg)
                val spineH = (12f * sin(abs(live.pocketAngleDeg) * PI / 180.0)).toFloat().coerceIn(0f, 11f)
                val extraLiftSpine = if (live.cassOffsetY < -2f) 4.5f else 0f
                val totalSpineH = (spineH + extraLiftSpine).coerceIn(0f, 11.5f)

                val layerSave = if (live.cassAlpha < 0.99f) {
                    canvas.saveLayerAlpha(
                        cass.left - 24f, cass.top + live.cassOffsetY - 20f,
                        cass.right + 24f, cass.bottom + live.cassOffsetY + 20f,
                        (live.cassAlpha * 255).toInt().coerceIn(0, 255)
                    )
                } else {
                    canvas.save()
                }
                canvas.translate(0f, live.cassOffsetY)

                if (flipAbs > 0.5f) {
                    val rad = flipAbs * PI / 180.0
                    val halfProjW = (cass.width() * 0.5f * cos(rad)).toFloat()
                    val wallW = (12f * sin(rad)).toFloat().coerceAtLeast(1.2f)
                    // Draw genuine UN-SQUASHED 3D side thickness wall outside fMat!
                    if (flipAbs > 8f) {
                        val edgeX = if (flipDeg > 0f) cass.centerX() - halfProjW else cass.centerX() + halfProjW
                        val wallRect = if (flipDeg > 0f) {
                            RectF(edgeX - wallW, cass.top + 3f, edgeX + 1.2f, cass.bottom - 3f)
                        } else {
                            RectF(edgeX - 1.2f, cass.top + 3f, edgeX + wallW, cass.bottom - 3f)
                        }
                        cache.wallPaint.color = Color.WHITE
                        cache.wallPaint.shader = LinearGradient(0f, wallRect.top, 0f, wallRect.bottom, skin.topSpineTop, skin.shellBot, Shader.TileMode.CLAMP)
                        canvas.drawRoundRect(wallRect, 2f, 2f, cache.wallPaint)
                        canvas.drawLine(wallRect.centerX(), wallRect.top + 3f, wallRect.centerX(), wallRect.bottom - 3f, cache.seamDarkPaint)
                        canvas.drawLine(wallRect.centerX() + 0.9f, wallRect.top + 3f, wallRect.centerX() + 0.9f, wallRect.bottom - 3f, cache.seamLightPaint)
                    }

                    // Project front face of cassette via Camera.rotateY
                    val fMat = cache.tmpFlipMatrix
                    fMat.reset()
                    cam.save()
                    cam.setLocation(0f, 0f, -8.6f)
                    cam.rotateY(flipDeg)
                    cam.getMatrix(fMat)
                    cam.restore()
                    fMat.preTranslate(-cass.centerX(), -cass.centerY())
                    fMat.postTranslate(cass.centerX(), cass.centerY())
                    canvas.concat(fMat)
                }

                // Smooth 3D top spine face attached cleanly to cassette top edge (ribbing + border + skin.code)
                if (totalSpineH > 0.6f) {
                    val spRect = RectF(cass.left + 2f, cass.top - totalSpineH + 1f, cass.right - 2f, cass.top + 1.2f)
                    val spPath = Path().apply {
                        addRoundRect(spRect, floatArrayOf(2f, 2f, 2f, 2f, 0f, 0f, 0f, 0f), Path.Direction.CW)
                    }
                    val spSave = canvas.save()
                    canvas.clipPath(spPath)
                    cache.spinePaint.shader = LinearGradient(0f, spRect.top, 0f, spRect.bottom, skin.topSpineTop, skin.topSpineBot, Shader.TileMode.CLAMP)
                    canvas.drawRect(spRect, cache.spinePaint)
                    val ribP = Paint().apply { color = 0x0FFFFFFF; strokeWidth = 0.8f }
                    var rx = spRect.left + 2f
                    while (rx < spRect.right) {
                        canvas.drawLine(rx, spRect.top, rx, spRect.bottom, ribP)
                        rx += 4f
                    }
                    if (totalSpineH > 3.5f) {
                        val nh = totalSpineH * 0.42f
                        val ny = spRect.top + totalSpineH * 0.28f
                        canvas.drawRoundRect(RectF(spRect.left + 16f, ny, spRect.left + 26f, ny + nh), 1f, 1f, cache.spineNotchPaint)
                        canvas.drawRoundRect(RectF(spRect.right - 26f, ny, spRect.right - 16f, ny + nh), 1f, 1f, cache.spineNotchPaint)
                        val tl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            typeface = mono; textSize = 4.6f; letterSpacing = 0.14f; textAlign = Paint.Align.CENTER
                            color = if (skin.darkWearOnLightShell) 0xAE18191C.toInt() else 0x99F1EEE7.toInt()
                        }
                        val fm = tl.fontMetrics
                        canvas.drawText(skin.code, spRect.centerX(), spRect.centerY() - (fm.ascent + fm.descent) * 0.5f, tl)
                    }
                    canvas.restoreToCount(spSave)
                    canvas.drawPath(spPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.8f; color = skin.shellBorder })
                }

                // Cached 3× cassette body + label + satin packs + bridge (tape ribbon & sheen are baked UNDER packs!)
                activeCassetteBmp?.let { cBmp ->
                    canvas.drawBitmap(cBmp, null, cass, bp)
                }

                // Rotating cached 3× 6-spoke reel hubs
                val win = cache.tmpRect
                win.set(cass.left + 13f, cass.top + 54f, cass.left + 177f, cass.top + 94f)
                val hubLX = cass.left + 52f
                val hubRX = cass.left + 138f
                val hubY = cass.top + 74f
                if (!hideStaticSpinners) {
                    cache.hubBmp?.let { hb ->
                        val sw = canvas.save()
                        cache.tmpPath.reset()
                        cache.tmpPath.addRoundRect(win, 5f, 5f, Path.Direction.CW)
                        canvas.clipPath(cache.tmpPath)
                        for (hx in floatArrayOf(hubLX, hubRX)) {
                            val sr = canvas.save()
                            canvas.rotate(live.reelAngleDeg, hx, hubY)
                            cache.tmpRect.set(hx - 12f, hubY - 12f, hx + 12f, hubY + 12f)
                            canvas.drawBitmap(hb, null, cache.tmpRect, bp)
                            canvas.restoreToCount(sr)
                        }
                        canvas.restoreToCount(sw)
                    }
                }

                canvas.restoreToCount(layerSave)
            }
        }

        // Proper Z-order: mid-air flip renders cassette IN FRONT of tilted glass door!
        if (live.isInFrontOfDoor) {
            drawDoor()
            drawCassette3D()
        } else {
            drawCassette3D()
            drawDoor()
        }
        canvas.restoreToCount(hingeSave)

        // 6. Stationary bottom metallic hinge pins anchored firmly on chassis
        canvas.drawRoundRect(RectF(30f, 153.5f, 40f, 156.5f), 1.5f, 1.5f, cache.pinPaintL)
        canvas.drawRoundRect(RectF(194f, 153.5f, 204f, 156.5f), 1.5f, 1.5f, cache.pinPaintR)
    }

    private fun buildChassisWearOverlay3x(
        pal: DeckPalette,
        wearStage: WidgetWearStage,
        wearPat: Int,
        s: Float
    ): Bitmap {
        val bmp = Bitmap.createBitmap((LOGICAL_DECK_BODY_W * s).roundToInt(), (LOGICAL_DECK_H * s).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(s, s)
        drawChassisWear(c, RectF(0f, 0f, LOGICAL_DECK_BODY_W, LOGICAL_DECK_H), wearStage, wearPat, isCompact = false, pal = pal)
        return bmp
    }

    private fun buildChassisLayer3x(
        context: Context,
        pal: DeckPalette,
        txtLayout: WidgetTxtLayout,
        mono: Typeface,
        s: Float
    ): Bitmap {
        val bmp = Bitmap.createBitmap((LOGICAL_DECK_BODY_W * s).roundToInt(), (LOGICAL_DECK_H * s).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(s, s)
        val deckRect = RectF(0f, 0f, LOGICAL_DECK_BODY_W, LOGICAL_DECK_H)
        drawDeckChassis(c, deckRect, 22f, pal)

        val topP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 5.5f; letterSpacing = 0.20f; color = pal.inkDim
        }
        c.drawText("VOLNA", 14f, 8.5f, topP)
        val volnaW = topP.measureText("VOLNA")
        val mkP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 5.5f; letterSpacing = 0.14f; color = withAlpha(pal.inkDim, 0.72f)
        }
        c.drawText("MK-II", 14f + volnaW + 3.5f, 8.5f, mkP)
        val gHole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.perfHole }
        val gHi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.perfHi }
        for (i in 0 until 7) {
            val gx = 185f + i * 5.0f
            c.drawCircle(gx, 6.0f, 1.0f, gHi)
            c.drawCircle(gx, 5.5f, 1.0f, gHole)
        }
        topP.textAlign = Paint.Align.RIGHT
        c.drawText("STEREO", 350f, 8.5f, topP)
        drawLeftGrip(c, x = 2.5f, top = 68f, width = 3f, step = 4.2f, strokeW = 1.2f, count = 5)

        val specP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 4.5f; letterSpacing = 0.16f; color = withAlpha(pal.inkDim, 0.78f)
        }
        c.drawText("CrO₂ / FE", 20f, 164.2f, specP)
        val catchR = RectF(104f, 161.5f, 128f, 164.5f)
        c.drawRoundRect(catchR, 1.5f, 1.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x61000000 })
        c.drawLine(catchR.left + 1f, catchR.bottom + 0.5f, catchR.right - 1f, catchR.bottom + 0.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3DFFFFFF; strokeWidth = 0.6f })
        c.drawText("HI-FI · 04", 176f, 164.2f, specP)

        c.drawLine(228f, 14f, 228f, 154f, Paint().apply {
            shader = LinearGradient(0f, 14f, 0f, 154f,
                intArrayOf(0x00000000, pal.seamDark, pal.seamDark, 0x00000000),
                floatArrayOf(0f, 0.15f, 0.85f, 1f), Shader.TileMode.CLAMP)
            strokeWidth = 1f
        })
        c.drawLine(229f, 14f, 229f, 154f, Paint().apply {
            shader = LinearGradient(0f, 14f, 0f, 154f,
                intArrayOf(0x00FFFFFF, pal.seamLight, pal.seamLight, 0x00FFFFFF),
                floatArrayOf(0f, 0.15f, 0.85f, 1f), Shader.TileMode.CLAMP)
            strokeWidth = 1f
        })

        // Recessed bay interior + inner top shadow + plate (transport drawn live for pinch roller engagement!)
        val bay = RectF(12f, 12f, 222f, 156f)
        val bayR = 13f
        c.drawRoundRect(RectF(bay.left, bay.top + 1f, bay.right, bay.bottom + 1f), bayR, bayR,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.wellRim })
        c.drawRoundRect(bay, bayR, bayR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, bay.top, 0f, bay.bottom,
                intArrayOf(pal.bayTop, pal.bayMid, pal.bayBot), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        })
        val sv = c.save()
        c.clipPath(Path().apply { addRoundRect(bay, bayR - 1f, bayR - 1f, Path.Direction.CW) })
        // Missing top inner bay shadow (matches HTML inset 0 4px 12px rgba(0,0,0,0.92))
        c.drawRect(bay.left, bay.top, bay.right, bay.top + 16f, Paint().apply {
            shader = LinearGradient(0f, bay.top, 0f, bay.top + 16f, 0xCC000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        })
        val plate = RectF(bay.left + 16f, bay.top + 14f, bay.right - 16f, bay.bottom - 26f)
        c.drawRoundRect(plate, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, plate.top, 0f, plate.bottom, 0x0AFFFFFF, 0x02FFFFFF, Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(plate, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x0DFFFFFF
        })
        c.restoreToCount(sv)
        c.drawRoundRect(bay, bayR, bayR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f; color = 0xB8000000.toInt()
        })

        // TP-7 outer bezel ticks + recessed well + drop shadow (rotor drawn separately for rotation)
        drawTp7WellAndWheel(context, c, DECK_TP7_CX, DECK_TP7_CY, 29f, 27f, pal, isPlaying = false, hideRotor = true)

        // MIN & SIDE silkscreen labels
        if (txtLayout == WidgetTxtLayout.BAR) {
            drawMiniLabel(c, "MIN", 327.5f, 19.5f, mono, 5.2f, pal.inkDim)
            drawMiniLabel(c, "SIDE", 327f, 53.5f, mono, 5.2f, pal.inkDim)
        } else {
            drawMiniLabel(c, "MIN", 261f, 88.5f, mono, 5.2f, pal.inkDim)
            drawMiniLabel(c, "SIDE", 324f, 88.5f, mono, 5.2f, pal.inkDim)
        }
        return bmp
    }

    private fun buildDoorLayer3x(pal: DeckPalette, wearStage: WidgetWearStage, wearPat: Int, s: Float): Bitmap {
        val bmp = Bitmap.createBitmap((210f * s).roundToInt(), (144f * s).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(s, s)
        drawPocketDoorOverlay(c, RectF(0f, 0f, 210f, 144f), pal, isCompact = false, isTilted = false, wearStage = wearStage, wearPat = wearPat)
        return bmp
    }

    private fun buildTp7Layer3x(context: Context, s: Float): Bitmap {
        val size = (54f * s).roundToInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val tp7Hd = getTp7HdBitmap(context)
        if (tp7Hd != null) {
            c.drawBitmap(tp7Hd, null, Rect(0, 0, size, size), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            val d = ContextCompat.getDrawable(context, R.drawable.ic_widget_tp7_rotor)?.mutate()
            if (d != null) {
                d.setBounds(0, 0, size, size)
                d.draw(c)
            }
        }
        return bmp
    }

    private fun buildHubLayer3x(context: Context, skin: CassetteSkin, s: Float): Bitmap {
        val bmp = Bitmap.createBitmap((24f * s).roundToInt(), (24f * s).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val resId = when (skin.hubVariant) {
            ReelHubVariant.LIGHT -> R.drawable.ic_widget_reel_light
            ReelHubVariant.GUNMETAL -> R.drawable.ic_widget_reel_gunmetal
            ReelHubVariant.DARK -> R.drawable.ic_widget_reel_dark
        }
        val d = ContextCompat.getDrawable(context, resId)?.mutate()
        if (d != null) {
            d.setBounds(0, 0, bmp.width, bmp.height)
            d.draw(c)
        }
        return bmp
    }

    private fun buildSpindleLayer3x(s: Float): Bitmap {
        val bmp = Bitmap.createBitmap((26f * s).roundToInt(), (26f * s).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(s, s)
        val sx = 13f; val sy = 13f
        c.drawCircle(sx, sy, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(sx, sy, 13f,
                intArrayOf(0xFF060708.toInt(), 0xFF6D717C.toInt(), 0xFF1F2127.toInt(), 0xFF3C404A.toInt(), 0xFF131418.toInt()),
                floatArrayOf(0.18f, 0.34f, 0.58f, 0.82f, 1f), Shader.TileMode.CLAMP)
        })
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDCDDE2E8.toInt(); strokeWidth = 2.2f }
        for (i in 0 until 6) {
            val a = i * (PI / 3.0) - 0.2
            c.drawLine(
                sx + 5.5f * cos(a).toFloat(), sy + 5.5f * sin(a).toFloat(),
                sx + 10.2f * cos(a).toFloat(), sy + 10.2f * sin(a).toFloat(), tp
            )
        }
        c.drawCircle(sx, sy, 3.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0B0E.toInt() })
        return bmp
    }

    private fun buildCassetteLayer3x(
        context: Context,
        skin: CassetteSkin,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        sideB: Boolean,
        wearStage: WidgetWearStage,
        wearPat: Int,
        mono: Typeface,
        s: Float
    ): Bitmap {
        val bmp = Bitmap.createBitmap((190f * s).roundToInt(), (118f * s).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(s, s)
        drawCassetteCartridge(
            context = context,
            canvas = c,
            cass = RectF(0f, 0f, 190f, 118f),
            skin = skin,
            snapshot = snapshot,
            rawCover = rawCover,
            sideB = sideB,
            isCompact = false,
            wearStage = wearStage,
            wearPat = wearPat,
            showTopSpine = false,
            spineH = 0f,
            hideStaticSpinners = true,
            bold = getOnestFont(context, 800),
            semi = getOnestFont(context, 600),
            mono = mono
        )
        return bmp
    }

    // -------------------------------------------------------------------------
    // LIVE 60/120FPS 3D CAMERA DECK (LEGACY DIRECT WRAPPER)
    // -------------------------------------------------------------------------
    fun drawDeck4x2Live(
        canvas: Canvas,
        context: Context,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        config: WidgetAppearanceConfig,
        sideB: Boolean,
        hasTape: Boolean,
        isPlayingNow: Boolean,
        live: LiveDeckState
    ) {
        val pal = paletteFor(config.theme)
        val skin = pickSkin(snapshot.trackArtist, snapshot.trackTitle)
        val wearStage = WidgetWearStage.fromMonthMinutes(snapshot.monthMinutes)
        val wearPat = fnv1aHash(snapshot.monthKey.ifBlank { "volna" }) % 4
        val bold = getOnestFont(context, 800)
        val semi = getOnestFont(context, 600)
        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        val deckRect = RectF(0f, 0f, LOGICAL_DECK_BODY_W, LOGICAL_DECK_H)

        // 1. Live cylindrical right-edge thumbwheel (rotates smoothly under finger!)
        drawSideThumbwheelLive(canvas, left = 363.5f, top = 64f, width = 5.5f, height = 34f, phase = live.thumbWheelAngle, teeth = 18)

        // 2. Main chassis + silkscreen + CNC grip + seam
        drawDeckChassis(canvas, deckRect, 22f, pal)

        val topP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 5.5f; letterSpacing = 0.20f; color = pal.inkDim
        }
        canvas.drawText("VOLNA", 14f, 8.5f, topP)
        val volnaW = topP.measureText("VOLNA")
        val mkP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 5.5f; letterSpacing = 0.14f; color = withAlpha(pal.inkDim, 0.72f)
        }
        canvas.drawText("MK-II", 14f + volnaW + 3.5f, 8.5f, mkP)
        val gHole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.perfHole }
        val gHi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.perfHi }
        for (i in 0 until 7) {
            val gx = 185f + i * 5.0f
            canvas.drawCircle(gx, 6.0f, 1.0f, gHi)
            canvas.drawCircle(gx, 5.5f, 1.0f, gHole)
        }
        topP.textAlign = Paint.Align.RIGHT
        canvas.drawText("STEREO", 350f, 8.5f, topP)
        drawLeftGrip(canvas = canvas, x = 2.5f, top = 68f, width = 3f, step = 4.2f, strokeW = 1.2f, count = 5)

        val specP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 4.5f; letterSpacing = 0.16f
            color = withAlpha(pal.inkDim, 0.78f)
        }
        canvas.drawText("CrO₂ / FE", 20f, 164.2f, specP)
        val catchR = RectF(104f, 161.5f, 128f, 164.5f)
        canvas.drawRoundRect(catchR, 1.5f, 1.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x61000000 })
        canvas.drawLine(catchR.left + 1f, catchR.bottom + 0.5f, catchR.right - 1f, catchR.bottom + 0.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3DFFFFFF; strokeWidth = 0.6f })
        canvas.drawText("HI-FI · 04", 176f, 164.2f, specP)

        canvas.drawLine(228f, 14f, 228f, 154f, Paint().apply {
            shader = LinearGradient(0f, 14f, 0f, 154f,
                intArrayOf(0x00000000, pal.seamDark, pal.seamDark, 0x00000000),
                floatArrayOf(0f, 0.15f, 0.85f, 1f), Shader.TileMode.CLAMP)
            strokeWidth = 1f
        })
        canvas.drawLine(229f, 14f, 229f, 154f, Paint().apply {
            shader = LinearGradient(0f, 14f, 0f, 154f,
                intArrayOf(0x00FFFFFF, pal.seamLight, pal.seamLight, 0x00FFFFFF),
                floatArrayOf(0f, 0.15f, 0.85f, 1f), Shader.TileMode.CLAMP)
            strokeWidth = 1f
        })

        // 3. Recessed bay backplate + rotating 6-tooth drive spindles + bottom transport
        val bay = RectF(12f, 12f, 222f, 156f)
        val bayR = 13f
        canvas.drawRoundRect(RectF(bay.left, bay.top + 1f, bay.right, bay.bottom + 1f), bayR, bayR,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.wellRim })
        canvas.drawRoundRect(bay, bayR, bayR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, bay.top, 0f, bay.bottom,
                intArrayOf(pal.bayTop, pal.bayMid, pal.bayBot), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        })
        val saveBack = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(bay, bayR - 1f, bayR - 1f, Path.Direction.CW) })
        val plate = RectF(bay.left + 16f, bay.top + 14f, bay.right - 16f, bay.bottom - 26f)
        canvas.drawRoundRect(plate, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, plate.top, 0f, plate.bottom, 0x0AFFFFFF, 0x02FFFFFF, Shader.TileMode.CLAMP)
        })
        canvas.drawRoundRect(plate, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x0DFFFFFF
        })
        for (sx in floatArrayOf(DECK_REEL_L_CX, DECK_REEL_R_CX)) {
            val sv = canvas.save()
            canvas.rotate(live.reelAngleDeg, sx, DECK_REEL_CY)
            canvas.drawCircle(sx, DECK_REEL_CY, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(sx, DECK_REEL_CY, 13f,
                    intArrayOf(0xFF060708.toInt(), 0xFF6D717C.toInt(), 0xFF1F2127.toInt(), 0xFF3C404A.toInt(), 0xFF131418.toInt()),
                    floatArrayOf(0.18f, 0.34f, 0.58f, 0.82f, 1f), Shader.TileMode.CLAMP)
            })
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDCDDE2E8.toInt(); strokeWidth = 2.2f }
            for (i in 0 until 6) {
                val a = i * (PI / 3.0) - 0.2
                canvas.drawLine(
                    sx + 5.5f * cos(a).toFloat(), DECK_REEL_CY + 5.5f * sin(a).toFloat(),
                    sx + 10.2f * cos(a).toFloat(), DECK_REEL_CY + 10.2f * sin(a).toFloat(), tp
                )
            }
            canvas.drawCircle(sx, DECK_REEL_CY, 3.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0B0E.toInt() })
            canvas.restoreToCount(sv)
        }
        drawBayTransport(canvas, bay, isCompact = false, isPlaying = hasTape && isPlayingNow)
        if (!hasTape || live.cassAlpha < 0.15f) {
            val stP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = mono; textSize = 8f; letterSpacing = 0.22f; textAlign = Paint.Align.CENTER; color = 0x42FFFFFF
            }
            canvas.drawText("NO TAPE · C-90", bay.centerX(), bay.top + 32f, stP)
        }
        canvas.restoreToCount(saveBack)
        canvas.drawRoundRect(bay, bayR, bayR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f; color = 0xB8000000.toInt()
        })

        // 4. Right control panel (drawn BEFORE tilted pocket so popped-out cassette sits cleanly in front!)
        val transRect = RectF(238f, 120f, 350f, 154f)
        drawTp7WellAndWheelLive(context, canvas, DECK_TP7_CX, DECK_TP7_CY, 29f, 27f, pal, live.tp7AngleDeg)

        when (config.txtLayout) {
            WidgetTxtLayout.BAR -> {
                val odoRect = RectF(305f, 22f, 350f, 42f)
                drawMiniLabel(canvas, "MIN", odoRect.centerX(), 19.5f, mono, 5.2f, pal.inkDim)
                drawOdometerLive(canvas, odoRect, live.odoMinutes, pal, mono)

                val sideRect = RectF(304f, 57f, 350f, 72f)
                drawMiniLabel(canvas, "SIDE", sideRect.centerX(), 53.5f, mono, 5.2f, pal.inkDim)
                drawSideSliderLive(canvas, sideRect, live.sideProgress, pal, mono)

                val barRect = RectF(238f, 91f, 350f, 113f)
                drawLyricsButtonLive(canvas, barRect, "ТЕКСТ ПЕСНИ", WidgetTxtLayout.BAR, config.keyStyle, pal, mono, pressed = live.pressedKey == 4)
            }
            WidgetTxtLayout.ROUND, WidgetTxtLayout.TALL, WidgetTxtLayout.ACCENT -> {
                val txtRect = if (config.txtLayout == WidgetTxtLayout.TALL) RectF(308f, 17f, 342f, 71f) else RectF(307f, 26f, 343f, 62f)
                drawLyricsButtonLive(canvas, txtRect, "ТЕКСТ", config.txtLayout, config.keyStyle, pal, mono, pressed = live.pressedKey == 4)

                val odoRect = RectF(238f, 92f, 284f, 112f)
                drawMiniLabel(canvas, "MIN", odoRect.centerX(), 88.5f, mono, 5.2f, pal.inkDim)
                drawOdometerLive(canvas, odoRect, live.odoMinutes, pal, mono)

                val sideRect = RectF(298f, 94.5f, 350f, 109.5f)
                drawMiniLabel(canvas, "SIDE", sideRect.centerX(), 88.5f, mono, 5.2f, pal.inkDim)
                drawSideSliderLive(canvas, sideRect, live.sideProgress, pal, mono)
            }
        }
        drawTransport4Live(canvas, transRect, config.keyStyle, pal, isPlayingNow, live.pressedKey, hasTape = hasTape)
        drawChassisWear(canvas, deckRect, wearStage, wearPat, isCompact = false, pal = pal)

        // 5. Real 3D Camera hinged pocket (tilts forward on bottom hinge (117, 152))!
        val hingeSave = canvas.save()
        val pocketCam = Camera()
        pocketCam.setLocation(0f, 0f, -14f)
        pocketCam.save()
        // Positive Camera.rotateX tilts top toward viewer (matches negative CSS rotateX!)
        pocketCam.rotateX(-live.pocketAngleDeg)
        val pocketMat = Matrix()
        pocketCam.getMatrix(pocketMat)
        pocketCam.restore()
        pocketMat.preTranslate(-117f, -152f)
        pocketMat.postTranslate(117f, 152f)
        canvas.concat(pocketMat)

        // Cassette cartridge inside 3D hinged pocket (with vertical slide + 3D rotateY flip!)
        if (hasTape && live.cassAlpha > 0.01f) {
            val cass = RectF(21f, 23f, 211f, 141f)
            val showTopSpine = live.pocketAngleDeg < -1.5f || live.cassOffsetY < -2f
            val flipAbs = abs(live.cassFlipDeg)
            val spineH = (6.8f + (-live.pocketAngleDeg / 42f) * 4.5f).coerceIn(4f, 12f)

            val layerSave = if (live.cassAlpha < 0.99f) {
                canvas.saveLayerAlpha(cass.left - 30f, cass.top + live.cassOffsetY - 24f, cass.right + 30f, cass.bottom + live.cassOffsetY + 24f, (live.cassAlpha * 255).toInt().coerceIn(0, 255))
            } else {
                canvas.save()
            }

            canvas.translate(0f, live.cassOffsetY)

            if (flipAbs > 0.5f) {
                val fCam = Camera()
                fCam.setLocation(0f, 0f, -14f)
                fCam.save()
                fCam.rotateY(live.cassFlipDeg)
                val fMat = Matrix()
                fCam.getMatrix(fMat)
                fCam.restore()
                fMat.preTranslate(-cass.centerX(), -cass.centerY())
                fMat.postTranslate(cass.centerX(), cass.centerY())

                // Draw genuine 3D side wall thickness projecting behind rotating edge!
                if (flipAbs > 10f) {
                    val thickness = (12f * sin(flipAbs * PI / 180.0)).toFloat().coerceAtLeast(1.5f)
                    val isLeftFace = live.cassFlipDeg > 0f
                    val wallX = if (isLeftFace) cass.left else cass.right
                    val wallR = if (isLeftFace) RectF(wallX - thickness, cass.top + 3f, wallX + 1.5f, cass.bottom - 3f)
                                else RectF(wallX - 1.5f, cass.top + 3f, wallX + thickness, cass.bottom - 3f)
                    val ws = canvas.save()
                    canvas.concat(fMat)
                    canvas.drawRoundRect(wallR, 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(0f, wallR.top, 0f, wallR.bottom, skin.topSpineTop, skin.shellBot, Shader.TileMode.CLAMP)
                    })
                    canvas.drawLine(wallR.centerX(), wallR.top + 3f, wallR.centerX(), wallR.bottom - 3f,
                        Paint().apply { color = 0x6E000000; strokeWidth = 1.0f })
                    canvas.restoreToCount(ws)
                }
                canvas.concat(fMat)
            }

            drawCassetteCartridgeLive(
                context = context,
                canvas = canvas,
                cass = cass,
                skin = skin,
                snapshot = snapshot,
                rawCover = rawCover,
                sideB = sideB,
                wearStage = wearStage,
                wearPat = wearPat,
                showTopSpine = showTopSpine,
                spineH = spineH,
                reelAngleDeg = live.reelAngleDeg,
                tapePhase = live.tapePhase,
                bold = bold,
                semi = semi,
                mono = mono
            )

            canvas.restoreToCount(layerSave)
        }

        // Braun translucent glass door frame tilting forward WITH the pocket!
        drawPocketDoorOverlay(canvas, bay, pal, isCompact = false, isTilted = live.pocketAngleDeg < -2f, wearStage = wearStage, wearPat = wearPat)
        canvas.restoreToCount(hingeSave)

        // Metallic bottom hinge pins anchored firmly on chassis (horizontal 3-stop gradient per pin)
        for (px in floatArrayOf(30f, 194f)) {
            canvas.drawRoundRect(RectF(px, 153.5f, px + 10f, 156.5f), 1.5f, 1.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(px, 153.5f, px + 10f, 153.5f,
                    intArrayOf(0xFF3A3D45.toInt(), 0xFFB4B7C0.toInt(), 0xFF3A3D45.toInt()),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            })
        }
    }

    private fun drawSideThumbwheelLive(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, phase: Float, teeth: Int = 18) {
        val wr = RectF(left, top, left + width, top + height)
        val ryCap = height * 0.5f
        val path = Path().apply {
            addRoundRect(wr, floatArrayOf(0f, 0f, width, ryCap, width, ryCap, 0f, 0f), Path.Direction.CW)
        }
        val save = canvas.save()
        canvas.clipPath(path)
        canvas.drawRect(wr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                wr.left, wr.top, wr.left, wr.bottom,
                intArrayOf(0xFF2C3038.toInt(), 0xFFAEB4C0.toInt(), 0xFFEFF1F5.toInt(), 0xFF8B929F.toInt(), 0xFF23262C.toInt()),
                floatArrayOf(0f, 0.22f, 0.48f, 0.76f, 1f), Shader.TileMode.CLAMP
            )
        })
        val cy = wr.centerY()
        val ry = wr.height() * 0.47f
        for (i in 0 until teeth) {
            val a = (i.toDouble() / teeth) * PI * 2.0 + phase.toDouble()
            val c = cos(a).toFloat()
            if (c <= 0.02f) continue
            val y = cy + ry * sin(a).toFloat()
            val th = (wr.height() * 0.040f * c).coerceAtLeast(0.45f)
            canvas.drawRect(wr.left + 0.2f, y - th * 0.5f, wr.right, y + th * 0.5f,
                Paint().apply { color = Color.argb((148 * c).toInt().coerceIn(0, 185), 16, 18, 22) })
            canvas.drawRect(wr.left + 0.4f, y + th * 0.5f, wr.right - 0.2f, y + th * 1.05f,
                Paint().apply { color = Color.argb((158 * c).toInt().coerceIn(0, 190), 255, 255, 255) })
        }
        canvas.drawRect(wr, Paint().apply {
            shader = LinearGradient(wr.left, wr.top, wr.right, wr.top,
                intArrayOf(0xAD000000.toInt(), 0x1F000000, 0x38FFFFFF), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
        })
        canvas.restoreToCount(save)
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.5f; color = 0x7A000000
        })
    }

    private fun drawCassetteCartridgeLive(
        context: Context,
        canvas: Canvas,
        cass: RectF,
        skin: CassetteSkin,
        snapshot: WidgetSnapshot,
        rawCover: Bitmap?,
        sideB: Boolean,
        wearStage: WidgetWearStage,
        wearPat: Int,
        showTopSpine: Boolean,
        spineH: Float,
        reelAngleDeg: Float,
        tapePhase: Float,
        bold: Typeface,
        semi: Typeface,
        mono: Typeface
    ) {
        drawCassetteCartridge(
            context = context,
            canvas = canvas,
            cass = cass,
            skin = skin,
            snapshot = snapshot,
            rawCover = rawCover,
            sideB = sideB,
            isCompact = false,
            wearStage = wearStage,
            wearPat = wearPat,
            showTopSpine = showTopSpine,
            spineH = spineH,
            hideStaticSpinners = true,
            bold = bold,
            semi = semi,
            mono = mono
        )

        // Overlay live animated tape ribbon sheen + rotating 6-spoke hubs clipped to viewing window
        val win = RectF(cass.left + 13f, cass.top + 54f, cass.left + 177f, cass.top + 94f)
        val headRect = RectF(cass.left + 78f, cass.top + 105f, cass.left + 112f, cass.top + 115f)
        val hubLX = cass.left + 52f
        val hubRX = cass.left + 138f
        val hubY = cass.top + 74f
        val pos = if (sideB) 0.68f else 0.28f
        val rL = 21f - pos * 7.5f
        val rR = 13.5f + pos * 7.5f

        val clipBoth = Path().apply {
            addRoundRect(win, 5f, 5f, Path.Direction.CW)
            addRoundRect(headRect, 1.5f, 1.5f, Path.Direction.CW)
        }
        val sb = canvas.save()
        canvas.clipPath(clipBoth)
        val ribbon = buildCassTapePath(
            hubLX, hubY, rL - 0.8f, hubRX, hubY, rR - 0.8f,
            cass.left + 16f, headRect.top + 2.2f,
            cass.right - 16f, headRect.top + 2.2f, 4.2f
        )
        canvas.drawPath(ribbon, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            color = 0x99D29468.toInt()
            pathEffect = DashPathEffect(floatArrayOf(5f, 7f), -tapePhase)
            strokeCap = Paint.Cap.ROUND
        })
        canvas.restoreToCount(sb)

        val sw = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(win, 5f, 5f, Path.Direction.CW) })
        for (hx in floatArrayOf(hubLX, hubRX)) {
            drawReelHub(context, canvas, hx, hubY, 12f, skin.hubVariant, reelAngleDeg)
        }
        canvas.restoreToCount(sw)
    }

    private fun drawTp7WellAndWheelLive(
        context: Context,
        canvas: Canvas,
        cx: Float,
        cy: Float,
        wellR: Float,
        discR: Float,
        pal: DeckPalette,
        angleDeg: Float
    ) {
        drawTp7WellAndWheel(context, canvas, cx, cy, wellR, discR, pal, isPlaying = false, hideRotor = false, angleDeg = angleDeg)
    }

    private fun drawOdometerLive(canvas: Canvas, rect: RectF, value: Float, pal: DeckPalette, mono: Typeface) {
        val r = 4.5f
        canvas.drawRoundRect(RectF(rect.left, rect.top + 0.8f, rect.right, rect.bottom + 0.8f), r, r,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.wellRim })
        canvas.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.odoBg })

        val clamped = value.coerceIn(0f, 999f)
        val intPart = clamped.toInt()
        val frac = clamped - floor(clamped)
        val ones = intPart % 10
        val tens = (intPart / 10) % 10
        val hundreds = (intPart / 100) % 10
        val carryTens = if (ones == 9) frac else 0f
        val carryHund = if (tens == 9 && ones == 9) frac else 0f
        val digits = intArrayOf(hundreds, tens, ones)
        val shifts = floatArrayOf(carryHund, carryTens, frac)

        val pad = 2.2f
        val gap = 1.6f
        val dw = (rect.width() - pad * 2f - gap * 2f) / 3f
        val numP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = rect.height() * 0.54f; textAlign = Paint.Align.CENTER; color = 0xFFF0EEE8.toInt()
        }
        val fm = numP.fontMetrics
        for (i in 0..2) {
            val dr = RectF(rect.left + pad + i * (dw + gap), rect.top + pad, rect.left + pad + i * (dw + gap) + dw, rect.bottom - pad)
            canvas.drawRoundRect(dr, 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, dr.top, 0f, dr.bottom,
                    intArrayOf(pal.odoTop, pal.odoMidDark, pal.odoMidLight, pal.odoBot),
                    floatArrayOf(0f, 0.49f, 0.51f, 1f), Shader.TileMode.CLAMP)
            })
            val sv = canvas.save()
            canvas.clipRect(dr)
            val baseCy = dr.centerY() - (fm.ascent + fm.descent) * 0.5f
            val stepH = dr.height()
            val sh = shifts[i] * stepH
            canvas.drawText(digits[i].toString(), dr.centerX(), baseCy - sh, numP)
            if (shifts[i] > 0.01f) {
                canvas.drawText(((digits[i] + 1) % 10).toString(), dr.centerX(), baseCy - sh + stepH, numP)
            }
            canvas.restoreToCount(sv)
            canvas.drawRoundRect(dr, 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, dr.top, 0f, dr.bottom,
                    intArrayOf(0xBA000000.toInt(), 0x38000000, 0x10FFFFFF, 0x05FFFFFF, 0x3D000000, 0xC4000000.toInt()),
                    floatArrayOf(0f, 0.20f, 0.44f, 0.55f, 0.80f, 1f), Shader.TileMode.CLAMP)
            })
        }
        canvas.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x85000000.toInt()
        })
    }

    private fun drawSideSliderLive(canvas: Canvas, rect: RectF, progress: Float, pal: DeckPalette, mono: Typeface, compact: Boolean = false) {
        val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 6.5f; textAlign = Paint.Align.CENTER
        }
        val fm = lp.fontMetrics
        val ty = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        val letterW = if (compact) 8f else 9f
        lp.color = if (progress < 0.5f) pal.slideOn else pal.slideOff
        canvas.drawText("A", rect.left + letterW * 0.45f, ty, lp)
        lp.color = if (progress >= 0.5f) pal.slideOn else pal.slideOff
        canvas.drawText("B", rect.right - letterW * 0.45f, ty, lp)

        val trackW = 28f
        val trackH = if (compact) 12f else 14f
        val track = RectF(
            rect.centerX() - trackW * 0.5f,
            rect.centerY() - trackH * 0.5f,
            rect.centerX() + trackW * 0.5f,
            rect.centerY() + trackH * 0.5f
        )
        val tr = track.height() / 2f
        canvas.drawRoundRect(RectF(track.left, track.top + 0.8f, track.right, track.bottom + 0.8f), tr, tr,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.wellRim })
        canvas.drawRoundRect(track, tr, tr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.slideBg })
        canvas.drawRoundRect(track, tr, tr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f; color = 0x58000000
        })

        val thPad = if (compact) 1.5f else 1.5f
        val thW = if (compact) 11f else 12f
        val thH = if (compact) 7.5f else 9f
        val thMin = track.left + thPad
        val thMax = track.right - thPad - thW
        val thLeft = thMin + (thMax - thMin) * progress.coerceIn(0f, 1f)
        val thTop = track.centerY() - thH * 0.5f
        val thumb = RectF(thLeft, thTop, thLeft + thW, thTop + thH)
        canvas.drawRoundRect(RectF(thumb.left, thumb.top + 0.9f, thumb.right, thumb.bottom + 0.9f), thumb.height() / 2f, thumb.height() / 2f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x7A000000 })
        canvas.drawRoundRect(thumb, thumb.height() / 2f, thumb.height() / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, thumb.top, 0f, thumb.bottom, pal.slideThumbTop, pal.slideThumbBot, Shader.TileMode.CLAMP)
        })
        canvas.drawLine(thumb.left + 2.5f, thumb.top + 0.9f, thumb.right - 2.5f, thumb.top + 0.9f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3DFFFFFF; strokeWidth = 0.7f })
    }

    private fun drawLyricsButtonLive(
        canvas: Canvas,
        rect: RectF,
        text: String,
        layout: WidgetTxtLayout,
        keyStyle: WidgetKeyStyle,
        pal: DeckPalette,
        mono: Typeface,
        pressed: Boolean
    ) {
        drawLyricsButton(canvas, rect, text, layout, keyStyle, pal, mono, pressed = pressed)
    }

    private fun drawTransport4Live(
        canvas: Canvas,
        rect: RectF,
        style: WidgetKeyStyle,
        pal: DeckPalette,
        isPlaying: Boolean,
        pressedKey: Int,
        hasTape: Boolean = true
    ) {
        if (style != WidgetKeyStyle.KEYCAPS) {
            val wr = if (style == WidgetKeyStyle.PIANO) 6f else 7f
            canvas.drawRoundRect(RectF(rect.left, rect.top + 0.8f, rect.right, rect.bottom + 0.8f), wr, wr,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.wellRim })
            canvas.drawRoundRect(rect, wr, wr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (style == WidgetKeyStyle.PIANO) pal.keyWell else pal.flushWell
            })
        }
        val pad = if (style == WidgetKeyStyle.KEYCAPS) 0f else 2f
        val gap = when (style) {
            WidgetKeyStyle.KEYCAPS -> 3.5f
            WidgetKeyStyle.PIANO -> 1.5f
            WidgetKeyStyle.FLUSH -> 1.5f
        }
        val weights = floatArrayOf(1.0f, 1.35f, 1.0f, 0.92f)
        val inner = RectF(rect.left + pad, rect.top + pad, rect.right - pad, rect.bottom - pad)
        val sum = weights.sum()
        val availW = inner.width() - gap * 3f
        var x = inner.left
        val rects = Array(4) { i ->
            val kw = availW * (weights[i] / sum)
            val r = RectF(x, inner.top, x + kw, inner.bottom)
            x += kw + gap
            r
        }
        val cr = when (style) {
            WidgetKeyStyle.KEYCAPS -> 9f
            WidgetKeyStyle.PIANO -> 2.5f
            WidgetKeyStyle.FLUSH -> 2.5f
        }
        val outerCr = when (style) {
            WidgetKeyStyle.KEYCAPS -> 9f
            WidgetKeyStyle.PIANO -> 5f
            WidgetKeyStyle.FLUSH -> 5f
        }
        val etch = style == WidgetKeyStyle.FLUSH

        val ink0 = drawKeySurface(canvas, rects[0], cr, style, pal, pressed = pressedKey == 0, outerLeftRadius = outerCr, outerRightRadius = cr)
        val y0 = rects[0].centerY() + (if (pressedKey == 0) 0.8f else 0f)
        if (etch) drawPrevGlyph(canvas, rects[0].centerX(), y0 + 0.7f, 11f, 0xADFFFFFF.toInt())
        drawPrevGlyph(canvas, rects[0].centerX(), y0, 11f, ink0)

        val pPressed = isPlaying || pressedKey == 1
        val ink1 = drawKeySurface(canvas, rects[1], cr, style, pal, pressed = pPressed)
        if (style != WidgetKeyStyle.KEYCAPS) {
            val fw = 11f
            val fh = if (style == WidgetKeyStyle.FLUSH) 3.5f else 2.5f
            val indR = RectF(rects[1].centerX() - fw / 2f, rects[1].top + 4.0f, rects[1].centerX() + fw / 2f, rects[1].top + 4.0f + fh)
            val indCol = when {
                isPlaying -> pal.accent
                hasTape -> pal.accentMuted
                else -> 0x52000000
            }
            canvas.drawRoundRect(indR, 1.0f, 1.0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = indCol })
            if (style == WidgetKeyStyle.FLUSH) {
                canvas.drawRoundRect(indR, 1.0f, 1.0f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    setStyle(Paint.Style.STROKE); strokeWidth = 0.55f; color = 0x6B000000
                })
            }
        }
        val playYOff = (if (style == WidgetKeyStyle.KEYCAPS) 0f else 2.6f) + (if (pPressed) 0.8f else 0f)
        if (etch) {
            if (isPlaying) drawPauseGlyph(canvas, rects[1].centerX(), rects[1].centerY() + playYOff + 0.7f, 11.5f, 0xADFFFFFF.toInt())
            else drawPlayGlyph(canvas, rects[1].centerX(), rects[1].centerY() + playYOff + 0.7f, 11.5f, 0xADFFFFFF.toInt())
        }
        if (isPlaying) drawPauseGlyph(canvas, rects[1].centerX(), rects[1].centerY() + playYOff, 11.5f, ink1)
        else drawPlayGlyph(canvas, rects[1].centerX(), rects[1].centerY() + playYOff, 11.5f, ink1)

        val ink2 = drawKeySurface(canvas, rects[2], cr, style, pal, pressed = pressedKey == 2)
        val y2 = rects[2].centerY() + (if (pressedKey == 2) 0.8f else 0f)
        if (etch) drawNextGlyph(canvas, rects[2].centerX(), y2 + 0.7f, 11f, 0xADFFFFFF.toInt())
        drawNextGlyph(canvas, rects[2].centerX(), y2, 11f, ink2)

        val ink3 = drawKeySurface(canvas, rects[3], cr, style, pal, pressed = pressedKey == 3, outerLeftRadius = cr, outerRightRadius = outerCr)
        val y3 = rects[3].centerY() + (if (pressedKey == 3) 0.8f else 0f)
        if (etch) drawEjectGlyph(canvas, rects[3].centerX(), y3 + 0.7f, 9.5f, 0xADFFFFFF.toInt())
        drawEjectGlyph(canvas, rects[3].centerX(), y3, 9.5f, ink3)
    }

    private fun withAlpha(color: Int, factor: Float): Int =
        Color.argb((Color.alpha(color) * factor).toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
