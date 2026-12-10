package me.manulcraft.manuldrugs.v2.crops.growbox

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.v2.cartel.CartelManager
import me.manulcraft.manuldrugs.v2.crops.Quality
import java.util.UUID

/**
 * Менеджер рангов производителя
 */
class GrowerRankManager(
    private val plugin: ManulDrugsPlugin,
    private val cartelManager: CartelManager
) {
    
    /**
     * Получает ранг производителя игрока
     */
    fun getGrowerRank(uuid: UUID): GrowerRank {
        val playerData = cartelManager.getPlayerData(uuid)
        val level = playerData.growerLevel
        return GrowerRank.fromLevel(level)
    }
    
    /**
     * Устанавливает ранг производителя игрока
     */
    fun setGrowerRank(uuid: UUID, rank: GrowerRank) {
        val playerData = cartelManager.getPlayerData(uuid)
        // Ограничиваем уровень до диапазона 0-3
        val normalizedLevel = rank.level.coerceIn(0, 3)
        val normalizedRank = GrowerRank.fromLevel(normalizedLevel)
        val updatedData = playerData.copy(growerLevel = normalizedRank.level)
        cartelManager.savePlayerData(updatedData)
    }
    
    /**
     * Повышает ранг производителя игрока
     */
    fun increaseGrowerRank(uuid: UUID): Boolean {
        val currentRank = getGrowerRank(uuid)
        val nextRank = GrowerRank.values().firstOrNull { it.level == currentRank.level + 1 }
        
        if (nextRank != null) {
            setGrowerRank(uuid, nextRank)
            return true
        }
        
        return false // Уже максимальный ранг
    }
    
    /**
     * Проверяет, может ли игрок создать качество
     */
    fun canCreateQuality(uuid: UUID, quality: Quality): Boolean {
        val rank = getGrowerRank(uuid)
        return quality.ordinal <= rank.maxQuality.ordinal
    }
    
    /**
     * Проверяет, доступен ли сорт игроку
     */
    fun isStrainAvailable(uuid: UUID, strain: String): Boolean {
        val rank = getGrowerRank(uuid)
        return strain in rank.availableStrains
    }
    
    /**
     * Проверяет, доступна ли добавка игроку
     */
    fun isAdditiveAvailable(uuid: UUID, additiveId: String): Boolean {
        val rank = getGrowerRank(uuid)
        return additiveId in rank.availableAdditives
    }
    
    /**
     * Проверяет, доступен ли гашиш игроку
     */
    fun isHashishAvailable(uuid: UUID, hashishId: String): Boolean {
        val rank = getGrowerRank(uuid)
        return hashishId in rank.availableHashish
    }
}

