package me.manulcraft.manuldrugs.v2.crafting

import org.bukkit.Material

data class CraftInput(
    val itemId: String? = null,
    val material: Material? = null
) {
    fun isMaterial(): Boolean = material != null
}

data class CraftSpec(
    val id: String,
    val type: String,
    val inputs: List<CraftInput>,
    val output: String,
    val amount: Int
)

data class CraftsConfig(
    val crafts: List<CraftSpec>
)


