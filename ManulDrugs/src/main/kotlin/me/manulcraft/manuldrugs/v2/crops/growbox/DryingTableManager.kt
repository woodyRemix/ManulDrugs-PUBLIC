package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.Quality
import me.manulcraft.manuldrugs.v2.machines.DisplayStandUtils
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.EntityType
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.NamespacedKey
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Менеджер столов сушки
 */
class DryingTableManager(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cropItemFactory: me.manulcraft.manuldrugs.v2.crops.CropItemFactory
) {
    private val tables = ConcurrentHashMap<Location, DryingTableData>()
    private val armorStands = ConcurrentHashMap<Location, ArmorStand>()
    private val locationKey = NamespacedKey(plugin, "drying_table_location")
    
    companion object {
        private const val STAND_TAG = "mdg_drying_table_display"
    }
    
    init {
        startTickTask()
    }
    
    /**
     * Создает новый стол сушки
     */
    fun createDryingTable(location: Location, owner: UUID, yaw: Float = 0f): Boolean {
        if (tables.containsKey(location)) {
            return false
        }
        
        val data = DryingTableData(
            location = location,
            owner = owner,
            stage = DryingStage.EMPTY
        )
        
        tables[location] = data
        spawnArmorStand(location, DryingStage.EMPTY, yaw)
        
        return true
    }
    
    /**
     * Удаляет стол сушки из мапы (без удаления armor stand и блока)
     * Используется для предотвращения двойной обработки событий
     */
    fun removeDryingTableFromMap(location: Location): DryingTableData? {
        return tables.remove(location)
    }
    
    /**
     * Удаляет стол сушки
     */
    fun removeDryingTable(location: Location) {
        tables.remove(location)
        // Удаляем все манекены
        DisplayStandUtils.removeAllDisplayStands(location, STAND_TAG)
        armorStands.remove(location)
        // Удаляем BARRIER блок
        location.block.type = Material.AIR
    }
    
    /**
     * Получает данные стола сушки
     */
    fun getDryingTable(location: Location): DryingTableData? {
        return tables[location]
    }
    
    /**
     * Обновляет данные стола сушки
     */
    fun updateDryingTable(location: Location, data: DryingTableData) {
        tables[location] = data
        
        // Обновляем модель в зависимости от наличия предметов
        val stage = if (data.hasItems()) {
            DryingStage.WITH_CONTENT
        } else {
            DryingStage.EMPTY
        }
        
        val finalData = if (data.stage != stage) {
            val updatedData = data.copy(stage = stage)
            tables[location] = updatedData
            updateDryingTableModel(location, stage)
            updatedData
        } else {
            data
        }
        
        // Сохраняем данные сразу после обновления
        saveDryingTable(location, finalData)
    }
    
    /**
     * Сохраняет один стол сушки в файл
     */
    private fun saveDryingTable(location: Location, data: DryingTableData) {
        val file = plugin.dataFolder.resolve("drying_tables.yml")
        val yaml = if (file.exists()) {
            YamlConfiguration.loadConfiguration(file)
        } else {
            YamlConfiguration()
        }
        
        // Находим индекс существующего стола или создаем новый
        val count = yaml.getInt("count", 0)
        var index = -1
        for (i in 0 until count) {
            val key = "tables.$i"
            val worldName = yaml.getString("$key.world")
            val x = yaml.getInt("$key.x", Int.MIN_VALUE)
            val y = yaml.getInt("$key.y", Int.MIN_VALUE)
            val z = yaml.getInt("$key.z", Int.MIN_VALUE)
            
            if (worldName == location.world?.name && 
                x == location.blockX && 
                y == location.blockY && 
                z == location.blockZ) {
                index = i
                break
            }
        }
        
        if (index == -1) {
            // Новый стол - добавляем в конец
            index = count
            yaml.set("count", count + 1)
        }
        
        val key = "tables.$index"
        yaml.set("$key.world", location.world?.name)
        yaml.set("$key.x", location.blockX)
        yaml.set("$key.y", location.blockY)
        yaml.set("$key.z", location.blockZ)
        yaml.set("$key.owner", data.owner.toString())
        yaml.set("$key.stage", data.stage.name)
        
        // Сохраняем шишки
        val budsList = data.buds.map { (slot, bud) ->
            mapOf(
                "slot" to slot,
                "strain" to bud.strain,
                "currentQuality" to bud.currentQuality.name,
                "originalQuality" to bud.originalQuality.name,
                "dryingStartTime" to bud.dryingStartTime,
                "additives" to mapOf(
                    "growthAccelerator" to bud.additives.growthAccelerator,
                    "fertilizer" to bud.additives.fertilizer,
                    "chemicalFertilizer" to bud.additives.chemicalFertilizer
                )
            )
        }
        yaml.set("$key.buds", budsList)
        
        // Сохраняем табак/коку/афганку
        val tobaccoList = data.tobacco.map { (slot, tobacco) ->
            mapOf(
                "slot" to slot,
                "dryingStartTime" to tobacco.dryingStartTime,
                "itemType" to tobacco.itemType,
                "originalQuality" to tobacco.originalQuality.name,
                "currentQuality" to tobacco.currentQuality.name
            )
        }
        yaml.set("$key.tobacco", tobaccoList)
        
        try {
            yaml.save(file)
        } catch (e: Exception) {
            plugin.logger.warning("Failed to save drying table at ${location}: ${e.message}")
        }
    }
    
    /**
     * Проверяет, является ли блок столом сушки
     */
    fun isDryingTable(block: Block): Boolean {
        if (block.type != Material.BARRIER) return false
        return tables.containsKey(block.location)
    }
    
    /**
     * Получает стол сушки по блоку
     */
    fun getDryingTableByBlock(block: Block): DryingTableData? {
        if (block.type != Material.BARRIER) return null
        return tables[block.location]
    }
    
    /**
     * Спавнит ArmorStand для стола сушки (использует предмет из items.yml)
     */
    private fun spawnArmorStand(location: Location, stage: DryingStage, yaw: Float = 0f) {
        val base = location.block
        if (base.type != Material.BARRIER) {
            base.type = Material.BARRIER
        }
        // Удаляем все существующие манекены перед созданием нового
        DisplayStandUtils.removeAllDisplayStands(location, STAND_TAG)
        
        // Используем CropItemFactory для правильного NBT (включая качество MQ)
        val ru = plugin.config.getString("language", "ru") == "ru"
        val display = cropItemFactory.createRegistryItem("dryer", Quality.MQ, 1, ru) ?: run {
            plugin.logger.warning("Failed to build dryer item for drying table!")
            return
        }
        
        // Создаем location с правильным yaw для поворота к игроку
        val spawnLoc = location.clone()
        spawnLoc.yaw = yaw
        val stand = DisplayStandUtils.spawnDisplayStand(spawnLoc, display, STAND_TAG)
        if (stand != null) {
            // Устанавливаем кастомное имя для отображения при наведении
            val displayName = if (stage == DryingStage.WITH_CONTENT) {
                "${ChatColor.GOLD}Стол сушки${ChatColor.GRAY} - ${ChatColor.YELLOW}С содержимым"
            } else {
                "${ChatColor.GOLD}Стол сушки${ChatColor.GRAY} - ${ChatColor.YELLOW}Пустой"
            }
            // stand.customName = displayName
            // stand.isCustomNameVisible = true
            armorStands[location] = stand
        }
    }
    
    /**
     * Обновляет модель стола сушки
     */
    fun updateDryingTableModel(location: Location, stage: DryingStage) {
        val stand = armorStands[location] ?: return
        // Обновляем имя при изменении стадии
        val displayName = if (stage == DryingStage.WITH_CONTENT) {
            "${ChatColor.GOLD}Стол сушки${ChatColor.GRAY} - ${ChatColor.YELLOW}С содержимым"
        } else {
            "${ChatColor.GOLD}Стол сушки${ChatColor.GRAY} - ${ChatColor.YELLOW}Пустой"
        }
        // stand.customName = displayName
    }
    
    /**
     * Запускает задачу обновления столов сушки
     * Также периодически сохраняет данные (каждые 5 минут)
     */
    private fun startTickTask() {
        var saveCounter = 0
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            val now = System.currentTimeMillis()
            
            for ((location, data) in tables) {
                var needsUpdate = false
                var updatedData = data
                
                // Обрабатываем шишки марихуаны
                if (data.buds.isNotEmpty()) {
                    val random = java.util.Random()
                    // Получаем ранг гровера владельца стола сушки
                    val growerRankLevel = plugin.growerRankManager?.let { rankManager ->
                        val rank = rankManager.getGrowerRank(data.owner)
                        rank.level
                    } ?: 0
                    
                    val updatedBuds = data.buds.mapValues { (_, bud) ->
                        if (bud.isDried()) {
                            // Шишка высохла - повышаем качество с учетом шанса на LEGENDARY
                            // Шанс на LEGENDARY доступен только при ранге гровера = 3 (CULTIVATOR)
                            val nextQuality = bud.getNextQualityWithChance(random, growerRankLevel)
                            if (nextQuality != null) {
                                needsUpdate = true
                                // Если качество стало HQ или LEGENDARY, устанавливаем время так, чтобы шишка была сразу готова
                                // (HQ и LEGENDARY - это максимальные качества, они не должны сушиться дальше)
                                val newDryingStartTime = if (nextQuality == Quality.HQ || nextQuality == Quality.LEGENDARY) {
                                    // Устанавливаем время в прошлое (30 минут назад), чтобы isDried() сразу возвращал true
                                    now - 1800000L
                                } else {
                                    // Для других качеств продолжаем сушку
                                    now
                                }
                                bud.copy(
                                    currentQuality = nextQuality,
                                    dryingStartTime = newDryingStartTime
                                )
                            } else {
                                bud // Уже максимальное качество
                            }
                        } else {
                            bud
                        }
                    }
                    
                    if (updatedBuds != data.buds) {
                        updatedData = updatedData.copy(buds = updatedBuds)
                    }
                }
                
                // Обрабатываем табак (табак сушится один раз и превращается в высушенный табак)
                // Логика обработки табака будет в GUI при попытке забрать
                
                if (needsUpdate) {
                    updateDryingTable(location, updatedData)
                }
            }
            
            // Периодическое автосохранение (каждые 5 минут = 6000 тиков)
            saveCounter++
            if (saveCounter >= 6000) {
                saveCounter = 0
                saveAll()
            }
        }, 0L, 20L) // Каждую секунду
    }
    
    /**
     * Сохраняет все столы сушки
     */
    fun saveAll() {
        val file = plugin.dataFolder.resolve("drying_tables.yml")
        val yaml = YamlConfiguration()
        
        var index = 0
        for ((location, data) in tables) {
            val key = "tables.$index"
            yaml.set("$key.world", location.world?.name)
            yaml.set("$key.x", location.blockX)
            yaml.set("$key.y", location.blockY)
            yaml.set("$key.z", location.blockZ)
            yaml.set("$key.owner", data.owner.toString())
            yaml.set("$key.stage", data.stage.name)
            
            // Сохраняем шишки
            val budsList = data.buds.map { (slot, bud) ->
                mapOf(
                    "slot" to slot,
                    "strain" to bud.strain,
                    "currentQuality" to bud.currentQuality.name,
                    "originalQuality" to bud.originalQuality.name,
                    "dryingStartTime" to bud.dryingStartTime,
                    "additives" to mapOf(
                        "growthAccelerator" to bud.additives.growthAccelerator,
                        "fertilizer" to bud.additives.fertilizer,
                        "chemicalFertilizer" to bud.additives.chemicalFertilizer
                    )
                )
            }
            yaml.set("$key.buds", budsList)
            
            // Сохраняем табак/коку/афганку
            val tobaccoList = data.tobacco.map { (slot, tobacco) ->
                mapOf(
                    "slot" to slot,
                    "dryingStartTime" to tobacco.dryingStartTime,
                    "itemType" to tobacco.itemType,
                    "originalQuality" to tobacco.originalQuality.name,
                    "currentQuality" to tobacco.currentQuality.name
                )
            }
            yaml.set("$key.tobacco", tobaccoList)
            
            index++
        }
        
        yaml.set("count", index)
        
        try {
            yaml.save(file)
        } catch (e: Exception) {
            plugin.logger.warning("Failed to save drying tables: ${e.message}")
        }
    }
    
    /**
     * Загружает все столы сушки
     */
    fun loadAll() {
        val file = plugin.dataFolder.resolve("drying_tables.yml")
        if (!file.exists()) return
        
        val yaml = YamlConfiguration.loadConfiguration(file)
        val count = yaml.getInt("count", 0)
        
        for (i in 0 until count) {
            val key = "tables.$i"
            val worldName = yaml.getString("$key.world") ?: continue
            val world = Bukkit.getWorld(worldName) ?: continue
            val x = yaml.getInt("$key.x")
            val y = yaml.getInt("$key.y")
            val z = yaml.getInt("$key.z")
            val location = Location(world, x.toDouble(), y.toDouble(), z.toDouble())
            
            val ownerStr = yaml.getString("$key.owner") ?: continue
            val owner = try {
                UUID.fromString(ownerStr)
            } catch (e: Exception) {
                continue
            }
            
            val stageName = yaml.getString("$key.stage", "EMPTY") ?: "EMPTY"
            val stage = try {
                DryingStage.valueOf(stageName)
            } catch (e: Exception) {
                DryingStage.EMPTY
            }
            
            // Загружаем шишки
            val budsList = yaml.getList("$key.buds") as? List<Map<*, *>> ?: emptyList()
            val buds = budsList.mapNotNull { budMap ->
                val slot = (budMap["slot"] as? Number)?.toInt() ?: return@mapNotNull null
                val strain = budMap["strain"] as? String ?: "afganka"
                val currentQualityName = budMap["currentQuality"] as? String ?: "LQ"
                val originalQualityName = budMap["originalQuality"] as? String ?: "LQ"
                val dryingStartTime = (budMap["dryingStartTime"] as? Number)?.toLong() ?: System.currentTimeMillis()
                
                val currentQuality = try {
                    Quality.valueOf(currentQualityName)
                } catch (e: Exception) {
                    Quality.LQ
                }
                
                val originalQuality = try {
                    Quality.valueOf(originalQualityName)
                } catch (e: Exception) {
                    Quality.LQ
                }
                
                // Загружаем добавки (поддерживаем оба формата для обратной совместимости)
                val additivesMap = budMap["additives"] as? Map<*, *>
                val additives = if (additivesMap != null) {
                    GrowboxAdditives(
                        growthAccelerator = additivesMap["growthAccelerator"] as? Boolean ?: false,
                        fertilizer = additivesMap["fertilizer"] as? Boolean ?: false,
                        chemicalFertilizer = additivesMap["chemicalFertilizer"] as? Boolean ?: false
                    )
                } else {
                    // Старый формат (для обратной совместимости)
                    GrowboxAdditives(
                        growthAccelerator = budMap["additives.growthAccelerator"] as? Boolean ?: false,
                        fertilizer = budMap["additives.fertilizer"] as? Boolean ?: false,
                        chemicalFertilizer = budMap["additives.chemicalFertilizer"] as? Boolean ?: false
                    )
                }
                
                val bud = DryingBud(
                    strain = strain,
                    currentQuality = currentQuality,
                    originalQuality = originalQuality,
                    dryingStartTime = dryingStartTime,
                    additives = additives
                )
                
                Pair(slot, bud)
            }.toMap()
            
            // Загружаем табак/коку/афганку
            val tobaccoList = yaml.getList("$key.tobacco") as? List<Map<*, *>> ?: emptyList()
            val tobacco = tobaccoList.mapNotNull { tobaccoMap ->
                val slot = (tobaccoMap["slot"] as? Number)?.toInt() ?: return@mapNotNull null
                val dryingStartTime = (tobaccoMap["dryingStartTime"] as? Number)?.toLong() ?: System.currentTimeMillis()
                val itemType = (tobaccoMap["itemType"] as? String) ?: "tobacco"  // По умолчанию табак для обратной совместимости
                val originalQualityStr = (tobaccoMap["originalQuality"] as? String) ?: "LQ"
                val currentQualityStr = (tobaccoMap["currentQuality"] as? String) ?: originalQualityStr
                val originalQuality = try {
                    Quality.valueOf(originalQualityStr)
                } catch (e: Exception) {
                    Quality.LQ
                }
                val currentQuality = try {
                    Quality.valueOf(currentQualityStr)
                } catch (e: Exception) {
                    originalQuality
                }
                val dryingTobacco = DryingTobacco(
                    dryingStartTime = dryingStartTime,
                    itemType = itemType,
                    originalQuality = originalQuality,
                    currentQuality = currentQuality
                )
                Pair(slot, dryingTobacco)
            }.toMap()
            
            val data = DryingTableData(
                location = location,
                owner = owner,
                buds = buds,
                tobacco = tobacco,
                stage = stage
            )
            
            tables[location] = data
            // Убеждаемся, что блок - BARRIER
            location.block.type = Material.BARRIER
            spawnArmorStand(location, stage)
        }
    }
    
    /**
     * Выпадает все предметы из стола сушки при удалении
     */
    fun dropAll(location: Location, data: DryingTableData) {
        val loc = data.location
        val cropItemFactory = plugin.cropItemFactory
        
        // Выпадаем предмет стола сушки с правильным NBT (качество MQ)
        val ru = plugin.config.getString("language", "ru") == "ru"
        val tableItem = cropItemFactory?.createRegistryItem("dryer", Quality.MQ, 1, ru)
        if (tableItem != null) {
            loc.world?.dropItemNaturally(loc, tableItem)
        }
        
        // Выпадаем шишки, если есть
        if (data.buds.isNotEmpty()) {
            for ((_, bud) in data.buds) {
                val budItem = createBudItemFromDryingTable(bud, cropItemFactory)
                if (budItem != null) {
                    loc.world?.dropItemNaturally(loc, budItem)
                }
            }
        }
        
        // Выпадаем табак/коку/афганку, если есть
        if (data.tobacco.isNotEmpty()) {
            for ((_, tobacco) in data.tobacco) {
                if (tobacco.isDried()) {
                    // Высушенный предмет с повышенным качеством
                    val nextQuality = tobacco.getNextQuality()
                    val itemToDrop: ItemStack? = when (tobacco.itemType) {
                        "coca_leaves" -> {
                            // Кока без качества
                            items.build("dried_coca", 1)
                        }
                        "tobacco" -> {
                            // Табак с повышенным качеством
                            cropItemFactory?.createRegistryItem("dried_tobacco", nextQuality, 1, true)
                        }
                        "afganka" -> {
                            // Афганка с повышенным качеством
                            cropItemFactory?.createRegistryItem("afganka", nextQuality, 1, true)
                        }
                        else -> null
                    }
                    if (itemToDrop != null) {
                        loc.world?.dropItemNaturally(loc, itemToDrop)
                    }
                } else {
                    // Обычный предмет (табак, кока или афганка) - возвращаем с оригинальным качеством
                    val itemToDrop: ItemStack? = when (tobacco.itemType) {
                        "coca_leaves" -> {
                            items.build("coca_leaves", 1)
                        }
                        "tobacco" -> {
                            cropItemFactory?.createRegistryItem("tobacco", tobacco.originalQuality, 1, true)
                        }
                        "afganka" -> {
                            cropItemFactory?.createRegistryItem("afganka", tobacco.originalQuality, 1, true)
                        }
                        else -> null
                    }
                    if (itemToDrop != null) {
                        loc.world?.dropItemNaturally(loc, itemToDrop)
                    }
                }
            }
        }
    }
    
    private fun createBudItemFromDryingTable(bud: DryingBud, cropItemFactory: me.manulcraft.manuldrugs.v2.crops.CropItemFactory?): ItemStack? {
        val normalizedStrainName = when {
            bud.strain.contains("ak47", true) || bud.strain.contains("ak-47", true) -> "ak47"
            bud.strain.contains("ogkush", true) || bud.strain.contains("og_kush", true) || bud.strain.contains("og-kush", true) -> "ogkush"
            bud.strain.contains("purplerider", true) || bud.strain.contains("purple_rider", true) || bud.strain.contains("purple-rider", true) -> "purple_rider"
            bud.strain.contains("whitewidow", true) || bud.strain.contains("white_widow", true) || bud.strain.contains("white-widow", true) -> "whitewidow"
            bud.strain.contains("afganka", true) || bud.strain.contains("afghan", true) -> "afganka"
            else -> bud.strain.lowercase()
        }
        
        // По умолчанию при выпадении из стола (если он сломан) выдаем НЕсушеную версию, 
        // так как стол сломан и процесс прерван
        val itemId = normalizedStrainName
        
        var budItem = items.build(itemId, 1)
        
        if (budItem == null || budItem.type == Material.AIR) {
            val genericItemId = when (bud.currentQuality) {
                Quality.LQ -> "marijuana_bud_lq"
                Quality.MQ -> "marijuana_bud_mq"
                Quality.HQ -> "marijuana_bud_hq"
                Quality.LEGENDARY -> "marijuana_bud_legendary"
                else -> "marijuana_bud_mq"
            }
            budItem = cropItemFactory?.createRegistryItem(genericItemId, bud.currentQuality, 1, true)
                ?: items.build(genericItemId, 1)
        }
        
        if (budItem == null || budItem.type == Material.AIR) {
            budItem = ItemStack(Material.GREEN_DYE, 1)
            val meta = budItem.itemMeta
            if (meta != null) {
                val baseModelData = plugin.config.getInt("marijuana.bud.customModelData.base", 4000)
                meta.setCustomModelData(baseModelData + bud.currentQuality.ordinal)
                budItem.itemMeta = meta
            }
        }
        
        val meta = budItem.itemMeta ?: return budItem
        
        // Устанавливаем CustomModelData если его нет
        if (!meta.hasCustomModelData()) {
            val baseModelData = plugin.config.getInt("marijuana.bud.customModelData.base", 4000)
            meta.setCustomModelData(baseModelData + bud.currentQuality.ordinal)
        }
        
        // PDC ключи
        val strainKey = NamespacedKey(plugin, "marijuana_strain")
        meta.persistentDataContainer.set(strainKey, PersistentDataType.STRING, normalizedStrainName)
        
        val qualityKey = NamespacedKey(plugin, "quality")
        meta.persistentDataContainer.set(qualityKey, PersistentDataType.STRING, bud.currentQuality.name)
        
        val additivesKey = NamespacedKey(plugin, "marijuana_additives")
        val additivesList = mutableListOf<String>()
        if (bud.additives.growthAccelerator) additivesList.add("growthAccelerator")
        if (bud.additives.fertilizer) additivesList.add("fertilizer")
        if (bud.additives.chemicalFertilizer) additivesList.add("chemicalFertilizer")
        if (additivesList.isNotEmpty()) {
            meta.persistentDataContainer.set(additivesKey, PersistentDataType.STRING, additivesList.joinToString(","))
        }
        
        budItem.itemMeta = meta
        return budItem
    }
}

