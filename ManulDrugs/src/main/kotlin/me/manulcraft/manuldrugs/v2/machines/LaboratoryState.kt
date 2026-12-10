package me.manulcraft.manuldrugs.v2.machines

import org.bukkit.Location
import org.bukkit.inventory.ItemStack
import java.util.*

enum class LaboratoryMode {
    CRYSTALLIZE,
    HEAT
}

class LaboratoryState(
    val location: Location
) {
    var inv: Array<ItemStack?> = arrayOfNulls(54)
    var cookProgressTicks: Int = 0
    var cookTotalTicks: Int = 0
    var burnRemainingTicks: Int = 0
    var burnTotalTicks: Int = 0
    var mode: LaboratoryMode = LaboratoryMode.CRYSTALLIZE
    var standId: UUID? = null
    var processingPlayerUUID: UUID? = null // UUID игрока, начавшего процесс
    var processingPlayerLevel: Int = 0 // Уровень игрока для расчета выхода (из CartelManager)
}

