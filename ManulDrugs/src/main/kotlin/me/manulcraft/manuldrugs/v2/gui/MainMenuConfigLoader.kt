package me.manulcraft.manuldrugs.v2.gui

import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

class MainMenuConfigLoader(private val plugin: JavaPlugin) {
    fun load(): MainMenuConfig {
        val mainMenuDir = plugin.dataFolder.resolve("mainMenu")
        mainMenuDir.mkdirs()
        
        // Копируем дефолтные файлы, если их нет
        copyDefaultFileIfNotExists("mainMenu/main.yml")
        copyDefaultFileIfNotExists("mainMenu/categories.yml")
        copyDefaultFileIfNotExists("mainMenu/items.yml")
        copyDefaultFileIfNotExists("mainMenu/profile.yml")
        copyDefaultFileIfNotExists("mainMenu/natural.yml")
        copyDefaultFileIfNotExists("mainMenu/semi.yml")
        copyDefaultFileIfNotExists("mainMenu/synthetic.yml")
        copyDefaultFileIfNotExists("mainMenu/ranks.yml")
        
        // Загружаем основные настройки
        val mainYml = loadYaml(mainMenuDir.resolve("main.yml"))
        val categoriesYml = loadYaml(mainMenuDir.resolve("categories.yml"))
        val itemsYml = loadYaml(mainMenuDir.resolve("items.yml"))
        val profileYml = loadYaml(mainMenuDir.resolve("profile.yml"))
        
        // Загружаем подменю категорий
        val naturalYml = loadYaml(mainMenuDir.resolve("natural.yml"))
        val semiYml = loadYaml(mainMenuDir.resolve("semi.yml"))
        val syntheticYml = loadYaml(mainMenuDir.resolve("synthetic.yml"))
        
        // Загружаем меню рангов
        val ranksYml = loadYaml(mainMenuDir.resolve("ranks.yml"))
        
        return MainMenuConfig(
            mainMenu = loadMainMenu(mainYml, categoriesYml, itemsYml),
            ranksMenu = loadRanksMenu(ranksYml),
            profile = loadProfile(profileYml),
            categoryMenus = mapOf(
                "natural" to loadCategoryMenu(naturalYml),
                "semi" to loadCategoryMenu(semiYml),
                "synthetic" to loadCategoryMenu(syntheticYml)
            )
        )
    }
    
    private fun copyDefaultFileIfNotExists(resourcePath: String) {
        val targetFile = plugin.dataFolder.resolve(resourcePath)
        if (!targetFile.exists()) {
            targetFile.parentFile.mkdirs()
            plugin.getResource(resourcePath)?.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
    }
    
    private fun loadYaml(file: File): YamlConfiguration {
        return YamlConfiguration.loadConfiguration(file)
    }
    
    private fun loadMainMenu(mainYml: YamlConfiguration, categoriesYml: YamlConfiguration, itemsYml: YamlConfiguration): MainMenuSection {
        val title = mainYml.getString("title") ?: "&9Лекарства / {player}"
        val size = mainYml.getInt("size", 54).coerceIn(9, 54).let { if (it % 9 == 0) it else 54 }
        
        val bgSec = mainYml.getConfigurationSection("background") ?: error("main.yml: background missing")
        val bgMat = bgSec.getString("material") ?: "BLUE_STAINED_GLASS_PANE"
        val bgSlots = bgSec.getIntegerList("slots")
        val bgFillAll = bgSec.getBoolean("fillAll", false)
        val background = BackgroundConfig(bgMat, if (bgSlots.isNotEmpty()) bgSlots else null, bgFillAll)
        
        // Загружаем категории
        val categories = linkedMapOf<String, CategoryConfig>()
        for (key in categoriesYml.getKeys(false)) {
            val catSec = categoriesYml.getConfigurationSection(key) ?: continue
            categories[key.lowercase()] = CategoryConfig(
                slot = catSec.getInt("slot"),
                material = catSec.getString("material") ?: "PAPER",
                modelData = catSec.getInt("modelData", 0),
                displayName = catSec.getString("displayName") ?: key,
                comingSoon = catSec.getBoolean("comingSoon", false),
                texture = catSec.getString("texture"),
                lore = if (catSec.contains("lore")) catSec.getStringList("lore") else null
            )
        }
        
        // Загружаем элементы меню
        val items = linkedMapOf<String, MenuItemConfig>()
        for (key in itemsYml.getKeys(false)) {
            val itemSec = itemsYml.getConfigurationSection(key) ?: continue
            val actionSec = itemSec.getConfigurationSection("action")
            items[key.lowercase()] = MenuItemConfig(
                slot = itemSec.getInt("slot"),
                material = itemSec.getString("material") ?: "PAPER",
                texture = itemSec.getString("texture"),
                displayName = itemSec.getString("displayName") ?: key,
                lore = itemSec.getStringList("lore"),
                action = ActionConfig(
                    type = actionSec?.getString("type") ?: "none",
                    value = actionSec?.getString("value")
                )
            )
        }
        
        return MainMenuSection(title, size, background, categories, items)
    }
    
    private fun loadProfile(profileYml: YamlConfiguration): ProfileConfig {
        val loreSec = profileYml.getConfigurationSection("lore")
        val loreConfig = if (loreSec != null) {
            val categoryColorsSec = loreSec.getConfigurationSection("categoryColors")
            val categoryColors = if (categoryColorsSec != null) {
                categoryColorsSec.getKeys(false).associateWith { categoryColorsSec.getString(it, "") ?: "" }
            } else {
                mapOf("natural" to "&a", "semi" to "&6", "synthetic" to "&d")
            }
            
            val categoryNamesSec = loreSec.getConfigurationSection("categoryNames")
            val categoryNames = if (categoryNamesSec != null) {
                categoryNamesSec.getKeys(false).associateWith { categoryNamesSec.getString(it, "") ?: "" }
            } else {
                mapOf("natural" to "Натуральные", "semi" to "Полусинт", "synthetic" to "Синтетика")
            }
            
            ProfileLoreConfig(
                highTitle = loreSec.getString("highTitle") ?: "&7Текущий кайф (High):",
                highItemFormat = loreSec.getString("highItemFormat") ?: "&8• &f{name}&7: &f{value}&7/&f10",
                unlockedSubsFormat = loreSec.getString("unlockedSubsFormat") ?: "&7Открыто лекарств: &f{unlocked}&7/&f{total}",
                unlockedGroupsFormat = loreSec.getString("unlockedGroupsFormat") ?: "&7Полностью открыто семейств: &f{unlocked}&7/&f{total}",
                separator = loreSec.getString("separator") ?: "&8—",
                tolDepTitle = loreSec.getString("tolDepTitle") ?: "&7Tol/Dep (категории):",
                tolDepCategoryFormat = loreSec.getString("tolDepCategoryFormat") ?: "&8• {color}{name}&7: &e{tolerance} &7/ &c{dependency}",
                categoryColors = categoryColors,
                categoryNames = categoryNames
            )
        } else null
        
        return ProfileConfig(
            slot = profileYml.getInt("slot", 40),
            displayName = profileYml.getString("displayName", "&e{player}") ?: "&e{player}",
            lore = loreConfig
        )
    }
    
    private fun loadCategoryMenu(yml: YamlConfiguration): CategoryMenuConfig {
        val title = yml.getString("title") ?: "&6Категория"
        val size = yml.getInt("size", 54).coerceIn(9, 54).let { if (it % 9 == 0) it else 54 }
        
        val bgSec = yml.getConfigurationSection("background") ?: error("background section missing")
        val bgMat = bgSec.getString("material") ?: "BLUE_STAINED_GLASS_PANE"
        val bgSlots = bgSec.getIntegerList("slots")
        val bgFillAll = bgSec.getBoolean("fillAll", false)
        val background = BackgroundConfig(bgMat, if (bgSlots.isNotEmpty()) bgSlots else null, bgFillAll)
        
        val backArrowSec = yml.getConfigurationSection("backArrow") ?: error("backArrow section missing")
        val backArrow = BackArrowConfig(
            slot = backArrowSec.getInt("slot"),
            texture = backArrowSec.getString("texture") ?: ""
        )
        
        val itemsList = yml.getList("items") ?: emptyList()
        val items = itemsList.mapNotNull { itemObj ->
            if (itemObj is Map<*, *>) {
                val itemMap = itemObj as Map<String, Any?>
                val loreList = itemMap["lore"]
                val lore = when {
                    loreList is List<*> -> loreList.mapNotNull { it as? String }
                    else -> null
                }
                CategoryItemConfig(
                    name = itemMap["name"] as? String ?: "",
                    slot = (itemMap["slot"] as? Number)?.toInt() ?: 0,
                    material = itemMap["material"] as? String ?: "PAPER",
                    modelData = (itemMap["modelData"] as? Number)?.toInt() ?: 0,
                    substanceKey = itemMap["substanceKey"] as? String ?: "",
                    lore = lore
                )
            } else null
        }
        
        val unknownTexture = yml.getString("unknownTexture") ?: ""
        
        return CategoryMenuConfig(title, size, background, backArrow, items, unknownTexture)
    }
    
    private fun loadRanksMenu(yml: YamlConfiguration): RanksMenuSection {
        val title = yml.getString("title") ?: "&9Ранги / {player}"
        val size = yml.getInt("size", 54).coerceIn(9, 54).let { if (it % 9 == 0) it else 54 }
        
        val bgSec = yml.getConfigurationSection("background") ?: error("background section missing")
        val bgMat = bgSec.getString("material") ?: "BLUE_STAINED_GLASS_PANE"
        val bgSlots = bgSec.getIntegerList("slots")
        val bgFillAll = bgSec.getBoolean("fillAll", false)
        val background = BackgroundConfig(bgMat, if (bgSlots.isNotEmpty()) bgSlots else null, bgFillAll)
        
        val ranks = mutableListOf<RankConfig>()
        val ranksList = yml.getList("ranks")
        if (ranksList != null) {
            for (rankObj in ranksList) {
                if (rankObj is Map<*, *>) {
                    val rankMap = rankObj as Map<String, Any?>
                    ranks.add(RankConfig(
                        level = (rankMap["level"] as? Number)?.toInt() ?: 0,
                        slot = (rankMap["slot"] as? Number)?.toInt() ?: 0,
                        name = rankMap["name"] as? String ?: "",
                        description = rankMap["description"] as? String ?: "",
                        availableItems = (rankMap["availableItems"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                        unlockedMaterial = rankMap["unlockedMaterial"] as? String ?: "GOLD_INGOT",
                        lockedMaterial = rankMap["lockedMaterial"] as? String ?: "IRON_INGOT"
                    ))
                }
            }
        }
        
        val syntheticSec = yml.getConfigurationSection("synthetic") ?: error("synthetic section missing")
        val syntheticSlots = syntheticSec.getIntegerList("slots")
        val syntheticItems = mutableListOf<SyntheticItemConfig>()
        val syntheticItemsList = syntheticSec.getList("items")
        if (syntheticItemsList != null) {
            for (itemObj in syntheticItemsList) {
                if (itemObj is Map<*, *>) {
                    val itemMap = itemObj as Map<String, Any?>
                    val placeholderSec = itemMap["placeholder"] as? Map<String, Any?>
                    val placeholder = if (placeholderSec != null) {
                        PlaceholderConfig(
                            material = placeholderSec["material"] as? String ?: "BARRIER",
                            displayName = placeholderSec["displayName"] as? String ?: "",
                            lore = (placeholderSec["lore"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                        )
                    } else null
                    
                    val brewingInfoSec = itemMap["brewingInfo"] as? Map<String, Any?>
                    val brewingInfo = if (brewingInfoSec != null) {
                        val brewingType = brewingInfoSec["type"] as? String ?: ""
                        val levelsList = brewingInfoSec["levels"] as? List<*>
                        val levels = levelsList?.mapNotNull { levelObj ->
                            if (levelObj is Map<*, *>) {
                                val levelMap = levelObj as Map<String, Any?>
                                BrewingLevel(
                                    level = (levelMap["level"] as? Number)?.toInt() ?: 0,
                                    rank = levelMap["rank"] as? String ?: "",
                                    purityRange = levelMap["purityRange"] as? String ?: ""
                                )
                            } else null
                        } ?: emptyList()
                        BrewingInfo(brewingType, levels)
                    } else null
                    
                    syntheticItems.add(SyntheticItemConfig(
                        itemId = itemMap["itemId"] as? String,
                        placeholder = placeholder,
                        displayNamePrefix = itemMap["displayNamePrefix"] as? String,
                        lore = (itemMap["lore"] as? List<*>)?.mapNotNull { it as? String },
                        brewingInfo = brewingInfo
                    ))
                }
            }
        }
        
        return RanksMenuSection(
            title = title,
            size = size,
            background = background,
            ranks = ranks,
            synthetic = SyntheticSection(syntheticSlots, syntheticItems)
        )
    }
}
