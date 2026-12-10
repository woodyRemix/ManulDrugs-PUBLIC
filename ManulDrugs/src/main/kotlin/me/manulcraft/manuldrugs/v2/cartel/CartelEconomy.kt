package me.manulcraft.manuldrugs.v2.cartel

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.plugin.RegisteredServiceProvider

/**
 * Система экономики для картеля
 * Использует Vault API для работы с экономикой (если доступен)
 * Использует рефлексию для совместимости без прямой зависимости
 */
class CartelEconomy(private val plugin: ManulDrugsPlugin) {
    private var economy: Any? = null // Economy из Vault API
    private val economyEnabled: Boolean
    
    init {
        economyEnabled = setupEconomy()
        if (economyEnabled) {
            val economyName = try {
                economy?.javaClass?.getMethod("getName")?.invoke(economy) as? String ?: "unknown"
            } catch (e: Exception) {
                "unknown"
            }
            plugin.logger.info("Экономика картеля использует Vault API ($economyName)")
        } else {
            plugin.logger.warning("Экономика картеля недоступна: Vault не найден или экономика не зарегистрирована")
        }
    }
    
    /**
     * Настройка Vault Economy через рефлексию
     */
    private fun setupEconomy(): Boolean {
        if (plugin.server.pluginManager.getPlugin("Vault") == null) {
            return false
        }
        
        try {
            val economyClass = Class.forName("net.milkbowl.vault.economy.Economy")
            val rsp: RegisteredServiceProvider<*>? = plugin.server.servicesManager.getRegistration(economyClass)
            if (rsp == null) {
                return false
            }
            
            // Получаем provider через рефлексию
            val providerMethod = rsp.javaClass.getMethod("getProvider")
            economy = providerMethod.invoke(rsp)
            return economy != null
        } catch (e: ClassNotFoundException) {
            return false
        } catch (e: Exception) {
            plugin.logger.warning("Ошибка при настройке Vault Economy: ${e.message}")
            return false
        }
    }
    
    /**
     * Получить баланс игрока
     */
    fun getBalance(player: OfflinePlayer): Double {
        if (!economyEnabled || economy == null) {
            return 0.0
        }
        
        return try {
            val method = economy!!.javaClass.getMethod("getBalance", OfflinePlayer::class.java)
            (method.invoke(economy, player) as? Double) ?: 0.0
        } catch (e: Exception) {
            plugin.logger.warning("Ошибка при получении баланса игрока ${player.name}: ${e.message}")
            0.0
        }
    }
    
    /**
     * Снять деньги с игрока
     */
    fun withdrawPlayer(player: OfflinePlayer, amount: Double): Boolean {
        if (!economyEnabled || economy == null) {
            return false
        }
        
        try {
            // Проверяем баланс перед списанием
            val balance = getBalance(player)
            if (balance < amount) {
                return false
            }
            
            val method = economy!!.javaClass.getMethod("withdrawPlayer", OfflinePlayer::class.java, Double::class.java)
            val response = method.invoke(economy, player, amount)
            
            // Проверяем успешность транзакции
            val successMethod = response?.javaClass?.getMethod("transactionSuccess")
            return (successMethod?.invoke(response) as? Boolean) ?: false
        } catch (e: Exception) {
            plugin.logger.warning("Ошибка при снятии денег у игрока ${player.name}: ${e.message}")
            return false
        }
    }
    
    /**
     * Выдать деньги игроку
     */
    fun depositPlayer(player: OfflinePlayer, amount: Double): Boolean {
        if (!economyEnabled || economy == null) {
            return false
        }
        
        return try {
            val method = economy!!.javaClass.getMethod("depositPlayer", OfflinePlayer::class.java, Double::class.java)
            val response = method.invoke(economy, player, amount)
            
            // Проверяем успешность транзакции
            val successMethod = response?.javaClass?.getMethod("transactionSuccess")
            (successMethod?.invoke(response) as? Boolean) ?: false
        } catch (e: Exception) {
            plugin.logger.warning("Ошибка при выдаче денег игроку ${player.name}: ${e.message}")
            false
        }
    }
    
    /**
     * Проверить, достаточно ли денег у игрока
     */
    fun hasEnough(player: OfflinePlayer, amount: Double): Boolean {
        if (!economyEnabled || economy == null) {
            return false
        }
        
        return try {
            val method = economy!!.javaClass.getMethod("has", OfflinePlayer::class.java, Double::class.java)
            (method.invoke(economy, player, amount) as? Boolean) ?: false
        } catch (e: Exception) {
            plugin.logger.warning("Ошибка при проверке баланса игрока ${player.name}: ${e.message}")
            false
        }
    }
    
    /**
     * Форматировать сумму денег
     */
    fun format(amount: Double): String {
        if (!economyEnabled || economy == null) {
            return "${amount.toInt()} тенге"
        }
        
        return try {
            val method = economy!!.javaClass.getMethod("format", Double::class.java)
            (method.invoke(economy, amount) as? String) ?: "${amount.toInt()} тенге"
        } catch (e: Exception) {
            "${amount.toInt()} тенге"
        }
    }
    
    /**
     * Получить название валюты
     */
    fun currencyNameSingular(): String {
        if (!economyEnabled || economy == null) {
            return "тенге"
        }
        
        return try {
            val method = economy!!.javaClass.getMethod("currencyNameSingular")
            (method.invoke(economy) as? String) ?: "тенге"
        } catch (e: Exception) {
            "тенге"
        }
    }
    
    /**
     * Получить название валюты (множественное число)
     */
    fun currencyNamePlural(): String {
        if (!economyEnabled || economy == null) {
            return "тенге"
        }
        
        return try {
            val method = economy!!.javaClass.getMethod("currencyNamePlural")
            (method.invoke(economy) as? String) ?: "тенге"
        } catch (e: Exception) {
            "тенге"
        }
    }
    
    fun isEnabled(): Boolean = economyEnabled
}
