package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.commands.MdCommand
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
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
import kotlin.math.round

class DryerManager(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cropItemFactory: CropItemFactory,
    private val isRussian: () -> Boolean,
    private val getMessage: (String) -> String,
    private val getRawMessage: (String) -> String
) : Listener {

    private val dryers = HashMap<Location, DryerState>()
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
    
    // Drying recipes: input item -> (output item, dry time seconds, quality upgrade)
    private val dryingRecipes = mapOf(
        "hemp" to Triple("dried_hemp", 30, true),
        "coca_leaves" to Triple("dried_coca", 30, true),
        "tobacco" to Triple("dried_tobacco", 30, true)
    )

    companion object {
        private const val STAND_TAG = "ManulDrugs_Dryer"
        private const val INV_SIZE = 54

        // GUI Layout - Double chest
        private val DRYING_SLOTS = intArrayOf(20, 21, 22, 23, 24, 47, 48, 49, 50, 51)
        private val DECORATION_PLANKS = intArrayOf(1, 10, 19, 28, 37, 46, 7, 16, 25, 34, 43, 52)
        private val DECORATION_STICKS = intArrayOf(2, 3, 4, 5, 6, 29, 30, 31, 32, 33)

        private val EMPTY_SLOT: ItemStack = ItemStack(Material.WHITE_STAINED_GLASS_PANE).apply {
            val meta = itemMeta
            meta?.setDisplayName("${ChatColor.GRAY}Пусто")
            meta?.lore = listOf("${ChatColor.YELLOW}Перемести сюда сырьё")
            itemMeta = meta
        }

        private val FILLER: ItemStack = ItemStack(Material.BLACK_STAINED_GLASS_PANE).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            itemMeta = meta
        }

        private val FILLER_PLANKS: ItemStack = ItemStack(Material.OAK_PLANKS).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            itemMeta = meta
        }

        private val FILLER_STICKS: ItemStack = ItemStack(Material.STICK).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            itemMeta = meta
        }
    }

    init {
        chunksDir = File(plugin.dataFolder, "data-storage/ManulDrugs/dryer-chunks")
        if (!chunksDir.exists()) {
            chunksDir.mkdirs()
        }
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

    fun reload() {
        // Recipes are defined programmatically, no config to reload
    }

    private fun startTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            // Оптимизация: обрабатываем машины по частям (батчинг)
            val allMachines = ArrayList(dryers.values)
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

    private fun tick(state: DryerState) {
        var changed = false
        var isWorking = false

        for (slot in DRYING_SLOTS) {
            val drying = state.dryingSlots[slot]
            if (drying != null && !drying.isDried) {
                isWorking = true
                if (drying.checkDried()) {
                    // Update visual to show dried item
                    updateSlotVisual(state, slot, drying)
                    changed = true

                    // Play done sound when drying is complete (if machine sounds are available)
                    // plugin.getMachineSounds()?.playDone("dryer", state.location)

                    // Play done particles (if machine particles are available)
                    // plugin.getMachineParticles()?.playDone("dryer", state.location)
                } else {
                    // Update progress visual
                    updateSlotVisual(state, slot, drying)
                    changed = true
                }
            }
        }

        // Play work sound at interval if any item is drying (if machine sounds are available)
        // if (isWorking) {
        //     val interval = plugin.getMachineSounds()?.getWorkInterval("dryer") ?: 0.0
        //     val currentTime = System.currentTimeMillis()
        //     if (interval > 0 && (!state.lastSoundTime.containsKey("work") ||
        //                 currentTime - (state.lastSoundTime["work"] ?: 0) >= interval * 1000)) {
        //         plugin.getMachineSounds()?.playWork("dryer", state.location)
        //         state.lastSoundTime["work"] = currentTime
        //     }
        // }

        // Play work particles at interval if any item is drying (if machine particles are available)
        // if (isWorking) {
        //     val particleInterval = plugin.getMachineParticles()?.getWorkInterval("dryer") ?: 0.0
        //     val currentTime = System.currentTimeMillis()
        //     if (particleInterval > 0 && (!state.lastSoundTime.containsKey("work_particle") ||
        //                 currentTime - (state.lastSoundTime["work_particle"] ?: 0) >= particleInterval * 1000)) {
        //         plugin.getMachineParticles()?.playWork("dryer", state.location)
        //         state.lastSoundTime["work_particle"] = currentTime
        //     }
        // }

        if (changed) {
            syncOpenInventories(state)
            markChunkDirty(state.location)
        }
    }

    private fun updateSlotVisual(state: DryerState, slot: Int, drying: DryerState.DryingData) {
        val visual: ItemStack

        if (drying.isDried) {
            // Show final dried product (like LIME_DYE in growbox)
            visual = ItemStack(Material.LIME_DYE)
            val meta = visual.itemMeta ?: return
            val originalQuality = drying.originalQuality
            val newQuality = if (drying.qualityUpgrade) upgradeQuality(originalQuality) else originalQuality

            val dryName = getItemDisplayName(drying.outputItem)
            val newQualityLabel = MdCommand.getQualityDisplayNameForLore(newQuality)
            meta.setDisplayName("${ChatColor.GREEN}$dryName ($newQualityLabel): ГОТОВ")

            val lore = mutableListOf<String>()
            lore.add("${ChatColor.GRAY}Качество: $newQualityLabel")
            lore.add("${ChatColor.RED}Клик, чтобы собрать")
            meta.lore = lore
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
            visual.itemMeta = meta
        } else {
            // Show progress bar using LEATHER_BOOTS like in growbox
            visual = ItemStack(Material.LEATHER_BOOTS)
            val meta = visual.itemMeta ?: return
            val originalQuality = drying.originalQuality
            val futureQuality = if (drying.qualityUpgrade) upgradeQuality(originalQuality) else originalQuality

            val dryName = getItemDisplayName(drying.outputItem)

            val progress = drying.getProgress()
            val progressPercent = round(progress * 100).toInt()
            val progressBar = buildProgressBar(6, progress)
            val originalQualityLabel = MdCommand.getQualityDisplayNameForLore(originalQuality)
            meta.setDisplayName("${ChatColor.GREEN}$dryName ($originalQualityLabel): [$progressBar] $progressPercent%")

            val lore = mutableListOf<String>()
            val futureQualityLabel = MdCommand.getQualityDisplayNameForLore(futureQuality)
            lore.add("${ChatColor.GRAY}Станет: $futureQualityLabel")
            lore.add("${ChatColor.RED}Клик, чтобы убрать")
            meta.lore = lore

            // Set durability for visual progress (like in growbox)
            if (meta is Damageable) {
                val maxDmg = visual.type.maxDurability.toInt()
                val scaled = round((1.0 - progress) * maxDmg).toInt().coerceIn(0, maxDmg)
                meta.damage = scaled
            }

            // Set color (yellow for drying, like in growbox)
            if (meta is LeatherArmorMeta) {
                meta.setColor(Color.fromRGB(255, 255, 0)) // Yellow
            }

            // Hide attributes like in growbox
            meta.addItemFlags(
                ItemFlag.HIDE_ATTRIBUTES,
                ItemFlag.HIDE_DYE,
                ItemFlag.HIDE_UNBREAKABLE
            )

            visual.itemMeta = meta
        }

        state.inv[slot] = visual
    }

    private fun buildProgressBar(length: Int, progress: Double): String {
        var filled = round(progress * length).toInt()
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

    fun open(player: Player, block: Block) {
        val loc = block.location
        var st = dryers[loc]
        if (st == null) {
            val world = loc.world ?: return
            val cx = loc.blockX shr 4
            val cz = loc.blockZ shr 4
            if (world.isChunkLoaded(cx, cz)) {
                loadChunk(world.getChunkAt(cx, cz))
            } else {
                loadChunk(world.name, cx, cz, world.uid)
            }
            st = dryers[loc]
        }
        if (st == null) {
            st = DryerState(loc)
            dryers[loc] = st
        }

        val inv = Bukkit.createInventory(DryerHolder(loc), INV_SIZE, "${ChatColor.GOLD}Сушилка")

        // Fill inventory with current state
        for (i in 0 until INV_SIZE) {
            when {
                isDryingSlot(i) -> {
                    if (st.inv[i] != null) {
                        inv.setItem(i, st.inv[i])
                    } else {
                        inv.setItem(i, EMPTY_SLOT.clone())
                    }
                }
                isDecorationPlanks(i) -> inv.setItem(i, FILLER_PLANKS.clone())
                isDecorationSticks(i) -> inv.setItem(i, FILLER_STICKS.clone())
                else -> inv.setItem(i, FILLER.clone())
            }
        }

        player.openInventory(inv)
        // Обновляем кэш открытых инвентарей
        openInventoriesCache.getOrPut(loc) { mutableSetOf() }.add(player.uniqueId)
    }

    private fun isDryingSlot(slot: Int): Boolean = slot in DRYING_SLOTS

    private fun isDecorationPlanks(slot: Int): Boolean = slot in DECORATION_PLANKS

    private fun isDecorationSticks(slot: Int): Boolean = slot in DECORATION_STICKS

    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        val top = event.view.topInventory
        val player = event.whoClicked as? Player ?: return
        
        // Проверяем DryingTableGui
        val dryingTableManager = plugin.dryingTableManager
        if (dryingTableManager != null && top.holder is me.manulcraft.manuldrugs.v2.crops.growbox.DryingTableGui) {
            val gui = top.holder as me.manulcraft.manuldrugs.v2.crops.growbox.DryingTableGui
            val rawSlot = event.rawSlot
            val clickedItem = event.currentItem
            
            // Блокируем все клики в верхнем инвентаре
            if (rawSlot < top.size) {
                event.isCancelled = true
                
                // Обрабатываем клик через handleClick
                val isRightClick = event.click == org.bukkit.event.inventory.ClickType.RIGHT
                val handled = gui.handleClick(rawSlot, clickedItem, player, isRightClick)
                
                if (handled) {
                    // Обновляем GUI после обработки
                    Bukkit.getScheduler().runTask(plugin, Runnable {
                        gui.refresh()
                    })
                }
            }
            return
        }
        
        // Старая логика для DryerHolder
        if (top.holder !is DryerHolder) return

        val holder = top.holder as DryerHolder
        val st = dryers[holder.loc] ?: return

        val rawSlot = event.rawSlot

        if (rawSlot < INV_SIZE) {
            if (isDryingSlot(rawSlot)) {
                event.isCancelled = true
                handleDryingSlotClick(player, st, rawSlot, event.cursor)
            } else {
                event.isCancelled = true // Block all other slots
            }
        }
    }

    @EventHandler
    fun onInventoryDrag(event: InventoryDragEvent) {
        val top = event.view.topInventory
        // Блокируем любые перетаскивания по GUI стола сушки
        if (top.holder is me.manulcraft.manuldrugs.v2.crops.growbox.DryingTableGui) {
            event.isCancelled = true
            return
        }
        // Старая логика для DryerHolder
        if (top.holder !is DryerHolder) return
        event.isCancelled = true
    }

    private fun handleDryingSlotClick(player: Player, state: DryerState, slot: Int, cursor: ItemStack?) {
        val currentItem = state.inv[slot]
        val drying = state.dryingSlots[slot]

        when {
            drying != null && drying.isDried -> {
                // Harvest dried item
                harvestDriedItem(player, state, slot, drying)
            }
            drying != null -> {
                // Remove drying item
                removeDryingItem(player, state, slot, drying)
            }
            cursor != null && cursor.type != Material.AIR -> {
                // Try to place item for drying
                placeDryingItem(player, state, slot, cursor)
            }
        }

        syncOpenInventories(state)
        markChunkDirty(state.location)
    }

    private fun placeDryingItem(player: Player, state: DryerState, slot: Int, dryingItem: ItemStack) {
        val itemId = items.readId(dryingItem) ?: return

        // Find matching drying recipe
        val recipe = dryingRecipes[itemId] ?: return
        val (outputItem, dryTimeSeconds, qualityUpgrade) = recipe

        // Get original quality BEFORE creating DryingData
        val originalQuality = getItemQuality(dryingItem)

        // Start drying process
        val drying = DryerState.DryingData(itemId, dryTimeSeconds, itemId, outputItem, qualityUpgrade)
        drying.startedTime = System.currentTimeMillis()
        drying.originalQuality = originalQuality
        state.dryingSlots[slot] = drying

        // Store original item for reference
        state.inv[slot] = dryingItem.clone()

        player.playSound(player.location, org.bukkit.Sound.BLOCK_FURNACE_FIRE_CRACKLE, 1.0f, 1.0f)

        // Update visual
        updateSlotVisual(state, slot, drying)

        // Take one item from cursor
        if (dryingItem.amount > 1) {
            dryingItem.amount = dryingItem.amount - 1
        } else {
            player.setItemOnCursor(null)
        }
    }

    private fun harvestDriedItem(player: Player, state: DryerState, slot: Int, drying: DryerState.DryingData) {
        // Use saved original quality
        val originalQuality = drying.originalQuality
        val newQuality = if (drying.qualityUpgrade) upgradeQuality(originalQuality) else originalQuality

        // Create dried item with upgraded quality
        val driedItem = cropItemFactory.createRegistryItem(drying.outputItem, newQuality, 1, isRussian())
        if (driedItem != null) {
            // Check license before giving item
            val cartelManager = plugin.cartel
            if (cartelManager != null) {
                // Try to get drug ID from output item
                val drugId = getDrugIdFromItemId(drying.outputItem)
                if (drugId != null && !cartelManager.hasLicense(player.uniqueId, drugId)) {
                    sendNoLicenseMessage(player)
                    return
                }
            }

            player.inventory.addItem(driedItem)

            // Award rank experience (if rank manager exists)
            // Note: Rank experience system may be handled differently in this version
        } else {
            plugin.logger.warning("Failed to create dried item: ${drying.outputItem}")
        }

        // Clear the slot
        state.dryingSlots.remove(slot)
        state.inv[slot] = EMPTY_SLOT.clone()

        // Play harvest sound
        player.playSound(player.location, org.bukkit.Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.0f)
    }

    private fun removeDryingItem(player: Player, state: DryerState, slot: Int, drying: DryerState.DryingData) {
        // Give back original item with original quality
        val originalQuality = drying.originalQuality
        val originalItem = cropItemFactory.createRegistryItem(drying.inputItem, originalQuality, 1, isRussian())
        if (originalItem != null) {
            player.inventory.addItem(originalItem)
        } else {
            plugin.logger.warning("Failed to create original item: ${drying.inputItem}")
        }

        // Clear the slot
        state.dryingSlots.remove(slot)
        state.inv[slot] = EMPTY_SLOT.clone()

        // Play remove sound
        player.playSound(player.location, org.bukkit.Sound.BLOCK_GRAVEL_BREAK, 1.0f, 1.0f)
    }

    private fun getItemQuality(item: ItemStack?): Quality {
        if (item == null) return Quality.LQ
        return cropItemFactory.getQuality(item) ?: Quality.LQ
    }
    
    private fun getItemDisplayName(itemId: String): String {
        // Try to get display name from items registry
        val item = cropItemFactory.createRegistryItem(itemId, Quality.MQ, 1, isRussian())
        if (item != null && item.itemMeta != null && item.itemMeta!!.displayName != null) {
            // Remove color codes and return clean name
            return item.itemMeta!!.displayName!!.replace(Regex("§[0-9a-fk-or]"), "")
        }
        // Fallback: convert itemId to readable name
        return itemId.split("_").joinToString(" ") { it.replaceFirstChar { char -> char.uppercaseChar() } }
    }

    private fun upgradeQuality(current: Quality): Quality {
        return when (current) {
            Quality.LQ -> Quality.MQ
            Quality.MQ -> Quality.HQ
            Quality.HQ -> Quality.LEGENDARY
            Quality.LEGENDARY -> Quality.LEGENDARY // Stay at highest
        }
    }

    private fun getQualityColor(quality: Quality): String {
        return when (quality) {
            Quality.LQ -> "§c" // Red
            Quality.MQ -> "§e" // Yellow
            Quality.HQ -> "§a" // Green
            Quality.LEGENDARY -> "§d" // Purple/Magenta
        }
    }

    private fun getDrugIdFromItemId(itemId: String): String? {
        // Map item IDs to drug IDs for license checking
        val mapping = mapOf(
            "dried_hemp" to "hemp",
            "dried_coca" to "coca",
            "dried_tobacco" to "tobacco"
        )
        return mapping[itemId.lowercase()]
    }

    @EventHandler
    fun onInventoryClose(event: InventoryCloseEvent) {
        if (event.inventory.holder !is DryerHolder) return
        val holder = event.inventory.holder as DryerHolder
        val st = dryers[holder.loc] ?: return
        markChunkDirty(st.location)
        // Удаляем игрока из кэша открытых инвентарей
        openInventoriesCache[holder.loc]?.remove(event.player.uniqueId)
        if (openInventoriesCache[holder.loc]?.isEmpty() == true) {
            openInventoriesCache.remove(holder.loc)
        }
    }

    private fun syncOpenInventories(st: DryerState) {
        // Оптимизация: используем кэш вместо сканирования всех игроков
        val cachedPlayers = openInventoriesCache[st.location] ?: return
        for (uuid in cachedPlayers) {
            val p = Bukkit.getPlayer(uuid) ?: continue
            if (!p.isOnline) continue
            val inv = p.openInventory.topInventory
            if (inv != null && inv.holder is DryerHolder) {
                val h = inv.holder as DryerHolder
                if (h.loc == st.location) {
                    // Update drying slots
                    for (slot in DRYING_SLOTS) {
                        if (st.inv[slot] != null) {
                            inv.setItem(slot, st.inv[slot])
                        } else {
                            inv.setItem(slot, EMPTY_SLOT.clone())
                        }
                    }
                }
            }
        }
    }

    // Public methods for machine installer
    fun getDryers(): Map<Location, DryerState> = dryers

    fun spawnStandPublic(loc: Location, st: DryerState) {
        spawnStand(loc, st)
    }

    fun markChunkDirtyPublic(chunk: Chunk) {
        markChunkDirty(chunk)
    }

    fun saveChunkPublic(chunk: Chunk) {
        saveChunk(chunk)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val inHand = event.itemInHand
        if (inHand == null) return
        val typeId = items.readId(inHand)?.lowercase()
        if (typeId != "dryer" && typeId != "drying_table") return

        val b = event.block
        val baseLoc = b.location.clone()
        baseLoc.yaw = 0f
        baseLoc.pitch = 0f

        // ПЕРВАЯ ПРОВЕРКА: Проверяем, не существует ли уже ЛЮБОЙ механизм на этой локации
        // или не пытаемся ли мы поставить НА механизм
        val blockAgainst = event.blockAgainst
        val clickedLoc = if (blockAgainst != null) normalizeLoc(blockAgainst.location) else null
        
        // Проверяем локацию самого блока и локацию блока, на который ставим
        if (plugin.isMachineLocation(baseLoc) || (clickedLoc != null && plugin.isMachineLocation(clickedLoc)) || (blockAgainst != null && blockAgainst.type == Material.BARRIER)) {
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
             event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете размещать механизмы в чужих регионах!")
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
            
            // Проверяем dryer
            if (dryers.containsKey(clickedLoc)) {
                event.isCancelled = true
                return
            }
            
            // Проверяем другие механизмы через plugin (аналогично другим менеджерам)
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

        val st = DryerState(baseLoc)
        dryers[baseLoc] = st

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
                    val currentId = items.readId(itemInHand)?.lowercase()
                    if (currentId == itemIdToCheck && itemInHand.amount == expectedAmount) {
                        // Предмет все еще в руке - уменьшаем количество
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
            val loc = normalizeLoc(b.location)
            // Если это наша сушилка — ломаем только через стойку, блокируем дроп тут
            if (dryers.containsKey(loc)) {
                event.isCancelled = true
                return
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
                    val clickedLoc = normalizeLoc(clicked.location)
                    
                    // Проверяем DryingTable
                    val dryingTableManager = plugin.dryingTableManager
                    if (dryingTableManager != null) {
                        val dryingTable = dryingTableManager.getDryingTable(clickedLoc)
                        if (dryingTable != null) {
                            // Открываем DryingTableGui
                            val gui = me.manulcraft.manuldrugs.v2.crops.growbox.DryingTableGui(
                                plugin,
                                items,
                                player,
                                dryingTable,
                                dryingTableManager,
                                plugin.cropItemFactory
                            )
                            gui.open()
                            event.isCancelled = true
                            return
                        }
                    }

                    // Проверяем dryer (старая версия)
                    if (dryers.containsKey(clickedLoc)) {
                        open(player, clicked)
                        event.isCancelled = true
                        return
                    }
                    
                    // Проверяем другие механизмы через plugin
                    if (plugin.isMachineLocation(clickedLoc)) {
                        // Пытаемся открыть GUI других механизмов
                        try {
                            // Drug cauldron
                            plugin.javaClass.getDeclaredField("drugCauldronManager").let { field ->
                                field.isAccessible = true
                                val manager = field.get(plugin)
                                if (manager != null) {
                                    val cauldronsField = manager.javaClass.getDeclaredField("cauldrons")
                                    cauldronsField.isAccessible = true
                                    val cauldrons = cauldronsField.get(manager) as? Map<*, *>
                                    if (cauldrons?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(manager, player, clicked)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                            // Laboratory
                            plugin.javaClass.getDeclaredField("laboratoryManager").let { field ->
                                field.isAccessible = true
                                val manager = field.get(plugin)
                                if (manager != null) {
                                    val labsField = manager.javaClass.getDeclaredField("labs")
                                    labsField.isAccessible = true
                                    val labs = labsField.get(manager) as? Map<*, *>
                                    if (labs?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(manager, player, clicked)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                            // Crystal synthesizer
                            plugin.javaClass.getDeclaredField("crystalSynthesizerManager").let { field ->
                                field.isAccessible = true
                                val manager = field.get(plugin)
                                if (manager != null) {
                                    val synthsField = manager.javaClass.getDeclaredField("synths")
                                    synthsField.isAccessible = true
                                    val synths = synthsField.get(manager) as? Map<*, *>
                                    if (synths?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getDeclaredMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.Location::class.java)
                                        openMethod.isAccessible = true
                                        openMethod.invoke(manager, player, clickedLoc)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                            // Lab furnace
                            plugin.javaClass.getDeclaredField("labFurnaceManager").let { field ->
                                field.isAccessible = true
                                val manager = field.get(plugin)
                                if (manager != null) {
                                    val furnacesField = manager.javaClass.getDeclaredField("furnaces")
                                    furnacesField.isAccessible = true
                                    val furnaces = furnacesField.get(manager) as? Map<*, *>
                                    if (furnaces?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(manager, player, clicked)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                        // Mixing station
                        plugin.mixingStationManager?.let { manager ->
                            val stationsField = manager.javaClass.getDeclaredField("stations")
                            stationsField.isAccessible = true
                            val stations = stationsField.get(manager) as? Map<*, *>
                            if (stations?.containsKey(clickedLoc) == true) {
                                val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                openMethod.invoke(manager, player, clicked)
                                event.isCancelled = true
                                return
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

                        // Brick press
                        try {
                            val brickPressManagerField = plugin.javaClass.getDeclaredField("brickPressManager")
                            brickPressManagerField.isAccessible = true
                            val brickPressManager = brickPressManagerField.get(plugin)
                            if (brickPressManager != null) {
                                val pressesField = brickPressManager.javaClass.getDeclaredField("presses")
                                pressesField.isAccessible = true
                                val presses = pressesField.get(brickPressManager) as? Map<*, *>
                                if (presses?.containsKey(clickedLoc) == true) {
                                    val pressData = presses[clickedLoc]
                                    if (pressData != null) {
                                        val brickPressListenerField = plugin.javaClass.getDeclaredField("brickPressListener")
                                        brickPressListenerField.isAccessible = true
                                        val brickPressListener = brickPressListenerField.get(plugin)
                                        if (brickPressListener != null) {
                                            val handleOpenMethod = brickPressListener.javaClass.getDeclaredMethod("handleOpenBrickPress", org.bukkit.entity.Player::class.java, pressData.javaClass)
                                            handleOpenMethod.isAccessible = true
                                            handleOpenMethod.invoke(brickPressListener, player, pressData)
                                            event.isCancelled = true
                                            return
                                        }
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                            // Growbox
                            plugin.growboxManager?.let { manager ->
                                val field = manager.javaClass.getDeclaredField("growboxes")
                                field.isAccessible = true
                                val growboxes = field.get(manager) as? Map<*, *>
                                if (growboxes?.containsKey(clickedLoc) == true) {
                                    val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                    openMethod.invoke(manager, player, clicked)
                                    event.isCancelled = true
                                    return
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }
                    }
                    // Если это BARRIER блок, но мы не нашли механизм или GUI — всё равно блокируем размещение «на него»
                    event.isCancelled = true
                    return
                }
            }
            
            // Обработка размещения механизма (только открытие GUI существующего)
            val isDryer = typeIdMain == "dryer" || typeIdMain == "drying_table" || typeIdOff == "dryer" || typeIdOff == "drying_table"
            if (isDryer) {
                if (event.isCancelled) return
                
                val clicked = event.clickedBlock ?: return
                val face = event.blockFace
                val targetBlock = clicked.getRelative(face)
                
                val baseLocForCheck = normalizeLoc(targetBlock.location)
                val clickedLocForCheck = normalizeLoc(clicked.location)
                
                // ПЕРВАЯ ПРОВЕРКА: Проверяем, не существует ли уже ЛЮБОЙ механизм на этой локации
                // (если это НЕ барьер, то есть мы ставим В машину, но сам блок не барьер - тогда блокируем)
                // Если targetBlock - это BARRIER, мы пропускаем эту проверку, чтобы открыть GUI ниже
                if ((plugin.isMachineLocation(baseLocForCheck) && targetBlock.type != Material.BARRIER) || (plugin.isMachineLocation(clickedLocForCheck) && clicked.type != Material.BARRIER) || (clicked.type == Material.BARRIER)) {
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
                val targetLocation = targetBlock.location
                if (plugin.regionProtection?.canPlaceMachine(event.player, targetLocation) == false) {
                     event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете размещать механизмы в чужих регионах!")
                     event.isCancelled = true
                     return
                }
                
                // Запрещаем размещение на существующем механизме (BARRIER блок) - открываем GUI
                if (targetBlock.type == Material.BARRIER) {
                    val clickedLoc = normalizeLoc(targetBlock.location)
                    
                    // Проверяем DryingTable
                    val dryingTableManager = plugin.dryingTableManager
                    if (dryingTableManager != null) {
                        val dryingTable = dryingTableManager.getDryingTable(clickedLoc)
                        if (dryingTable != null) {
                            val gui = me.manulcraft.manuldrugs.v2.crops.growbox.DryingTableGui(
                                plugin,
                                items,
                                event.player,
                                dryingTable,
                                dryingTableManager,
                                plugin.cropItemFactory
                            )
                            gui.open()
                            event.isCancelled = true
                            return
                        }
                    }

                    // Проверяем dryer (старая версия)
                    if (dryers.containsKey(clickedLoc)) {
                        open(event.player, targetBlock)
                        event.isCancelled = true
                        return
                    }
                    
                    // Проверяем другие механизмы через plugin
                    if (plugin.isMachineLocation(clickedLoc)) {
                        // Пытаемся открыть GUI других механизмов
                        try {
                            // Drug cauldron
                            plugin.javaClass.getDeclaredField("drugCauldronManager").let { field ->
                                field.isAccessible = true
                                val manager = field.get(plugin)
                                if (manager != null) {
                                    val cauldronsField = manager.javaClass.getDeclaredField("cauldrons")
                                    cauldronsField.isAccessible = true
                                    val cauldrons = cauldronsField.get(manager) as? Map<*, *>
                                    if (cauldrons?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(manager, event.player, targetBlock)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                            // Laboratory
                            plugin.javaClass.getDeclaredField("laboratoryManager").let { field ->
                                field.isAccessible = true
                                val manager = field.get(plugin)
                                if (manager != null) {
                                    val labsField = manager.javaClass.getDeclaredField("labs")
                                    labsField.isAccessible = true
                                    val labs = labsField.get(manager) as? Map<*, *>
                                    if (labs?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(manager, event.player, targetBlock)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                            // Crystal synthesizer
                            plugin.javaClass.getDeclaredField("crystalSynthesizerManager").let { field ->
                                field.isAccessible = true
                                val manager = field.get(plugin)
                                if (manager != null) {
                                    val synthsField = manager.javaClass.getDeclaredField("synths")
                                    synthsField.isAccessible = true
                                    val synths = synthsField.get(manager) as? Map<*, *>
                                    if (synths?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getDeclaredMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.Location::class.java)
                                        openMethod.isAccessible = true
                                        openMethod.invoke(manager, event.player, clickedLoc)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                            // Lab furnace
                            plugin.javaClass.getDeclaredField("labFurnaceManager").let { field ->
                                field.isAccessible = true
                                val manager = field.get(plugin)
                                if (manager != null) {
                                    val furnacesField = manager.javaClass.getDeclaredField("furnaces")
                                    furnacesField.isAccessible = true
                                    val furnaces = furnacesField.get(manager) as? Map<*, *>
                                    if (furnaces?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(manager, event.player, targetBlock)
                                        event.isCancelled = true
                                        return
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                        // Mixing station
                        plugin.mixingStationManager?.let { manager ->
                            val stationsField = manager.javaClass.getDeclaredField("stations")
                            stationsField.isAccessible = true
                            val stations = stationsField.get(manager) as? Map<*, *>
                            if (stations?.containsKey(clickedLoc) == true) {
                                val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                openMethod.invoke(manager, event.player, targetBlock)
                                event.isCancelled = true
                                return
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
                                            handleOpenMethod.invoke(hashishPressListener, event.player, pressData)
                                            event.isCancelled = true
                                            return
                                        }
                                    }
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        // Brick press
                        try {
                            val brickPressManagerField = plugin.javaClass.getDeclaredField("brickPressManager")
                            brickPressManagerField.isAccessible = true
                            val brickPressManager = brickPressManagerField.get(plugin)
                            if (brickPressManager != null) {
                                val pressesField = brickPressManager.javaClass.getDeclaredField("presses")
                                pressesField.isAccessible = true
                                val presses = pressesField.get(brickPressManager) as? Map<*, *>
                                if (presses?.containsKey(clickedLoc) == true) {
                                    val pressData = presses[clickedLoc]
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
                            }
                        } catch (e: Exception) { /* Ignore */ }

                        try {
                            // Growbox
                            plugin.growboxManager?.let { manager ->
                                val field = manager.javaClass.getDeclaredField("growboxes")
                                field.isAccessible = true
                                val growboxes = field.get(manager) as? Map<*, *>
                                if (growboxes?.containsKey(clickedLoc) == true) {
                                    val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                    openMethod.invoke(manager, event.player, targetBlock)
                                    event.isCancelled = true
                                    return
                                }
                            }
                        } catch (e: Exception) { /* Ignore */ }
                    }
                    // Если это BARRIER блок, но мы не нашли механизм или GUI — всё равно блокируем размещение «на него»
                    event.isCancelled = true
                    return
                }

                // 2024 Fix: Manual Placement Logic Restored
                event.isCancelled = true
                
                // Устанавливаем кулдаун после успешного размещения
                cooldownManager?.setCooldown(event.player)
                
                // Определяем, какой именно предмет мы размещаем и из какой руки
                val itemInHand = if (typeIdMain == "dryer" || typeIdMain == "drying_table") player.inventory.itemInMainHand else player.inventory.itemInOffHand
                val finalTypeId = if (typeIdMain == "dryer" || typeIdMain == "drying_table") typeIdMain else typeIdOff
                
                // Создаем стол сушки через DryingTableManager
                val dryingTableManager = plugin.dryingTableManager
                if (dryingTableManager != null) {
                    val yaw = event.player.location.yaw
                    
                    if (dryingTableManager.createDryingTable(baseLocForCheck, event.player.uniqueId, yaw)) {
                        Bukkit.getScheduler().runTask(plugin, Runnable {
                            targetBlock.type = Material.BARRIER
                        })
                        
                        // Удаляем предмет из инвентаря после размещения
                        if (event.player.gameMode != org.bukkit.GameMode.CREATIVE) {
                            val itemType = itemInHand?.type
                            val itemIdToCheck = finalTypeId
                            
                            Bukkit.getScheduler().runTask(plugin, Runnable {
                                val currentItemMain = player.inventory.itemInMainHand
                                val currentItemOff = player.inventory.itemInOffHand
                                
                                // Проверяем основную руку
                                if (currentItemMain != null && currentItemMain.type == itemType) {
                                    val currentId = items.readId(currentItemMain)?.lowercase()
                                    if (currentId == itemIdToCheck) {
                                        if (currentItemMain.amount > 1) {
                                            currentItemMain.amount = currentItemMain.amount - 1
                                        } else {
                                            player.inventory.setItemInMainHand(null)
                                        }
                                        return@Runnable
                                    }
                                }
                                
                                // Проверяем второстепенную руку
                                if (currentItemOff != null && currentItemOff.type == itemType) {
                                    val currentId = items.readId(currentItemOff)?.lowercase()
                                    if (currentId == itemIdToCheck) {
                                        if (currentItemOff.amount > 1) {
                                            currentItemOff.amount = currentItemOff.amount - 1
                                        } else {
                                            player.inventory.setItemInOffHand(null)
                                        }
                                    }
                                }
                            })
                        }
                    } else {
                         event.player.sendMessage("${org.bukkit.ChatColor.RED}Не удалось создать стол сушки. Возможно, он уже существует в этом месте.")
                         return
                    }
                } else {
                    // Fallback на старую логику
                    val st = DryerState(baseLocForCheck)
                    dryers[baseLocForCheck] = st
                    
                    val displayLoc = baseLocForCheck.clone()
                    displayLoc.yaw = event.player.location.yaw
                    DisplayStandUtils.removeAllDisplayStands(displayLoc, STAND_TAG)
                    spawnStand(displayLoc, st)
                    
                    markChunkDirty(baseLocForCheck)
                    val world = baseLocForCheck.world ?: return
                    val cx = baseLocForCheck.blockX shr 4
                    val cz = baseLocForCheck.blockZ shr 4
                    if (world.isChunkLoaded(cx, cz)) {
                        saveChunk(world.getChunkAt(cx, cz))
                    } else {
                        saveChunk(world.name, cx, cz, world.uid)
                    }
                    
                    Bukkit.getScheduler().runTask(plugin, Runnable {
                        targetBlock.type = Material.BARRIER
                    })
                    
                    if (event.player.gameMode != org.bukkit.GameMode.CREATIVE) {
                        val itemType = itemInHand?.type
                        val itemIdToCheck = finalTypeId
                        
                        Bukkit.getScheduler().runTask(plugin, Runnable {
                                val currentItemMain = player.inventory.itemInMainHand
                                val currentItemOff = player.inventory.itemInOffHand
                                
                                if (currentItemMain != null && currentItemMain.type == itemType) {
                                    val currentId = items.readId(currentItemMain)?.lowercase()
                                    if (currentId == itemIdToCheck) {
                                        if (currentItemMain.amount > 1) {
                                            currentItemMain.amount = currentItemMain.amount - 1
                                        } else {
                                            player.inventory.setItemInMainHand(null)
                                        }
                                        return@Runnable
                                    }
                                }
                                
                                if (currentItemOff != null && currentItemOff.type == itemType) {
                                    val currentId = items.readId(currentItemOff)?.lowercase()
                                    if (currentId == itemIdToCheck) {
                                        if (currentItemOff.amount > 1) {
                                            currentItemOff.amount = currentItemOff.amount - 1
                                        } else {
                                            player.inventory.setItemInOffHand(null)
                                        }
                                    }
                                }
                        })
                    }
                }
            }
        }

        // Обработка взаимодействия с размещенным механизмом
        if (event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK || event.action == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) {
            val clickedBlock = event.clickedBlock ?: return
            val mt = clickedBlock.type
            if (mt != Material.BARRIER) return
            val loc = normalizeLoc(clickedBlock.location)
            
            // Сначала проверяем DryingTable
            val dryingTableManager = plugin.dryingTableManager
            if (dryingTableManager != null) {
                val dryingTable = dryingTableManager.getDryingTable(loc)
                if (dryingTable != null) {
                    // Проверка прав на взаимодействие
                    if (plugin.regionProtection?.canInteractMachine(event.player, loc) == false) {
                         event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете взаимодействовать с механизмами в чужих регионах!")
                         event.isCancelled = true
                         return
                    }

                    if (event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
                        event.isCancelled = true
                        // Открываем DryingTableGui
                        val gui = me.manulcraft.manuldrugs.v2.crops.growbox.DryingTableGui(
                            plugin,
                            items,
                            event.player,
                            dryingTable,
                            dryingTableManager,
                            plugin.cropItemFactory
                        )
                        gui.open()
                        return
                    }
                }
            }
            
            // Fallback на старую логику для обратной совместимости
            val st = dryers[loc] ?: return

            // Проверка прав на взаимодействие
            if (plugin.regionProtection?.canInteractMachine(event.player, loc) == false) {
                 event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете взаимодействовать с механизмами в чужих регионах!")
                 event.isCancelled = true
                 return
            }

            if (event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
                event.isCancelled = true
                open(event.player, clickedBlock)
            } else if (event.action == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) {
                event.isCancelled = true
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    fun onArmorStandInteract(event: PlayerInteractEntityEvent) {
        if (event.rightClicked !is ArmorStand) return
        val as_ = event.rightClicked as ArmorStand
        if (!as_.scoreboardTags.contains(STAND_TAG)) return
        val base = as_.location.block.location
        // Проверяем, что это действительно механизм
        val st = dryers[base] ?: return

        // Проверка прав на взаимодействие
        if (plugin.regionProtection?.canInteractMachine(event.player, base) == false) {
             event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете взаимодействовать с механизмами в чужих регионах!")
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
        val as_ = event.rightClicked as ArmorStand
        if (!as_.scoreboardTags.contains(STAND_TAG)) return
        val base = event.rightClicked.location.block.location
        val st = dryers[base] ?: return

        // Проверка прав на взаимодействие
        if (plugin.regionProtection?.canInteractMachine(event.player, base) == false) {
             event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете взаимодействовать с механизмами в чужих регионах!")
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

    private fun hasEmeraldWithCustomModelData(armorStand: ArmorStand): Boolean {
        val helmet = armorStand.equipment.helmet ?: return false
        if (helmet.type != Material.EMERALD) return false
        val meta = helmet.itemMeta ?: return false
        val customModelData = meta.customModelData ?: 0
        return customModelData != 0
    }

    @EventHandler(priority = EventPriority.NORMAL)
    fun onArmorStandDamage(event: EntityDamageByEntityEvent) {
        if (event.entity !is ArmorStand) return
        val as_ = event.entity as ArmorStand
        
        // Проверяем DryingTable сначала
        val dryingTableManager = plugin.dryingTableManager
        if (dryingTableManager != null && as_.scoreboardTags.contains("mdg_drying_table_display")) {
            val base = as_.location.block.location.clone()
            base.yaw = 0f
            base.pitch = 0f
            
            // РАННЯЯ ПРОВЕРКА: Если таблицы уже нет в мапе - значит уже обработали, игнорируем
            val dryingTable = dryingTableManager.getDryingTable(base)
            if (dryingTable == null) {
                return // ВАЖНО: возвращаемся, чтобы не обработать как Dryer
            }
            
            if (event.damager is Player) {
                val player = event.damager as Player
                if (plugin.regionProtection?.canBreakMachine(player, base) == false) {
                    player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете ломать механизмы в чужих регионах!")
                    event.isCancelled = true
                    return // ВАЖНО: возвращаемся, чтобы не обработать как Dryer
                }

                // Если событие было отменено WorldGuard, но мы разрешаем - разрешаем событие
                if (event.isCancelled) {
                    event.isCancelled = false
                }

                // Проверяем еще раз после всех проверок (на случай race condition)
                val dryingTable2 = dryingTableManager.getDryingTable(base)
                if (dryingTable2 != null) {
                    event.isCancelled = true
                    // Убираем предмет, чтобы не дропнуть вторую копию
                    runCatching { as_.equipment.helmet = null }
                    // Удаляем из мапы сразу, чтобы второй вызов события не обработал его
                    // Сохраняем данные для dropAll
                    val tableData = dryingTableManager.removeDryingTableFromMap(base)
                    if (tableData != null) {
                        // Выкидываем все предметы из стола сушки через планировщик
                        Bukkit.getScheduler().runTask(plugin, Runnable {
                            dryingTableManager.dropAll(base, tableData)
                            // Удаляем armor stand и блок после dropAll
                            DisplayStandUtils.removeAllDisplayStands(base, "mdg_drying_table_display")
                            base.block.type = Material.AIR
                        })
                    }
                    return // ВАЖНО: возвращаемся, чтобы не обработать как Dryer
                } else {
                    return // ВАЖНО: возвращаемся, чтобы не обработать как Dryer
                }
            } else {
                return // ВАЖНО: возвращаемся, чтобы не обработать как Dryer
            }
        }
        
        // Проверяем старую сушилку (dryer)
        if (!as_.scoreboardTags.contains(STAND_TAG)) {
            return
        }
        val base = as_.location.block.location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        
        // РАННЯЯ ПРОВЕРКА: Если состояния уже нет в мапе - значит уже обработали, игнорируем
        if (!dryers.containsKey(base)) {
            return
        }
        
        // Проверка прав на разрушение
        val damager = event.damager
        if (damager is Player) {
            // Всегда проверяем права на разрушение через regionProtection
            val canBreak = plugin.regionProtection?.canBreakMachine(damager, base) ?: true
            
            if (!canBreak) {
                 damager.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете ломать механизмы в чужих регионах!")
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
        if (!hasEmeraldWithCustomModelData(as_)) {
            return
        }
        
        // Проверяем, существует ли механизм и удаляем его из мапы
        val st = dryers.remove(base)
        if (st == null) {
            return
        }
        event.isCancelled = true
        // убираем предмет, чтобы не дропнуть вторую копию
        runCatching { 
            as_.equipment.helmet = null
        }
        if (event.damager is Player) {
            // Вызываем dropAll через планировщик, чтобы предметы точно выпали
            Bukkit.getScheduler().runTask(plugin, Runnable {
                dropAll(st)
                // Удаляем все манекены, а не только один
                DisplayStandUtils.removeAllDisplayStands(base, STAND_TAG)
                base.block.type = Material.AIR
                markChunkDirty(base)
            })
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onArmorStandDeath(event: EntityDeathEvent) {
        val as_ = event.entity
        if (as_ !is ArmorStand) return
        if (!as_.scoreboardTags.contains(STAND_TAG)) return
        // На всякий случай, если стойка будет убита каким-либо сторонним способом, чистим дроп
        // Очищаем helmet перед очисткой drops, чтобы гарантировать отсутствие дропа
        runCatching { 
            as_.equipment.helmet = null
        }
        event.drops.clear()
    }

    @EventHandler
    fun onChunkLoad(event: ChunkLoadEvent) {
        loadChunk(event.chunk)
    }

    @EventHandler
    fun onChunkUnload(event: ChunkUnloadEvent) {
        // Сохранение делаем асинхронно
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            saveChunk(event.chunk)
        })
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
                saveChunk(w.getChunkAt(cx, cz))
            } else {
                saveChunk(w.name, cx, cz, w.uid)
            }
        }
    }

    private fun markChunkDirty(chunk: Chunk) {
        dirtyChunks[chunkKey(chunk)] = true
    }

    private fun markChunkDirty(worldName: String, cx: Int, cz: Int) {
        dirtyChunks[chunkKey(worldName, cx, cz)] = true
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

    private fun saveChunk(worldName: String, cx: Int, cz: Int, worldUid: UUID) {
        val key = chunkKey(worldName, cx, cz)
        dirtyChunks.remove(key)

        val chunkDryers = dryers.values.filter { st ->
            st.location.world?.uid == worldUid &&
            (st.location.blockX shr 4) == cx &&
            (st.location.blockZ shr 4) == cz
        }

        val file = chunkFile(worldName, cx, cz)
        if (chunkDryers.isEmpty()) {
            if (file.exists()) {
                file.delete()
            }
            return
        }

        val config = YamlConfiguration()
        for ((index, st) in chunkDryers.withIndex()) {
            val path = "dryers.$index"

            config.set("$path.x", st.location.blockX)
            config.set("$path.y", st.location.blockY)
            config.set("$path.z", st.location.blockZ)
            config.set("$path.world", st.location.world?.name)

            if (st.standId != null) {
                config.set("$path.stand-id", st.standId.toString())
            }

            // Save drying data
            for ((slot, data) in st.dryingSlots) {
                val dryPath = "$path.drying.$slot"

                config.set("$dryPath.type", data.dryType)
                config.set("$dryPath.started-time", data.startedTime)
                config.set("$dryPath.dry-time", data.dryTimeSeconds)
                config.set("$dryPath.input-item", data.inputItem)
                config.set("$dryPath.output-item", data.outputItem)
                config.set("$dryPath.quality-upgrade", data.qualityUpgrade)
                config.set("$dryPath.is-dried", data.isDried)
                config.set("$dryPath.original-quality", data.originalQuality.name)
            }
        }

        try {
            config.save(file)
            if (saveDebug) {
                plugin.logger.info("[DryerSave] $key")
            }
        } catch (e: Exception) {
            plugin.logger.warning("Failed to save dryer chunk: ${e.message}")
        }
    }

    private fun loadChunk(chunk: Chunk) {
        loadChunk(chunk.world.name, chunk.x, chunk.z, chunk.world.uid)
    }

    private fun loadChunk(worldName: String, cx: Int, cz: Int, worldUid: UUID) {
        val file = chunkFile(worldName, cx, cz)
        if (!file.exists()) return

        val config = YamlConfiguration.loadConfiguration(file)
        val dryersSection = config.getConfigurationSection("dryers") ?: return

        for (key in dryersSection.getKeys(false)) {
            val section = dryersSection.getConfigurationSection(key) ?: continue

            val x = section.getInt("x")
            val y = section.getInt("y")
            val z = section.getInt("z")
            val world = Bukkit.getWorld(worldUid) ?: continue

            val loc = Location(world, x.toDouble(), y.toDouble(), z.toDouble())
            val st = DryerState(loc)

            val standIdStr = section.getString("stand-id")
            if (standIdStr != null) {
                try {
                    st.standId = UUID.fromString(standIdStr)
                } catch (e: IllegalArgumentException) {
                    // Ignore
                }
            }

            // Load drying data
            val dryingSection = section.getConfigurationSection("drying")
            if (dryingSection != null) {
                for (slotStr in dryingSection.getKeys(false)) {
                    try {
                        val slot = slotStr.toInt()
                        val dryData = dryingSection.getConfigurationSection(slotStr) ?: continue

                        val dryType = dryData.getString("type") ?: continue
                        val startedTime = dryData.getLong("started-time")
                        val dryTime = dryData.getInt("dry-time")
                        val inputItem = dryData.getString("input-item") ?: continue
                        val outputItem = dryData.getString("output-item") ?: continue
                        val qualityUpgrade = dryData.getBoolean("quality-upgrade")
                        val isDried = dryData.getBoolean("is-dried")
                        val originalQualityStr = dryData.getString("original-quality") ?: "LQ"

                        // Parse original quality
                        val originalQuality = try {
                            Quality.valueOf(originalQualityStr)
                        } catch (e: IllegalArgumentException) {
                            Quality.LQ
                        }

                        val data = DryerState.DryingData(dryType, dryTime, inputItem, outputItem, qualityUpgrade)
                        data.startedTime = startedTime
                        data.isDried = isDried
                        data.originalQuality = originalQuality

                        st.dryingSlots[slot] = data

                        // Create visual item
                        updateSlotVisual(st, slot, data)
                    } catch (e: NumberFormatException) {
                        // Ignore
                    }
                }
            }

            dryers[loc] = st
            // Сохраняем для вызова на главном потоке
            val locToEnsure = loc.clone()
            val stToEnsure = st
            // Вызываем ensureStand на главном потоке, так как он использует getNearbyEntities
            Bukkit.getScheduler().runTask(plugin, Runnable {
                ensureStand(locToEnsure, stToEnsure)
            })
        }
    }

    private fun spawnStand(loc: Location, st: DryerState) {
        val b = loc.block
        if (b.type != Material.BARRIER) {
            b.type = Material.BARRIER
        }
        DisplayStandUtils.removeAllDisplayStands(loc, STAND_TAG)
        // Используем CropItemFactory для правильного NBT (включая качество MQ)
        val display = cropItemFactory.createRegistryItem("dryer", Quality.MQ, 1, isRussian()) ?: return
        val asd = DisplayStandUtils.spawnDisplayStand(loc, display, STAND_TAG)
        if (asd != null) {
            st.standId = asd.uniqueId
        }
    }

    private fun removeStand(loc: Location) {
        DisplayStandUtils.removeDisplayStand(loc, STAND_TAG)
    }

    private fun ensureStand(loc: Location, st: DryerState) {
        val b = loc.block
        if (b.type != Material.BARRIER) {
            b.type = Material.BARRIER
        }
        val existing = DisplayStandUtils.findDisplayStand(loc, STAND_TAG)
        if (existing == null) {
            spawnStand(loc, st)
        } else {
            st.standId = existing.uniqueId
        }
    }

    private fun dropAll(st: DryerState) {
        val dropLoc = st.location.clone().add(0.5, 1.0, 0.5)

        for (slot in DRYING_SLOTS) {
            val drying = st.dryingSlots[slot] ?: continue
            val toDrop: ItemStack? = if (drying.isDried) {
                // Drop finished product
                val originalQuality = drying.originalQuality
                val newQuality = if (drying.qualityUpgrade) upgradeQuality(originalQuality) else originalQuality
                cropItemFactory.createRegistryItem(drying.outputItem, newQuality, 1, isRussian())
            } else {
                // Drop original item
                val originalQuality = drying.originalQuality
                cropItemFactory.createRegistryItem(drying.inputItem, originalQuality, 1, isRussian())
            }

            if (toDrop != null && toDrop.type != Material.AIR) {
                dropLoc.world?.dropItemNaturally(dropLoc, toDrop)
            }
        }

        // Drop the machine itself
        // Строго тот же предмет, что выдаётся в CartelShop (используем CropItemFactory для NBT качества + декорирование)
        val machineItem = cropItemFactory.createRegistryItem("dryer", Quality.MQ, 1, isRussian())
        if (machineItem != null) {
            val decorated = decorateMachine(machineItem, isRussian())
            if (decorated != null) {
                dropLoc.world?.dropItemNaturally(dropLoc, decorated)
            }
        }
    }

    private fun decorateMachine(stack: ItemStack?, ru: Boolean): ItemStack? {
        if (stack == null) return null
        val meta = stack.itemMeta
        if (meta != null) {
            // Используем Adventure Component API для полного совпадения NBT
            // С явными флагами форматирования (bold, italic, underlined, strikethrough, obfuscated = false)
            val title = if (ru) "Сушилка" else "Dryer"
            val description = if (ru) "Механизм для сушки растений" else "Machine for drying plants"
            
            // Создаем стиль с явными состояниями всех декораций
            val style = net.kyori.adventure.text.format.Style.style()
                .color(net.kyori.adventure.text.format.NamedTextColor.GOLD)
                .decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .decoration(net.kyori.adventure.text.format.TextDecoration.UNDERLINED, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .decoration(net.kyori.adventure.text.format.TextDecoration.STRIKETHROUGH, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .decoration(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .build()
            
            val grayStyle = net.kyori.adventure.text.format.Style.style()
                .color(net.kyori.adventure.text.format.NamedTextColor.GRAY)
                .decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .decoration(net.kyori.adventure.text.format.TextDecoration.UNDERLINED, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .decoration(net.kyori.adventure.text.format.TextDecoration.STRIKETHROUGH, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .decoration(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED, net.kyori.adventure.text.format.TextDecoration.State.FALSE)
                .build()
            
            // Создаем компоненты с явными стилями
            val titleComponent = net.kyori.adventure.text.Component.text(title).style(style)
            val descriptionComponent = net.kyori.adventure.text.Component.text(description).style(grayStyle)
            
            // Устанавливаем через Adventure API
            meta.displayName(titleComponent)
            meta.lore(listOf(descriptionComponent))
            stack.itemMeta = meta
        }
        return stack
    }

    private fun normalizeLoc(loc: Location): Location {
        val n = loc.clone()
        n.x = n.blockX.toDouble()
        n.y = n.blockY.toDouble()
        n.z = n.blockZ.toDouble()
        n.yaw = 0f
        n.pitch = 0f
        return n
    }

    private fun locKey(loc: Location): String {
        val w = loc.world?.name ?: "null"
        return "$w;${loc.blockX};${loc.blockY};${loc.blockZ}"
    }



    fun shutdown() {
        for (loc in dryers.keys) {
            markChunkDirty(loc)
        }
        flushDirty()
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

    private class DryerHolder(val loc: Location) : InventoryHolder {
        override fun getInventory(): Inventory {
            return Bukkit.createInventory(this, 54)
        }
    }
}

