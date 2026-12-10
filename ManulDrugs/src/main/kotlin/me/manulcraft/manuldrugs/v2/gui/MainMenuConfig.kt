package me.manulcraft.manuldrugs.v2.gui

data class MainMenuConfig(
    val mainMenu: MainMenuSection,
    val ranksMenu: RanksMenuSection,
    val profile: ProfileConfig,
    val categoryMenus: Map<String, CategoryMenuConfig>
)

data class MainMenuSection(
    val title: String,
    val size: Int,
    val background: BackgroundConfig,
    val categories: Map<String, CategoryConfig>,
    val items: Map<String, MenuItemConfig>
)

data class BackgroundConfig(
    val material: String,
    val slots: List<Int>? = null,
    val fillAll: Boolean = false
)

data class CategoryConfig(
    val slot: Int,
    val material: String,
    val modelData: Int,
    val displayName: String,
    val comingSoon: Boolean = false,
    val texture: String? = null,
    val lore: List<String>? = null
)

data class MenuItemConfig(
    val slot: Int,
    val material: String,
    val texture: String? = null,
    val displayName: String,
    val lore: List<String>,
    val action: ActionConfig
)

data class ActionConfig(
    val type: String, // "none", "command", "message", "menu"
    val value: String? = null
)

data class RanksMenuSection(
    val title: String,
    val size: Int,
    val background: BackgroundConfig,
    val ranks: List<RankConfig>,
    val synthetic: SyntheticSection
)

data class RankConfig(
    val level: Int,
    val slot: Int,
    val name: String,
    val description: String,
    val availableItems: List<String>,
    val unlockedMaterial: String,
    val lockedMaterial: String
)

data class SyntheticSection(
    val slots: List<Int>,
    val items: List<SyntheticItemConfig>
)

data class SyntheticItemConfig(
    val itemId: String?,
    val placeholder: PlaceholderConfig? = null,
    val displayNamePrefix: String? = null,
    val lore: List<String>? = null,
    val brewingInfo: BrewingInfo? = null
)

data class BrewingInfo(
    val type: String, // "Стимулятор" или "Эйфоретик"
    val levels: List<BrewingLevel>
)

data class BrewingLevel(
    val level: Int,
    val rank: String,
    val purityRange: String // например "15%-50%"
)

data class PlaceholderConfig(
    val material: String,
    val displayName: String,
    val lore: List<String>
)

data class ProfileConfig(
    val slot: Int,
    val displayName: String,
    val lore: ProfileLoreConfig? = null
)

data class ProfileLoreConfig(
    val highTitle: String = "&7Текущий кайф (High):",
    val highItemFormat: String = "&8• &f{name}&7: &f{value}&7/&f10",
    val unlockedSubsFormat: String = "&7Открыто лекарств: &f{unlocked}&7/&f{total}",
    val unlockedGroupsFormat: String = "&7Полностью открыто семейств: &f{unlocked}&7/&f{total}",
    val separator: String = "&8—",
    val tolDepTitle: String = "&7Tol/Dep (категории):",
    val tolDepCategoryFormat: String = "&8• {color}{name}&7: &e{tolerance} &7/ &c{dependency}",
    val categoryColors: Map<String, String> = mapOf(
        "natural" to "&a",
        "semi" to "&6",
        "synthetic" to "&d"
    ),
    val categoryNames: Map<String, String> = mapOf(
        "natural" to "Натуральные",
        "semi" to "Полусинт",
        "synthetic" to "Синтетика"
    )
)

data class CategoryMenuConfig(
    val title: String,
    val size: Int,
    val background: BackgroundConfig,
    val backArrow: BackArrowConfig,
    val items: List<CategoryItemConfig>,
    val unknownTexture: String
)

data class BackArrowConfig(
    val slot: Int,
    val texture: String
)

data class CategoryItemConfig(
    val name: String,
    val slot: Int,
    val material: String,
    val modelData: Int,
    val substanceKey: String,
    val lore: List<String>? = null
)

