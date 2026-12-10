package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.v2.crops.Quality

/**
 * Ранг производителя шишек марихуаны
 */
enum class GrowerRank(
    val level: Int,
    val displayName: String,
    val maxQuality: Quality,
    val availableStrains: List<String>,
    val availableHashish: List<String>,
    val availableAdditives: List<String>
) {
    DILETTANTE(
        level = 0,
        displayName = "Дилетант",
        maxQuality = Quality.LQ,
        availableStrains = listOf("afganka"), // Афганка
        availableHashish = emptyList(),
        availableAdditives = emptyList()
    ),
    APPRENTICE(
        level = 1,
        displayName = "Ученик",
        maxQuality = Quality.MQ,
        availableStrains = listOf("afganka", "og_kush", "ak47"),
        availableHashish = listOf("hashish_manul_ferruginea"), // Исправлено: полный ID гашиша
        availableAdditives = listOf("growth_accelerator", "fertilizer", "chemical_fertilizer")
    ),
    GROWER(
        level = 2,
        displayName = "Гровер",
        maxQuality = Quality.HQ,
        availableStrains = listOf("afganka", "og_kush", "ak47", "white_widow", "purple_rider"),
        availableHashish = listOf("hashish_manul_ferruginea", "hashish_pakistan"), // Исправлено: полный ID гашиша
        availableAdditives = listOf("growth_accelerator", "fertilizer", "chemical_fertilizer")
    ),
    CULTIVATOR(
        level = 3,
        displayName = "Культиватор",
        maxQuality = Quality.LEGENDARY,
        availableStrains = listOf("afganka", "og_kush", "ak47", "white_widow", "purple_rider"),
        availableHashish = listOf("hashish_manul_ferruginea", "hashish_pakistan"), // Исправлено: полный ID гашиша
        availableAdditives = listOf("growth_accelerator", "fertilizer", "chemical_fertilizer")
    );
    
    companion object {
        fun fromLevel(level: Int): GrowerRank {
            return values().firstOrNull { it.level == level } ?: DILETTANTE
        }
    }
}

