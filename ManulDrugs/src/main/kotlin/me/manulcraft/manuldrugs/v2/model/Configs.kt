package me.manulcraft.manuldrugs.v2.model

data class MethodDelta(
    val high: Int,
    val tolerance: Int,
    val dependency: Int
)

data class HighConfig(
    /** Duration of 1 high point, in seconds. High is tracked as expiring point timers. */
    val pointDurationSeconds: Int = 300
)

data class ToleranceConfig(
    val decayMinutes: Int,
    /** 0..10 -> percent, e.g. 0.30 means -30% */
    val durationPenaltyByPoint: Map<Int, Double>,
    /** 0..10 -> tier penalty, e.g. 7->1, 8->2 ... */
    val tierPenaltyByPoint: Map<Int, Int>
)

data class DependencyConfig(
    val suppressWithdrawalWhileHigh: Boolean = true,
    /** For special cases like marijuana: suppress withdrawal while high only up to this dependency stage. */
    val suppressWhileHighMaxDependency: Int? = null,
    /** Minutes between dependency decay (reduction by 1 point). Similar to tolerance decay. */
    val decayMinutes: Int = 60,
    val cravingMinutesByPoint: Map<Int, Int>,
    val withdrawalEffectsByPoint: Map<Int, TierEffects>
)

data class DrugGroupConfig(
    val key: DrugGroupKey,
    val displayName: String,
    val category: String,
    /** Name of comedown profile in config.yml (mechanics.comedown.profiles.*). Null = no comedown. */
    val comedownProfile: String? = null,
    val high: HighConfig,
    val tolerance: ToleranceConfig,
    val dependency: DependencyConfig
)

data class OverdoseConfig(
    val effects: TierEffects,
    val durationSeconds: Int? = null,
    val killAfterSeconds: Int? = null,
    val persistOnDeath: Boolean = false
)

data class DrugSubstanceConfig(
    val key: SubstanceKey,
    val displayName: String,
    /**
     * Optional Russian genitive form for UI/messages like:
     * "Нужно принять ещё {nameGenitive}".
     * If null, fallback to displayName.
     */
    val nameGenitive: String? = null,
    /** Optional subtype/variant label for menus. */
    val subtype: String? = null,
    /**
     * Optional category key for menu ("natural"|"semi"|"synthetic").
     * If null, GUI can derive category from group mapping.
     */
    val category: String? = null,
    val group: DrugGroupKey,
    val itemId: String,
    val methods: Map<ConsumeMethodKey, MethodDelta>,
    /** Tier = 1..10 */
    val effectsByTier: Map<Int, TierEffects>,
    val overdose: OverdoseConfig? = null,
    /** Optional tolerance-triggered custom effects (by tolerance point). */
    val toleranceCustomByPoint: Map<Int, List<CustomEffectSpec>> = emptyMap()
)

data class DrugsConfig(
    val groups: Map<DrugGroupKey, DrugGroupConfig>,
    val substances: Map<SubstanceKey, DrugSubstanceConfig>
)


