package com.jlees.mibudget.ui.theme

import com.jlees.mibudget.R
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Google Sans Flex, bundled in the APK (res/font, SIL Open Font License: licenses/GoogleSansFlex-OFL.txt) so it works offline. */
object AppFonts {
    /** One variable font file; each weight sets its own weight and roundness (ROND: 0 regular, 100 rounded) axes. */
    private fun family(rounded: Boolean) = FontFamily(
        listOf(300, 400, 500, 600, 700, 800).map { w ->
            Font(
                R.font.google_sans_flex, FontWeight(w),
                variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.Setting("ROND", if (rounded) 100f else 0f)),
            )
        },
    )

    private val standard = family(rounded = false)
    private val roundedFamily = family(rounded = true)

    /** The font at every weight the app uses, regular or rounded. */
    fun googleSansFlex(rounded: Boolean = false): FontFamily = if (rounded) roundedFamily else standard
}

/** Applies [family] to every style in the type scale (null = keep the system font). */
fun Typography.withFontFamily(family: FontFamily?): Typography {
    if (family == null) return this
    fun TextStyle.f() = copy(fontFamily = family)
    return copy(
        displayLarge = displayLarge.f(), displayMedium = displayMedium.f(), displaySmall = displaySmall.f(),
        headlineLarge = headlineLarge.f(), headlineMedium = headlineMedium.f(), headlineSmall = headlineSmall.f(),
        titleLarge = titleLarge.f(), titleMedium = titleMedium.f(), titleSmall = titleSmall.f(),
        bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(), labelMedium = labelMedium.f(), labelSmall = labelSmall.f(),
    )
}
