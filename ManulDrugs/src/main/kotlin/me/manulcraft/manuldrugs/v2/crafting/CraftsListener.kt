package me.manulcraft.manuldrugs.v2.crafting

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import me.manulcraft.manuldrugs.v2.engine.SubstanceIndex
import me.manulcraft.manuldrugs.v2.consume.MethodItemFactory
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import org.bukkit.Material
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack

/**
 * Динамический обработчик крафтов из crafts.yml.
 * Использует PrepareItemCraftEvent для установки результата.
 */
class CraftsListener(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val craftsConfig: CraftsConfig,
    private val cropItemFactory: CropItemFactory?,
    private val substances: SubstanceIndex?,
    private val methodItemFactory: MethodItemFactory?,
    private val isRussian: () -> Boolean
) : Listener {

    // Крафты, которые требуют сохранения качества
    private val qualityCrafts = setOf(
        "cigarette_from_tobacco",
        "joint_from_bud_afganka",
        "joint_from_bud_ak47",
        "joint_from_bud_ogkush",
        "joint_from_bud_whitewidow",
        "joint_from_bud_purple_rider"
    )

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = false)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val inv = event.inventory as? CraftingInventory ?: return
        val matrix = inv.matrix
        
        // Если результат уже установлен другим обработчиком (например, CraftingListener для бонга),
        // не трогаем его - это важно, чтобы не перезаписать результат от CraftingListener
        val currentResult = inv.result
        if (currentResult != null && currentResult.type != Material.AIR) {
            // Проверяем, не является ли это метод-предметом (бонг, булик, шприц и т.д.)
            val meta = currentResult.itemMeta
            if (meta != null) {
                // Проверяем CustomModelData для бонга (10001)
                val customModelData = if (meta.hasCustomModelData()) meta.customModelData else null
                if (customModelData == 10001) {
                    // Это бонг, не трогаем его
                    return
                }
                // Проверяем PDC на наличие method_item тега
                val pdc = meta.persistentDataContainer
                val typeKey = org.bukkit.NamespacedKey(plugin, "md_type")
                val type = pdc.get(typeKey, org.bukkit.persistence.PersistentDataType.STRING)
                if (type == "method_item") {
                    // Это метод-предмет (бонг, булик, шприц и т.д.), не трогаем его
                    return
                }
            }
            // Если это не метод-предмет, но результат уже установлен, не трогаем его
            return
        }
        
        // Проверяем каждый рецепт
        for (spec in craftsConfig.crafts) {
            if (spec.type != "shapeless") continue
            
            // Проверяем, подходит ли этот рецепт
            val result = tryMatchSpec(matrix, spec)
            if (result != null) {
                // Нашли подходящий рецепт - устанавливаем результат
                inv.result = result.clone()
                return
            }
        }
        // Если не нашли подходящий рецепт, не трогаем результат (другие обработчики могут обработать)
    }

    /**
     * Пытается сопоставить матрицу с конкретным рецептом.
     */
    private fun tryMatchSpec(matrix: Array<ItemStack?>, spec: CraftSpec): ItemStack? {
3        // Получаем все непустые предметы из матрицы
        val matrixItems = matrix.filterNotNull().filter { it.type != Material.AIR }
        
        // Проверяем количество предметов
        if (matrixItems.size != spec.inputs.size) {
            return null
        }
        
        // Группируем ингредиенты рецепта по типу (для правильной обработки дубликатов)
        val inputGroups = spec.inputs.groupBy { input ->
            when {
                input.material != null -> "material:${input.material!!.name}"
                input.itemId != null -> "item:${input.itemId!!.lowercase()}"
                else -> "unknown"
            }
        }
        
        // Создаем мутабельный список доступных предметов для сопоставления
        val availableItems = matrixItems.toMutableList()
        
        // Проверяем каждую группу ингредиентов
        for ((groupKey, inputs) in inputGroups) {
            val neededCount = inputs.size
            
            // Ищем подходящие предметы в доступных
            var foundCount = 0
            val itemsToRemove = mutableListOf<ItemStack>()
            
            for (item in availableItems) {
                if (foundCount >= neededCount) break
                
                // Проверяем, подходит ли этот предмет для любого ингредиента из группы
                if (inputs.any { matchesInput(item, it) }) {
                    itemsToRemove.add(item)
                    foundCount++
                }
            }
            
            // Если не нашли нужное количество, рецепт не подходит
            if (foundCount < neededCount) {
                return null
            }
            
            // Удаляем найденные предметы из доступных
            itemsToRemove.forEach { availableItems.remove(it) }
        }
        
        // Все ингредиенты найдены - создаем результат
        // Если это крафт косяка (joint_from_bud_*), используем MethodItemFactory
        if (spec.id.startsWith("joint_from_bud_") && substances != null && methodItemFactory != null) {
            // Находим шишку в ингредиентах (ищем itemId, который является шишкой)
            val budInput = spec.inputs.firstOrNull { it.itemId != null && 
                listOf("afganka", "ak47", "ogkush", "whitewidow", "purple_rider").contains(it.itemId!!.lowercase()) 
            }
            
            if (budInput != null && budInput.itemId != null) {
                val budItemId = budInput.itemId!!.lowercase()
                // Ищем Substance по itemId шишки
                val sub = substances.byItemId(budItemId)
                
                if (sub != null && sub.methods.containsKey(ConsumeMethodKey.JOINT)) {
                    // Получаем качество напрямую из шишки в матрице
                    val quality = if (cropItemFactory != null) {
                        // Находим шишку в матрице
                        val budStack = matrix.firstOrNull { stack ->
                            stack != null && stack.type != Material.AIR && 
                            items.readId(stack)?.lowercase() == budItemId
                        }
                        // Получаем quality из PDC шишки
                        budStack?.let { 
                            val meta = it.itemMeta
                            if (meta != null) {
                                val pdc = meta.persistentDataContainer
                                val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
                                val qualityStr = pdc.get(qualityKey, org.bukkit.persistence.PersistentDataType.STRING)
                                if (qualityStr != null) {
                                    // Quality есть в PDC, используем его
                                    try {
                                        Quality.valueOf(qualityStr)
                                    } catch (e: IllegalArgumentException) {
                                        null
                                    }
                                } else {
                                    // Quality нет в PDC, возвращаем null
                                    null
                                }
                            } else {
                                null
                            }
                        }
                    } else null
                    // plugin.logger.info("[JOINT CRAFT] Quality from bud: $quality, budItemId: $budItemId")
                    return methodItemFactory.buildJoint(sub, quality)
                }
            }
        }
        
        // Если это крафт сигареты из табака (cigarette_from_tobacco), используем MethodItemFactory с качеством
        if (spec.id == "cigarette_from_tobacco" && substances != null && methodItemFactory != null && cropItemFactory != null) {
            // Находим табак в ингредиентах
            val tobaccoInput = spec.inputs.firstOrNull { it.itemId != null && it.itemId!!.lowercase() == "tobacco" }
            
            if (tobaccoInput != null) {
                // Ищем Substance по itemId табака
                val sub = substances.byItemId("tobacco")
                
                if (sub != null && sub.methods.containsKey(ConsumeMethodKey.CIGARETTE)) {
                    // Получаем качество из обоих табаков и проверяем, что они одинаковые
                    val tobaccoStacks = matrix.filterNotNull().filter { stack ->
                        stack.type != Material.AIR && 
                        items.readId(stack)?.lowercase() == "tobacco"
                    }
                    
                    if (tobaccoStacks.size < 2) {
                        // Не нашли два табака
                        return null
                    }
                    
                    // Получаем качества всех табаков
                    val qualities = tobaccoStacks.mapNotNull { stack ->
                        cropItemFactory.getQuality(stack)
                    }.distinct()
                    
                    // Проверяем, что все табаки имеют одинаковое качество
                    if (qualities.size != 1) {
                        // Качества не совпадают - отменяем крафт
                        return null
                    }
                    
                    val quality = qualities.firstOrNull()
                    return methodItemFactory.buildCigaretteFilled(sub, quality)
                }
            }
        }
        
        // Если это крафт шприца с героином (heroin_syringe_craft), используем MethodItemFactory с качеством и чистотой
        if (spec.id == "heroin_syringe_craft" && substances != null && methodItemFactory != null && cropItemFactory != null) {
            // Находим героин в ингредиентах
            val heroinInput = spec.inputs.firstOrNull { it.itemId != null && it.itemId!!.lowercase() == "heroin" }
            
            if (heroinInput != null) {
                // Ищем Substance по itemId героина
                val sub = substances.byItemId("heroin")
                
                if (sub != null && sub.methods.containsKey(ConsumeMethodKey.SYRINGE)) {
                    // Получаем качество и чистоту из героина
                    val heroinStack = matrix.firstOrNull { stack ->
                        stack != null && stack.type != Material.AIR && items.readId(stack)?.lowercase() == "heroin"
                    }
                    
                    val quality = heroinStack?.let { cropItemFactory.getQuality(it) }
                    val purity = heroinStack?.let { cropItemFactory.getPurity(it) }
                    
                    return methodItemFactory.buildSyringeFilled(sub, quality, purity)
                }
            }
        }
        
        // Если это крафт с качеством, обрабатываем качество
        if (qualityCrafts.contains(spec.id.lowercase()) && cropItemFactory != null) {
            val quality = getQualityFromIngredients(matrix, spec)
            if (quality == null) {
                // Качества не совпадают - отменяем крафт
                return null
            }
            return cropItemFactory.createRegistryItem(spec.output, quality, spec.amount, isRussian())
        }
        
        // Обычный крафт без качества
        val outputStack = items.build(spec.output, spec.amount)
        return outputStack
    }

    /**
     * Получает качество из ингредиентов крафта.
     * Проверяет, что все ингредиенты с качеством имеют одинаковое качество.
     */
    private fun getQualityFromIngredients(matrix: Array<ItemStack?>, spec: CraftSpec): Quality? {
        if (cropItemFactory == null) return Quality.MQ
        
        val qualities = mutableListOf<Quality>()
        val usedIndices = mutableSetOf<Int>()
        
        // Группируем ингредиенты по itemId для правильного подсчета
        val inputGroups = spec.inputs.filter { it.itemId != null }.groupBy { it.itemId!!.lowercase() }
        
        // Для каждой группы ингредиентов находим соответствующие предметы в матрице
        for ((itemId, inputs) in inputGroups) {
            val neededCount = inputs.size
            
            // Находим все предметы этого типа в матрице
            val foundItems = mutableListOf<ItemStack>()
            for ((index, stack) in matrix.withIndex()) {
                if (index in usedIndices) continue
                if (stack == null || stack.type == Material.AIR) continue
                
                val stackItemId = items.readId(stack)?.lowercase()
                if (stackItemId == itemId) {
                    foundItems.add(stack)
                    usedIndices.add(index)
                    if (foundItems.size >= neededCount) break
                }
            }
            
            // Если не нашли нужное количество, возвращаем null
            if (foundItems.size < neededCount) return null
            
            // Проверяем качество всех найденных предметов
            for (item in foundItems) {
                val quality = cropItemFactory.getQuality(item)
                qualities.add(quality)
            }
        }
        
        // Если нет ингредиентов с качеством, возвращаем стандартное качество
        if (qualities.isEmpty()) return Quality.MQ
        
        // Проверяем, что все качества одинаковые
        val firstQuality = qualities.first()
        if (qualities.any { it != firstQuality }) {
            return null // Качества не совпадают
        }
        
        return firstQuality
    }

    /**
     * Проверяет, соответствует ли предмет ингредиенту рецепта.
     */
    private fun matchesInput(stack: ItemStack, input: CraftInput): Boolean {
        return when {
            input.material != null -> {
                // Ванильный материал
                stack.type == input.material
            }
            input.itemId != null -> {
                // Кастомный предмет
                val stackItemId = items.readId(stack)
                stackItemId?.equals(input.itemId, ignoreCase = true) == true
            }
            else -> false
        }
    }
}

