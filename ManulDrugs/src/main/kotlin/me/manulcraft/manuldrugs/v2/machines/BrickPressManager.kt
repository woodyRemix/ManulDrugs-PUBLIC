package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.Quality
import me.manulcraft.manuldrugs.v2.machines.DisplayStandUtils
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.NamespacedKey
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Менеджер кирпичных прессов для создания кирпичей из лекарств
 */
class BrickPressManager(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cropItemFactory: me.manulcraft.manuldrugs.v2.crops.CropItemFactory
) {
    private val presses = ConcurrentHashMap<Location, BrickPressData>()
    private val armorStands = ConcurrentHashMap<Location, ArmorStand>()
    private val locationKey = NamespacedKey(plugin, "brick_press_location")
    
    private fun isPressButton(item: ItemStack?): Boolean {
        if (item == null) return false
        if (item.type != Material.CHEST) return false
        val name = item.itemMeta?.displayName ?: return false
        return name.contains("Прессовать")
    }

    private fun isFiller(item: ItemStack?): Boolean {
        if (item == null) return false
        if (item.type != Material.GRAY_STAINED_GLASS_PANE && item.type != Material.BLACK_STAINED_GLASS_PANE) return false
        val meta = item.itemMeta
        return meta != null && meta.displayName == " "
    }
    
    private fun decorateBrickPressItem(stack: ItemStack): ItemStack {
        val ru = plugin.config.getString("language", "ru") == "ru"
        val meta = stack.itemMeta ?: return stack
        meta.setDisplayName("${ChatColor.GOLD}${if (ru) "Брик-пресс" else "Brick Press"}")
        // Описания как в CartelShop, чтобы предметы полностью совпадали и стакались
        meta.lore = listOf("${ChatColor.GRAY}${if (ru) "Механизм для прессования лекарств в кирпичи" else "Machine for pressing marijuana buds into hashish bricks"}")
        stack.itemMeta = meta
        return stack
    }
    
    /**
     * Создает новый пресс
     */
    fun createPress(location: Location, owner: UUID, yaw: Float = 0f): Boolean {
        if (presses.containsKey(location)) {
            return false
        }
        
        val data = BrickPressData(
            location = location,
            owner = owner,
            items = MutableList(54) { null } // Инициализируем пустой инвентарь на 54 слота
        )
        
        presses[location] = data
        spawnArmorStand(location, yaw)
        
        return true
    }
    
    /**
     * Удаляет пресс
     */
    fun removePress(location: Location) {
        presses.remove(location)
        armorStands[location]?.let { stand ->
            // Чистим экипировку, чтобы модель не выпадала как предмет
            stand.equipment?.setItemInMainHand(null)
            stand.equipment?.helmet = null
            stand.remove()
        }
        armorStands.remove(location)
    }
    
    /**
     * Выкидывает все предметы из пресса при ломании
     */
    fun dropAll(location: Location, data: BrickPressData) {
        val loc = data.location
        
        // Выпадаем предмет пресса с правильным NBT (качество MQ)
        val ru = plugin.config.getString("language", "ru") == "ru"
        val pressItem = cropItemFactory.createRegistryItem("brick_press", Quality.MQ, 1, ru)
        if (pressItem != null) {
            loc.world?.dropItemNaturally(loc, decorateBrickPressItem(pressItem))
        }
        
        // Выкидываем все предметы из сохраненного инвентаря
        for (item in data.items) {
            if (item != null && item.type != Material.AIR && !isPressButton(item) && !isFiller(item)) {
                loc.world?.dropItemNaturally(loc, item.clone())
            }
        }
        
        // Проверяем, открыт ли GUI у кого-либо, и закрываем его
        for (player in Bukkit.getOnlinePlayers()) {
            val openInventory = player.openInventory
            val holder = openInventory.topInventory.holder
            
            if (holder is BrickPressGui) {
                val guiLocation = holder.getLocation()
                if (guiLocation.blockX == location.blockX &&
                    guiLocation.blockY == location.blockY &&
                    guiLocation.blockZ == location.blockZ &&
                    guiLocation.world?.name == location.world?.name) {
                    player.closeInventory()
                    break
                }
            }
        }
    }
    
    /**
     * Получает данные пресса
     */
    fun getPress(location: Location): BrickPressData? {
        return presses[location]
    }
    
    /**
     * Обновляет данные пресса
     */
    fun updatePress(location: Location, data: BrickPressData) {
        presses[location] = data
    }
    
    /**
     * Проверяет, является ли блок прессом
     */
    fun isPress(block: Block): Boolean {
        val stand = findArmorStandAt(block.location) ?: return false
        return stand.persistentDataContainer.has(locationKey, PersistentDataType.STRING)
    }
    
    /**
     * Находит ArmorStand пресса
     */
    fun findArmorStandAt(location: Location): ArmorStand? {
        val nearby = location.world?.getNearbyEntities(location, 1.0, 1.0, 1.0)
        return nearby?.filterIsInstance<ArmorStand>()
            ?.firstOrNull { stand ->
                stand.persistentDataContainer.has(locationKey, PersistentDataType.STRING)
            }
    }
    
    /**
     * Спавнит ArmorStand для пресса
     */
    private fun spawnArmorStand(location: Location, yaw: Float = 0f) {
        armorStands[location]?.remove()
        
        // Используем CropItemFactory для правильного NBT (включая качество MQ)
        val ru = plugin.config.getString("language", "ru") == "ru"
        val display = cropItemFactory.createRegistryItem("brick_press", Quality.MQ, 1, ru) ?: run {
            plugin.logger.warning("Failed to build brick_press item!")
            return
        }
        
        // Устанавливаем yaw в location перед вызовом spawnDisplayStand
        val spawnLoc = location.clone()
        spawnLoc.yaw = yaw
        
        // Используем DisplayStandUtils для правильного позиционирования
        // display уже содержит правильный материал (EMERALD) и CustomModelData из items.yml
        val stand = DisplayStandUtils.spawnDisplayStand(
            spawnLoc,
            display,
            "mdg_brick_press_display"
        )
        
        if (stand != null) {
            armorStands[location] = stand
            // Сохраняем локацию в PDC
            stand.persistentDataContainer.set(locationKey, PersistentDataType.STRING, 
                "${location.world?.name};${location.blockX};${location.blockY};${location.blockZ}")
        }
    }
    
    /**
     * Сохраняет все прессы
     */
    fun saveAll() {
        val file = plugin.dataFolder.resolve("brick_presses.yml")
        val yaml = YamlConfiguration()
        
        var index = 0
        for ((location, data) in presses) {
            val key = "presses.$index"
            yaml.set("$key.world", location.world?.name)
            yaml.set("$key.x", location.blockX)
            yaml.set("$key.y", location.blockY)
            yaml.set("$key.z", location.blockZ)
            yaml.set("$key.owner", data.owner.toString())
            
            // Сохраняем содержимое инвентаря
            val itemsSection = yaml.createSection("$key.items")
            for (i in 0 until data.items.size) {
                val item = data.items[i]
                if (item != null && item.type != Material.AIR) {
                    itemsSection.set("$i", item)
                }
            }
            
            index++
        }
        
        yaml.set("count", index)
        
        try {
            yaml.save(file)
        } catch (e: Exception) {
            plugin.logger.warning("Failed to save brick presses: ${e.message}")
        }
    }
    
    /**
     * Загружает все прессы
     */
    fun loadAll() {
        val file = plugin.dataFolder.resolve("brick_presses.yml")
        if (!file.exists()) return
        
        val yaml = YamlConfiguration.loadConfiguration(file)
        val count = yaml.getInt("count", 0)
        
        for (i in 0 until count) {
            val key = "presses.$i"
            val worldName = yaml.getString("$key.world") ?: continue
            val world = Bukkit.getWorld(worldName) ?: continue
            val x = yaml.getInt("$key.x")
            val y = yaml.getInt("$key.y")
            val z = yaml.getInt("$key.z")
            val location = Location(world, x.toDouble(), y.toDouble(), z.toDouble())
            
            val ownerStr = yaml.getString("$key.owner") ?: continue
            val owner = try {
                UUID.fromString(ownerStr)
            } catch (e: Exception) {
                continue
            }
            
            // Загружаем сохраненные предметы
            val itemsList = mutableListOf<ItemStack?>()
            val itemsSection = yaml.getConfigurationSection("$key.items")
            if (itemsSection != null) {
                for (i in 0 until 54) {
                    val itemStack = itemsSection.getItemStack("$i")
                    itemsList.add(itemStack)
                }
            } else {
                // Если предметов нет, инициализируем пустым списком
                repeat(54) { itemsList.add(null) }
            }
            
            val data = BrickPressData(
                location = location,
                owner = owner,
                items = itemsList
            )
            
            presses[location] = data
            spawnArmorStand(location, 0f) // При загрузке используем yaw = 0
        }
    }
}

/**
 * Данные кирпичного пресса
 */
data class BrickPressData(
    val location: Location,
    val owner: UUID,
    val items: MutableList<ItemStack?> = mutableListOf() // Содержимое инвентаря (54 слота)
)

