package me.manulcraft.manuldrugs.v2.crafting

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.consume.MethodItemFactory
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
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
 * Регистратор крафта косяка через Bukkit API (ShapedRecipe).
 * Форма: 2x2
 * Слоты 0,1: бумага
 * Слоты 2,3: шишки (любые, но с одинаковым качеством)
 */
class JointCraftRegistrar(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val substances: SubstanceIndex?,
    private val methodItemFactory: MethodItemFactory?,
    private val cropItemFactory: CropItemFactory?
) : Listener {
    
    private val recipeKey = NamespacedKey(plugin, "joint_from_buds_shaped")
    
    fun register() {
        // Создаем ShapedRecipe с формой 2x2
        // PP
        // BB
        // где P = PAPER, B = любая шишка (проверяем в PrepareItemCraftEvent)
        val output = ItemStack(Material.PAPER, 1) // Placeholder, реальный результат устанавливается в PrepareItemCraftEvent
        
        val recipe = ShapedRecipe(recipeKey, output)
        recipe.shape("PP", "BB")
        recipe.setIngredient('P', Material.PAPER)
        recipe.setIngredient('B', RecipeChoice.MaterialChoice(Material.GREEN_DYE))
        
        val added = plugin.server.addRecipe(recipe)
        if (added) {
            plugin.logger.info("✓ Зарегистрирован крафт косяка (ShapedRecipe): 2 бумаги + 2 шишки")
        } else {
            plugin.logger.warning("✗ Не удалось зарегистрировать крафт косяка: рецепт уже существует")
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val inv = event.inventory as? CraftingInventory ?: return
        val matrix = inv.matrix
        
        // Проверяем размер матрицы (2x2 инвентарь или 3x3 верстак)
        // 2x2: matrix.size == 4 (индексы 0..3)
        // 3x3: matrix.size == 9 (индексы 0..8)
        
        // Для 2x2: слоты 0,1 - бумага, слоты 2,3 - шишки
        // Для 3x3: слоты 0,1 - бумага, слоты 3,4 - шишки (первая строка: 0,1,2; вторая: 3,4,5)
        
        val is3x3 = matrix.size == 9
        val paperSlot1 = if (is3x3) 0 else 0
        val paperSlot2 = if (is3x3) 1 else 1
        val budSlot1 = if (is3x3) 3 else 2
        val budSlot2 = if (is3x3) 4 else 3
        
        // Проверяем слоты с бумагой
        val paper0 = matrix[paperSlot1]
        val paper1 = matrix[paperSlot2]
        if (paper0 == null || paper0.type != Material.PAPER || 
            paper1 == null || paper1.type != Material.PAPER) {
            // Не бумага в нужных слотах - не наш рецепт, не трогаем результат
            return
        }
        
        // Проверяем слоты с шишками
        val bud2 = matrix[budSlot1]
        val bud3 = matrix[budSlot2]
        
        if (bud2 == null || bud2.type == Material.AIR ||
            bud3 == null || bud3.type == Material.AIR) {
            // Нет шишек в нужных слотах - не наш рецепт, не трогаем результат
            return
        }
        
        // Проверяем, что это действительно шишки (проверяем по itemId)
        val bud2Id = items.readId(bud2)?.lowercase()
        val bud3Id = items.readId(bud3)?.lowercase()
        
        // Список известных шишек
        val knownBuds = listOf("afganka", "ak47", "ogkush", "whitewidow", "purple_rider")
        
        if (bud2Id == null || !knownBuds.contains(bud2Id) ||
            bud3Id == null || !knownBuds.contains(bud3Id)) {
            // Это не шишки - не наш рецепт, не трогаем результат
            return
        }
        
        // Получаем качество из обеих шишек
        val quality2 = cropItemFactory?.getQuality(bud2)
        val quality3 = cropItemFactory?.getQuality(bud3)
        
        // Проверяем, что качества одинаковые (шишки могут быть разных сортов, но качество должно совпадать)
        if (quality2 == null || quality3 == null || quality2 != quality3) {
            // Качества не совпадают - очищаем результат
            inv.result = null
            return
        }
        
        // Получаем DrugSubstanceConfig из первой шишки (можно использовать любую, так как качество одинаковое)
        // Маппинг между itemId шишки (из items.yml) и itemId substance (из substances.yml)
        val substanceItemId = when (bud2Id) {
            "ogkush" -> "og_kush"
            "whitewidow" -> "white_widow"
            "purple_rider" -> "purple_rider"
            "ak47" -> "ak47"
            "afganka" -> "afganka"
            else -> bud2Id
        }
        
        val sub = substances?.byItemId(substanceItemId)
        if (sub == null || !sub.methods.containsKey(ConsumeMethodKey.JOINT)) {
            // Не нашли Substance или не поддерживает косяк - очищаем результат
            inv.result = null
            return
        }
        
        // Создаем косяк с качеством
        val joint = methodItemFactory?.buildJoint(sub, quality2)
        if (joint != null) {
            inv.result = joint.clone()
        } else {
            inv.result = null
        }
    }
}

