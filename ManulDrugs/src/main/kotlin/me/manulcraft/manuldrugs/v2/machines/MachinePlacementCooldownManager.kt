package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.entity.Player
import java.util.*

/**
 * Менеджер кулдауна на размещение механизмов.
 * Блокирует размещение всех механизмов для игрока на определенное время после размещения любого механизма.
 */
class MachinePlacementCooldownManager(private val plugin: ManulDrugsPlugin) {
    
    private val cooldowns = HashMap<UUID, Long>()
    private val messageCooldowns = HashMap<UUID, Long>() // Кулдаун для сообщений (1 секунда)
    private var cooldownSeconds: Long = 3
    
    init {
        loadCooldownFromConfig()
    }
    
    /**
     * Загружает настройку кулдауна из конфига
     */
    fun loadCooldownFromConfig() {
        cooldownSeconds = plugin.config.getLong("machines.placement_cooldown_seconds", 3L)
    }
    
    /**
     * Проверяет, может ли игрок разместить механизм.
     * @return true если можно разместить, false если кулдаун активен
     */
    fun canPlace(player: Player): Boolean {
        val uuid = player.uniqueId
        val lastPlacement = cooldowns[uuid] ?: return true
        
        val currentTime = System.currentTimeMillis()
        val elapsedSeconds = (currentTime - lastPlacement) / 1000
        
        return elapsedSeconds >= cooldownSeconds
    }
    
    /**
     * Получает оставшееся время кулдауна в секундах
     */
    fun getRemainingCooldown(player: Player): Long {
        val uuid = player.uniqueId
        val lastPlacement = cooldowns[uuid] ?: return 0
        
        val currentTime = System.currentTimeMillis()
        val elapsedSeconds = (currentTime - lastPlacement) / 1000
        val remaining = cooldownSeconds - elapsedSeconds
        
        return if (remaining > 0) remaining else 0
    }
    
    /**
     * Устанавливает кулдаун для игрока после размещения механизма
     */
    fun setCooldown(player: Player) {
        cooldowns[player.uniqueId] = System.currentTimeMillis()
    }
    
    /**
     * Очищает кулдаун для игрока (например, при выходе)
     */
    fun clearCooldown(player: Player) {
        cooldowns.remove(player.uniqueId)
    }
    
    /**
     * Очищает все кулдауны (например, при перезагрузке)
     */
    fun clearAll() {
        cooldowns.clear()
        messageCooldowns.clear()
    }
    
    /**
     * Проверяет, можно ли отправить сообщение о кулдауне (максимум раз в 1 секунду)
     * @return true если можно отправить сообщение, false если кулдаун активен
     */
    fun canSendMessage(player: Player): Boolean {
        val lastMessageTime = messageCooldowns[player.uniqueId] ?: 0L
        val now = System.currentTimeMillis()
        if (now - lastMessageTime >= 1000L) { // 1 секунда
            messageCooldowns[player.uniqueId] = now
            return true
        }
        return false
    }
}

