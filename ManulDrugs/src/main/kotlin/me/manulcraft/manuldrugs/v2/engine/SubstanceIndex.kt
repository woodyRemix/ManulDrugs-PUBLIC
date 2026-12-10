package me.manulcraft.manuldrugs.v2.engine

import me.manulcraft.manuldrugs.v2.model.DrugsConfig
import me.manulcraft.manuldrugs.v2.model.DrugSubstanceConfig

class SubstanceIndex(cfg: DrugsConfig) {
    private val baseByItemId: Map<String, DrugSubstanceConfig> =
        cfg.substances.values.associateBy { it.itemId.lowercase() }

    private val aliasByItemId: Map<String, DrugSubstanceConfig> = buildAliases()

    private val byItemId: Map<String, DrugSubstanceConfig> = baseByItemId + aliasByItemId

    fun byItemId(itemId: String): DrugSubstanceConfig? = byItemId[itemId.lowercase()]

    /**
     * Some TXT sources use legacy/alias ids that don't exist in substances.yml.
     * Wire them to the closest available substance so validation can pass without
     * adding duplicates to config files.
     */
    private fun buildAliases(): Map<String, DrugSubstanceConfig> {
        val aliases = mutableMapOf<String, DrugSubstanceConfig>()

        fun addAlias(alias: String, targetItemIds: List<String>) {
            val target = targetItemIds.firstNotNullOfOrNull { baseByItemId[it.lowercase()] }
            if (target != null) {
                aliases.putIfAbsent(alias.lowercase(), target)
            }
        }

        // TXT uses "opium", but configs may ship opium_latex/opium_resin/raw_opium/etc
        addAlias("opium", listOf("opium_latex", "opium_resin", "raw_opium", "opium_slurry"))
        
        // white_meth and blue_meth are variants of methamphetamine
        addAlias("white_meth", listOf("methamphetamine"))
        addAlias("blue_meth", listOf("methamphetamine"))
        // Также добавляем полные названия из items.yml
        addAlias("white_methamphetamine", listOf("methamphetamine"))
        addAlias("blue_methamphetamine", listOf("methamphetamine"))

        return aliases
    }
}


