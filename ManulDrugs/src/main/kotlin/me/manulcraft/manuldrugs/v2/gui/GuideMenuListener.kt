package me.manulcraft.manuldrugs.v2.gui

import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent

class GuideMenuListener : Listener {
    @EventHandler
    fun onClick(event: InventoryClickEvent) {
        val holder = event.inventory.holder
        if (holder is GuideMenu) {
            event.isCancelled = true
            holder.handleClick(event.rawSlot, event.currentItem)
        }
    }

    @EventHandler
    fun onDrag(event: InventoryDragEvent) {
        if (event.inventory.holder is GuideMenu) {
            event.isCancelled = true
        }
    }
}

