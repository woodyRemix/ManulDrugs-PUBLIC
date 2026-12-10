package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import me.manulcraft.manuldrugs.v2.recipes.RecipeDefinition
import me.manulcraft.manuldrugs.v2.recipes.RecipeMatcher
import me.manulcraft.manuldrugs.v2.recipes.RecipeMatch
import me.manulcraft.manuldrugs.v2.cartel.CartelManager
import me.manulcraft.manuldrugs.v2.cartel.CartelLicense
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.inventory.meta.LeatherArmorMeta
import org.bukkit.ChatColor
import me.manulcraft.manuldrugs.util.Color
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages drug cauldron machines for brewing recipes.
 * Simplified version - will be extended with full functionality.
 */
class DrugCauldronManager(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cropItemFactory: CropItemFactory,
    private val recipeMatcher: RecipeMatcher,
    private val isRussian: () -> Boolean,
    private val getMessage: (String) -> String,
    private val getRawMessage: (String) -> String
) : Listener {

    private val cauldrons = HashMap<Location, DrugCauldronState>()
    private val dirtyChunks = ConcurrentHashMap<String, Boolean>()
    private val chunksDir: File
    private val saveDebug: Boolean
    // Кулдаун для сообщений о лицензии (UUID игрока -> время последней отправки)
    private val licenseMessageCooldown = HashMap<UUID, Long>()
    private val LICENSE_MESSAGE_COOLDOWN_MS = 5000L // 5 секунд
    // Кэш открытых инвентарей для оптимизации (Location -> Set<UUID>)
    private val openInventoriesCache = ConcurrentHashMap<Location, MutableSet<UUID>>()
    // Батчинг обработки машин для оптимизации
    private var machineProcessingIndex = 0
    private val MACHINES_PER_TICK = 20 // Обрабатываем максимум 20 машин за тик

    companion object {
        private const val STAND_TAG = "mdg_cauldron_display"
        private val INPUT_SLOTS = intArrayOf(0, 1, 2, 9, 10, 11, 18, 19, 20)
        private const val SLOT_PROGRESS = 13
        private const val SLOT_RESULT = 15
        private const val SLOT_FUEL = 22
        private const val INV_SIZE = 27

        private val FILLER: ItemStack = ItemStack(Material.BLACK_STAINED_GLASS_PANE).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            itemMeta = meta
        }
    }

    init {
        chunksDir = File(plugin.dataFolder, "data-storage/ManulDrugs/cauldron-chunks")
        if (!chunksDir.exists()) chunksDir.mkdirs()
        saveDebug = plugin.config.getBoolean("plugin.save-debug", false)

        Bukkit.getPluginManager().registerEvents(this, plugin)

        // КРИТИЧЕСКАЯ ОПТИМИЗАЦИЯ: откладываем загрузку чанков при старте на 5 секунд
        // Это предотвратит блокировку сервера при старте
        Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, Runnable {
            for (world in Bukkit.getWorlds()) {
                for (chunk in world.loadedChunks) {
                    loadChunk(chunk)
                }
            }
        }, 100L) // 5 секунд задержкиы

        startTask()
    }

    private fun startTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            // Оптимизация: обрабатываем машины по частям (батчинг)
            val allMachines = ArrayList(cauldrons.values)
            if (allMachines.isEmpty()) {
                flushDirty()
                return@Runnable
            }
            
            val startIndex = machineProcessingIndex
            val endIndex = minOf(startIndex + MACHINES_PER_TICK, allMachines.size)
            
            for (i in startIndex until endIndex) {
                tick(allMachines[i])
            }
            
            machineProcessingIndex = if (endIndex >= allMachines.size) 0 else endIndex
            flushDirty()
        }, 20L, 20L)
    }

    private data class CauldronRecipe(
        val result: ItemStack,
        val cookTicks: Int,
        val def: RecipeDefinition
    )

    private fun tick(state: DrugCauldronState) {
        // Burn fuel
        if (state.burnRemainingTicks <= 0) {
            val fuel = state.inv[SLOT_FUEL]
            val burn = getBurnTime(fuel)
            if (burn > 0) {
                state.burnRemainingTicks = burn
                state.burnTotalTicks = burn
                fuel!!.amount = fuel.amount - 1
                if (fuel.amount <= 0) {
                    state.inv[SLOT_FUEL] = null
                }
            }
        }

        val recipe = findRecipe(state)
        
        val player = if (state.processingPlayerUUID != null) {
            Bukkit.getPlayer(state.processingPlayerUUID!!)
        } else {
            findPlayerWithOpenInventory(state.location)
        }
        
        
        val working = recipe != null && state.burnRemainingTicks > 0
        if (working) {
            state.cookTotalTicks = recipe!!.cookTicks
            state.cookProgressTicks += 20
            state.burnRemainingTicks -= 20
            
            // Play work sound at interval
            plugin.machineSounds?.let { sounds ->
                val interval = sounds.getWorkInterval("drug-cauldron")
                val intervalTicks = (interval * 20).toInt()
                if (state.cookProgressTicks % intervalTicks < 20) {
                    sounds.playWork("drug-cauldron", state.location)
                }
            }
            
            // Play work particles at interval
            plugin.machineParticles?.let { particles ->
                val particleInterval = particles.getWorkInterval("drug-cauldron")
                val particleIntervalTicks = (particleInterval * 20).toInt()
                if (state.cookProgressTicks % particleIntervalTicks < 20) {
                    particles.playWork("drug-cauldron", state.location)
                }
            }
            
            if (state.cookProgressTicks >= state.cookTotalTicks) {
                performCook(state, recipe)
                state.cookProgressTicks = 0
                // Сбрасываем processingPlayerUUID после завершения процесса, чтобы новый процесс мог начаться с другим игроком
                state.processingPlayerUUID = null
                state.processingPlayerLevel = 0
            }
        } else {
            state.cookProgressTicks = 0
        }
        if (working) {
            applyToxicEffects(state)
        }
        // Update progress for viewers
        syncOpenInventories(state)
        markChunkDirty(state.location)
    }

    private fun findRecipe(state: DrugCauldronState): CauldronRecipe? {
        val ru = isRussian()
        val out = state.inv[SLOT_RESULT]

        val inputsAll = mutableListOf<ItemStack>()
        for (slot in INPUT_SLOTS) {
            val it = state.inv[slot]
            if (it != null && it.type != Material.AIR) {
                inputsAll.add(it)
            }
        }

        val match = recipeMatcher.findMatchingRecipe(RecipeDefinition.StationType.CAULDRON, inputsAll) ?: return null
        
        val player = if (state.processingPlayerUUID != null) {
            Bukkit.getPlayer(state.processingPlayerUUID!!)
        } else {
            findPlayerWithOpenInventory(state.location)
        }
        
        
        // Проверяем лицензию ПЕРЕД любым процессом (только для готовых лекарств, не для реагентов и промежуточных продуктов)
        val outputId = match.def.output.itemId.lowercase()
        
        // Для синего метамфетамина требуется ранг Хайзенберг (уровень 3) для лицензии methamphetamine
        // Даже если это промежуточный продукт, проверяем ранг
        if (outputId.contains("blue_meth")) {
            val level = validateLicenseAndGetLevel(state, "methamphetamine")
            if (level < 3) {
                // Требуется ранг Хайзенберг (уровень 3)
                return null
            }
        }
        
        val playerLevel = if (isIntermediateProduct(outputId)) {
            // Промежуточные продукты не требуют лицензию
            0
        } else {
            val level = validateLicenseAndGetLevel(state, outputId)
            if (level < 0) {
                // Нет валидной лицензии - процесс не может начаться
                return null
            }
            level
        }
        
        val target = recipeMatcher.buildRecipeOutput(match, ru, playerLevel) ?: return null

        if (out == null || (out.isSimilar(target) && out.amount + target.amount <= out.maxStackSize)) {
            val cook = if (match.def.timeSeconds > 0) match.def.timeSeconds * 20 else 200
            return CauldronRecipe(target, cook, match.def)
        }
        return null
    }

    /**
     * Ограничивает качество на основе уровня игрока
     * Уровень 0 (Дилетант): максимум LQ
     * Уровень 1 (Ученик): максимум MQ
     * Уровень 2 (Варщик): максимум HQ
     * Уровень 3 (Эскобар/Хайзенберг): максимум LEGENDARY
     */
    private fun limitQualityByPlayerLevel(quality: Quality, playerLevel: Int): Quality {
        val maxQuality = when (playerLevel) {
            0 -> Quality.LQ      // Дилетант
            1 -> Quality.MQ      // Ученик
            2 -> Quality.HQ      // Варщик
            3 -> Quality.LEGENDARY // Эскобар/Хайзенберг
            else -> Quality.LQ  // По умолчанию
        }
        // Возвращаем минимальное качество между текущим и максимальным для уровня
        return when {
            quality.ordinal <= maxQuality.ordinal -> quality
            else -> maxQuality
        }
    }

    /**
     * Проверяет, является ли предмет промежуточным продуктом (не требует лицензию)
     */
    private fun isIntermediateProduct(itemId: String): Boolean {
        val id = itemId.lowercase().trim()
        // Все реагенты
        if (id.startsWith("reagent_")) return true
        // Промежуточные продукты из котла
        if (id == "coca_paste" || id == "opium_slurry") return true
        // Химические компоненты и ингредиенты (не лекарства)
        if (id == "acetone" || 
            id == "phenethylamine" || 
            id == "cephalosporin" || 
            id == "six_apa" ||
            id == "opium_latex" ||
            id == "gas_canister" ||
            id == "isopropyl_alcohol") return true
        return false
    }

    /**
     * Проверяет лицензию игрока и возвращает уровень.
     * Возвращает -1 если лицензии нет или она невалидна.
     */
    private fun validateLicenseAndGetLevel(state: DrugCauldronState, drugId: String): Int {
        // Используем сохраненный уровень игрока, если процесс уже начат
        if (state.processingPlayerUUID != null) {
            // Дополнительная проверка: убеждаемся что лицензия все еще валидна
            val cartelManager = plugin.cartel ?: return -1
            val playerData = cartelManager.getPlayerData(state.processingPlayerUUID!!)
            val license = playerData.licenses.find { it.drugId == drugId }
            val level = license?.level ?: -1
            if (level < 0) {
                // Лицензия была отозвана - отправляем сообщение
                val player = Bukkit.getPlayer(state.processingPlayerUUID!!)
                if (player != null && player.isOnline) {
                    sendNoLicenseMessage(player)
                }
            }
            return level
        }

        // Ищем игрока с открытым инвентарем для валидации лицензии
        val player = findPlayerWithOpenInventory(state.location) ?: return -1

        val cartelManager = plugin.cartel ?: return -1
        val playerData = cartelManager.getPlayerData(player.uniqueId)
        val license = playerData.licenses.find { it.drugId == drugId }
        val level = license?.level ?: -1

        if (level < 0) {
            // Нет лицензии - отправляем сообщение игроку
            sendNoLicenseMessage(player)
        } else {
            // Сохраняем UUID и уровень игрока только при успешной валидации
            state.processingPlayerUUID = player.uniqueId
            state.processingPlayerLevel = level
        }

        return level
    }
    
    /**
     * Отправляет сообщение игроку об отсутствии лицензии (с кулдауном)
     */
    private fun sendNoLicenseMessage(player: Player) {
        val now = System.currentTimeMillis()
        val lastSent = licenseMessageCooldown[player.uniqueId] ?: 0L
        
        // Проверяем кулдаун
        if (now - lastSent < LICENSE_MESSAGE_COOLDOWN_MS) {
            return // Сообщение уже было отправлено недавно
        }
        
        // Обновляем время последней отправки
        licenseMessageCooldown[player.uniqueId] = now
        
        val msg = plugin.msg("machine.no_license")
        if (msg.isNotEmpty() && msg != "machine.no_license") {
            // Если сообщение содержит перенос строки, отправляем каждую строку отдельно
            if (msg.contains("\n")) {
                val lines = msg.split("\n").filter { it.isNotBlank() }
                for (line in lines) {
                    val cleanLine = line.trim()
                    if (cleanLine.isNotEmpty()) {
                        player.sendMessage(Color.cc(cleanLine))
                    }
                }
            } else {
                player.sendMessage(Color.cc(msg))
            }
        } else {
            // Fallback сообщение
            player.sendMessage(Color.cc("&cХуан Букето все знает, чем вы занимаетесь."))
            player.sendMessage(Color.cc("&7Приобретите разрешение на варку этого вещества у картеля в &e/drugs &7раздел лицензии."))
        }
    }

    private fun performCook(state: DrugCauldronState, recipe: CauldronRecipe) {
        consumeGeneric(state, recipe.def)

        // Используем сохраненный уровень игрока (не пересчитываем динамически)
        val playerLevel = state.processingPlayerLevel
        val ru = isRussian()
        
        // Определяем качество для рецепта
        var quality = when (recipe.def.output.qualityMode) {
            RecipeDefinition.QualityMode.RANDOM_SYNTH -> cropItemFactory.randomQualitySynthetic()
            RecipeDefinition.QualityMode.INHERIT -> {
                // Для INHERIT пытаемся получить качество из входных предметов
                var inheritQ = Quality.MQ
                for (slot in INPUT_SLOTS) {
                    val it = state.inv[slot]
                    if (it != null && it.type != Material.AIR) {
                        val itemId = items.readId(it)?.lowercase()
                        if (itemId != null && recipe.def.inputs.any { it.itemId?.lowercase() == itemId }) {
                            inheritQ = cropItemFactory.getQuality(it)
                            break
                        }
                    }
                }
                inheritQ
            }
            RecipeDefinition.QualityMode.NONE -> Quality.MQ
        }
        
        // Ограничиваем качество на основе уровня игрока
        quality = limitQualityByPlayerLevel(quality, playerLevel)
        
        val recalculatedResult = recipeMatcher.buildRecipeOutput(
            RecipeMatch(recipe.def, quality),
            ru,
            playerLevel
        )
        
        if (recalculatedResult == null) {
            plugin.logger.warning("Не удалось создать результат рецепта ${recipe.def.id} (${recipe.def.output.itemId}) для игрока ${state.processingPlayerUUID}")
            plugin.logger.info("Пробуем создать через items.build как fallback...")
            // Пытаемся создать через items.build как fallback
            val fallbackItem = items.build(recipe.def.output.itemId, recipe.def.output.amount)
            if (fallbackItem != null) {
                plugin.logger.info("Fallback успешно создан для ${recipe.def.output.itemId}")
                val out = state.inv[SLOT_RESULT]
                if (out == null) {
                    state.inv[SLOT_RESULT] = fallbackItem
                } else if (out.isSimilar(fallbackItem)) {
                    out.amount = out.amount + fallbackItem.amount
                } else {
                    plugin.logger.warning("Предмет в слоте результата не совпадает с fallback для ${recipe.def.output.itemId}")
                }
            } else {
                plugin.logger.severe("Не удалось создать даже fallback предмет для рецепта ${recipe.def.id} (${recipe.def.output.itemId})")
            }
            syncOpenInventories(state)
            return
        }
        
        val out = state.inv[SLOT_RESULT]
        if (out == null) {
            state.inv[SLOT_RESULT] = recalculatedResult
        } else {
            out.amount = out.amount + recalculatedResult.amount
        }
        
        // Добавляем опыт игроку за варку рецепта (из конфига)
        val playerUUID = state.processingPlayerUUID
        if (playerUUID != null) {
            val player = Bukkit.getPlayer(playerUUID)
            if (player != null && player.isOnline) {
                val outputItemId = recipe.def.output.itemId
                // Не добавляем опыт за промежуточные продукты
                if (!isIntermediateProduct(outputItemId.lowercase())) {
                    val substance = plugin.substanceIndexV2.byItemId(outputItemId.lowercase())
                    val drugId = substance?.itemId ?: outputItemId.lowercase()
                    val quality = plugin.cropItemFactory?.getQuality(recalculatedResult) ?: me.manulcraft.manuldrugs.v2.crops.Quality.MQ
                    val purity = plugin.cropItemFactory?.getPurity(recalculatedResult)
                    plugin.cartel?.addMachineExperience(
                        player,
                        "drug_cauldron",
                        drugId,
                        quality,
                        purity,
                        isOwnProduct = false
                    )
                }
            }
        }
        
        // Play done sound
        plugin.machineSounds?.playDone("drug-cauldron", state.location)
        
        // Play done particles
        plugin.machineParticles?.playDone("drug-cauldron", state.location)
        
        syncOpenInventories(state)
    }
    
    
    /**
     * Находит игрока с открытым инвентарем этого котла (только для установки уровня при старте).
     */
    private fun findPlayerWithOpenInventory(location: Location): Player? {
        for (player in Bukkit.getOnlinePlayers()) {
            val openInv = player.openInventory.topInventory
            if (openInv != null && openInv.holder is CauldronHolder) {
                val holder = openInv.holder as CauldronHolder
                if (holder.loc == location) {
                    return player
                }
            }
        }
        return null
    }

    private fun getBurnTime(fuel: ItemStack?): Int {
        if (fuel == null) return 0
        
        // Сначала проверяем конкретный материал в конфиге
        val materialName = fuel.type.name
        val configPath = "machines.fuel.$materialName"
        val configValue = plugin.config.getInt(configPath, -1)
        if (configValue > 0) {
            return configValue
        }
        
        // Если не найдено, проверяем паттерны
        val patternsSection = plugin.config.getConfigurationSection("machines.fuel.patterns")
        if (patternsSection != null) {
            for (pattern in patternsSection.getKeys(false)) {
                if (materialName.contains(pattern, ignoreCase = true)) {
                    val patternValue = patternsSection.getInt(pattern, -1)
                    if (patternValue > 0) {
                        return patternValue
                    }
                }
            }
        }
        
        // Fallback на дефолтные значения (если не настроено в конфиге)
        return when (fuel.type) {
            Material.COAL -> 1600
            Material.COAL_BLOCK -> 16000
            Material.LAVA_BUCKET -> 20000
            Material.STICK -> 100
            Material.OAK_PLANKS, Material.SPRUCE_PLANKS, Material.BIRCH_PLANKS,
            Material.JUNGLE_PLANKS, Material.ACACIA_PLANKS, Material.DARK_OAK_PLANKS,
            Material.MANGROVE_PLANKS, Material.CHERRY_PLANKS, Material.CRIMSON_PLANKS,
            Material.WARPED_PLANKS -> 300
            else -> {
                val name = fuel.type.name
                if (name.contains("WOOD", ignoreCase = true) || name.contains("LOG", ignoreCase = true) || name.contains("PLANKS", ignoreCase = true)) 300 else 0
            }
        }
    }

    private fun consumeGeneric(state: DrugCauldronState, def: RecipeDefinition) {
        if (def.inputs.isEmpty()) return

        val needIds = mutableMapOf<String, Int>()
        val needMats = mutableMapOf<Material, Int>()
        for (input in def.inputs) {
            if (input.itemId != null) {
                needIds[input.itemId.lowercase()] = needIds.getOrDefault(input.itemId.lowercase(), 0) + input.amount
            } else if (input.material != null) {
                needMats[input.material] = needMats.getOrDefault(input.material, 0) + input.amount
            }
        }

        for (slot in INPUT_SLOTS) {
            val it = state.inv[slot] ?: continue
            val cid = items.readId(it)?.lowercase()
            when {
                cid != null && needIds.containsKey(cid) -> {
                    val needed = needIds[cid] ?: continue
                    val take = minOf(it.amount, needed)
                    it.amount = it.amount - take
                    val left = needed - take
                    if (left <= 0) {
                        needIds.remove(cid)
                    } else {
                        needIds[cid] = left
                    }
                    if (it.amount <= 0) state.inv[slot] = null
                }
                cid == null && needMats.containsKey(it.type) -> {
                    val material = it.type
                    val needed = needMats[material] ?: continue
                    val take = minOf(it.amount, needed)
                    it.amount = it.amount - take
                    val left = needed - take
                    if (left <= 0) {
                        needMats.remove(material)
                    } else {
                        needMats[material] = left
                    }
                    if (it.amount <= 0) state.inv[slot] = null
                }
            }
            if (needIds.isEmpty() && needMats.isEmpty()) break
        }
    }

    private fun flushDirty() {
        if (dirtyChunks.isEmpty()) return
        // Безопасно копируем ключи, чтобы избежать race condition
        val chunksToSave = dirtyChunks.keys.toList()
        if (chunksToSave.isEmpty()) return
        // Очищаем dirtyChunks перед обработкой
        dirtyChunks.clear()
        for (ck in chunksToSave) {
            val parts = ck.split(";")
            if (parts.size != 3) continue
            val w = Bukkit.getWorld(parts[0]) ?: continue
            val cx = parts[1].toIntOrNull() ?: continue
            val cz = parts[2].toIntOrNull() ?: continue
            if (w.isChunkLoaded(cx, cz)) {
                val chunk = w.getChunkAt(cx, cz)
                saveChunk(chunk)
            } else {
                saveChunk(parts[0], cx, cz, w.uid)
            }
        }
    }

    private fun markChunkDirty(chunk: Chunk) {
        dirtyChunks[chunkKey(chunk)] = true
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

    private fun chunkKey(chunk: Chunk): String {
        return "${chunk.world.name};${chunk.x};${chunk.z}"
    }

    private fun chunkKey(worldName: String, cx: Int, cz: Int): String {
        return "$worldName;$cx;$cz"
    }

    private fun chunkFile(chunk: Chunk): File {
        return File(chunksDir, "${chunk.world.name}_${chunk.x}_${chunk.z}.yml")
    }

    private fun chunkFile(worldName: String, cx: Int, cz: Int): File {
        return File(chunksDir, "${worldName}_${cx}_${cz}.yml")
    }

    private fun saveChunk(chunk: Chunk) {
        saveChunk(chunk.world.name, chunk.x, chunk.z, chunk.world.uid)
    }

    private fun saveChunk(worldName: String, cx: Int, cz: Int, worldUid: java.util.UUID) {
        val ckey = chunkKey(worldName, cx, cz)
        if (!dirtyChunks.containsKey(ckey)) return

        val file = chunkFile(worldName, cx, cz)
        val yaml = YamlConfiguration()

        for ((loc, st) in cauldrons) {
            if (loc.world?.uid != worldUid) continue
            if ((loc.blockX shr 4) != cx || (loc.blockZ shr 4) != cz) continue
            val node = "${loc.blockX},${loc.blockY},${loc.blockZ}"
            yaml.set("$node.cook", st.cookProgressTicks)
            yaml.set("$node.cookTotal", st.cookTotalTicks)
            yaml.set("$node.burn", st.burnRemainingTicks)
            yaml.set("$node.burnTotal", st.burnTotalTicks)
            yaml.set("$node.processingPlayerUUID", st.processingPlayerUUID?.toString())
            yaml.set("$node.processingPlayerLevel", st.processingPlayerLevel)
            for (i in st.inv.indices) {
                if (st.inv[i] != null) {
                    yaml.set("$node.inv.$i", st.inv[i])
                }
            }
        }

        try {
            yaml.save(file)
            if (saveDebug) {
                plugin.logger.info("[CauldronSave] $ckey")
            }
        } catch (ex: IOException) {
            plugin.logger.warning("Failed to save cauldron chunk: ${ex.message}")
        }
        dirtyChunks.remove(ckey)
    }

    private fun loadChunk(chunk: Chunk) {
        loadChunk(chunk.world.name, chunk.x, chunk.z, chunk.world.uid)
    }

    private fun loadChunk(worldName: String, cx: Int, cz: Int, worldUid: java.util.UUID) {
        val file = chunkFile(worldName, cx, cz)
        if (!file.exists()) return
        val yaml = YamlConfiguration.loadConfiguration(file)
        val world = Bukkit.getWorld(worldUid) ?: return
        val standsToEnsure = mutableListOf<Pair<Location, DrugCauldronState>>()
        for (node in yaml.getKeys(false)) {
            val coords = node.split(",")
            if (coords.size != 3) continue
            val x = coords[0].toIntOrNull() ?: continue
            val y = coords[1].toIntOrNull() ?: continue
            val z = coords[2].toIntOrNull() ?: continue
            val loc = Location(world, x.toDouble(), y.toDouble(), z.toDouble())
            val mt = loc.block.type
            if (mt != Material.BARRIER) continue

            val st = DrugCauldronState(loc)
            // Не восстанавливаем процесс после перезагрузки (спецификация требует отмены)
            st.cookProgressTicks = 0 // yaml.getInt("$node.cook", 0)
            st.cookTotalTicks = 0 // yaml.getInt("$node.cookTotal", 0)
            st.burnRemainingTicks = yaml.getInt("$node.burn", 0)
            st.burnTotalTicks = yaml.getInt("$node.burnTotal", 0)
            // Не восстанавливаем информацию о игроке после перезагрузки (процессы отменены)
            st.processingPlayerUUID = null // Очищаем информацию о игроке
            st.processingPlayerLevel = 0 // Сбрасываем уровень

            val invSec = yaml.getConfigurationSection("$node.inv")
            if (invSec != null) {
                for (key in invSec.getKeys(false)) {
                    val idx = key.toIntOrNull() ?: continue
                    if (idx in 0 until st.inv.size) {
                        st.inv[idx] = yaml.getItemStack("$node.inv.$key")
                    }
                }
            }

            cauldrons[loc] = st
            // Сохраняем для вызова на главном потоке
            standsToEnsure.add(Pair(loc, st))
        }
        // Вызываем ensureStand на главном потоке, так как он использует getNearbyEntities
        if (standsToEnsure.isNotEmpty()) {
            Bukkit.getScheduler().runTask(plugin, Runnable {
                for ((loc, st) in standsToEnsure) {
                    ensureStand(loc, st)
                }
            })
        }
    }

    fun open(player: Player, block: Block) {
        val loc = block.location
        var st = cauldrons[loc]
        if (st == null) {
            val world = loc.world ?: return
            val cx = loc.blockX shr 4
            val cz = loc.blockZ shr 4
            if (world.isChunkLoaded(cx, cz)) {
                loadChunk(world.getChunkAt(cx, cz))
            } else {
                loadChunk(world.name, cx, cz, world.uid)
            }
            st = cauldrons[loc]
        }
        if (st == null) {
            st = DrugCauldronState(loc)
            cauldrons[loc] = st
        }

        val inv = Bukkit.createInventory(CauldronHolder(loc), INV_SIZE, getRawMessage("drug-cauldron-title"))
        for (i in st.inv.indices) {
            inv.setItem(i, st.inv[i])
        }
        fillBackground(inv)
        updateProgressItem(inv, st)
        player.openInventory(inv)
        // Обновляем кэш открытых инвентарей
        openInventoriesCache.getOrPut(loc) { mutableSetOf() }.add(player.uniqueId)
    }

    private fun fillBackground(inv: Inventory) {
        for (i in 0 until INV_SIZE) {
            if (isInputSlot(i) || i == SLOT_RESULT || i == SLOT_FUEL || i == SLOT_PROGRESS) {
                continue
            }
            if (inv.getItem(i) == null) {
                inv.setItem(i, FILLER.clone())
            }
        }
    }

    private fun updateProgressItem(inv: Inventory, st: DrugCauldronState) {
        val item = ItemStack(Material.LEATHER_CHESTPLATE)
        val meta = item.itemMeta ?: return
        val progress = if (st.cookTotalTicks > 0) {
            (100.0 * st.cookProgressTicks / st.cookTotalTicks).toInt()
        } else {
            0
        }
        val bar = buildProgressBar(15, if (st.cookTotalTicks > 0) st.cookProgressTicks.toDouble() / st.cookTotalTicks else 0.0)
        val burnSec = maxOf(0, st.burnRemainingTicks / 20)
        val lore = mutableListOf<String>()
        lore.add("$bar $progress%")
        lore.add(" ")
        lore.add("§7Топливо: §e${burnSec}с")
        lore.add("  ")
        lore.add("§aИспользуйте ванильное топливо")
        lore.add("§7Например: уголь, стержень блейза и т.д.")
        meta.lore = lore
        meta.addItemFlags(
            org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES,
            org.bukkit.inventory.ItemFlag.HIDE_DYE,
            org.bukkit.inventory.ItemFlag.HIDE_UNBREAKABLE
        )
        meta.setDisplayName(" ")

        if (meta is org.bukkit.inventory.meta.Damageable) {
            val maxDmg = item.type.maxDurability.toInt()
            val scaled = ((1.0 - (progress / 100.0)) * maxDmg).toInt().coerceIn(0, maxDmg)
            meta.damage = scaled
        }

        if (meta is LeatherArmorMeta) {
            val hasFuel = st.burnRemainingTicks > 0 || st.inv[SLOT_FUEL] != null
            val hasRecipe = findRecipe(st) != null
            val working = st.cookProgressTicks > 0 && hasRecipe
            val color = when {
                !hasFuel || !hasRecipe -> org.bukkit.Color.fromRGB(200, 0, 0) // red
                hasFuel && !working -> org.bukkit.Color.fromRGB(255, 200, 0) // yellow
                else -> org.bukkit.Color.fromRGB(0, 200, 0) // green
            }
            meta.setColor(color)
        }

        item.itemMeta = meta
        inv.setItem(SLOT_PROGRESS, item)
        fillBackground(inv)
    }

    private fun syncOpenInventories(st: DrugCauldronState) {
        // Оптимизация: используем кэш вместо сканирования всех игроков
        val cachedPlayers = openInventoriesCache[st.location] ?: return
        for (uuid in cachedPlayers) {
            val p = Bukkit.getPlayer(uuid) ?: continue
            if (!p.isOnline) continue
            val inv = p.openInventory.topInventory ?: continue
            val holder = inv.holder as? CauldronHolder ?: continue
            if (holder.loc == st.location) {
                for (i in st.inv.indices) {
                    inv.setItem(i, st.inv[i])
                }
                fillBackground(inv)
                updateProgressItem(inv, st)
            }
        }
    }

    @EventHandler
    fun onChunkLoad(event: ChunkLoadEvent) {
        val chunk = event.chunk
        loadChunk(chunk.world.name, chunk.x, chunk.z, chunk.world.uid)
    }

    @EventHandler
    fun onChunkUnload(event: ChunkUnloadEvent) {
        val cx = event.chunk.x
        val cz = event.chunk.z
        val worldUid = event.world.uid

        // Оптимизация: прямой доступ вместо filter
        val toCancel = ArrayList<DrugCauldronState>()
        for (cauldron in cauldrons.values) {
            if (cauldron.cookProgressTicks > 0 &&
                cauldron.location.world?.uid == worldUid &&
                (cauldron.location.blockX shr 4) == cx &&
                (cauldron.location.blockZ shr 4) == cz) {
                toCancel.add(cauldron)
            }
        }
        toCancel.forEach { state ->
            state.cookProgressTicks = 0
            state.cookTotalTicks = 0
            state.processingPlayerUUID = null
            state.processingPlayerLevel = 0
            markChunkDirty(state.location)
        }
        // Сохранение делаем асинхронно
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            saveChunk(event.world.name, cx, cz, worldUid)
        })
    }

    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        // Отменяем обработку при выходе игрока (fail-closed)
        val toCancel = cauldrons.values.filter { it.processingPlayerUUID == event.player.uniqueId && it.cookProgressTicks > 0 }
        toCancel.forEach { state ->
            state.cookProgressTicks = 0
            state.cookTotalTicks = 0
            state.processingPlayerUUID = null
            state.processingPlayerLevel = 0
            markChunkDirty(state.location)
        }
        // Очищаем кэш открытых инвентарей для этого игрока
        val playerUuid = event.player.uniqueId
        openInventoriesCache.values.forEach { it.remove(playerUuid) }
        openInventoriesCache.entries.removeIf { it.value.isEmpty() }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val inHand = event.itemInHand
        val typeId = items.readId(inHand)?.lowercase()
        if (typeId != "drug_cauldron") return

        val b = event.block
        val baseLoc = b.location.clone()
        
        // Нормализуем локацию для проверки
        baseLoc.yaw = 0f
        baseLoc.pitch = 0f
        
        // ПЕРВАЯ ПРОВЕРКА: Проверяем, не существует ли уже ЛЮБОЙ механизм на этой локации
        // или не пытаемся ли мы поставить НА механизм
        val blockAgainst = event.blockAgainst
        val blockAgainstLoc = if (blockAgainst != null) {
            val loc = blockAgainst.location.clone()
            loc.yaw = 0f
            loc.pitch = 0f
            loc
        } else null
        
        if (plugin.isMachineLocation(baseLoc) || (blockAgainstLoc != null && plugin.isMachineLocation(blockAgainstLoc)) || (blockAgainst != null && blockAgainst.type == Material.BARRIER)) {
            event.isCancelled = true
            val msg = plugin.messages.get("machinePlacementDeniedOnMachine")
            if (msg.isNotEmpty()) {
                event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(msg))
            }
            return
        }

        // Проверяем, не существует ли уже механизм на этой локации (тот же тип)
        if (cauldrons.containsKey(baseLoc)) {
            event.isCancelled = true
            return
        }
        
        // Проверка прав на размещение в регионе WorldGuard
        val targetLocation = b.location
        if (plugin.regionProtection?.canPlaceMachine(event.player, targetLocation) == false) {
            sendBuildMessage(event.player, "place")
            event.isCancelled = true
            return
        }
        
        // Запрещаем размещение на существующем механизме (BARRIER блок)
        val replacedState = event.blockReplacedState
        if (replacedState != null && replacedState.type == Material.BARRIER) {
            event.isCancelled = true
            return
        }
        
        // Также проверяем, является ли сам блок BARRIER
        if (b.type == Material.BARRIER) {
            // Проверяем все механизмы на этой локации
            val clickedLoc = baseLoc.clone()
            
            // Проверяем drug cauldron
            if (cauldrons.containsKey(clickedLoc)) {
                event.isCancelled = true
                return
            }
            
            // Проверяем другие механизмы через plugin (та же логика что в onInteract)
            plugin.growboxManager?.let { manager ->
                try {
                    val field = manager.javaClass.getDeclaredField("growboxes")
                    field.isAccessible = true
                    val growboxes = field.get(manager) as? Map<*, *>
                    if (growboxes?.containsKey(clickedLoc) == true) {
                        event.isCancelled = true
                        return
                    }
                } catch (e: Exception) {
                    // Ignore
                }
            }
            
            // Mixing station
            try {
                val mixingStationManagerField = plugin.javaClass.getDeclaredField("mixingStationManager")
                mixingStationManagerField.isAccessible = true
                val mixingStationManager = mixingStationManagerField.get(plugin)
                if (mixingStationManager != null) {
                    val stationsField = mixingStationManager.javaClass.getDeclaredField("stations")
                    stationsField.isAccessible = true
                    val stations = stationsField.get(mixingStationManager) as? Map<*, *>
                    if (stations?.containsKey(clickedLoc) == true) {
                        event.isCancelled = true
                        return
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
            
            // Lab furnace
            try {
                val labFurnaceManagerField = plugin.javaClass.getDeclaredField("labFurnaceManager")
                labFurnaceManagerField.isAccessible = true
                val labFurnaceManager = labFurnaceManagerField.get(plugin)
                if (labFurnaceManager != null) {
                    val furnacesField = labFurnaceManager.javaClass.getDeclaredField("furnaces")
                    furnacesField.isAccessible = true
                    val furnaces = furnacesField.get(labFurnaceManager) as? Map<*, *>
                    if (furnaces?.containsKey(clickedLoc) == true) {
                        event.isCancelled = true
                        return
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
            
            // Laboratory
            try {
                val laboratoryManagerField = plugin.javaClass.getDeclaredField("laboratoryManager")
                laboratoryManagerField.isAccessible = true
                val laboratoryManager = laboratoryManagerField.get(plugin)
                if (laboratoryManager != null) {
                    val labsField = laboratoryManager.javaClass.getDeclaredField("labs")
                    labsField.isAccessible = true
                    val labs = labsField.get(laboratoryManager) as? Map<*, *>
                    if (labs?.containsKey(clickedLoc) == true) {
                        event.isCancelled = true
                        return
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
            
            // Crystal synthesizer
            try {
                val crystalSynthesizerManagerField = plugin.javaClass.getDeclaredField("crystalSynthesizerManager")
                crystalSynthesizerManagerField.isAccessible = true
                val crystalSynthesizerManager = crystalSynthesizerManagerField.get(plugin)
                if (crystalSynthesizerManager != null) {
                    val synthsField = crystalSynthesizerManager.javaClass.getDeclaredField("synths")
                    synthsField.isAccessible = true
                    val synths = synthsField.get(crystalSynthesizerManager) as? Map<*, *>
                    if (synths?.containsKey(clickedLoc) == true) {
                        event.isCancelled = true
                        return
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
            
            // Dryer
            try {
                val dryerManagerField = plugin.javaClass.getDeclaredField("dryerManager")
                dryerManagerField.isAccessible = true
                val dryerManager = dryerManagerField.get(plugin)
                if (dryerManager != null) {
                    val dryersField = dryerManager.javaClass.getDeclaredField("dryers")
                    dryersField.isAccessible = true
                    val dryers = dryersField.get(dryerManager) as? Map<*, *>
                    if (dryers?.containsKey(clickedLoc) == true) {
                        event.isCancelled = true
                        return
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
            
            // Brick press
            try {
                val brickPressManagerField = plugin.javaClass.getDeclaredField("brickPressManager")
                brickPressManagerField.isAccessible = true
                val brickPressManager = brickPressManagerField.get(plugin)
                if (brickPressManager != null) {
                    val getPressMethod = brickPressManager.javaClass.getMethod("getPress", org.bukkit.Location::class.java)
                    val pressData = getPressMethod.invoke(brickPressManager, clickedLoc)
                    if (pressData != null) {
                        event.isCancelled = true
                        return
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
            
            // Если блок BARRIER, но не нашли механизм - все равно блокируем
            event.isCancelled = true
            return
        }
        

        // Отменяем событие СРАЗУ, чтобы Bukkit не снимал предмет автоматически
        event.isCancelled = true

        val st = DrugCauldronState(baseLoc)
        cauldrons[baseLoc] = st

        val displayLoc = baseLoc.clone()
        displayLoc.yaw = event.player.location.yaw
        // Удаляем все существующие манекены перед созданием нового
        DisplayStandUtils.removeAllDisplayStands(displayLoc, STAND_TAG)
        spawnStand(displayLoc, st)

        markChunkDirty(baseLoc)
        val worldObj = baseLoc.world ?: return
        val cx = baseLoc.blockX shr 4
        val cz = baseLoc.blockZ shr 4
        if (worldObj.isChunkLoaded(cx, cz)) {
            saveChunk(worldObj.getChunkAt(cx, cz))
        } else {
            saveChunk(worldObj.name, cx, cz, worldObj.uid)
        }
        
        // Устанавливаем BARRIER блок вручную через планировщик (после обработки события)
        Bukkit.getScheduler().runTask(plugin, Runnable {
            b.type = Material.BARRIER
        })
        // Убираем предмет из инвентаря вручную через планировщик (чтобы избежать двойного снятия)
        if (event.player.gameMode != org.bukkit.GameMode.CREATIVE) {
            val itemType = inHand.type
            val itemIdToCheck = typeId // Сохраняем ID для проверки
            val expectedAmount = inHand.amount // Ожидаемое количество после отмены события
            Bukkit.getScheduler().runTask(plugin, Runnable {
                val itemInHand = event.player.inventory.itemInMainHand
                if (itemInHand != null && itemInHand.type == itemType) {
                    val currentId = items.readId(itemInHand)?.lowercase()
                    if (currentId == itemIdToCheck) {
                        // Проверяем, что количество соответствует ожидаемому (предмет не был удален Bukkit)
                        // Если событие отменено с HIGHEST приоритетом, Bukkit не должен удалять предмет,
                        // поэтому количество должно быть равно expectedAmount
                        if (itemInHand.amount == expectedAmount) {
                            // Удаляем только один предмет (как обычный блок в Minecraft)
                            if (itemInHand.amount > 1) {
                                itemInHand.amount = itemInHand.amount - 1
                            } else {
                                event.player.inventory.setItemInMainHand(null)
                            }
                        }
                    }
                }
            })
        }
    }

    @EventHandler
    fun onBlockBreak(event: BlockBreakEvent) {
        val b = event.block
        if (b.type == Material.BARRIER) {
            val loc = b.location
            val st = cauldrons[loc]
            if (st != null) {
                // Блокируем ломание BARRIER блока - механизм должен ломаться через ArmorStand
                event.isCancelled = true
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    fun onInteract(event: PlayerInteractEvent) {
        // Обработка размещения механизма при ПКМ по блоку
        if (event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            val player = event.player
            val itemInMainHand = player.inventory.itemInMainHand
            val itemInOffHand = player.inventory.itemInOffHand
            val typeIdMain = items.readId(itemInMainHand)?.lowercase()
            val typeIdOff = items.readId(itemInOffHand)?.lowercase()
            val typeId = typeIdMain ?: typeIdOff
            
            // Проверяем, есть ли механизм в руке или второстепенной руке
            val hasMachineInHand = typeIdMain in listOf("drug_cauldron", "laboratory", "crystal_synthesizer", "mixing_station", "growbox", "lab_furnace", "brick_press", "hashish_press", "drying_table", "dryer") ||
                                   typeIdOff in listOf("drug_cauldron", "laboratory", "crystal_synthesizer", "mixing_station", "growbox", "lab_furnace", "brick_press", "hashish_press", "drying_table", "dryer")
            
            // Если в руке есть механизм и кликнули по BARRIER блоку - открываем GUI, даже если зажат Shift
            if (hasMachineInHand) {
                val clicked = event.clickedBlock ?: return
                if (clicked.type == Material.BARRIER) {
                    val clickedLoc = clicked.location.clone().apply {
                        yaw = 0f
                        pitch = 0f
                    }
                    
                    // Проверяем drug cauldron
                    if (cauldrons.containsKey(clickedLoc)) {
                        open(player, clicked)
                        event.isCancelled = true
                        return
                    }
                    
                    // Проверяем другие механизмы через plugin
                    if (plugin.isMachineLocation(clickedLoc)) {
                        // Пытаемся открыть GUI других механизмов
                        try {
                            // Laboratory
                            try {
                                val laboratoryManagerField = plugin.javaClass.getDeclaredField("laboratoryManager")
                                laboratoryManagerField.isAccessible = true
                                val laboratoryManager = laboratoryManagerField.get(plugin)
                                if (laboratoryManager != null) {
                                    val labsField = laboratoryManager.javaClass.getDeclaredField("labs")
                                    labsField.isAccessible = true
                                    val labs = labsField.get(laboratoryManager) as? Map<*, *>
                                    if (labs?.containsKey(clickedLoc) == true) {
                                        val openMethod = laboratoryManager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(laboratoryManager, player, clicked)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            } catch (e: Exception) { /* Ignore */ }
                            
                            // Lab furnace
                            try {
                                val labFurnaceManagerField = plugin.javaClass.getDeclaredField("labFurnaceManager")
                                labFurnaceManagerField.isAccessible = true
                                val labFurnaceManager = labFurnaceManagerField.get(plugin)
                                if (labFurnaceManager != null) {
                                    val furnacesField = labFurnaceManager.javaClass.getDeclaredField("furnaces")
                                    furnacesField.isAccessible = true
                                    val furnaces = furnacesField.get(labFurnaceManager) as? Map<*, *>
                                    if (furnaces?.containsKey(clickedLoc) == true) {
                                        val openMethod = labFurnaceManager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(labFurnaceManager, player, clicked)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            } catch (e: Exception) { /* Ignore */ }

                            // Crystal synthesizer
                            try {
                                val crystalSynthesizerManagerField = plugin.javaClass.getDeclaredField("crystalSynthesizerManager")
                                crystalSynthesizerManagerField.isAccessible = true
                                val crystalSynthesizerManager = crystalSynthesizerManagerField.get(plugin)
                                if (crystalSynthesizerManager != null) {
                                    val synthsField = crystalSynthesizerManager.javaClass.getDeclaredField("synths")
                                    synthsField.isAccessible = true
                                    val synths = synthsField.get(crystalSynthesizerManager) as? Map<*, *>
                                    if (synths?.containsKey(clickedLoc) == true) {
                                        val openMethod = crystalSynthesizerManager.javaClass.getDeclaredMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.Location::class.java)
                                        openMethod.isAccessible = true
                                        openMethod.invoke(crystalSynthesizerManager, player, clickedLoc)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            } catch (e: Exception) { /* Ignore */ }
                            
                        // Mixing station
                        plugin.mixingStationManager?.let { manager ->
                            try {
                                val stationsField = manager.javaClass.getDeclaredField("stations")
                                stationsField.isAccessible = true
                                val stations = stationsField.get(manager) as? Map<*, *>
                                if (stations?.containsKey(clickedLoc) == true) {
                                    val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                    openMethod.invoke(manager, player, clicked)
                                    event.isCancelled = true
                                    return
                                }
                            } catch (e: Exception) { /* Ignore */ }
                        }

                        // Growbox
                        plugin.growboxManager?.let { manager ->
                            try {
                                val field = manager.javaClass.getDeclaredField("growboxes")
                                field.isAccessible = true
                                val growboxes = field.get(manager) as? Map<*, *>
                                if (growboxes?.containsKey(clickedLoc) == true) {
                                    val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                    openMethod.invoke(manager, player, clicked)
                                    event.isCancelled = true
                                    return
                                }
                            } catch (e: Exception) { /* Ignore */ }
                        }

                            // Growbox
                            plugin.growboxManager?.let { manager ->
                                try {
                                    val field = manager.javaClass.getDeclaredField("growboxes")
                                    field.isAccessible = true
                                    val growboxes = field.get(manager) as? Map<*, *>
                                    if (growboxes?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(manager, player, clicked)
                                        event.isCancelled = true
                                        return
                                    }
                                } catch (e: Exception) { /* Ignore */ }
                            }

                            // Dryer
                            try {
                                val dryerManagerField = plugin.javaClass.getDeclaredField("dryerManager")
                                dryerManagerField.isAccessible = true
                                val dryerManager = dryerManagerField.get(plugin)
                                if (dryerManager != null) {
                                    val dryersField = dryerManager.javaClass.getDeclaredField("dryers")
                                    dryersField.isAccessible = true
                                    val dryers = dryersField.get(dryerManager) as? Map<*, *>
                                    if (dryers?.containsKey(clickedLoc) == true) {
                                        val openMethod = dryerManager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(dryerManager, player, clicked)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            } catch (e: Exception) { /* Ignore */ }

                            // Drying table
                            try {
                                val dryingTableManagerField = plugin.javaClass.getDeclaredField("dryingTableManager")
                                dryingTableManagerField.isAccessible = true
                                val dryingTableManager = dryingTableManagerField.get(plugin)
                                if (dryingTableManager != null) {
                                    val tablesField = dryingTableManager.javaClass.getDeclaredField("tables")
                                    tablesField.isAccessible = true
                                    val tables = tablesField.get(dryingTableManager) as? Map<*, *>
                                    if (tables?.containsKey(clickedLoc) == true) {
                                        val dryingTable = tables[clickedLoc]
                                        if (dryingTable != null) {
                                            val dryingTableGuiClass = Class.forName("me.manulcraft.manuldrugs.v2.crops.growbox.DryingTableGui")
                                            val guiConstructor = dryingTableGuiClass.getConstructor(
                                                ManulDrugsPlugin::class.java,
                                                ItemRegistry::class.java,
                                                org.bukkit.entity.Player::class.java,
                                                dryingTable.javaClass,
                                                dryingTableManager.javaClass,
                                                plugin.cropItemFactory!!.javaClass
                                            )
                                            val gui = guiConstructor.newInstance(
                                                plugin,
                                                items,
                                                player,
                                                dryingTable,
                                                dryingTableManager,
                                                plugin.cropItemFactory
                                            )
                                            val openMethod = dryingTableGuiClass.getMethod("open")
                                            openMethod.invoke(gui)
                                            event.isCancelled = true
                                            return
                                        }
                                    }
                                }
                            } catch (e: Exception) { /* Ignore */ }
                            
                            // Hashish press
                            try {
                                val hashishPressManagerField = plugin.javaClass.getDeclaredField("hashishPressManager")
                                hashishPressManagerField.isAccessible = true
                                val hashishPressManager = hashishPressManagerField.get(plugin)
                                if (hashishPressManager != null) {
                                    val pressesField = hashishPressManager.javaClass.getDeclaredField("presses")
                                    pressesField.isAccessible = true
                                    val presses = pressesField.get(hashishPressManager) as? Map<*, *>
                                    if (presses?.containsKey(clickedLoc) == true) {
                                        val pressData = presses[clickedLoc]
                                        if (pressData != null) {
                                            val hashishPressListenerField = plugin.javaClass.getDeclaredField("hashishPressListener")
                                            hashishPressListenerField.isAccessible = true
                                            val hashishPressListener = hashishPressListenerField.get(plugin)
                                            if (hashishPressListener != null) {
                                                val handleOpenMethod = hashishPressListener.javaClass.getDeclaredMethod("handleOpenHashishPress", org.bukkit.entity.Player::class.java, pressData.javaClass)
                                                handleOpenMethod.isAccessible = true
                                                handleOpenMethod.invoke(hashishPressListener, player, pressData)
                                                event.isCancelled = true
                                                return
                                            }
                                        }
                                    }
                                }
                            } catch (e: Exception) { /* Ignore */ }
                        } catch (e: Exception) { /* Ignore */ }
                    }
                    // Если это BARRIER блок, но мы не нашли механизм или GUI — всё равно блокируем размещение «на него»
                    event.isCancelled = true
                    return
                }
            }
            
            if (typeId == "drug_cauldron") {
                val clicked = event.clickedBlock ?: return
                val face = event.blockFace
                val targetBlock = clicked.getRelative(face)
                
                val baseLoc = targetBlock.location.clone()
                baseLoc.yaw = 0f
                baseLoc.pitch = 0f
                
                // ПЕРВАЯ ПРОВЕРКА: Проверяем, не существует ли уже ЛЮБОЙ механизм на этой локации
                if (plugin.isMachineLocation(baseLoc)) {
                    event.isCancelled = true
                    val msg = getMessage("machinePlacementDeniedOnMachine")
                    if (msg.isNotEmpty() && !msg.contains("missing message key")) {
                        event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(msg))
                    }
                    return
                }
                
                // Проверка кулдауна на размещение механизмов
                val cooldownManager = plugin.machinePlacementCooldownManager
                if (cooldownManager != null && !cooldownManager.canPlace(event.player)) {
                    if (cooldownManager.canSendMessage(event.player)) {
                        val remaining = cooldownManager.getRemainingCooldown(event.player)
                        event.player.sendMessage("${org.bukkit.ChatColor.RED}Подождите ${remaining} секунд перед размещением следующего механизма")
                    }
                    event.isCancelled = true
                    return
                }
                
                // Проверка прав на размещение в регионе WorldGuard
                val targetLocation = clicked.getRelative(face).location
                if (plugin.regionProtection?.canPlaceMachine(event.player, targetLocation) == false) {
                    sendBuildMessage(event.player, "place")
                    event.isCancelled = true
                    return
                }
                
                // Запрещаем размещение на существующем механизме (BARRIER блок) - открываем GUI
                if (targetBlock.type == Material.BARRIER) {
                    val clickedLoc = targetBlock.location.clone().apply {
                        yaw = 0f
                        pitch = 0f
                    }
                    
                    // Проверяем drug cauldron
                    if (cauldrons.containsKey(clickedLoc)) {
                        open(event.player, targetBlock)
                        event.isCancelled = true
                        return
                    }
                    
                    // Проверяем другие механизмы через plugin (аналогично MixingStationManager)
                    plugin.growboxManager?.let { manager ->
                        try {
                            val field = manager.javaClass.getDeclaredField("growboxes")
                            field.isAccessible = true
                            val growboxes = field.get(manager) as? Map<*, *>
                            if (growboxes?.containsKey(clickedLoc) == true) {
                                val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                openMethod.invoke(manager, event.player, targetBlock)
                                event.isCancelled = true
                                return
                            }
                        } catch (e: Exception) {
                            // Ignore
                        }
                    }
                    
                    // Mixing station
                    try {
                        val mixingStationManagerField = plugin.javaClass.getDeclaredField("mixingStationManager")
                        mixingStationManagerField.isAccessible = true
                        val mixingStationManager = mixingStationManagerField.get(plugin)
                        if (mixingStationManager != null) {
                            val stationsField = mixingStationManager.javaClass.getDeclaredField("stations")
                            stationsField.isAccessible = true
                            val stations = stationsField.get(mixingStationManager) as? Map<*, *>
                            if (stations?.containsKey(clickedLoc) == true) {
                                val openMethod = mixingStationManager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                openMethod.invoke(mixingStationManager, event.player, targetBlock)
                                event.isCancelled = true
                                return
                            }
                        }
                    } catch (e: Exception) {
                        // Ignore
                    }
                    
                    // Lab furnace
                    try {
                        val labFurnaceManagerField = plugin.javaClass.getDeclaredField("labFurnaceManager")
                        labFurnaceManagerField.isAccessible = true
                        val labFurnaceManager = labFurnaceManagerField.get(plugin)
                        if (labFurnaceManager != null) {
                            val furnacesField = labFurnaceManager.javaClass.getDeclaredField("furnaces")
                            furnacesField.isAccessible = true
                            val furnaces = furnacesField.get(labFurnaceManager) as? Map<*, *>
                            if (furnaces?.containsKey(clickedLoc) == true) {
                                val openMethod = labFurnaceManager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                openMethod.invoke(labFurnaceManager, event.player, targetBlock)
                                event.isCancelled = true
                                return
                            }
                        }
                    } catch (e: Exception) {
                        // Ignore
                    }
                    
                    // Laboratory
                    try {
                        val laboratoryManagerField = plugin.javaClass.getDeclaredField("laboratoryManager")
                        laboratoryManagerField.isAccessible = true
                        val laboratoryManager = laboratoryManagerField.get(plugin)
                        if (laboratoryManager != null) {
                            val labsField = laboratoryManager.javaClass.getDeclaredField("labs")
                            labsField.isAccessible = true
                            val labs = labsField.get(laboratoryManager) as? Map<*, *>
                            if (labs?.containsKey(clickedLoc) == true) {
                                val openMethod = laboratoryManager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                openMethod.invoke(laboratoryManager, event.player, targetBlock)
                                event.isCancelled = true
                                return
                            }
                        }
                    } catch (e: Exception) {
                        // Ignore
                    }
                    
                    // Crystal synthesizer
                    try {
                        val crystalSynthesizerManagerField = plugin.javaClass.getDeclaredField("crystalSynthesizerManager")
                        crystalSynthesizerManagerField.isAccessible = true
                        val crystalSynthesizerManager = crystalSynthesizerManagerField.get(plugin)
                        if (crystalSynthesizerManager != null) {
                            val synthsField = crystalSynthesizerManager.javaClass.getDeclaredField("synths")
                            synthsField.isAccessible = true
                            val synths = synthsField.get(crystalSynthesizerManager) as? Map<*, *>
                            if (synths?.containsKey(clickedLoc) == true) {
                                val openMethod = crystalSynthesizerManager.javaClass.getDeclaredMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.Location::class.java)
                                openMethod.isAccessible = true
                                openMethod.invoke(crystalSynthesizerManager, event.player, clickedLoc)
                                event.isCancelled = true
                                return
                            }
                        }
                    } catch (e: Exception) {
                        // Ignore
                    }
                    
                    // Dryer
                    try {
                        val dryerManagerField = plugin.javaClass.getDeclaredField("dryerManager")
                        dryerManagerField.isAccessible = true
                        val dryerManager = dryerManagerField.get(plugin)
                        if (dryerManager != null) {
                            val dryersField = dryerManager.javaClass.getDeclaredField("dryers")
                            dryersField.isAccessible = true
                            val dryers = dryersField.get(dryerManager) as? Map<*, *>
                            if (dryers?.containsKey(clickedLoc) == true) {
                                val openMethod = dryerManager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                openMethod.invoke(dryerManager, event.player, targetBlock)
                                event.isCancelled = true
                                return
                            }
                        }
                    } catch (e: Exception) {
                        // Ignore
                    }
                    
                    // Brick press
                    try {
                        val brickPressManagerField = plugin.javaClass.getDeclaredField("brickPressManager")
                        brickPressManagerField.isAccessible = true
                        val brickPressManager = brickPressManagerField.get(plugin)
                        if (brickPressManager != null) {
                            val getPressMethod = brickPressManager.javaClass.getMethod("getPress", org.bukkit.Location::class.java)
                            val pressData = getPressMethod.invoke(brickPressManager, clickedLoc)
                            if (pressData != null) {
                                val brickPressListenerField = plugin.javaClass.getDeclaredField("brickPressListener")
                                brickPressListenerField.isAccessible = true
                                val brickPressListener = brickPressListenerField.get(plugin)
                                if (brickPressListener != null) {
                                    val handleOpenMethod = brickPressListener.javaClass.getDeclaredMethod("handleOpenBrickPress", org.bukkit.entity.Player::class.java, pressData.javaClass)
                                    handleOpenMethod.isAccessible = true
                                    handleOpenMethod.invoke(brickPressListener, event.player, pressData)
                                    event.isCancelled = true
                                    return
                                }
                            }
                        }
                    } catch (e: Exception) {
                        // Ignore
                    }
                    
                    // Если не нашли механизм - просто блокируем размещение
                    event.isCancelled = true
                    return
                }
                
                // Проверяем, что целевой блок - воздух или заменяемый блок
                if (targetBlock.type != Material.AIR && !targetBlock.type.isSolid) {
                    return
                }
                
                // Защита от дюпа: проверяем, что механизм уже не существует в этом месте
                if (cauldrons.containsKey(baseLoc)) {
                    event.isCancelled = true
                    return
                }
                
                
                event.isCancelled = true
                
                // Устанавливаем кулдаун после успешного размещения
                cooldownManager?.setCooldown(event.player)
                
                val st = DrugCauldronState(baseLoc)
                cauldrons[baseLoc] = st
                
                val displayLoc = baseLoc.clone()
                displayLoc.yaw = event.player.location.yaw
                DisplayStandUtils.removeAllDisplayStands(displayLoc, STAND_TAG)
                spawnStand(displayLoc, st)
                
                markChunkDirty(baseLoc)
                val worldForSave = baseLoc.world ?: return
                val cx = baseLoc.blockX shr 4
                val cz = baseLoc.blockZ shr 4
                if (worldForSave.isChunkLoaded(cx, cz)) {
                    saveChunk(worldForSave.getChunkAt(cx, cz))
                } else {
                    saveChunk(worldForSave.name, cx, cz, worldForSave.uid)
                }
                
                Bukkit.getScheduler().runTask(plugin, Runnable {
                    targetBlock.type = Material.BARRIER
                })
                
                if (event.player.gameMode != org.bukkit.GameMode.CREATIVE) {
                    val itemType = itemInMainHand?.type
                    val itemIdToCheck = typeId
                    val expectedAmount = itemInMainHand?.amount ?: 0
                    Bukkit.getScheduler().runTask(plugin, Runnable {
                        val item = event.player.inventory.itemInMainHand
                        if (item != null && item.type == itemType) {
                            val currentId = items.readId(item)?.lowercase()
                            if (currentId == itemIdToCheck && item.amount == expectedAmount) {
                                if (item.amount > 1) {
                                    item.amount = item.amount - 1
                                } else {
                                    event.player.inventory.setItemInMainHand(null)
                                }
                            }
                        }
                    })
                }
                return
            }
        }
        
        // Обработка взаимодействия с размещенным механизмом
        val clicked = event.clickedBlock ?: return
        if (clicked.type != Material.BARRIER) return
        val loc = clicked.location
        val st = cauldrons[loc] ?: return

        if (event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            event.isCancelled = true
            open(event.player, clicked)
        } else if (event.action == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) {
            event.isCancelled = true
        }
    }

    /**
     * Проверяет, есть ли у арморстенда на голове изумруд с custom model data
     */
    private fun hasEmeraldWithCustomModelData(armorStand: ArmorStand): Boolean {
        val helmet = armorStand.equipment.helmet ?: return false
        if (helmet.type != Material.EMERALD) return false
        val meta = helmet.itemMeta ?: return false
        val customModelData = meta.customModelData ?: 0
        return customModelData != 0
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onArmorStandInteract(event: PlayerInteractEntityEvent) {
        if (event.rightClicked !is ArmorStand) return
        val asd = event.rightClicked as ArmorStand
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = asd.location.block.location
        val st = cauldrons[base] ?: return

        // Проверка прав на взаимодействие
        if (plugin.regionProtection?.canInteractMachine(event.player, base) == false) {
            sendBuildMessage(event.player, "interact")
            event.isCancelled = true
            return
        }
        
        // Не отменяем событие, если игрок пытается надеть предмет на арморстенд
        // (это обрабатывается через PlayerArmorStandManipulateEvent)
        val itemInHand = event.player.inventory.itemInMainHand
        if (itemInHand != null && itemInHand.type != Material.AIR) {
            // Если игрок держит предмет, не блокируем взаимодействие - пусть PlayerArmorStandManipulateEvent обработает
            return
        }
        
        // Если у арморстенда есть изумруд с custom model data - открываем GUI
        if (hasEmeraldWithCustomModelData(asd)) {
            event.isCancelled = true
            open(event.player, base.block)
        }
        // Если изумруда нет - не обрабатываем (разрешаем обычное взаимодействие с арморстендом)
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onArmorStandInteractPrecise(event: PlayerInteractAtEntityEvent) {
        if (event.rightClicked !is ArmorStand) return
        val asd = event.rightClicked as ArmorStand
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = event.rightClicked.location.block.location
        val st = cauldrons[base] ?: return

        // Проверка прав на взаимодействие
        if (plugin.regionProtection?.canInteractMachine(event.player, base) == false) {
            sendBuildMessage(event.player, "interact")
            event.isCancelled = true
            return
        }
        
        // Не отменяем событие, если игрок пытается надеть предмет на арморстенд
        // (это обрабатывается через PlayerArmorStandManipulateEvent)
        val itemInHand = event.player.inventory.itemInMainHand
        if (itemInHand != null && itemInHand.type != Material.AIR) {
            // Если игрок держит предмет, не блокируем взаимодействие - пусть PlayerArmorStandManipulateEvent обработает
            return
        }
        
        // Если у арморстенда есть изумруд с custom model data - открываем GUI
        if (hasEmeraldWithCustomModelData(asd)) {
            event.isCancelled = true
            open(event.player, base.block)
        }
        // Если изумруда нет - не обрабатываем (разрешаем обычное взаимодействие с арморстендом)
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onArmorStandManipulate(event: PlayerArmorStandManipulateEvent) {
        val asd = event.getRightClicked()
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = asd.location.block.location
        // Проверяем, что это действительно механизм
        val st = cauldrons[base] ?: return

        // Проверка прав на взаимодействие
        if (plugin.regionProtection?.canInteractMachine(event.player, base) == false) {
            sendBuildMessage(event.player, "interact")
            event.isCancelled = true
            return
        }
        
        // Если у арморстенда есть изумруд с custom model data - запрещаем забирать предметы
        if (hasEmeraldWithCustomModelData(asd)) {
            event.isCancelled = true
        }
        // Если изумруда нет - разрешаем все действия
    }

    @EventHandler(priority = EventPriority.NORMAL)
    fun onArmorStandDamage(event: EntityDamageByEntityEvent) {
        if (event.entity !is ArmorStand) return
        val asd = event.entity as ArmorStand
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = asd.location.block.location.clone()
        base.yaw = 0f
        base.pitch = 0f
        
        // Проверяем, существует ли механизм
        val st = cauldrons[base] ?: return

        // Проверка прав на разрушение
        val damager = event.damager
        if (damager is Player) {
            // Всегда проверяем права на разрушение через regionProtection
            val canBreak = plugin.regionProtection?.canBreakMachine(damager, base) ?: true
            
            if (!canBreak) {
                sendBuildMessage(damager, "break")
                event.isCancelled = true
                return
            }
        }
        
        // Если событие было отменено WorldGuard, но мы разрешаем - разрешаем событие
        // ТОЛЬКО если проверка прав прошла успешно
        if (event.isCancelled && damager is Player) {
            // Проверяем еще раз, что у игрока есть права
            val canBreak = plugin.regionProtection?.canBreakMachine(damager, base) ?: true
            if (canBreak) {
                event.isCancelled = false
            }
        }
        
        // Если у арморстенда есть изумруд с custom model data - разрешаем удаление
        if (!hasEmeraldWithCustomModelData(asd)) return
        
        // Разрешаем удаление
        cauldrons.remove(base)
        event.isCancelled = true
        // убираем предмет, чтобы не дропнуть вторую копию
        runCatching { asd.equipment.helmet = null }
        // Вызываем dropAll через планировщик, чтобы предметы точно выпали
        Bukkit.getScheduler().runTask(plugin, Runnable {
            dropAll(st)
            base.block.type = Material.AIR
            removeStand(base)
            markChunkDirty(base)
        })
    }
    
    
    private fun sendMessage(player: Player, messageKey: String) {
        val now = System.currentTimeMillis()
        val playerMessages = licenseMessageCooldown // Используем существующий cooldown map
        val lastSentTime = playerMessages[player.uniqueId] ?: 0L
        
        // Отправляем сообщение только если прошло достаточно времени с последней отправки
        if (now - lastSentTime >= LICENSE_MESSAGE_COOLDOWN_MS) {
            player.sendMessage(getMessage(messageKey))
            playerMessages[player.uniqueId] = now
        }
    }
    
    private fun sendBuildMessage(player: Player, action: String) {
        when (action) {
            "place" -> sendMessage(player, "wg-no-place")
            "break" -> sendMessage(player, "wg-no-break")
            else -> sendMessage(player, "wg-no-build")
        }
    }

    @EventHandler
    fun onInventoryDrag(event: InventoryDragEvent) {
        val top = event.view.topInventory
        val holder = top.holder as? CauldronHolder ?: return
        val st = cauldrons[holder.loc] ?: return
        for (slot in event.rawSlots) {
            if (slot == SLOT_PROGRESS || slot == SLOT_RESULT) {
                event.isCancelled = true
                return
            }
        }
        Bukkit.getScheduler().runTask(plugin, Runnable {
            syncStateFromInventory(top, st)
            markChunkDirty(holder.loc)
        })
    }

    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        val top = event.view.topInventory
        val holder = top.holder as? CauldronHolder ?: return
        val st = cauldrons[holder.loc] ?: return
        val rawSlot = event.rawSlot
        val topSize = top.size
        if (rawSlot < topSize) {
            val current = event.currentItem
            if (rawSlot == SLOT_PROGRESS || isFiller(current)) {
                event.isCancelled = true
            }
            if (rawSlot == SLOT_RESULT && event.cursor != null && event.cursor!!.type != Material.AIR) {
                event.isCancelled = true
            }
        }
        Bukkit.getScheduler().runTask(plugin, Runnable {
            syncStateFromInventory(top, st)
            markChunkDirty(holder.loc)
        })
    }

    @EventHandler
    fun onInventoryClose(event: InventoryCloseEvent) {
        val holder = event.inventory.holder as? CauldronHolder ?: return
        val st = cauldrons[holder.loc] ?: return
        syncStateFromInventory(event.inventory, st)
        markChunkDirty(holder.loc)
        // Удаляем игрока из кэша открытых инвентарей
        openInventoriesCache[holder.loc]?.remove(event.player.uniqueId)
        if (openInventoriesCache[holder.loc]?.isEmpty() == true) {
            openInventoriesCache.remove(holder.loc)
        }
    }

    private class CauldronHolder(val loc: Location) : InventoryHolder {
        override fun getInventory(): Inventory = Bukkit.createInventory(this, INV_SIZE)
    }

    private fun isFiller(item: ItemStack?): Boolean {
        if (item == null) return false
        if (item.type != Material.BLACK_STAINED_GLASS_PANE) return false
        val meta = item.itemMeta
        return meta != null && " " == meta.displayName
    }

    private fun isInputSlot(slot: Int): Boolean {
        return slot in INPUT_SLOTS
    }

    private fun syncStateFromInventory(source: Inventory, st: DrugCauldronState) {
        for (i in st.inv.indices) {
            if (i == SLOT_PROGRESS) continue
            val it = source.getItem(i)
            st.inv[i] = if (isFiller(it)) null else it?.clone()
        }
    }

    private fun spawnStand(loc: Location, st: DrugCauldronState) {
        val b = loc.block
        if (b.type != Material.BARRIER) {
            b.type = Material.BARRIER
        }
        // Удаляем все существующие манекены перед созданием нового
        DisplayStandUtils.removeAllDisplayStands(loc, STAND_TAG)
        // Используем CropItemFactory для правильного NBT (включая качество MQ)
        val display = cropItemFactory.createRegistryItem("drug_cauldron", Quality.MQ, 1, isRussian()) ?: return
        val asd = DisplayStandUtils.spawnDisplayStand(loc, display, STAND_TAG)
        if (asd != null) {
            st.standId = asd.uniqueId
        }
    }

    private fun removeStand(loc: Location) {
        DisplayStandUtils.removeDisplayStand(loc, STAND_TAG)
    }

    private fun ensureStand(loc: Location, st: DrugCauldronState) {
        val b = loc.block
        if (b.type != Material.BARRIER) {
            b.type = Material.BARRIER
        }
        val existing = DisplayStandUtils.findDisplayStand(loc, STAND_TAG)
        if (existing == null) {
            spawnStand(loc, st)
        }
    }

    private fun dropAll(st: DrugCauldronState) {
        val loc = st.location
        for (i in st.inv.indices) {
            if (i == SLOT_PROGRESS) continue
            val it = st.inv[i] ?: continue
            if (isFiller(it)) continue
            loc.world?.dropItemNaturally(loc, it)
        }
        // Выдаем сам механизм
        val machine = cropItemFactory.createRegistryItem("drug_cauldron", Quality.MQ, 1, isRussian())
        machine?.let {
            val decorated = decorateMachine(it, isRussian())
            if (decorated != null) {
                loc.world?.dropItemNaturally(loc, decorated)
            }
        }
    }
    
    private fun decorateMachine(stack: ItemStack?, ru: Boolean): ItemStack? {
        if (stack == null) return null
        val meta = stack.itemMeta
        if (meta != null) {
            meta.setDisplayName("${ChatColor.GOLD}${if (ru) "Котёл" else "Cauldron"}")
            meta.lore = listOf("${ChatColor.GRAY}${if (ru) "Механизм для смешивания компонентов" else "Machine for mixing components"}")
            stack.itemMeta = meta
        }
        return stack
    }

    private fun applyToxicEffects(st: DrugCauldronState) {
        val loc = st.location.clone().add(0.5, 0.5, 0.5)
        val nearby = loc.world?.getNearbyEntities(loc, 6.0, 6.0, 6.0) ?: return
        for (e in nearby) {
            if (e !is Player) continue
            val p = e
            if (p.isDead) continue
            if (p.world != loc.world) continue
            val fullHazmat = isFullHazmat(p)
            if (fullHazmat) {
                damageRandomHazmatPiece(p)
            } else {
                // Отправляем сообщение игроку о задыхании
                p.sendMessage(Color.cc("&c&l⚠ &eВы начинаете задыхаться... Наденьте химкостюм!"))
                p.damage(1.0)
            }
        }
    }
    
    private fun isFullHazmat(p: Player): Boolean {
        val helm = p.inventory.helmet
        val chest = p.inventory.chestplate
        val legs = p.inventory.leggings
        val boots = p.inventory.boots
        return isHazmat(helm, "hazmat_helmet") &&
                isHazmat(chest, "hazmat_chestplate") &&
                isHazmat(legs, "hazmat_leggings") &&
                isHazmat(boots, "hazmat_boots")
    }
    
    private fun isHazmat(it: ItemStack?, id: String): Boolean {
        if (it == null) return false
        val typeId = items.readId(it)?.lowercase() ?: return false
        return id.lowercase() == typeId
    }
    
    private fun damageRandomHazmatPiece(p: Player) {
        val pieces = arrayOf(
            p.inventory.helmet,
            p.inventory.chestplate,
            p.inventory.leggings,
            p.inventory.boots
        )
        val slots = intArrayOf(39, 38, 37, 36)
        val valid = ArrayList<Int>()
        for (i in pieces.indices) {
            if (pieces[i] != null && items.readId(pieces[i]!!) != null) {
                valid.add(slots[i])
            }
        }
        if (valid.isEmpty()) return
        val slot = valid[(Math.random() * valid.size).toInt()]
        val piece = p.inventory.getItem(slot)
        if (piece != null) {
            val meta = piece.itemMeta
            if (meta is org.bukkit.inventory.meta.Damageable) {
                val currentDmg = meta.damage
                val maxDmg = piece.type.maxDurability.toInt()
                if (maxDmg > 0 && currentDmg < maxDmg) {
                    val newDmg = (currentDmg + 1).coerceAtMost(maxDmg)
                    meta.damage = newDmg
                    piece.itemMeta = meta
                    p.inventory.setItem(slot, piece)
                    if (newDmg >= maxDmg) {
                        p.inventory.setItem(slot, null)
                    }
                }
            }
        }
    }

    private fun buildProgressBar(length: Int, progress: Double): String {
        var filled = (progress * length).toInt()
        if (filled > length) filled = length
        val sb = StringBuilder()
        for (i in 0 until length) {
            if (i < filled) {
                sb.append("§a|")
            } else {
                sb.append("§8|")
            }
        }
        return sb.toString()
    }

    fun shutdown() {
        for (loc in cauldrons.keys) {
            markChunkDirty(loc)
        }
        flushDirty()
    }
}

