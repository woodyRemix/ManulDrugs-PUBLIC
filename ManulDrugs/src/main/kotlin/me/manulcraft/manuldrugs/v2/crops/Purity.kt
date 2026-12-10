package me.manulcraft.manuldrugs.v2.crops

/**
 * Система чистоты лекарств
 * 
 * Quality tiers:
 * - Low: 15-50%
 * - Standard: 50-80%
 * - High: 80-90%
 * - Legendary: 90-99.9%
 */
enum class PurityTier(val minPurity: Double, val maxPurity: Double, val displayName: String) {
    LOW(15.0, 50.0, "Низкое"),
    STANDARD(50.0, 80.0, "Стандартное"),
    HIGH(80.0, 90.0, "Высокое"),
    LEGENDARY(90.0, 99.9, "Легендарное");
    
    /**
     * Проверяет, попадает ли чистота в этот диапазон
     */
    fun contains(purity: Double): Boolean {
        return purity >= minPurity && purity <= maxPurity
    }
    
    /**
     * Получает тир чистоты для заданного значения
     */
    companion object {
        fun fromPurity(purity: Double): PurityTier {
            return when {
                purity >= LEGENDARY.minPurity -> LEGENDARY
                purity >= HIGH.minPurity -> HIGH
                purity >= STANDARD.minPurity -> STANDARD
                purity >= LOW.minPurity -> LOW
                else -> LOW // По умолчанию низкое
            }
        }
        
        /**
         * Генерирует случайную чистоту для заданного тира
         */
        fun randomPurity(tier: PurityTier): Double {
            val range = tier.maxPurity - tier.minPurity
            return tier.minPurity + (Math.random() * range)
        }
        
        /**
         * Генерирует базовую чистоту на основе уровня игрока (ТОЛЬКО при начальном приготовлении)
         * Чистота генерируется ОДИН РАЗ и не должна изменяться без смешивания
         */
        fun generateBasePurity(playerLevel: Int): Double {
            return when (playerLevel) {
                0 -> 15.0 + (Math.random() * 35.0) // 15-50% - Дилетант
                1 -> 50.0 + (Math.random() * 30.0) // 50-80% - Ученик
                2 -> 80.0 + (Math.random() * 10.0) // 80-90% - Варщик
                3 -> 90.0 + (Math.random() * 9.9) // 90-99.9% - Эскобар/Хайзенберг
                else -> 15.0 + (Math.random() * 35.0) // По умолчанию уровень 0
            }
        }

        /**
         * Клонирует чистоту с модификациями от смешивания
         * После любых модификаций чистота должна быть clamped к уровню игрока
         */
        fun modifyPurity(basePurity: Double, playerLevel: Int, mixingBonus: Double = 0.0, dilutionPenalty: Double = 0.0): Double {
            var modifiedPurity = basePurity + mixingBonus - dilutionPenalty

            // После модификации - clamp к диапазону уровня игрока
            modifiedPurity = clampToLevel(modifiedPurity, playerLevel)

            return modifiedPurity
        }

        /**
         * Ограничивает чистоту диапазоном доступным для данного уровня
         */
        fun clampToLevel(purity: Double, playerLevel: Int): Double {
            val (min, max) = when (playerLevel) {
                0 -> 15.0 to 50.0    // Дилетант
                1 -> 50.0 to 80.0    // Ученик
                2 -> 80.0 to 90.0    // Варщик
                3 -> 90.0 to 99.9    // Эскобар/Хайзенберг
                else -> 15.0 to 50.0  // По умолчанию
            }
            return purity.coerceIn(min, max)
        }
    }
}

