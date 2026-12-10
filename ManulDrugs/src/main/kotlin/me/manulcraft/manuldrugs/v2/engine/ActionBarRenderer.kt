package me.manulcraft.manuldrugs.v2.engine

import me.manulcraft.manuldrugs.util.Color
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import kotlin.math.floor
import kotlin.math.min

class ActionBarRenderer(private val plugin: JavaPlugin) {
    fun render(p: Player, high: Double, overdosed: Boolean) {
        if (!plugin.config.getBoolean("ui.actionbar.enabled", true)) return

        val template = plugin.config.getString("ui.actionbar.template") ?: "&fКайф: &8[&a{bar}&8] {status}"
        val filledChar = plugin.config.getString("ui.actionbar.barFilled", "|") ?: "|"
        val emptyChar = plugin.config.getString("ui.actionbar.barEmpty", "|") ?: "|"
        val filledColor = plugin.config.getString("ui.actionbar.filledColor", "&a") ?: "&a"
        val overdoseFilledColor = plugin.config.getString("ui.actionbar.overdoseFilledColor", "&c") ?: "&c"
        val emptyColor = plugin.config.getString("ui.actionbar.emptyColor", "&7") ?: "&7"
        val overdoseText = plugin.config.getString("ui.actionbar.overdoseText", "&cПЕРЕДОЗ*") ?: "&cПЕРЕДОЗ*"
        val normalText = plugin.config.getString("ui.actionbar.normalText", "&f") ?: "&f"

        val segments = 10
        val clamped = min(high, 10.0)
        val filled = floor(clamped).toInt().coerceIn(0, segments)

        val bar = buildString {
            val fc = if (overdosed) overdoseFilledColor else filledColor
            repeat(filled) { append(Color.cc(fc + filledChar)) }
            repeat(segments - filled) { append(Color.cc(emptyColor + emptyChar)) }
        }

        val status = if (overdosed) Color.cc(overdoseText) else Color.cc(normalText)
        val out = Color.cc(template.replace("{bar}", bar).replace("{status}", status))
        p.sendActionBar(out)
    }
}


