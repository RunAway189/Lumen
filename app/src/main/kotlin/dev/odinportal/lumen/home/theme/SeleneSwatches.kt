package dev.odinportal.lumen.home.theme

import androidx.compose.ui.graphics.Color

/**
 * Each Selene theme's swatches (`palettes.json` Swatches): background, its lighter step, the text colour, the accent and
 * the theme's other colours, for the theme picker's tiles and colour chips.
 */
object SeleneSwatches {
    private val byTheme: Map<String, List<Color>> = mapOf(
        "selene" to listOf(Color(0xFF0A142C), Color(0xFF1A2A4A), Color(0xFFEBEBEB), Color(0xFF9CCBFF), Color(0xFFFF6B6B), Color(0xFF3DDC84)),
        "catppuccin-latte" to listOf(Color(0xFFEFF1F5), Color(0xFFDCE0E8), Color(0xFF4C4F69), Color(0xFF1E66F5), Color(0xFFD20F39), Color(0xFFD84E2B), Color(0xFFDF8E1D), Color(0xFF40A02B), Color(0xFF179299), Color(0xFFEA76CB)),
        "catppuccin" to listOf(Color(0xFF1E1E2E), Color(0xFF313244), Color(0xFFCDD6F4), Color(0xFF89B4FA), Color(0xFFF38BA8), Color(0xFFF6B6AB), Color(0xFFF9E2AF), Color(0xFFA6E3A1), Color(0xFF94E2D5), Color(0xFFF5C2E7)),
        "ethereal" to listOf(Color(0xFF060B1E), Color(0xFF131A3A), Color(0xFFFFCEAD), Color(0xFF7D82D9), Color(0xFFED5B5A), Color(0xFFEB8B54), Color(0xFFE9BB4F), Color(0xFF92A593), Color(0xFFA3BFD1), Color(0xFFC89DC1)),
        "everforest" to listOf(Color(0xFF2D353B), Color(0xFF343F44), Color(0xFFD3C6AA), Color(0xFF7FBBB3), Color(0xFFE67E80), Color(0xFFE09D7F), Color(0xFFDBBC7F), Color(0xFFA7C080), Color(0xFF83C092), Color(0xFFD699B6)),
        "flexoki-light" to listOf(Color(0xFFFFFCF0), Color(0xFFE6E4D9), Color(0xFF100F0F), Color(0xFF205EA6), Color(0xFFD14D41), Color(0xFFD0772B), Color(0xFFD0A215), Color(0xFF879A39), Color(0xFF3AA99F), Color(0xFFCE5D97)),
        "gruvbox" to listOf(Color(0xFF282828), Color(0xFF3C3836), Color(0xFFD4BE98), Color(0xFF7DAEA3), Color(0xFFEA6962), Color(0xFFE1875C), Color(0xFFD8A657), Color(0xFFA9B665), Color(0xFF89B482), Color(0xFFD3869B)),
        "hackerman" to listOf(Color(0xFF0B0C16), Color(0xFF151828), Color(0xFFDDF7FF), Color(0xFF82FB9C), Color(0xFF50F872), Color(0xFF50F7A3), Color(0xFF50F7D4), Color(0xFF4FE88F), Color(0xFF7CF8F7), Color(0xFF829DD4), Color(0xFF86A7DF)),
        "kanagawa" to listOf(Color(0xFF1F1F28), Color(0xFF223249), Color(0xFFDCD7BA), Color(0xFFC34043), Color(0xFFC17158), Color(0xFFC0A36E), Color(0xFF76946A), Color(0xFF6A9589), Color(0xFF7E9CD8), Color(0xFF957FB8)),
        "last-horizon" to listOf(Color(0xFF0C0B0C), Color(0xFFFAFCFB), Color(0xFFB59790), Color(0xFFC38B7B), Color(0xFF6B5E73), Color(0xFF87A9B0), Color(0xFFA5A0B6), Color(0xFFC4D8E2)),
        "lumon" to listOf(Color(0xFF16242D), Color(0xFF1B2D40), Color(0xFFD6E2EE), Color(0xFF8BC9EB), Color(0xFF4D86B0), Color(0xFF6FA4C9), Color(0xFF5E95BC), Color(0xFFB4E4F6), Color(0xFF6FB8E3)),
        "lupine" to listOf(Color(0xFFFAFAFA), Color(0xFFF5F5F5), Color(0xFF212121), Color(0xFF3264EB), Color(0xFFC900C4), Color(0xFF026FDE), Color(0xFF4A2FD0), Color(0xFF0C67DE), Color(0xFF8A4AD7)),
        "matte-black" to listOf(Color(0xFF121212), Color(0xFF1E1E1E), Color(0xFFBEBEBE), Color(0xFFE68E0D), Color(0xFFD35F5F), Color(0xFFC63D3D), Color(0xFFB91C1C), Color(0xFFFFC107)),
        "miasma" to listOf(Color(0xFF222222), Color(0xFF2C2C2C), Color(0xFFC2C2B0), Color(0xFF78824B), Color(0xFF685742), Color(0xFF8D6242), Color(0xFFB36D43), Color(0xFF5F875F), Color(0xFFC9A554), Color(0xFFBB7744)),
        "nord" to listOf(Color(0xFF2E3440), Color(0xFF3B4252), Color(0xFFD8DEE9), Color(0xFF81A1C1), Color(0xFFBF616A), Color(0xFFD5967A), Color(0xFFEBCB8B), Color(0xFFA3BE8C), Color(0xFF88C0D0), Color(0xFFB48EAD)),
        "osaka-jade" to listOf(Color(0xFF111C18), Color(0xFF23372B), Color(0xFFC1C497), Color(0xFF509475), Color(0xFFFF5345), Color(0xFFA2734B), Color(0xFF459451), Color(0xFF549E6A), Color(0xFF2DD5B7), Color(0xFFD2689C)),
        "retro-82" to listOf(Color(0xFF05182E), Color(0xFF0A2540), Color(0xFFF6DCAC), Color(0xFFFAA968), Color(0xFFF85525), Color(0xFFE97B3C), Color(0xFF028391), Color(0xFF8CBFB8), Color(0xFF3F8F8A)),
        "ristretto" to listOf(Color(0xFF2C2525), Color(0xFF3D2F2A), Color(0xFFE6D9DB), Color(0xFFF38D70), Color(0xFFFD6883), Color(0xFFFB9A77), Color(0xFFF9CC6C), Color(0xFFADDA78), Color(0xFF85DACC), Color(0xFFA8A9EB)),
        "rose-pine" to listOf(Color(0xFFFAF4ED), Color(0xFFF2E9E1), Color(0xFF575279), Color(0xFF56949F), Color(0xFFB4637A), Color(0xFFCF8057), Color(0xFFEA9D34), Color(0xFF286983), Color(0xFFD7827E), Color(0xFF907AA9)),
        "solitude" to listOf(Color(0xFF101315), Color(0xFFCACCCC), Color(0xFF798186), Color(0xFF565D60), Color(0xFFD9DBDC), Color(0xFF9FA5A9), Color(0xFF707070), Color(0xFFAEAEAE)),
        "tokyo-night" to listOf(Color(0xFF1A1B26), Color(0xFF24283B), Color(0xFFA9B1D6), Color(0xFF7AA2F7), Color(0xFFF7768E), Color(0xFFEB927B), Color(0xFFE0AF68), Color(0xFF9ECE6A), Color(0xFF449DAB), Color(0xFFAD8EE6)),
        "vantablack" to listOf(Color(0xFF000000), Color(0xFF1A1A1A), Color(0xFFFFFFFF), Color(0xFF8D8D8D), Color(0xFFA4A4A4), Color(0xFFB9B9B9), Color(0xFFCECECE), Color(0xFFB6B6B6), Color(0xFFB0B0B0), Color(0xFF9B9B9B)),
        "white" to listOf(Color(0xFFFFFFFF), Color(0xFFC0C0C0), Color(0xFF000000), Color(0xFF6E6E6E), Color(0xFF2A2A2A), Color(0xFF4A4A4A), Color(0xFF3A3A3A), Color(0xFF3E3E3E), Color(0xFF1A1A1A), Color(0xFF2E2E2E)),
    )

    fun of(themeId: String): List<Color> = byTheme[themeId] ?: byTheme.getValue("selene")
}
