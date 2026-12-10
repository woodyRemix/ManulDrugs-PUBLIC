package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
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
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack

/**
 * Обработчик взаимодействий с прессами для гашиша
 */
class HashishPressListener(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val hashishPressManager: HashishPressManager,
) : Listener {
    
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val item = event.itemInHand
        if (item == null) return
        val typeId = items.readId(item)?.lowercase()
        
        if (typeId == "hashish_press") {
            val block = event.blockPlaced
            val baseLoc = block.location.clone()
            
            // Нормализуем локацию для проверки
            baseLoc.yaw = 0f
            baseLoc.pitch = 0f
            
            // Проверяем, не существует ли уже ЛЮБОЙ механизм на этой локации
            if (plugin.isMachineLocation(baseLoc)) {
                event.isCancelled = true
                event.player.sendMessage("${org.bukkit.ChatColor.RED}Нельзя размещать механизмы друг на друге!")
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
            val targetLocation = event.blockPlaced.location
            if (plugin.regionProtection?.canPlaceMachine(event.player, targetLocation) == false) {
                 event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете размещать механизмы в чужих регионах!")
                 event.isCancelled = true
                 return
            }
            
            // Запрещаем размещение на существующем механизме (BARRIER блок)
            // Проверяем блок, который был заменен
            val replacedState = event.blockReplacedState
            if (replacedState != null && replacedState.type == Material.BARRIER) {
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
            
            // Normalize key (strip yaw/pitch) so lookups by block work
            baseLoc.yaw = 0f
            baseLoc.pitch = 0f
            
            if (hashishPressManager.createPress(baseLoc, event.player.uniqueId, event.player.location.yaw)) {
                // Устанавливаем кулдаун после успешного размещения
                cooldownManager?.setCooldown(event.player)
                plugin.logger.info("Hashish press placed at $baseLoc")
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
                        if (itemInHand != null && itemInHand.type == item?.type && items.readId(itemInHand)?.lowercase() == "hashish_press") {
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
        val pressData = hashishPressManager.getPress(loc)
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
        if (asd.scoreboardTags.contains("mdg_hashish_press_display")) {
            // Нормализуем локацию (yaw = 0, pitch = 0) для поиска
            val loc = asd.location.block.location.clone()
            loc.yaw = 0f
            loc.pitch = 0f
            
            val pressData = hashishPressManager.getPress(loc) ?: return

            if (event.damager !is Player) return
            val player = event.damager as Player
            
            // Проверка прав на разрушение
            if (plugin.regionProtection?.canBreakMachine(player, loc) == false) {
                 player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете ломать механизмы в чужих регионах!")
                 event.isCancelled = true
                 return
            }

            // Если событие было отменено WorldGuard, но мы разрешаем - разрешаем событие
            if (event.isCancelled) {
                event.isCancelled = false
            }

            event.isCancelled = true
            // убираем предмет, чтобы не дропнуть вторую копию
            runCatching { asd.equipment.helmet = null }
            // Выкидываем все предметы из пресса через планировщик
            org.bukkit.Bukkit.getScheduler().runTask(plugin, Runnable {
                hashishPressManager.dropAll(loc, pressData)
                hashishPressManager.removePress(loc)
                loc.block.type = Material.AIR
            })
            player.sendMessage(Color.cc("&aПресс для гашиша удален!"))
            return
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onBlockInteract(event: PlayerInteractEvent) {
        // Проверяем только ПКМ и ЛКМ по блоку
        if (event.action != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK && 
            event.action != org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) {
            return
        }
        
        if (event.clickedBlock == null) return
        if (event.clickedBlock!!.type != Material.BARRIER) return
        // Нормализуем локацию (yaw = 0, pitch = 0) для поиска
        val loc = event.clickedBlock!!.location.clone()
        loc.yaw = 0f
        loc.pitch = 0f
        
        // Проверяем пресс
        val pressData = hashishPressManager.getPress(loc)
        if (pressData != null) {
            if (event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
                // Проверка прав на взаимодействие
                if (plugin.regionProtection?.canInteractMachine(event.player, loc) == false) {
                     event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете взаимодействовать с механизмами в чужих регионах!")
                     event.isCancelled = true
                     return
                }
                event.isCancelled = true
                handleOpenHashishPress(event.player, pressData)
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
        if (asd.scoreboardTags.contains("mdg_hashish_press_display")) {
            // Нормализуем локацию (yaw = 0, pitch = 0) для поиска
            val loc = asd.location.block.location.clone()
            loc.yaw = 0f
            loc.pitch = 0f
            
            val pressData = hashishPressManager.getPress(loc) ?: return
            
            // Проверка прав на взаимодействие
            if (plugin.regionProtection?.canInteractMachine(event.player, loc) == false) {
                 event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете взаимодействовать с механизмами в чужих регионах!")
                 event.isCancelled = true
                 return
            }
            
            event.isCancelled = true
            handleOpenHashishPress(event.player, pressData)
            return
        }
    }
    
    @EventHandler
    fun onInteractPrecise(event: PlayerInteractAtEntityEvent) {
        if (event.rightClicked !is org.bukkit.entity.ArmorStand) return
        val asd = event.rightClicked as org.bukkit.entity.ArmorStand
        
        // Проверяем пресс
        if (asd.scoreboardTags.contains("mdg_hashish_press_display")) {
            // Нормализуем локацию (yaw = 0, pitch = 0) для поиска
            val loc = event.rightClicked.location.block.location.clone()
            loc.yaw = 0f
            loc.pitch = 0f
            
            val pressData = hashishPressManager.getPress(loc) ?: return
            
            // Проверка прав на взаимодействие
            if (plugin.regionProtection?.canInteractMachine(event.player, loc) == false) {
                 event.player.sendMessage("${org.bukkit.ChatColor.RED}Вы не можете взаимодействовать с механизмами в чужих регионах!")
                 event.isCancelled = true
                 return
            }
            
            event.isCancelled = true
            handleOpenHashishPress(event.player, pressData)
            return
        }
    }
    
    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        val holder = event.inventory.holder
        
        // Обрабатываем ТОЛЬКО если открыт GUI пресса
        if (holder !is HashishPressGui) {
            return
        }
        
        // Разрешаем свободное перемещение предметов - это просто хранилище
        // Не отменяем событие, чтобы предметы можно было свободно перемещать
    }
    
    @EventHandler
    fun onInventoryClose(event: InventoryCloseEvent) {
        val holder = event.inventory.holder
        
        // Сохраняем содержимое при закрытии GUI
        if (holder is HashishPressGui) {
            holder.saveItems()
            hashishPressManager.saveAll()
        }
    }
    
    
    /**
     * Открывает GUI пресса
     */
    private fun handleOpenHashishPress(player: Player, pressData: HashishPressData) {
        val gui = HashishPressGui(plugin, items, player, pressData, hashishPressManager)
        gui.open()
    }
}

