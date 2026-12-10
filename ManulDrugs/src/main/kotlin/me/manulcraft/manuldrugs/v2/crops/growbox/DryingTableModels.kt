package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Location
import java.util.*

/**
 * Стадия стола сушки
 */
enum class DryingStage {
    EMPTY,
    WITH_CONTENT
}

/**
 * Добавки для шишки
 */
data class GrowboxAdditives(
    val growthAccelerator: Boolean = false,
    val fertilizer: Boolean = false,
    val chemicalFertilizer: Boolean = false
)

// Алиас для совместимости
typealias BudAdditives = GrowboxAdditives

/**
 * Данные шишки на сушке
 */
data class DryingBud(
    val strain: String,
    val currentQuality: Quality,
    val originalQuality: Quality,
    val dryingStartTime: Long,
    val additives: GrowboxAdditives = GrowboxAdditives()
) {
    /**
     * Проверяет, высохла ли шишка (прошло 30 минут = 1800000 мс)
     */
    fun isDried(): Boolean {
        val elapsed = System.currentTimeMillis() - dryingStartTime
        return elapsed >= 1800000L // 30 минут
    }
    
    /**
     * Получает следующее качество (без учета шансов)
     */
    fun getNextQuality(): Quality? {
        return when (currentQuality) {
            Quality.LQ -> Quality.MQ
            Quality.MQ -> {
                if (additives.growthAccelerator) {
                    null // Ускоритель - максимум MQ
                } else {
                    Quality.HQ
                }
            }
            Quality.HQ -> null
            Quality.LEGENDARY -> null
        }
    }
    
    /**
     * Получает следующее качество с учетом шансов (для LEGENDARY)
     * @param random генератор случайных чисел
     * @param growerRankLevel уровень ранга гровера (0-3), LEGENDARY доступен только при уровне 3
     */
    fun getNextQualityWithChance(random: java.util.Random, growerRankLevel: Int): Quality? {
        return when (currentQuality) {
            Quality.LQ -> Quality.MQ
            Quality.MQ -> {
                if (additives.growthAccelerator) {
                    null // Ускоритель - максимум MQ
                } else if (additives.fertilizer && growerRankLevel >= 3) {
                    // MQ с удобрением и рангом >= 3: может быть HQ (90%) или LEGENDARY (10%)
                    if (random.nextInt(100) < 10) {
                        Quality.LEGENDARY
                    } else {
                        Quality.HQ
                    }
                } else {
                    Quality.HQ
                }
            }
            Quality.HQ -> null
            Quality.LEGENDARY -> null
        }
    }
}

/**
 * Данные табака/коки/афганки на сушке
 */
data class DryingTobacco(
    val dryingStartTime: Long,
    val itemType: String, // "tobacco", "coca_leaves" или "afganka"
    val originalQuality: Quality = Quality.LQ,
    val currentQuality: Quality = Quality.LQ
) {
    /**
     * Проверяет, высох ли табак/кока/афганка (прошло 30 минут = 1800000 мс)
     */
    fun isDried(): Boolean {
        val elapsed = System.currentTimeMillis() - dryingStartTime
        return elapsed >= 1800000L // 30 минут
    }
    
    /**
     * Получает следующее качество после сушки
     */
    fun getNextQuality(): Quality {
        return when (originalQuality) {
            Quality.LQ -> Quality.MQ
            Quality.MQ -> Quality.HQ
            Quality.HQ -> Quality.LEGENDARY
            Quality.LEGENDARY -> Quality.LEGENDARY // Остается на максимальном
        }
    }
}

/**
 * Данные стола сушки
 */
data class DryingTableData(
    val location: Location,
    val owner: UUID,
    val stage: DryingStage = DryingStage.EMPTY,
    val buds: Map<Int, DryingBud> = emptyMap(),
    val tobacco: Map<Int, DryingTobacco> = emptyMap()
) {
    /**
     * Проверяет, есть ли предметы на столе сушки
     */
    fun hasItems(): Boolean {
        return buds.isNotEmpty() || tobacco.isNotEmpty()
    }
}
