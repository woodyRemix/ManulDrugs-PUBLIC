package me.manulcraft.manuldrugs.v2.persistence

import me.manulcraft.manuldrugs.v2.model.PlayerDrugState
import java.util.UUID

interface DrugStateRepository {
    fun init()
    fun load(uuid: UUID): PlayerDrugState
    fun save(uuid: UUID, state: PlayerDrugState)
    fun close()
}


