package me.manulcraft.manuldrugs.util

import org.bukkit.Bukkit
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Level

/**
 * Кастомный Handler для перехвата WARN и ERROR логов и отправки их в Telegram
 */
class TelegramLogHandler(
    private val telegramNotifier: TelegramNotifier?,
    private val pluginName: String
) : Handler() {

    override fun publish(record: LogRecord?) {
        if (record == null || telegramNotifier == null) return
        
        // Проверяем уровень лога (WARNING или SEVERE)
        val level = record.level
        if (level != Level.WARNING && level != Level.SEVERE) {
            return
        }

        // Проверяем, что лог от нашего плагина
        // В Bukkit плагинах logger обычно имеет имя вида "net.minecraft.server.v1_XX_RX.PluginClass" или просто имя плагина
        val loggerName = record.loggerName
        // Если handler добавлен к logger'у плагина, то все логи будут от плагина, но на всякий случай проверяем
        if (!loggerName.contains("ManulDrugs", ignoreCase = true) && 
            !loggerName.contains(pluginName, ignoreCase = true)) {
            return
        }

        // Формируем сообщение
        val message = record.message
        val throwable = record.thrown
        
        val fullMessage = buildString {
            append(message)
            if (throwable != null) {
                append("\n\n")
                append("Exception: ${throwable.javaClass.simpleName}")
                append("\n")
                append(throwable.message ?: "")
                
                // Добавляем первые строки стека вызовов (максимум 10)
                val stackTrace = throwable.stackTrace
                if (stackTrace.isNotEmpty()) {
                    append("\n\nStack trace:\n")
                    stackTrace.take(10).forEach { element ->
                        append("  at ${element.className}.${element.methodName}(${element.fileName}:${element.lineNumber})\n")
                    }
                    if (stackTrace.size > 10) {
                        append("  ... and ${stackTrace.size - 10} more")
                    }
                }
            }
        }

        val levelString = if (level == Level.SEVERE) "ERROR" else "WARN"
        val formattedMessage = telegramNotifier.formatLogMessage(levelString, fullMessage, loggerName)

        // Отправляем в Telegram асинхронно, чтобы не блокировать основной поток
        val plugin = Bukkit.getPluginManager().getPlugin(pluginName)
        if (plugin != null && plugin.isEnabled) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
                telegramNotifier.sendMessage(formattedMessage)
            })
        }
    }

    override fun flush() {
        // Не требуется
    }

    override fun close() {
        // Не требуется
    }
}

