package me.manulcraft.manuldrugs.v2.model

data class ActiveCustomEffect(
    val id: String,
    val type: String,
    val level: Int,
    val until: Long,
    val everyTicks: Int
)

data class GroupDrugState(
    val group: DrugGroupKey,
    var tried: Boolean = false,
    /** Last successfully consumed substance key (for withdrawal prompts). */
    var lastSubstanceKey: SubstanceKey? = null,
    /** Next time (ms) when a withdrawal prompt message should be shown. */
    var nextWithdrawalMsgAt: Long = 0L,
    /** Expiry timestamps (ms). One entry = 1 High point. */
    var highExpiries: MutableList<Long> = mutableListOf(),
    var tolerance: Int = 0,
    var dependency: Int = 0,
    var lastUseAt: Long = 0L,
    var nextToleranceDecayAt: Long = 0L,
    var nextDependencyDecayAt: Long = 0L,
    var nextCravingAt: Long = 0L,
    var withdrawalActive: Boolean = false,
    /** When High ends (drops to 0), a comedown can start. 0 = inactive. */
    var comedownStartedAt: Long = 0L,
    var overdoseUntil: Long = 0L,
    /** For overdoses that must persist across death. */
    var overdosePersistOnDeath: Boolean = false,
    var activeCustomEffects: MutableMap<String, ActiveCustomEffect> = mutableMapOf()
) {
    fun high(): Int = Clamp.score010(highExpiries.size)
}

data class PlayerDrugState(
    val groups: MutableMap<DrugGroupKey, GroupDrugState> = mutableMapOf(),
    /** Unlocked/known substances for UI. Default policy: unlock on successful consume. */
    val unlockedSubstances: MutableSet<SubstanceKey> = mutableSetOf()
)


