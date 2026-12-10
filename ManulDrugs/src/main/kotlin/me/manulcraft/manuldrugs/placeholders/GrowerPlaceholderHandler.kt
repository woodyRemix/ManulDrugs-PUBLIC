package me.manulcraft.manuldrugs.placeholders

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer

/**
 * Обработчик плейсхолдеров для гроверов
 * Используется Java-классом GrowerPlaceholderExpansion
 */
class GrowerPlaceholderHandler(private val plugin: ManulDrugsPlugin) {
    
    fun handleRequest(@Suppress("UNUSED_PARAMETER") player: OfflinePlayer?, params: String?): String? {
        if (params.isNullOrBlank()) {
            return null
        }
        
        val args = params.split("_")
        // Формат: grower_top1_full -> ["grower", "top1", "full"]
        if (args.size < 3 || args[0] != "grower" || !args[1].startsWith("top")) {
            return null
        }
        
        // Извлекаем число из "top1", "top2" и т.д.
        val positionStr = args[1].removePrefix("top")
        val position = positionStr.toIntOrNull() ?: return null
        if (position < 1 || position > 10) {
            return null
        }
        
        val type = args[2]
        val topPlayer = getTopGrowerAtPosition(position - 1) ?: return "—"
        
        return when (type) {
            "name" -> {
                val offlinePlayer = Bukkit.getOfflinePlayer(topPlayer.uuid)
                offlinePlayer.name ?: "Unknown"
            }
            "level" -> topPlayer.growerLevel.toString()
            "experience" -> String.format("%.2f", topPlayer.growerExperience)
            "rank" -> {
                val level = topPlayer.growerLevel
                when (level) {
                    0 -> "Дилетант"
                    1 -> "Ученик"
                    2 -> "Гровер"
                    3 -> "Культиватор"
                    else -> "${level}й ранг"
                }
            }
            "full" -> {
                val offlinePlayer = Bukkit.getOfflinePlayer(topPlayer.uuid)
                val playerName = offlinePlayer.name ?: "Unknown"
                val level = topPlayer.growerLevel
                val rankText = when (level) {
                    0 -> "Дилетант"
                    1 -> "Ученик"
                    2 -> "Гровер"
                    3 -> "Культиватор"
                    else -> "${level}й ранг"
                }
                val experience = String.format("%.2f", topPlayer.growerExperience)
                "$playerName - $rankText - $experience баллов"
            }
            else -> null
        }
    }
    
    private fun getTopGrowerAtPosition(position: Int): TopGrowerPlayer? {
        val topPlayers = getAllGrowerPlayers()
            .sortedWith(compareByDescending<TopGrowerPlayer> { it.growerLevel }
                .thenByDescending { it.growerExperience })
        
        return if (position < topPlayers.size) {
            topPlayers[position]
        } else {
            null
        }
    }
    
    private fun getAllGrowerPlayers(): List<TopGrowerPlayer> {
        val repository = plugin.cartel?.repository ?: return emptyList()
        
        val allUuids = repository.getAllPlayerUuids()
        val players = mutableListOf<TopGrowerPlayer>()
        
        for (uuid in allUuids) {
            try {
                val playerData = repository.loadPlayerData(uuid)
                
                val growerLevel = playerData.growerLevel
                val growerExperience = playerData.growerExperience
                
                if (growerLevel > 0 || growerExperience > 0) {
                    players.add(TopGrowerPlayer(uuid, growerLevel, growerExperience))
                }
            } catch (e: Exception) {
                continue
            }
        }
        
        return players
    }
    
    /**
     * Вспомогательный класс для хранения данных игрока в топе
     */
    data class TopGrowerPlayer(
        val uuid: java.util.UUID,
        val growerLevel: Int,
        val growerExperience: Double
    )
}

