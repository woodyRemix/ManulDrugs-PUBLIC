package me.manulcraft.manuldrugs.v2.gui

import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.InputStreamReader

data class DrugsMenuConfig(
    val title: String,
    val size: Int,
    val backgroundMaterial: String?,
    val backgroundName: String,
    val lockedMaterial: String,
    val categoryDisplayNames: Map<String, String>,
    val categoryMapByGroup: Map<String, String>,
    val categoryOrder: List<String>,
    val slotsByCategory: Map<String, List<Int>>,
    val clickEnabled: Boolean,
    val clickMessage: String
)

class DrugsMenuConfigLoader(private val plugin: JavaPlugin) {
    fun load(): DrugsMenuConfig {
        val f = plugin.dataFolder.resolve("menu.yml")
        // Merge defaults (non-destructive).
        try {
            plugin.getResource("menu.yml")?.use { stream ->
                val defaults = YamlConfiguration.loadConfiguration(InputStreamReader(stream, Charsets.UTF_8))
                val current = YamlConfiguration.loadConfiguration(f)
                current.setDefaults(defaults)
                current.options().copyDefaults(true)
                current.save(f)
            }
        } catch (_: Throwable) {
            // ignore
        }

        val yml = YamlConfiguration.loadConfiguration(f)
        val root = yml.getConfigurationSection("drugsMenu")
            ?: error("menu.yml: missing section drugsMenu")

        val title = root.getString("title") ?: "&0Наркотики"
        val size = root.getInt("size", 54).coerceIn(9, 54).let { if (it % 9 == 0) it else 54 }

        val bgSec = root.getConfigurationSection("background")
        val bgMat = bgSec?.getString("material")?.trim()?.takeIf { it.isNotBlank() }
        val bgName = bgSec?.getString("name") ?: " "

        val lockedMaterial = root.getString("lockedMaterial") ?: "BARRIER"

        val catNames = linkedMapOf<String, String>()
        val catsSec = root.getConfigurationSection("categories")
        if (catsSec != null) {
            for (k in catsSec.getKeys(false)) {
                val s = catsSec.getConfigurationSection(k) ?: continue
                catNames[k.lowercase()] = s.getString("displayName") ?: k
            }
        }

        val mapByGroup = linkedMapOf<String, String>()
        val mapSec = root.getConfigurationSection("categoryMapByGroup")
        if (mapSec != null) {
            for (g in mapSec.getKeys(false)) {
                mapByGroup[g.lowercase()] = mapSec.getString(g)?.lowercase()?.trim().orEmpty()
            }
        }

        val layoutSec = root.getConfigurationSection("layout")
            ?: error("menu.yml: drugsMenu.layout missing")
        val order = layoutSec.getStringList("order").map { it.lowercase() }.filter { it.isNotBlank() }
            .ifEmpty { listOf("natural", "semi", "synthetic") }

        val slotsByCategory = linkedMapOf<String, List<Int>>()
        for (cat in order) {
            val sec = layoutSec.getConfigurationSection(cat) ?: continue
            val slots = sec.getIntegerList("slots").map { it.coerceIn(0, size - 1) }.distinct()
            slotsByCategory[cat] = slots
        }

        val clickSec = root.getConfigurationSection("click")
        val clickEnabled = clickSec?.getBoolean("enabled", false) ?: false
        val clickMsg = clickSec?.getString("messageOnClick") ?: "&7Это просто информация."

        return DrugsMenuConfig(
            title = title,
            size = size,
            backgroundMaterial = bgMat,
            backgroundName = bgName,
            lockedMaterial = lockedMaterial,
            categoryDisplayNames = catNames,
            categoryMapByGroup = mapByGroup,
            categoryOrder = order,
            slotsByCategory = slotsByCategory,
            clickEnabled = clickEnabled,
            clickMessage = clickMsg
        )
    }
}


