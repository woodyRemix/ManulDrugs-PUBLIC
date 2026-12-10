package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.crops.Quality
import me.manulcraft.manuldrugs.v2.machines.DisplayStandUtils
import org.bukkit.Bukkit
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
 * Менеджер кирпичных прессов для создания гашиша
 */
class HashishPressManager(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val growerRankManager: GrowerRankManager? = null,
    private val cropItemFactory: me.manulcraft.manuldrugs.v2.crops.CropItemFactory
) {
    private val presses = ConcurrentHashMap<Location, HashishPressData>()
    private val armorStands = ConcurrentHashMap<Location, ArmorStand>()
    private val locationKey = NamespacedKey(plugin, "hashish_press_location")
    
    /**
     * Создает новый пресс
     */
    fun createPress(location: Location, owner: UUID, yaw: Float = 0f): Boolean {
        if (presses.containsKey(location)) {
            return false
        }
        
        val data = HashishPressData(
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
        armorStands[location]?.remove()
        armorStands.remove(location)
    }
    
    /**
     * Выкидывает все предметы из пресса при ломании
     */
    fun dropAll(location: Location, data: HashishPressData) {
        val loc = data.location
        
        // Выпадаем предмет пресса с правильным NBT (качество MQ)
        val ru = plugin.config.getString("language", "ru") == "ru"
        val pressItem = cropItemFactory.createRegistryItem("hashish_press", Quality.MQ, 1, ru)
        if (pressItem != null) {
            loc.world?.dropItemNaturally(loc, pressItem)
        }
        
        // Выкидываем все предметы из сохраненного инвентаря
        for (item in data.items) {
            if (item != null && item.type != Material.AIR) {
                loc.world?.dropItemNaturally(loc, item.clone())
            }
        }
        
        // Проверяем, открыт ли GUI у кого-либо, и закрываем его
        for (player in Bukkit.getOnlinePlayers()) {
            val openInventory = player.openInventory
            val holder = openInventory.topInventory.holder
            
            if (holder is HashishPressGui) {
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
    fun getPress(location: Location): HashishPressData? {
        return presses[location]
    }
    
    /**
     * Обновляет данные пресса
     */
    fun updatePress(location: Location, data: HashishPressData) {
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
        val world = location.world ?: return
        
        armorStands[location]?.remove()
        
        // Используем CropItemFactory для правильного NBT (включая качество MQ)
        val ru = plugin.config.getString("language", "ru") == "ru"
        val modelItem = cropItemFactory.createRegistryItem("hashish_press", Quality.MQ, 1, ru) ?: run {
            // Fallback
            val fallback = ItemStack(Material.PLAYER_HEAD)
            val meta = fallback.itemMeta
            meta?.setCustomModelData(2201)
            fallback.itemMeta = meta
            fallback
        }
        
        // Устанавливаем yaw в location перед вызовом spawnDisplayStand
        val spawnLoc = location.clone()
        spawnLoc.yaw = yaw
        
        // Используем DisplayStandUtils для правильного позиционирования (как у гроубокса и стола сушки)
        val stand = DisplayStandUtils.spawnDisplayStand(
            spawnLoc,
            modelItem,
            "mdg_hashish_press_display"
        )
        
        if (stand != null) {
            armorStands[location] = stand
        }
    }
    
    /**
     * Сохраняет все прессы
     */
    fun saveAll() {
        val file = plugin.dataFolder.resolve("hashish_presses.yml")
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
            plugin.logger.warning("Failed to save hashish presses: ${e.message}")
        }
    }
    
    /**
     * Загружает все прессы
     */
    fun loadAll() {
        val file = plugin.dataFolder.resolve("hashish_presses.yml")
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
            
            val data = HashishPressData(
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
data class HashishPressData(
    val location: Location,
    val owner: UUID,
    val items: MutableList<ItemStack?> = mutableListOf() // Содержимое инвентаря (54 слота)
)

