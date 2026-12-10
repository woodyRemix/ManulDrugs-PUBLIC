package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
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
import java.io.File
import java.io.IOException
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.collections.ArrayList
import kotlin.collections.HashMap
import kotlin.math.max
import kotlin.math.min

class LabFurnaceManager(
    private val plugin: ManulDrugsPlugin,
    private val recipeMatcher: RecipeMatcher,
    private val isRussian: () -> Boolean,
    private val getMessage: (String) -> String,
    private val getRawMessage: (String) -> String
) : Listener {

    private val furnaces = ConcurrentHashMap<Location, LabFurnaceState>()
    private val dirtyChunks = ConcurrentHashMap<String, Boolean>()
    private val chunksDir: File
    private val saveDebug: Boolean
    // Кулдаун для сообщений о лицензии (UUID игрока -> время последней отправки)
    private val licenseMessageCooldown = ConcurrentHashMap<UUID, Long>()
    private val LICENSE_MESSAGE_COOLDOWN_MS = 5000L // 5 секунд
    // Кэш открытых инвентарей для оптимизации (Location -> Set<Player>)
    private val openInventoriesCache = ConcurrentHashMap<Location, MutableSet<UUID>>()
    // Батчинг обработки машин для оптимизации
    private var machineProcessingIndex = 0
    private val MACHINES_PER_TICK = 20 // Обрабатываем максимум 20 машин за тик

    companion object {
        private const val STAND_TAG = "mdg_labfurnace_display"
        private const val SLOT_INPUT = 10
        private const val SLOT_PROGRESS = 13
        private const val SLOT_RESULT = 16
        private const val SLOT_FUEL = 22
        private const val SLOT_COLOR_PANEL = 4 // Цветная панель для валидации
        private const val INV_SIZE = 27

        private val FILLER: ItemStack = ItemStack(Material.BLACK_STAINED_GLASS_PANE).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            itemMeta = meta
        }
        
        // Маппинг типов лекарств к цветам панелей
        private val DRUG_COLOR_MAP = mapOf(
            "white_meth" to Material.WHITE_STAINED_GLASS_PANE,
            "blue_meth" to Material.BLUE_STAINED_GLASS_PANE,
            "mephedrone" to Material.LIGHT_BLUE_STAINED_GLASS_PANE,
            "crack" to Material.BROWN_STAINED_GLASS_PANE,
            "coca" to Material.BROWN_STAINED_GLASS_PANE
        )
    }

    init {
        chunksDir = File(plugin.dataFolder, "data-storage/ManulDrugs/labfurnace-chunks")
        if (!chunksDir.exists()) chunksDir.mkdirs()
        saveDebug = plugin.config.getBoolean("plugin.save-debug", false)

        Bukkit.getPluginManager().registerEvents(this, plugin)

        // КРИТИЧЕСКАЯ ОПТИМИЗАЦИЯ: откладываем загрузку чанков при старте
        // Загружаем синхронно, но батчами или просто полагаемся на ChunkLoadEvent для не загруженных
        // Для уже загруженных чанков при старте:
        Bukkit.getScheduler().runTaskLater(plugin, Runnable {
             for (world in Bukkit.getWorlds()) {
                 for (chunk in world.loadedChunks) {
                     // Загружаем синхронно, так как это инициализация и мы уже на главном потоке
                     loadChunk(chunk.world.name, chunk.x, chunk.z, chunk.world.uid)
                 }
             }
        }, 100L) // 5 секунд задержки

        startTask()
    }

    fun shutdown() {
        Bukkit.getScheduler().cancelTasks(plugin)
        // Final save
        flushDirty(sync = true)
    }

    private fun startTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            // Оптимизация: обрабатываем машины по частям (батчинг)
            val allMachines = ArrayList(furnaces.values)
            if (allMachines.isEmpty()) {
                flushDirty()
                return@Runnable
            }
            
            val startIndex = machineProcessingIndex
            val endIndex = minOf(startIndex + MACHINES_PER_TICK, allMachines.size)
            
            for (i in startIndex until endIndex) {
                if (i < allMachines.size) {
                    tick(allMachines[i])
                }
            }
            
            machineProcessingIndex = if (endIndex >= allMachines.size) 0 else endIndex
            flushDirty()
        }, 20L, 20L)
    }

    private data class LabFurnaceRecipe(
        val result: ItemStack,
        val cookTicks: Int,
        val def: RecipeDefinition
    )
    
    // ... tick ...

    @EventHandler
    fun onChunkLoad(event: ChunkLoadEvent) {
        val chunk = event.chunk
        // Загружаем чанк синхронно в следующем тике, чтобы не блокировать процесс загрузки чанка
        // и гарантировать что мы в главном потоке
        Bukkit.getScheduler().runTask(plugin, Runnable {
             if (chunk.isLoaded) {
                 loadChunk(chunk)
             }
        })
    }

    private fun tick(state: LabFurnaceState) {
        // burn fuel
        if (state.burnRemainingTicks <= 0) {
            val fuel = state.inv[SLOT_FUEL]
            val burn = getBurnTime(fuel)
            if (burn > 0) {
                state.burnRemainingTicks = burn
                state.burnTotalTicks = burn
                fuel?.let {
                    it.amount = it.amount - 1
                    if (it.amount <= 0) state.inv[SLOT_FUEL] = null
                }
            }
        }

        val recipe = findRecipe(state)
        
        val player = if (state.lastInteractingPlayerUUID != null) {
            Bukkit.getPlayer(state.lastInteractingPlayerUUID!!)
        } else if (state.processingPlayerUUID != null) {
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
                val interval = sounds.getWorkInterval("lab-furnace")
                val intervalTicks = (interval * 20).toInt()
                if (state.cookProgressTicks % intervalTicks < 20) {
                    sounds.playWork("lab-furnace", state.location)
                }
            }
            
            // Play work particles at interval
            plugin.machineParticles?.let { particles ->
                val particleInterval = particles.getWorkInterval("lab-furnace")
                val particleIntervalTicks = (particleInterval * 20).toInt()
                if (state.cookProgressTicks % particleIntervalTicks < 20) {
                    particles.playWork("lab-furnace", state.location)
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
        // Оптимизация: синхронизируем инвентари только если печь работает или каждые 10 тиков (0.5 сек)
        if (working || state.cookProgressTicks % 200 == 0) {
            syncOpenInventories(state)
        }
        markChunkDirty(state.location)
    }

    private fun findRecipe(state: LabFurnaceState): LabFurnaceRecipe? {
        val ru = isRussian()
        val out = state.inv[SLOT_RESULT]

        val inputsAll = ArrayList<ItemStack>()
        val input = state.inv[SLOT_INPUT]
        if (input != null && input.type != Material.AIR) {
            inputsAll.add(input)
        }

        val match = recipeMatcher.findMatchingRecipe(RecipeDefinition.StationType.LAB_FURNACE, inputsAll)
        if (match != null) {
            // Цветные панели больше не требуются - используются только предметы из recipes.yml
            
            val player = if (state.lastInteractingPlayerUUID != null) {
                Bukkit.getPlayer(state.lastInteractingPlayerUUID!!)
            } else {
                findPlayerWithOpenInventory(state.location)
            }
            
        // Проверяем лицензию ПЕРЕД любым процессом (только для готовых лекарств, не для промежуточных продуктов)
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
            // Нормализуем ID для поиска лицензии (используем ту же логику, что и в RecipeMatcher)
            // ВАЖНО: Проверяем более специфичные случаи ПЕРВЫМИ (например, "methamphetamine" перед "amphetamine")
            val normalizedId = when {
                outputId.contains("methamphetamine") || (outputId.contains("meth") && !outputId.contains("amphetamine")) -> "methamphetamine"
                outputId.contains("cocaine") || outputId.contains("coca") -> "cocaine"
                outputId.contains("crack") -> "crack"
                outputId.contains("heroin") -> "heroin"
                outputId.contains("amphetamine") || outputId.contains("amph") -> "amphetamine"
                outputId.contains("mephedrone") || outputId.contains("meph") -> "mephedrone"
                outputId.contains("alpha_pvp") || outputId.contains("alpha") -> "alpha_pvp"
                outputId.contains("mdma") -> "mdma"
                else -> {
                    // Пытаемся найти через substanceIndexV2 как fallback
                    val substance = plugin.substanceIndexV2.byItemId(outputId)
                    substance?.itemId ?: outputId
                }
            }
            val level = validateLicenseAndGetLevel(state, normalizedId)
            if (level < 0) {
                // Нет валидной лицензии - процесс не может начаться
                return null
            }
            level
        }
            
            val target = recipeMatcher.buildRecipeOutput(match, ru, playerLevel)
            if (target != null && (out == null || (out.isSimilar(target) && out.amount + target.amount <= out.maxStackSize))) {
                val cook = if (match.def.timeSeconds > 0) match.def.timeSeconds * 20 else 200
                // Цветные панели больше не требуются
                state.expectedColor = null
                // Получаем количество заморозок из TXT парсера
                val freezeCounts = recipeMatcher.getFreezeCountsForDrug(match.def.output.itemId)
                state.freezeStep = if (freezeCounts.isNotEmpty()) {
                    freezeCounts.first() // Используем первое значение из списка
                } else if (match.def.id.contains("freeze")) {
                    extractFreezeStep(match.def.id)
                } else {
                    0
                }
                return LabFurnaceRecipe(target, cook, match.def)
            }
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
        val id = itemId.lowercase()
        // Все реагенты
        if (id.startsWith("reagent_")) return true
        // Промежуточные продукты из лаборатории
        if (id == "isopropyl_alcohol" || 
            id == "mephedrone_mix" || 
            id == "white_meth_mix" || 
            id == "blue_meth_mix" || 
            id == "mdma_mix" ||
            id == "crack_uncooked" ||
            id == "amphetamine_crystal" ||
            id == "white_meth_frozen1" ||
            id == "white_meth_frozen2" ||
            id == "white_meth_cooked" ||
            id == "blue_meth_frozen1" ||
            id == "blue_meth_frozen2" ||
            id == "blue_meth_frozen3" ||
            id == "blue_meth_cooked" ||
            id == "mdma_frozen" ||
            id == "mdma_cooked" ||
            id == "alpha_pvp_frozen1" ||
            id == "alpha_pvp_cooked" ||
            id == "lumin_powder") return true
        // Химические компоненты и ингредиенты (не лекарства)
        if (id == "acetone" || 
            id == "salicylic_acid" || 
            id == "phosphor" || 
            id == "acid" ||
            id == "pseudoephedrine" ||
            id == "methylamine" ||
            id == "gaba_acid" ||
            id == "ephedrine" ||
            id == "phenethylamine" ||
            id == "cephalosporin" ||
            id == "six_apa") return true
        return false
    }

    /**
     * Проверяет лицензию игрока и возвращает уровень.
     * Возвращает -1 если лицензии нет или она невалидна.
     */
    private fun validateLicenseAndGetLevel(state: LabFurnaceState, drugId: String): Int {
        val now = System.currentTimeMillis()
        
        // Используем сохраненный уровень игрока, если процесс уже начат
        if (state.processingPlayerUUID != null) {
            // Дополнительная проверка: убеждаемся что лицензия все еще валидна
            val cartelManager = plugin.cartel ?: return -1
            val playerData = cartelManager.getPlayerData(state.processingPlayerUUID!!)
            val license = playerData.licenses.find { 
                it.drugId.equals(drugId, ignoreCase = true) && it.nextPaymentDue > now
            }
            val level = license?.level ?: -1
            if (level < 0) {
                // Лицензия была отозвана или просрочена - отправляем сообщение
                val player = Bukkit.getPlayer(state.processingPlayerUUID!!)
                if (player != null && player.isOnline) {
                    sendNoLicenseMessage(player)
                }
            }
            return level
        }

        // Используем UUID последнего игрока, который взаимодействовал с INPUT, или ищем игрока с открытым GUI
        val playerUUID = state.lastInteractingPlayerUUID
        val player = if (playerUUID != null) {
            Bukkit.getPlayer(playerUUID)
        } else {
            findPlayerWithOpenInventory(state.location)
        } ?: return -1

        val cartelManager = plugin.cartel ?: return -1
        val playerData = cartelManager.getPlayerData(player.uniqueId)
        val license = playerData.licenses.find { 
            it.drugId.equals(drugId, ignoreCase = true) && it.nextPaymentDue > now
        }
        val level = license?.level ?: -1

        if (level < 0) {
            // Нет лицензии или лицензия просрочена - отправляем сообщение игроку
            sendNoLicenseMessage(player)
            // Сбрасываем процесс, если лицензия невалидна
            state.cookProgressTicks = 0
            state.cookTotalTicks = 0
        } else {
            // Сохраняем UUID и уровень игрока только при успешной валидации
            state.processingPlayerUUID = player.uniqueId
            state.processingPlayerLevel = level
        }

        return level
    }
    
    /**
     * Отправляет сообщение игроку об отсутствии лицензии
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
                        player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(cleanLine))
                    }
                }
            } else {
                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(msg))
            }
        } else {
            // Fallback сообщение
            player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cХуан Букето все знает, чем вы занимаетесь."))
            player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&7Приобретите разрешение на варку этого вещества у картеля в &e/drugs &7раздел лицензии."))
        }
    }

    /**
     * Находит игрока с открытым инвентарем этой машины (только для установки уровня при старте).
     * Оптимизировано с использованием кэша.
     */
    private fun findPlayerWithOpenInventory(location: Location): Player? {
        // Используем кэш для быстрого поиска
        val cachedPlayers = openInventoriesCache[location] ?: return null
        for (uuid in cachedPlayers) {
            val player = Bukkit.getPlayer(uuid)
            if (player != null && player.isOnline) {
                val openInv = player.openInventory.topInventory
                if (openInv.holder is LabFurnaceHolder) {
                    val holder = openInv.holder as LabFurnaceHolder
                    if (holder.loc == location) {
                        return player
                    }
                }
            }
        }
        return null
    }
    
    private fun getExpectedColorForRecipe(recipeId: String): Material? {
        // Сначала пытаемся получить из TXT парсера
        val drugId = extractDrugIdFromRecipeId(recipeId)
        val txtColor = recipeMatcher.getFurnaceColorForDrug(drugId)
        if (txtColor != null) return txtColor
        
        // Fallback на старую логику
        return when {
            recipeId.contains("white_meth") -> Material.WHITE_STAINED_GLASS_PANE
            recipeId.contains("blue_meth") -> Material.BLUE_STAINED_GLASS_PANE
            recipeId.contains("mephedrone") -> Material.LIGHT_BLUE_STAINED_GLASS_PANE
            recipeId.contains("crack") || recipeId.contains("coca") -> Material.BROWN_STAINED_GLASS_PANE
            else -> null
        }
    }
    
    private fun extractDrugIdFromRecipeId(recipeId: String): String {
        // Извлекаем ID лекарства из ID рецепта
        // ВАЖНО: Проверяем более специфичные случаи ПЕРВЫМИ (например, "methamphetamine" перед "amphetamine")
        return when {
            recipeId.contains("methamphetamine") || (recipeId.contains("meth") && !recipeId.contains("amphetamine")) -> "methamphetamine"
            recipeId.contains("cocaine") || recipeId.contains("coca") -> "cocaine"
            recipeId.contains("crack") -> "crack"
            recipeId.contains("heroin") -> "heroin"
            recipeId.contains("amphetamine") || recipeId.contains("amph") -> "amphetamine"
            recipeId.contains("mephedrone") || recipeId.contains("meph") -> "mephedrone"
            recipeId.contains("alpha_pvp") || recipeId.contains("alpha") -> "alpha_pvp"
            recipeId.contains("mdma") -> "mdma"
            else -> recipeId
        }
    }
    
    private fun extractFreezeStep(recipeId: String): Int {
        val match = Regex("freeze_(\\d+)").find(recipeId)
        return match?.groupValues?.get(1)?.toIntOrNull() ?: 1
    }

    private fun performCook(state: LabFurnaceState, recipe: LabFurnaceRecipe) {
        consumeGeneric(state, recipe.def)

        // Используем сохраненный уровень игрока (не пересчитываем динамически)
        val playerLevel = state.processingPlayerLevel
        
        // Пересчитываем выход с учетом сохраненного уровня игрока
        val ru = isRussian()
        
        // Определяем качество для рецепта
        var quality = when (recipe.def.output.qualityMode) {
            RecipeDefinition.QualityMode.RANDOM_SYNTH -> plugin.cropItemFactory?.randomQualitySynthetic() ?: me.manulcraft.manuldrugs.v2.crops.Quality.MQ
            RecipeDefinition.QualityMode.INHERIT -> {
                // Для INHERIT пытаемся получить качество из входного предмета
                val input = state.inv[SLOT_INPUT]
                if (input != null && input.type != Material.AIR) {
                    plugin.cropItemFactory?.getQuality(input) ?: me.manulcraft.manuldrugs.v2.crops.Quality.MQ
                } else {
                    me.manulcraft.manuldrugs.v2.crops.Quality.MQ
                }
            }
            RecipeDefinition.QualityMode.NONE -> me.manulcraft.manuldrugs.v2.crops.Quality.MQ
        }
        
        // Ограничиваем качество на основе уровня игрока
        quality = limitQualityByPlayerLevel(quality, playerLevel)
        
        val recalculatedResult = recipeMatcher.buildRecipeOutput(
            RecipeMatch(recipe.def, quality),
            ru,
            playerLevel
        )
        
        if (recalculatedResult == null) {
            plugin.logger.warning("Не удалось создать результат рецепта ${recipe.def.id} для игрока ${state.processingPlayerUUID}")
            // Пытаемся создать через items.build как fallback
            val fallbackItem = plugin.items?.build(recipe.def.output.itemId, recipe.def.output.amount)
            if (fallbackItem != null) {
                val out = state.inv[SLOT_RESULT]
                if (out == null) {
                    state.inv[SLOT_RESULT] = fallbackItem
                } else if (out.isSimilar(fallbackItem)) {
                    out.amount = out.amount + fallbackItem.amount
                }
            } else {
                plugin.logger.severe("Не удалось создать даже fallback предмет для рецепта ${recipe.def.id}")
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
                    // Нормализуем drugId (используем ту же логику, что и в RecipeMatcher)
                    // ВАЖНО: Проверяем более специфичные случаи ПЕРВЫМИ (например, "methamphetamine" перед "amphetamine")
                    val normalizedDrugId = when {
                        outputItemId.lowercase().contains("methamphetamine") || (outputItemId.lowercase().contains("meth") && !outputItemId.lowercase().contains("amphetamine")) -> "methamphetamine"
                        outputItemId.lowercase().contains("cocaine") || outputItemId.lowercase().contains("coca") -> "cocaine"
                        outputItemId.lowercase().contains("crack") -> "crack"
                        outputItemId.lowercase().contains("heroin") -> "heroin"
                        outputItemId.lowercase().contains("amphetamine") || outputItemId.lowercase().contains("amph") -> "amphetamine"
                        outputItemId.lowercase().contains("mephedrone") || outputItemId.lowercase().contains("meph") -> "mephedrone"
                        outputItemId.lowercase().contains("alpha_pvp") || outputItemId.lowercase().contains("alpha") -> "alpha_pvp"
                        outputItemId.lowercase().contains("mdma") -> "mdma"
                        else -> {
                            // Пытаемся найти через substanceIndexV2 как fallback
                            val substance = plugin.substanceIndexV2.byItemId(outputItemId.lowercase())
                            substance?.itemId ?: outputItemId.lowercase()
                        }
                    }
                    val quality = plugin.cropItemFactory?.getQuality(recalculatedResult) ?: me.manulcraft.manuldrugs.v2.crops.Quality.MQ
                    val purity = plugin.cropItemFactory?.getPurity(recalculatedResult)
                    plugin.cartel?.addMachineExperience(
                        player,
                        "lab_furnace",
                        normalizedDrugId,
                        quality,
                        purity,
                        isOwnProduct = false
                    )
                }
            }
        }
        
        // Play done sound
        plugin.machineSounds?.playDone("lab-furnace", state.location)
        
        // Play done particles
        plugin.machineParticles?.playDone("lab-furnace", state.location)
        
        syncOpenInventories(state)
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
        val m = fuel.type
        return when (m) {
            Material.COAL -> 1600
            Material.COAL_BLOCK -> 16000
            Material.LAVA_BUCKET -> 20000
            Material.STICK -> 100
            Material.OAK_PLANKS, Material.SPRUCE_PLANKS, Material.BIRCH_PLANKS,
            Material.JUNGLE_PLANKS, Material.ACACIA_PLANKS, Material.DARK_OAK_PLANKS,
            Material.MANGROVE_PLANKS, Material.CHERRY_PLANKS, Material.WARPED_PLANKS -> 300
            else -> if (m.name.contains("WOOD", ignoreCase = true) || m.name.contains("LOG", ignoreCase = true) || m.name.contains("PLANKS", ignoreCase = true)) 300 else 0
        }
    }

    private fun consumeGeneric(state: LabFurnaceState, def: RecipeDefinition) {
        if (def.inputs.isEmpty()) return
        val needIds = HashMap<String, Int>()
        val needMats = HashMap<Material, Int>()
        for (input in def.inputs) {
            if (input.itemId != null) {
                needIds[input.itemId] = needIds.getOrDefault(input.itemId, 0) + input.amount
            } else if (input.material != null) {
                needMats[input.material] = needMats.getOrDefault(input.material, 0) + input.amount
            }
        }

        val input = state.inv[SLOT_INPUT]
        if (input == null) return

        val cid = plugin.items.readId(input)
        if (cid != null && needIds.containsKey(cid)) {
            val needed = needIds[cid] ?: return
            val take = min(input.amount, needed)
            input.amount = input.amount - take
            val left = needed - take
            if (left <= 0) needIds.remove(cid)
            else needIds[cid] = left
            if (input.amount <= 0) state.inv[SLOT_INPUT] = null
        } else if (cid == null && needMats.containsKey(input.type)) {
            val material = input.type
            val needed = needMats[material] ?: return
            val take = min(input.amount, needed)
            input.amount = input.amount - take
            val left = needed - take
            if (left <= 0) needMats.remove(material)
            else needMats[material] = left
            if (input.amount <= 0) state.inv[SLOT_INPUT] = null
        }
    }

    private fun flushDirty(sync: Boolean = false) {
        if (dirtyChunks.isEmpty()) return
        // Безопасно копируем ключи, чтобы избежать race condition
        val chunksToSave = dirtyChunks.keys.toList()
        if (chunksToSave.isEmpty()) return
        // Очищаем dirtyChunks
        for (k in chunksToSave) dirtyChunks.remove(k) // remove specifically what we copied, though clear() is okay if we are sure nobody added new ones in between. 
        // Better:
        // dirtyChunks.clear() // ConcurrentHashMap clear is weakly consistent but fine here as we processed current keys.
        // Actually, to be safe against new additions during flush, we should only remove what we took.
        // But for closing, clear is fine.
        
        val runnable = Runnable {
            for (ck in chunksToSave) {
                val parts = ck.split(";")
                if (parts.size != 3) continue
                val w = Bukkit.getWorld(parts[0])
                if (w == null) continue
                val cx = parts[1].toIntOrNull()
                val cz = parts[2].toIntOrNull()
                if (cx == null || cz == null) continue
                // Сохранение файлов можно делать асинхронно
                saveChunk(parts[0], cx, cz, w.uid)
            }
        }
        
        if (sync) {
            runnable.run()
        } else {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, runnable)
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
        val file = chunkFile(worldName, cx, cz)
        val yaml = YamlConfiguration()
        for ((loc, st) in furnaces) {
            if (loc.world?.uid != worldUid) continue
            if ((loc.blockX shr 4) != cx || (loc.blockZ shr 4) != cz) continue
            val node = "${loc.blockX},${loc.blockY},${loc.blockZ}"
            yaml.set("$node.cook", st.cookProgressTicks)
            yaml.set("$node.cookTotal", st.cookTotalTicks)
            yaml.set("$node.burn", st.burnRemainingTicks)
            yaml.set("$node.burnTotal", st.burnTotalTicks)
            yaml.set("$node.freezeStep", st.freezeStep)
            yaml.set("$node.processingPlayerUUID", st.processingPlayerUUID?.toString())
            yaml.set("$node.processingPlayerLevel", st.processingPlayerLevel)
            if (st.expectedColor != null) {
                yaml.set("$node.expectedColor", st.expectedColor!!.name)
            }
            for (i in st.inv.indices) {
                if (st.inv[i] != null) {
                    yaml.set("$node.inv.$i", st.inv[i])
                }
            }
        }
        try {
            yaml.save(file)
            if (saveDebug) plugin.logger.info("[LabFurnaceSave] $ckey")
        } catch (ex: IOException) {
            plugin.logger.warning("Failed to save lab furnace chunk: ${ex.message}")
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
        val standsToEnsure = mutableListOf<Pair<Location, LabFurnaceState>>()
        for (node in yaml.getKeys(false)) {
            val coords = node.split(",")
            if (coords.size != 3) continue
            val x = coords[0].toInt()
            val y = coords[1].toInt()
            val z = coords[2].toInt()
            val loc = Location(world, x.toDouble(), y.toDouble(), z.toDouble())
            val mt = loc.block.type
            if (mt != Material.BARRIER) continue
            val st = LabFurnaceState(loc)
            // Не восстанавливаем процесс после перезагрузки (спецификация требует отмены)
            st.cookProgressTicks = 0 // yaml.getInt("$node.cook", 0)
            st.cookTotalTicks = 0 // yaml.getInt("$node.cookTotal", 0)
            st.burnRemainingTicks = yaml.getInt("$node.burn", 0)
            st.burnTotalTicks = yaml.getInt("$node.burnTotal", 0)
            st.freezeStep = 0 // yaml.getInt("$node.freezeStep", 0) - сбрасываем freeze step
            // Не восстанавливаем информацию о игроке после перезагрузки (процессы отменены)
            st.processingPlayerUUID = null // Очищаем информацию о игроке
            st.processingPlayerLevel = 0 // Сбрасываем уровень
            st.lastInteractingPlayerUUID = null // Сбрасываем последнего взаимодействующего игрока
            val colorName = yaml.getString("$node.expectedColor")
            if (colorName != null) {
                st.expectedColor = Material.matchMaterial(colorName)
            }
            if (yaml.isConfigurationSection("$node.inv")) {
                for (key in yaml.getConfigurationSection("$node.inv")!!.getKeys(false)) {
                    val idx = key.toInt()
                    st.inv[idx] = yaml.getItemStack("$node.inv.$key")
                }
            }
            furnaces[loc] = st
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
        var st = furnaces[loc]
        if (st == null) {
            val world = loc.world ?: return
            val cx = loc.blockX shr 4
            val cz = loc.blockZ shr 4
            if (world.isChunkLoaded(cx, cz)) {
                loadChunk(world.getChunkAt(cx, cz))
            } else {
                loadChunk(world.name, cx, cz, world.uid)
            }
            st = furnaces[loc]
        }
        if (st == null) {
            st = LabFurnaceState(loc)
            furnaces[loc] = st
        }
        ensureStand(loc, st)
        val inv = Bukkit.createInventory(LabFurnaceHolder(loc), INV_SIZE, getRawMessage("lab-furnace-title"))
        for (i in st.inv.indices) {
            inv.setItem(i, st.inv[i])
        }
        fillBackground(inv, st)
        updateProgressItem(inv, st)
        player.openInventory(inv)
        // Обновляем кэш открытых инвентарей
        openInventoriesCache.getOrPut(loc) { mutableSetOf() }.add(player.uniqueId)
    }

    private fun fillBackground(inv: Inventory, state: LabFurnaceState? = null) {
        for (i in 0 until INV_SIZE) {
            if (i == SLOT_INPUT || i == SLOT_RESULT || i == SLOT_FUEL || i == SLOT_PROGRESS || i == SLOT_COLOR_PANEL) {
                continue
            }
            if (inv.getItem(i) == null) {
                inv.setItem(i, FILLER.clone())
            }
        }
        // Устанавливаем серую стеклянную панель в слот цветной панели (автоматически возвращается, если забрали)
        val currentPanel = inv.getItem(SLOT_COLOR_PANEL)
        if (currentPanel == null || currentPanel.type != Material.GRAY_STAINED_GLASS_PANE) {
            val grayPanel = ItemStack(Material.GRAY_STAINED_GLASS_PANE)
            val meta = grayPanel.itemMeta
            meta?.setDisplayName(" ")
            grayPanel.itemMeta = meta
            inv.setItem(SLOT_COLOR_PANEL, grayPanel)
        }
    }

    private fun updateProgressItem(inv: Inventory, st: LabFurnaceState) {
        val item = ItemStack(Material.LEATHER_CHESTPLATE)
        val meta = item.itemMeta
        if (meta != null) {
            val progress = if (st.cookTotalTicks > 0) (100.0 * st.cookProgressTicks / st.cookTotalTicks).toInt() else 0
            val bar = buildProgressBar(15, if (st.cookTotalTicks > 0) st.cookProgressTicks / st.cookTotalTicks.toDouble() else 0.0)
            val burnSec = max(0, st.burnRemainingTicks / 20)
            val lore = ArrayList<String>()
            lore.add("${ChatColor.GRAY}Топливо: ${ChatColor.YELLOW}${burnSec}с")
            meta.lore = lore
            meta.addItemFlags(
                org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES,
                org.bukkit.inventory.ItemFlag.HIDE_DYE,
                org.bukkit.inventory.ItemFlag.HIDE_UNBREAKABLE
            )
            meta.setDisplayName("${ChatColor.YELLOW}$bar ${ChatColor.GRAY}$progress%")
            if (meta is org.bukkit.inventory.meta.Damageable) {
                val maxDmg = item.type.maxDurability.toInt()
                val scaled = ((1.0 - (progress / 100.0)) * maxDmg).toInt().coerceIn(0, maxDmg)
                meta.damage = scaled
            }
            if (meta is LeatherArmorMeta) {
                val hasFuel = st.burnRemainingTicks > 0 || st.inv[SLOT_FUEL] != null
                val hasRecipe = findRecipe(st) != null
                val working = st.cookProgressTicks > 0 && hasRecipe
                meta.setColor(when {
                    !hasFuel || !hasRecipe -> org.bukkit.Color.fromRGB(200, 0, 0) // red
                    hasFuel && !working -> org.bukkit.Color.fromRGB(255, 200, 0) // yellow
                    else -> org.bukkit.Color.fromRGB(0, 200, 0) // green
                })
            }
            item.itemMeta = meta
        }
        inv.setItem(SLOT_PROGRESS, item)
        fillBackground(inv)
    }

    private fun buildProgressBar(length: Int, progress: Double): String {
        val filled = (progress * length).toInt().coerceAtMost(length)
        val sb = StringBuilder()
        for (i in 0 until length) {
            if (i < filled) {
                sb.append("${ChatColor.GREEN}|")
            } else {
                sb.append("${ChatColor.GRAY}|")
            }
        }
        return sb.toString()
    }

    private fun syncOpenInventories(st: LabFurnaceState) {
        // Оптимизация: используем кэш вместо сканирования всех игроков
        val cachedPlayers = openInventoriesCache[st.location] ?: return
        for (uuid in cachedPlayers) {
            val p = Bukkit.getPlayer(uuid) ?: continue
            if (!p.isOnline) continue
            val inv = p.openInventory.topInventory
            if (inv.holder is LabFurnaceHolder) {
                val h = inv.holder as LabFurnaceHolder
                if (h.loc == st.location) {
                    for (i in st.inv.indices) {
                        inv.setItem(i, st.inv[i])
                    }
                    fillBackground(inv, st)
                    updateProgressItem(inv, st)
                }
            }
        }
    }

    // Old onChunkLoad removed (replaced by newer version above)

    @EventHandler
    fun onChunkUnload(event: ChunkUnloadEvent) {
        val cx = event.chunk.x
        val cz = event.chunk.z
        val worldUid = event.world.uid

        // Оптимизация: проверяем только машины, которые обрабатываются
        // И используем прямой доступ вместо filter
        val toCancel = ArrayList<LabFurnaceState>()
        for (furnace in furnaces.values) {
            if (furnace.cookProgressTicks > 0 &&
                furnace.location.world?.uid == worldUid &&
                (furnace.location.blockX shr 4) == cx &&
                (furnace.location.blockZ shr 4) == cz) {
                toCancel.add(furnace)
            }
        }
        toCancel.forEach { state ->
            state.cookProgressTicks = 0
            state.cookTotalTicks = 0
            state.freezeStep = 0
            state.expectedColor = null
            state.processingPlayerUUID = null
            state.processingPlayerLevel = 0
            state.lastInteractingPlayerUUID = null
        }
        // Сохранение делаем асинхронно
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            saveChunk(event.world.name, cx, cz, worldUid)
        })
    }
    
    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        // Отменяем обработку при выходе игрока (fail-closed)
        val toCancel = furnaces.values.filter { it.processingPlayerUUID == event.player.uniqueId && it.cookProgressTicks > 0 }
        toCancel.forEach { state ->
            state.cookProgressTicks = 0
            state.cookTotalTicks = 0
            state.freezeStep = 0
            state.processingPlayerUUID = null
            state.processingPlayerLevel = 0
            state.lastInteractingPlayerUUID = null
            markChunkDirty(state.location)
        }
        // Очищаем кэш открытых инвентарей для этого игрока
        val playerUuid = event.player.uniqueId
        openInventoriesCache.values.forEach { it.remove(playerUuid) }
        openInventoriesCache.entries.removeIf { it.value.isEmpty() }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val inHand = event.itemInHand
        if (inHand.amount == 0) return

        val typeId = plugin.items.readId(inHand)
        if (!"lab_furnace".equals(typeId, ignoreCase = true)) return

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
            val msg = getMessage("machinePlacementDeniedOnMachine")
            if (msg.isNotEmpty() && !msg.contains("missing message key")) {
                event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(msg))
            }
            return
        }

        // Проверяем, не существует ли уже механизм на этой локации (тот же тип)
        if (furnaces.containsKey(baseLoc)) {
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
            // Проверяем все механизмы на этой локации (копируем логику из MixingStationManager)
            val clickedLoc = baseLoc.clone()
            
            // Проверяем lab furnace
            if (furnaces.containsKey(clickedLoc)) {
                event.isCancelled = true
                return
            }
            
            // Проверяем другие механизмы через plugin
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
            
            // Drug cauldron
            try {
                val drugCauldronManagerField = plugin.javaClass.getDeclaredField("drugCauldronManager")
                drugCauldronManagerField.isAccessible = true
                val drugCauldronManager = drugCauldronManagerField.get(plugin)
                if (drugCauldronManager != null) {
                    val cauldronsField = drugCauldronManager.javaClass.getDeclaredField("cauldrons")
                    cauldronsField.isAccessible = true
                    val cauldrons = cauldronsField.get(drugCauldronManager) as? Map<*, *>
                    if (cauldrons?.containsKey(clickedLoc) == true) {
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

        val st = LabFurnaceState(baseLoc)
        furnaces[baseLoc] = st

        val displayLoc = baseLoc.clone()
        displayLoc.yaw = event.player.location.yaw
        // Удаляем все существующие манекены перед созданием нового
        DisplayStandUtils.removeAllDisplayStands(displayLoc, STAND_TAG)
        spawnStand(displayLoc, st)

        markChunkDirty(baseLoc)
        val world = baseLoc.world ?: return
        val cx = baseLoc.blockX shr 4
        val cz = baseLoc.blockZ shr 4
        if (world.isChunkLoaded(cx, cz)) {
            saveChunk(world.getChunkAt(cx, cz))
        } else {
            saveChunk(world.name, cx, cz, world.uid)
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
                    val currentId = plugin.items.readId(itemInHand)
                    if (currentId != null && currentId.equals(itemIdToCheck, ignoreCase = true)) {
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
            val st = furnaces[loc]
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
            val typeIdMain = plugin.items.readId(itemInMainHand)?.lowercase()
            val typeIdOff = plugin.items.readId(itemInOffHand)?.lowercase()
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
                    
                    // Проверяем lab furnace
                    if (furnaces.containsKey(clickedLoc)) {
                        open(player, clicked)
                        event.isCancelled = true
                        return
                    }
                    
                    // Проверяем другие механизмы через plugin
                    if (plugin.isMachineLocation(clickedLoc)) {
                        // Пытаемся открыть GUI других механизмов
                        try {
                            // Drug cauldron
                            try {
                                val drugCauldronManagerField = plugin.javaClass.getDeclaredField("drugCauldronManager")
                                drugCauldronManagerField.isAccessible = true
                                val drugCauldronManager = drugCauldronManagerField.get(plugin)
                                if (drugCauldronManager != null) {
                                    val cauldronsField = drugCauldronManager.javaClass.getDeclaredField("cauldrons")
                                    cauldronsField.isAccessible = true
                                    val cauldrons = cauldronsField.get(drugCauldronManager) as? Map<*, *>
                                    if (cauldrons?.containsKey(clickedLoc) == true) {
                                        val openMethod = drugCauldronManager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(drugCauldronManager, player, clicked)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            } catch (e: Exception) { /* Ignore */ }
                            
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
                                                plugin.items,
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
            
            if (typeId == "lab_furnace") {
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
                    // Проверяем все механизмы и открываем GUI если найден
                    val clickedLoc = targetBlock.location.clone().apply {
                        yaw = 0f
                        pitch = 0f
                    }
                    
                    // Проверяем lab furnace
                    if (furnaces.containsKey(clickedLoc)) {
                        open(event.player, targetBlock)
                        event.isCancelled = true
                        return
                    }
                    
                    // Проверяем другие механизмы через plugin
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
                    
                    // Drug cauldron
                    try {
                        val drugCauldronManagerField = plugin.javaClass.getDeclaredField("drugCauldronManager")
                        drugCauldronManagerField.isAccessible = true
                        val drugCauldronManager = drugCauldronManagerField.get(plugin)
                        if (drugCauldronManager != null) {
                            val cauldronsField = drugCauldronManager.javaClass.getDeclaredField("cauldrons")
                            cauldronsField.isAccessible = true
                            val cauldrons = cauldronsField.get(drugCauldronManager) as? Map<*, *>
                            if (cauldrons?.containsKey(clickedLoc) == true) {
                                val openMethod = drugCauldronManager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                openMethod.invoke(drugCauldronManager, event.player, targetBlock)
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
                
                if (targetBlock.type != Material.AIR && !targetBlock.type.isSolid) {
                    return
                }
                
                // Защита от дюпа: проверяем, что механизм уже не существует в этом месте
                if (furnaces.containsKey(baseLoc)) {
                    event.isCancelled = true
                    return
                }
                
                event.isCancelled = true
                
                // Устанавливаем кулдаун после успешного размещения
                cooldownManager?.setCooldown(event.player)
                
                val st = LabFurnaceState(baseLoc)
                furnaces[baseLoc] = st
                
                val displayLoc = baseLoc.clone()
                displayLoc.yaw = event.player.location.yaw
                DisplayStandUtils.removeAllDisplayStands(displayLoc, STAND_TAG)
                spawnStand(displayLoc, st)
                
                markChunkDirty(baseLoc)
                val world = baseLoc.world ?: return
                val cx = baseLoc.blockX shr 4
                val cz = baseLoc.blockZ shr 4
                if (world.isChunkLoaded(cx, cz)) {
                    saveChunk(world.getChunkAt(cx, cz))
                } else {
                    saveChunk(world.name, cx, cz, world.uid)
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
                            val currentId = plugin.items.readId(item)?.lowercase()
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
        if (event.clickedBlock == null) return
        val mt = event.clickedBlock!!.type
        if (mt != Material.BARRIER) return
        val loc = event.clickedBlock!!.location
        val st = furnaces[loc]
        if (st == null) return

        if (event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            event.isCancelled = true
            open(event.player, event.clickedBlock!!)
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
        // Обрабатываем только арморстенды механизмов
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = asd.location.block.location
        val st = furnaces[base]
        if (st == null) return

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
        // Обрабатываем только арморстенды механизмов
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = event.rightClicked.location.block.location
        val st = furnaces[base]
        if (st == null) return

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
        val st = furnaces[base] ?: return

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
        val st = furnaces[base]
        if (st == null) return

        // Проверка прав на разрушение
        val damager = event.damager
        if (damager is org.bukkit.entity.Player) {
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
        if (event.isCancelled && damager is org.bukkit.entity.Player) {
            // Проверяем еще раз, что у игрока есть права
            val canBreak = plugin.regionProtection?.canBreakMachine(damager, base) ?: true
            if (canBreak) {
                event.isCancelled = false
            }
        }
        
        // Если у арморстенда есть изумруд с custom model data - разрешаем удаление
        if (!hasEmeraldWithCustomModelData(asd)) return
        
        // Разрешаем удаление
        furnaces.remove(base)
        event.isCancelled = true
        // убираем предмет, чтобы не дропнуть вторую копию
        runCatching { asd.equipment.helmet = null }
        // Отменяем обработку при ломании
        st.cookProgressTicks = 0
        st.cookTotalTicks = 0
        st.freezeStep = 0
        st.expectedColor = null
        // Вызываем dropAll через планировщик, чтобы предметы точно выпали
        Bukkit.getScheduler().runTask(plugin, Runnable {
            dropAll(st)
            base.block.type = Material.AIR
            removeStand(base)
            markChunkDirty(base)
        })
    }

    @EventHandler
    fun onInventoryDrag(event: InventoryDragEvent) {
        val top = event.view.topInventory
        if (top.holder !is LabFurnaceHolder) return
        val holder = top.holder as LabFurnaceHolder
        val st = furnaces[holder.loc]
        if (st == null) return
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
        if (top.holder !is LabFurnaceHolder) return
        val holder = top.holder as LabFurnaceHolder
        val st = furnaces[holder.loc]
        if (st == null) return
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
            // Запрещаем забирать серую панель из слота 4
            if (rawSlot == SLOT_COLOR_PANEL) {
                event.isCancelled = true
            }
            // Сохраняем UUID игрока, который взаимодействует со слотом INPUT
            if (rawSlot == SLOT_INPUT && event.whoClicked is org.bukkit.entity.Player) {
                st.lastInteractingPlayerUUID = (event.whoClicked as org.bukkit.entity.Player).uniqueId
            }
        }
        Bukkit.getScheduler().runTask(plugin, Runnable {
            syncStateFromInventory(top, st)
            // Автоматически возвращаем серую панель в слот 4, если её забрали
            if (top.getItem(SLOT_COLOR_PANEL) == null || top.getItem(SLOT_COLOR_PANEL)?.type != Material.GRAY_STAINED_GLASS_PANE) {
                val grayPanel = ItemStack(Material.GRAY_STAINED_GLASS_PANE)
                val meta = grayPanel.itemMeta
                meta?.setDisplayName(" ")
                grayPanel.itemMeta = meta
                top.setItem(SLOT_COLOR_PANEL, grayPanel)
            }
            markChunkDirty(holder.loc)
        })
    }

    @EventHandler
    fun onInventoryClose(event: InventoryCloseEvent) {
        if (event.inventory.holder !is LabFurnaceHolder) return
        val holder = event.inventory.holder as LabFurnaceHolder
        val st = furnaces[holder.loc]
        if (st == null) return
        val inv = event.inventory
        syncStateFromInventory(inv, st)
        markChunkDirty(holder.loc)
        // Удаляем игрока из кэша открытых инвентарей
        openInventoriesCache[holder.loc]?.remove(event.player.uniqueId)
        if (openInventoriesCache[holder.loc]?.isEmpty() == true) {
            openInventoriesCache.remove(holder.loc)
        }
    }

    private class LabFurnaceHolder(val loc: Location) : InventoryHolder {
        override fun getInventory(): Inventory = Bukkit.createInventory(this, INV_SIZE)
    }

    private fun isFiller(item: ItemStack?): Boolean {
        if (item == null) return false
        if (item.type != Material.BLACK_STAINED_GLASS_PANE) return false
        val meta = item.itemMeta
        return meta != null && " " == meta.displayName
    }

    private fun syncStateFromInventory(source: Inventory, st: LabFurnaceState) {
        for (i in st.inv.indices) {
            if (i == SLOT_PROGRESS) continue
            val it = source.getItem(i)
            st.inv[i] = if (isFiller(it)) null else it?.clone()
        }
    }

    private fun spawnStand(loc: Location, st: LabFurnaceState) {
        val b = loc.block
        if (b.type != Material.BARRIER) {
            b.type = Material.BARRIER
        }
        // Удаляем все существующие манекены перед созданием нового
        DisplayStandUtils.removeAllDisplayStands(loc, STAND_TAG)
        val display = plugin.cropItemFactory!!.createRegistryItem("lab_furnace", Quality.MQ, 1, isRussian())
        if (display != null) {
            val asd = DisplayStandUtils.spawnDisplayStand(loc, display, STAND_TAG)
            if (asd != null) {
                st.standId = asd.uniqueId
            }
        }
    }

    private fun removeStand(loc: Location) {
        DisplayStandUtils.removeDisplayStand(loc, STAND_TAG)
    }

    private fun ensureStand(loc: Location, st: LabFurnaceState) {
        if (st.standId != null) {
            val entity = Bukkit.getEntity(st.standId!!)
            if (entity is ArmorStand && entity.isValid) {
                return
            }
        }
        spawnStand(loc, st)
    }

    private fun dropAll(st: LabFurnaceState) {
        val loc = st.location
        for (i in st.inv.indices) {
            // Пропускаем слот 4 (серая панель) и слот прогресса
            if (i == SLOT_COLOR_PANEL || i == SLOT_PROGRESS) {
                continue
            }
            val item = st.inv[i]
            if (item != null && item.type != Material.AIR) {
                loc.world?.dropItemNaturally(loc, item)
            }
        }
        // Выдаем сам механизм
        val machine = plugin.cropItemFactory!!.createRegistryItem("lab_furnace", Quality.MQ, 1, isRussian())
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
            meta.setDisplayName("${ChatColor.GOLD}${if (ru) "Лабораторная печь" else "Lab Furnace"}")
            meta.lore = listOf("${ChatColor.GRAY}${if (ru) "Механизм для сушки веществ" else "Machine for drying substances"}")
            stack.itemMeta = meta
        }
        return stack
    }

    // Map для предотвращения дублирования сообщений (игрок -> (тип сообщения -> время последней отправки))
    private val sentMessages = mutableMapOf<UUID, MutableMap<String, Long>>()
    private val MESSAGE_COOLDOWN_MS = 2000L // 2 секунды кулдаун
    
    private fun sendMessage(player: Player, messageKey: String) {
        val now = System.currentTimeMillis()
        val playerMessages = sentMessages.getOrPut(player.uniqueId) { mutableMapOf() }
        val lastSentTime = playerMessages[messageKey] ?: 0L
        
        // Отправляем сообщение только если прошло достаточно времени с последней отправки
        if (now - lastSentTime >= MESSAGE_COOLDOWN_MS) {
            player.sendMessage(getMessage(messageKey))
            playerMessages[messageKey] = now
        }
    }
    
    private fun sendBuildMessage(player: Player, action: String) {
        when (action) {
            "place" -> sendMessage(player, "wg-no-place")
            "break" -> sendMessage(player, "wg-no-break")
            else -> sendMessage(player, "wg-no-build")
        }
    }



}

