package me.manulcraft.manuldrugs.v2.recipes

import org.bukkit.Material

data class RecipeDefinition(
    val id: String,
    val station: StationType,
    val inputs: List<Input>,
    val output: Output,
    val timeSeconds: Int
) {
    enum class StationType {
        CAULDRON,
        LAB_HEAT,
        LAB_CRYSTALLIZE,
        CRYSTAL_SYNTH,
        LAB_FURNACE,
        CRAFTING_SHAPELESS,
        CRAFTING_SHAPED,
        FURNACE
    }

    enum class QualityMode {
        NONE,
        INHERIT,
        RANDOM_SYNTH
    }

    data class Input(
        val itemId: String?,
        val material: Material?,
        val amount: Int
    ) {
        fun isMaterial(): Boolean = material != null
    }

    data class Output(
        val itemId: String,
        val amount: Int,
        val qualityMode: QualityMode
    )
}

