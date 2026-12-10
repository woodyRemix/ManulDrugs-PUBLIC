package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack

/**
 * Simplified GuideMenu - shows items but recipe viewing will be added later.
 */
class GuideMenu(
    private val plugin: ManulDrugsPlugin,
    private val player: Player,
    private val items: ItemRegistry,
    private val cropItemFactory: CropItemFactory,
    private val cropConfigs: Map<String, me.manulcraft.manuldrugs.v2.crops.CropConfig>,
    private val isRussian: () -> Boolean
) : InventoryHolder {

    private val inventory: Inventory

    init {
        inventory = Bukkit.createInventory(this, 54, "${ChatColor.DARK_GREEN}MDG Guide")
        refresh()
    }

    override fun getInventory(): Inventory = inventory

    fun open() {
        player.openInventory(inventory)
    }

    private fun refresh() {
        inventory.clear()
        val ru = isRussian()
        val infoItem = ItemStack(Material.PAPER)
        val meta = infoItem.itemMeta
        meta?.setDisplayName("${ChatColor.YELLOW}${if (ru) "Гайд" else "Guide"}")
        meta?.lore = listOf(
            "${ChatColor.GRAY}${if (ru) "Просмотр рецептов будет добавлен позже." else "Recipe viewing will be added later."}",
            "",
            "${ChatColor.GRAY}${if (ru) "Используйте /md cheat для выдачи предметов." else "Use /md cheat to give items."}"
        )
        infoItem.itemMeta = meta
        inventory.setItem(22, infoItem)
    }

    fun handleClick(rawSlot: Int, current: ItemStack?): Boolean {
        // For now, just close on any click
        if (rawSlot == 49 || rawSlot == 22) {
            player.closeInventory()
            return true
        }
        return true
    }
}

