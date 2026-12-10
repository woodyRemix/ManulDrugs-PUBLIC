package me.manulcraft.manuldrugs.v2.crops

import org.bukkit.Material
import org.bukkit.block.data.BlockData

data class CropDefinition(
    val id: String,
    val growTimeSeconds: Int,
    val names: Names,
    val items: Items,
    val stages: List<Stage>,
    val matureDrops: List<DropEntry>,
    val immatureDrops: List<DropEntry>,
    val quality: QualityWeights
) {
    data class Names(
        val en: String,
        val ru: String,
        val genitiveRu: String,
        val accusativeRu: String
    )
    
    data class Items(
        val seedsItemId: String?,
        val cropItemId: String?,
        val driedItemId: String?,
        val jointItemId: String?
    )
    
    data class Stage(
        val doubleBlock: Boolean,
        val lower: BlockAppearance,
        val upper: BlockAppearance? // null for single-block
    )
    
    data class BlockAppearance(
        val material: Material,
        val rawBlockData: String?,
        val customModelData: Int?
    ) {
        fun createBlockData(): BlockData {
            return if (!rawBlockData.isNullOrEmpty()) {
                try {
                    material.createBlockData(rawBlockData)
                } catch (e: IllegalArgumentException) {
                    material.createBlockData()
                }
            } else {
                material.createBlockData()
            }
        }
    }
    
    data class DropEntry(
        val itemId: String?,
        val material: Material?,
        val amount: Range,
        val chance: Double
    )
    
    data class Range(
        val min: Int,
        val max: Int
    )
    
    data class QualityWeights(
        val lq: Int,
        val mq: Int,
        val hq: Int
    ) {
        fun sum(): Int = maxOf(1, lq + mq + hq)
    }
}

