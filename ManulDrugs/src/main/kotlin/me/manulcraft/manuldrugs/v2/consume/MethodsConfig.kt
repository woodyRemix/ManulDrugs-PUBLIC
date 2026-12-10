package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import org.bukkit.NamespacedKey
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.util.Vector

enum class ClickType { RIGHT, LEFT }

data class MethodsItemIds(
    val lighterItemId: String,
    val emptySyringeItemId: String,
    val flaskItemId: String,
    val bulikBaseItemId: String,
    val cigaretteBaseItemId: String,
    val hashishLumpBaseItemId: String
)

data class VodnikOffset(val x: Double, val y: Double, val z: Double) {
    fun toVector(): Vector = Vector(x, y, z)
}

data class MethodSpec(
    val enabled: Boolean = true,
    val click: ClickType? = null,
    val requiredItemId: String? = null,

    // Display
    val displayName: String? = null,
    val displayNameEmpty: String? = null,
    val displayNameFilled: String? = null,
    val lore: List<String> = emptyList(),

    // Timings
    val delayTicks: Long = 0L,
    val returnEmptyAfterTicks: Long = 0L,
    val brewSeconds: Int = 15,

    // Effects / extras
    val harmAmplifier: Int = 0,

    // Visuals
    val sound: Sound? = null,
    val customSound: NamespacedKey? = null, // Кастомный звук из ресурс-пака
    val soundFinish: Sound? = null,
    val mouthSmokeParticle: Particle? = null,

    // Vodnik
    val vodnikOffset: VodnikOffset? = null,
    val vodnikModelMaterial: org.bukkit.Material? = null,
    val vodnikCmdEmpty: Int? = null,
    val vodnikCmdFilled: Int? = null,
    val vodnikCmdBurning: Int? = null,
    
    // Joint
    val jointCmdInHand: Int? = null,      // CustomModelData для косяка в руках
    val jointCmdBurning: Int? = null,     // CustomModelData для горящего косяка во рту
    
    // Cigarette
    val cigaretteCmdInHand: Int? = null,  // CustomModelData для сигареты в руках (не горит)
    val cigaretteCmdBurning: Int? = null  // CustomModelData для горящей сигареты во рту
)

data class UseMethodsConfig(
    val consumeDebounceMs: Long,
    val mouthSmokeParticle: Particle,
    val itemIds: MethodsItemIds,
    val methods: Map<ConsumeMethodKey, MethodSpec>
)


