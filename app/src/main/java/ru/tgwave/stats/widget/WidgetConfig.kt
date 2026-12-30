package ru.tgwave.stats.widget

import android.content.Context
import java.io.File

enum class WidgetTheme(val id: String, val label: String) {
    BRAUN("braun", "Серебро"),
    TITAN("titan", "Титан"),
    SONY("sony", "Синий");

    companion object {
        fun fromId(raw: String?): WidgetTheme =
            entries.firstOrNull { it.id == raw } ?: BRAUN
    }
}

enum class WidgetKeyStyle(val id: String, val label: String) {
    FLUSH("flush", "Металл"),
    PIANO("piano", "Пианино"),
    KEYCAPS("keycaps", "Кейкапы");

    companion object {
        fun fromId(raw: String?): WidgetKeyStyle =
            entries.firstOrNull { it.id == raw } ?: FLUSH
    }
}

enum class WidgetTxtLayout(val id: String, val label: String) {
    BAR("bar", "Полоса"),
    ROUND("round", "Круглая"),
    TALL("tall", "Высокая"),
    ACCENT("accent", "Акцент");

    companion object {
        fun fromId(raw: String?): WidgetTxtLayout =
            entries.firstOrNull { it.id == raw } ?: BAR
    }
}

enum class WidgetWearStage(
    val id: String,
    val label: String,
    val rangeLabel: String,
    val minMonthMinutes: Int
) {
    MINT("mint", "Новый", "0–5 ч", 0),
    STUDIO("studio", "Потёртый", "5–15 ч", 300),
    POCKET("pocket", "Карманный", "15–30 ч", 900),
    VINTAGE("vintage", "Старый", "30+ ч", 1800);

    companion object {
        fun fromMonthMinutes(minutes: Int): WidgetWearStage = when {
            minutes >= VINTAGE.minMonthMinutes -> VINTAGE
            minutes >= POCKET.minMonthMinutes -> POCKET
            minutes >= STUDIO.minMonthMinutes -> STUDIO
            else -> MINT
        }
    }
}

data class WidgetAppearanceConfig(
    val theme: WidgetTheme = WidgetTheme.BRAUN,
    val keyStyle: WidgetKeyStyle = WidgetKeyStyle.FLUSH,
    val txtLayout: WidgetTxtLayout = WidgetTxtLayout.BAR
)

data class WidgetPortalConfig(
    val yFraction: Float = 0.18f,
    val scale: Float = 0.94f,
    val pageIndex: Int = 0,
    val totalPages: Int = 3,
    val hasCustomBg: Boolean = false,
    val bgDim: Float = 0.12f
)

object WidgetPrefs {
    private const val PREFS_NAME = "tg_wave_prefs"
    private const val KEY_THEME = "widget_theme_v1"
    private const val KEY_KEYS = "widget_keys_v1"
    private const val KEY_TXT_LAYOUT = "widget_txt_layout_v1"
    private const val KEY_SIDE_B = "widget_side_b_v1"
    private const val KEY_EJECTED = "widget_ejected_v1"
    private const val KEY_PORTAL_Y = "portal_y_v1"
    private const val KEY_PORTAL_SCALE = "portal_scale_v1"
    private const val KEY_PORTAL_PAGE = "portal_page_v1"
    private const val KEY_PORTAL_TOTAL_PAGES = "portal_total_pages_v1"
    private const val KEY_PORTAL_BG_DIM = "portal_bg_dim_v1"
    private const val KEY_PORTAL_SCROLL_ACTIVE = "portal_scroll_active_v1"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAppearance(context: Context): WidgetAppearanceConfig {
        val p = prefs(context)
        return WidgetAppearanceConfig(
            theme = WidgetTheme.fromId(p.getString(KEY_THEME, null)),
            keyStyle = WidgetKeyStyle.fromId(p.getString(KEY_KEYS, null)),
            txtLayout = WidgetTxtLayout.fromId(p.getString(KEY_TXT_LAYOUT, null))
        )
    }

    fun saveAppearance(context: Context, config: WidgetAppearanceConfig) {
        prefs(context).edit()
            .putString(KEY_THEME, config.theme.id)
            .putString(KEY_KEYS, config.keyStyle.id)
            .putString(KEY_TXT_LAYOUT, config.txtLayout.id)
            .apply()
    }

    fun isSideB(context: Context): Boolean = prefs(context).getBoolean(KEY_SIDE_B, false)

    fun setSideB(context: Context, sideB: Boolean) {
        prefs(context).edit().putBoolean(KEY_SIDE_B, sideB).apply()
    }

    fun isEjected(context: Context): Boolean = prefs(context).getBoolean(KEY_EJECTED, false)

    fun setEjected(context: Context, ejected: Boolean) {
        prefs(context).edit().putBoolean(KEY_EJECTED, ejected).apply()
    }

    fun portalBgFile(context: Context): File = File(context.applicationContext.filesDir, "volna_portal_bg.jpg")

    fun loadPortal(context: Context): WidgetPortalConfig {
        val p = prefs(context)
        val hasBg = portalBgFile(context).let { it.exists() && it.length() > 128L }
        return WidgetPortalConfig(
            yFraction = p.getFloat(KEY_PORTAL_Y, 0.18f).coerceIn(0.05f, 0.78f),
            scale = p.getFloat(KEY_PORTAL_SCALE, 0.94f).coerceIn(0.74f, 0.98f),
            pageIndex = p.getInt(KEY_PORTAL_PAGE, 0).coerceIn(0, 7),
            totalPages = p.getInt(KEY_PORTAL_TOTAL_PAGES, 3).coerceIn(2, 6),
            hasCustomBg = hasBg,
            bgDim = p.getFloat(KEY_PORTAL_BG_DIM, 0.12f).coerceIn(0f, 0.65f)
        )
    }

    fun savePortal(context: Context, cfg: WidgetPortalConfig) {
        prefs(context).edit()
            .putFloat(KEY_PORTAL_Y, cfg.yFraction.coerceIn(0.05f, 0.78f))
            .putFloat(KEY_PORTAL_SCALE, cfg.scale.coerceIn(0.74f, 0.98f))
            .putInt(KEY_PORTAL_PAGE, cfg.pageIndex.coerceIn(0, 7))
            .putInt(KEY_PORTAL_TOTAL_PAGES, cfg.totalPages.coerceIn(2, 6))
            .putFloat(KEY_PORTAL_BG_DIM, cfg.bgDim.coerceIn(0f, 0.65f))
            .apply()
    }

    fun isPortalScrollActive(context: Context): Boolean = prefs(context).getBoolean(KEY_PORTAL_SCROLL_ACTIVE, false)

    fun setPortalScrollActive(context: Context, active: Boolean) {
        prefs(context).edit().putBoolean(KEY_PORTAL_SCROLL_ACTIVE, active).apply()
    }
}
