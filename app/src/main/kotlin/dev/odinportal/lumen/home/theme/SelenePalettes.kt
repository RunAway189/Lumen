package dev.odinportal.lumen.home.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** One of Selene's themes (`theme/Palettes`): its colours for Lumen's tokens. [light] themes draw dark ink on light glass. */
@Immutable
class LumenPalette(val id: String, val name: String, val light: Boolean, val colors: LumenColors)

/**
 * Selene's palettes, in Selene's order (`palettes.json`), from each palette's resource dictionary: GlyphColor is the
 * accent, the Selene* keys the ink, focus, scrim, glass and success colours, and SeleneBaseBrush the backdrop.
 */
object SelenePalettes {
    val all: List<LumenPalette> = listOf(
        // Selene's own theme, Lumen's default (its id stays "selene" so saved settings keep it)
        LumenPalette("selene", "Lumen", light = false, LumenColors.Selene),
        LumenPalette(
            "catppuccin-latte", "Catppuccin Latte", light = true,
            LumenColors(
                accent = Color(0xFF1E66F5), accentLight = Color(0xFF4C4F69), accentInk = Color(0xFF7CA5F5),
                focus = Color(0xFF1E66F5), onFocus = Color(0xFFEFF1F5), ink = Color(0xFFEFF1F5),
                scrim = Color(0xFF20212C), glass = Color(0xFF2A2B3A), success = Color(0xFF40A02B),
                warning = Color(0xFFFF6B6B), overlay = Color(0xCC20212C), controlTrack = Color(0xFFDCE0E8),
                controlDark = Color(0xFFE3E4E8), backdropStops = listOf(0.0f to Color(0xFFDCE0E8), 1.0f to Color(0xFFD7D8DC)),
            ),
        ),
        LumenPalette(
            "catppuccin", "Catppuccin", light = false,
            LumenColors(
                accent = Color(0xFF89B4FA), accentLight = Color(0xFFCDD6F4), accentInk = Color(0xFF89B4FA),
                focus = Color(0xFF89B4FA), onFocus = Color(0xFF1E1E2E), ink = Color(0xFFCDD6F4),
                scrim = Color(0xFF101019), glass = Color(0xFF161622), success = Color(0xFFA6E3A1),
                warning = Color(0xFFF38BA8), overlay = Color(0xCC101019), controlTrack = Color(0xFF313244),
                controlDark = Color(0xFF161622), backdropStops = listOf(0.0f to Color(0xFF313244), 1.0f to Color(0xFF101019)),
            ),
        ),
        LumenPalette(
            "ethereal", "Ethereal", light = false,
            LumenColors(
                accent = Color(0xFF7D82D9), accentLight = Color(0xFFFFCEAD), accentInk = Color(0xFF7D82D9),
                focus = Color(0xFF7D82D9), onFocus = Color(0xFF060B1E), ink = Color(0xFFFFCEAD),
                scrim = Color(0xFF030610), glass = Color(0xFF040816), success = Color(0xFF92A593),
                warning = Color(0xFFED5B5A), overlay = Color(0xCC030610), controlTrack = Color(0xFF131A3A),
                controlDark = Color(0xFF040816), backdropStops = listOf(0.0f to Color(0xFF131A3A), 1.0f to Color(0xFF030610)),
            ),
        ),
        LumenPalette(
            "everforest", "Everforest", light = false,
            LumenColors(
                accent = Color(0xFF7FBBB3), accentLight = Color(0xFFD3C6AA), accentInk = Color(0xFF7FBBB3),
                focus = Color(0xFF7FBBB3), onFocus = Color(0xFF2D353B), ink = Color(0xFFD3C6AA),
                scrim = Color(0xFF181D20), glass = Color(0xFF21272C), success = Color(0xFFA7C080),
                warning = Color(0xFFE67E80), overlay = Color(0xCC181D20), controlTrack = Color(0xFF343F44),
                controlDark = Color(0xFF21272C), backdropStops = listOf(0.0f to Color(0xFF343F44), 1.0f to Color(0xFF181D20)),
            ),
        ),
        LumenPalette(
            "flexoki-light", "Flexoki Light", light = true,
            LumenColors(
                accent = Color(0xFF205EA6), accentLight = Color(0xFF100F0F), accentInk = Color(0xFF5886B8),
                focus = Color(0xFF205EA6), onFocus = Color(0xFFFFFCF0), ink = Color(0xFFFFFCF0),
                scrim = Color(0xFF070606), glass = Color(0xFF090808), success = Color(0xFF879A39),
                warning = Color(0xFFD14D41), overlay = Color(0xCC070606), controlTrack = Color(0xFFE6E4D9),
                controlDark = Color(0xFFF2EFE4), backdropStops = listOf(0.0f to Color(0xFFE6E4D9), 1.0f to Color(0xFFE5E2D8)),
            ),
        ),
        LumenPalette(
            "gruvbox", "Gruvbox", light = false,
            LumenColors(
                accent = Color(0xFF7DAEA3), accentLight = Color(0xFFD4BE98), accentInk = Color(0xFF7DAEA3),
                focus = Color(0xFF7DAEA3), onFocus = Color(0xFF282828), ink = Color(0xFFD4BE98),
                scrim = Color(0xFF161616), glass = Color(0xFF1E1E1E), success = Color(0xFFA9B665),
                warning = Color(0xFFEA6962), overlay = Color(0xCC161616), controlTrack = Color(0xFF3C3836),
                controlDark = Color(0xFF1E1E1E), backdropStops = listOf(0.0f to Color(0xFF3C3836), 1.0f to Color(0xFF161616)),
            ),
        ),
        LumenPalette(
            "hackerman", "Hackerman", light = false,
            LumenColors(
                accent = Color(0xFF82FB9C), accentLight = Color(0xFFDDF7FF), accentInk = Color(0xFF82FB9C),
                focus = Color(0xFF82FB9C), onFocus = Color(0xFF0B0C16), ink = Color(0xFFDDF7FF),
                scrim = Color(0xFF06060C), glass = Color(0xFF080910), success = Color(0xFF4FE88F),
                warning = Color(0xFF50F872), overlay = Color(0xCC06060C), controlTrack = Color(0xFF151828),
                controlDark = Color(0xFF080910), backdropStops = listOf(0.0f to Color(0xFF151828), 1.0f to Color(0xFF06060C)),
            ),
        ),
        LumenPalette(
            "kanagawa", "Kanagawa", light = false,
            LumenColors(
                accent = Color(0xFFDCD7BA), accentLight = Color(0xFFDCD7BA), accentInk = Color(0xFFDCD7BA),
                focus = Color(0xFFDCD7BA), onFocus = Color(0xFF1F1F28), ink = Color(0xFFDCD7BA),
                scrim = Color(0xFF111116), glass = Color(0xFF17171E), success = Color(0xFF76946A),
                warning = Color(0xFFC34043), overlay = Color(0xCC111116), controlTrack = Color(0xFF223249),
                controlDark = Color(0xFF17171E), backdropStops = listOf(0.0f to Color(0xFF223249), 1.0f to Color(0xFF111116)),
            ),
        ),
        LumenPalette(
            "last-horizon", "Last Horizon", light = false,
            LumenColors(
                accent = Color(0xFFB59790), accentLight = Color(0xFFE2DDDC), accentInk = Color(0xFFB59790),
                focus = Color(0xFFB59790), onFocus = Color(0xFF0C0B0C), ink = Color(0xFFE2DDDC),
                scrim = Color(0xFF060606), glass = Color(0xFF090809), success = Color(0xFF87A9B0),
                warning = Color(0xFFC38B7B), overlay = Color(0xCC060606), controlTrack = Color(0xFF0C0B0C),
                controlDark = Color(0xFF090809), backdropStops = listOf(0.0f to Color(0xFF0C0B0C), 1.0f to Color(0xFF060606)),
            ),
        ),
        LumenPalette(
            "lumon", "Frost", light = false,
            LumenColors(
                accent = Color(0xFF8BC9EB), accentLight = Color(0xFFF2FCFF), accentInk = Color(0xFF8BC9EB),
                focus = Color(0xFF8BC9EB), onFocus = Color(0xFF16242D), ink = Color(0xFFF2FCFF),
                scrim = Color(0xFF0B1216), glass = Color(0xFF101B21), success = Color(0xFF5E95BC),
                warning = Color(0xFF4D86B0), overlay = Color(0xCC0B1216), controlTrack = Color(0xFF1B2D40),
                controlDark = Color(0xFF101B21), backdropStops = listOf(0.0f to Color(0xFF1B2D40), 1.0f to Color(0xFF0B1216)),
            ),
        ),
        LumenPalette(
            "lupine", "Lupine", light = true,
            LumenColors(
                accent = Color(0xFF3264EB), accentLight = Color(0xFF000000), accentInk = Color(0xFF648AEF),
                focus = Color(0xFF3264EB), onFocus = Color(0xFFFAFAFA), ink = Color(0xFFFAFAFA),
                scrim = Color(0xFF0E0E0E), glass = Color(0xFF121212), success = Color(0xFF4A2FD0),
                warning = Color(0xFFC900C4), overlay = Color(0xCC0E0E0E), controlTrack = Color(0xFFF5F5F5),
                controlDark = Color(0xFFECECEC), backdropStops = listOf(0.0f to Color(0xFFF5F5F5), 1.0f to Color(0xFFDEDEDE)),
            ),
        ),
        LumenPalette(
            "matte-black", "Matte Black", light = false,
            LumenColors(
                accent = Color(0xFFE68E0D), accentLight = Color(0xFFBEBEBE), accentInk = Color(0xFFE68E0D),
                focus = Color(0xFFE68E0D), onFocus = Color(0xFF121212), ink = Color(0xFFBEBEBE),
                scrim = Color(0xFF090909), glass = Color(0xFF0D0D0D), success = Color(0xFFFFC107),
                warning = Color(0xFFD35F5F), overlay = Color(0xCC090909), controlTrack = Color(0xFF1E1E1E),
                controlDark = Color(0xFF0D0D0D), backdropStops = listOf(0.0f to Color(0xFF1E1E1E), 1.0f to Color(0xFF090909)),
            ),
        ),
        LumenPalette(
            "miasma", "Miasma", light = false,
            LumenColors(
                accent = Color(0xFF78824B), accentLight = Color(0xFFC2C2B0), accentInk = Color(0xFF92986E),
                focus = Color(0xFF78824B), onFocus = Color(0xFF222222), ink = Color(0xFFC2C2B0),
                scrim = Color(0xFF121212), glass = Color(0xFF191919), success = Color(0xFF5F875F),
                warning = Color(0xFFFF6B6B), overlay = Color(0xCC121212), controlTrack = Color(0xFF2C2C2C),
                controlDark = Color(0xFF191919), backdropStops = listOf(0.0f to Color(0xFF2C2C2C), 1.0f to Color(0xFF121212)),
            ),
        ),
        LumenPalette(
            "nord", "Nord", light = false,
            LumenColors(
                accent = Color(0xFF81A1C1), accentLight = Color(0xFFD8DEE9), accentInk = Color(0xFF92ADC9),
                focus = Color(0xFF81A1C1), onFocus = Color(0xFF2E3440), ink = Color(0xFFD8DEE9),
                scrim = Color(0xFF191C23), glass = Color(0xFF222730), success = Color(0xFFA3BE8C),
                warning = Color(0xFFBF616A), overlay = Color(0xCC191C23), controlTrack = Color(0xFF3B4252),
                controlDark = Color(0xFF222730), backdropStops = listOf(0.0f to Color(0xFF3B4252), 1.0f to Color(0xFF191C23)),
            ),
        ),
        LumenPalette(
            "osaka-jade", "Osaka Jade", light = false,
            LumenColors(
                accent = Color(0xFF509475), accentLight = Color(0xFFF7E8B2), accentInk = Color(0xFF69A17E),
                focus = Color(0xFF509475), onFocus = Color(0xFF111C18), ink = Color(0xFFF7E8B2),
                scrim = Color(0xFF090F0D), glass = Color(0xFF0C1512), success = Color(0xFF549E6A),
                warning = Color(0xFFFF5345), overlay = Color(0xCC090F0D), controlTrack = Color(0xFF23372B),
                controlDark = Color(0xFF0C1512), backdropStops = listOf(0.0f to Color(0xFF23372B), 1.0f to Color(0xFF090F0D)),
            ),
        ),
        LumenPalette(
            "retro-82", "Retro 82", light = false,
            LumenColors(
                accent = Color(0xFFFAA968), accentLight = Color(0xFFF6DCAC), accentInk = Color(0xFFFAA968),
                focus = Color(0xFFFAA968), onFocus = Color(0xFF05182E), ink = Color(0xFFF6DCAC),
                scrim = Color(0xFF020C17), glass = Color(0xFF031222), success = Color(0xFF028391),
                warning = Color(0xFFF85525), overlay = Color(0xCC020C17), controlTrack = Color(0xFF0A2540),
                controlDark = Color(0xFF031222), backdropStops = listOf(0.0f to Color(0xFF0A2540), 1.0f to Color(0xFF020C17)),
            ),
        ),
        LumenPalette(
            "ristretto", "Ristretto", light = false,
            LumenColors(
                accent = Color(0xFFF38D70), accentLight = Color(0xFFE6D9DB), accentInk = Color(0xFFF38D70),
                focus = Color(0xFFF38D70), onFocus = Color(0xFF2C2525), ink = Color(0xFFE6D9DB),
                scrim = Color(0xFF181414), glass = Color(0xFF211B1B), success = Color(0xFFADDA78),
                warning = Color(0xFFFD6883), overlay = Color(0xCC181414), controlTrack = Color(0xFF3D2F2A),
                controlDark = Color(0xFF211B1B), backdropStops = listOf(0.0f to Color(0xFF3D2F2A), 1.0f to Color(0xFF181414)),
            ),
        ),
        LumenPalette(
            "rose-pine", "Rosé Pine", light = true,
            LumenColors(
                accent = Color(0xFF56949F), accentLight = Color(0xFF575279), accentInk = Color(0xFF8FB6BA),
                focus = Color(0xFF56949F), onFocus = Color(0xFFFAF4ED), ink = Color(0xFFFAF4ED),
                scrim = Color(0xFF252233), glass = Color(0xFF302D43), success = Color(0xFF286983),
                warning = Color(0xFFB4637A), overlay = Color(0xCC252233), controlTrack = Color(0xFFF2E9E1),
                controlDark = Color(0xFFEDE7E1), backdropStops = listOf(0.0f to Color(0xFFF2E9E1), 1.0f to Color(0xFFE1DBD5)),
            ),
        ),
        LumenPalette(
            "solitude", "Solitude", light = false,
            LumenColors(
                accent = Color(0xFF798186), accentLight = Color(0xFFA5AEB4), accentInk = Color(0xFF848C92),
                focus = Color(0xFFA5AEB4), onFocus = Color(0xFF101315), ink = Color(0xFFA5AEB4),
                scrim = Color(0xFF080A0B), glass = Color(0xFF0C0E10), success = Color(0xFF9FA5A9),
                warning = Color(0xFFFF6B6B), overlay = Color(0xCC080A0B), controlTrack = Color(0xFF101315),
                controlDark = Color(0xFF0C0E10), backdropStops = listOf(0.0f to Color(0xFF101315), 1.0f to Color(0xFF080A0B)),
            ),
        ),
        LumenPalette(
            "tokyo-night", "Tokyo Night", light = false,
            LumenColors(
                accent = Color(0xFF7AA2F7), accentLight = Color(0xFFC0CAF5), accentInk = Color(0xFF7AA2F7),
                focus = Color(0xFF7AA2F7), onFocus = Color(0xFF1A1B26), ink = Color(0xFFC0CAF5),
                scrim = Color(0xFF0E0E14), glass = Color(0xFF13141C), success = Color(0xFF9ECE6A),
                warning = Color(0xFFF7768E), overlay = Color(0xCC0E0E14), controlTrack = Color(0xFF24283B),
                controlDark = Color(0xFF13141C), backdropStops = listOf(0.0f to Color(0xFF24283B), 1.0f to Color(0xFF0E0E14)),
            ),
        ),
        LumenPalette(
            "vantablack", "Vantablack", light = false,
            LumenColors(
                accent = Color(0xFF8D8D8D), accentLight = Color(0xFFFFFFFF), accentInk = Color(0xFF8D8D8D),
                focus = Color(0xFFFFFFFF), onFocus = Color(0xFF000000), ink = Color(0xFFFFFFFF),
                scrim = Color(0xFF070707), glass = Color(0xFF090909), success = Color(0xFFB6B6B6),
                warning = Color(0xFFFF6B6B), overlay = Color(0xCC070707), controlTrack = Color(0xFF1A1A1A),
                controlDark = Color(0xFF090909), backdropStops = listOf(0.0f to Color(0xFF1A1A1A), 1.0f to Color(0xFF070707)),
            ),
        ),
        LumenPalette(
            "white", "White", light = true,
            LumenColors(
                accent = Color(0xFF6E6E6E), accentLight = Color(0xFF000000), accentInk = Color(0xFF848484),
                focus = Color(0xFFFFFFFF), onFocus = Color(0xFF000000), ink = Color(0xFFFFFFFF),
                scrim = Color(0xFF000000), glass = Color(0xFF000000), success = Color(0xFF3A3A3A),
                warning = Color(0xFFFF6B6B), overlay = Color(0xCC000000), controlTrack = Color(0xFFC0C0C0),
                controlDark = Color(0xFFF5F5F5), backdropStops = listOf(0.0f to Color(0xFFC0C0C0), 1.0f to Color(0xFFE8E8E8)),
            ),
        ),
    )

    fun byId(id: String): LumenPalette = all.firstOrNull { it.id == id } ?: all.first()
}
