package com.tracking.cashally.data

/** The colours offered for wallets and categories, as ARGB. Chosen to read well on the dark theme. */
val PALETTE: List<Int> = listOf(
    0xFFC792EA, 0xFFB388FF, 0xFF90CAF9, 0xFF29B6F6, 0xFF4DD0E1, 0xFF2DD4BF,
    0xFF81C784, 0xFFAED581, 0xFFFFD60A, 0xFFFFB74D, 0xFFFF9F43, 0xFFF4A261,
    0xFFFF8A65, 0xFFFF6FB5, 0xFFF48FB1, 0xFFE57373, 0xFFBCAAA4, 0xFF9E9E9E,
    0xFFB0BEC5, 0xFFE0E0E0, 0xFF80CBC4, 0xFFCE93D8, 0xFF9FA8DA, 0xFFFFF176,
).map { it.toInt() }

/** A different colour for each of the first [PALETTE] size items, then repeating. */
fun paletteColor(index: Int): Int = PALETTE[Math.floorMod(index, PALETTE.size)]
