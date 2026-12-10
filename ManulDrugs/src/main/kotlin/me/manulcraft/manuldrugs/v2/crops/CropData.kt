package me.manulcraft.manuldrugs.v2.crops

import org.bukkit.Location

data class CropData(
    val baseLocation: Location,
    val cropId: String,
    val quality: Quality,
    val plantTime: Long,
    val growTimeSeconds: Int,
    val cropName: String
) {
    var lastBreakTime: Long = 0
    var lastProgress: Double = 0.0
    var lastVisualUpdate: Long = 0
    var harvestTime: Long = 0
    var broken: Boolean = false
    var beingBroken: Boolean = false
    var lastStageIndex: Int = 0
}

