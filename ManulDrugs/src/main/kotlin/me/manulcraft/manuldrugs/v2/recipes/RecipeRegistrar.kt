package me.manulcraft.manuldrugs.v2.recipes

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.Recipe
import org.bukkit.inventory.RecipeChoice

/**
 * Handles registration/unregistration of Bukkit recipes sourced from data registries.
 */
class RecipeRegistrar(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cropItemFactory: CropItemFactory,
    private val recipeRegistry: RecipeRegistry,
    private val isRussian: () -> Boolean
) {

    fun registerAll() {
        purgePluginRecipes()
        registerDataRecipes()
    }

    fun purgePluginRecipes() {
        try {
            val iterator = plugin.server.recipeIterator()
            while (iterator.hasNext()) {
                val r = iterator.next()
                if (r is org.bukkit.Keyed) {
                    val key = r.key
                    if (key != null && key.namespace.equals(plugin.name, ignoreCase = true)) {
                        iterator.remove()
                    }
                }
            }
        } catch (e: Throwable) {
            // Ignore
        }
    }

    private fun registerDataRecipes() {
        val ru = isRussian()
        for (def in recipeRegistry.all()) {
            val outQ = when (def.output.qualityMode) {
                RecipeDefinition.QualityMode.INHERIT -> Quality.MQ
                RecipeDefinition.QualityMode.RANDOM_SYNTH -> cropItemFactory.randomQualitySynthetic()
                RecipeDefinition.QualityMode.NONE -> Quality.MQ
            }
            val output = buildRecipeOutput(def, outQ, ru) ?: continue
            val key = NamespacedKey(plugin, "data_${def.id}")
            
            when (def.station) {
                RecipeDefinition.StationType.CRAFTING_SHAPELESS -> {
                    val r = org.bukkit.inventory.ShapelessRecipe(key, output)
                    for (input in def.inputs) {
                        val amount = maxOf(1, input.amount)
                        val choice = buildChoiceForItem(input.itemId, input.material, ru) ?: continue
                        repeat(amount) {
                            r.addIngredient(choice)
                        }
                    }
                    plugin.server.addRecipe(r)
                }
                RecipeDefinition.StationType.CRAFTING_SHAPED -> {
                    val r = org.bukkit.inventory.ShapedRecipe(key, output)
                    val shape = arrayOf("ABC", "DEF", "GHI")
                    r.shape(*shape)
                    var symbol = 'A'
                    for (input in def.inputs) {
                        if (symbol > 'Z') break
                        val choice = buildChoiceForItem(input.itemId, input.material, ru)
                        if (choice != null) {
                            r.setIngredient(symbol, choice)
                        }
                        symbol++
                    }
                    plugin.server.addRecipe(r)
                }
                RecipeDefinition.StationType.FURNACE -> {
                    val inherit = def.output.qualityMode == RecipeDefinition.QualityMode.INHERIT
                    val firstIn = def.inputs.firstOrNull()
                    val inputIsItem = firstIn?.itemId != null

                    if (inherit && inputIsItem && firstIn != null) {
                        for (qVariant in arrayOf(Quality.LQ, Quality.MQ, Quality.HQ)) {
                            val inStack = cropItemFactory.createRegistryItem(firstIn.itemId!!, qVariant, 1, ru) ?: continue
                            if (inStack.type == org.bukkit.Material.AIR) continue
                            val outStack = cropItemFactory.createRegistryItem(def.output.itemId, qVariant, def.output.amount, ru) ?: continue
                            if (outStack.type == org.bukkit.Material.AIR) continue
                            val qKey = NamespacedKey(plugin, "data_${def.id}_${qVariant.name.lowercase()}")
                            val cook = if (def.timeSeconds > 0) def.timeSeconds * 20 else 200
                            val fr = org.bukkit.inventory.FurnaceRecipe(qKey, outStack, RecipeChoice.ExactChoice(inStack), 0f, cook.toInt())
                            plugin.server.addRecipe(fr)
                        }
                    } else {
                        val choice = def.inputs.firstNotNullOfOrNull { input ->
                            when {
                                input.itemId != null -> buildChoiceForItem(input.itemId, null, ru)
                                input.material != null -> RecipeChoice.MaterialChoice(input.material)
                                else -> null
                            }
                        } ?: continue
                        val cook = if (def.timeSeconds > 0) def.timeSeconds * 20 else 200
                        val fr = org.bukkit.inventory.FurnaceRecipe(key, output, choice, 0f, cook.toInt())
                        plugin.server.addRecipe(fr)
                    }
                }
                else -> {
                    // Machine recipes (CAULDRON, LAB_HEAT, etc.) handled elsewhere
                }
            }
        }
    }

    private fun buildChoiceForItem(itemId: String?, material: org.bukkit.Material?, ru: Boolean): RecipeChoice? {
        if (material != null) {
            return RecipeChoice.MaterialChoice(material)
        }
        if (itemId == null) return null
        
        // Try to create item with quality variants
        val variants = mutableListOf<ItemStack>()
        for (q in arrayOf(Quality.LQ, Quality.MQ, Quality.HQ)) {
            val stack = cropItemFactory.createRegistryItem(itemId, q, 1, ru)
            if (stack != null && stack.type != org.bukkit.Material.AIR) {
                variants.add(stack)
            }
        }
        
        // If no quality variants, try without quality
        if (variants.isEmpty()) {
            val stack = items.build(itemId, 1)
            if (stack != null && stack.type != org.bukkit.Material.AIR) {
                variants.add(stack)
            }
        }
        
        return when {
            variants.isEmpty() -> null
            variants.size == 1 -> RecipeChoice.ExactChoice(variants[0])
            else -> RecipeChoice.ExactChoice(variants)
        }
    }

    private fun buildRecipeOutput(def: RecipeDefinition, quality: Quality, russian: Boolean): ItemStack? {
        val out = def.output
        return if (out.qualityMode == RecipeDefinition.QualityMode.NONE) {
            items.build(out.itemId, out.amount)
        } else {
            cropItemFactory.createRegistryItem(out.itemId, quality, out.amount, russian)
        }
    }
}

