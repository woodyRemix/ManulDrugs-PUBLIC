package me.manulcraft.manuldrugs.v2.crops

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.persistence.PersistentDataType

/**
 * Factory for creating crop-related items with quality support.
 * Simplified version that works with existing ItemRegistry.
 */
class CropItemFactory(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry
) {
    private val qualityKey = NamespacedKey(plugin, "quality")
    private val purityKey = NamespacedKey(plugin, "purity")

    fun createRegistryItem(itemId: String, quality: Quality, amount: Int, russian: Boolean): ItemStack? {
        var stack = items.build(itemId, amount) ?: return null
        
        // Если это шишка марихуаны, убеждаемся, что используется GREEN_DYE
        if (itemId.startsWith("marijuana_bud_") || itemId.matches(Regex("^(ogkush|ak47|whitewidow|purple_rider|silver_haze|afganka)$"))) {
            // Сохраняем customModelData из исходного предмета ДО любых изменений
            val originalMeta = stack.itemMeta
            val originalCustomModelData = originalMeta?.customModelData
            
            if (stack.type != org.bukkit.Material.GREEN_DYE) {
                val oldMeta = stack.itemMeta
                val newStack = org.bukkit.inventory.ItemStack(org.bukkit.Material.GREEN_DYE, amount)
                val newMeta = newStack.itemMeta
                if (newMeta != null && oldMeta != null) {
                    val oldDisplayName = oldMeta.displayName
                    val oldLore = oldMeta.lore
                    val oldCustomModelData = oldMeta.customModelData
                    if (oldDisplayName != null) {
                        newMeta.setDisplayName(oldDisplayName)
                    }
                    if (oldLore != null) {
                        newMeta.lore = oldLore
                    }
                    // Копируем customModelData из старого meta
                    if (oldCustomModelData != null && oldCustomModelData != 0) {
                        newMeta.setCustomModelData(oldCustomModelData)
                    }
                    // Копируем все PDC данные
                    oldMeta.persistentDataContainer.keys.forEach { key ->
                        val value = oldMeta.persistentDataContainer.get(key, PersistentDataType.STRING)
                        if (value != null) {
                            newMeta.persistentDataContainer.set(key, PersistentDataType.STRING, value)
                        }
                    }
                    newStack.itemMeta = newMeta
                    stack = newStack
                }
            }
            
            // Устанавливаем CustomModelData из конфига только если он не был установлен из items.yml
            val stackMeta = stack.itemMeta ?: return stack
            // Проверяем текущее значение customModelData в stackMeta (после всех изменений)
            val currentModelData = stackMeta.customModelData
            
            if (currentModelData == null || currentModelData == 0) {
                // Если customModelData не установлен, используем значение из конфига
                val baseModelData = plugin.config.getInt("marijuana.bud.customModelData.base", 4000)
                val modelData = baseModelData + quality.ordinal
                stackMeta.setCustomModelData(modelData)
                stack.itemMeta = stackMeta
            }
            // Если customModelData уже установлен из items.yml, не трогаем его - оставляем как есть
        }
        
        // Для coca_leaves и opium_latex не устанавливаем качество
        val itemsWithoutQuality = listOf("coca_leaves", "opium_latex")
        if (itemsWithoutQuality.contains(itemId.lowercase())) {
            // Возвращаем предмет без качества
            return stack
        }
        
        // Add quality to PDC
        val finalMeta = stack.itemMeta ?: return stack
        finalMeta.persistentDataContainer.set(qualityKey, PersistentDataType.STRING, quality.name)
        stack.itemMeta = finalMeta
        
        // Обновляем лор после установки quality
        return items.updateLoreWithQualityAndPurity(stack)
    }

    fun getQuality(stack: ItemStack?): Quality {
        if (stack == null || !stack.hasItemMeta()) return Quality.MQ
        val meta = stack.itemMeta ?: return Quality.MQ
        val qualityStr = meta.persistentDataContainer.get(qualityKey, PersistentDataType.STRING) ?: return Quality.MQ
        return try {
            Quality.valueOf(qualityStr)
        } catch (e: IllegalArgumentException) {
            Quality.MQ
        }
    }

    /**
     * Получить чистоту предмета (в процентах 0-100)
     * Если чистота не установлена, возвращает null
     */
    fun getPurity(stack: ItemStack?): Double? {
        if (stack == null || !stack.hasItemMeta()) return null
        val meta = stack.itemMeta ?: return null
        return meta.persistentDataContainer.get(purityKey, PersistentDataType.DOUBLE)
    }

    /**
     * Установить чистоту предмета (в процентах 0-100)
     * Также обновляет качество предмета и лор на основе чистоты
     */
    fun setPurity(stack: ItemStack?, purity: Double): ItemStack? {
        if (stack == null) return null
        val meta = stack.itemMeta ?: return stack

        // Устанавливаем чистоту
        meta.persistentDataContainer.set(purityKey, PersistentDataType.DOUBLE, purity)

        // Автоматически устанавливаем качество на основе чистоты
        val purityTier = PurityTier.fromPurity(purity)
        val quality = when (purityTier) {
            PurityTier.LOW -> Quality.LQ
            PurityTier.STANDARD -> Quality.MQ
            PurityTier.HIGH -> Quality.HQ
            PurityTier.LEGENDARY -> Quality.LEGENDARY
        }
        
        // ВАЖНО: Сохраняем качество в PDC ПЕРЕД установкой itemMeta
        meta.persistentDataContainer.set(qualityKey, PersistentDataType.STRING, quality.name)
        
        // Устанавливаем meta обратно в stack, чтобы PDC сохранился
        stack.itemMeta = meta
        
        // Проверяем, что качество действительно сохранилось в PDC
        val savedQuality = stack.itemMeta?.persistentDataContainer?.get(qualityKey, PersistentDataType.STRING)
        if (savedQuality != quality.name) {
            plugin.logger.warning("Качество не сохранилось в PDC! Ожидалось: ${quality.name}, получено: $savedQuality")
        }
        
        // ВСЕГДА используем updateLoreWithQualityAndPurity для правильного обновления лора
        // Это гарантирует, что качество и чистота будут правильно отображены с цветами
        return items.updateLoreWithQualityAndPurity(stack)
    }

    /**
     * Обновляет лор предмета с информацией о чистоте и качестве
     */
    private fun updatePurityLore(meta: org.bukkit.inventory.meta.ItemMeta, purity: Double, purityTier: PurityTier) {
        val existingLore = meta.lore ?: mutableListOf()

        // Удаляем существующие строки о чистоте и качестве
        val filteredLore = existingLore.filterNot { line ->
            val lineLower = line.lowercase()
            lineLower.contains("чистота:") || lineLower.contains("качество:")
        }

        // Получаем качество из PDC или определяем на основе чистоты
        val qualityStr = meta.persistentDataContainer.get(qualityKey, org.bukkit.persistence.PersistentDataType.STRING)
        val quality = if (qualityStr != null) {
            try {
                Quality.valueOf(qualityStr)
            } catch (e: IllegalArgumentException) {
                // Если не удалось распарсить, определяем на основе чистоты
                when (purityTier) {
                    PurityTier.LOW -> Quality.LQ
                    PurityTier.STANDARD -> Quality.MQ
                    PurityTier.HIGH -> Quality.HQ
                    PurityTier.LEGENDARY -> Quality.LEGENDARY
                }
            }
        } else {
            // Если качества нет в PDC, определяем на основе чистоты
            when (purityTier) {
                PurityTier.LOW -> Quality.LQ
                PurityTier.STANDARD -> Quality.MQ
                PurityTier.HIGH -> Quality.HQ
                PurityTier.LEGENDARY -> Quality.LEGENDARY
            }
        }
        
        // Получаем цветное отображение качества
        val qualityDisplay = getQualityDisplayNameForLore(quality)

        // Добавляем информацию о чистоте и качестве
        val purityLore = mutableListOf<String>()
        purityLore.add("§7Чистота: §b${String.format("%.1f", purity)}%")
        purityLore.add("§7Качество: $qualityDisplay")

        // Вставляем информацию о чистоте и качестве в начало лора
        val newLore = mutableListOf<String>()
        newLore.addAll(purityLore)
        newLore.addAll(filteredLore)

        meta.lore = newLore
    }
    
    /**
     * Получает отображаемое имя качества с цветовой подсветкой для лора
     */
    private fun getQualityDisplayNameForLore(quality: Quality): String {
        // Градиент для легендарного качества
        val LEGENDARY_GRADIENT = "&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е"
        
        return when (quality) {
            Quality.LQ -> {
                // Низкое качество - красный цвет
                "${org.bukkit.ChatColor.RED}Низкое"
            }
            Quality.MQ -> {
                // Стандартное качество - желтый цвет
                "${org.bukkit.ChatColor.YELLOW}Стандартное"
            }
            Quality.HQ -> {
                // Высокое качество - зеленый цвет
                "${org.bukkit.ChatColor.GREEN}Высокое"
            }
            Quality.LEGENDARY -> {
                // Легендарное качество - градиент
                me.manulcraft.manuldrugs.util.Color.cc(LEGENDARY_GRADIENT)
            }
        }
    }

    /**
     * Установить качество предмета напрямую (без изменения чистоты)
     */
    fun setQuality(stack: ItemStack?, quality: Quality): ItemStack? {
        if (stack == null) return null
        val meta = stack.itemMeta ?: return stack

        // ВАЖНО: Сохраняем качество в PDC ПЕРЕД установкой itemMeta
        meta.persistentDataContainer.set(qualityKey, PersistentDataType.STRING, quality.name)
        
        // Устанавливаем meta обратно в stack, чтобы PDC сохранился
        stack.itemMeta = meta
        
        // Проверяем, что качество действительно сохранилось в PDC
        val savedQuality = stack.itemMeta?.persistentDataContainer?.get(qualityKey, PersistentDataType.STRING)
        if (savedQuality != quality.name) {
            plugin.logger.warning("Качество не сохранилось в PDC при setQuality! Ожидалось: ${quality.name}, получено: $savedQuality")
        }
        
        // Обновляем лор
        return items.updateLoreWithQualityAndPurity(stack)
    }

    /**
     * Создать предмет с заданной чистотой
     */
    fun createRegistryItemWithPurity(itemId: String, purity: Double, amount: Int, russian: Boolean): ItemStack? {
        val stack = items.build(itemId, amount) ?: return null
        return setPurity(stack, purity)
    }

    fun createSeedItem(config: CropConfig, russian: Boolean): ItemStack? {
        // Семена создаются без качества
        val seedsId = config.getItems()?.seedsItemId ?: return null
        return items.build(seedsId, 1)
    }

    fun createCropItem(config: CropConfig, russian: Boolean, quality: Quality): ItemStack? {
        val cropId = config.getItems()?.cropItemId ?: return null
        return createRegistryItem(cropId, quality, 1, russian)
    }

    fun createDriedItem(config: CropConfig, russian: Boolean, quality: Quality): ItemStack? {
        val driedId = config.getItems()?.driedItemId ?: return null
        return createRegistryItem(driedId, quality, 1, russian)
    }

    fun createJointItem(config: CropConfig, russian: Boolean, recipeType: String, quality: Quality): ItemStack? {
        val jointId = config.getItems()?.jointItemId ?: return null
        return createRegistryItem(jointId, quality, 1, russian)
    }

    fun randomQuality(config: CropConfig): Quality {
        val quality = config.getDefinition().quality ?: return Quality.MQ
        val sum = quality.sum()
        if (sum <= 0) return Quality.MQ
        
        val r = (Math.random() * sum).toInt() + 1
        return when {
            r <= quality.lq -> Quality.LQ
            r <= quality.lq + quality.mq -> Quality.MQ
            else -> Quality.HQ
        }
    }

    fun randomQualitySynthetic(): Quality {
        val lq = plugin.config.getInt("quality.synth.LQ", 50)
        val mq = plugin.config.getInt("quality.synth.MQ", 35)
        val hq = plugin.config.getInt("quality.synth.HQ", 15)
        val sum = maxOf(1, lq + mq + hq)
        val r = (Math.random() * sum).toInt() + 1
        return when {
            r <= lq -> Quality.LQ
            r <= lq + mq -> Quality.MQ
            else -> Quality.HQ
        }
    }
}

