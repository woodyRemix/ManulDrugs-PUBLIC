package me.manulcraft.manuldrugs.v2.recipes

import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.PurityTier
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.inventory.ItemStack

data class RecipeMatch(
    val def: RecipeDefinition,
    val quality: Quality
)

class RecipeMatcher(
    private val recipeRegistry: RecipeRegistry,
    private val items: ItemRegistry,
    private val cropItemFactory: CropItemFactory,
    private val txtRecipeParser: TxtRecipeParser? = null
) {
    fun findMatchingRecipe(station: RecipeDefinition.StationType, inputs: List<ItemStack>): RecipeMatch? {
        val recipes = recipeRegistry.get(station)
        if (recipes.isEmpty()) return null

        // Build maps of available items
        val idCounts = mutableMapOf<String, Int>()
        val matCounts = mutableMapOf<org.bukkit.Material, Int>()
        val firstById = mutableMapOf<String, ItemStack>()

        for (it in inputs) {
            if (it == null || it.type == org.bukkit.Material.AIR) continue
            val cid = items.readId(it)
            if (cid != null) {
                idCounts[cid.lowercase()] = idCounts.getOrDefault(cid.lowercase(), 0) + it.amount
                firstById.putIfAbsent(cid.lowercase(), it)
            } else {
                val m = it.type
                matCounts[m] = matCounts.getOrDefault(m, 0) + it.amount
            }
        }

        // Try each recipe
        for (def in recipes) {
            var ok = true
            var inheritQ = Quality.MQ

            for (input in def.inputs) {
                if (input.itemId != null) {
                    val have = idCounts.getOrDefault(input.itemId.lowercase(), 0)
                    if (have < input.amount) {
                        ok = false
                        break
                    }
                    // For INHERIT quality mode, get quality from first input
                    if (def.output.qualityMode == RecipeDefinition.QualityMode.INHERIT && firstById.containsKey(input.itemId.lowercase())) {
                        inheritQ = cropItemFactory.getQuality(firstById[input.itemId.lowercase()]!!)
                    }
                } else if (input.material != null) {
                    val have = matCounts.getOrDefault(input.material, 0)
                    if (have < input.amount) {
                        ok = false
                        break
                    }
                }
            }

            if (ok) {
                val outQ = when (def.output.qualityMode) {
                    RecipeDefinition.QualityMode.INHERIT -> inheritQ
                    RecipeDefinition.QualityMode.RANDOM_SYNTH -> cropItemFactory.randomQualitySynthetic()
                    RecipeDefinition.QualityMode.NONE -> Quality.MQ
                }
                return RecipeMatch(def, outQ)
            }
        }

        return null
    }

    fun buildRecipeOutput(match: RecipeMatch, russian: Boolean, playerLevel: Int = 0): org.bukkit.inventory.ItemStack? {
        val out = match.def.output

        // Промежуточные продукты не используют выход из TXT файла
        val intermediateProducts = setOf(
            // Из котла
            "coca_paste", "opium_slurry",
            // Из лаборатории
            "isopropyl_alcohol", "mephedrone_mix", "mephedrone_frozen", "mephedrone_crystal",
            "white_meth_mix", "blue_meth_mix", "mdma_mix",
            "crack_uncooked", "crack_ready", "amphetamine_crystal",
            "white_meth_frozen1", "white_meth_frozen2", "white_meth_cooked",
            "blue_meth_frozen1", "blue_meth_frozen2", "blue_meth_frozen3", "blue_meth_cooked",
            "mdma_frozen", "mdma_cooked", "alpha_pvp_frozen1", "alpha_pvp_frozen2", "alpha_pvp_cooked",
            "heroin_frozen1", "heroin_frozen2",
            // Реагенты
            "reagent_acid", "reagent_base", "reagent_salt"
        )
        val isIntermediate = out.itemId.lowercase() in intermediateProducts || out.itemId.lowercase().startsWith("reagent_")
        
        val yield = if (isIntermediate) {
            // Для промежуточных продуктов всегда используем количество из определения рецепта
            out.amount
        } else {
            // Нормализуем ID для поиска в TXT (например, coca_powder -> cocaine)
            // ВАЖНО: Проверяем более специфичные случаи ПЕРВЫМИ (например, "methamphetamine" перед "amphetamine")
            val normalizedId = when {
                out.itemId.contains("methamphetamine") || (out.itemId.contains("meth") && !out.itemId.contains("amphetamine")) -> "methamphetamine"
                out.itemId.contains("cocaine") || out.itemId.contains("coca") -> "cocaine"
                out.itemId.contains("crack") -> "crack"
                out.itemId.contains("heroin") -> "heroin"
                out.itemId.contains("amphetamine") || out.itemId.contains("amph") -> "amphetamine"
                out.itemId.contains("mephedrone") || out.itemId.contains("meph") -> "mephedrone"
                out.itemId.contains("alpha_pvp") || out.itemId.contains("alpha") -> "alpha_pvp"
                out.itemId.contains("mdma") -> "mdma"
                else -> out.itemId
            }
            // Используем выход из TXT файла, если доступен
            // Если в TXT файле нет записи для этого уровня, используем amount из recipes.yml
            val txtYield = txtRecipeParser?.getYieldForLevel(normalizedId, playerLevel)
            if (txtYield != null && txtYield > 0) {
                txtYield
            } else {
                out.amount
            }
        }

        // Для промежуточных продуктов (реагенты, смеси и т.д.) всегда используем items.build
        // так как они не имеют качества или имеют quality.enabled: false
        if (isIntermediate) {
            return items.build(out.itemId, yield)
        }
        
        // ВСЕГДА создаем предмет через items.build (как md items give)
        var item = items.build(out.itemId, yield)
        if (item == null) {
            return null
        }
        
        // Если это лекарство, устанавливаем чистоту и качество
        if (isDrugItem(out.itemId)) {
            val existingPurity = cropItemFactory.getPurity(item)
            
            var finalPurity = existingPurity
            if (finalPurity == null) {
                // Генерируем базовую чистоту ОДИН РАЗ при начальном приготовлении
                finalPurity = PurityTier.generateBasePurity(playerLevel)
                // setPurity автоматически устанавливает качество на основе чистоты
                item = cropItemFactory.setPurity(item, finalPurity)
            } else {
                // Если чистота уже установлена, убеждаемся, что качество соответствует чистоте
                val purityTier = PurityTier.fromPurity(finalPurity)
                val expectedQuality = when (purityTier) {
                    PurityTier.LOW -> Quality.LQ
                    PurityTier.STANDARD -> Quality.MQ
                    PurityTier.HIGH -> Quality.HQ
                    PurityTier.LEGENDARY -> Quality.LEGENDARY
                }
                val currentQuality = cropItemFactory.getQuality(item)
                // Обновляем качество только если оно не соответствует чистоте
                if (currentQuality != expectedQuality) {
                    item = cropItemFactory.setQuality(item, expectedQuality)
                }
            }
        } else if (out.qualityMode != RecipeDefinition.QualityMode.NONE) {
            // Если это не лекарство, но есть качество, устанавливаем его
            item = cropItemFactory.setQuality(item, match.quality)
        }

        return item
    }

    /**
     * Проверяет, является ли предмет лекарством (для генерации чистоты)
     */
    private fun isDrugItem(itemId: String): Boolean {
        // Список ID лекарств, для которых нужна генерация чистоты
        val id = itemId.lowercase()
        val drugIds = setOf(
            "cocaine", "crack", "heroin", "amphetamine", "mephedrone",
            "alpha_pvp", "methamphetamine", "mdma", "white_meth", "blue_meth"
        )
        return drugIds.contains(id) || id.contains("meth") && (id.contains("white") || id.contains("blue"))
    }
    
    fun getFurnaceColorForDrug(drugId: String): org.bukkit.Material? {
        return txtRecipeParser?.getFurnaceColor(drugId)
    }
    
    fun getFreezeCountsForDrug(drugId: String): List<Int> {
        return txtRecipeParser?.getFreezeCounts(drugId) ?: emptyList()
    }
}

