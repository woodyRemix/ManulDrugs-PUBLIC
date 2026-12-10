package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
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
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack

/**
 * Обработчик взаимодействий с кирпичными прессами
 */
class BrickPressListener(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val brickPressManager: BrickPressManager,
) : Listener {
    
    // Храним UUID игроков, которые имеют открытый GUI (для защиты от дупа)
    private val openGuis = mutableSetOf<java.util.UUID>()
    
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val item = event.itemInHand
        if (item == null) return
        val typeId = items.readId(item)?.lowercase()
        
        if (typeId == "brick_press") {
            val block = event.blockPlaced
            val baseLoc = block.location.clone()
            
            // Normalize key (strip yaw/pitch) so lookups by block work
            baseLoc.yaw = 0f
            baseLoc.pitch = 0f
            
            // ПЕРВАЯ ПРОВЕРКА: Проверяем, не существует ли уже ЛЮБОЙ механизм на этой локации
            if (plugin.isMachineLocation(baseLoc)) {
                event.isCancelled = true
                val msg = plugin.messages.get("machinePlacementDeniedOnMachine")
                if (msg.isNotEmpty()) {
                    event.player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(msg))
                }
                return
            }
            
            // ВТОРАЯ ПРОВЕРКА: Запрещаем размещение НА любой механизм (BARRIER блок)
            val blockAgainst = event.blockAgainst
            if (blockAgainst != null && blockAgainst.type == Material.BARRIER) {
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
            val targetLocation = block.location
            if (plugin.regionProtection?.canPlaceMachine(event.player, targetLocation) == false) {
                 event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете размещать механизмы в чужих регионах!")
                 event.isCancelled = true
                 return
            }
            
            // Проверяем, не существует ли уже механизм на этой локации (тот же тип)
            if (brickPressManager.getPress(baseLoc) != null) {
                event.isCancelled = true
                event.player.sendMessage(plugin.messages.get("machinePlacementDeniedOnMachine"))
                return
            }
            
            // Запрещаем размещение на существующем механизме (BARRIER блок)
            val replacedState = event.blockReplacedState
            if (replacedState != null && replacedState.type == Material.BARRIER) {
                event.isCancelled = true
                return
            }
            
            // Также проверяем, является ли сам блок BARRIER
            if (block.type == Material.BARRIER) {
                // Проверяем все механизмы на этой локации
                val clickedLoc = baseLoc.clone()
                
                // Проверяем brick press
                if (brickPressManager.getPress(clickedLoc) != null) {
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
                
                // Если блок BARRIER, но не нашли механизм - все равно блокируем
                event.isCancelled = true
                return
            }
            
            
            // Проверяем, что над блоком есть воздух для размещения ArmorStand
            val locationAbove = baseLoc.clone().add(0.0, 1.0, 0.0)
            val blockAbove = locationAbove.block
            
            if (blockAbove.type != Material.AIR) {
                event.player.sendMessage(Color.cc("&cНедостаточно места для установки пресса!"))
                event.isCancelled = true
                return
            }
            
            if (brickPressManager.createPress(baseLoc, event.player.uniqueId, event.player.location.yaw)) {
                // Устанавливаем кулдаун после успешного размещения
                cooldownManager?.setCooldown(event.player)
                // Отменяем событие, чтобы стандартный блок не установился
                event.isCancelled = true
                // Устанавливаем BARRIER блок вручную через планировщик (после обработки события)
                org.bukkit.Bukkit.getScheduler().runTask(plugin, Runnable {
                    block.type = Material.BARRIER
                })
                // Убираем предмет из инвентаря вручную через планировщик (чтобы избежать двойного снятия)
                if (event.player.gameMode != org.bukkit.GameMode.CREATIVE) {
                    val item = event.itemInHand
                    org.bukkit.Bukkit.getScheduler().runTask(plugin, Runnable {
                        val itemInHand = event.player.inventory.itemInMainHand
                        if (itemInHand != null && itemInHand.type == item?.type && items.readId(itemInHand)?.lowercase() == "brick_press") {
                            if (itemInHand.amount > 1) {
                                itemInHand.amount = itemInHand.amount - 1
                            } else {
                                event.player.inventory.setItemInMainHand(null)
                            }
                        }
                    })
                }
            } else {
                event.isCancelled = true
                event.player.sendMessage(Color.cc("&cЗдесь уже есть пресс!"))
            }
        }
    }
    
    @EventHandler
    fun onBlockBreak(event: BlockBreakEvent) {
        val block = event.block
        if (block.type != Material.BARRIER) return
        // Нормализуем локацию (yaw = 0, pitch = 0) для поиска
        val loc = block.location.clone()
        loc.yaw = 0f
        loc.pitch = 0f
        
        // Проверяем пресс
        val pressData = brickPressManager.getPress(loc)
        if (pressData != null) {
            // Блокируем ломание BARRIER блока - механизм должен ломаться через ArmorStand
            event.isCancelled = true
            return
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onArmorStandDamage(event: EntityDamageByEntityEvent) {
        val entity = event.entity
        if (entity !is org.bukkit.entity.ArmorStand) return
        val asd = entity
        
        // Проверяем пресс
        if (asd.scoreboardTags.contains("mdg_brick_press_display")) {
            // Нормализуем локацию (yaw = 0, pitch = 0) для поиска
            val loc = asd.location.block.location.clone()
            loc.yaw = 0f
            loc.pitch = 0f
            
            val pressData = brickPressManager.getPress(loc) ?: return

            if (event.damager !is Player) return
            val player = event.damager as Player

            // Проверка прав на разрушение
            if (plugin.regionProtection?.canBreakMachine(player, loc) == false) {
                 event.isCancelled = true
                 return
            }

            // Если событие было отменено WorldGuard, но мы разрешаем - разрешаем событие
            if (event.isCancelled) {
                event.isCancelled = false
            }

            event.isCancelled = true
            // Убираем предмет, чтобы не дропнуть вторую копию
            runCatching { asd.equipment.helmet = null }
            // Выкидываем все предметы из пресса через планировщик
            Bukkit.getScheduler().runTask(plugin, Runnable {
                brickPressManager.dropAll(loc, pressData)
                brickPressManager.removePress(loc)
                loc.block.type = Material.AIR
            })
            player.sendMessage(Color.cc("&aКирпичный пресс удален!"))
            return
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onBlockInteract(event: PlayerInteractEvent) {
        // Проверяем только ПКМ и ЛКМ по блоку
        if (event.action != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK && 
            event.action != org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) {
            return
        }
        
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
                    
                    // Проверяем brick press
                    val pressData = brickPressManager.getPress(clickedLoc)
                    if (pressData != null) {
                        handleOpenBrickPress(player, pressData)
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
                        
                        // Dryer
                        try {
                            plugin.javaClass.getDeclaredField("dryerManager").let { field ->
                                field.isAccessible = true
                                val manager = field.get(plugin)
                                if (manager != null) {
                                    val dryersField = manager.javaClass.getDeclaredField("dryers")
                                    dryersField.isAccessible = true
                                    val dryers = dryersField.get(manager) as? Map<*, *>
                                    if (dryers?.containsKey(clickedLoc) == true) {
                                        val openMethod = manager.javaClass.getMethod("open", org.bukkit.entity.Player::class.java, org.bukkit.block.Block::class.java)
                                        openMethod.invoke(manager, player, clicked)
                                        event.isCancelled = true
                                        return
                                    }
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
                    }
                    // Если это BARRIER блок, но мы не нашли механизм или GUI — всё равно блокируем размещение «на него»
                    event.isCancelled = true
                    return
                }
            }
            
            if (typeId == "brick_press") {
                val clicked = event.clickedBlock ?: return
                val face = event.blockFace
                val targetBlock = clicked.getRelative(face)
                
                // ПЕРВАЯ ПРОВЕРКА: Проверяем, не существует ли уже ЛЮБОЙ механизм на этой локации
                // или не пытаемся ли мы поставить НА механизм
                val baseLocForCheck = targetBlock.location.clone().apply {
                    yaw = 0f
                    pitch = 0f
                }
                val clickedLocForCheck = clicked.location.clone().apply {
                    yaw = 0f
                    pitch = 0f
                }
                
                if (plugin.isMachineLocation(baseLocForCheck) || plugin.isMachineLocation(clickedLocForCheck) || clicked.type == Material.BARRIER) {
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
                val targetLocation = clicked.getRelative(face).location
                if (plugin.regionProtection?.canPlaceMachine(event.player, targetLocation) == false) {
                     event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете размещать механизмы в чужих регионах!")
                     event.isCancelled = true
                     return
                }
                
                // Проверяем, что над блоком есть воздух для размещения ArmorStand
                val locationAbove = targetBlock.location.clone().add(0.0, 1.0, 0.0)
                val blockAbove = locationAbove.block
                
                if (blockAbove.type != Material.AIR) {
                    event.player.sendMessage(Color.cc("&cНедостаточно места для установки пресса!"))
                    event.isCancelled = true
                    return
                }
                
                val baseLoc = targetBlock.location.clone()
                
                event.isCancelled = true
                
                baseLoc.yaw = 0f
                baseLoc.pitch = 0f
                
                if (brickPressManager.createPress(baseLoc, event.player.uniqueId, event.player.location.yaw)) {
                    // Устанавливаем кулдаун после успешного размещения
                    cooldownManager?.setCooldown(event.player)
                    Bukkit.getScheduler().runTask(plugin, Runnable {
                        targetBlock.type = Material.BARRIER
                    })
                    
                    if (event.player.gameMode != org.bukkit.GameMode.CREATIVE) {
                        val itemInHand = player.inventory.itemInMainHand
                        val itemType = itemInHand.type
                        val itemIdToCheck = typeId
                        val expectedAmount = itemInHand.amount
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
                } else {
                    event.player.sendMessage(Color.cc("&cЗдесь уже есть пресс!"))
                }
                return
            }
        }
        
        // Обработка взаимодействия с размещенным механизмом
        if (event.clickedBlock == null) return
        if (event.clickedBlock!!.type != Material.BARRIER) return
        // Нормализуем локацию (yaw = 0, pitch = 0) для поиска
        val loc = event.clickedBlock!!.location.clone()
        loc.yaw = 0f
        loc.pitch = 0f
        
        // Проверяем пресс
        val pressData = brickPressManager.getPress(loc)
        if (pressData != null) {
            if (event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
                event.isCancelled = true
                handleOpenBrickPress(event.player, pressData)
            } else if (event.action == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) {
                // ЛКМ - не отменяем, чтобы сработал BlockBreakEvent
            }
            return
        }
    }
    
    @EventHandler
    fun onInteract(event: PlayerInteractEntityEvent) {
        if (event.rightClicked !is org.bukkit.entity.ArmorStand) return
        val asd = event.rightClicked as org.bukkit.entity.ArmorStand
        
        // Проверяем пресс
        if (asd.scoreboardTags.contains("mdg_brick_press_display")) {
            // Нормализуем локацию (yaw = 0, pitch = 0) для поиска
            val loc = asd.location.block.location.clone()
            loc.yaw = 0f
            loc.pitch = 0f
            
            val pressData = brickPressManager.getPress(loc) ?: return
            
            // Проверка прав на взаимодействие
            if (plugin.regionProtection?.canInteractMachine(event.player, loc) == false) {
                 event.isCancelled = true
                 return
            }

            event.isCancelled = true
            handleOpenBrickPress(event.player, pressData)
            return
        }
    }
    
    @EventHandler
    fun onInteractPrecise(event: PlayerInteractAtEntityEvent) {
        if (event.rightClicked !is org.bukkit.entity.ArmorStand) return
        val asd = event.rightClicked as org.bukkit.entity.ArmorStand
        
        // Проверяем пресс
        if (asd.scoreboardTags.contains("mdg_brick_press_display")) {
            // Нормализуем локацию (yaw = 0, pitch = 0) для поиска
            val loc = event.rightClicked.location.block.location.clone()
            loc.yaw = 0f
            loc.pitch = 0f
            
            val pressData = brickPressManager.getPress(loc) ?: return
            
            // Проверка прав на взаимодействие
            if (plugin.regionProtection?.canInteractMachine(event.player, loc) == false) {
                 event.isCancelled = true
                 return
            }

            event.isCancelled = true
            handleOpenBrickPress(event.player, pressData)
            return
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onInventoryClick(event: InventoryClickEvent) {
        val holder = event.inventory.holder
        
        // Обрабатываем ТОЛЬКО если открыт GUI пресса
        if (holder !is BrickPressGui) {
            return
        }
        
        val gui = holder
        val rawSlot = event.rawSlot
        val topSize = event.view.topInventory.size
        
        // Защита от дупа: блокируем shift-click, number-key swap, drag
        if (event.isShiftClick || event.hotbarButton >= 0) {
            // Разрешаем shift-click только в игровой инвентарь (не в GUI)
            if (rawSlot < topSize) {
                event.isCancelled = true
                return
            }
        }
        
        // Блокируем клики по фоновым панелям
        val clickedItem = event.currentItem
        if (clickedItem != null && isFiller(clickedItem)) {
            event.isCancelled = true
            return
        }
        
        // Блокируем клики по кнопке пресса (обрабатывается отдельно)
        if (rawSlot == BrickPressGui.SLOT_PRESS_BUTTON) {
            val item = event.currentItem
            // Если в слоте есть реальный предмет (не кнопка), то это выход - не обрабатываем как кнопку
            val isButton = item == null || item.type == Material.CHEST || 
                          (item?.hasItemMeta() == true && item.itemMeta?.displayName?.contains("Прессовать") == true)
            
            if (isButton) {
                event.isCancelled = true
                // Выполняем прессование синхронно
                if (gui.performPress()) {
                    gui.saveItems()
                    brickPressManager.saveAll()
                }
                return
            }
        }
        
        // Блокируем клики по выходному слоту с курсором
        if (rawSlot == BrickPressGui.SLOT_OUTPUT && event.cursor != null && event.cursor!!.type != Material.AIR) {
            event.isCancelled = true
            return
        }
        
        // Разрешаем клики только во входные слоты или выходной слот (для извлечения)
        if (rawSlot < topSize) {
            if (rawSlot !in BrickPressGui.INPUT_SLOTS && rawSlot != BrickPressGui.SLOT_OUTPUT && rawSlot != BrickPressGui.SLOT_PRESS_BUTTON) {
                event.isCancelled = true
                return
            }
            
            // Разрешаем класть предметы во входные слоты (валидация происходит при прессовании)
            // Блокируем только явно неподходящие предметы (fillers, воздух)
            val cursor = event.cursor
            if (rawSlot in BrickPressGui.INPUT_SLOTS && cursor != null && cursor.type != Material.AIR) {
                // Проверяем, что это не filler
                if (cursor.type == Material.GRAY_STAINED_GLASS_PANE || 
                    cursor.type == Material.BLACK_STAINED_GLASS_PANE) {
                    event.isCancelled = true
                    return
                }
                // Разрешаем любые другие предметы (валидация будет в canPress/performPress)
            }
        }
        
        // Обновляем кнопку пресса после клика
        org.bukkit.Bukkit.getScheduler().runTask(plugin, Runnable {
            gui.updatePressButton()
        })
    }
    
    @EventHandler
    fun onInventoryDrag(event: InventoryDragEvent) {
        val holder = event.inventory.holder
        
        if (holder !is BrickPressGui) {
            return
        }
        
        // Блокируем drag в GUI (защита от дупа)
        val topSize = event.view.topInventory.size
        for (slot in event.rawSlots) {
            if (slot < topSize) {
                event.isCancelled = true
                return
            }
        }
    }
    
    @EventHandler
    fun onInventoryClose(event: InventoryCloseEvent) {
        val holder = event.inventory.holder
        
        // Сохраняем содержимое при закрытии GUI
        if (holder is BrickPressGui) {
            holder.saveItems()
            brickPressManager.saveAll()
            openGuis.remove(event.player.uniqueId)
        }
    }
    
    
    /**
     * Открывает GUI пресса
     */
    private fun handleOpenBrickPress(player: Player, pressData: BrickPressData) {
        // Защита от дупа: проверяем, не открыт ли уже GUI у игрока
        if (openGuis.contains(player.uniqueId)) {
            return
        }
        
        val gui = BrickPressGui(plugin, items, player, pressData, brickPressManager)
        openGuis.add(player.uniqueId)
        gui.open()
    }
    
    /**
     * Проверяет, является ли предмет фоновым заполнителем
     */
    private fun isFiller(item: ItemStack?): Boolean {
        if (item == null) return false
        if (item.type != Material.GRAY_STAINED_GLASS_PANE && item.type != Material.BLACK_STAINED_GLASS_PANE) return false
        val meta = item.itemMeta
        return meta != null && " " == meta.displayName
    }
}

