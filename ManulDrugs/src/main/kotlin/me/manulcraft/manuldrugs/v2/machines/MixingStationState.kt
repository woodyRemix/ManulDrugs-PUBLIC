package me.manulcraft.manuldrugs.v2.machines

import org.bukkit.Location
import org.bukkit.inventory.ItemStack
import java.util.UUID

/**
 * Состояние станции смешивания
 */
class MixingStationState(
    val location: Location
) {
    val inv: Array<ItemStack?> = arrayOfNulls(54)
    var processProgressTicks: Int = 0
    var processTotalTicks: Int = 0
    var standId: UUID? = null
    var processing: Boolean = false
    var lockedByPlayer: UUID? = null // Блокировка для защиты от дупа
    var outputLocked: Boolean = false // Блокировка выхода до подтверждения имени
    var pendingNaming: ItemStack? = null // Предмет, ожидающий названия
    var pendingNamingPlayer: UUID? = null // Игрок, который должен назвать предмет
    var pendingRecipeKey: String? = null // Ключ рецепта для сохранения имени (пер вайп)
    var pendingBaseDrugId: String? = null // itemId базового вещества (для лора/нейминга)
    var machineInstanceUUID: UUID = UUID.randomUUID() // Уникальный ID для защиты от дупа при роллбэке
    var lastStateUpdate: Long = System.currentTimeMillis() // Время последнего обновления состояния
    var mixStartTime: Long? = null // Время начала смешивания (null = не смешивается)
}

