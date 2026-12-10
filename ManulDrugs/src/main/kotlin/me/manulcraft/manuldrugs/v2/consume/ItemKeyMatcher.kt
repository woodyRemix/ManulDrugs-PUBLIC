package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.items.ItemRegistry
import org.bukkit.Material
import org.bukkit.inventory.ItemStack

object ItemKeyMatcher {
    /**
     * Matches either:
     * - vanilla material name like "FLINT_AND_STEEL" or "minecraft:flint_and_steel"
     * - custom items.yml id (via ItemRegistry PDC)
     */
    fun matches(stack: ItemStack?, key: String?, items: ItemRegistry): Boolean {
        if (stack == null) return false
        val k = key?.trim().orEmpty()
        if (k.isBlank()) return false

        val material = materialOf(k)
        if (material != null) return stack.type == material

        return items.readId(stack)?.equals(k, ignoreCase = true) == true
    }

    fun materialOf(key: String): Material? {
        val raw = key.trim()
        if (raw.isBlank()) return null
        val name = raw.substringAfterLast(':').uppercase()
        return runCatching { Material.valueOf(name) }.getOrNull()
    }
}


