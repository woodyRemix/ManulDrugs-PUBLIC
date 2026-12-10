package me.manulcraft.manuldrugs.v2.model

/**
 * Group keys are persisted and used in config paths. Keep them stable + lowercase.
 */
@JvmInline
value class DrugGroupKey(val key: String) {
    init {
        require(key.isNotBlank()) { "DrugGroupKey cannot be blank" }
        require(key == key.lowercase()) { "DrugGroupKey must be lowercase: '$key'" }
    }
    override fun toString(): String = key
}

@JvmInline
value class SubstanceKey(val key: String) {
    init {
        require(key.isNotBlank()) { "SubstanceKey cannot be blank" }
        require(key == key.lowercase()) { "SubstanceKey must be lowercase: '$key'" }
    }
    override fun toString(): String = key
}

enum class ConsumeMethodKey {
    SNIFF,
    EAT,
    SYRINGE,
    JOINT,
    THE_FLASK,
    BONG,
    VODNIK,
    CIGARETTE,
    CIGARILLO,
    CIGAR,
    BULIK
}


