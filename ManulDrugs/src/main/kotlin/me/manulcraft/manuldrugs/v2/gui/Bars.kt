package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.util.Color
import kotlin.math.max

object Bars {
    fun bar010(
        value010: Int,
        length: Int,
        filledChar: String,
        emptyChar: String,
        filledColor: String,
        emptyColor: String
    ): String {
        val len = max(1, length)
        val v = value010.coerceIn(0, 10).coerceIn(0, len)
        return Color.cc(filledColor + filledChar.repeat(v) + emptyColor + emptyChar.repeat(len - v))
    }
}


