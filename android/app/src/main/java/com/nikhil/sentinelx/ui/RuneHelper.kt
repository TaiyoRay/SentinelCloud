package com.nikhil.sentinelx.ui.utils

/**
 * 🪄 Transforms plain text into "Lost Prophecies" Runes.
 * Uses a mix of Greek and Math symbols to mimic Norse/GOW runes.
 */
object RuneHelper {
    private val runeMap = mapOf(
        'a' to 'Δ', 'b' to 'ß', 'c' to 'ς', 'd' to '∂', 'e' to 'Σ',
        'f' to 'Ƒ', 'g' to 'φ', 'h' to 'λ', 'i' to '∫', 'j' to 'ξ',
        'k' to 'κ', 'l' to 'ℓ', 'm' to 'μ', 'n' to 'η', 'o' to 'θ',
        'p' to 'π', 'q' to 'φ', 'r' to 'ρ', 's' to 'σ', 't' to 'τ',
        'u' to 'υ', 'v' to '∇', 'w' to 'ω', 'x' to 'χ', 'y' to 'ψ',
        'z' to 'ζ', ' ' to ' '
    )

    fun encrypt(text: String): String {
        return text.lowercase().map { char ->
            runeMap[char] ?: '※' // Use a star-burst if character isn't mapped
        }.joinToString("")
    }
}