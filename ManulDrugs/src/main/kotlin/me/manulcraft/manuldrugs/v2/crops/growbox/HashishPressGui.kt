package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack

/**
 * GUI кирпичного пресса - простое хранилище
 */
class HashishPressGui(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val player: Player,
    private val pressData: HashishPressData,
    private val pressManager: HashishPressManager
) : InventoryHolder {
    
    private val inventory: Inventory
    
    companion object {
        private const val SIZE = 54
    }
    
    init {
        inventory = Bukkit.createInventory(this, SIZE, "${ChatColor.DARK_PURPLE}Кирпичный пресс")
        loadItems()
    }
    
    override fun getInventory(): Inventory = inventory
    
    fun open() {
        player.openInventory(inventory)
    }
    
    /**
     * Получает location пресса
     */
    fun getLocation(): org.bukkit.Location {
        return pressData.location
    }
    
    /**
     * Загружает предметы из данных пресса в инвентарь
     */
    private fun loadItems() {
        for (i in 0 until SIZE.coerceAtMost(pressData.items.size)) {
            val item = pressData.items[i]
            if (item != null && item.type != Material.AIR) {
                inventory.setItem(i, item.clone())
            }
        }
    }
    
    /**
     * Сохраняет содержимое инвентаря в данные пресса
     */
    fun saveItems() {
        val itemsList = mutableListOf<ItemStack?>()
        for (i in 0 until SIZE) {
            val item = inventory.getItem(i)
            if (item != null && item.type != Material.AIR) {
                itemsList.add(item.clone())
            } else {
                itemsList.add(null)
            }
        }
        // Обновляем данные пресса
        val updatedData = pressData.copy(items = itemsList)
        pressManager.updatePress(pressData.location, updatedData)
    }
    
    /**
     * Выкидывает все предметы из GUI в мир
     */
    fun dropAllItems() {
        val loc = pressData.location
        
        for (i in 0 until SIZE) {
            val item = inventory.getItem(i)
            if (item != null && item.type != Material.AIR) {
                loc.world?.dropItemNaturally(loc, item.clone())
            }
        }
    }
}
