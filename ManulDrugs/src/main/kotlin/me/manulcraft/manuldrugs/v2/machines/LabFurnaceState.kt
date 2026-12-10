package me.manulcraft.manuldrugs.v2.machines

import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import java.util.*

class LabFurnaceState(
    val location: Location
) {
    var inv: Array<ItemStack?> = arrayOfNulls(27)
    var cookProgressTicks: Int = 0
    var cookTotalTicks: Int = 0
    var burnRemainingTicks: Int = 0
    var burnTotalTicks: Int = 0
    var standId: UUID? = null
    var expectedColor: Material? = null // Ожидаемый цвет панели для валидации
    var freezeStep: Int = 0 // Текущий шаг заморозки (0 = нет заморозки)
    var processingPlayerUUID: UUID? = null // UUID игрока, начавшего процесс
    var processingPlayerLevel: Int = 0 // Уровень игрока для расчета выхода (из CartelManager)
    var lastInteractingPlayerUUID: UUID? = null // UUID последнего игрока, который взаимодействовал с инвентарем (ставил предметы)
}

