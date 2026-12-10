package me.manulcraft.manuldrugs.v2.recipes

import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.util.Locale

class RecipeRegistry private constructor(
    private val byStation: Map<RecipeDefinition.StationType, List<RecipeDefinition>>,
    private val byOutput: Map<String, List<RecipeDefinition>>,
    private val byId: Map<String, RecipeDefinition>
) {
    fun get(station: RecipeDefinition.StationType): List<RecipeDefinition> {
        return byStation[station] ?: emptyList()
    }

    fun all(): Collection<RecipeDefinition> {
        return byStation.values.flatten()
    }

    fun findByOutput(itemId: String?): List<RecipeDefinition> {
        if (itemId == null) return emptyList()
        return byOutput[itemId.lowercase(Locale.getDefault())] ?: emptyList()
    }

    fun getById(id: String?): RecipeDefinition? {
        if (id == null) return null
        return byId[id.lowercase(Locale.getDefault())]
    }

    companion object {
        fun load(plugin: JavaPlugin, previous: RecipeRegistry?, logger: java.util.logging.Logger): RecipeRegistry? {
            val dataDir = File(plugin.dataFolder, "data")
            if (!dataDir.exists() && !dataDir.mkdirs()) {
                logger.warning("[ManulDrugs] Failed to create data directory for recipes: $dataDir")
            }
            val file = File(dataDir, "recipes.yml")
            if (!file.exists()) {
                plugin.saveResource("data/recipes.yml", false)
            }
            val cfg = YamlConfiguration.loadConfiguration(file)
            val parsed = mutableMapOf<RecipeDefinition.StationType, MutableList<RecipeDefinition>>()
            val byOutput = mutableMapOf<String, MutableList<RecipeDefinition>>()
            val byId = mutableMapOf<String, RecipeDefinition>()

            parseStation(cfg.getConfigurationSection("cauldron"), RecipeDefinition.StationType.CAULDRON, parsed, logger)
            val lab = cfg.getConfigurationSection("laboratory")
            if (lab != null) {
                parseStation(lab.getConfigurationSection("heat"), RecipeDefinition.StationType.LAB_HEAT, parsed, logger)
                parseStation(lab.getConfigurationSection("crystallize"), RecipeDefinition.StationType.LAB_CRYSTALLIZE, parsed, logger)
            }
            parseStation(cfg.getConfigurationSection("crystal-synth"), RecipeDefinition.StationType.CRYSTAL_SYNTH, parsed, logger)
            parseStation(cfg.getConfigurationSection("lab-furnace"), RecipeDefinition.StationType.LAB_FURNACE, parsed, logger)
            parseStation(cfg.getConfigurationSection("furnace"), RecipeDefinition.StationType.FURNACE, parsed, logger)
            val crafting = cfg.getConfigurationSection("crafting")
            if (crafting != null) {
                parseStation(crafting.getConfigurationSection("shapeless"), RecipeDefinition.StationType.CRAFTING_SHAPELESS, parsed, logger)
                parseStation(crafting.getConfigurationSection("shaped"), RecipeDefinition.StationType.CRAFTING_SHAPED, parsed, logger)
            }

            if (parsed.isEmpty()) {
                logger.warning("[ManulDrugs] Parsed zero recipes from recipes.yml; keeping previous recipes.")
                return previous
            }

            for (list in parsed.values) {
                for (def in list) {
                    val outId = def.output.itemId
                    val norm = outId.lowercase(Locale.getDefault())
                    byOutput.getOrPut(norm) { mutableListOf() }.add(def)
                    byId[def.id.lowercase(Locale.getDefault())] = def
                }
            }

            val total = parsed.values.sumOf { it.size }
            logger.info("Loaded $total recipes.")
            return RecipeRegistry(parsed, byOutput, byId)
        }

        private fun parseStation(
            section: ConfigurationSection?,
            station: RecipeDefinition.StationType,
            target: MutableMap<RecipeDefinition.StationType, MutableList<RecipeDefinition>>,
            logger: java.util.logging.Logger
        ) {
            if (section == null) return
            val list = target.getOrPut(station) { mutableListOf() }
            for (key in section.getKeys(false)) {
                val rs = section.getConfigurationSection(key) ?: continue
                val inputs = parseInputs(rs.getList("inputs"), logger, key)
                val output = parseOutput(rs.getConfigurationSection("output"), logger, key)
                val time = rs.getInt("time-seconds", 0)
                if (inputs.isEmpty() || output == null) {
                    logger.warning("[ManulDrugs] Skipping recipe $key (station $station) due to invalid inputs/output")
                    continue
                }
                list.add(RecipeDefinition(key, station, inputs, output, time))
            }
        }

        @Suppress("UNCHECKED_CAST")
        private fun parseInputs(list: List<*>?, logger: java.util.logging.Logger, id: String): List<RecipeDefinition.Input> {
            val inputs = mutableListOf<RecipeDefinition.Input>()
            if (list == null) return inputs
            for (o in list) {
                if (o !is Map<*, *>) continue
                val map = o as Map<String, Any>
                val itemId = map["item"]?.toString()
                val materialName = map["material"]?.toString()
                val amount = safeInt(map["amount"], 1)
                if (itemId == null && materialName == null) {
                    logger.warning("[ManulDrugs] Input for recipe $id missing item/material")
                    continue
                }
                val material = materialName?.let { Material.matchMaterial(it) }
                if (materialName != null && material == null) {
                    logger.warning("[ManulDrugs] Input material invalid in recipe $id: $materialName")
                    continue
                }
                inputs.add(RecipeDefinition.Input(itemId, material, maxOf(1, amount)))
            }
            return inputs
        }

        private fun parseOutput(sec: ConfigurationSection?, logger: java.util.logging.Logger, id: String): RecipeDefinition.Output? {
            if (sec == null) return null
            val itemId = sec.getString("item")
            val amount = sec.getInt("amount", 1)
            val qMode = (sec.getString("quality-mode") ?: "none").uppercase(Locale.getDefault()).replace("-", "_")
            val qualityMode = try {
                RecipeDefinition.QualityMode.valueOf(qMode)
            } catch (e: IllegalArgumentException) {
                logger.warning("[ManulDrugs] Invalid quality-mode for recipe $id: $qMode")
                RecipeDefinition.QualityMode.NONE
            }
            if (itemId == null) {
                logger.warning("[ManulDrugs] Output item missing for recipe $id")
                return null
            }
            return RecipeDefinition.Output(itemId, maxOf(1, amount), qualityMode)
        }

        private fun safeInt(value: Any?, def: Int): Int {
            return when (value) {
                is Number -> value.toInt()
                else -> {
                    try {
                        value?.toString()?.toInt() ?: def
                    } catch (e: NumberFormatException) {
                        def
                    }
                }
            }
        }
    }
}

