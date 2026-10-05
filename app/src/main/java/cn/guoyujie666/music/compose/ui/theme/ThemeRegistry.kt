package cn.guoyujie666.music.compose.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Registry of all 16 built-in themes, ported from createThemes.js.
 * Each theme is defined by a primary color; the full M3 ColorScheme
 * is generated at runtime via ColorGenerator.
 */
object ThemeRegistry {

    data class ThemeConfig(
        val id: String,
        val name: String,
        val isDark: Boolean,
        val primary: Color,
        val font: Color? = null,
        val backgroundImage: String? = null
    )

    val themes: List<ThemeConfig> = listOf(
        ThemeConfig("green", "绿意盎然", false, Color(77, 175, 124)),
        ThemeConfig("blue", "蓝田生玉", false, Color(52, 152, 219)),
        ThemeConfig("blue_plus", "蛋雅深蓝", false, Color(77, 131, 175)),
        ThemeConfig("orange", "橙黄橘绿", false, Color(245, 171, 53)),
        ThemeConfig("brown", "泥牛入海", false, Color(188, 128, 68)),
        ThemeConfig("red", "热情似火", false, Color(214, 69, 65)),
        ThemeConfig("pink", "粉装玉琢", false, Color(241, 130, 141)),
        ThemeConfig("purple", "重斤球紫", false, Color(155, 89, 182)),
        ThemeConfig("grey", "灰常美丽", false, Color(108, 122, 137)),
        ThemeConfig("ming", "青出于黑", false, Color(51, 110, 123)),
        ThemeConfig("blue2", "清热板蓝", false, Color(79, 98, 208)),
        ThemeConfig("black", "黑灯瞎火", true,
            Color(190, 190, 190), Color(255, 255, 255), "bg_landing_moon"),
        ThemeConfig("mid_autumn", "月里嫦娥", false,
            Color(74, 55, 82), null, "bg_jqbg"),
        ThemeConfig("naruto", "木叶之村", false,
            Color(87, 144, 167), null, "bg_myzcbg"),
        ThemeConfig("china_ink", "近墨者黑", false,
            Color(47, 47, 47), null, "bg_china_ink"),
        ThemeConfig("happy_new_year", "新年快乐", false,
            Color(192, 57, 43), null, "bg_xnkl"),
    )

    private val themeMap: Map<String, ThemeConfig> = themes.associateBy { it.id }

    fun getThemeById(id: String): ThemeConfig = themeMap[id] ?: themeMap["green"]!!

    /** Generate a 2025 Expressive color scheme while preserving legacy theme IDs. */
    fun buildColorScheme(config: ThemeConfig): ColorScheme =
        expressiveColorScheme(seedColor = config.primary, isDark = config.isDark)
}
