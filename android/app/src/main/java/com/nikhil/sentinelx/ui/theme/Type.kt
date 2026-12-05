package com.nikhil.sentinelx.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.R

// ── Obsidian Court type ──────────────────────────────────────────────────────
//
// Cinzel for every title, label and number — Roman inscription capitals, not a
// fantasy face. Cormorant Garamond for everything that is read. Both are static
// instances cut from the Google Fonts variable masters (OFL, branding/FONTS-OFL.txt),
// trimmed to Latin + punctuation + currency. Cinzel has no ₹ of its own: Cormorant's
// rupee is grafted in at Cinzel's digit height, so money never falls back mid-number.
// The desktop app bundles the identical files.

/** Display: titles, section names, counts, money. */
val CinzelFamily = FontFamily(
    Font(R.font.cinzel_semibold, FontWeight.SemiBold),
    Font(R.font.cinzel_bold, FontWeight.Bold),
    Font(R.font.cinzel_extrabold, FontWeight.ExtraBold),
)

/** Text: body copy, descriptions, form values. */
val CormorantFamily = FontFamily(
    Font(R.font.cormorant_medium, FontWeight.Normal),
    Font(R.font.cormorant_medium, FontWeight.Medium),
    Font(R.font.cormorant_semibold, FontWeight.SemiBold),
    Font(R.font.cormorant_bold, FontWeight.Bold),
    Font(R.font.cormorant_italic, FontWeight.Medium, FontStyle.Italic),
)

val Typography = Typography(
    displayLarge = TextStyle(fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp),
    titleLarge = TextStyle(fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp),
    // The app-wide default for any Text without its own family (Material 3 provides
    // bodyLarge as LocalTextStyle). Cormorant runs small on the x-height, so it sits a
    // size above what a sans would need.
    bodyLarge = TextStyle(fontFamily = CormorantFamily, fontWeight = FontWeight.Medium, fontSize = 18.sp),
    bodyMedium = TextStyle(fontFamily = CormorantFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp),
    labelMedium = TextStyle(fontFamily = CormorantFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp),
)
