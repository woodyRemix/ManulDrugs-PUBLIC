package me.manulcraft.manuldrugs.v2.persistence

import java.util.UUID

enum class VodnikDeviceState { EMPTY, FILLED, BURNING }

data class VodnikDeviceRecord(
    val deviceId: UUID,
    val owner: UUID,
    val world: String,
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float,
    val pitch: Float,
    val state: VodnikDeviceState,
    val drugId: String? = null
)

interface PlacedDeviceRepository {
    fun init()
    fun loadVodnikAll(): List<VodnikDeviceRecord>
    fun upsertVodnik(rec: VodnikDeviceRecord)
    fun deleteVodnik(deviceId: UUID)
    fun close()
}


