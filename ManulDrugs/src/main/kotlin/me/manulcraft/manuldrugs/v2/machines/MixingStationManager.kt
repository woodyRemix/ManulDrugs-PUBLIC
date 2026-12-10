package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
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
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.inventory.meta.SkullMeta
import org.bukkit.ChatColor
import org.bukkit.persistence.PersistentDataType
import org.bukkit.Sound
import org.bukkit.Particle
import me.manulcraft.manuldrugs.util.Color
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

/**
 * Менеджер станции смешивания
 * Правила:
 * - Max 10 drugs processed per operation
 * - Max 3 components per drug
 * - Same quality + different purity → merge
 * - Different quality → separate items
 */
class MixingStationManager(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cropItemFactory: CropItemFactory,
    private val isRussian: () -> Boolean,
    private val getMessage: (String) -> String,
    private val getRawMessage: (String) -> String
) : Listener {

    val stations = ConcurrentHashMap<Location, MixingStationState>()
    private val dirtyChunks = ConcurrentHashMap<String, Boolean>()
    private val chunksDir: File
    private val saveDebug: Boolean
    private val playerLocks = ConcurrentHashMap<UUID, Location>() // Защита от дупа: один игрок = одна станция
    private val messageCooldowns = ConcurrentHashMap<UUID, Long>() // Cooldown для сообщений (предотвращает спам)
    // Батчинг обработки машин для оптимизации
    private var machineProcessingIndex = 0
    private val MACHINES_PER_TICK = 20 // Обрабатываем максимум 20 машин за тик
    
    // Структура данных для компонентов
    data class ComponentEffect(
        val type: String,
        val level: Int = 1
    )
    
    data class ComponentConfig(
        val effects: List<ComponentEffect>,
        val purityModifier: Double,
        val noWasteChance: Double? = null
    )
    
    // Загруженные компоненты из конфига
    private val componentConfigs = ConcurrentHashMap<String, ComponentConfig>()
    private val allowedComponentIds: Set<String> get() = componentConfigs.keys
    
    // Конфиг для лора смешанных предметов
    private var mixedItemsConfig: org.bukkit.configuration.file.YamlConfiguration? = null

    companion object {
        private const val STAND_TAG = "mdg_mixing_station_display"
        
        // Новая схема слотов (как в твоём ТЗ):
        // - 19: вещество (лекарство)
        // - 21: компонент (ингредиент)
        // - 22: кнопка смешивания (голова) / часы (во время смешивания)
        // - 25: выход
        private const val SLOT_DRUG = 19
        private const val SLOT_COMPONENT = 21
        private const val SLOT_MIX_BUTTON = 40
        const val SLOT_RESULT = 25
        
        private const val INV_SIZE = 54
        private const val MAX_DRUGS_PER_OPERATION = 10
        private const val MAX_COMPONENTS = 3
        private const val MIXING_DURATION_SECONDS = 180 // 3 минуты
        private const val MIXING_DURATION_TICKS = MIXING_DURATION_SECONDS * 20L

        // PDC keys for component effects
        private val COMPONENT_EFFECTS_KEY = org.bukkit.NamespacedKey("manuldrugs", "component_effects")
        private val MIXED_COMPONENT_IDS_KEY = org.bukkit.NamespacedKey("manuldrugs", "mixed_components")

        private val FILLER: ItemStack = ItemStack(Material.BLACK_STAINED_GLASS_PANE).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            itemMeta = meta
        }
        
        private val BLUE_GLASS_DRUG_HINT: ItemStack = ItemStack(Material.BLUE_STAINED_GLASS_PANE).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            meta?.lore = listOf(
                Color.cc("&fДобавьте сюда "),
                Color.cc("&x&f&8&c&b&5&7лекарство "),
                " "
            )
            itemMeta = meta
        }
        
        private val RED_GLASS_COMPONENT_HINT: ItemStack = ItemStack(Material.RED_STAINED_GLASS_PANE).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            meta?.lore = listOf(
                Color.cc("&fДобавьте сюда "),
                Color.cc("&x&f&8&c&b&5&7ингредиент "),
                " "
            )
            itemMeta = meta
        }
        
        private val WHITE_GLASS_DECORATION: ItemStack = ItemStack(Material.WHITE_STAINED_GLASS_PANE).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            itemMeta = meta
        }
        
        private const val MIX_BUTTON_TEXTURE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYjU0OTQwMDU3Y2NjYTMzMjE4MjRiMjAwNzJiODRhNzBjYmM1MDI5ZDU5YjI2YThmZTViMzUzNWNhN2U0YjAyYiJ9fX0="
        
        private fun createMixButton(): ItemStack {
            val item = ItemStack(Material.PLAYER_HEAD)
            val meta = item.itemMeta as? SkullMeta ?: return item
            applyTextureToSkull(meta, MIX_BUTTON_TEXTURE)
            meta.setDisplayName(" ")
            meta.lore = listOf(
                Color.cc("&x&f&8&c&b&5&7Нажмите, чтобы начать смешивание "),
                " "
            )
            item.itemMeta = meta
            return item
        }
        
        private fun applyTextureToSkull(skull: SkullMeta, texture: String) {
            try {
                val gameProfileClass = Class.forName("com.mojang.authlib.GameProfile")
                val profile = gameProfileClass.getConstructor(UUID::class.java, String::class.java)
                    .newInstance(UUID.randomUUID(), null)
                val propertyClass = Class.forName("com.mojang.authlib.properties.Property")
                val property = propertyClass.getConstructor(String::class.java, String::class.java)
                    .newInstance("textures", texture)
                val propertyMap = gameProfileClass.getMethod("getProperties").invoke(profile)
                val put = propertyMap.javaClass.getMethod("put", Any::class.java, Any::class.java)
                put.invoke(propertyMap, "textures", property)
                val mtd = skull.javaClass.getDeclaredMethod("setProfile", gameProfileClass)
                mtd.isAccessible = true
                mtd.invoke(skull, profile)
            } catch (e: Exception) {
                // Ignore
            }
        }
    }
    
    private fun loadComponents() {
        componentConfigs.clear()
        val recipesFile = File(plugin.dataFolder, "data/recipes.yml")
        if (!recipesFile.exists()) {
            plugin.logger.warning("recipes.yml not found, using default component configs")
            return
        }
        
        val config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(recipesFile)
        val mixingStationSection = config.getConfigurationSection("mixing_station.components")
        if (mixingStationSection == null) {
            plugin.logger.warning("mixing_station.components section not found in recipes.yml")
            return
        }
        
        for (componentId in mixingStationSection.getKeys(false)) {
            val componentSection = mixingStationSection.getConfigurationSection(componentId)
            if (componentSection == null) continue
            
            val effectsList = mutableListOf<ComponentEffect>()
            val effectsSection = componentSection.getList("effects")
            if (effectsSection != null) {
                for (effectObj in effectsSection) {
                    if (effectObj is Map<*, *>) {
                        val type = effectObj["type"] as? String ?: continue
                        val level = (effectObj["level"] as? Number)?.toInt() ?: 1
                        effectsList.add(ComponentEffect(type, level))
                    }
                }
            }
            
            val purityModifier = componentSection.getDouble("purity-modifier", 0.0)
            val noWasteChance = if (componentSection.contains("no-waste-chance")) {
                componentSection.getDouble("no-waste-chance")
            } else null
            
            componentConfigs[componentId.lowercase()] = ComponentConfig(effectsList, purityModifier, noWasteChance)
        }
        
        plugin.logger.info("Loaded ${componentConfigs.size} mixing station components from recipes.yml")
    }
    
    private fun loadMixedItemsConfig() {
        val mixedItemsFile = File(plugin.dataFolder, "data/mixed_items.yml")
        if (!mixedItemsFile.exists()) {
            // Копируем из ресурсов, если файла нет
            plugin.saveResource("data/mixed_items.yml", false)
        }
        val file = File(plugin.dataFolder, "data/mixed_items.yml")
        if (file.exists()) {
            mixedItemsConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file)
            plugin.logger.info("Loaded mixed_items.yml configuration")
        } else {
            plugin.logger.warning("mixed_items.yml not found, using default lore")
        }
    }

    init {
        loadComponents()
        loadMixedItemsConfig()
        chunksDir = File(plugin.dataFolder, "data-storage/ManulDrugs/mixing-station-chunks")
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
        }, 100L) // 5 секунд задержки

        startTask()
    }

    private fun startTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            // Оптимизация: обрабатываем машины по частям (батчинг)
            val allMachines = ArrayList(stations.values)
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
        
        // Задача для партиклов и звуков смешивания (каждые 10 тиков = 0.5 секунды для оптимизации)
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            val snapshot = ArrayList(stations.values)
            for (state in snapshot) {
                if (state.mixStartTime != null) {
                    val elapsed = System.currentTimeMillis() - state.mixStartTime!!
                    if (elapsed < MIXING_DURATION_SECONDS * 1000L) {
                        // Показываем партиклы и играем звук смешивания
                        spawnMixingParticles(state)
                        playMixingSound(state)
                    }
                }
            }
        }, 10L, 10L) // Оптимизация: каждые 10 тиков (0.5 сек) вместо 5 (0.25 сек)
    }
    
    private fun spawnMixingParticles(state: MixingStationState) {
        val loc = state.location
        val world = loc.world ?: return
        val centerX = loc.blockX + 0.5
        val centerY = loc.blockY + 0.5
        val centerZ = loc.blockZ + 0.5
        
        val radius = 0.8
        val particleCount = 16
        val time = System.currentTimeMillis() / 50.0 // Анимация на основе времени
        
        for (i in 0 until particleCount) {
            val angle = (2 * PI * i) / particleCount
            val x = centerX + radius * cos(angle)
            val z = centerZ + radius * sin(angle)
            // Анимация вверх-вниз
            val yOffset = 0.3 * sin(time + angle * 2)
            val y = centerY + yOffset
            
            world.spawnParticle(
                Particle.ENCHANT,
                x, y, z,
                1, 0.0, 0.0, 0.0, 0.0
            )
            // Дополнительные партиклы для красоты
            world.spawnParticle(
                Particle.END_ROD,
                x, y, z,
                1, 0.0, 0.0, 0.0, 0.0
            )
        }
        
        // Партиклы сверху
        world.spawnParticle(
            Particle.CLOUD,
            centerX, centerY + 1.0, centerZ,
            3, 0.3, 0.3, 0.3, 0.05
        )
    }
    
    private fun playMixingSound(state: MixingStationState) {
        val loc = state.location
        val world = loc.world ?: return
        // Звук смешивания (тихий, чтобы не раздражать)
        world.playSound(loc, Sound.BLOCK_BREWING_STAND_BREW, 0.3f, 1.0f)
    }
    
    private fun playCompletionSound(state: MixingStationState) {
        val loc = state.location
        val world = loc.world ?: return
        // Звук готовности
        world.playSound(loc, Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 1.0f)
        // Также играем для игрока, если он рядом
        state.lockedByPlayer?.let { playerUUID ->
            val player = Bukkit.getPlayer(playerUUID)
            if (player != null && player.isOnline && player.location.distance(loc) < 10) {
                player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 1.0f)
            }
        }
    }

    private fun tick(state: MixingStationState) {
        // Проверяем, идет ли смешивание
        if (state.mixStartTime != null) {
            val elapsed = System.currentTimeMillis() - state.mixStartTime!!
            if (elapsed >= MIXING_DURATION_SECONDS * 1000L) {
                // Время истекло - выполняем смешивание
                performMixing(state)
                state.mixStartTime = null
                state.processing = false
                // Звук готовности
                playCompletionSound(state)
                syncOpenInventories(state)
                markChunkDirty(state.location)
            } else {
                // Обновляем GUI с часами (реже для оптимизации - только каждые 10 тиков)
                if (state.processProgressTicks % 10 == 0) {
                    syncOpenInventories(state)
                }
            }
        }
    }
    
    private fun startMixing(state: MixingStationState): Boolean {
        // Проверяем, что есть лекарство и компонент
        val drug = state.inv[SLOT_DRUG]
        val component = state.inv[SLOT_COMPONENT]
        if (drug == null || drug.type == Material.AIR || isFiller(drug)) return false
        if (component == null || component.type == Material.AIR || isFiller(component)) return false
        
        // Проверяем, что выход свободен
        if (state.inv[SLOT_RESULT] != null && state.inv[SLOT_RESULT]?.type != Material.AIR && !isFiller(state.inv[SLOT_RESULT])) return false
        
        // Проверяем, что смешивание еще не началось
        if (state.mixStartTime != null) return false
        
        // Проверяем drugId
        val drugId = items.readId(drug)
        if (drugId == null) {
            val player = state.lockedByPlayer?.let { Bukkit.getPlayer(it) }
            if (player != null && player.isOnline) {
                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cЭтот предмет не является лекарством! (нет ID)"))
            }
            if (plugin.config.getBoolean("plugin.debug", false)) {
                plugin.logger.warning("[MixingStation] Drug has no ID: ${drug.type}")
            }
            return false
        }
        
        // Проверяем, что вещество найдено
        val sub = plugin.substanceIndexV2?.byItemId(drugId)
        if (sub == null) {
            val player = state.lockedByPlayer?.let { Bukkit.getPlayer(it) }
            if (player != null && player.isOnline) {
                val msg = plugin.msg("mixing_station.unknown_drug")
                val finalMsg = if (msg.isNotBlank() && msg != "mixing_station.unknown_drug") {
                    msg.replace("{drug}", drugId)
                } else {
                    "&cНеизвестное вещество: $drugId"
                }
                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(finalMsg))
            }
            if (plugin.config.getBoolean("plugin.debug", false)) {
                plugin.logger.warning("[MixingStation] Substance not found for itemId: $drugId")
            }
            return false
        }
        
        // Проверка лицензии
        val cartelManager = plugin.cartel
        if (cartelManager != null && state.lockedByPlayer != null) {
            val substanceDrugId = sub.itemId
            if (substanceDrugId != null && !cartelManager.hasLicense(state.lockedByPlayer!!, substanceDrugId)) {
                val player = state.lockedByPlayer?.let { Bukkit.getPlayer(it) }
                if (player != null && player.isOnline) {
                    val msg = plugin.msg("mixing_station.no_license")
                    if (msg.isNotEmpty() && msg != "mixing_station.no_license") {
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
                        player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cУ вас нет лицензии на это вещество!"))
                        player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&7Чтобы купить лицензию, используйте: &e/md cartel license"))
                    }
                }
                return false
            }
        }
        
        // Проверка компонента
        val componentId = items.readId(component)?.lowercase()
        if (componentId == null) {
            val player = state.lockedByPlayer?.let { Bukkit.getPlayer(it) }
            if (player != null && player.isOnline) {
                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cЭтот предмет нельзя использовать как компонент! (нет ID)"))
            }
            if (plugin.config.getBoolean("plugin.debug", false)) {
                plugin.logger.warning("[MixingStation] Component has no ID: ${component.type}")
            }
            return false
        }
        
        if (plugin.config.getBoolean("plugin.debug", false)) {
            plugin.logger.info("[MixingStation] Component ID: $componentId, Allowed components: ${allowedComponentIds.joinToString()}")
        }
        
        // Проверяем, что компонент разрешен
        if (!allowedComponentIds.contains(componentId)) {
            val player = state.lockedByPlayer?.let { Bukkit.getPlayer(it) }
            if (player != null && player.isOnline) {
                val msg = plugin.msg("mixing_station.invalid_component")
                val finalMsg = if (msg.isNotBlank() && msg != "mixing_station.invalid_component") {
                    msg
                } else {
                    "&cЭтот предмет нельзя использовать как компонент! (ID: $componentId)"
                }
                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(finalMsg))
            }
            if (plugin.config.getBoolean("plugin.debug", false)) {
                plugin.logger.warning("[MixingStation] Component not allowed: $componentId")
            }
            return false
        }
        
        // Проверка лимита компонентов на 1 вещество (max 3) и запрет повторного компонента
        val existingComponents = getMixedComponentIds(drug)
        if (existingComponents.any { it.equals(componentId, ignoreCase = true) }) {
            val player = state.lockedByPlayer?.let { Bukkit.getPlayer(it) }
            if (player != null && player.isOnline) {
                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cЭто вещество уже смешано с этим компонентом!"))
            }
            return false
        }
        val merged = (existingComponents + componentId).distinct()
        if (merged.size > MAX_COMPONENTS) {
            val player = state.lockedByPlayer?.let { Bukkit.getPlayer(it) }
            if (player != null && player.isOnline) {
                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cПревышен лимит компонентов (максимум $MAX_COMPONENTS)!"))
            }
            return false
        }
        
        // Запускаем смешивание
        state.mixStartTime = System.currentTimeMillis()
        state.processing = true
        
        // Звук запуска смешивания
        val loc = state.location
        val world = loc.world
        if (world != null) {
            world.playSound(loc, Sound.BLOCK_LEVER_CLICK, 1.0f, 1.0f)
            // Также для игрока
            state.lockedByPlayer?.let { playerUUID ->
                val player = Bukkit.getPlayer(playerUUID)
                if (player != null && player.isOnline) {
                    player.playSound(player.location, Sound.BLOCK_LEVER_CLICK, 1.0f, 1.0f)
                }
            }
        }
        
        syncOpenInventories(state)
        markChunkDirty(state.location)
        return true
    }

    private fun performMixing(state: MixingStationState) {
        // Новая логика: смешивание 1 лекарства (slot 19) + 1 компонента (slot 21) -> результат (slot 25)
        // Проверяем, не заполнен ли выход (но не проверяем outputLocked здесь, т.к. он может быть заблокирован для незавершенного процесса)
        if (state.inv[SLOT_RESULT] != null && state.inv[SLOT_RESULT]?.type != Material.AIR && !isFiller(state.inv[SLOT_RESULT])) return
        
        val drug = state.inv[SLOT_DRUG]
        val component = state.inv[SLOT_COMPONENT]
        if (drug == null || drug.type == Material.AIR || isFiller(drug)) return
        if (component == null || component.type == Material.AIR || isFiller(component)) return
        
        // Все проверки лицензии и компонентов уже выполнены в startMixing, поэтому здесь мы просто выполняем смешивание
        val drugId = items.readId(drug) ?: return
        val componentId = items.readId(component)?.lowercase() ?: return
        val existingComponents = getMixedComponentIds(drug)
        // Получаем вещество для отображения имени (проверки уже выполнены в startMixing)
        val sub = plugin.substanceIndexV2?.byItemId(drugId) ?: return
        
        val toProcess = minOf(MAX_DRUGS_PER_OPERATION, drug.amount.coerceAtLeast(0))
        if (toProcess <= 0) return
        
        val result = drug.clone()
        result.amount = toProcess
        
        // Сохраняем исходное качество ДО применения эффектов компонентов
        val originalQuality = cropItemFactory.getQuality(result)
        
        // Применяем эффект компонента (и изменения чистоты) к результату
        val playerLevel = state.lockedByPlayer?.let { playerUUID ->
            plugin.growerRankManager?.getGrowerRank(playerUUID)?.level ?: 0
        } ?: 0
        applyComponentEffects(result, listOf(component), playerLevel, cropItemFactory, originalQuality)
        
        // Сохраняем список компонентов (для лора/нейминга)
        if (componentId != null) {
            val merged = (existingComponents + componentId).distinct().sorted()
            setMixedComponentIds(result, merged)
        }
        
        // Если рецепт ещё не назван — запускаем нейминг (выход заблокирован до подтверждения)
        // Используем исходный itemId (drugId), чтобы белый и синий метамфетамин считались разными рецептами
        val recipeKey = buildRecipeKey(drugId.lowercase(), cropItemFactory.getQuality(result), getMixedComponentIds(result))
        val knownName = plugin.customDrugNamingManager?.getRecipeName(recipeKey)
        if (knownName.isNullOrBlank()) {
            // Если выход заблокирован для другого незавершенного процесса - не можем продолжить
            if (state.outputLocked) return
            
            // Проверяем, что есть игрок для процесса именования
            if (state.lockedByPlayer == null) {
                // Если нет lockedByPlayer, не можем запустить процесс именования - не потребляем предметы
                return
            }
            
            // Блокируем выход и просим назвать рецепт
            state.outputLocked = true
            state.pendingNaming = result.clone()
            state.pendingNamingPlayer = state.lockedByPlayer
            state.pendingRecipeKey = recipeKey
            state.pendingBaseDrugId = drugId.lowercase()
            val player = state.lockedByPlayer?.let { Bukkit.getPlayer(it) }
            if (player != null && player.isOnline) {
                // Потребляем предметы только после успешного запуска процесса именования
                drug.amount -= toProcess
                if (drug.amount <= 0) {
                    state.inv[SLOT_DRUG] = null
                } else {
                    state.inv[SLOT_DRUG] = drug
                }
                
                // Потребляем компонент (1)
                // Некоторые компоненты имеют шанс не потратиться ("без отходов")
                val skipConsumeComponent = componentId != null && let {
                    val noWasteChance = getComponentNoWasteChance(componentId)
                    noWasteChance != null && Math.random() < noWasteChance
                }
                if (!skipConsumeComponent) {
                    component.amount -= 1
                    if (component.amount <= 0) {
                        state.inv[SLOT_COMPONENT] = null
                    } else {
                        state.inv[SLOT_COMPONENT] = component
                    }
                } else {
                    // не тратим компонент
                    state.inv[SLOT_COMPONENT] = component
                }
                
                startNamingProcess(player, state)
            } else {
                // Игрок не онлайн - не потребляем предметы
                return
            }
        } else {
            // Рецепт известен - проверяем, не заблокирован ли выход для другого процесса
            if (state.outputLocked) return
            
            // Применяем известное имя и кладём в выход
            val baseDisplayName = items.build(drugId, 1)?.itemMeta?.displayName ?: sub.displayName
            applyNamedDisplay(result, baseDisplayName, knownName)
            val author = plugin.customDrugNamingManager?.getRecipeAuthorName(recipeKey)
            rebuildMixedLore(
                result,
                baseDisplayName,
                cropItemFactory.getPurity(result),
                cropItemFactory.getQuality(result),
                getMixedComponentIds(result),
                author,
                knownName
            )
            state.inv[SLOT_RESULT] = result
            state.outputLocked = false
            
            // Добавляем опыт за создание продукта по известному рецепту
            val player = state.lockedByPlayer?.let { Bukkit.getPlayer(it) }
            if (player != null && player.isOnline && drugId != null) {
                plugin.cartel?.addMachineExperience(
                    player,
                    "mixing_station",
                    drugId,
                    cropItemFactory.getQuality(result),
                    cropItemFactory.getPurity(result),
                    isOwnProduct = false
                )
            }
            
            // Потребляем лекарство (макс 10)
            drug.amount -= toProcess
            if (drug.amount <= 0) {
                state.inv[SLOT_DRUG] = null
            } else {
                state.inv[SLOT_DRUG] = drug
            }
            
            // Потребляем компонент (1)
            // Некоторые компоненты имеют шанс не потратиться ("без отходов")
            val skipConsumeComponent = componentId != null && let {
                val noWasteChance = getComponentNoWasteChance(componentId)
                noWasteChance != null && Math.random() < noWasteChance
            }
            if (!skipConsumeComponent) {
                component.amount -= 1
                if (component.amount <= 0) {
                    state.inv[SLOT_COMPONENT] = null
                } else {
                    state.inv[SLOT_COMPONENT] = component
                }
            } else {
                // не тратим компонент
                state.inv[SLOT_COMPONENT] = component
            }
        }
    }

    // Старый метод оставлен, но больше не используется новой схемой
    @Suppress("unused")
    private fun mixDrugs(state: MixingStationState, drugs: List<ItemStack>, components: List<ItemStack>, quality: Quality): List<ItemStack> {
        val result = drugs[0].clone()
        result.amount = 1
        val playerLevel = state.lockedByPlayer?.let { playerUUID ->
            plugin.growerRankManager?.getGrowerRank(playerUUID)?.level ?: 0
        } ?: 0
        val originalQuality = cropItemFactory.getQuality(result)
        applyComponentEffects(result, components, playerLevel, cropItemFactory, originalQuality)
        return listOf(result)
    }

    private fun applyComponentEffects(result: ItemStack, components: List<ItemStack>, playerLevel: Int, cropItemFactory: CropItemFactory, preserveQuality: Quality? = null) {
        // Получаем текущую чистоту
        val currentPurity = cropItemFactory.getPurity(result) ?: return

        var modifiedPurity = currentPurity
        val componentEffects = mutableListOf<String>()
        val previousEffects = getComponentEffects(result)

        // Применяем эффекты компонентов из конфига
        for (component in components) {
            val componentId = items.readId(component)?.lowercase() ?: continue
            val componentConfig = componentConfigs[componentId] ?: continue
            
            // Применяем эффекты компонента
            for (effect in componentConfig.effects) {
                // Спец-эффекты без параметров (chorus_teleport/effect_boost) пишем без ":уровень",
                // иначе совпадение в applySpecialComponentEffects не сработает.
                val type = effect.type
                val effectString = when {
                    type.equals("chorus_teleport", ignoreCase = true) -> "chorus_teleport"
                    type.equals("effect_boost", ignoreCase = true) -> "effect_boost"
                    effect.level > 0 -> "${type}:${effect.level}"
                    else -> type
                }
                componentEffects.add(effectString)
            }
            
            // Больше не меняем чистоту от компонентов — сохраняем исходную
        }

        // НЕ ограничиваем чистоту уровнем игрока при смешивании - сохраняем исходную чистоту (с модификаторами компонентов)
        // Это позволяет игрокам смешивать лекарства с высокой чистотой без потери качества

        // Устанавливаем чистоту напрямую в PDC, чтобы не пересчитывать качество
        val meta = result.itemMeta ?: return
        val purityKey = org.bukkit.NamespacedKey(plugin, "purity")
        meta.persistentDataContainer.set(purityKey, org.bukkit.persistence.PersistentDataType.DOUBLE, modifiedPurity)
        
        // Сохраняем исходное качество, если оно было указано
        if (preserveQuality != null) {
            val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
            meta.persistentDataContainer.set(qualityKey, org.bukkit.persistence.PersistentDataType.STRING, preserveQuality.name)
        }
        
        result.itemMeta = meta
        
        // Обновляем лор с качеством и чистотой
        items.updateLoreWithQualityAndPurity(result)

        // Сохраняем эффекты компонентов в PDC, объединяя с уже существующими
        val mergedEffects = (previousEffects + componentEffects).filter { it.isNotBlank() }.distinct()
        if (mergedEffects.isNotEmpty()) {
            setComponentEffects(result, mergedEffects)
        }
    }
    
    fun getComponentNoWasteChance(componentId: String): Double? {
        return componentConfigs[componentId.lowercase()]?.noWasteChance
    }

    /**
     * Сохраняет эффекты компонентов в PDC предмета
     */
    private fun setComponentEffects(item: ItemStack, effects: List<String>) {
        val meta = item.itemMeta ?: return
        val effectsString = effects.joinToString(";")
        meta.persistentDataContainer.set(COMPONENT_EFFECTS_KEY, PersistentDataType.STRING, effectsString)
        item.itemMeta = meta
    }

    /**
     * Получает эффекты компонентов из PDC предмета
     */
    fun getComponentEffects(item: ItemStack?): List<String> {
        if (item == null || !item.hasItemMeta()) return emptyList()
        val meta = item.itemMeta ?: return emptyList()
        val effectsString = meta.persistentDataContainer.get(COMPONENT_EFFECTS_KEY, PersistentDataType.STRING) ?: return emptyList()
        return effectsString.split(";").filter { it.isNotEmpty() }
    }

    fun open(player: Player, block: Block) {
        val loc = block.location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        
        var st = stations[loc]
        if (st == null) {
            val world = loc.world ?: return
            val cx = loc.blockX shr 4
            val cz = loc.blockZ shr 4
            if (world.isChunkLoaded(cx, cz)) {
                loadChunk(world.getChunkAt(cx, cz))
            } else {
                loadChunk(world.name, cx, cz, world.uid)
            }
            st = stations[loc]
        }
        if (st == null) {
            st = MixingStationState(loc)
            stations[loc] = st
        }

        // Устанавливаем блокировку - проверяем ОБА источника
        val existingLock = playerLocks[player.uniqueId]
        if (existingLock != null && existingLock != loc) {
            // Cooldown для сообщений (1 секунда), чтобы предотвратить спам при множественных вызовах
            val lastMessageTime = messageCooldowns[player.uniqueId] ?: 0
            val currentTime = System.currentTimeMillis()
            if (currentTime - lastMessageTime > 1000) {
                player.sendMessage("${ChatColor.RED}Вы уже используете другую станцию смешивания!")
                messageCooldowns[player.uniqueId] = currentTime
            }
            return
        }
        
        if (st.lockedByPlayer == null || st.lockedByPlayer == player.uniqueId) {
            st.lockedByPlayer = player.uniqueId
            playerLocks[player.uniqueId] = loc
        } else {
            // Проверяем, не восстановлена ли блокировка из сохранения
            val lockedPlayer = Bukkit.getPlayer(st.lockedByPlayer!!)
            if (lockedPlayer != null && lockedPlayer.isOnline) {
                player.sendMessage("${ChatColor.RED}Эта станция используется другим игроком!")
                return
            } else {
                // Игрок оффлайн - снимаем блокировку
                st.lockedByPlayer = null
                playerLocks.remove(st.lockedByPlayer)
                st.lockedByPlayer = player.uniqueId
                playerLocks[player.uniqueId] = loc
            }
        }

        val inv = Bukkit.createInventory(MixingStationHolder(loc), INV_SIZE, getRawMessage("mixing-station-title"))
        for (i in st.inv.indices) {
            inv.setItem(i, st.inv[i])
        }
        fillBackground(inv, st)
        
        // Восстанавливаем процесс именования, если нужно
        if (st.outputLocked && st.pendingNamingPlayer == player.uniqueId) {
            plugin.customDrugNamingManager?.restoreNamingProcess(player, st)
        }
        
        player.openInventory(inv)
    }

    private fun createMixingClock(st: MixingStationState): ItemStack {
        val item = ItemStack(Material.CLOCK)
        val meta = item.itemMeta
        meta?.setDisplayName(" ")
        
        val drug = st.inv[SLOT_DRUG]
        val component = st.inv[SLOT_COMPONENT]
        val drugName = drug?.let { 
            val id = items.readId(it)
            if (id != null) {
                val built = items.build(id, 1)?.itemMeta?.displayName
                built ?: plugin.substanceIndexV2.byItemId(id)?.displayName ?: id
            } else "?"
        } ?: "?"
        val componentName = component?.let { 
            val id = items.readId(it)
            if (id != null) {
                items.build(id, 1)?.itemMeta?.displayName ?: id
            } else "?"
        } ?: "?"
        
        val elapsed = System.currentTimeMillis() - (st.mixStartTime ?: System.currentTimeMillis())
        val remaining = MIXING_DURATION_SECONDS * 1000L - elapsed
        val remainingSeconds = (remaining / 1000).coerceAtLeast(0)
        val minutes = remainingSeconds / 60
        val seconds = remainingSeconds % 60
        
        meta?.lore = listOf(
            Color.cc("&7Вы смешиваете:"),
            Color.cc("&e$drugName &7+ &a$componentName "),
            " ",
            Color.cc("&FОсталось: &e$minutes мин. $seconds сек."),
            " "
        )
        item.itemMeta = meta
        return item
    }
    
    private fun fillBackground(inv: Inventory, st: MixingStationState) {
        for (i in 0 until INV_SIZE) {
            if (i == SLOT_DRUG || i == SLOT_COMPONENT || i == SLOT_RESULT || i == SLOT_MIX_BUTTON) {
                continue
            }
            if (inv.getItem(i) == null) {
                when (i) {
                    10 -> inv.setItem(i, BLUE_GLASS_DRUG_HINT.clone())
                    12 -> inv.setItem(i, RED_GLASS_COMPONENT_HINT.clone())
                    16, 34 -> inv.setItem(i, WHITE_GLASS_DECORATION.clone())
                    else -> inv.setItem(i, FILLER.clone())
                }
            }
        }
        // Обновляем слот кнопки/часов
        updateProgressItem(inv, st)
    }

    private fun updateProgressItem(inv: Inventory, st: MixingStationState) {
        if (st.mixStartTime != null) {
            // Показываем часы во время смешивания
            inv.setItem(SLOT_MIX_BUTTON, createMixingClock(st))
        } else {
            // Показываем кнопку
            inv.setItem(SLOT_MIX_BUTTON, createMixButton())
        }
    }

    private fun buildProgressBar(length: Int, progress: Double): String {
        var filled = (progress * length).toInt()
        if (filled > length) filled = length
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

    private fun syncOpenInventories(st: MixingStationState) {
        for (p in Bukkit.getOnlinePlayers()) {
            val inv = p.openInventory.topInventory ?: continue
            val holder = inv.holder as? MixingStationHolder ?: continue
            if (holder.loc == st.location) {
                for (i in st.inv.indices) {
                    inv.setItem(i, st.inv[i])
                }
                fillBackground(inv, st)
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
        // Отменяем обработку при выгрузке чанка
        // Оптимизация: прямой доступ вместо filter
        val toCancel = ArrayList<MixingStationState>()
        for (station in stations.values) {
            if (station.processing &&
                station.location.world?.uid == worldUid &&
                (station.location.blockX shr 4) == cx &&
                (station.location.blockZ shr 4) == cz) {
                toCancel.add(station)
            }
        }
        toCancel.forEach { state ->
            state.processing = false
            state.processProgressTicks = 0
            state.processTotalTicks = 0
            state.mixStartTime = null
            val locked = state.lockedByPlayer
            if (locked != null) {
                playerLocks.remove(locked)
            }
            state.lockedByPlayer = null
            markChunkDirty(state.location)
        }
        // Сохранение делаем асинхронно
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            saveChunk(event.world.name, cx, cz, worldUid)
        })
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val inHand = event.itemInHand
        val typeId = items.readId(inHand)?.lowercase()
        if (typeId != "mixing_station") return

        val b = event.block
        val baseLoc = b.location.clone()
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
        val targetLocation = b.location
        if (plugin.regionProtection?.canPlaceMachine(event.player, targetLocation) == false) {
             val message = if (isRussian()) {
                 getMessage("machinePlacementDeniedRegion") ?: "&cВы не можете размещать механизмы в чужих регионах!"
             } else {
                 "&cYou cannot place machines in other players' regions!"
             }
             event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(message))
             event.isCancelled = true
             return
        }
        
        // Проверяем, не существует ли уже механизм на этой локации (тот же тип)
        // Проверяем как по Location объекту, так и по координатам блока для надёжности
        val blockX = b.x
        val blockY = b.y
        val blockZ = b.z
        val worldObj = b.world
        
        val hasStation = stations.any { (loc, _) ->
            loc.blockX == blockX && loc.blockY == blockY && loc.blockZ == blockZ && loc.world == worldObj
        } || stations.containsKey(baseLoc)
        
        if (hasStation) {
            event.isCancelled = true
            val message = if (isRussian()) {
                getMessage("machinePlacementDeniedOnMachine") ?: "&cНельзя размещать механизмы друг на друге!"
            } else {
                "&cCannot place machines on top of each other!"
            }
            event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(message))
            return
        }
        
        // Запрещаем размещение на существующем механизме (BARRIER блок)
        // Проверяем блок, который был заменен
        val replacedState = event.blockReplacedState
        if (replacedState != null && replacedState.type == Material.BARRIER) {
            event.isCancelled = true
            return
        }
        
        // Также проверяем, является ли сам блок BARRIER (на случай если replacedState не сработал)
        if (b.type == Material.BARRIER) {
            // Проверяем все механизмы на этой локации
            val clickedLoc = baseLoc.clone()
            clickedLoc.yaw = 0f
            clickedLoc.pitch = 0f
            
            // Проверяем mixing station
            if (stations.containsKey(clickedLoc)) {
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
        

        event.isCancelled = true
        
        // Устанавливаем кулдаун после успешного размещения
        cooldownManager?.setCooldown(event.player)
        
        baseLoc.yaw = 0f
        baseLoc.pitch = 0f

        val st = MixingStationState(baseLoc)
        stations[baseLoc] = st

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
            b.type = Material.BARRIER
        })
        if (event.player.gameMode != org.bukkit.GameMode.CREATIVE) {
            val itemType = inHand.type
            val itemIdToCheck = typeId
            val expectedAmount = inHand.amount
            Bukkit.getScheduler().runTask(plugin, Runnable {
                val itemInHand = event.player.inventory.itemInMainHand
                if (itemInHand != null && itemInHand.type == itemType) {
                    val currentId = items.readId(itemInHand)?.lowercase()
                    if (currentId == itemIdToCheck && itemInHand.amount == expectedAmount) {
                        if (itemInHand.amount > 1) {
                            itemInHand.amount = itemInHand.amount - 1
                        } else {
                            event.player.inventory.setItemInMainHand(null)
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
            val loc = b.location.clone().apply {
                yaw = 0f
                pitch = 0f
            }
            val st = stations[loc]
            if (st != null) {
                event.isCancelled = true
                // Отменяем обработку при ломании блока
                st.processing = false
                st.processProgressTicks = 0
                st.processTotalTicks = 0
                st.mixStartTime = null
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
                    
                    // Проверяем mixing station
                    if (stations.containsKey(clickedLoc)) {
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
            
            if (typeId == "mixing_station") {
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
                     val message = if (isRussian()) {
                         getMessage("machinePlacementDeniedRegion") ?: "&cВы не можете размещать механизмы в чужих регионах!"
                     } else {
                         "&cYou cannot place machines in other players' regions!"
                     }
                     event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(message))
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
                    
                    // Проверяем mixing station
                    if (stations.containsKey(clickedLoc)) {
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
                
                if (targetBlock.type != Material.AIR && !targetBlock.type.isSolid) {
                    return
                }
                
                // baseLoc уже объявлен выше (строка 1389), используем его
                // Защита от дюпа: проверяем, что механизм уже не существует в этом месте
                if (stations.containsKey(baseLoc)) {
                    event.isCancelled = true
                    return
                }
                
                
                event.isCancelled = true
                
                // Устанавливаем кулдаун после успешного размещения
                cooldownManager?.setCooldown(event.player)
                
                val st = MixingStationState(baseLoc)
                stations[baseLoc] = st
                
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
        val loc = clicked.location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        val st = stations[loc] ?: return

        // Проверка прав на взаимодействие
        if (plugin.regionProtection?.canInteractMachine(event.player, loc) == false) {
             event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cВы не можете взаимодействовать с механизмами в чужих регионах!"))
             event.isCancelled = true
             return
        }

        if (event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            event.isCancelled = true
            open(event.player, clicked)
        } else if (event.action == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onArmorStandInteract(event: PlayerInteractEntityEvent) {
        if (event.rightClicked !is ArmorStand) return
        val asd = event.rightClicked as ArmorStand
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = asd.location.block.location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        val st = stations[base] ?: return
        
        // Проверка прав на взаимодействие
        if (plugin.regionProtection?.canInteractMachine(event.player, base) == false) {
             event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cВы не можете взаимодействовать с механизмами в чужих регионах!"))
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
        event.isCancelled = true
        open(event.player, base.block)
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onArmorStandInteractPrecise(event: PlayerInteractAtEntityEvent) {
        if (event.rightClicked !is ArmorStand) return
        val asd = event.rightClicked as ArmorStand
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = event.rightClicked.location.block.location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        val st = stations[base] ?: return
        
        // Проверка прав на взаимодействие
        if (plugin.regionProtection?.canInteractMachine(event.player, base) == false) {
             event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cВы не можете взаимодействовать с механизмами в чужих регионах!"))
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
        event.isCancelled = true
        open(event.player, base.block)
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onArmorStandManipulate(event: org.bukkit.event.player.PlayerArmorStandManipulateEvent) {
        val asd = event.rightClicked
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = asd.location.block.location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        // Проверяем, что это действительно механизм
        val st = stations[base] ?: return

        // Проверка прав на взаимодействие
        if (plugin.regionProtection?.canInteractMachine(event.player, base) == false) {
             event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cВы не можете взаимодействовать с механизмами в чужих регионах!"))
             event.isCancelled = true
             return
        }
        // Запрещаем манипуляции только с арморстендами механизмов
        event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.NORMAL)
    fun onArmorStandDamage(event: EntityDamageByEntityEvent) {
        if (event.entity !is ArmorStand) return
        val asd = event.entity as ArmorStand
        if (!asd.scoreboardTags.contains(STAND_TAG)) return
        val base = asd.location.block.location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        // Проверка прав на разрушение
        val damager = event.damager
        if (damager is Player) {
            // Всегда проверяем права на разрушение через regionProtection
            val canBreak = plugin.regionProtection?.canBreakMachine(damager, base) ?: true
            
            if (!canBreak) {
                 damager.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cВы не можете ломать механизмы в чужих регионах!"))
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

        val st = stations.remove(base) ?: return
        event.isCancelled = true
        // Убираем предмет, чтобы не дропнуть вторую копию
        runCatching { asd.equipment.helmet = null }
        val player = event.damager as? Player
        // Вызываем dropAll через планировщик, чтобы предметы точно выпали
        Bukkit.getScheduler().runTask(plugin, Runnable {
            dropAll(st)
            base.block.type = Material.AIR
            removeStand(base)
            markChunkDirty(base)
            // Отменяем обработку
            st.processing = false
            st.mixStartTime = null
            val lockedPlayer = st.lockedByPlayer
            st.lockedByPlayer = null
            if (lockedPlayer != null) {
                playerLocks.remove(lockedPlayer)
            }
        })
    }

    @EventHandler
    fun onInventoryDrag(event: InventoryDragEvent) {
        val top = event.view.topInventory
        val holder = top.holder as? MixingStationHolder ?: return
        val st = stations[holder.loc] ?: return
        val player = event.whoClicked as? Player ?: return
        
        val topSize = top.size
        
        // Проверяем, не пытаются ли перетащить предмет в слот компонента (21)
        // Блокируем drag для защиты от дупа (как было раньше)
        for (slot in event.rawSlots) {
            if (slot < topSize) {
                event.isCancelled = true
                return
            }
        }
        
        Bukkit.getScheduler().runTask(plugin, Runnable {
            syncStateFromInventory(top, st)
            markChunkDirty(holder.loc)
        })
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onInventoryClick(event: InventoryClickEvent) {
        val top = event.view.topInventory
        val holder = top.holder as? MixingStationHolder ?: return
        val st = stations[holder.loc] ?: return
        
        // Проверка блокировки игрока и установка, если не установлена
        val player = event.whoClicked as? Player ?: return
        if (st.lockedByPlayer != null && st.lockedByPlayer != player.uniqueId) {
            event.isCancelled = true
            return
        }
        // Устанавливаем lockedByPlayer, если он не установлен
        if (st.lockedByPlayer == null) {
            st.lockedByPlayer = player.uniqueId
            playerLocks[player.uniqueId] = holder.loc
        }

        val rawSlot = event.rawSlot
        val topSize = top.size
        
        // Полностью блокируем shift-click и hotbar swap (иначе можно утащить декор)
        if (event.isShiftClick || event.hotbarButton >= 0) {
            event.isCancelled = true
            return
        }

        if (rawSlot < topSize) {
            val allowedSlots = setOf(SLOT_DRUG, SLOT_COMPONENT, SLOT_RESULT, SLOT_MIX_BUTTON)
            if (!allowedSlots.contains(rawSlot)) {
                event.isCancelled = true
                return
            }
            // Блокируем клик по кнопке смешивания (обрабатываем отдельно)
            if (rawSlot == SLOT_MIX_BUTTON) {
                event.isCancelled = true
                // Если смешивание не начато - запускаем его
                if (st.mixStartTime == null) {
                    Bukkit.getScheduler().runTask(plugin, Runnable {
                        syncStateFromInventory(top, st)
                        if (startMixing(st)) {
                            syncOpenInventories(st)
                            markChunkDirty(holder.loc.chunk)
                        }
                    })
                }
                return
            }
            if (rawSlot == SLOT_RESULT && event.cursor != null && event.cursor!!.type != Material.AIR) {
                event.isCancelled = true
            }
            // Блокируем извлечение результата, если он заблокирован
            if (rawSlot == SLOT_RESULT && st.outputLocked) {
                event.isCancelled = true
            }
        }
        
        Bukkit.getScheduler().runTask(plugin, Runnable {
            // Синхронизируем инвентарь
            syncStateFromInventory(top, st)
            // Убеждаемся, что lockedByPlayer установлен (может быть установлен при открытии GUI или при клике)
            if (st.lockedByPlayer == null) {
                st.lockedByPlayer = player.uniqueId
                playerLocks[player.uniqueId] = holder.loc
            }
            // Обновляем GUI
            syncOpenInventories(st)
            markChunkDirty(holder.loc.chunk)
        })
    }

    @EventHandler
    fun onInventoryClose(event: InventoryCloseEvent) {
        val holder = event.inventory.holder as? MixingStationHolder ?: return
        val st = stations[holder.loc] ?: return
        syncStateFromInventory(event.inventory, st)
        markChunkDirty(holder.loc)
        // Снимаем блокировку при закрытии (если игрок не обрабатывает)
        if (!st.processing) {
            st.lockedByPlayer = null
            playerLocks.remove(event.player.uniqueId)
        }
    }

    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        // Отменяем обработку при выходе игрока
        val playerLoc = playerLocks.remove(event.player.uniqueId) ?: return
        val st = stations[playerLoc] ?: return
        if (st.lockedByPlayer == event.player.uniqueId) {
            st.processing = false
            st.processProgressTicks = 0
            st.processTotalTicks = 0
            st.mixStartTime = null
            st.lockedByPlayer = null
            // Закрываем GUI если открыт
            event.player.closeInventory()
        }
    }

    private class MixingStationHolder(val loc: Location) : InventoryHolder {
        override fun getInventory(): Inventory = Bukkit.createInventory(this, INV_SIZE)
    }

    private fun isFiller(item: ItemStack?): Boolean {
        if (item == null) return false
        if (item.type != Material.BLACK_STAINED_GLASS_PANE) return false
        val meta = item.itemMeta
        return meta != null && " " == meta.displayName
    }

    private fun canStartMixing(st: MixingStationState): Boolean {
        // Новая схема не использует кнопку/прогресс
        return false
    }

    private fun getMixedComponentIds(item: ItemStack): List<String> {
        val meta = item.itemMeta ?: return emptyList()
        val raw = meta.persistentDataContainer.get(MIXED_COMPONENT_IDS_KEY, PersistentDataType.STRING) ?: return emptyList()
        return raw.split(";").mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }.distinct()
    }
    
    private fun setMixedComponentIds(item: ItemStack, ids: List<String>) {
        val meta = item.itemMeta ?: return
        meta.persistentDataContainer.set(MIXED_COMPONENT_IDS_KEY, PersistentDataType.STRING, ids.joinToString(";"))
        item.itemMeta = meta
    }
    
    private fun buildRecipeKey(drugId: String, quality: Quality, componentIds: List<String>): String {
        val comps = componentIds.map { it.lowercase() }.distinct().sorted().joinToString("+")
        return "${drugId.lowercase()}|${quality.name}|$comps"
    }
    
    private fun applyNamedDisplay(item: ItemStack, baseDisplayName: String, customName: String) {
        val meta = item.itemMeta ?: return
        
        // Используем конфиг, если он есть
        val displayNameTemplate = if (mixedItemsConfig != null) {
            mixedItemsConfig?.getString("display_name", "{base_display_name} \"{custom_name}\"") 
                ?: "{base_display_name} \"{custom_name}\""
        } else {
            "{base_display_name} \"{custom_name}\""
        }
        
        val displayName = displayNameTemplate
            .replace("{base_display_name}", baseDisplayName)
            .replace("{custom_name}", customName)
        
        meta.setDisplayName("${ChatColor.RESET}${Color.cc(displayName)}")
        item.itemMeta = meta
    }
    
    private fun formatQualityDisplay(quality: Quality): String {
        return when (quality) {
            Quality.LQ -> "${ChatColor.RED}${quality.displayName}"
            Quality.MQ -> "${ChatColor.YELLOW}${quality.displayName}"
            Quality.HQ -> "${ChatColor.GREEN}${quality.displayName}"
            Quality.LEGENDARY -> Color.cc("&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е")
        }
    }
    
    private fun rebuildMixedLore(item: ItemStack, baseDisplayName: String, purity: Double?, quality: Quality, componentIds: List<String>, authorName: String?, customName: String? = null) {
        val meta = item.itemMeta ?: return
        val ru = isRussian()
        val itemId = items.readId(item)
        
        val lore = if (mixedItemsConfig != null) {
            buildLoreFromConfig(baseDisplayName, purity, quality, componentIds, authorName, itemId, customName, ru)
        } else {
            buildDefaultLore(baseDisplayName, purity, quality, componentIds, authorName, itemId, ru)
        }
        
        meta.lore = lore
        item.itemMeta = meta
    }
    
    private fun buildLoreFromConfig(baseDisplayName: String, purity: Double?, quality: Quality, componentIds: List<String>, authorName: String?, itemId: String?, customName: String?, ru: Boolean): List<String> {
        val config = mixedItemsConfig ?: return buildDefaultLore(baseDisplayName, purity, quality, componentIds, authorName, itemId, ru)
        val lore = mutableListOf<String>()
        
        // Получаем значения для плейсхолдеров
        val category = itemId?.let { plugin.substanceIndexV2.byItemId(it)?.category }
            ?: (if (ru) "Другое" else "Other")
        val purityText = purity?.let { "&b${String.format("%.1f", it)}" } ?: "&b?"
        val qualityText = formatQualityDisplay(quality)
        
        // Создаем список компонентов
        val componentNames = componentIds.map { cid ->
            val compItem = items.build(cid, 1)
            val compDisplayName = compItem?.itemMeta?.displayName
            ChatColor.stripColor(compDisplayName ?: cid) ?: (compDisplayName ?: cid)
        }
        
        val componentListText = componentNames.joinToString("\n") { compName ->
            val componentLineTemplate = config.getString("component_line", "&7- &f{component}") ?: "&7- &f{component}"
            componentLineTemplate.replace("{component}", compName)
        }
        
        // Обрабатываем author_line
        val authorLineTemplate = config.getString("author_line", "&7Автор: &f{author}") ?: "&7Автор: &f{author}"
        val authorLine = if (!authorName.isNullOrBlank()) {
            authorLineTemplate.replace("{author}", authorName)
        } else {
            "" // Пустая строка, если автора нет
        }
        
        // Обрабатываем component_section
        val componentSectionLines = if (componentIds.isNotEmpty()) {
            val componentSectionList = config.getStringList("component_section")
            componentSectionList.map { line ->
                line.replace("{component_list}", componentListText)
            }
        } else {
            emptyList<String>()
        }
        
        // Обрабатываем основной lore
        val loreTemplate = config.getStringList("lore")
        for (line in loreTemplate) {
            // Если строка содержит только {author_line}
            if (line.trim() == "{author_line}") {
                if (authorLine.isNotBlank()) {
                    lore.add(Color.cc(authorLine))
                }
                continue
            }
            
            // Если строка содержит только {component_section}
            if (line.trim() == "{component_section}") {
                if (componentSectionLines.isNotEmpty()) {
                    for (sectionLine in componentSectionLines) {
                        lore.add(Color.cc(sectionLine))
                    }
                }
                continue
            }
            
            // Обычная строка с плейсхолдерами
            var processedLine = line
                .replace("{category}", category)
                .replace("{purity}", purityText)
                .replace("{quality}", qualityText)
                .replace("{drug}", itemId ?: "?")
                .replace("{drug_name}", baseDisplayName)
                .replace("{base_display_name}", baseDisplayName)
                .replace("{custom_name}", customName ?: "")
                .replace("{components}", componentNames.joinToString(", "))
                .replace("{author_line}", authorLine)
            
            // Заменяем {component_section} на все строки секции
            if (processedLine.contains("{component_section}")) {
                val sectionText = componentSectionLines.joinToString("\n")
                processedLine = processedLine.replace("{component_section}", sectionText)
            }
            
            // Добавляем строку
            lore.add(Color.cc(processedLine))
        }
        
        return lore
    }
    
    private fun buildDefaultLore(baseDisplayName: String, purity: Double?, quality: Quality, componentIds: List<String>, authorName: String?, itemId: String?, ru: Boolean): List<String> {
        val lore = mutableListOf<String>()
        
        val category = itemId?.let { plugin.substanceIndexV2.byItemId(it)?.category }
            ?: (if (ru) "Другое" else "Other")
        lore.add("${ChatColor.GRAY}${if (ru) "Категория" else "Category"}: ${ChatColor.WHITE}$category")
        
        val purityTextForDisplay = purity?.let { String.format("%.1f", it) } ?: "?"
        lore.add("${ChatColor.GRAY}${if (ru) "Чистота" else "Purity"}: ${ChatColor.AQUA}$purityTextForDisplay% ${ChatColor.GRAY}/ ${formatQualityDisplay(quality)}")

        if (!authorName.isNullOrBlank()) {
            lore.add("${ChatColor.GRAY}${if (ru) "Автор" else "Author"}: ${ChatColor.WHITE}$authorName")
        }
        
        if (componentIds.isNotEmpty()) {
            lore.add("")
            lore.add("${ChatColor.GRAY}${if (ru) "Смешано с" else "Mixed with"}:")
            for (cid in componentIds) {
                val compName = items.build(cid, 1)?.itemMeta?.displayName
                    ?: cid
                lore.add("${ChatColor.GRAY}- ${ChatColor.WHITE}${ChatColor.stripColor(compName) ?: compName}")
            }
        }
        
        return lore
    }

    private fun syncStateFromInventory(source: Inventory, st: MixingStationState) {
        for (i in st.inv.indices) {
            if (i == SLOT_MIX_BUTTON) continue // Не синхронизируем слот кнопки/часов
            val it = source.getItem(i)
            st.inv[i] = if (isFiller(it)) null else it?.clone()
        }
    }

    private fun spawnStand(loc: Location, st: MixingStationState) {
        val b = loc.block
        if (b.type != Material.BARRIER) {
            b.type = Material.BARRIER
        }
        DisplayStandUtils.removeAllDisplayStands(loc, STAND_TAG)
        // Используем CropItemFactory для правильного NBT (включая качество MQ)
        val display = cropItemFactory.createRegistryItem("mixing_station", Quality.MQ, 1, isRussian()) ?: return
        val asd = DisplayStandUtils.spawnDisplayStand(loc, display, STAND_TAG)
        if (asd != null) {
            st.standId = asd.uniqueId
        }
    }

    private fun removeStand(loc: Location) {
        DisplayStandUtils.removeDisplayStand(loc, STAND_TAG)
    }

    private fun dropAll(st: MixingStationState) {
        val loc = st.location
        for (i in st.inv.indices) {
            // Пропускаем декоративные слоты (10 - синее стекло, 12 - красное стекло, 15 и 33 - белое стекло, SLOT_MIX_BUTTON - кнопка/часы)
            if (i == 10 || i == 12 || i == 16 || i == SLOT_MIX_BUTTON || i == 34) continue
            val it = st.inv[i] ?: continue
            if (isFiller(it)) continue
            loc.world?.dropItemNaturally(loc, it)
        }
        val machine = cropItemFactory.createRegistryItem("mixing_station", Quality.MQ, 1, isRussian())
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
            meta.setDisplayName("${ChatColor.GOLD}${if (ru) "Станция Смешивания" else "Mixing Station"}")
            meta.lore = listOf("${ChatColor.GRAY}${if (ru) "Механизм для смешивания лекарств" else "Machine for mixing drugs"}")
            stack.itemMeta = meta
        }
        return stack
    }

    private fun startNamingProcess(player: Player, state: MixingStationState) {
        // Запускаем процесс именования через CustomDrugNamingManager
        plugin.logger.info("startNamingProcess вызван для игрока ${player.name}, pendingNaming=${state.pendingNaming != null}, outputLocked=${state.outputLocked}")
        if (plugin.customDrugNamingManager == null) {
            plugin.logger.warning("customDrugNamingManager равен null!")
            return
        }
        plugin.customDrugNamingManager?.startNaming(player, state)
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

        for ((loc, st) in stations) {
            if (loc.world?.uid != worldUid) continue
            if ((loc.blockX shr 4) != cx || (loc.blockZ shr 4) != cz) continue
            val node = "${loc.blockX},${loc.blockY},${loc.blockZ}"
            yaml.set("$node.progress", st.processProgressTicks)
            yaml.set("$node.progressTotal", st.processTotalTicks)
            yaml.set("$node.processing", st.processing)
            yaml.set("$node.lockedBy", st.lockedByPlayer?.toString())
            yaml.set("$node.outputLocked", st.outputLocked)
            yaml.set("$node.pendingNamingPlayer", st.pendingNamingPlayer?.toString())
            yaml.set("$node.machineInstanceUUID", st.machineInstanceUUID.toString())
            st.lastStateUpdate = System.currentTimeMillis() // Обновляем timestamp при сохранении
            yaml.set("$node.lastStateUpdate", st.lastStateUpdate)
            if (st.mixStartTime != null) {
                yaml.set("$node.mixStartTime", st.mixStartTime)
            }
            // Сохраняем pendingNaming как сериализованный ItemStack
            if (st.pendingNaming != null) {
                yaml.set("$node.pendingNaming", st.pendingNaming)
            }
            // Сохраняем timestamp инвентаря для проверки роллбэка
            yaml.set("$node.inventoryTimestamp", System.currentTimeMillis())
            for (i in st.inv.indices) {
                if (st.inv[i] != null) {
                    yaml.set("$node.inv.$i", st.inv[i])
                }
            }
        }

        try {
            yaml.save(file)
            if (saveDebug) {
                plugin.logger.info("[MixingStationSave] $ckey")
            }
        } catch (ex: IOException) {
            plugin.logger.warning("Failed to save mixing station chunk: ${ex.message}")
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
        for (node in yaml.getKeys(false)) {
            val coords = node.split(",")
            if (coords.size != 3) continue
            val x = coords[0].toIntOrNull() ?: continue
            val y = coords[1].toIntOrNull() ?: continue
            val z = coords[2].toIntOrNull() ?: continue
            val loc = Location(world, x.toDouble(), y.toDouble(), z.toDouble()).apply {
                yaw = 0f
                pitch = 0f
            }
            val mt = loc.block.type
            if (mt != Material.BARRIER) continue

            val st = MixingStationState(loc)
            st.processProgressTicks = yaml.getInt("$node.progress", 0)
            st.processTotalTicks = yaml.getInt("$node.progressTotal", 0)
            st.processing = yaml.getBoolean("$node.processing", false)
            val lockedByStr = yaml.getString("$node.lockedBy")
            if (lockedByStr != null) {
                try {
                    st.lockedByPlayer = UUID.fromString(lockedByStr)
                    // Восстанавливаем playerLocks из persisted lockedByPlayer
                    if (st.lockedByPlayer != null) {
                        playerLocks[st.lockedByPlayer!!] = loc
                    }
                } catch (e: Exception) {
                    // Игнорируем невалидный UUID
                }
            }
            st.outputLocked = yaml.getBoolean("$node.outputLocked", false)
            val pendingNamingPlayerStr = yaml.getString("$node.pendingNamingPlayer")
            if (pendingNamingPlayerStr != null) {
                try {
                    st.pendingNamingPlayer = UUID.fromString(pendingNamingPlayerStr)
                } catch (e: Exception) {
                    // Игнорируем невалидный UUID
                }
            }
            val machineUUIDStr = yaml.getString("$node.machineInstanceUUID")
            if (machineUUIDStr != null) {
                try {
                    st.machineInstanceUUID = UUID.fromString(machineUUIDStr)
                } catch (e: Exception) {
                    // Генерируем новый UUID если невалидный
                    st.machineInstanceUUID = UUID.randomUUID()
                }
            }
            st.lastStateUpdate = yaml.getLong("$node.lastStateUpdate", System.currentTimeMillis())
            
            // Загружаем mixStartTime
            if (yaml.contains("$node.mixStartTime")) {
                val savedMixStartTime = yaml.getLong("$node.mixStartTime")
                // Проверяем, не истекло ли время смешивания
                val elapsed = System.currentTimeMillis() - savedMixStartTime
                if (elapsed >= MIXING_DURATION_SECONDS * 1000L) {
                    // Время истекло - сбрасываем, tick() обработает это при следующем вызове
                    st.mixStartTime = null
                    st.processing = false
                    // Выполняем смешивание сразу
                    performMixing(st)
                } else {
                    st.mixStartTime = savedMixStartTime
                    st.processing = true
                }
            }
            
            // Загружаем pendingNaming
            st.pendingNaming = yaml.getItemStack("$node.pendingNaming")

            val invSec = yaml.getConfigurationSection("$node.inv")
            val inventoryTimestamp = yaml.getLong("$node.inventoryTimestamp", st.lastStateUpdate)
            
            // Проверка роллбэка: если состояние старше инвентаря - отменяем процесс
            if (inventoryTimestamp > st.lastStateUpdate) {
                // Роллбэк обнаружен - отменяем процесс и очищаем выход
                st.processing = false
                st.processProgressTicks = 0
                st.processTotalTicks = 0
                st.outputLocked = false
                st.pendingNaming = null
                st.pendingNamingPlayer = null
                st.mixStartTime = null
                st.lastStateUpdate = System.currentTimeMillis()
            }
            
            if (invSec != null) {
                for (key in invSec.getKeys(false)) {
                    val idx = key.toIntOrNull() ?: continue
                    if (idx in 0 until st.inv.size) {
                        val item = yaml.getItemStack("$node.inv.$key")
                        
                        // Проверка безопасности: если outputLocked и предмет без имени - удаляем
                        if (idx == SLOT_RESULT && st.outputLocked && item != null) {
                            val meta = item.itemMeta
                            val displayName = meta?.displayName
                            // Проверяем, есть ли подтвержденное имя (не пустое и не дефолтное)
                            val hasConfirmedName = !displayName.isNullOrBlank() && 
                                                   displayName != "Неименованное вещество" &&
                                                   !displayName.contains("§7Неименованное") &&
                                                   !displayName.contains("§e") // Проверяем, что имя не временное
                            if (!hasConfirmedName) {
                                // Удаляем незаименованный предмет - он не должен быть в выходном слоте
                                continue // Пропускаем установку этого предмета
                            }
                        }
                        
                        st.inv[idx] = item
                    }
                }
            }
            
            // Финальная проверка после загрузки: если outputLocked но предмет в слоте без имени - удаляем
            val resultItem = st.inv[SLOT_RESULT]
            if (st.outputLocked && resultItem != null) {
                val meta = resultItem.itemMeta
                val displayName = meta?.displayName
                val hasConfirmedName = !displayName.isNullOrBlank() && 
                                       displayName != "Неименованное вещество" &&
                                       !displayName.contains("§7Неименованное")
                if (!hasConfirmedName) {
                    // Предмет без имени не должен быть в выходном слоте
                    st.inv[SLOT_RESULT] = null
                    st.outputLocked = false
                    st.pendingNaming = null
                    st.pendingNamingPlayer = null
                }
            }

            stations[loc] = st
            // Сохраняем для вызова на главном потоке
            val locToEnsure = loc.clone()
            val stToEnsure = st
            // Вызываем ensureStand на главном потоке, так как он использует getNearbyEntities
            Bukkit.getScheduler().runTask(plugin, Runnable {
                ensureStand(locToEnsure, stToEnsure)
            })
        }
    }

    private fun ensureStand(loc: Location, st: MixingStationState) {
        val b = loc.block
        if (b.type != Material.BARRIER) {
            b.type = Material.BARRIER
        }
        val existing = DisplayStandUtils.findDisplayStand(loc, STAND_TAG)
        if (existing == null) {
            spawnStand(loc, st)
        }
    }


    fun shutdown() {
        for (loc in stations.keys) {
            markChunkDirty(loc)
        }
        flushDirty()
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
}

