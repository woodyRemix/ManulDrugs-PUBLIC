package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.persistence.PersistentDataType
import org.bukkit.NamespacedKey

/**
 * GUI стола сушки
 */
class DryingTableGui(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val player: Player,
    private var dryingTableData: DryingTableData,
    private val dryingTableManager: DryingTableManager,
    private val cropItemFactory: CropItemFactory? = null
) : InventoryHolder {
    
    private val inventory: Inventory
    
    companion object {
        private const val SIZE = 54
        // Слоты для сушки (желтое стекло)
        val BUD_SLOTS = intArrayOf(20, 22, 24, 38, 40, 42)
        // Черное стекло
        private val BLACK_GLASS_SLOTS = intArrayOf(0, 8, 9, 17, 18, 21, 23, 26, 27, 35, 36, 39, 41, 44, 45, 47, 48, 49, 50, 51, 53)
        // Белое стекло
        val WHITE_GLASS_SLOTS = intArrayOf(1, 2, 3, 4, 5, 6, 7, 10, 16, 19, 25, 28, 34, 37, 43, 46, 52)
        // Желтое стекло (слоты для сушки)
        private val YELLOW_GLASS_SLOTS = intArrayOf(20, 22, 24, 38, 40, 42)
        // Железные прутья
        private val IRON_BARS_SLOTS = intArrayOf(11, 12, 13, 14, 15, 29, 30, 31, 32, 33)
        
        // Градиентный текст для легендарного качества
        private const val LEGENDARY_GRADIENT = "&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е"
        
        /**
         * Получает отображение качества с цветом для использования в Lore.
         * Для LEGENDARY возвращает градиентный текст.
         */
        fun getQualityDisplayName(quality: Quality): String {
            return when (quality) {
                Quality.LEGENDARY -> Color.cc(LEGENDARY_GRADIENT)
                else -> {
                    val color = when (quality) {
                        Quality.LQ -> ChatColor.RED
                        Quality.MQ -> ChatColor.YELLOW
                        Quality.HQ -> ChatColor.GREEN
                        Quality.LEGENDARY -> ChatColor.LIGHT_PURPLE
                    }
                    "$color${quality.displayName()}"
                }
            }
        }
    }
    
    private var updateTask: org.bukkit.scheduler.BukkitTask? = null
    private val lastMessageTimes = mutableMapOf<String, Long>()
    
    init {
        inventory = Bukkit.createInventory(this, SIZE, "${ChatColor.DARK_BLUE}Стол сушки")
        refresh()
    }
    
    override fun getInventory(): Inventory = inventory
    
    fun open() {
        player.openInventory(inventory)
        
        // Останавливаем предыдущую задачу, если она есть
        updateTask?.cancel()
        
        // Запускаем задачу обновления GUI каждую секунду
        updateTask = Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            // Проверяем, что игрок все еще смотрит на этот инвентарь
            if (player.isOnline && player.openInventory.topInventory == inventory) {
                refresh() // Обновляем GUI, чтобы Lore у шишек обновлялся каждую секунду
            } else {
                // Игрок закрыл GUI или вышел - останавливаем задачу
                updateTask?.cancel()
                updateTask = null
            }
        }, 20L, 20L) // Каждую секунду (20 тиков = 1 секунда)
    }
    
    fun close() {
        // Останавливаем задачу обновления при закрытии GUI
        updateTask?.cancel()
        updateTask = null
    }
    
    fun refresh() {
        inventory.clear()
        // Получаем актуальные данные из менеджера перед отрисовкой
        val latestData = dryingTableManager.getDryingTable(dryingTableData.location) ?: dryingTableData
        dryingTableData = latestData
        renderBuds()
        renderTobacco()
        fillFiller()
    }
    
    /**
     * Отображает шишки на столе сушки
     */
    private fun renderBuds() {
        // Получаем актуальные данные из менеджера
        val currentData = dryingTableManager.getDryingTable(dryingTableData.location) ?: dryingTableData
        
        for (slot in BUD_SLOTS) {
            val bud = currentData.buds[slot]
            if (bud != null) {
                val item = createDryingBudItem(bud)
                inventory.setItem(slot, item)
            }
        }
    }
    
    /**
     * Отображает табак на столе сушки
     */
    private fun renderTobacco() {
        val currentData = dryingTableManager.getDryingTable(dryingTableData.location) ?: dryingTableData
        
        for (slot in BUD_SLOTS) {
            // Если в слоте уже есть шишка, пропускаем
            if (currentData.buds.containsKey(slot)) continue
            
            val tobacco = currentData.tobacco[slot]
            if (tobacco != null) {
                val item = createDryingTobaccoItem(tobacco)
                inventory.setItem(slot, item)
            }
        }
    }
    
    /**
     * Создает предмет шишки на сушке
     */
    private fun createDryingBudItem(bud: DryingBud): ItemStack {
        val strainName = getStrainDisplayName(bud.strain)
        val item = ItemStack(Material.GREEN_DYE)
        val meta = item.itemMeta
        meta?.setDisplayName("${ChatColor.WHITE}Шишка ${ChatColor.GREEN}$strainName")
        
        // Пытаемся получить модель из items.yml для этого сорта
        val baseItemId = normalizeStrainName(bud.strain) ?: bud.strain
        val baseItem = items.build(baseItemId, 1)
        
        if (baseItem != null && baseItem.type != Material.AIR) {
            item.type = baseItem.type
            val baseMeta = baseItem.itemMeta
            if (baseMeta != null && baseMeta.hasCustomModelData()) {
                meta?.setCustomModelData(baseMeta.customModelData)
            } else {
                val baseModelData = plugin.config.getInt("marijuana.bud.customModelData.base", 4000)
                meta?.setCustomModelData(baseModelData + bud.currentQuality.ordinal)
            }
        } else {
            val baseModelData = plugin.config.getInt("marijuana.bud.customModelData.base", 4000)
            meta?.setCustomModelData(baseModelData + bud.currentQuality.ordinal)
        }
        
        val lore = mutableListOf<String>()
        lore.add("${ChatColor.GRAY}Качество: ${getQualityWithNextQualityString(bud)}")
        // lore.add("${ChatColor.GRAY}Описание: ${getStrainDescription(bud.strain)}")
        lore.add("")
        
        // Показываем прогресс сушки
        if (bud.isDried()) {
            lore.add("${ChatColor.GREEN}✓ Высушена! Можно повысить качество")
            val nextQuality = bud.getNextQuality()
            if (nextQuality != null) {
                // Если текущее качество MQ и есть удобрение, показываем что может быть HQ или LEGENDARY
                // Но LEGENDARY доступно только при ранге гровера 3 (CULTIVATOR)
                if (bud.currentQuality == Quality.MQ && bud.additives.fertilizer && !bud.additives.growthAccelerator) {
                    // Проверяем ранг гровера владельца
                    val growerRank = dryingTableManager.getDryingTable(dryingTableData.location)?.let { tableData ->
                        plugin.growerRankManager?.getGrowerRank(tableData.owner)
                    }
                    if (growerRank != null && growerRank.level >= 3) {
                        lore.add("${ChatColor.YELLOW}Следующее качество: ${getQualityDisplayName(Quality.HQ)} или ${getQualityDisplayName(Quality.LEGENDARY)} (10% шанс)")
                    } else {
                        lore.add("${ChatColor.YELLOW}Следующее качество: ${getQualityDisplayName(Quality.HQ)}")
                        lore.add("${ChatColor.GRAY}${getQualityDisplayName(Quality.LEGENDARY)} доступно только при ранге Культиватор (3)")
                    }
                } else {
                    lore.add("${ChatColor.YELLOW}Следующее качество: ${getQualityDisplayName(nextQuality)}")
                }
            } else {
                lore.add("${ChatColor.GOLD}Максимальное качество достигнуто!")
            }
        } else {
            val elapsed = System.currentTimeMillis() - bud.dryingStartTime
            val remaining = 1800000L - elapsed // 30 минут = 1800000 мс
            if (remaining > 0) {
                val minutes = (remaining / 60000).toInt()
                val seconds = ((remaining % 60000) / 1000).toInt()
                val progress = ((elapsed.toDouble() / 1800000.0) * 100.0).toInt().coerceIn(0, 100)
                
                // Время окончания сушки
                val finishTime = bud.dryingStartTime + 1800000L
                val finishDate = java.util.Date(finishTime)
                val timeFormat = java.text.SimpleDateFormat("HH:mm")
                val finishTimeStr = timeFormat.format(finishDate)
                
                lore.add("${ChatColor.YELLOW}Осталось: ${minutes}м ${seconds}с")
                lore.add("${ChatColor.GRAY}Закончится в: ${ChatColor.WHITE}$finishTimeStr")
                lore.add("${ChatColor.GRAY}Прогресс: ${progress}%")
            } else {
                // Время истекло, но еще не обновлено в tick task
                lore.add("${ChatColor.GREEN}Готово! Обновление...")
            }
        }
        
        lore.add("")
        lore.add("${ChatColor.GRAY}Использовалось в выращивании:")
        if (bud.additives.growthAccelerator) {
            lore.add("${ChatColor.YELLOW}- Ускоритель роста")
        }
        if (bud.additives.fertilizer) {
            lore.add("${ChatColor.GREEN}- Удобрение")
        }
        if (bud.additives.chemicalFertilizer) {
            lore.add("${ChatColor.RED}- Химудобрение")
        }
        if (!bud.additives.growthAccelerator && 
            !bud.additives.fertilizer && 
            !bud.additives.chemicalFertilizer) {
            lore.add("${ChatColor.GRAY}- Ничего")
        }
        
        meta?.lore = lore
        item.itemMeta = meta
        return item
    }
    
    /**
     * Получает отображаемое название сорта
     */
    private fun getStrainDisplayName(strain: String): String {
        // Нормализуем название сорта и форматируем для отображения
        val normalized = normalizeStrainName(strain) ?: strain.lowercase()
        
        return when (normalized) {
            "og_kush" -> "OG Kush"
            "ak47" -> "AK47"
            "white_widow" -> "White Widow"
            "purple_rider" -> "Purple Rider"
            "silver_haze" -> "Silver Haze"
            "afganka" -> "Afganka"
            else -> {
                // Форматируем общий случай: заменяем подчеркивания на пробелы и делаем каждое слово с заглавной буквы
                normalized.split("_", "-")
                    .joinToString(" ") { word ->
                        word.lowercase().replaceFirstChar { it.uppercaseChar() }
                    }
            }
        }
    }
    
    /**
     * Получает описание сорта
     */
    private fun getStrainDescription(strain: String): String {
        return when (strain.lowercase()) {
            "ogkush", "og_kush", "og-kush" -> "Классический сорт с насыщенным вкусом"
            "ak47", "ak-47" -> "Мощный гибридный сорт"
            "whitewidow", "white_widow", "white-widow" -> "Сбалансированный сорт с высоким качеством"
            "purple_rider", "purplerider", "purple-rider" -> "Премиум сорт с уникальными характеристиками"
            "afganka", "afghan" -> "Традиционный сорт с глубоким эффектом"
            else -> "Неизвестный сорт"
        }
    }
    
    /**
     * Нормализует название сорта для использования в PDC
     */
    private fun normalizeStrainName(strain: String): String? {
        val lower = strain.lowercase()
        return when {
            lower.contains("ak47") || lower.contains("ak-47") -> "ak47"
            lower.contains("ogkush") || lower.contains("og_kush") || lower.contains("og-kush") -> "ogkush"
            lower.contains("purplerider") || lower.contains("purple_rider") || lower.contains("purple-rider") -> "purple_rider"
            lower.contains("whitewidow") || lower.contains("white_widow") || lower.contains("white-widow") -> "whitewidow"
            lower.contains("afganka") || lower.contains("afghan") -> "afganka"
            else -> null
        }
    }
    
    /**
     * Нормализует название сорта для отображения (в верхнем регистре)
     */
    private fun normalizeStrainNameForDisplay(strain: String): String {
        val normalized = normalizeStrainName(strain) ?: strain.uppercase()
        return when (normalized) {
            "og_kush" -> "OGKUSH"
            "ak47" -> "AK47"
            "purple_rider" -> "PURPLERIDER"
            "white_widow" -> "WHITEWIDOW"
            "afganka" -> "AFGANKA"
            else -> normalized.uppercase()
        }
    }
    
    /**
     * Формирует строку качества с указанием следующего качества
     * Например: "Низкое -> Стандартное" или "Стандартное -> Высокое 90% или Легендарное 10%"
     */
    private fun getQualityWithNextQualityString(bud: DryingBud): String {
        val currentQualityDisplay = getQualityDisplayName(bud.currentQuality)
        
        // Получаем ранг гровера для проверки доступности LEGENDARY
        val growerRank = dryingTableManager.getDryingTable(dryingTableData.location)?.let { tableData ->
            plugin.growerRankManager?.getGrowerRank(tableData.owner)
        }
        val growerRankLevel = growerRank?.level ?: 0
        
        // Определяем следующее качество с учетом шансов
        val nextQuality = when (bud.currentQuality) {
            Quality.LQ -> Quality.MQ // LQ всегда переходит в MQ
            Quality.MQ -> {
                if (bud.additives.growthAccelerator) {
                    null // Ускоритель - максимум MQ
                } else if (bud.additives.fertilizer && growerRankLevel >= 3) {
                    // MQ с удобрением и рангом >= 3: может быть HQ (90%) или LEGENDARY (10%)
                    return "$currentQualityDisplay -> ${getQualityDisplayName(Quality.HQ)} 90% или ${getQualityDisplayName(Quality.LEGENDARY)} 10%"
                } else {
                    Quality.HQ
                }
            }
            Quality.HQ -> {
                // Из HQ нельзя перейти в LEGENDARY - LEGENDARY доступен только при переходе из MQ с шансом 10%
                null
            }
            Quality.LEGENDARY -> null
            else -> null // Добавлено для полноты when-выражения
        }
        
        // Если есть следующее качество, добавляем стрелку
        return if (nextQuality != null) {
            "$currentQualityDisplay -> ${getQualityDisplayName(nextQuality)}"
        } else {
            currentQualityDisplay
        }
    }
    
    /**
     * Заполняет пустые слоты согласно паттерну:
     * - Черное стекло в определенных слотах
     * - Белое стекло в определенных слотах
     * - Желтое стекло в слотах для сушки (если нет предметов)
     * - Железные прутья в определенных слотах
     */
    private fun fillFiller() {
        // Черное стекло
        val blackGlass = ItemStack(Material.BLACK_STAINED_GLASS_PANE)
        val blackMeta = blackGlass.itemMeta
        blackMeta?.setDisplayName(" ")
        blackGlass.itemMeta = blackMeta
        
        // Белое стекло
        val whiteGlass = ItemStack(Material.WHITE_STAINED_GLASS_PANE)
        val whiteMeta = whiteGlass.itemMeta
        whiteMeta?.setDisplayName(" ")
        whiteGlass.itemMeta = whiteMeta
        
        // Желтое стекло (для слотов сушки, если нет предметов)
        val yellowGlass = ItemStack(Material.YELLOW_STAINED_GLASS_PANE)
        val yellowMeta = yellowGlass.itemMeta
        yellowMeta?.setDisplayName(Color.cc("&x&f&8&c&b&5&7Поместите сюда предмет"))
        // Добавляем описание для желтых стекол
        yellowMeta?.lore = listOf(
            Color.cc("&7Чтобы высушить его и поднять качество")
        )
        yellowGlass.itemMeta = yellowMeta
        
        // Железные прутья
        val ironBars = ItemStack(Material.IRON_BARS)
        val barsMeta = ironBars.itemMeta
        barsMeta?.setDisplayName(" ")
        ironBars.itemMeta = barsMeta
        
        for (i in 0 until SIZE) {
            // Пропускаем слоты с предметами (шишки/табак)
            if (inventory.getItem(i) != null) {
                continue
            }
            
            // Черное стекло
            if (i in BLACK_GLASS_SLOTS) {
                inventory.setItem(i, blackGlass.clone())
            }
            // Белое стекло
            else if (i in WHITE_GLASS_SLOTS) {
                inventory.setItem(i, whiteGlass.clone())
            }
            // Желтое стекло (слоты для сушки - показываем только если нет предметов)
            else if (i in YELLOW_GLASS_SLOTS) {
                inventory.setItem(i, yellowGlass.clone())
            }
            // Железные прутья
            else if (i in IRON_BARS_SLOTS) {
                inventory.setItem(i, ironBars.clone())
            }
        }
    }
    
    /**
     * Создает предмет табака/коки на сушке
     */
    private fun createDryingTobaccoItem(tobacco: DryingTobacco): ItemStack {
        val displayName = when (tobacco.itemType) {
            "coca_leaves" -> "${ChatColor.GREEN}Кока"
            "afganka" -> "${ChatColor.GREEN}Афганка"
            else -> "${ChatColor.GREEN}Табак"
        }
        
        // Получаем исходный предмет из items.yml для использования его модели
        val baseItem = items.build(tobacco.itemType, 1)
        val item = if (baseItem != null && baseItem.type != Material.AIR) {
            baseItem.clone()
        } else {
            // Fallback на PLAYER_HEAD, если предмет не найден
            ItemStack(Material.PLAYER_HEAD)
        }
        
        val meta = item.itemMeta ?: return item
        meta.setDisplayName(displayName)
        
        // Если это был базовый предмет, сохраняем его customModelData
        // Если fallback - оставляем как есть (или можно установить дефолтный)
        if (baseItem == null || baseItem.type == Material.AIR) {
            meta.setCustomModelData(5000) // Fallback custom model data
        }
        
        val lore = mutableListOf<String>()
        
        // Показываем текущее и следующее качество
        val currentQualityLabel = getQualityDisplayName(tobacco.currentQuality)
        val nextQuality = tobacco.getNextQuality()
        if (tobacco.itemType != "coca_leaves") { // Кока не имеет качества
            lore.add("${ChatColor.GRAY}Качество: $currentQualityLabel")
            if (nextQuality != tobacco.currentQuality) {
                val nextQualityLabel = getQualityDisplayName(nextQuality)
                lore.add("${ChatColor.GRAY}Станет: $nextQualityLabel")
            }
        }
        
        // Показываем прогресс сушки
        if (tobacco.isDried()) {
            lore.add("${ChatColor.GREEN}✓ Высушен! Можно забрать")
        } else {
            val elapsed = System.currentTimeMillis() - tobacco.dryingStartTime
            val remaining = 1800000L - elapsed // 30 минут = 1800000 мс
            if (remaining > 0) {
                val minutes = (remaining / 60000).toInt()
                val seconds = ((remaining % 60000) / 1000).toInt()
                val progress = ((elapsed.toDouble() / 1800000.0) * 100.0).toInt().coerceIn(0, 100)
                
                // Время окончания сушки
                val finishTime = tobacco.dryingStartTime + 1800000L
                val finishDate = java.util.Date(finishTime)
                val timeFormat = java.text.SimpleDateFormat("HH:mm")
                val finishTimeStr = timeFormat.format(finishDate)
                
                lore.add("${ChatColor.YELLOW}Осталось: ${minutes}м ${seconds}с")
                lore.add("${ChatColor.GRAY}Закончится в: ${ChatColor.WHITE}$finishTimeStr")
                lore.add("${ChatColor.GRAY}Прогресс: ${progress}%")
            } else {
                // Время истекло, но еще не обновлено в tick task
                lore.add("${ChatColor.GREEN}Готово! Обновление...")
            }
        }
        
        meta.lore = lore
        item.itemMeta = meta
        return item
    }
    
    /**
     * Обрабатывает SHIFT+клик из инвентаря игрока
     */
    fun handleShiftClickFromInventory(item: ItemStack, player: Player, slotInInventory: Int): Boolean {
        // Находим первый свободный слот для предметов
        val currentData = dryingTableManager.getDryingTable(dryingTableData.location) ?: dryingTableData
        val firstEmptySlot = BUD_SLOTS.firstOrNull { slot ->
            currentData.buds[slot] == null && currentData.tobacco[slot] == null
        }
        if (firstEmptySlot == null) {
            return false
        }
        
        // Обрабатываем напрямую, без использования курсора
        val itemId = items.readId(item)
        val meta = item.itemMeta
        
        // Проверяем, что это табак, кока или шишка марихуаны
        // Для марихуаны проверяем либо itemId начинается с "marijuana_bud_", либо есть ключ marijuana_strain в PDC
        val strainKey = NamespacedKey(plugin, "marijuana_strain")
        val hasMarijuanaStrain = meta?.persistentDataContainer?.has(strainKey, PersistentDataType.STRING) == true
        val isMarijuana = itemId?.startsWith("marijuana_bud_") == true || hasMarijuanaStrain
        
        if (itemId != "tobacco" && itemId != "coca_leaves" && itemId != "afganka" && !isMarijuana) {
            return false
        }
        
        // Для шишек проверяем качество и другие условия
        if (isMarijuana) {
            val qualityFromId = if (itemId?.startsWith("marijuana_bud_") == true) {
                when {
                    itemId.contains("_lq") || itemId.endsWith("_lq") -> Quality.LQ
                    itemId.contains("_mq") || itemId.endsWith("_mq") -> Quality.MQ
                    itemId.contains("_hq") || itemId.endsWith("_hq") -> Quality.HQ
                    itemId.contains("_legendary") || itemId.endsWith("_legendary") -> Quality.LEGENDARY
                    else -> null
                }
            } else {
                null
            }
            val quality: Quality = if (qualityFromId != null) {
                qualityFromId
            } else if (cropItemFactory != null) {
                try {
                    cropItemFactory.getQuality(item)
                } catch (e: Exception) {
                    val qualityKey = NamespacedKey(plugin, "quality")
                    val qualityStr = meta?.persistentDataContainer?.get(qualityKey, PersistentDataType.STRING)
                    if (qualityStr != null) {
                        try {
                            Quality.valueOf(qualityStr)
                        } catch (e2: IllegalArgumentException) {
                            return false
                        }
                    } else {
                        return false
                    }
                }
            } else {
                val qualityKey = NamespacedKey(plugin, "quality")
                val qualityStr = meta?.persistentDataContainer?.get(qualityKey, PersistentDataType.STRING)
                if (qualityStr != null) {
                    try {
                        Quality.valueOf(qualityStr)
                    } catch (e: IllegalArgumentException) {
                        return false
                    }
                } else {
                    return false
                }
            }
            
            // Проверяем химудобрение
            val additivesKey = NamespacedKey(plugin, "marijuana_additives")
            val hasChemicalFertilizer = meta?.persistentDataContainer?.get(additivesKey, PersistentDataType.STRING)?.contains("chemicalFertilizer") == true
            if (hasChemicalFertilizer) {
                player.sendMessage(Color.cc("&cШишки с химудобрением нельзя сушить!"))
                return false
            }
            
            // Можно положить только LQ или MQ
            if (quality != Quality.LQ && quality != Quality.MQ) {
                return false
            }
            
            // Извлекаем сорт и добавки
            val strainKey = NamespacedKey(plugin, "marijuana_strain")
            val strain = meta?.persistentDataContainer?.get(strainKey, PersistentDataType.STRING) ?: "afganka"
            val growthAccelerator = meta?.persistentDataContainer?.get(additivesKey, PersistentDataType.STRING)?.contains("growthAccelerator") == true
            val fertilizer = meta?.persistentDataContainer?.get(additivesKey, PersistentDataType.STRING)?.contains("fertilizer") == true
            
            val additives = GrowboxAdditives(
                growthAccelerator = growthAccelerator,
                fertilizer = fertilizer,
                chemicalFertilizer = false
            )
            
            // Добавляем шишку
            val dryingBud = DryingBud(
                strain = strain,
                currentQuality = quality,
                originalQuality = quality,
                dryingStartTime = System.currentTimeMillis(),
                additives = additives
            )
            
            val updatedBuds = currentData.buds.toMutableMap()
            updatedBuds[firstEmptySlot] = dryingBud
            val updatedData = currentData.copy(buds = updatedBuds)
            
            dryingTableManager.updateDryingTable(dryingTableData.location, updatedData)
            dryingTableData = updatedData
            
            // Удаляем предмет из инвентаря
            if (player.gameMode != org.bukkit.GameMode.CREATIVE) {
                val inventoryItem = player.inventory.getItem(slotInInventory)
                if (inventoryItem != null && inventoryItem.isSimilar(item)) {
                    if (inventoryItem.amount > 1) {
                        inventoryItem.amount = inventoryItem.amount - 1
                    } else {
                        player.inventory.setItem(slotInInventory, null)
                    }
                }
            }
            
            player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1f)
            refresh()
            return true
        } else if (itemId == "tobacco" || itemId == "coca_leaves" || itemId == "afganka") {
            // Добавляем табак, коку или афганку
            // Получаем качество предмета
            val quality = if (cropItemFactory != null) {
                try {
                    cropItemFactory.getQuality(item)
                } catch (e: Exception) {
                    Quality.LQ // По умолчанию LQ
                }
            } else {
                Quality.LQ
            }
            
            // Для табака и afganka можно сушить только LQ или MQ
            if ((itemId == "tobacco" || itemId == "afganka") && quality != Quality.LQ && quality != Quality.MQ) {
                return false
            }
            
            val updatedTobacco = currentData.tobacco.toMutableMap()
            updatedTobacco[firstEmptySlot] = DryingTobacco(
                dryingStartTime = System.currentTimeMillis(),
                itemType = itemId,  // Сохраняем тип предмета
                originalQuality = quality,
                currentQuality = quality
            )
            val updatedData = currentData.copy(tobacco = updatedTobacco)
            
            dryingTableManager.updateDryingTable(dryingTableData.location, updatedData)
            dryingTableData = updatedData
            
            // Удаляем предмет из инвентаря
            if (player.gameMode != org.bukkit.GameMode.CREATIVE) {
                val inventoryItem = player.inventory.getItem(slotInInventory)
                if (inventoryItem != null && inventoryItem.isSimilar(item)) {
                    if (inventoryItem.amount > 1) {
                        inventoryItem.amount = inventoryItem.amount - 1
                    } else {
                        player.inventory.setItem(slotInInventory, null)
                    }
                }
            }
            
            player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1f)
            refresh()
            return true
        }
        
        return false
    }
    
    /**
     * Обрабатывает клик в GUI
     */
    fun handleClick(slot: Int, clickedItem: ItemStack?, player: Player, isRightClick: Boolean = false): Boolean {
        val currentData = dryingTableManager.getDryingTable(dryingTableData.location) ?: dryingTableData
        
        // Блокируем любые действия по декоративным слотам (белое/черное стекло, прутья и т.п.)
        if (slot !in BUD_SLOTS) {
            return true
        }
        
        val bud = currentData.buds[slot]
        val tobacco = currentData.tobacco[slot]
        
        // ПРИОРИТЕТ: Если в слоте уже есть предмет (bud или tobacco), всегда обрабатываем как забор
        // даже если в курсоре есть предмет (это может быть отображение GUI)
        if (bud != null) {
            // Забираем шишку
            if (!bud.isDried()) {
                // Проверяем, не было ли уже отправлено сообщение недавно для этого слота (защита от дублирования)
                val messageKey = "drying_not_ready_${player.uniqueId}_${slot}"
                val currentTime = System.currentTimeMillis()
                val lastTime = lastMessageTimes.getOrDefault(messageKey, 0L)
                if (currentTime - lastTime > 100) { // Не более одного сообщения в 100 мс
                    player.sendMessage(Color.cc("&cШишка еще не высохла! Подождите."))
                    lastMessageTimes[messageKey] = currentTime
                }
                return true
            }
            
            val latestData = dryingTableManager.getDryingTable(dryingTableData.location) ?: currentData
            val latestBud = latestData.buds[slot] ?: bud
            val budItem = createBudItemFromDrying(latestBud)
            if (budItem != null) {
                player.inventory.addItem(budItem)
                
                // Начисляем опыт гровера за сушку шишки (случайное значение между min и max из конфига)
                val minExp = plugin.config.getDouble("grower.experience.dryingTableMin", 0.2)
                val maxExp = plugin.config.getDouble("grower.experience.dryingTableMax", 0.2)
                val randomExp = minExp + (Math.random() * (maxExp - minExp))
                plugin.cartel?.addGrowerExperience(player, randomExp)
                
                val updatedBuds = latestData.buds.toMutableMap()
                updatedBuds.remove(slot)
                val updatedData = latestData.copy(buds = updatedBuds)
                dryingTableManager.updateDryingTable(dryingTableData.location, updatedData)
                dryingTableData = updatedData
                player.playSound(player.location, Sound.ENTITY_ITEM_PICKUP, 1f, 1f)
                refresh()
                // Очищаем курсор, если там был предмет из GUI
                player.setItemOnCursor(ItemStack(Material.AIR))
            }
            return true
        } else if (tobacco != null) {
            // Забираем табак, коку или афганку
            if (tobacco.isDried()) {
                val nextQuality = tobacco.getNextQuality()
                
                // Для коки создаем без качества, для табака и афганки - с повышенным качеством
                val itemToGive: ItemStack? = when (tobacco.itemType) {
                    "coca_leaves" -> {
                        // Кока без качества
                        items.build("dried_coca", 1)
                    }
                    "tobacco" -> {
                        // Табак с повышенным качеством
                        cropItemFactory?.createRegistryItem("dried_tobacco", nextQuality, 1, true)
                    }
                    "afganka" -> {
                        // Афганка с повышенным качеством
                        cropItemFactory?.createRegistryItem("afganka", nextQuality, 1, true)
                    }
                    else -> null
                }
                
                if (itemToGive != null) {
                    player.inventory.addItem(itemToGive)
                    val updatedTobacco = currentData.tobacco.toMutableMap()
                    updatedTobacco.remove(slot)
                    val updatedData = currentData.copy(tobacco = updatedTobacco)
                    dryingTableManager.updateDryingTable(dryingTableData.location, updatedData)
                    dryingTableData = updatedData
                    player.playSound(player.location, Sound.ENTITY_ITEM_PICKUP, 1f, 1f)
                    refresh()
                    // Очищаем курсор, если там был предмет из GUI
                    player.setItemOnCursor(ItemStack(Material.AIR))
                }
            } else {
                // Проверяем, не было ли уже отправлено сообщение недавно для этого слота (защита от дублирования)
                val messageKey = "tobacco_not_ready_${player.uniqueId}_${slot}"
                val currentTime = System.currentTimeMillis()
                val lastTime = lastMessageTimes.getOrDefault(messageKey, 0L)
                if (currentTime - lastTime > 100) { // Не более одного сообщения в 100 мс
                    val itemName = when (tobacco.itemType) {
                        "coca_leaves" -> "Кока"
                        "afganka" -> "Афганка"
                        else -> "Табак"
                    }
                    player.sendMessage(Color.cc("&c$itemName еще не высох! Подождите."))
                    lastMessageTimes[messageKey] = currentTime
                }
            }
            return true
        }
        
        // СЛОТ ПУСТОЙ: Пытаемся положить предмет из курсора
        val cursor = player.openInventory.cursor
        val hasItemInCursor = cursor != null && cursor.type != Material.AIR
        
        if (hasItemInCursor) {
            // СТРОГО блокируем ПКМ - НЕ РАЗРЕШАЕМ вставку предметов при ПКМ
            if (isRightClick) {
                return true
            }
            
            val itemToPlace = cursor!!
            val itemId = items.readId(itemToPlace)
            val meta = itemToPlace.itemMeta
            
            // Проверяем, что это табак, кока или шишка марихуаны
            // Для марихуаны проверяем либо itemId начинается с "marijuana_bud_", либо есть ключ marijuana_strain в PDC
            val strainKey = NamespacedKey(plugin, "marijuana_strain")
            val hasMarijuanaStrain = meta?.persistentDataContainer?.has(strainKey, PersistentDataType.STRING) == true
            val isMarijuana = itemId?.startsWith("marijuana_bud_") == true || hasMarijuanaStrain
            
            // Блокируем вставку декоративных предметов (желтое стекло, прутья и т.д.)
            if (itemId != "tobacco" && itemId != "coca_leaves" && itemId != "afganka" && !isMarijuana) {
                // Если это декоративный предмет (желтое стекло, прутья), блокируем
                if (itemToPlace.type == Material.YELLOW_STAINED_GLASS_PANE || 
                    itemToPlace.type == Material.IRON_BARS ||
                    itemToPlace.type == Material.BLACK_STAINED_GLASS_PANE ||
                    itemToPlace.type == Material.WHITE_STAINED_GLASS_PANE) {
                    return true
                }
                return false
            }
            
            // Обрабатываем табак, коку или афганку
            if (itemId == "tobacco" || itemId == "coca_leaves" || itemId == "afganka") {
                // Получаем качество предмета
                val quality = if (cropItemFactory != null) {
                    try {
                        cropItemFactory.getQuality(itemToPlace)
                    } catch (e: Exception) {
                        Quality.LQ // По умолчанию LQ
                    }
                } else {
                    Quality.LQ
                }
                
                // Для табака и afganka можно сушить только LQ или MQ
                if ((itemId == "tobacco" || itemId == "afganka") && quality != Quality.LQ && quality != Quality.MQ) {
                    return true
                }
                
                val updatedTobacco = currentData.tobacco.toMutableMap()
                updatedTobacco[slot] = DryingTobacco(
                    dryingStartTime = System.currentTimeMillis(),
                    itemType = itemId,  // Сохраняем тип предмета
                    originalQuality = quality,
                    currentQuality = quality
                )
                val updatedData = currentData.copy(tobacco = updatedTobacco)
                
                dryingTableManager.updateDryingTable(dryingTableData.location, updatedData)
                dryingTableData = updatedData
                
                // Удаляем предмет из курсора
                if (player.gameMode != org.bukkit.GameMode.CREATIVE) {
                    if (cursor.amount > 1) {
                        cursor.amount = cursor.amount - 1
                    } else {
                        player.setItemOnCursor(ItemStack(Material.AIR))
                    }
                } else {
                    player.setItemOnCursor(ItemStack(Material.AIR))
                }
                
                player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1f)
                refresh()
                return true
            }
            
            // Обрабатываем шишки
            if (isMarijuana) {
                // Определяем качество
                val qualityFromId = if (itemId?.startsWith("marijuana_bud_") == true) {
                    when {
                        itemId.contains("_lq") || itemId.endsWith("_lq") -> Quality.LQ
                        itemId.contains("_mq") || itemId.endsWith("_mq") -> Quality.MQ
                        itemId.contains("_hq") || itemId.endsWith("_hq") -> Quality.HQ
                        itemId.contains("_legendary") || itemId.endsWith("_legendary") -> Quality.LEGENDARY
                        else -> null
                    }
                } else {
                    null
                }
                val quality: Quality = if (qualityFromId != null) {
                    qualityFromId
                } else {
                    // Для предметов из команды качество всегда берется из PDC
                    val qualityKey = NamespacedKey(plugin, "quality")
                    val qualityStr = meta?.persistentDataContainer?.get(qualityKey, PersistentDataType.STRING)
                    if (qualityStr != null) {
                        try {
                            Quality.valueOf(qualityStr)
                        } catch (e: IllegalArgumentException) {
                            player.sendMessage(Color.cc("&cНе удалось определить качество шишки! Попробуйте другую шишку."))
                            return true
                        }
                    } else {
                        // Если нет качества в PDC, пробуем через cropItemFactory
                        if (cropItemFactory != null) {
                            try {
                                cropItemFactory.getQuality(itemToPlace)
                            } catch (e: Exception) {
                                player.sendMessage(Color.cc("&cНе удалось определить качество шишки! Попробуйте другую шишку."))
                                return true
                            }
                        } else {
                            player.sendMessage(Color.cc("&cНе удалось определить качество шишки! Попробуйте другую шишку."))
                            return true
                        }
                    }
                }
                
                // Проверяем химудобрение
                val additivesKey = NamespacedKey(plugin, "marijuana_additives")
                val hasChemicalFertilizer = meta?.persistentDataContainer?.get(additivesKey, PersistentDataType.STRING)?.contains("chemicalFertilizer") == true
                if (hasChemicalFertilizer) {
                    player.sendMessage(Color.cc("&cШишки с химудобрением нельзя сушить!"))
                    return true
                }
                
                // Можно положить только LQ или MQ
                if (quality != Quality.LQ && quality != Quality.MQ) {
                    val qualityName = when (quality) {
                        Quality.HQ -> "высокого"
                        Quality.LEGENDARY -> "легендарного"
                        else -> "неизвестного"
                    }
                    player.sendMessage(Color.cc("&cМожно сушить только шишки низкого или среднего качества! У вас шишка $qualityName качества."))
                    return true
                }
                
                // Извлекаем сорт и добавки
                val strainKey = NamespacedKey(plugin, "marijuana_strain")
                val strain = meta?.persistentDataContainer?.get(strainKey, PersistentDataType.STRING) ?: "afganka"
                val growthAccelerator = meta?.persistentDataContainer?.get(additivesKey, PersistentDataType.STRING)?.contains("growthAccelerator") == true
                val fertilizer = meta?.persistentDataContainer?.get(additivesKey, PersistentDataType.STRING)?.contains("fertilizer") == true
                
                val additives = GrowboxAdditives(
                    growthAccelerator = growthAccelerator,
                    fertilizer = fertilizer,
                    chemicalFertilizer = false
                )
                
                // Создаем и размещаем шишку
                try {
                    val dryingBud = DryingBud(
                        strain = strain,
                        currentQuality = quality,
                        originalQuality = quality,
                        dryingStartTime = System.currentTimeMillis(),
                        additives = additives
                    )
                    
                    val updatedBuds = currentData.buds.toMutableMap()
                    updatedBuds[slot] = dryingBud
                    val updatedData = currentData.copy(buds = updatedBuds)
                    
                    dryingTableManager.updateDryingTable(dryingTableData.location, updatedData)
                    dryingTableData = updatedData
                    
                    // Удаляем предмет из курсора СИНХРОННО
                    if (player.gameMode != org.bukkit.GameMode.CREATIVE) {
                        if (cursor.amount > 1) {
                            cursor.amount = cursor.amount - 1
                        } else {
                            player.setItemOnCursor(ItemStack(Material.AIR))
                        }
                    } else {
                        player.setItemOnCursor(ItemStack(Material.AIR))
                    }
                    
                    player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1f)
                    refresh()
                    return true
                } catch (e: Exception) {
                    plugin.logger.warning("Ошибка при создании шишки для сушки: ${e.message}")
                    e.printStackTrace()
                    player.sendMessage(Color.cc("&cОшибка при размещении шишки! Шишка не была удалена из инвентаря."))
                    return true
                }
            }
        }
        
        return false
    }
    
    /**
     * Создает предмет шишки из данных сушки
     * Если шишка высохла, автоматически использует следующее качество
     */
    private fun createBudItemFromDrying(bud: DryingBud): ItemStack? {
        // Проверяем, высохла ли шишка, и определяем финальное качество
        val actualQuality = if (bud.isDried()) {
            // Шишка высохла - используем следующее качество (если доступно)
            bud.getNextQuality() ?: bud.currentQuality
        } else {
            // Еще не высохла - используем текущее качество
            bud.currentQuality
        }
        
        val normalizedStrainName = normalizeStrainName(bud.strain) ?: bud.strain
        val driedItemId = "dried_$normalizedStrainName"
        
        var budItem = items.build(driedItemId, 1)
        
        // Если специфический сушеный предмет не найден, пробуем через cropItemFactory или через базовый сушеный предмет
        if (budItem == null || budItem.type == Material.AIR) {
            val genericItemId = when (actualQuality) {
                Quality.LQ -> "marijuana_bud_lq"
                Quality.MQ -> "marijuana_bud_mq"
                Quality.HQ -> "marijuana_bud_hq"
                Quality.LEGENDARY -> "marijuana_bud_legendary"
                else -> "marijuana_bud_mq"
            }
            budItem = cropItemFactory?.createRegistryItem(genericItemId, actualQuality, 1, true) 
                ?: items.build(genericItemId, 1)
        }
        
        // Если всё ещё нет предмета, создаем FALLBACK (как было раньше, но с правильным материалом)
        if (budItem == null || budItem.type == Material.AIR) {
            budItem = ItemStack(Material.GREEN_DYE, 1)
            val meta = budItem.itemMeta
            if (meta != null) {
                val baseModelData = plugin.config.getInt("marijuana.bud.customModelData.base", 4000)
                meta.setCustomModelData(baseModelData + actualQuality.ordinal)
                
                val itemIdKey = NamespacedKey(plugin, "md_item")
                meta.persistentDataContainer.set(itemIdKey, PersistentDataType.STRING, driedItemId)
                
                val qualityKey = NamespacedKey(plugin, "quality")
                meta.persistentDataContainer.set(qualityKey, PersistentDataType.STRING, actualQuality.name)
                
                budItem.itemMeta = meta
            }
        }
        
        // Масштабируем до WHEAT только если это реально требуется (но юзер хочет GREEN_DYE)
        // В коде была принудительная смена на WHEAT - УДАЛЯЕМ ЕЁ
        
        // Получаем мета для донастройки
        val meta = budItem.itemMeta ?: return budItem
        
        // Если у полученного предмета НЕТ CustomModelData, устанавливаем системную
        if (!meta.hasCustomModelData()) {
            val baseModelData = plugin.config.getInt("marijuana.bud.customModelData.base", 4000)
            meta.setCustomModelData(baseModelData + actualQuality.ordinal)
        }
        
        // Устанавливаем название, лор и PDC данные
        
        // Получаем название сорта (в верхнем регистре)
        val cropName = normalizeStrainNameForDisplay(bud.strain)
        
        // Устанавливаем название: &FШишка &A{СОРТ} (белый "Шишка" + зеленый название сорта)
        meta.setDisplayName("§fШишка §a$cropName")
        
        // Получаем описание сорта
        val strainDescription = getStrainDescription(bud.strain)
        
        // Формируем лор
        val lore = mutableListOf<String>()
        lore.add("") // Пустая строка
        lore.add("§7$strainDescription")
        lore.add("") // Пустая строка
        lore.add("§fКачество: ${getQualityDisplayName(actualQuality)}")
        lore.add("") // Пустая строка
        lore.add("§aНатуральное §7. §2Марихуана")
        lore.add("") // Пустая строка
        lore.add("§c§l! §6Вызывает зависимость")
        
        // Добавляем информацию об использованных удобрениях
        lore.add("")
        lore.add("§7Использовалось в выращивании:")
        
        val usedAdditives = mutableListOf<String>()
        if (bud.additives.growthAccelerator) usedAdditives.add("§fУскоритель роста")
        if (bud.additives.fertilizer) usedAdditives.add("§fУдобрение")
        if (bud.additives.chemicalFertilizer) usedAdditives.add("§fХимудобрение")
        
        if (usedAdditives.isEmpty()) {
            lore.add("§7- §fНичего")
        } else {
            usedAdditives.forEach { lore.add("§7- $it") }
        }
        
        meta.lore = lore
        
        // Добавляем PDC ключи
        val strainKey = NamespacedKey(plugin, "marijuana_strain")
        val qualityKey = NamespacedKey(plugin, "quality")
        val additivesKey = NamespacedKey(plugin, "marijuana_additives")
        
        // Нормализуем название сорта для PDC
        val normalizedStrain = normalizeStrainName(bud.strain)
        if (normalizedStrain != null) {
            meta.persistentDataContainer.set(strainKey, PersistentDataType.STRING, normalizedStrain)
        }
        
        // Добавляем качество в PDC
        meta.persistentDataContainer.set(qualityKey, PersistentDataType.STRING, actualQuality.name)
        
        // Добавляем информацию о добавках в PDC
        val additivesList = mutableListOf<String>()
        if (bud.additives.growthAccelerator) additivesList.add("growthAccelerator")
        if (bud.additives.fertilizer) additivesList.add("fertilizer")
        if (bud.additives.chemicalFertilizer) additivesList.add("chemicalFertilizer")
        if (additivesList.isNotEmpty()) {
            meta.persistentDataContainer.set(additivesKey, PersistentDataType.STRING, additivesList.joinToString(","))
        }
        
        budItem.itemMeta = meta
        return budItem
    }
}
