package me.manulcraft.manuldrugs.v2.crafting

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.consume.ConsumeItemState
import me.manulcraft.manuldrugs.v2.consume.ConsumePdc
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import me.manulcraft.manuldrugs.v2.consume.MethodItemFactory
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import me.manulcraft.manuldrugs.v2.engine.SubstanceIndex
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
import org.bukkit.persistence.PersistentDataType

/**
 * Регистратор крафта булика через Bukkit API (ShapedRecipe).
 * Форма: 2x2
 * Слот 1: ляпка гашиша
 * Слот 2: пустой булик
 * Слот 3: сигарета
 * Качество булика = (качество гашиша + качество сигареты) / 2, округление вниз
 */
class BulikCraftRegistrar(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val substances: SubstanceIndex?,
    private val methodItemFactory: MethodItemFactory?,
    private val cropItemFactory: CropItemFactory?,
    private val pdc: ConsumePdc
) : Listener {
    
    private val recipeKey = NamespacedKey(plugin, "bulik_from_hashish_shaped")
    
    fun register() {
        // Создаем ShapedRecipe с формой 2x2
        // _H
        // BC
        // где _ = пусто (не указываем, Bukkit сам обработает), H = ляпка гашиша, B = пустой булик, C = сигарета
        val output = ItemStack(Material.POTION, 1) // Placeholder, реальный результат устанавливается в PrepareItemCraftEvent
        
        val recipe = ShapedRecipe(recipeKey, output)
        recipe.shape(" H", "BC") // Используем пробел вместо AIR для пустого слота
        recipe.setIngredient('H', RecipeChoice.MaterialChoice(Material.BROWN_DYE)) // Ляпка гашиша использует BROWN_DYE
        recipe.setIngredient('B', RecipeChoice.MaterialChoice(Material.POTION)) // Пустой булик использует POTION
        recipe.setIngredient('C', RecipeChoice.MaterialChoice(Material.TORCH)) // Сигарета использует TORCH
        
        val added = plugin.server.addRecipe(recipe)
        if (added) {
            plugin.logger.info("✓ Зарегистрирован крафт булика (ShapedRecipe): ляпка гашиша + пустой булик + сигарета")
        } else {
            plugin.logger.warning("✗ Не удалось зарегистрировать крафт булика: рецепт уже существует")
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val inv = event.inventory as? CraftingInventory ?: return
        val matrix = inv.matrix
        
        // Проверяем размер матрицы (2x2 инвентарь или 3x3 верстак)
        // 2x2: matrix.size == 4 (индексы 0..3)
        // 3x3: matrix.size == 9 (индексы 0..8)
        
        // Для 2x2: слот 1 (ляпка), слот 2 (булик), слот 3 (сигарета)
        // Для 3x3: слот 1 (ляпка), слот 3 (булик), слот 4 (сигарета)
        
        val is3x3 = matrix.size == 9
        val hashishSlot = if (is3x3) 1 else 1
        val bulikSlot = if (is3x3) 3 else 2
        val cigaretteSlot = if (is3x3) 4 else 3
        
        // Проверяем слот с ляпкой гашиша
        val hashish = matrix[hashishSlot]
        if (hashish == null || hashish.type == Material.AIR) {
            // Не наш рецепт, не трогаем результат
            return
        }
        
        // Проверяем, что это ляпка гашиша (itemId начинается с "hashish_lump")
        val hashishId = items.readId(hashish)?.lowercase()
        if (hashishId == null || !hashishId.startsWith("hashish_lump")) {
            // Не наш рецепт, не трогаем результат
            return
        }
        
        // Получаем drugId из ляпки гашиша
        // Сначала пробуем получить из PDC
        val hashishMeta = hashish.itemMeta ?: return
        val hashishPdc = hashishMeta.persistentDataContainer
        var hashishDrugId = pdc.getString(hashishPdc, pdc.keyDrug)
        
        // Если drugId нет в PDC, используем маппинг по itemId
        if (hashishDrugId == null) {
            hashishDrugId = when (hashishId) {
                "hashish_lump_manul" -> "hashish_manul_ferruginea"
                "hashish_lump_pakistan" -> "hashish_pakistan"
                else -> null
            }
        }
        
        if (hashishDrugId == null) {
            // Не наш рецепт, не трогаем результат
            return
        }
        
        // Проверяем слот с пустым буликом
        val bulik = matrix[bulikSlot]
        if (bulik == null || bulik.type == Material.AIR) {
            // Не наш рецепт, не трогаем результат
            return
        }
        
        // Проверяем, что это пустой булик (method_item с method=bulik и state=empty)
        val bulikMeta = bulik.itemMeta ?: return
        val bulikPdc = bulikMeta.persistentDataContainer
        val bulikType = pdc.getString(bulikPdc, pdc.keyType)
        val bulikMethod = pdc.getString(bulikPdc, pdc.keyMethod)
        val bulikState = pdc.getString(bulikPdc, pdc.keyState)
        
        if (bulikType != "method_item" || bulikMethod != "bulik" || bulikState != "empty") {
            // Не наш рецепт, не трогаем результат
            return
        }
        
        // Проверяем слот с сигаретой
        val cigarette = matrix[cigaretteSlot]
        if (cigarette == null || cigarette.type == Material.AIR) {
            // Не наш рецепт, не трогаем результат
            return
        }
        
        // Проверяем, что это сигарета (method_item с method=cigarette и state=filled)
        val cigaretteMeta = cigarette.itemMeta ?: return
        val cigarettePdc = cigaretteMeta.persistentDataContainer
        val cigaretteType = pdc.getString(cigarettePdc, pdc.keyType)
        val cigaretteMethod = pdc.getString(cigarettePdc, pdc.keyMethod)
        val cigaretteState = pdc.getString(cigarettePdc, pdc.keyState)
        
        if (cigaretteType != "method_item" || cigaretteMethod != "cigarette" || cigaretteState != "filled") {
            // Не наш рецепт, не трогаем результат
            return
        }
        
        // Получаем качество из гашиша
        val hashishQuality = cropItemFactory?.getQuality(hashish)
        if (hashishQuality == null) {
            // Качество не найдено - очищаем результат
            inv.result = null
            return
        }
        
        // Получаем качество из сигареты
        val cigaretteQualityKey = NamespacedKey(plugin, "quality")
        val cigaretteQualityStr = cigarettePdc.get(cigaretteQualityKey, PersistentDataType.STRING)
        val cigaretteQuality = if (cigaretteQualityStr != null) {
            try {
                Quality.valueOf(cigaretteQualityStr)
            } catch (e: IllegalArgumentException) {
                null
            }
        } else {
            null
        }
        
        if (cigaretteQuality == null) {
            // Качество не найдено - очищаем результат
            inv.result = null
            return
        }
        
        // Вычисляем среднее качество и округляем вниз
        val qualityValue = when (hashishQuality) {
            Quality.LQ -> 0.5
            Quality.MQ -> 1.0
            Quality.HQ -> 1.5
            Quality.LEGENDARY -> 2.0
        }
        
        val cigaretteQualityValue = when (cigaretteQuality) {
            Quality.LQ -> 0.5
            Quality.MQ -> 1.0
            Quality.HQ -> 1.5
            Quality.LEGENDARY -> 2.0
        }
        
        val averageQuality = (qualityValue + cigaretteQualityValue) / 2.0
        // Округляем вниз: 0.5=LQ, 1=MQ, 1.5=HQ, 2=LEGENDARY
        // Если среднее = 1.25, округляем вниз до 1 = MQ
        val finalQuality = when {
            averageQuality < 1.0 -> Quality.LQ      // < 1.0 -> LQ (0.5-0.99)
            averageQuality < 1.5 -> Quality.MQ      // 1.0-1.49 -> MQ (включая 1.25)
            averageQuality < 2.0 -> Quality.HQ      // 1.5-1.99 -> HQ
            else -> Quality.LEGENDARY                // >= 2.0 -> LEGENDARY
        }
        
        // Получаем DrugSubstanceConfig из ляпки гашиша
        val sub = substances?.byItemId(hashishDrugId)
        if (sub == null || !sub.methods.containsKey(ConsumeMethodKey.BULIK)) {
            // Substance не найден - очищаем результат
            inv.result = null
            return
        }
        
        // Создаем булик с качеством
        val bulikFilled = methodItemFactory?.buildBulikFilled(sub, finalQuality, null)
        if (bulikFilled != null) {
            inv.result = bulikFilled.clone()
        } else {
            inv.result = null
        }
    }
}

