package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.persistence.PersistentDataType
import org.bukkit.NamespacedKey
import java.util.*
import kotlin.random.Random

/**
 * GUI для сбора шишек из гроубокса
 */
class HarvestGui(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cropItemFactory: CropItemFactory?,
    private val player: Player,
    private val growboxState: GrowboxState,
    private val growthData: GrowboxState.GrowthData,
    private val slot: Int,
    private val growboxManager: GrowboxManager
) : InventoryHolder, Listener {
    
    private val inventory: Inventory
    
    companion object {
        private const val SIZE = 54
        // Зеленые стекла в вертикальной колонке по центру (col=4)
        private val GLASS_SLOTS = setOf(4, 13, 22, 31, 40, 49)
        // Свободные слоты (все остальные)
        private val FREE_SLOTS = (0 until SIZE).filter { it !in GLASS_SLOTS }
    }
    
    init {
        inventory = Bukkit.createInventory(this, SIZE, "§6Сбор шишек")
        fillInventory()
        plugin.server.pluginManager.registerEvents(this, plugin)
    }
    
    override fun getInventory(): Inventory {
        return inventory
    }
    
    fun open() {
        player.openInventory(inventory)
    }
    
    private fun fillInventory() {
        // Заполняем зелеными стеклами
        val glass = ItemStack(Material.GREEN_STAINED_GLASS_PANE)
        val glassMeta = glass.itemMeta
        glassMeta?.setDisplayName(" ")
        glass.itemMeta = glassMeta
        for (glassSlot in GLASS_SLOTS) {
            inventory.setItem(glassSlot, glass.clone())
        }
        
        // Получаем конфиг урожая
        val cropConfig = growboxManager.getGrowboxConfig()?.getConfigurationSection("growbox.${growthData.cropType}")
        if (cropConfig == null) {
            plugin.logger.warning("No crop config found for: ${growthData.cropType}")
            return
        }
        
        val dropsConfig = cropConfig.getConfigurationSection("drops.mature.bud")
        if (dropsConfig == null) {
            plugin.logger.warning("No drops.mature.bud config found for: ${growthData.cropType}")
            return
        }
        
        val itemId = dropsConfig.getString("item-id") ?: return
        
        // Определяем качество и количество на основе удобрений
        val (quality, minAmount, maxAmount) = when {
            growthData.usedFertilizer -> Triple(Quality.MQ, 1, 3)
            growthData.usedChemicalFertilizer -> Triple(Quality.LQ, 3, 6)
            else -> Triple(Quality.LQ, 1, 3)
        }
        
        val amount = Random.nextInt(minAmount, maxAmount + 1)
        
        // Создаем шишки
        val buds = mutableListOf<ItemStack>()
        for (i in 0 until amount) {
            val bud = createBudItem(itemId, quality, cropConfig)
            buds.add(bud)
        }
        
        // Размещаем шишки в случайных свободных слотах
        val availableSlots = FREE_SLOTS.shuffled()
        for ((index, bud) in buds.withIndex()) {
            if (index < availableSlots.size) {
                inventory.setItem(availableSlots[index], bud)
            }
        }
    }
    
    private fun createBudItem(itemId: String, quality: Quality, cropConfig: ConfigurationSection): ItemStack {
        // Пытаемся создать предмет через cropItemFactory или items.build
        // cropItemFactory.createRegistryItem уже устанавливает базовый CMD и качество в PDC
        var bud = cropItemFactory?.createRegistryItem(itemId, quality, 1, true)
            ?: items.build(itemId, 1)
        
        // Если не получилось создать предмет, создаем базовый предмет
        if (bud == null || bud.type == Material.AIR) {
            bud = items.build("marijuana_bud_base", 1) ?: ItemStack(Material.GREEN_DYE)
        }
        
        val meta = bud.itemMeta ?: return bud
        
        // Получаем оригинальную модель ДО того как мы начнем что-то менять (чтобы не потерять ее)
        val originalModelData = meta.customModelData
        
        // Если у предмета из реестра НЕТ своей модели (он 0 или не задан), 
        // используем системную модель на основе качества (4000+)
        if (originalModelData == 0) {
            val baseModelData = plugin.config.getInt("marijuana.bud.customModelData.base", 4000)
            meta.setCustomModelData(baseModelData + quality.ordinal)
        }
        
        // Обновляем название, только если оно дефолтное или пустое
        // Но лучше всегда устанавливать красивое название для шишки
        val cropNameRaw = cropConfig.getString("name.ru") ?: growthData.cropType
        val cropName = cropNameRaw.uppercase()
        
        // Устанавливаем название
        // Если в items.yml уже есть название, используем его как базу
        // Но для соответствия стилю "Шишка СОРТ", если имя уже содержит "Шишка", оставляем
        val originalName = meta.displayName
        if (originalName == null || originalName.isEmpty() || originalName.contains("DYE", ignoreCase = true)) {
            val cropNameRaw = cropConfig.getString("name.ru") ?: growthData.cropType
            val cropName = cropNameRaw.uppercase()
            meta.setDisplayName("§fШишка §a$cropName")
        }
        
        // Формируем лор
        val strainDescription = getStrainDescription(growthData.cropType)
        val lore = mutableListOf<String>()
        lore.add("") 
        lore.add("§7$strainDescription")
        lore.add("")
        lore.add("§fКачество: ${getQualityDisplayName(quality)}")
        lore.add("")
        lore.add("§aНатуральное §7. §2Марихуана")
        lore.add("")
        lore.add("§c§l! §6Вызывает зависимость")
        
        // Информация об удобрениях
        lore.add("")
        lore.add("§7Использовалось в выращивании:")
        
        val usedAdditives = mutableListOf<String>()
        if (growthData.usedGrowthAccelerator) usedAdditives.add("§fУскоритель роста")
        if (growthData.usedFertilizer) usedAdditives.add("§fУдобрение")
        if (growthData.usedChemicalFertilizer) usedAdditives.add("§fХимудобрение")
        
        if (usedAdditives.isEmpty()) {
            lore.add("§7- §fНичего")
        } else {
            usedAdditives.forEach { lore.add("§7- $it") }
        }
        
        meta.lore = lore
        
        // PDC ключи
        val strainKey = NamespacedKey(plugin, "marijuana_strain")
        val qualityKey = NamespacedKey(plugin, "quality")
        val additivesKey = NamespacedKey(plugin, "marijuana_additives")
        
        val normalizedStrain = normalizeStrainName(growthData.cropType)
        if (normalizedStrain != null) {
            meta.persistentDataContainer.set(strainKey, PersistentDataType.STRING, normalizedStrain)
        }
        
        meta.persistentDataContainer.set(qualityKey, PersistentDataType.STRING, quality.name)
        
        val additivesList = mutableListOf<String>()
        if (growthData.usedGrowthAccelerator) additivesList.add("growthAccelerator")
        if (growthData.usedFertilizer) additivesList.add("fertilizer")
        if (growthData.usedChemicalFertilizer) additivesList.add("chemicalFertilizer")
        if (additivesList.isNotEmpty()) {
            meta.persistentDataContainer.set(additivesKey, PersistentDataType.STRING, additivesList.joinToString(","))
        }
        
        bud.itemMeta = meta
        return bud
    }
    
    /**
     * Нормализует название сорта для использования в PDC
     */
    private fun normalizeStrainName(cropType: String): String? {
        val lower = cropType.lowercase()
        return when {
            lower.contains("ak47") || lower.contains("ak-47") -> "ak47"
            lower.contains("ogkush") || lower.contains("og_kush") || lower.contains("og-kush") -> "ogkush"
            lower.contains("purplerider") || lower.contains("purple_rider") || lower.contains("purple-rider") -> "purple_rider"
            lower.contains("whitewidow") || lower.contains("white_widow") || lower.contains("white-widow") -> "whitewidow"
            lower.contains("afganka") || lower.contains("afghan") -> "afganka"
            else -> null
        }
    }
    
    private fun getStrainDescription(cropType: String): String {
        return when (cropType.lowercase()) {
            "ogkush", "og_kush" -> "Стандартный сорт марихуаны, повышает аппетит и расслабляет"
            "ak47" -> "Мощный гибридный сорт, сильный эффект"
            "afganka", "afghan" -> "Базовый сорт марихуаны, средний эффект"
            "whitewidow", "white_widow" -> "Сбалансированный сорт с высоким качеством"
            "purplerider", "purple_rider" -> "Премиум сорт с уникальными характеристиками"
            else -> "Сорт марихуаны"
        }
    }
    
    private fun getQualityDisplayName(quality: Quality): String {
        return when (quality) {
            Quality.LQ -> "§cНизкое"
            Quality.MQ -> "§eСтандартное"
            Quality.HQ -> "§aВысокое"
            Quality.LEGENDARY -> "§dЛегендарное"
        }
    }
    
    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        if (event.view.topInventory.holder != this) return
        if (event.whoClicked != player) return
        
        val clickedSlot = event.slot
        
        // Блокируем клики по зеленым стеклам
        if (clickedSlot in GLASS_SLOTS) {
            event.isCancelled = true
            return
        }
        
        // Разрешаем брать предметы из свободных слотов
        if (clickedSlot in FREE_SLOTS) {
            // Воспроизводим звук при взятии шишек
            val clickedItem = event.currentItem
            if (clickedItem != null && clickedItem.type != Material.AIR) {
                player.playSound(player.location, org.bukkit.Sound.ENTITY_SHEEP_SHEAR, 1.0f, 1.0f)
            }
            return
        }
    }
    
    @EventHandler
    fun onInventoryClose(event: InventoryCloseEvent) {
        if (event.view.topInventory.holder != this) return
        if (event.player != player) return
        
        // Проверяем, все ли шишки собраны (в FREE_SLOTS не осталось предметов кроме воздуха)
        var allBudsCollected = true
        for (freeSlot in FREE_SLOTS) {
            val item = inventory.getItem(freeSlot)
            if (item != null && item.type != Material.AIR) {
                allBudsCollected = false
                break
            }
        }
        
        // Очищаем слот после закрытия GUI
        growboxState.growthSlots.remove(slot)
        val emptySlot = ItemStack(Material.FARMLAND)
        val emptyMeta = emptySlot.itemMeta
        emptyMeta?.setDisplayName("§7Пусто")
        emptyMeta?.lore = listOf("§eПеремести сюда семена")
        emptySlot.itemMeta = emptyMeta
        growboxState.inv[slot] = emptySlot
        
        // Если все шишки собраны - играем звук и закрываем GUI гроубокса
        if (allBudsCollected) {
            // Звук при сборе всех шишек и очистке гроубокса
            player.playSound(player.location, org.bukkit.Sound.BLOCK_AZALEA_BREAK, 1.0f, 1.0f)
            
            // Закрываем меню гроубокса, если оно открыто (проверяем через название инвентаря)
            org.bukkit.Bukkit.getScheduler().runTask(plugin, Runnable {
                val openInv = player.openInventory.topInventory
                if (openInv.holder?.javaClass?.simpleName == "GrowboxHolder") {
                    player.closeInventory()
                }
            })
        }
        
        // Обновляем модель ArmorStand после удаления слота
        org.bukkit.Bukkit.getScheduler().runTask(plugin, Runnable {
            growboxManager.updateStandModelPublic(growboxState.location, growboxState)
        })
        
        // Обновляем гроубокс
        growboxManager.markChunkDirtyPublic(growboxState.location.chunk)
        
        // Отписываемся от событий
        org.bukkit.event.HandlerList.unregisterAll(this)
    }
}

