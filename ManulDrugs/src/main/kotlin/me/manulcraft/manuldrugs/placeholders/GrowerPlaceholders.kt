package me.manulcraft.manuldrugs.placeholders

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.Bukkit

/**
 * Менеджер для регистрации PlaceholderAPI расширения
 */
class GrowerPlaceholders(private val plugin: ManulDrugsPlugin) {
    
    fun register(): Boolean {
        return try {
            // Проверяем наличие PlaceholderAPI
            val placeholderApiPlugin = Bukkit.getPluginManager().getPlugin("PlaceholderAPI")
            if (placeholderApiPlugin == null || !placeholderApiPlugin.isEnabled) {
                plugin.logger.info("PlaceholderAPI не найден или не включен")
                return false
            }
            
            plugin.logger.info("Попытка зарегистрировать PlaceholderAPI расширение...")
            
            // Создаем обработчик плейсхолдеров
            val handler = GrowerPlaceholderHandler(plugin)
            
            // Создаем экземпляр Java-класса расширения
            val expansionClass = Class.forName("me.manulcraft.manuldrugs.placeholders.GrowerPlaceholderExpansion")
            val constructor = expansionClass.getConstructor(ManulDrugsPlugin::class.java, GrowerPlaceholderHandler::class.java)
            val expansion = constructor.newInstance(plugin, handler)
            
            plugin.logger.info("Экземпляр расширения создан")
            
            // Регистрируем расширение
            val registerMethod = expansionClass.getMethod("register")
            val result = registerMethod.invoke(expansion) as? Boolean ?: false
            
            if (result) {
                plugin.logger.info("PlaceholderAPI расширение 'manuldrugs' успешно зарегистрировано!")
                true
            } else {
                plugin.logger.warning("PlaceholderAPI расширение не было зарегистрировано (register вернул false)")
                false
            }
        } catch (e: ClassNotFoundException) {
            plugin.logger.warning("Классы PlaceholderAPI не найдены (PlaceholderAPI не установлен): ${e.message}")
            return false
        } catch (e: Exception) {
            plugin.logger.severe("Ошибка при регистрации PlaceholderAPI расширения: ${e.message}")
            e.printStackTrace()
            return false
        }
    }
}
