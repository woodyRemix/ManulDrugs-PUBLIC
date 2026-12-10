package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import org.bukkit.Material
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack

/**
 * Блокирует использование предметов плагина в крафте, размещении блоков и других действиях
 */
class PluginItemProtectionListener(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry
) : Listener {

    /**
     * Проверяет, является ли предмет предметом плагина
     */
    private fun isPluginItem(item: ItemStack?): Boolean {
        if (item == null || item.type == Material.AIR) return false
        return items.readId(item) != null
    }

    /**
     * Блокирует размещение предметов плагина как блоков
     * ИСКЛЮЧЕНИЕ: механизмы плагина (гроубокс, стол сушки, пресс) можно размещать
     * 
     * Приоритет LOW, чтобы не мешать другим обработчикам (например, GrowboxListener)
     * ignoreCancelled = true, чтобы не обрабатывать уже отмененные события
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val item = event.itemInHand
        if (item == null) return
        
        // Проверяем только если это предмет плагина
        if (!isPluginItem(item)) return
        
        val itemId = items.readId(item) ?: return
        
        // ИСКЛЮЧЕНИЕ: механизмы плагина можно размещать - пропускаем их
        val allowedMechanisms = setOf(
            "growbox",
            "dryer",
            "hashish_press",
            "brick_press",
            "mixing_station",
            "laboratory",
            "lab_furnace",
            "drug_cauldron",
            "crystal_synthesizer"
        )
        if (itemId.lowercase() in allowedMechanisms) {
            // Разрешаем размещение механизмов - они обрабатываются в соответствующих менеджерах (HIGHEST приоритет)
            return
        }
        
        // Блокируем размещение других предметов плагина как блоков
        event.isCancelled = true
        event.player.sendMessage(Color.cc("&cЭтот предмет нельзя размещать!"))
    }
    
    /**
     * Блокирует использование предметов плагина для размещения блоков (ведра, блоки и т.д.)
     * ИСКЛЮЧЕНИЕ: механизмы плагина (гроубокс, стол сушки, пресс) можно размещать
     * 
     * Приоритет LOW, чтобы не мешать другим обработчикам (например, GrowboxListener)
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = false)
    fun onPlayerInteract(event: PlayerInteractEvent) {
        val item = event.item ?: return
        
        // Проверяем только если это предмет плагина
        if (!isPluginItem(item)) return
        
        val itemId = items.readId(item)
        
        // ИСКЛЮЧЕНИЕ: механизмы плагина можно размещать - пропускаем их
        val allowedMechanisms = setOf(
            "growbox",
            "dryer",
            "hashish_press",
            "brick_press",
            "mixing_station",
            "laboratory",
            "lab_furnace",
            "drug_cauldron",
            "crystal_synthesizer"
        )
        if (itemId?.lowercase() in allowedMechanisms) {
            // Разрешаем размещение механизмов - они обрабатываются в соответствующих менеджерах
            return
        }
        
        // Если событие уже было обработано (например, механизм был установлен), не блокируем
        if (event.isCancelled) {
            return
        }
        
        // Блокируем размещение блоков (ведра воды, лавы, блоки и т.д.)
        if (event.action == Action.RIGHT_CLICK_BLOCK) {
            val material = item.type
            
            // Блокируем ведра (вода, лава, молоко)
            if (material == Material.WATER_BUCKET || 
                material == Material.LAVA_BUCKET || 
                material == Material.MILK_BUCKET ||
                material == Material.BUCKET) {
                event.isCancelled = true
                event.player.sendMessage(Color.cc("&cЭтот предмет нельзя использовать для размещения!"))
                return
            }
            
            // Блокируем размещение блоков
            if (material.isBlock) {
                event.isCancelled = true
                event.player.sendMessage(Color.cc("&cЭтот предмет нельзя размещать!"))
                return
            }
        }
        
        // Блокируем использование на воздухе (например, выливание ведра)
        if (event.action == Action.RIGHT_CLICK_AIR) {
            val material = item.type
            
            if (material == Material.WATER_BUCKET || 
                material == Material.LAVA_BUCKET || 
                material == Material.MILK_BUCKET) {
                event.isCancelled = true
                event.player.sendMessage(Color.cc("&cЭтот предмет нельзя использовать!"))
                return
            }
        }
    }

    /**
     * Блокирует использование предметов плагина как топливо в печи
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onFurnaceBurn(event: org.bukkit.event.inventory.FurnaceBurnEvent) {
        val fuel = event.fuel
        if (isPluginItem(fuel)) {
            event.isCancelled = true
        }
    }

    /**
     * Блокирует использование предметов плагина в качестве ингредиентов в печи
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onFurnaceSmelt(event: org.bukkit.event.inventory.FurnaceSmeltEvent) {
        val source = event.source
        if (isPluginItem(source)) {
            event.isCancelled = true
        }
    }

    /**
     * Блокирует использование предметов плагина в качестве ингредиентов в варочной стойке
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBrew(event: org.bukkit.event.inventory.BrewEvent) {
        val contents = event.contents
        for (i in 0 until contents.size) {
            val item = contents.getItem(i)
            if (isPluginItem(item)) {
                event.isCancelled = true
                return
            }
        }
    }

    /**
     * Блокирует использование предметов плагина в качестве ингредиентов в коптильне, камнерезке и т.д.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    fun onInventoryClick(event: org.bukkit.event.inventory.InventoryClickEvent) {
        // Пропускаем клики в инвентаре игрока
        if (event.clickedInventory == event.whoClicked.inventory) {
            return
        }
        
        // Проверяем только если это не наш GUI
        val holder = event.inventory.holder
        if (holder != null) {
            // Пропускаем наши GUI (гроубокс, стол сушки, пресс и т.д.)
            val holderClass = holder.javaClass.name
            if (holderClass.contains("manulcraft.manuldrugs")) {
                return
            }
        }
        
        // Проверяем кликнутый предмет
        val clicked = event.currentItem
        if (isPluginItem(clicked)) {
            // Если это печь, коптильня, камнерезка и т.д., блокируем
            val inventory = event.inventory
            if (inventory.type == org.bukkit.event.inventory.InventoryType.FURNACE ||
                inventory.type == org.bukkit.event.inventory.InventoryType.SMOKER ||
                inventory.type == org.bukkit.event.inventory.InventoryType.BLAST_FURNACE ||
                inventory.type == org.bukkit.event.inventory.InventoryType.BREWING) {
                event.isCancelled = true
                event.whoClicked.sendMessage(Color.cc("&cПредметы плагина нельзя использовать в этой машине!"))
                return
            }
        }
        
        // Проверяем курсор
        val cursor = event.cursor
        if (isPluginItem(cursor)) {
            val inventory = event.inventory
            if (inventory.type == org.bukkit.event.inventory.InventoryType.FURNACE ||
                inventory.type == org.bukkit.event.inventory.InventoryType.SMOKER ||
                inventory.type == org.bukkit.event.inventory.InventoryType.BLAST_FURNACE ||
                inventory.type == org.bukkit.event.inventory.InventoryType.BREWING) {
                event.isCancelled = true
                event.whoClicked.sendMessage(Color.cc("&cПредметы плагина нельзя использовать в этой машине!"))
                return
            }
        }
    }
}

