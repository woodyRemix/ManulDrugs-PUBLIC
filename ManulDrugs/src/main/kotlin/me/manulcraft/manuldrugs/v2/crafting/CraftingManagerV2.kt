package me.manulcraft.manuldrugs.v2.crafting

import me.manulcraft.manuldrugs.items.ItemRegistry
import org.bukkit.NamespacedKey
import org.bukkit.inventory.RecipeChoice
import org.bukkit.inventory.ShapelessRecipe
import org.bukkit.plugin.java.JavaPlugin

class CraftingManagerV2(
    private val plugin: JavaPlugin,
    private val items: ItemRegistry,
    private val cfg: CraftsConfig
) {
    fun registerAll() {
        System.out.println("[ManulDrugs] [DEBUG] registerAll() called, crafts count: ${cfg.crafts.size}")
        plugin.logger.info("crafts.yml: starting registration of ${cfg.crafts.size} crafts")
        var registeredCount = 0
        var skippedCount = 0
        var errorCount = 0
        
        // Deprecated crafts moved into v2 consume module (dynamic 2x2 crafting with PDC):
        val deprecated = setOf(
            "hashish_ferruginea_tile_to_lumps",
            "hashish_pakistan_tile_to_lumps",
            "lump_plus_cigarette_to_bulik"
        )
        for (spec in cfg.crafts) {
            if (spec.id.lowercase() in deprecated) {
                plugin.logger.info("crafts.yml: craft ${spec.id} is deprecated (handled by methods.yml crafting), skipping")
                skippedCount++
                continue
            }
            if (spec.type != "shapeless") {
                plugin.logger.warning("crafts.yml: craft ${spec.id} has unsupported type=${spec.type}, skipping")
                continue
            }
            val output = items.build(spec.output, spec.amount)
            if (output == null) {
                plugin.logger.warning("crafts.yml: craft ${spec.id} output itemId='${spec.output}' not found in items.yml")
                continue
            }
            val key = NamespacedKey(plugin, "md_${spec.id.lowercase()}")
            val recipe = ShapelessRecipe(key, output)

            if (spec.inputs.isEmpty()) {
                plugin.logger.warning("crafts.yml: craft ${spec.id} has no inputs")
                continue
            }

            var ok = true
            for (input in spec.inputs) {
                val choice = buildRecipeChoice(input)
                if (choice == null) {
                    plugin.logger.warning("crafts.yml: craft ${spec.id} input invalid: ${if (input.itemId != null) "itemId='${input.itemId}'" else "material='${input.material}'"}")
                    ok = false
                    break
                }
                recipe.addIngredient(choice)
            }
            if (!ok) continue
            try {
                plugin.server.addRecipe(recipe)
                System.out.println("[ManulDrugs] [DEBUG] Registered craft: ${spec.id}")
                plugin.logger.info("crafts.yml: registered craft ${spec.id} (${spec.inputs.size} ingredients -> ${spec.output} x${spec.amount})")
                registeredCount++
            } catch (e: Exception) {
                System.out.println("[ManulDrugs] [ERROR] Failed to register craft ${spec.id}: ${e.message}")
                e.printStackTrace()
                plugin.logger.warning("crafts.yml: failed to register craft ${spec.id}: ${e.message}")
                errorCount++
            }
        }
        System.out.println("[ManulDrugs] [DEBUG] Registration complete - registered: $registeredCount, skipped: $skippedCount, errors: $errorCount")
        plugin.logger.info("crafts.yml: registration complete - registered: $registeredCount, skipped: $skippedCount, errors: $errorCount")
    }
    
    private fun buildRecipeChoice(input: CraftInput): RecipeChoice? {
        return when {
            input.material != null -> {
                // Ванильный материал
                RecipeChoice.MaterialChoice(input.material)
            }
            input.itemId != null -> {
                // Кастомный предмет
                val stack = items.build(input.itemId, 1)
                if (stack == null) {
                    return null
                }
                RecipeChoice.ExactChoice(stack)
            }
            else -> null
        }
    }
}
