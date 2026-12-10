package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.inventory.meta.SkullMeta
import java.util.*

/**
 * GUI для отображения информации о гроубоксе
 */
class GrowboxGui(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val player: Player,
    val growboxState: GrowboxState,
    private val growboxManager: GrowboxManager
) : InventoryHolder {
    
    private val inventory: Inventory
    
    companion object {
        private const val SIZE = 9 // 1 row
        
        // Слоты для элементов GUI (левая на +1, правая на -1)
        private const val WATER_BUCKET_SLOT = 1 // было 0, стало 1
        private const val PLANT_SLOT = 4
        private const val ADDITIVES_SLOT = 7 // было 8, стало 7
        
        // Текстуры голов
        private const val WOODEN_WATER_BUCKET_TEXTURE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvM2U0NWRmOGE3NTM0ZDJhYjUzODM5N2FlZTYzYTA0OWI2YTBiNzI4YzEwM2E1MGIyOTc4YzNkZTgzY2RkMGRlMyJ9fX0="
        private const val JERRY_CAN_GREEN_TEXTURE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNTNjYjhmNjFlN2Y2YmY5NTdhMjEzNGU5NmZhZWIwZmM5MjQxMzdkNGJmZjg4ZDk1MThiMmJmNjYyNTg2YzkyZSJ9fX0="
    }
    
    init {
        inventory = Bukkit.createInventory(this, SIZE, "§6Гроубокс")
        updateInventory()
    }
    
    fun open() {
        player.openInventory(inventory)
    }
    
    fun updateInventory() {
        // Очищаем инвентарь
        inventory.clear()
        
        // Добавляем ведро с водой
        inventory.setItem(WATER_BUCKET_SLOT, createWaterBucketItem())
        
        // Добавляем растение (зеленый краситель)
        inventory.setItem(PLANT_SLOT, createPlantItem())
        
        // Добавляем компостер (добавки)
        inventory.setItem(ADDITIVES_SLOT, createAdditivesItem())
        
        // Заполняем остальные слоты стеклом
        for (i in 0 until SIZE) {
            if (inventory.getItem(i) == null) {
                val glass = ItemStack(Material.BLACK_STAINED_GLASS_PANE)
                val meta = glass.itemMeta
                meta?.setDisplayName(" ")
                glass.itemMeta = meta
                inventory.setItem(i, glass)
            }
        }
    }
    
    private fun createWaterBucketItem(): ItemStack {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as? SkullMeta ?: return item
        
        // Применяем текстуру ведра
        applyTexture(meta, WOODEN_WATER_BUCKET_TEXTURE)
        
        meta.setDisplayName(" ")
        
        val lore = mutableListOf<String>()
        lore.add(Color.cc("&x&f&8&c&b&5&7&lПОЛИВ"))
        lore.add(" ")
        
        // Уровень полива из growboxState
        val waterLevel = growboxState.waterLevel
        val waterBar = buildWaterBar(waterLevel)
        lore.add(Color.cc("&fУровень полива: $waterBar"))
        lore.add(" ")
        lore.add(Color.cc("&fГроубокс нужно поливать, чтобы"))
        lore.add(Color.cc("&fваше растение не засохло"))
        lore.add(" ")
        lore.add(Color.cc("&fПолить можно &x&f&8&c&b&5&7Ведром воды"))
        lore.add(Color.cc("&fнажав ПКМ по гроубоксу."))
        lore.add(" ")
        
        meta.lore = lore
        item.itemMeta = meta
        return item
    }
    
    private fun createPlantItem(): ItemStack {
        // Проверяем, есть ли растение в гроубоксе
        val growthData = getFirstGrowthData()
        
        // По умолчанию используем дефолтную модель (пустой гроубокс)
        val baseModelId = 10004
        val currentModelId = growboxManager.getGrowboxModelId(growboxState, baseModelId)
        
        // Используем EMERALD для отображения самой модели гроубокса в GUI
        val item = ItemStack(Material.EMERALD)
        val meta = item.itemMeta ?: return item
        
        // Устанавливаем иконку гроубокса с текущей стадией роста
        meta.setCustomModelData(currentModelId)
        meta.setDisplayName(" ")
        
        val lore = mutableListOf<String>()
        
        if (growthData != null) {
            val cropName = getCropDisplayName(growthData.cropType)
            val progress = (growthData.getProgress(growboxState.waterLevel) * 100).toInt()
            
            lore.add(Color.cc("&fКуст &x&f&8&c&b&5&7&l$cropName &7($progress%)"))
            lore.add(" ")
            
            // Качество - получаем из предмета (семени или зрелого растения)
            val qualityDisplayName = getQualityDisplayName(growthData)
            lore.add(Color.cc("&fКачество: $qualityDisplayName"))
            lore.add(" ")
        } else {
            lore.add(Color.cc("&fКуст &x&f&8&c&b&5&7&lНет растения"))
            lore.add(" ")
            lore.add(Color.cc("&fКачество: &c-"))
            lore.add(" ")
        }
        
        lore.add(Color.cc("&7Ухаживайте за растением и"))
        lore.add(Color.cc("&7поливайте регулярно"))
        lore.add(" ")
        
        meta.lore = lore
        item.itemMeta = meta
        return item
    }
    
    private fun createAdditivesItem(): ItemStack {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as? SkullMeta ?: return item
        
        // Применяем текстуру Jerry Can
        applyTexture(meta, JERRY_CAN_GREEN_TEXTURE)
        
        meta.setDisplayName(" ")
        
        val lore = mutableListOf<String>()
        lore.add(Color.cc("&x&f&8&c&b&5&7&lДОБАВКИ"))
        lore.add(" ")
        
        // Данные о добавках из GrowboxState
        val hasGrowthAccelerator = growboxState.hasGrowthAccelerator
        val hasFertilizer = growboxState.hasFertilizer
        val hasChemicalFertilizer = growboxState.hasChemicalFertilizer
        
        if (!hasGrowthAccelerator && !hasFertilizer && !hasChemicalFertilizer) {
            // Нет добавок
            lore.add(Color.cc("&c✕ &fУскоритель роста"))
            lore.add(Color.cc("&c✕ &fУдобрение"))
            lore.add(Color.cc("&c✕ &fХимудобрение"))
        } else {
            // Есть добавки
            if (hasGrowthAccelerator) {
                lore.add(Color.cc("&a+ &fУскоритель роста"))
            } else {
                lore.add(Color.cc("&c✕ &fУскоритель роста"))
            }
            
            if (hasFertilizer) {
                lore.add(Color.cc("&a+ &fУдобрение"))
                lore.add(Color.cc("&7- &8Химудобрение &7(Недоступно)"))
            } else if (hasChemicalFertilizer) {
                lore.add(Color.cc("&c✕ &fУдобрение"))
                lore.add(Color.cc("&a+ &fХимудобрение"))
            } else {
                lore.add(Color.cc("&c✕ &fУдобрение"))
                lore.add(Color.cc("&c✕ &fХимудобрение"))
            }
        }
        
        lore.add(" ")
        
        meta.lore = lore
        item.itemMeta = meta
        return item
    }
    
    private fun buildWaterBar(level: Int): String {
        val maxBars = 10
        val filledBars = (level / 10).coerceIn(0, maxBars)
        
        val bars = StringBuilder()
        for (i in 0 until maxBars) {
            if (i < filledBars) {
                // Если уровень <= 2, полоски красные, иначе синие
                val color = if (level <= 2) {
                    "&c" // Красный для уровня <= 2
                } else {
                    "&b" // Синий для уровня > 2
                }
                bars.append(Color.cc("$color|"))
            } else {
                // Не заполненные полоски - темно-серые
                bars.append(Color.cc("&8|"))
            }
        }
        return bars.toString()
    }
    
    private fun getFirstGrowthData(): GrowboxState.GrowthData? {
        return growboxState.growthSlots.values.firstOrNull()
    }
    
    private fun getQualityDisplayName(growthData: GrowboxState.GrowthData): String {
        // Если растение еще растет (не выросло), качество еще не определено - показываем низкое
        // Это соответствует логике в GrowboxManager.updateSlotVisual, где для растущих растений всегда показывается "Низкое"
        if (!growthData.isGrown) {
            return getQualityDisplayNameFromQuality(me.manulcraft.manuldrugs.v2.crops.Quality.LQ)
        }
        
        // Если растение выросло, пытаемся получить качество из реального предмета в слоте инвентаря гроубокса
        val cropItemFactory = plugin.cropItemFactory
        if (cropItemFactory == null) {
            return getQualityDisplayNameFromQuality(me.manulcraft.manuldrugs.v2.crops.Quality.LQ)
        }
        
        // Сначала находим слот, в котором находится это растение
        val slot = growboxState.growthSlots.entries.find { it.value.cropType == growthData.cropType && 
                                                             it.value.plantedTime == growthData.plantedTime }?.key
        
        if (slot != null && slot < growboxState.inv.size) {
            val slotItem = growboxState.inv[slot]
            if (slotItem != null && slotItem.type != Material.AIR) {
                val quality = cropItemFactory.getQuality(slotItem)
                // Если получили качество, используем его
                if (quality != null) {
                    return getQualityDisplayNameFromQuality(quality)
                }
            }
        }
        
        // Если не удалось получить качество, показываем низкое по умолчанию
        return getQualityDisplayNameFromQuality(me.manulcraft.manuldrugs.v2.crops.Quality.LQ)
    }
    
    private fun getQualityDisplayNameFromQuality(quality: me.manulcraft.manuldrugs.v2.crops.Quality): String {
        return when (quality) {
            me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> "${org.bukkit.ChatColor.RED}Низкое"
            me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> "${org.bukkit.ChatColor.YELLOW}Стандартное"
            me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> "${org.bukkit.ChatColor.GREEN}Высокое"
            me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> Color.cc("&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е")
        }
    }
    
    private fun getCropDisplayName(cropType: String): String {
        // Пытаемся получить название из конфига через growboxManager
        try {
            val managerClass = growboxManager.javaClass
            val configField = managerClass.getDeclaredField("growboxConfig")
            configField.isAccessible = true
            val growboxConfig = configField.get(growboxManager) as? org.bukkit.configuration.file.YamlConfiguration
            
            if (growboxConfig != null) {
                val cropConfig = growboxConfig.getConfigurationSection("growbox.$cropType")
                if (cropConfig != null) {
                    val cropName = cropConfig.getString("name.ru")
                    if (cropName != null) {
                        return cropName
                    }
                }
            }
        } catch (e: Exception) {
            // Если не удалось получить из конфига, используем fallback
        }
        
        // Fallback на жестко заданные значения
        return when (cropType.lowercase()) {
            "ogkush", "og_kush" -> "OG KUSH"
            "afganka", "afghan" -> "Афганка"
            "ak47" -> "AK-47"
            "whitewidow", "white_widow" -> "White Widow"
            "purplerider", "purple_rider" -> "Purple Rider"
            else -> cropType
        }
    }
    
    private fun applyTexture(skull: SkullMeta, texture: String) {
        try {
            val gameProfileClass = Class.forName("com.mojang.authlib.GameProfile")
            val profile = gameProfileClass.getConstructor(UUID::class.java, String::class.java)
                .newInstance(UUID.randomUUID(), null)
            val propertyClass = Class.forName("com.mojang.authlib.properties.Property")
            val property = propertyClass.getConstructor(String::class.java, String::class.java)
                .newInstance("textures", texture)
            val propertyMap = gameProfileClass.getMethod("getProperties").invoke(profile)
            val put = propertyMap.javaClass.getMethod("put", Any::class.java, Any::class.java)
            put.invoke(propertyMap, "textures", property)
            val mtd = skull.javaClass.getDeclaredMethod("setProfile", gameProfileClass)
            mtd.isAccessible = true
            mtd.invoke(skull, profile)
        } catch (e: Exception) {
            // Ignore
        }
    }
    
    override fun getInventory(): Inventory {
        return inventory
    }
}

