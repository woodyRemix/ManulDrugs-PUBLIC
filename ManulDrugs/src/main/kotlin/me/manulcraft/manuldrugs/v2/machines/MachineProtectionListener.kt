package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.bukkit.event.inventory.InventoryType

/**
 * Защита машин от дупа через хопперы и поршни
 */
class MachineProtectionListener(
    private val plugin: ManulDrugsPlugin
) : Listener {
    
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onHopperMove(event: InventoryMoveItemEvent) {
        val destination = event.destination
        val source = event.source
        
        // Блокируем перемещение предметов в/из машин через хопперы
        if (isMachineInventory(destination) || isMachineInventory(source)) {
            event.isCancelled = true
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPistonExtend(event: BlockPistonExtendEvent) {
        // Блокируем расширение поршня, если он пытается сдвинуть машину
        for (block in event.blocks) {
            if (isMachineBlock(block)) {
                event.isCancelled = true
                return
            }
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPistonRetract(event: BlockPistonRetractEvent) {
        // Блокируем втягивание поршня, если он пытается сдвинуть машину
        for (block in event.blocks) {
            if (isMachineBlock(block)) {
                event.isCancelled = true
                return
            }
        }
    }
    
    private fun isMachineInventory(inventory: org.bukkit.inventory.Inventory): Boolean {
        val holder = inventory.holder
        // Проверяем по имени класса, так как holders - приватные классы
        val holderClassName = holder?.javaClass?.name ?: return false
        return holderClassName.contains("CauldronHolder") ||
               holderClassName.contains("LabFurnaceHolder") ||
               holderClassName.contains("LaboratoryHolder") ||
               holderClassName.contains("SynthHolder") ||
               holderClassName.contains("MixingStationHolder") ||
               holder is BrickPressGui ||
               holderClassName.contains("HashishPressGui")
    }
    
    private fun isMachineBlock(block: Block): Boolean {
        if (block.type != Material.BARRIER) return false
        val loc = block.location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        return plugin.isMachineLocation(loc)
    }
}

