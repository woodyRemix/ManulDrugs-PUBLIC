package me.manulcraft.manuldrugs.v2.crops

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.data.Bisected
import org.bukkit.block.data.BlockData
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.inventory.ItemStack
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages crop growth, persistence, and visual updates.
 */
class CropManager(
    private val plugin: ManulDrugsPlugin,
    private val cropConfigs: Map<String, CropConfig>,
    private val cropsRegistry: CropsRegistry,
    private val getCropConfig: (String) -> CropConfig?,
    private val findCropByMaterial: (Material) -> CropConfig?,
    private val randomQuality: (CropConfig) -> Quality,
    private val createRegistryItem: (String, Quality, Int, Boolean) -> ItemStack?,
    private val isRussian: () -> Boolean,
    private val isDebug: () -> Boolean
) : Listener {

    private val crops = ConcurrentHashMap<Location, CropData>()
    private val persistedTypes = ConcurrentHashMap<String, PersistedCrop>()
    private val dirtyChunks = ConcurrentHashMap<String, Boolean>()
    private val chunksDir: File
    private val saveDebug: Boolean
    // Батчинг обработки культур для оптимизации
    private var cropProcessingIndex = 0
    private val CROPS_PER_TICK = 50 // Обрабатываем максимум 50 культур за тик
    // Кэш уже обработанных чанков - чтобы не сканировать их повторно
    private val processedChunks = ConcurrentHashMap.newKeySet<String>()

    init {
        chunksDir = File(plugin.dataFolder, "data-storage/ManulDrugs/stored-chunks")
        saveDebug = plugin.config.getBoolean("plugin.save-debug", false)
        if (!chunksDir.exists()) {
            chunksDir.mkdirs()
        }
        loadPersistedTypes()
        
        // Register this manager as event listener for chunk loads
        Bukkit.getPluginManager().registerEvents(this, plugin)
        
        // Load crops from world data when plugin starts
        loadCropsFromWorld()
    }

    fun startTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            // КРИТИЧЕСКАЯ ОПТИМИЗАЦИЯ: обрабатываем культуры по частям (батчинг)
            // Вместо обработки всех культур каждый тик, обрабатываем только часть
            val allCrops = ArrayList(crops.values)
            if (allCrops.isEmpty()) {
                // Periodic flush of dirty chunks - делаем асинхронно чтобы не блокировать главный поток
                if (dirtyChunks.isNotEmpty()) {
                    val chunksToSave = ArrayList(dirtyChunks.keys)
                    dirtyChunks.clear()
                    Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
                        for (ck in chunksToSave) {
                            val parts = ck.split(";")
                            if (parts.size != 3) continue
                            val w = Bukkit.getWorld(parts[0]) ?: continue
                            val cx = parts[1].toIntOrNull() ?: continue
                            val cz = parts[2].toIntOrNull() ?: continue
                            // Сохранение файлов можно делать асинхронно
                            saveChunk(parts[0], cx, cz, w.uid)
                        }
                    })
                }
                return@Runnable
            }
            
            // Обрабатываем культуры по частям, циклически
            val startIndex = cropProcessingIndex
            val endIndex = minOf(startIndex + CROPS_PER_TICK, allCrops.size)
            var processed = 0
            
            for (i in startIndex until endIndex) {
                val data = allCrops[i]
                // Ранний выход: пропускаем культуры, которые не нужно обрабатывать
                val progress = getProgress(data)
                val timeSinceLastUpdate = System.currentTimeMillis() - data.lastVisualUpdate
                
                // Пропускаем культуры, которые недавно обновлялись и не изменились
                if (timeSinceLastUpdate < 2000 && progress == data.lastProgress) {
                    continue
                }
                
                tick(data)
                processed++
                
                // Защита от перегрузки: если обработали слишком много, останавливаемся
                if (processed >= CROPS_PER_TICK) {
                    break
                }
            }
            
            // Обновляем индекс для следующего тика
            cropProcessingIndex = if (endIndex >= allCrops.size) 0 else endIndex
            
            // Periodic flush of dirty chunks - делаем асинхронно чтобы не блокировать главный поток
            if (dirtyChunks.size > 10) { // Сохраняем только если накопилось много
                val chunksToSave = ArrayList(dirtyChunks.keys)
                dirtyChunks.clear()
                Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
                    for (ck in chunksToSave) {
                        val parts = ck.split(";")
                        if (parts.size != 3) continue
                        val w = Bukkit.getWorld(parts[0]) ?: continue
                        val cx = parts[1].toIntOrNull() ?: continue
                        val cz = parts[2].toIntOrNull() ?: continue
                        // Сохранение файлов можно делать асинхронно
                        saveChunk(parts[0], cx, cz, w.uid)
                    }
                })
            }
        }, 20L, 20L)
    }

    /**
     * Synchronously saves all dirty chunks. Called on plugin disable.
     */
    fun shutdown() {
        if (dirtyChunks.isNotEmpty()) {
            plugin.logger.info("[CropManager] Saving ${dirtyChunks.size} dirty chunks...")
            val chunksToSave = ArrayList(dirtyChunks.keys)
            dirtyChunks.clear()
            for (ck in chunksToSave) {
                val parts = ck.split(";")
                if (parts.size != 3) continue
                val worldName = parts[0]
                val cx = parts[1].toIntOrNull() ?: continue
                val cz = parts[2].toIntOrNull() ?: continue
                val w = Bukkit.getWorld(worldName)
                val uid = w?.uid ?: continue // If world is unloaded, we might not get UUID, but we try
                
                saveChunk(worldName, cx, cz, uid)
            }
            plugin.logger.info("[CropManager] Saved dirty chunks.")
        }
    }

    fun clear() {
        crops.clear()
        persistedTypes.clear()
    }

    fun registerCrop(baseLocation: Location, config: CropConfig) {
        if (config == null) return
        val cropName = config.getDisplayName(isRussian())
        val cropId = config.getId()
        val quality = randomQuality(config)
        val data = CropData(
            baseLocation,
            cropId,
            quality,
            System.currentTimeMillis(),
            config.getGrowTimeSeconds(),
            cropName
        )
        crops[baseLocation] = data
        persistedTypes[key(baseLocation)] = PersistedCrop(cropId, data.plantTime, quality)
        markChunkDirty(baseLocation)
        applyStageVisual(config, data, 0)

        if (isDebug()) {
            plugin.logger.info("[CropRegister] Registered crop: cropId=$cropId, cropName=$cropName at ${formatLoc(baseLocation)}")
        }
    }

    fun isCropBlock(block: Block): Boolean {
        return crops.containsKey(getBaseLocation(block.location, block))
    }

    fun getCrop(block: Block): CropData? {
        return crops[getBaseLocation(block.location, block)]
    }

    fun removeCrop(block: Block) {
        val baseLoc = getBaseLocation(block.location, block)
        crops.remove(baseLoc)
        persistedTypes.remove(key(baseLoc))
        markChunkDirty(baseLoc)
    }

    fun getProgress(data: CropData): Double {
        val elapsed = System.currentTimeMillis() - data.plantTime
        val total = data.growTimeSeconds * 1000L
        if (total <= 0) return 1.0
        val progress = elapsed.toDouble() / total.toDouble()
        return progress.coerceIn(0.0, 1.0)
    }

    fun isMature(data: CropData): Boolean {
        return getProgress(data) >= 1.0
    }

    fun getAll(): Collection<CropData> {
        return crops.values.toList()
    }

    private fun tick(data: CropData) {
        val config = getCropConfig(data.cropId) ?: return

        // Оптимизация: проверяем базовый блок только один раз
        val base = data.baseLocation.block
        val baseType = base.type // Кэшируем тип блока

        val progress = getProgress(data)

        // Don't process if recently broken (grace period)
        val timeSinceBreak = System.currentTimeMillis() - data.lastBreakTime
        if (timeSinceBreak < 100) {
            return
        }

        // If crop is already marked as broken, don't process further
        if (data.broken) {
            return
        }

        if (baseType == Material.AIR) {
            if (data.beingBroken) {
                data.broken = true
                return
            }
            val timeSinceHarvest = System.currentTimeMillis() - data.harvestTime
            if (timeSinceHarvest < 1000) {
                return
            }
            dropAndRemove(data, progress >= 1.0)
            return
        }

        val stageIndex = computeStageIndex(progress, config.getStages().size)
        val stage = config.getStages()[stageIndex]

        // Оптимизация: проверяем почву только если нужно
        val soil = base.getRelative(0, -1, 0)
        val canGrowOnFarmlandCurrent = canGrowOnFarmland(stage.lower.material)
        val validSoil = soil.type == Material.FARMLAND || (!canGrowOnFarmlandCurrent && soil.type == Material.DIRT)
        
        if (!validSoil) {
            if (isDebug()) {
                plugin.logger.info("[CropTick] Soil not valid (farmland or dirt) at ${formatLoc(base.location)} progress=$progress, soil=${soil.type}, canGrowOnFarmland=$canGrowOnFarmlandCurrent")
            }
            dropAndRemove(data, progress >= 1.0)
            return
        }

        // Оптимизация: проверяем верхний блок только если нужно
        val upper = base.getRelative(0, 1, 0)
        if (stage.doubleBlock) {
            val upperMat = stage.upper?.material ?: stage.lower.material
            val upperType = upper.type // Кэшируем тип верхнего блока
            if (upperType != Material.AIR && upperType != upperMat && upperType != stage.lower.material) {
                if (isDebug()) {
                    plugin.logger.info("[CropTick] No space for upper block at ${formatLoc(base.location)} progress=$progress. Upper block=$upperType")
                }
                dropAndRemove(data, progress >= 1.0)
                return
            }
        }

        // Оптимизация: проверяем визуал только если прошло достаточно времени с последнего обновления
        // или изменилась стадия
        val timeSinceLastUpdate = System.currentTimeMillis() - data.lastVisualUpdate
        var needsUpdate = false
        if (stageIndex != data.lastStageIndex) {
            needsUpdate = true
        } else if (timeSinceLastUpdate > 2000) { // Проверяем визуал не чаще раза в 2 секунды (оптимизация)
            // Validate base block
            if (baseType != stage.lower.material) {
                needsUpdate = true
            } else if (stage.doubleBlock) {
                val upperMat = stage.upper?.material ?: stage.lower.material
                val upperType = upper.type
                if (upperType != upperMat) {
                    needsUpdate = true
                }
            } else {
                val upperType = upper.type
                if (upperType != Material.AIR && upperType != stage.lower.material) {
                    // Stray upper block
                    needsUpdate = true
                }
            }
        }

        if (needsUpdate) {
            applyStageVisual(config, data, stageIndex)
            data.lastVisualUpdate = System.currentTimeMillis()
        }

        data.lastProgress = progress
    }

    private fun computeStageIndex(progress: Double, stageCount: Int): Int {
        if (stageCount <= 1) return 0
        var idx = kotlin.math.floor(progress * stageCount).toInt()
        if (idx >= stageCount) idx = stageCount - 1
        if (idx < 0) idx = 0
        return idx
    }

    private fun applyStageVisual(config: CropConfig, data: CropData, stageIndex: Int) {
        if (config.getStages().isEmpty()) return
        val safeIndex = stageIndex.coerceIn(0, config.getStages().size - 1)
        val stage = config.getStages()[safeIndex]
        val base = data.baseLocation.block
        val upper = base.getRelative(0, 1, 0)
        val soil = base.getRelative(0, -1, 0)

        // Prepare block data, ensure double plants have proper bottom/top halves
        var lowerData = stage.lower.createBlockData()
        var upperData: BlockData? = if (stage.doubleBlock) {
            (stage.upper?.createBlockData() ?: stage.lower.createBlockData())
        } else {
            null
        }

        // Normalize halves for double plants
        if (lowerData is Bisected) {
            lowerData.half = Bisected.Half.BOTTOM
        }
        if (upperData is Bisected) {
            upperData.half = Bisected.Half.TOP
        }
        // If upper is missing but doubleBlock expected, reuse lower as upper with TOP half
        if (stage.doubleBlock && upperData == null) {
            upperData = lowerData.clone()
            if (upperData is Bisected) {
                upperData.half = Bisected.Half.TOP
            }
        }

        if (stage.doubleBlock && upperData != null) {
            upper.setBlockData(upperData, false)
        } else {
            upper.type = Material.AIR
            upper.setBlockData(upper.blockData, false)
        }
        base.setBlockData(lowerData, false)

        // Если растение достигло стадии, где оно становится кустом/цветком/высокой травой и т.д.,
        // то заменяем пашню на землю, чтобы растение не сломалось
        if (soil.type == Material.FARMLAND && !canGrowOnFarmland(stage.lower.material)) {
            soil.type = Material.DIRT
            if (isDebug()) {
                plugin.logger.info("[CropStage] Converted farmland to dirt at ${formatLoc(soil.location)} for material ${stage.lower.material}")
            }
        }

        data.lastStageIndex = safeIndex
    }

    /**
     * Проверяет, может ли материал расти на пашни (farmland).
     * Возвращает true, если материал может расти на пашни, false - если нет.
     */
    private fun canGrowOnFarmland(material: Material): Boolean {
        // Материалы, которые могут расти на пашни (farmland):
        return when (material) {
            // Стандартные сельскохозяйственные культуры
            Material.WHEAT,
            Material.POTATOES,
            Material.CARROTS,
            Material.BEETROOTS,
            Material.NETHER_WART, // Растет на SOUL_SAND, но технически может быть на пашни
            // Стебли
            Material.MELON_STEM,
            Material.PUMPKIN_STEM,
            Material.ATTACHED_MELON_STEM,
            Material.ATTACHED_PUMPKIN_STEM -> true
            // Все остальные материалы (FERN, LARGE_FERN, SAPLING, POPPY, MUSHROOM и т.д.) не могут расти на пашни
            else -> false
        }
    }

    private fun dropAndRemove(data: CropData, mature: Boolean) {
        val config = getCropConfig(data.cropId) ?: run {
            crops.remove(data.baseLocation)
            return
        }
        val base = data.baseLocation.block
        val upper = base.getRelative(0, 1, 0)
        val progress = getProgress(data)

        if (isDebug()) {
            val callerInfo = Thread.currentThread().stackTrace.getOrNull(4)?.let {
                "${it.methodName}:${it.lineNumber}"
            } ?: "unknown"
            plugin.logger.info("[CropDrop] Destroying crop at ${formatLoc(base.location)} progress=$progress mature=$mature. Base=${base.type} Upper=${upper.type}. Caller: $callerInfo")
        }

        // Clear blocks
        base.type = Material.AIR
        upper.type = Material.AIR

        val ru = isRussian()
        if (mature) {
            dropEntries(config.getMatureDrops(), base.location, ru, data.quality)
        } else {
            val drops = if (config.getImmatureDrops().isEmpty()) {
                config.getMatureDrops()
            } else {
                config.getImmatureDrops()
            }
            dropEntries(drops, base.location, ru, data.quality)
        }

        val key = key(data.baseLocation)
        crops.remove(data.baseLocation)
        persistedTypes.remove(key)
        markChunkDirty(data.baseLocation)
    }

    private fun dropEntries(drops: List<CropDefinition.DropEntry>, loc: Location, ru: Boolean, q: Quality) {
        if (drops.isEmpty()) return
        for (entry in drops) {
            val roll = Math.random()
            if (roll > entry.chance) continue
            val min = minOf(entry.amount.min, entry.amount.max)
            val max = maxOf(entry.amount.min, entry.amount.max)
            val amount = (min + (Math.random() * (max - min + 1)).toInt()).coerceAtLeast(1)
            if (amount <= 0) continue
            
            // Табак всегда выпадает с низким качеством
            val quality = if (entry.itemId == "tobacco") Quality.LQ else q
            
            val stack: ItemStack? = when {
                entry.itemId != null -> createRegistryItem(entry.itemId, quality, amount, ru)
                entry.material != null -> ItemStack(entry.material, amount)
                else -> null
            }
            
            if (stack != null && stack.type != Material.AIR) {
                loc.world?.dropItemNaturally(loc, stack)
            }
        }
    }

    private fun formatLoc(loc: Location): String {
        return "${loc.world?.name ?: "world"}:${loc.blockX},${loc.blockY},${loc.blockZ}"
    }

    private fun key(loc: Location): String {
        return "${loc.world?.name ?: "world"};${loc.blockX};${loc.blockY};${loc.blockZ}"
    }

    private fun loadPersistedTypes() {
        persistedTypes.clear()
    }

    private fun markChunkDirty(chunk: org.bukkit.Chunk) {
        val key = chunkKey(chunk)
        dirtyChunks[key] = true
    }

    private fun markChunkDirty(worldName: String, cx: Int, cz: Int) {
        dirtyChunks["$worldName;$cx;$cz"] = true
    }

    private fun markChunkDirty(loc: Location) {
        val worldName = loc.world?.name ?: return
        val cx = loc.blockX shr 4
        val cz = loc.blockZ shr 4
        markChunkDirty(worldName, cx, cz)
    }

    private fun chunkKey(chunk: org.bukkit.Chunk): String {
        return "${chunk.world.name};${chunk.x};${chunk.z}"
    }

    private fun chunkKey(worldName: String, cx: Int, cz: Int): String {
        return "$worldName;$cx;$cz"
    }

    private fun chunkFile(chunk: org.bukkit.Chunk): File {
        return File(chunksDir, "${chunk.world.name}_${chunk.x}_${chunk.z}.yml")
    }

    private fun chunkFile(worldName: String, cx: Int, cz: Int): File {
        return File(chunksDir, "${worldName}_${cx}_${cz}.yml")
    }

    private fun saveChunk(chunk: org.bukkit.Chunk) {
        saveChunk(chunk.world.name, chunk.x, chunk.z, chunk.world.uid)
    }

    private fun saveChunk(worldName: String, cx: Int, cz: Int, worldUid: java.util.UUID) {
        val ckey = chunkKey(worldName, cx, cz)
        
        val file = chunkFile(worldName, cx, cz)
        val yaml = YamlConfiguration()

        // Collect entries belonging to this chunk
        for ((locKey, pc) in persistedTypes) {
            val parts = locKey.split(";")
            if (parts.size != 4) continue
            val keyWorldName = parts[0]
            val x = parts[1].toIntOrNull() ?: continue
            val y = parts[2].toIntOrNull() ?: continue
            val z = parts[3].toIntOrNull() ?: continue
            if (keyWorldName != worldName) continue
            if ((x shr 4) != cx || (z shr 4) != cz) continue
            val node = "$x,$y,$z"
            yaml.set("$node.type", pc.cropId)
            yaml.set("$node.planted", pc.plantTime)
            yaml.set("$node.quality", pc.quality.name)
            val cfg = getCropConfig(pc.cropId)
            if (cfg != null) {
                yaml.set("$node.growTime", cfg.getGrowTimeSeconds())
            }
            yaml.set("$node.inv", null) // Reserved for future inventories
        }
        try {
            yaml.save(file)
            if (saveDebug) {
                plugin.logger.info("[CropSave] Saved chunk $ckey to ${file.name}")
            }
        } catch (ex: IOException) {
            plugin.logger.warning("Failed to save chunk data: ${ex.message}")
        }
    }

    private fun loadChunk(chunk: org.bukkit.Chunk) {
        loadChunk(chunk.world.name, chunk.x, chunk.z, chunk.world.uid)
    }

    private fun loadChunk(worldName: String, cx: Int, cz: Int, worldUid: java.util.UUID) {
        val file = chunkFile(worldName, cx, cz)
        if (!file.exists()) return
        val yaml = YamlConfiguration.loadConfiguration(file)
        val world = Bukkit.getWorld(worldUid) ?: return
        for (node in yaml.getKeys(false)) {
            val typeId = yaml.getString("$node.type") ?: continue
            val planted = yaml.getLong("$node.planted", System.currentTimeMillis())
            val qStr = yaml.getString("$node.quality") ?: Quality.MQ.name
            val q = try {
                Quality.valueOf(qStr)
            } catch (e: Exception) {
                Quality.MQ
            }
            val coords = node.split(",")
            if (coords.size != 3) continue
            val x = coords[0].toIntOrNull() ?: continue
            val y = coords[1].toIntOrNull() ?: continue
            val z = coords[2].toIntOrNull() ?: continue
            val baseLoc = Location(world, x.toDouble(), y.toDouble(), z.toDouble())
            val config = getCropConfig(typeId) ?: continue
            val cropName = config.getDisplayName(isRussian())
            val data = CropData(baseLoc, typeId, q, planted, config.getGrowTimeSeconds(), cropName)
            crops[baseLoc] = data
            persistedTypes[key(baseLoc)] = PersistedCrop(typeId, planted, q)
            if (saveDebug) {
                plugin.logger.info("[CropLoadChunk] $typeId at ${formatLoc(baseLoc)}")
            }
        }
    }

    private data class PersistedCrop(
        val cropId: String,
        val plantTime: Long,
        val quality: Quality
    )

    /**
     * Given any crop block (fern / large_fern upper or lower), returns base location key.
     */
    fun getBaseLocation(loc: Location, block: Block): Location {
        val data = block.blockData
        if (data is Bisected && data.half == Bisected.Half.TOP) {
            return block.getRelative(0, -1, 0).location
        }
        return loc
    }

    /**
     * Load crops from all blocks in loaded chunks
     * КРИТИЧЕСКАЯ ОПТИМИЗАЦИЯ: загружаем по частям с задержкой, чтобы не блокировать старт сервера
     */
    private fun loadCropsFromWorld() {
        // КРИТИЧНО: не сканируем все чанки сразу при старте - это может заблокировать сервер!
        // Загружаем только из файлов (это быстро), а сканирование блоков будет при загрузке чанков
        var loadedCount = 0
        
        // Загружаем только данные из файлов (без сканирования блоков)
        for (world in Bukkit.getWorlds()) {
            for (chunk in world.loadedChunks) {
                // Загружаем только из файла, без сканирования блоков
                val cropsBefore = crops.size
                loadChunk(chunk.world.name, chunk.x, chunk.z, chunk.world.uid)
                val cropsAfter = crops.size
                loadedCount += (cropsAfter - cropsBefore)
            }
        }
        
        if (loadedCount > 0 || isDebug()) {
            plugin.logger.info("[CropLoad] Loaded $loadedCount crops from world files (skipped block scanning for startup)")
        }
    }

    /**
     * Load crops from a single chunk
     */
    private fun loadCropsFromChunk(chunk: org.bukkit.Chunk): Int {
        val chunkKey = chunkKey(chunk.world.name, chunk.x, chunk.z)
        
        // КРИТИЧНО: если чанк уже был обработан, не делаем ничего
        if (processedChunks.contains(chunkKey)) {
            return 0
        }
        
        // Load persisted chunk file first (это быстро, просто загрузка из файла)
        val cropsBeforeLoad = crops.size
        loadChunk(chunk)
        val cropsAfterLoad = crops.size
        
        // Помечаем чанк как обработанный
        processedChunks.add(chunkKey)
        
        return cropsAfterLoad - cropsBeforeLoad
    }

    /**
     * Handle chunk load events to load crops dynamically
     * Optimized to run asynchronously to avoid blocking the main thread
     */
    @EventHandler
    fun onChunkLoad(event: ChunkLoadEvent) {
        val chunk = event.chunk
        val worldName = chunk.world.name
        val cx = chunk.x
        val cz = chunk.z
        val worldUid = chunk.world.uid
        
        // Откладываем на случайную задержку 1-3 секунды (20-60 тиков) чтобы распределить нагрузку
        val delay = (20L..60L).random()
        
        Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, Runnable {
            val chunkKey = chunkKey(worldName, cx, cz)
            if (!processedChunks.contains(chunkKey)) {
                val cropsBeforeLoad = crops.size
                // Загружаем культуры из файла (если есть)
                loadChunk(worldName, cx, cz, worldUid)
                val cropsAfterLoad = crops.size
                processedChunks.add(chunkKey)
                
                if ((cropsAfterLoad - cropsBeforeLoad) > 0 && isDebug()) {
                    plugin.logger.info("[CropLoad] Loaded ${cropsAfterLoad - cropsBeforeLoad} crops from chunk $chunkKey")
                }
            }
        }, delay)
    }
}
