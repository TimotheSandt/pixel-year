package fr.timothesandt.pixelyear.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import fr.timothesandt.pixelyear.R

private fun onest(weight: FontWeight) =
    Font(R.font.onest, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

/** Police du texte. */
val Onest = FontFamily(
    onest(FontWeight.Normal),
    onest(FontWeight.Medium),
    onest(FontWeight.SemiBold),
    onest(FontWeight.Bold),
)

/** Police en pixels, réservée aux notes, à l'année et aux compteurs. */
val Jersey10 = FontFamily(Font(R.font.jersey10))

val PixelYearTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 32.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = Onest, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp,
    ),
)
