package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.v2.crops.Quality
import kotlin.random.Random

/**
 * Обработчик эффектов качеств марихуаны
 */
object MarijuanaQualityEffects {
    
    /**
     * Применяет модификаторы качества к толерансу и зависимости
     * @return Pair(применить толеранс, применить зависимость)
     */
    fun shouldApplyToleranceAndDependency(quality: Quality): Pair<Boolean, Boolean> {
        val toleranceChance = when (quality) {
            Quality.LQ -> 1.0 // Всегда применяется
            Quality.MQ -> 0.95 // 5% шанс не применить
            Quality.HQ -> 0.85 // 15% шанс не применить
            Quality.LEGENDARY -> 0.75 // 25% шанс не применить
        }
        
        val applyTolerance = Random.nextDouble() < toleranceChance
        val applyDependency = Random.nextDouble() < toleranceChance
        
        return Pair(applyTolerance, applyDependency)
    }
    
    /**
     * Получает модификатор времени негативных эффектов
     */
    fun getNegativeEffectDurationMultiplier(quality: Quality): Double {
        return when (quality) {
            Quality.LQ -> 1.0 // Без изменений
            Quality.MQ -> 0.85 // -15%
            Quality.HQ -> 0.75 // -25%
            Quality.LEGENDARY -> 0.65 // -35%
        }
    }
    
    /**
     * Получает модификатор времени позитивных эффектов (баффов)
     */
    fun getPositiveEffectDurationMultiplier(quality: Quality): Double {
        return when (quality) {
            Quality.LQ -> 1.0 // Без изменений
            Quality.MQ -> 1.0 // Без изменений
            Quality.HQ -> 1.10 // +10%
            Quality.LEGENDARY -> 1.20 // +20%
        }
    }
    
    /**
     * Получает бонус к эффекту (дополнительные баллы High)
     */
    fun getEffectBonus(quality: Quality): Int {
        return when (quality) {
            Quality.LQ -> 0
            Quality.MQ -> 1
            Quality.HQ -> 2
            Quality.LEGENDARY -> 3
        }
    }
    
    /**
     * Проверяет, будет ли передоз (с учетом качества)
     */
    fun shouldOverdose(quality: Quality, baseShouldOverdose: Boolean): Boolean {
        if (!baseShouldOverdose) return false
        
        return when (quality) {
            Quality.LQ -> {
                // +25% шанс передоза (увеличиваем базовый шанс на 25%)
                // Если базовый шанс был, например, 50%, то теперь 50% * 1.25 = 62.5%
                // Но так как baseShouldOverdose уже true, просто увеличиваем вероятность
                // Увеличиваем шанс на 25% от базового (если базовый 100%, то остается 100%)
                Random.nextDouble() < 1.0 // Всегда передоз, так как базовый шанс уже был
            }
            Quality.MQ -> {
                // 5% шанс передоза
                Random.nextDouble() < 0.05
            }
            Quality.HQ -> {
                // 30% шанс НЕ поймать передоз (70% шанс передоза)
                Random.nextDouble() >= 0.30
            }
            Quality.LEGENDARY -> {
                // 40% шанс НЕ поймать передоз (60% шанс передоза)
                Random.nextDouble() >= 0.40
            }
        }
    }
    
    /**
     * Проверяет, будут ли отходы после применения
     */
    fun shouldHaveComedown(quality: Quality): Boolean {
        return when (quality) {
            Quality.LQ, Quality.MQ -> true // Всегда отходы
            Quality.HQ -> {
                // 70% шанс что отходов не будет
                Random.nextDouble() < 0.30
            }
            Quality.LEGENDARY -> {
                // 90% шанс что отходов не будет
                Random.nextDouble() < 0.10
            }
        }
    }
}

