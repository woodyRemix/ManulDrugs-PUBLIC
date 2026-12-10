package me.manulcraft.manuldrugs.v2.cartel

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent

/**
 * Обработчик событий для GUI картеля
 */
class CartelListener(
    private val plugin: ManulDrugsPlugin,
    private val cartelManager: CartelManager
) : Listener {

    @EventHandler
    fun onInventoryClick(e: InventoryClickEvent) {
        // Проверяем, что инвентарь существует
        val inventory = e.inventory ?: return
        val holder = inventory.holder
        
        // Обрабатываем ТОЛЬКО если открыт один из наших GUI
        // Если holder null или не является нашим GUI - не обрабатываем вообще
        if (holder !is CartelShopGui && holder !is CartelLicenseGui && holder !is CartelOrderGui) {
            // Это не наш GUI - не обрабатываем вообще, позволяем событию проходить дальше
            return
        }
        
        // Если клик был в нижнем инвентаре (инвентаре игрока), разрешаем его
        if (e.clickedInventory == e.whoClicked.inventory) {
            // Разрешаем свободное перемещение в инвентаре игрока
            return
        }
        
        // Обрабатываем только клики в верхнем инвентаре (GUI)
        if (holder is CartelShopGui) {
            if (e.clickedInventory == e.inventory) {
                e.isCancelled = true
                holder.handleClick(e)
            }
        } else if (holder is CartelLicenseGui) {
            if (e.clickedInventory == e.inventory) {
                e.isCancelled = true
                holder.handleClick(e.rawSlot)
            }
        } else if (holder is CartelOrderGui) {
            if (e.rawSlot == 49) {
                e.isCancelled = true
                holder.handleClick(e.rawSlot)
            } else if (holder.order != null && CartelOrderGui.ORDER_SLOTS.contains(e.rawSlot)) {
                // Разрешаем класть предметы в слоты заказа
                e.isCancelled = false
            } else if (e.clickedInventory == e.inventory) {
                e.isCancelled = true
            }
        }
    }

    @EventHandler
    fun onInventoryClose(e: InventoryCloseEvent) {
        // Можно добавить логику при закрытии GUI
    }
}

