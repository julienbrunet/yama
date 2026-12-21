package fr.jbrunet.yama.ui

import androidx.compose.ui.graphics.Color
import fr.jbrunet.yama.ui.theme.AuroraSlate
import fr.jbrunet.yama.ui.theme.DarkSlate
import fr.jbrunet.yama.ui.theme.LightSlate
import fr.jbrunet.yama.ui.theme.NatureSlate
import fr.jbrunet.yama.ui.theme.PastelSlate
import fr.jbrunet.yama.ui.theme.SkySlate
import fr.jbrunet.yama.ui.theme.SlatePalette
import fr.jbrunet.yama.widget.WidgetTextPalettes
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** WCAG contrast guard: body text roles must stay at 4.5:1 or better on their surfaces. */
class ContrastTest {

    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val v = value.toDouble()
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    /** [foreground] (possibly translucent) composited over opaque [background]. */
    private fun contrast(foreground: Color, background: Color): Double {
        val a = foreground.alpha.toDouble()
        val composited = Color(
            red = (a * foreground.red + (1 - a) * background.red).toFloat(),
            green = (a * foreground.green + (1 - a) * background.green).toFloat(),
            blue = (a * foreground.blue + (1 - a) * background.blue).toFloat(),
        )
        val l1 = luminance(composited)
        val l2 = luminance(background)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun composite(over: Color, under: Color): Color {
        val a = over.alpha.toDouble()
        return Color(
            red = (a * over.red + (1 - a) * under.red).toFloat(),
            green = (a * over.green + (1 - a) * under.green).toFloat(),
            blue = (a * over.blue + (1 - a) * under.blue).toFloat(),
        )
    }

    @Test
    fun `palette text roles reach 4-5 to 1`() {
        val palettes: List<Pair<String, SlatePalette>> = listOf(
            "DarkSlate" to DarkSlate,
            "LightSlate" to LightSlate,
            "Sky" to SkySlate,
            "Pastel" to PastelSlate,
            "Aurora" to AuroraSlate,
            "Nature" to NatureSlate,
        )
        for ((name, palette) in palettes) {
            val surfaces = listOf(
                "background" to palette.background,
                "tile" to composite(palette.tile, palette.background),
                "tileHighlight" to composite(palette.tileHighlight, palette.background),
            ) + palette.tileTints.mapIndexed { i, tint -> "tileTint$i" to tint }
            val roles = listOf(
                "primary" to palette.primary,
                "secondary" to palette.secondary,
                "muted" to palette.muted,
                "rain" to palette.rain,
            )
            for ((surfaceName, surface) in surfaces) {
                for ((roleName, role) in roles) {
                    val ratio = contrast(role, surface)
                    assertTrue("$name $roleName on $surfaceName: $ratio < 4.5", ratio >= 4.5)
                }
            }
        }
    }

    @Test
    fun `forced widget text reaches 4-5 to 1 on slate backgrounds`() {
        // Light text on the dark slate background, dark text on the light one.
        for (role in listOf(WidgetTextPalettes.light.first, WidgetTextPalettes.light.second, WidgetTextPalettes.light.third, WidgetTextPalettes.lightRain)) {
            assertTrue(contrast(role, DarkSlate.background) >= 4.5)
        }
        for (role in listOf(WidgetTextPalettes.dark.first, WidgetTextPalettes.dark.second, WidgetTextPalettes.dark.third, WidgetTextPalettes.darkRain)) {
            assertTrue(contrast(role, LightSlate.background) >= 4.5)
        }
    }
}
