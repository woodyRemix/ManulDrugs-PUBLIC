package me.manulcraft.manuldrugs.v2.crafting

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.consume.ConsumeItemState
import me.manulcraft.manuldrugs.v2.consume.ConsumePdc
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
import org.bukkit.inventory.ShapelessRecipe

/**
 * Регистратор крафта шприца с героином через Bukkit API (ShapelessRecipe).
 * Shapeless: героин + пустой шприц
 * Качество и чистота берутся от героина
 */
class SyringeCraftRegistrar(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val substances: SubstanceIndex?,
    private val methodItemFactory: MethodItemFactory?,
    private val cropItemFactory: CropItemFactory?,
    private val pdc: ConsumePdc
) : Listener {
    
    private val recipeKey = NamespacedKey(plugin, "syringe_with_heroin_shapeless")
    
    fun register() {
        // Создаем ShapelessRecipe: героин + пустой шприц
        val output = ItemStack(Material.IRON_NUGGET, 1) // Placeholder, реальный результат устанавливается в PrepareItemCraftEvent
        
        val recipe = ShapelessRecipe(recipeKey, output)
        recipe.addIngredient(RecipeChoice.MaterialChoice(Material.LIGHT_GRAY_DYE)) // Героин использует LIGHT_GRAY_DYE
        recipe.addIngredient(RecipeChoice.MaterialChoice(Material.IRON_NUGGET)) // Пустой шприц использует IRON_NUGGET
        
        val added = plugin.server.addRecipe(recipe)
        if (added) {
            plugin.logger.info("✓ Зарегистрирован крафт шприца с героином (ShapelessRecipe): героин + пустой шприц")
        } else {
            plugin.logger.warning("✗ Не удалось зарегистрировать крафт шприца с героином: рецепт уже существует")
        }
    }
    
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val inv = event.inventory as? CraftingInventory ?: return
        val matrix = inv.matrix
        
        // Ищем героин и пустой шприц в матрице (shapeless - порядок не важен)
        var heroin: ItemStack? = null
        var syringe: ItemStack? = null
        
        for (item in matrix) {
            if (item == null || item.type == Material.AIR) continue
            
            // Проверяем, что это героин
            val itemId = items.readId(item)?.lowercase()
            if (itemId == "heroin") {
                heroin = item
                continue
            }
            
            // Проверяем, что это пустой шприц (method_item с method=syringe и state=empty)
            val meta = item.itemMeta ?: continue
            val itemPdc = meta.persistentDataContainer
            val itemType = pdc.getString(itemPdc, pdc.keyType)
            val itemMethod = pdc.getString(itemPdc, pdc.keyMethod)
            val itemState = pdc.getString(itemPdc, pdc.keyState)
            
            if (itemType == "method_item" && itemMethod == "syringe" && itemState == "empty") {
                syringe = item
                continue
            }
        }
        
        // Проверяем, что нашли оба ингредиента
        if (heroin == null || syringe == null) {
            // Не наш рецепт, не трогаем результат
            return
        }
        
        // Получаем качество и чистоту из героина
        val quality = cropItemFactory?.getQuality(heroin)
        val purity = cropItemFactory?.getPurity(heroin)
        
        // Получаем DrugSubstanceConfig для героина
        val sub = substances?.byItemId("heroin")
        if (sub == null || !sub.methods.containsKey(ConsumeMethodKey.SYRINGE)) {
            // Substance не найден - очищаем результат
            inv.result = null
            return
        }
        
        // Создаем шприц с героином, качеством и чистотой
        val syringeFilled = methodItemFactory?.buildSyringeFilled(sub, quality, purity)
        if (syringeFilled != null) {
            inv.result = syringeFilled.clone()
        } else {
            inv.result = null
        }
    }
}

