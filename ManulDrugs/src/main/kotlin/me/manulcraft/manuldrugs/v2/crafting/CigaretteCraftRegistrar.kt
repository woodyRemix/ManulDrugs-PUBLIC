package me.manulcraft.manuldrugs.v2.crafting

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.consume.MethodItemFactory
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.engine.SubstanceIndex
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.RecipeChoice
import org.bukkit.inventory.ShapedRecipe

/**
 * Регистратор крафта сигареты через Bukkit API (ShapedRecipe).
 * Форма: 2x2
 * Слоты 0,1: бумага
 * Слоты 2,3: табак (с одинаковым качеством)
 */
class CigaretteCraftRegistrar(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val substances: SubstanceIndex?,
    private val methodItemFactory: MethodItemFactory?,
    private val cropItemFactory: CropItemFactory?
) : Listener {
    
    private val recipeKey = NamespacedKey(plugin, "cigarette_from_tobacco_shaped")
    
    fun register() {
        // Создаем ShapedRecipe с формой 2x2
        // PP
        // TT
        // где P = PAPER, T = табак (проверяем в PrepareItemCraftEvent)
        val output = ItemStack(Material.PAPER, 1) // Placeholder, реальный результат устанавливается в PrepareItemCraftEvent
        
        val recipe = ShapedRecipe(recipeKey, output)
        recipe.shape("PP", "TT")
        recipe.setIngredient('P', Material.PAPER)
        recipe.setIngredient('T', RecipeChoice.MaterialChoice(Material.GREEN_DYE)) // Табак использует GREEN_DYE
        
        val added = plugin.server.addRecipe(recipe)
        if (added) {
            plugin.logger.info("✓ Зарегистрирован крафт сигареты (ShapedRecipe): 2 бумаги + 2 табака")
        } else {
            plugin.logger.warning("✗ Не удалось зарегистрировать крафт сигареты: рецепт уже существует")
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val inv = event.inventory as? CraftingInventory ?: return
        val matrix = inv.matrix
        
        // Проверяем размер матрицы (2x2 инвентарь или 3x3 верстак)
        // 2x2: matrix.size == 4 (индексы 0..3)
        // 3x3: matrix.size == 9 (индексы 0..8)
        
        // Для 2x2: слоты 0,1 - бумага, слоты 2,3 - табак
        // Для 3x3: слоты 0,1 - бумага, слоты 3,4 - табак (первая строка: 0,1,2; вторая: 3,4,5)
        
        val is3x3 = matrix.size == 9
        val paperSlot1 = if (is3x3) 0 else 0
        val paperSlot2 = if (is3x3) 1 else 1
        val tobaccoSlot1 = if (is3x3) 3 else 2
        val tobaccoSlot2 = if (is3x3) 4 else 3
        
        // Проверяем слоты с бумагой
        val paper0 = matrix[paperSlot1]
        val paper1 = matrix[paperSlot2]
        if (paper0 == null || paper0.type != Material.PAPER || 
            paper1 == null || paper1.type != Material.PAPER) {
            // Не бумага в нужных слотах - не наш рецепт, не трогаем результат
            return
        }
        
        // Проверяем слоты с табаком
        val tobacco1 = matrix[tobaccoSlot1]
        val tobacco2 = matrix[tobaccoSlot2]
        
        if (tobacco1 == null || tobacco1.type == Material.AIR ||
            tobacco2 == null || tobacco2.type == Material.AIR) {
            // Нет табака в нужных слотах - не наш рецепт, не трогаем результат
            return
        }
        
        // Проверяем, что это действительно табак (проверяем по itemId)
        val tobacco1Id = items.readId(tobacco1)?.lowercase()
        val tobacco2Id = items.readId(tobacco2)?.lowercase()
        
        if (tobacco1Id != "tobacco" || tobacco2Id != "tobacco") {
            // Это не табак - не наш рецепт, не трогаем результат
            return
        }
        
        // Получаем качество из обеих табаков
        val quality1 = cropItemFactory?.getQuality(tobacco1)
        val quality2 = cropItemFactory?.getQuality(tobacco2)
        
        // Проверяем, что качества одинаковые
        if (quality1 == null || quality2 == null || quality1 != quality2) {
            // Качества не совпадают - очищаем результат
            inv.result = null
            return
        }
        
        // Получаем DrugSubstanceConfig для табака
        val sub = substances?.byItemId("tobacco")
        if (sub == null || !sub.methods.containsKey(ConsumeMethodKey.CIGARETTE)) {
            // Не нашли Substance или не поддерживает сигарету - очищаем результат
            inv.result = null
            return
        }
        
        // Создаем сигарету с качеством
        val cigarette = methodItemFactory?.buildCigaretteFilled(sub, quality1)
        if (cigarette != null) {
            inv.result = cigarette.clone()
        } else {
            inv.result = null
        }
    }
}

