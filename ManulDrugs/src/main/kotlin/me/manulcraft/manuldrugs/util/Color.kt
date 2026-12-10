package me.manulcraft.manuldrugs.util

import net.md_5.bungee.api.ChatColor
import org.bukkit.ChatColor as BukkitChatColor
import java.util.regex.Pattern

/**
 * Перевод &-цветов + hex вида &#RRGGBB (1.16+).
 */
object Color {
    private val HEX = Pattern.compile("&#([A-Fa-f0-9]{6})")

    fun cc(input: String): String {
        if (input.isBlank()) return input

        val matcher = HEX.matcher(input)
        val sb = StringBuffer()
        while (matcher.find()) {
            val hex = "#" + matcher.group(1)
            val repl = ChatColor.of(hex).toString()
            matcher.appendReplacement(sb, repl)
        }
        matcher.appendTail(sb)

        return BukkitChatColor.translateAlternateColorCodes('&', sb.toString())
    }

    fun cc(lines: List<String>): List<String> = lines.map { cc(it) }

    fun buildBar(value: Int, max: Int, filledColor: String, emptyColor: String = "&7", char: String = "I"): String {
        val filled = value.coerceIn(0, max)
        val empty = (max - filled).coerceAtLeast(0)
        return cc("$filledColor${char.repeat(filled)}$emptyColor${char.repeat(empty)}")
    }
}
