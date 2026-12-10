package me.manulcraft.manuldrugs.v2.recipes

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.Material
import java.io.File
import java.util.logging.Logger
import kotlin.math.min

/**
 * Парсер рецептов из .txt файлов - единственный источник истины
 * Читает напрямую из:
 * - РЕЦЕПТЫ.txt
 * - ПРОИЗВОДСТВО ПОЛУ СИНТ.txt
 * - КАТЕГОРИИ СМЕШИВАНИЯ.txt
 * - ЧИСТОТА.txt
 */
class TxtRecipeParser(
    private val plugin: ManulDrugsPlugin,
    private val logger: Logger
) {
    
    data class TxtRecipe(
        val drugName: String,
        val steps: List<RecipeStep>,
        val yieldsByLevel: Map<Int, Int>, // level -> yield
        val furnaceColor: Material? // Цвет панели в печи
    )
    
    data class RecipeStep(
        val station: StationType,
        val inputs: List<StepInput>,
        val output: String,
        val timeMinutes: Int,
        val freezeCount: Int = 0, // Количество заморозок на этом шаге
        val stepDescription: String = ""
    )
    
    data class StepInput(
        val itemId: String?,
        val material: Material?,
        val amount: Int
    )
    
    enum class StationType {
        CAULDRON,
        LABORATORY_HEAT,
        LABORATORY_FREEZE,
        LAB_FURNACE
    }
    
    private val recipes = mutableMapOf<String, TxtRecipe>()
    private val yieldsMap = mutableMapOf<String, Map<Int, Int>>() // drug -> level -> yield
    
    fun parseAll(): Map<String, TxtRecipe> {
        parseYields()
        parseRecipes()
        // Также парсим выходы из РЕЦЕПТЫ.txt (они там тоже есть)
        parseYieldsFromRecipes()
        return recipes.toMap()
    }
    
    /**
     * Парсит выходы из РЕЦЕПТЫ.txt (формат: "0 - Дилетант - 10 кокаина")
     */
    private fun parseYieldsFromRecipes() {
        val possiblePaths = listOf(
            File(plugin.dataFolder.parentFile?.parentFile ?: plugin.dataFolder, "РЕЦЕПТЫ.txt"),
            File(plugin.dataFolder.parentFile ?: plugin.dataFolder, "РЕЦЕПТЫ.txt"),
            File(plugin.dataFolder, "РЕЦЕПТЫ.txt"),
            File(System.getProperty("user.dir"), "РЕЦЕПТЫ.txt")
        )
        
        val file = possiblePaths.firstOrNull { it.exists() } ?: return
        
        val lines = file.readLines(Charsets.UTF_8)
        var currentDrug: String? = null
        
        for (line in lines) {
            val trimmed = line.trim()
            
            // Определяем лекарство
            when {
                trimmed.startsWith("Кокаин") -> currentDrug = "cocaine"
                trimmed.startsWith("Крэк") -> currentDrug = "crack"
                trimmed.startsWith("Героин") -> currentDrug = "heroin"
                trimmed.startsWith("Амфетамин") || trimmed.startsWith("АМФЕТАМИН") -> currentDrug = "amphetamine"
                trimmed.startsWith("Мефедрон") || trimmed.startsWith("МЕФЕДРОН") -> currentDrug = "mephedrone"
                trimmed.startsWith("Альфа-ПвП") || trimmed.startsWith("АЛЬФА ПВП") -> currentDrug = "alpha_pvp"
                trimmed.startsWith("МЕТАМФЕТАМИН") || trimmed.startsWith("Метамфетамин") -> currentDrug = "methamphetamine"
                trimmed.startsWith("MDMA") -> currentDrug = "mdma"
            }
            
            // Парсим выходы (формат: "0 - Дилетант - 10 кокаина")
            if (trimmed.matches(Regex("\\d+\\s*-\\s*[А-Яа-я\\s]+\\s*-\\s*\\d+.*")) && currentDrug != null) {
                val parts = trimmed.split("-")
                if (parts.size >= 3) {
                    val levelStr = parts[0].trim()
                    val yieldStr = parts[2].trim()
                    
                    val level = levelStr.toIntOrNull() ?: continue
                    // Извлекаем число из строки типа "10 кокаина" или "10 шт амф"
                    val yield = yieldStr.replace(Regex("[^0-9]"), "").toIntOrNull() ?: continue
                    
                    if (yield > 0) {
                        val drugYields = yieldsMap.getOrPut(currentDrug!!) { mutableMapOf() } as MutableMap
                        drugYields[level] = yield
                    }
                }
            }
        }
    }
    
    /**
     * Парсит выходы по уровням из ЧИСТОТА.txt
     */
    private fun parseYields() {
        // Ищем файл в разных возможных местах
        val possiblePaths = listOf(
            File(plugin.dataFolder.parentFile?.parentFile ?: plugin.dataFolder, "ЧИСТОТА.txt"),
            File(plugin.dataFolder.parentFile ?: plugin.dataFolder, "ЧИСТОТА.txt"),
            File(plugin.dataFolder, "ЧИСТОТА.txt"),
            File(System.getProperty("user.dir"), "ЧИСТОТА.txt")
        )
        
        val file = possiblePaths.firstOrNull { it.exists() }
        if (file == null) {
            logger.warning("ЧИСТОТА.txt not found. Tried: ${possiblePaths.joinToString { it.absolutePath }}")
            return
        }
        
        val lines = file.readLines(Charsets.UTF_8)
        var currentDrug: String? = null
        
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("Чистота:") || trimmed.startsWith("можно") || 
                trimmed.startsWith("чистота зависит") || trimmed.startsWith("Чтобы начать")) continue
            
            // Определяем лекарство
            when {
                trimmed.contains("Кокаин") && trimmed.contains("Крэк") -> {
                    // Обрабатываем оба
                    parseYieldsForDrug(trimmed, "cocaine")
                    parseYieldsForDrug(trimmed, "crack")
                }
                trimmed.contains("Кокаин") -> currentDrug = "cocaine"
                trimmed.contains("Крэк") -> currentDrug = "crack"
                trimmed.contains("Героин") -> currentDrug = "heroin"
                trimmed.contains("АМФЕТАМИН") || trimmed.contains("Амфетамин") -> currentDrug = "amphetamine"
                trimmed.contains("МЕФЕДРОН") || trimmed.contains("Мефедрон") -> currentDrug = "mephedrone"
                trimmed.contains("АЛЬФА ПВП") || trimmed.contains("Альфа-ПвП") || trimmed.contains("АЛЬФА ПВП") -> currentDrug = "alpha_pvp"
                trimmed.contains("МЕТАМФЕТАМИН") || trimmed.contains("Метамфетамин") -> currentDrug = "methamphetamine"
                trimmed.contains("MDMA") -> currentDrug = "mdma"
            }
            
            // Парсим уровни и выходы (формат: "0 - Дилетант - 10 кокаина")
            if (trimmed.matches(Regex("\\d+\\s*-\\s*[А-Яа-я\\s]+\\s*-\\s*\\d+.*"))) {
                val parts = trimmed.split("-")
                if (parts.size >= 3 && currentDrug != null) {
                    val levelStr = parts[0].trim()
                    val yieldStr = parts[2].trim()
                    
                    val level = levelStr.toIntOrNull() ?: continue
                    // Извлекаем число из строки типа "10 кокаина" или "10 шт амф"
                    val yield = yieldStr.replace(Regex("[^0-9]"), "").toIntOrNull() ?: continue
                    
                    if (yield > 0) {
                        val drugYields = yieldsMap.getOrPut(currentDrug!!) { mutableMapOf() } as MutableMap
                        drugYields[level] = yield
                    }
                }
            }
        }
    }
    
    private fun parseYieldsForDrug(line: String, drug: String) {
        if (line.matches(Regex("\\d+\\s*-\\s*[А-Яа-я\\s]+\\s*-\\s*\\d+.*"))) {
            val parts = line.split("-")
            if (parts.size >= 3) {
                val levelStr = parts[0].trim()
                val yieldStr = parts[2].trim()
                val level = levelStr.toIntOrNull() ?: return
                val yield = yieldStr.replace(Regex("[^0-9]"), "").toIntOrNull() ?: return
                if (yield > 0) {
                    val drugYields = yieldsMap.getOrPut(drug) { mutableMapOf() } as MutableMap
                    drugYields[level] = yield
                }
            }
        }
    }
    
    /**
     * Парсит рецепты из РЕЦЕПТЫ.txt
     */
    private fun parseRecipes() {
        // Ищем файл в разных возможных местах
        val possiblePaths = listOf(
            File(plugin.dataFolder.parentFile?.parentFile ?: plugin.dataFolder, "РЕЦЕПТЫ.txt"),
            File(plugin.dataFolder.parentFile ?: plugin.dataFolder, "РЕЦЕПТЫ.txt"),
            File(plugin.dataFolder, "РЕЦЕПТЫ.txt"),
            File(System.getProperty("user.dir"), "РЕЦЕПТЫ.txt")
        )
        
        val file = possiblePaths.firstOrNull { it.exists() }
        if (file == null) {
            logger.warning("РЕЦЕПТЫ.txt not found. Tried: ${possiblePaths.joinToString { it.absolutePath }}")
            return
        }
        
        val lines = file.readLines(Charsets.UTF_8)
        var currentDrug: String? = null
        var currentSteps = mutableListOf<RecipeStep>()
        var furnaceColor: Material? = null
        
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            
            // Определяем лекарство
            when {
                line.startsWith("Кокаин") -> {
                    saveCurrentRecipe(currentDrug, currentSteps, furnaceColor)
                    currentDrug = "cocaine"
                    currentSteps = mutableListOf()
                    furnaceColor = null
                }
                line.startsWith("Крэк") -> {
                    saveCurrentRecipe(currentDrug, currentSteps, furnaceColor)
                    currentDrug = "crack"
                    currentSteps = mutableListOf()
                    furnaceColor = null
                }
                line.startsWith("Героин") -> {
                    saveCurrentRecipe(currentDrug, currentSteps, furnaceColor)
                    currentDrug = "heroin"
                    currentSteps = mutableListOf()
                    furnaceColor = null
                }
                line.startsWith("Амфетамин") || line.startsWith("АМФЕТАМИН") -> {
                    saveCurrentRecipe(currentDrug, currentSteps, furnaceColor)
                    currentDrug = "amphetamine"
                    currentSteps = mutableListOf()
                    furnaceColor = Material.BROWN_STAINED_GLASS_PANE // "меню в печи: коричневые панели"
                }
                line.startsWith("Мефедрон") || line.startsWith("МЕФЕДРОН") -> {
                    saveCurrentRecipe(currentDrug, currentSteps, furnaceColor)
                    currentDrug = "mephedrone"
                    currentSteps = mutableListOf()
                    furnaceColor = Material.WHITE_STAINED_GLASS_PANE // "меню в печи: белые панели"
                }
                line.startsWith("Альфа-ПвП") || line.startsWith("АЛЬФА ПВП") -> {
                    saveCurrentRecipe(currentDrug, currentSteps, furnaceColor)
                    currentDrug = "alpha_pvp"
                    currentSteps = mutableListOf()
                    furnaceColor = Material.LIGHT_BLUE_STAINED_GLASS_PANE // "меню в печи: голубые панели"
                }
                line.startsWith("МЕТАМФЕТАМИН") || line.startsWith("Метамфетамин") -> {
                    saveCurrentRecipe(currentDrug, currentSteps, furnaceColor)
                    currentDrug = "methamphetamine"
                    currentSteps = mutableListOf()
                    furnaceColor = null
                }
                line.startsWith("MDMA") -> {
                    saveCurrentRecipe(currentDrug, currentSteps, furnaceColor)
                    currentDrug = "mdma"
                    currentSteps = mutableListOf()
                    furnaceColor = null
                }
            }
            
            // Парсим шаги рецепта
            if (currentDrug != null) {
                when {
                    line.contains("котёл") || line.contains("котел") -> {
                        val step = parseCauldronStep(lines, i, currentDrug)
                        if (step != null) {
                            currentSteps.add(step.step)
                            i = step.nextIndex
                        }
                    }
                    line.contains("лаборатор") && line.contains("печь") -> {
                        val step = parseLabFurnaceStep(lines, i, currentDrug)
                        if (step != null) {
                            currentSteps.add(step.step)
                            i = step.nextIndex
                        }
                    }
                    line.contains("лаборатор") && (line.contains("замороз") || line.contains("варит")) -> {
                        val step = parseLaboratoryStep(lines, i, currentDrug)
                        if (step != null) {
                            currentSteps.add(step.step)
                            i = step.nextIndex
                        }
                    }
                    line.contains("меню в печи") -> {
                        furnaceColor = parseFurnaceColor(line)
                    }
                }
            }
            
            i++
        }
        
        saveCurrentRecipe(currentDrug, currentSteps, furnaceColor)
    }
    
    private fun saveCurrentRecipe(drug: String?, steps: List<RecipeStep>, color: Material?) {
        if (drug == null || steps.isEmpty()) return
        
        val yields = yieldsMap[drug] ?: emptyMap()
        recipes[drug] = TxtRecipe(drug, steps, yields, color)
    }
    
    private fun parseCauldronStep(lines: List<String>, startIndex: Int, drug: String): RecipeStepWithIndex? {
        var i = startIndex
        val inputs = mutableListOf<StepInput>()
        var timeMinutes = 0
        var output = ""

        // Ищем ингредиенты выше
        var j = startIndex - 10
        while (j < startIndex && j >= 0) {
            val line = lines[j].trim()
            if (line.startsWith("-")) {
                val rawInput = parseIngredient(line)
                if (rawInput != null) {
                    val resolved = resolveIngredientInput(rawInput, line)
                    if (resolved == null) return null
                    inputs.add(resolved)
                }
            }
            j++
        }

        // Парсим количества из описательной строки котла
        val cauldronLine = lines[startIndex].trim()
        val updatedInputs = parseQuantitiesFromDescription(inputs, cauldronLine)

        // Ищем время и выход
        while (i < min(startIndex + 10, lines.size)) {
            val line = lines[i].trim()
            when {
                line.contains("минут") -> {
                    val minutes = extractMinutes(line)
                    if (minutes > 0) timeMinutes = minutes
                }
                line.contains("получается") || line.contains("получиться") -> {
                    output = extractOutputItem(line)
                }
            }
            i++
        }

        if (updatedInputs.isEmpty() || timeMinutes == 0) return null

        return RecipeStepWithIndex(
            RecipeStep(
                StationType.CAULDRON,
                updatedInputs,
                output,
                timeMinutes,
                0,
                lines.subList(maxOf(0, startIndex - 5), min(startIndex + 5, lines.size)).joinToString(" ")
            ),
            i
        )
    }
    
    private fun parseLabFurnaceStep(lines: List<String>, startIndex: Int, drug: String): RecipeStepWithIndex? {
        var i = startIndex
        val inputs = mutableListOf<StepInput>()
        var timeMinutes = 0
        var output = ""
        
        // Ищем ингредиенты выше
        var j = startIndex - 10
        while (j < startIndex && j >= 0) {
            val line = lines[j].trim()
            if (line.startsWith("-")) {
                val rawInput = parseIngredient(line)
                if (rawInput != null) {
                    val resolved = resolveIngredientInput(rawInput, line)
                    if (resolved == null) return null
                    inputs.add(resolved)
                }
            }
            j++
        }
        
        while (i < min(startIndex + 10, lines.size)) {
            val line = lines[i].trim()
            when {
                line.contains("минут") -> {
                    val minutes = extractMinutes(line)
                    if (minutes > 0) timeMinutes = minutes
                }
                line.contains("получается") || line.contains("получиться") -> {
                    output = extractOutputItem(line)
                }
            }
            i++
        }
        
        if (inputs.isEmpty() || timeMinutes == 0) return null
        
        return RecipeStepWithIndex(
            RecipeStep(
                StationType.LAB_FURNACE,
                inputs,
                output,
                timeMinutes,
                0,
                lines.subList(maxOf(0, startIndex - 5), min(startIndex + 5, lines.size)).joinToString(" ")
            ),
            i
        )
    }
    
    private fun parseLaboratoryStep(lines: List<String>, startIndex: Int, drug: String): RecipeStepWithIndex? {
        var i = startIndex
        val inputs = mutableListOf<StepInput>()
        var timeMinutes = 0
        var freezeCount = 0
        var output = ""
        var isHeat = false
        
        // Ищем ингредиенты выше
        var j = startIndex - 10
        while (j < startIndex && j >= 0) {
            val line = lines[j].trim()
            if (line.startsWith("-")) {
                val rawInput = parseIngredient(line)
                if (rawInput != null) {
                    val resolved = resolveIngredientInput(rawInput, line)
                    if (resolved == null) return null
                    inputs.add(resolved)
                }
            }
            j++
        }
        
        while (i < min(startIndex + 20, lines.size)) {
            val line = lines[i].trim()
            when {
                line.contains("заморозить") || line.contains("замороз") -> {
                    freezeCount += extractFreezeCount(line)
                }
                line.contains("варить") || line.contains("варит") -> {
                    isHeat = true
                    val minutes = extractMinutes(line)
                    if (minutes > 0) timeMinutes = minutes
                }
                line.contains("получается") || line.contains("получиться") -> {
                    output = extractOutputItem(line)
                }
            }
            i++
        }
        
        if (inputs.isEmpty()) return null
        
        val station = if (freezeCount > 0) StationType.LABORATORY_FREEZE else StationType.LABORATORY_HEAT
        
        return RecipeStepWithIndex(
            RecipeStep(
                station,
                inputs,
                output,
                timeMinutes,
                freezeCount,
                lines.subList(maxOf(0, startIndex - 5), min(startIndex + 10, lines.size)).joinToString(" ")
            ),
            i
        )
    }
    
    /**
     * Валидирует входной ингредиент через трехслойную систему:
     * 1) ItemRegistry (custom items from items.yml)
     * 2) SubstanceIndex (drugs/crops from substances config)
     * 3) Bukkit Material (vanilla Minecraft materials)
     * 
     * FAILS CLOSED: Returns false if itemId doesn't exist in any of the three layers
     */
    private fun validateIngredientInput(input: StepInput): Boolean {
        // If material-based (vanilla), validate against Bukkit Material
        if (input.material != null) {
            // Vanilla materials are always valid if they're valid Material enum values
            return try {
                Material.valueOf(input.material.name) != null
            } catch (e: IllegalArgumentException) {
                logger.severe("FAIL CLOSED: Invalid vanilla material '${input.material}'")
                false
            }
        }
        
        // If itemId-based, validate through three-layer resolver
        val itemId = input.itemId ?: return false
        
        // Layer 1: ItemRegistry (custom items from items.yml)
        // Route through ItemRegistry.build() - this is the canonical resolver for custom items
        val customItem = plugin.items.build(itemId, 1)
        if (customItem != null) {
            return true // Valid custom item
        }
        
        // Layer 2: SubstanceIndex (drugs/crops from substances config)
        val substance = plugin.substanceIndexV2.byItemId(itemId)
        if (substance != null) {
            return true // Valid substance/crop
        }
        
        // Layer 3: Bukkit Material (vanilla Minecraft materials)
        val material = Material.matchMaterial(itemId.uppercase())
        if (material != null) {
            return true // Valid vanilla material
        }
        
        // None of the three layers matched - FAIL CLOSED
        logger.severe("FAIL CLOSED: Ingredient '$itemId' not found in any resolver layer:" +
                " ItemRegistry (custom items), SubstanceIndex (drugs/crops), or Bukkit Material (vanilla)")
        return false
    }
    
    /**
     * Парсит количества ингредиентов из описательной строки.
     * Не валидирует ингредиенты и не фейлится на отсутствии количества.
     */
    private fun parseQuantitiesFromDescription(baseInputs: List<StepInput>, description: String): List<StepInput> {
        fun extract(pattern: String): Int? {
            val match = Regex(pattern, RegexOption.IGNORE_CASE).find(description) ?: return null
            return match.groupValues.drop(1).firstNotNullOfOrNull { it.toIntOrNull() }
        }

        val result = mutableListOf<StepInput>()

        for (input in baseInputs) {
            val explicitQuantity = when (input.itemId) {
                "coca_leaves" ->
                    extract("(\\d+)\\s*шт.*?(коки|лист)")
                "gas_canister" ->
                    extract("(\\d+)\\s*канистру")
                "opium", "opium_latex" ->
                    extract("(\\d+)\\s*шт.*?опиум")
                "amethyst_shard" ->
                    extract("(\\d+)\\s*шт.*?кварц")
                "bone_meal" ->
                    extract("(\\d+)\\s*муки")
                "cephalosporin" ->
                    extract("(\\d+)\\s*шт.*?цефалоспирин")
                "redstone" ->
                    extract("(\\d+)\\s*редстоун")
                else -> null
            }

            if (explicitQuantity != null) {
                result.add(input.copy(amount = explicitQuantity))
            } else {
                result.add(input)
            }
        }

        return result
    }

    private fun parseIngredient(line: String): StepInput? {
        val cleaned = line.removePrefix("-").trim()
        val parts = cleaned.split(Regex("\\s+"))
        
        // Маппинг русских названий на itemId
        val itemIdMap = mapOf(
            "Лист" to "coca_leaves",
            "коки" to "coca_leaves",
            "Бензин" to "gas_canister",
            "канистру" to "gas_canister",
            "Опиум" to "opium",
            "Фенилэтиламин" to "phenethylamine",
            "Ведро" to "water_bucket",
            "воды" to "water_bucket",
            "Реагент" to "reagent_c9h13n",
            "C9H13N" to "reagent_c9h13n",
            "Луминесцентный" to "lumin_powder",
            "порошок" to "lumin_powder",
            "Изопропиловый" to "isopropyl_alcohol",
            "спирт" to "isopropyl_alcohol",
            "Ацетон" to "acetone",
            "кварца" to "amethyst_shard",
            "муки" to "bone_meal",
            "4-MMC" to "reagent_4mmc",
            "Салициловая" to "salicylic_acid",
            "кислота" to "salicylic_acid",
            "Цефалоспирин" to "cephalosporin",
            "N-Метилэфедрон" to "reagent_nmeph",
            "Йодид" to "potassium_iodide",
            "калия" to "potassium_iodide",
            "Декстрометрофан" to "dextromethorphan",
            "Псевдоэфедрин" to "pseudoephedrine",
            "Метиламин" to "methylamine",
            "Фосфор" to "phosphor",
            "Acid" to "acid",
            "Кислота" to "acid",
            "Редстоун" to "redstone",
            "Эфедрин" to "ephedrine",
            "6-APA" to "six_apa",
            "Гамма-аминомасляная" to "gaba_acid",
            "кислота" to "gaba_acid"
        )
        
        var itemId: String? = null
        var material: Material? = null
        var amount = 1
        
        for (part in parts) {
            val lower = part.lowercase()
            when {
                lower.matches(Regex("\\d+")) -> {
                    amount = lower.toIntOrNull() ?: 1
                }
                lower.contains("шт") -> {
                    val num = lower.replace(Regex("[^0-9]"), "").toIntOrNull()
                    if (num != null) amount = num
                }
                itemIdMap.containsKey(part) -> {
                    itemId = itemIdMap[part]
                }
                Material.matchMaterial(part.uppercase()) != null -> {
                    material = Material.matchMaterial(part.uppercase())
                }
            }
        }
        
        if (itemId == null && material == null) {
            // Попытка найти по частичному совпадению
            val fullLine = cleaned.lowercase()
            for ((key, value) in itemIdMap) {
                if (fullLine.contains(key.lowercase())) {
                    itemId = value
                    break
                }
            }
        }
        
        return if (itemId != null || material != null) {
            StepInput(itemId, material, amount)
        } else {
            null
        }
    }

    /**
     * Resolve + validate ingredient through the same multi-layer resolver used elsewhere:
     * 1) ItemRegistry (custom items)
     * 2) SubstanceIndex (drugs/crops, with aliases)
     * 3) Bukkit Material
     *
     * Returns a StepInput with the resolved canonical id/material, or null on FAIL CLOSED.
     */
    private fun resolveIngredientInput(raw: StepInput, sourceLine: String): StepInput? {
        val amount = maxOf(1, raw.amount)

        // Material already parsed - validate and return
        raw.material?.let { mat ->
            val materialInput = StepInput(null, mat, amount)
            return if (validateIngredientInput(materialInput)) {
                materialInput
            } else {
                logger.severe("FAIL CLOSED: Ingredient validation failed for vanilla material '${mat.name}' from line: '$sourceLine'")
                null
            }
        }

        val rawId = raw.itemId?.lowercase()
        if (rawId == null) return null

        // Resolve aliases before validation (e.g. opium -> opium_latex/raw_opium/etc)
        val candidates = buildList {
            add(rawId)
            ingredientAliases[rawId]?.let { addAll(it.map(String::lowercase)) }
        }

        var resolvedId: String? = null
        for (candidate in candidates) {
            if (plugin.items.build(candidate, amount) != null) {
                resolvedId = candidate
                break
            }
            val substance = plugin.substanceIndexV2.byItemId(candidate)
            if (substance != null) {
                resolvedId = substance.itemId
                break
            }
        }

        // As a last resort, treat the token as a vanilla material name
        if (resolvedId == null) {
            Material.matchMaterial(rawId.uppercase())?.let { mat ->
                val materialInput = StepInput(null, mat, amount)
                return if (validateIngredientInput(materialInput)) {
                    materialInput
                } else {
                    logger.severe("FAIL CLOSED: Ingredient validation failed for vanilla material '${mat.name}' from line: '$sourceLine'")
                    null
                }
            }
        }

        if (resolvedId == null) {
            logger.severe("FAIL CLOSED: Ingredient resolution failed for '$rawId' from line: '$sourceLine'")
            return null
        }

        val resolvedInput = StepInput(resolvedId, null, amount)
        return if (validateIngredientInput(resolvedInput)) {
            resolvedInput
        } else {
            logger.severe("FAIL CLOSED: Ingredient validation failed after resolution for '$resolvedId' from line: '$sourceLine'")
            null
        }
    }

    // Alias map for TXT tokens that differ from canonical item/substance ids
    private val ingredientAliases = mapOf(
        "opium" to listOf("opium_latex", "opium_slurry", "opium_resin", "raw_opium")
    )
    
    private fun extractMinutes(line: String): Int {
        val regex = Regex("(\\d+)\\s*минут")
        val match = regex.find(line)
        return match?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
    
    private fun extractFreezeCount(line: String): Int {
        val regex = Regex("заморозить\\s*(\\d+)\\s*раз")
        val match = regex.find(line)
        if (match != null) {
            return match.groupValues[1].toIntOrNull() ?: 1
        }
        // Если просто "заморозить" без числа, считаем как 1
        return if (line.contains("заморозить")) 1 else 0
    }
    
    private fun extractOutputItem(line: String): String {
        val after = line.substringAfter("получается", "").substringAfter("получиться", "").trim()
        val parts = after.split(Regex("[\\s,.]"))
        return parts.firstOrNull()?.lowercase() ?: ""
    }
    
    private fun parseFurnaceColor(line: String): Material? {
        return when {
            line.contains("белые") || line.contains("белый") -> Material.WHITE_STAINED_GLASS_PANE
            line.contains("синие") || line.contains("синий") -> Material.BLUE_STAINED_GLASS_PANE
            line.contains("голубые") || line.contains("голубой") -> Material.LIGHT_BLUE_STAINED_GLASS_PANE
            line.contains("коричневые") || line.contains("коричневый") -> Material.BROWN_STAINED_GLASS_PANE
            else -> null
        }
    }
    
    fun getYieldForLevel(drugId: String, level: Int): Int? {
        return yieldsMap[drugId]?.get(level)
    }
    
    fun getFurnaceColor(drugId: String): Material? {
        return recipes[drugId]?.furnaceColor
    }
    
    fun getFreezeCounts(drugId: String): List<Int> {
        return recipes[drugId]?.steps?.map { it.freezeCount }?.filter { it > 0 } ?: emptyList()
    }
    
    private data class RecipeStepWithIndex(val step: RecipeStep, val nextIndex: Int)
}

