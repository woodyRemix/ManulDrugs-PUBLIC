package me.manulcraft.manuldrugs.v2.crops

enum class Quality(
    val strengthMultiplier: Double,
    val durationMultiplier: Double,
    val label: String,
    val displayName: String
) {
    LQ(0.8, 1.0 / 1.5, "LQ", "Низкое"),
    MQ(1.0, 1.0, "MQ", "Стандартное"),
    HQ(1.25, 1.5, "HQ", "Высокое"),
    LEGENDARY(1.5, 2.0, "LEGENDARY", "Легендарное");

    fun strength(): Double = strengthMultiplier
    fun duration(): Double = durationMultiplier
    fun label(): String = label
    fun displayName(): String = displayName
}

