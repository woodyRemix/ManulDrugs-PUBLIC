package me.manulcraft.manuldrugs.v2.crops

import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.util.Locale

class CropsRegistry private constructor(
    private val crops: Map<String, CropDefinition>,
    private val seedsByItemId: Map<String, CropDefinition>,
    private val materialIndex: Map<Material, Set<String>>
) {
    fun get(id: String?): CropDefinition? {
        return id?.let { crops[normalize(it)] }
    }
    
    fun findBySeedItemId(itemId: String?): CropDefinition? {
        return itemId?.let { seedsByItemId[normalize(it)] }
    }
    
    fun cropIdsForMaterial(material: Material): Set<String> {
        return materialIndex[material] ?: emptySet()
    }
    
    fun all(): Collection<CropDefinition> = crops.values
    
    companion object {
        fun load(plugin: JavaPlugin, previous: CropsRegistry?, logger: java.util.logging.Logger): CropsRegistry? {
            val dataDir = File(plugin.dataFolder, "data")
            if (!dataDir.exists() && !dataDir.mkdirs()) {
                logger.warning("[ManulDrugs] Failed to create data directory: $dataDir")
            }
            val file = File(dataDir, "crops.yml")
            if (!file.exists()) {
                plugin.saveResource("data/crops.yml", false)
            }
            val cfg = YamlConfiguration.loadConfiguration(file)
            val root = cfg.getConfigurationSection("crops") ?: run {
                logger.severe("[ManulDrugs] crops.yml missing 'crops' root; cannot load crops.")
                return null
            }
            
            val parsed = mutableMapOf<String, CropDefinition>()
            val errors = mutableListOf<String>()
            
            for (key in root.getKeys(false)) {
                val s = root.getConfigurationSection(key) ?: continue
                val id = normalize(key)
                val grow = maxOf(1, s.getInt("grow-time", 30))
                
                val nameSec = s.getConfigurationSection("name")
                val en = nameSec?.getString("en") ?: key
                val ru = nameSec?.getString("ru") ?: key
                val genRu = nameSec?.getString("genitive-ru") ?: ru
                val accRu = nameSec?.getString("accusative-ru") ?: ru
                val names = CropDefinition.Names(en, ru, genRu, accRu)
                
                val itemsSec = s.getConfigurationSection("items")
                val seedsId = itemsSec?.getString("seeds")
                val cropId = itemsSec?.getString("crop")
                val driedId = itemsSec?.getString("dried")
                val jointId = itemsSec?.getString("joint")
                val items = CropDefinition.Items(seedsId, cropId, driedId, jointId)
                
                if (seedsId == null || cropId == null) {
                    errors.add("$id: missing required items.seeds or items.crop")
                    continue
                }
                
                val stages = parseStages(s, id, errors)
                val matureDrops = parseDrops(s, "drops.mature", id, errors)
                val immatureDrops = parseDrops(s, "drops.immature", id, errors)
                
                val qSec = s.getConfigurationSection("quality")
                val lq = maxOf(0, qSec?.getInt("LQ") ?: 50)
                val mq = maxOf(0, qSec?.getInt("MQ") ?: 35)
                val hq = maxOf(0, qSec?.getInt("HQ") ?: 15)
                val quality = CropDefinition.QualityWeights(lq, mq, hq)
                
                if (stages.isEmpty()) {
                    errors.add("$id: no stages defined")
                    continue
                }
                
                parsed[id] = CropDefinition(id, grow, names, items, stages, matureDrops, immatureDrops, quality)
            }
            
            if (errors.isNotEmpty()) {
                errors.forEach { logger.severe("[ManulDrugs] crops.yml error: $it") }
            }
            
            if (parsed.isEmpty()) {
                logger.severe("[ManulDrugs] Parsed zero crops from crops.yml; cannot continue.")
                return null
            }
            
            logger.info("[ManulDrugs] Loaded ${parsed.size} crop definitions.")
            
            // Build indices
            val seedsByItemId = mutableMapOf<String, CropDefinition>()
            val materialIndex = mutableMapOf<Material, MutableSet<String>>()
            
            for (def in parsed.values) {
                def.items.seedsItemId?.let { seedsByItemId[normalize(it)] = def }
                for (stage in def.stages) {
                    stage.lower.material?.let { indexMaterial(it, def.id, materialIndex) }
                    if (stage.doubleBlock) {
                        stage.upper?.material?.let { indexMaterial(it, def.id, materialIndex) }
                    }
                }
            }
            
            return CropsRegistry(parsed, seedsByItemId, materialIndex)
        }
        
        private fun parseStages(cropSec: org.bukkit.configuration.ConfigurationSection, cropId: String, errors: MutableList<String>): List<CropDefinition.Stage> {
            val stages = mutableListOf<CropDefinition.Stage>()
            val rawList = cropSec.getList("stages") ?: return stages
            
            for (obj in rawList) {
                if (obj !is Map<*, *>) continue
                @Suppress("UNCHECKED_CAST")
                val map = obj as Map<String, Any>
                val typeStr = str(map["type"])
                var doubleBlock = typeStr != null && typeStr.equals("double", ignoreCase = true)
                
                val lowerMap = if (map.containsKey("lower") && map["lower"] is Map<*, *>) {
                    castMap(map["lower"])
                } else {
                    map
                }
                val upperMap = if (map.containsKey("upper") && map["upper"] is Map<*, *>) {
                    castMap(map["upper"])
                } else {
                    null
                }
                
                val lower = parseBlockAppearance(lowerMap)
                var upper: CropDefinition.BlockAppearance? = null
                if (doubleBlock || upperMap != null) {
                    doubleBlock = true
                    upper = parseBlockAppearance(upperMap ?: lowerMap)
                }
                
                if (lower == null) {
                    errors.add("$cropId: stage missing lower.material")
                    continue
                }
                stages.add(CropDefinition.Stage(doubleBlock, lower, upper))
            }
            return stages
        }
        
        private fun parseBlockAppearance(data: Map<String, Any>?): CropDefinition.BlockAppearance? {
            if (data == null) return null
            val matName = str(data["material"]) ?: return null
            val material = Material.matchMaterial(matName.uppercase(Locale.getDefault())) ?: return null
            val blockData = str(data["block-data"])
            val cmd = when (val cmdObj = data["custom-model-data"]) {
                is Number -> cmdObj.toInt()
                is String -> cmdObj.toIntOrNull()
                else -> null
            }
            return CropDefinition.BlockAppearance(material, blockData, cmd)
        }
        
        private fun parseDrops(cropSec: org.bukkit.configuration.ConfigurationSection, path: String, cropId: String, errors: MutableList<String>): List<CropDefinition.DropEntry> {
            val drops = mutableListOf<CropDefinition.DropEntry>()
            val list = cropSec.getMapList(path)
            
            for (raw in list) {
                if (raw == null) continue
                val itemId = raw["item-id"]?.toString()
                val matStr = raw["material"]?.toString()
                val material = matStr?.let { Material.matchMaterial(it.uppercase(Locale.getDefault())) }
                
                if (itemId == null && material == null) {
                    errors.add("$cropId: drop entry in $path missing item-id/material")
                    continue
                }
                
                val chance = when (val chanceObj = raw["chance"]) {
                    is Number -> chanceObj.toDouble()
                    is String -> chanceObj.toDoubleOrNull() ?: 1.0
                    else -> 1.0
                }.let { if (it > 1.0) it / 100.0 else it }.coerceAtLeast(0.0)
                
                val amountMap = if (raw["amount"] is Map<*, *>) {
                    @Suppress("UNCHECKED_CAST")
                    raw["amount"] as Map<String, Any>
                } else {
                    null
                }
                
                val min = when {
                    amountMap != null -> (amountMap["min"] as? Number)?.toInt() ?: 1
                    else -> (raw["min"] as? Number)?.toInt() ?: 1
                }
                val max = when {
                    amountMap != null -> (amountMap["max"] as? Number)?.toInt() ?: 1
                    else -> (raw["max"] as? Number)?.toInt() ?: 1
                }
                
                drops.add(CropDefinition.DropEntry(itemId, material, CropDefinition.Range(min, max), chance))
            }
            return drops
        }
        
        private fun normalize(id: String?): String {
            return id?.lowercase(Locale.getDefault()) ?: ""
        }
        
        @Suppress("UNCHECKED_CAST")
        private fun castMap(obj: Any?): Map<String, Any> {
            return try {
                obj as? Map<String, Any> ?: emptyMap()
            } catch (e: ClassCastException) {
                emptyMap()
            }
        }
        
        private fun str(obj: Any?): String? {
            return obj?.toString()
        }
        
        private fun indexMaterial(material: Material, cropId: String, index: MutableMap<Material, MutableSet<String>>) {
            index.getOrPut(material) { mutableSetOf() }.add(cropId)
        }
    }
}

