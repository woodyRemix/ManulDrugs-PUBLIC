package me.manulcraft.manuldrugs.v2.crafting

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.ChatColor
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.inventory.CraftingInventory

/**
 * Обработчик событий крафта для сохранения качества ингредиентов в результат.
 * Обрабатывает крафты из crafts.yml, которые требуют сохранения качества.
 */
class CraftsQualityHandler(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cropItemFactory: CropItemFactory,
    private val craftsConfig: CraftsConfig,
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

    @EventHandler
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val inv = event.inventory as? CraftingInventory ?: return
        val recipe = inv.recipe ?: return
        val key = (recipe as? org.bukkit.Keyed)?.key ?: return
        
        // Проверяем, что это наш крафт
        if (!key.namespace.equals(plugin.name, ignoreCase = true)) return
        val craftId = key.key.removePrefix("md_").lowercase()
        if (!qualityCrafts.contains(craftId)) return

        // Находим спецификацию крафта
        val spec = craftsConfig.crafts.find { it.id.lowercase() == craftId } ?: return
        
        // Проверяем ингредиенты и получаем качество
        val quality = getQualityFromIngredients(inv.matrix, spec)
        
        // Если качество null, значит качества не совпадают - отменяем крафт
        if (quality == null) {
            event.inventory.result = null
            return
        }
        
        // Создаём результат с правильным качеством
        val result = cropItemFactory.createRegistryItem(spec.output, quality, spec.amount, isRussian())
        if (result != null) {
            event.inventory.result = result
        } else {
            // Если не удалось создать с качеством, отменяем крафт
            event.inventory.result = null
        }
    }

    @EventHandler
    fun onCraftItem(event: CraftItemEvent) {
        val inv = event.inventory as? CraftingInventory ?: return
        val recipe = inv.recipe ?: return
        val key = (recipe as? org.bukkit.Keyed)?.key ?: return
        
        // Проверяем, что это наш крафт
        if (!key.namespace.equals(plugin.name, ignoreCase = true)) return
        val craftId = key.key.removePrefix("md_").lowercase()
        if (!qualityCrafts.contains(craftId)) return

        // Находим спецификацию крафта
        val spec = craftsConfig.crafts.find { it.id.lowercase() == craftId } ?: return
        
        // Проверяем ингредиенты и получаем качество
        val quality = getQualityFromIngredients(inv.matrix, spec)
        if (quality == null) {
            // Качество не совпадает - отменяем крафт
            event.isCancelled = true
            val player = event.whoClicked as? org.bukkit.entity.Player
            player?.sendMessage("${ChatColor.RED}Ингредиенты должны иметь одинаковое качество!")
            return
        }
        
        // Устанавливаем качество в результат
        val result = cropItemFactory.createRegistryItem(spec.output, quality, spec.amount, isRussian())
        if (result != null) {
            event.currentItem = result
        }
    }

    /**
     * Получает качество из ингредиентов крафта.
     * Проверяет, что все ингредиенты с качеством имеют одинаковое качество.
     * Возвращает качество или null, если качества не совпадают.
     */
    private fun getQualityFromIngredients(matrix: Array<org.bukkit.inventory.ItemStack?>, spec: CraftSpec): Quality? {
        val qualities = mutableListOf<Quality>()
        val usedIndices = mutableSetOf<Int>()
        
        // Группируем ингредиенты по itemId для правильного подсчета
        val inputGroups = spec.inputs.filter { it.itemId != null }.groupBy { it.itemId!!.lowercase() }
        
        // Для каждой группы ингредиентов находим соответствующие предметы в матрице
        for ((itemId, inputs) in inputGroups) {
            val neededCount = inputs.size
            
            // Находим все предметы этого типа в матрице
            val foundItems = mutableListOf<org.bukkit.inventory.ItemStack>()
            for ((index, stack) in matrix.withIndex()) {
                if (index in usedIndices) continue
                if (stack == null || stack.type == org.bukkit.Material.AIR) continue
                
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
}

