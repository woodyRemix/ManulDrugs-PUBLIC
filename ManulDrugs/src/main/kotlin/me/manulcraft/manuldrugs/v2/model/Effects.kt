package me.manulcraft.manuldrugs.v2.model

data class PotionEffectSpec(
    val type: String,
    val seconds: Int,
    val amplifier: Int
)

data class CustomEffectSpec(
    val type: String,
    val level: Int = 1,
    /** Optional explicit duration for this custom effect instance. If null, engine decides. */
    val seconds: Int? = null,
    val chance: Double = 1.0,
    val everyTicks: Int = 20,
    val data: Map<String, Any?> = emptyMap()
)

data class TierEffects(
    val potions: List<PotionEffectSpec> = emptyList(),
    val custom: List<CustomEffectSpec> = emptyList()
)


