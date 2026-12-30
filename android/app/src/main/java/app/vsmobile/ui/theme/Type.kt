package app.vsmobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp
import app.vsmobile.R
import app.vsmobile.lang.isRightToLeft
import app.vsmobile.lang.textLocale

/*
 * Two families, both SIL OFL (licences in android/third_party/fonts):
 * - Literata, made for long reading on screens: the transcript and screen titles.
 * - Atkinson Hyperlegible Next, built so similar letters (I l 1, O 0) can't be confused: everything else.
 * Both are variable fonts; each weight is an instance of the one file.
 */

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: FontWeight) =
    Font(res, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val ReadingFamily = FontFamily(
    variable(R.font.literata, FontWeight.Normal),
    variable(R.font.literata, FontWeight.Medium),
    variable(R.font.literata, FontWeight.SemiBold),
    variable(R.font.literata, FontWeight.Bold),
)

val InterfaceFamily = FontFamily(
    variable(R.font.atkinson_next, FontWeight.Normal),
    variable(R.font.atkinson_next, FontWeight.Medium),
    variable(R.font.atkinson_next, FontWeight.SemiBold),
    variable(R.font.atkinson_next, FontWeight.Bold),
)

private fun reading(size: Int, line: Int, weight: FontWeight) =
    TextStyle(fontFamily = ReadingFamily, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private fun ui(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) =
    TextStyle(fontFamily = InterfaceFamily, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.sp)

/** The classic scale (11 12 14 16 18 21 24 36), titles set in Literata, the rest in Atkinson. */
val VsTypography = Typography(
    displayLarge = reading(48, 56, FontWeight.Medium),
    displayMedium = reading(36, 44, FontWeight.Medium),
    displaySmall = reading(30, 38, FontWeight.Medium),
    headlineLarge = reading(30, 38, FontWeight.Medium),
    headlineMedium = reading(24, 32, FontWeight.Medium),
    headlineSmall = reading(21, 28, FontWeight.Medium),
    titleLarge = reading(21, 28, FontWeight.SemiBold),
    titleMedium = ui(16, 22, FontWeight.SemiBold),
    titleSmall = ui(14, 20, FontWeight.SemiBold),
    bodyLarge = ui(16, 24, FontWeight.Normal),
    bodyMedium = ui(14, 20, FontWeight.Normal),
    bodySmall = ui(12, 16, FontWeight.Normal),
    labelLarge = ui(14, 20, FontWeight.SemiBold),
    labelMedium = ui(12, 16, FontWeight.SemiBold, 0.2),
    labelSmall = ui(11, 16, FontWeight.SemiBold, 0.3),
)

/*
 * Two voices. What comes from a book (its title, a sentence, the word looked up) is set in Literata, what the app says in
 * Atkinson, so the text being learnt is never mistaken for the interface around it.
 */
val Typography.bookTitle: TextStyle get() = titleMedium.copy(fontFamily = ReadingFamily, fontSize = 17.sp, lineHeight = 22.sp)
val Typography.bookText: TextStyle get() = bodyLarge.copy(fontFamily = ReadingFamily)
val Typography.bookWord: TextStyle get() = titleLarge.copy(fontSize = 26.sp, lineHeight = 34.sp)

/** These styles for a screen that shows text of [lang]: the right shapes of Chinese characters, and lines that begin on the right side. */
fun Typography.inLanguage(lang: String): Typography {
    val locales = LocaleList(textLocale(lang))
    fun TextStyle.adapted() = copy(
        localeList = locales,
        // By the text, so an English definition beside an Arabic sentence still reads from left to right.
        textDirection = if (isRightToLeft(lang)) TextDirection.Content else textDirection,
        // Atkinson has only some of the Vietnamese letters; the rest would come from another font, in the middle of a word.
        fontFamily = if (lang == "vi" && fontFamily == InterfaceFamily) FontFamily.SansSerif else fontFamily,
    )
    return copy(
        headlineSmall = headlineSmall.adapted(), titleLarge = titleLarge.adapted(), titleMedium = titleMedium.adapted(), titleSmall = titleSmall.adapted(),
        bodyLarge = bodyLarge.adapted(), bodyMedium = bodyMedium.adapted(), bodySmall = bodySmall.adapted(),
    )
}

/** Literata's figures: Atkinson draws zero with a slash, which reads oddly in times like 0:05. */
private val Figures = androidx.compose.ui.text.SpanStyle(fontFamily = ReadingFamily, fontFeatureSettings = "lnum, tnum")

/** [text] with every digit set in Literata, for times, durations and counts. */
fun numerals(text: String): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    append(text)
    Regex("[0-9]+").findAll(text).forEach { addStyle(Figures, it.range.first, it.range.last + 1) }
}
