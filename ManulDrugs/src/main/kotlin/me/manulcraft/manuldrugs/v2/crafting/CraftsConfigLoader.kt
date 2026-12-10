package me.manulcraft.manuldrugs.v2.crafting

import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.InputStreamReader

class CraftsConfigLoader(private val plugin: JavaPlugin) {
    fun load(): CraftsConfig {
        val f = plugin.dataFolder.resolve("crafts.yml")
        // Copy default if missing, then merge defaults.
        if (!f.exists()) {
            plugin.saveResource("crafts.yml", false)
        }
        try {
            plugin.getResource("crafts.yml")?.use { stream ->
                val defaults = YamlConfiguration.loadConfiguration(InputStreamReader(stream, Charsets.UTF_8))
                val current = YamlConfiguration.loadConfiguration(f)
                current.setDefaults(defaults)
                current.options().copyDefaults(true)
                current.save(f)
            }
        } catch (_: Throwable) {}

        val yml = YamlConfiguration.loadConfiguration(f)
        val version = yml.getInt("version", 1)
        if (version != 1) throw IllegalStateException("crafts.yml: expected version=1, got version=$version")
        val sec = yml.getConfigurationSection("crafts") ?: return CraftsConfig(emptyList())

        val out = mutableListOf<CraftSpec>()
        for (id in sec.getKeys(false)) {
            val s = sec.getConfigurationSection(id) ?: continue
            val type = (s.getString("type") ?: "shapeless").lowercase()
            val output = (s.getString("output") ?: "").trim().lowercase()
            val amount = s.getInt("amount", 1).coerceAtLeast(1)
            if (output.isBlank()) continue
            
            val inputs = parseInputs(s.getList("inputs"), id)
            if (inputs.isEmpty()) continue
            
            out += CraftSpec(id = id, type = type, inputs = inputs, output = output, amount = amount)
        }
        return CraftsConfig(out)
    }
    
    @Suppress("UNCHECKED_CAST")
    private fun parseInputs(list: List<*>?, recipeId: String): List<CraftInput> {
        val inputs = mutableListOf<CraftInput>()
        if (list == null) return inputs
        
        for (o in list) {
            when (o) {
                is String -> {
                    // Простой формат: строка = item_id (для обратной совместимости)
                    val itemId = o.trim().lowercase()
                    if (itemId.isNotBlank()) {
                        inputs.add(CraftInput(itemId = itemId))
                    }
                }
                is Map<*, *> -> {
                    // Объектный формат: {item: "item_id"} или {material: "MATERIAL_NAME"}
                    val map = o as Map<String, Any>
                    val itemId = map["item"]?.toString()?.trim()?.lowercase()
                    val materialName = map["material"]?.toString()?.trim()?.uppercase()
                    
                    if (itemId != null && materialName != null) {
                        plugin.logger.warning("crafts.yml: craft $recipeId input has both 'item' and 'material', using 'item'")
                        inputs.add(CraftInput(itemId = itemId))
                    } else if (itemId != null) {
                        inputs.add(CraftInput(itemId = itemId))
                    } else if (materialName != null) {
                        val material = Material.matchMaterial(materialName)
                        if (material == null) {
                            plugin.logger.warning("crafts.yml: craft $recipeId input material invalid: $materialName")
                            continue
                        }
                        inputs.add(CraftInput(material = material))
                    } else {
                        plugin.logger.warning("crafts.yml: craft $recipeId input missing 'item' or 'material'")
                    }
                }
            }
        }
        return inputs
    }
}
