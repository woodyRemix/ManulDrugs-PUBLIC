package me.manulcraft.manuldrugs.util

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import org.bukkit.Bukkit
import org.json.simple.JSONArray
import org.json.simple.JSONObject
import org.json.simple.parser.JSONParser
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Обработчик команд из Telegram бота
 */
class TelegramBotListener(
    private val botToken: String,
    private val allowedChatId: String,
    private val plugin: org.bukkit.plugin.Plugin
) {
    companion object {
        private const val GET_UPDATES_URL = "https://api.telegram.org/bot%s/getUpdates"
        private const val SEND_MESSAGE_URL = "https://api.telegram.org/bot%s/sendMessage"
        private const val MAX_MESSAGE_LENGTH = 4096
        private const val POLL_TIMEOUT = 10 // секунды для long polling (меньше для более быстрой реакции)
    }
    
    private var lastUpdateId = 0L
    private var isRunning = false
    
    /**
     * Начинает прослушивание сообщений из Telegram
     */
    fun start() {
        if (isRunning) return
        isRunning = true
        
        // Запускаем задачу для проверки новых сообщений
        // Используем асинхронную задачу, так как long polling может занимать время
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, Runnable {
            if (!isRunning) return@Runnable
            checkForMessages()
        }, 20L, 20L) // Проверяем каждую секунду, но long polling будет ждать до 30 секунд
    }
    
    /**
     * Останавливает прослушивание сообщений
     */
    fun stop() {
        isRunning = false
    }
    
    /**
     * Проверяет наличие новых сообщений через getUpdates API
     */
    private fun checkForMessages() {
        try {
            // Используем long polling для эффективной проверки обновлений
            val urlString = String.format(GET_UPDATES_URL, botToken)
            val url = URL("$urlString?offset=${lastUpdateId + 1}&timeout=$POLL_TIMEOUT")
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 5000 // 5 секунд на подключение
            connection.readTimeout = (POLL_TIMEOUT + 5) * 1000 // timeout + 5 секунд запас
            
            val responseCode = connection.responseCode
            if (responseCode != 200) return
            
            val response = BufferedReader(InputStreamReader(connection.inputStream, "UTF-8")).use { reader ->
                reader.readText()
            }
            
            val parser = JSONParser()
            val json = parser.parse(response) as JSONObject
            val ok = json["ok"] as? Boolean ?: false
            if (!ok) return
            
            val updates = json["result"] as? JSONArray ?: return
            for (update in updates) {
                val updateObj = update as JSONObject
                val updateId = (updateObj["update_id"] as? Long) ?: continue
                lastUpdateId = updateId
                
                val message = updateObj["message"] as? JSONObject ?: continue
                val chat = message["chat"] as? JSONObject ?: continue
                val chatId = (chat["id"] as? Long)?.toString() ?: continue
                
                // Проверяем, что сообщение от разрешенного чата
                if (chatId != allowedChatId) {
                    sendMessage(chatId, "❌ У вас нет доступа к этому боту.")
                    continue
                }
                
                val text = message["text"] as? String ?: continue
                val messageId = (message["message_id"] as? Long) ?: 0L
                
                // Обрабатываем команду
                handleCommand(chatId, text, messageId)
            }
        } catch (e: Exception) {
            // Не логируем, чтобы избежать бесконечного цикла
        }
    }
    
    private val pendingCommands = mutableMapOf<String, TelegramCommandSender>()
    
    /**
     * Обрабатывает команду из Telegram
     */
    private fun handleCommand(chatId: String, command: String, messageId: Long) {
        // Убираем ведущий слэш если есть
        val cmd = command.trim().removePrefix("/")
        
        // Проверяем пустую команду
        if (cmd.isEmpty()) {
            sendMessage(chatId, "❌ Команда не может быть пустой")
            return
        }
        
        // Отправляем подтверждение получения команды
        sendMessage(chatId, "⏳ Выполняю команду: <code>${escapeHtml(cmd)}</code>")
        
        // Выполняем команду в консоли сервера синхронно
        Bukkit.getScheduler().runTask(plugin, Runnable {
            try {
                // Создаем кастомный CommandSender для перехвата вывода
                val commandSender = TelegramCommandSender(chatId)
                pendingCommands[chatId] = commandSender
                Bukkit.dispatchCommand(commandSender, cmd)
                
                // Отправляем результаты через небольшой delay, чтобы команда успела выполниться
                Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                    val sender = pendingCommands.remove(chatId)
                    sender?.sendResults()
                }, 5L)
            } catch (e: Exception) {
                pendingCommands.remove(chatId)
                sendMessage(chatId, "❌ Ошибка при выполнении команды: ${escapeHtml(e.message ?: "unknown error")}")
            }
        })
    }
    
    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#039;")
    }
    
    /**
     * Отправляет сообщение в Telegram
     */
    fun sendMessage(chatId: String, message: String) {
        if (botToken.isEmpty() || chatId.isEmpty()) return
        
        // Обрезаем сообщение если оно слишком длинное
        val truncatedMessage = if (message.length > MAX_MESSAGE_LENGTH) {
            message.take(MAX_MESSAGE_LENGTH - 100) + "\n\n... (сообщение обрезано)"
        } else {
            message
        }
        
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            try {
                val urlString = String.format(SEND_MESSAGE_URL, botToken)
                val url = URL(urlString)
                val connection = url.openConnection() as HttpURLConnection
                
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.doOutput = true
                
                val postData = "chat_id=${URLEncoder.encode(chatId, "UTF-8")}" +
                        "&text=${URLEncoder.encode(truncatedMessage, "UTF-8")}" +
                        "&parse_mode=HTML"
                
                connection.outputStream.use { os ->
                    val input = postData.toByteArray(charset("UTF-8"))
                    os.write(input, 0, input.size)
                }
                
                connection.responseCode // Проверяем ответ
            } catch (e: Exception) {
                // Не логируем ошибку
            }
        })
    }
    
    /**
     * Кастомный CommandSender для перехвата вывода команд
     */
    private inner class TelegramCommandSender(private val chatId: String) : org.bukkit.command.CommandSender {
        private val messages = mutableListOf<String>()
        
        override fun sendMessage(message: String) {
            messages.add(message)
        }
        
        override fun sendMessage(messages: Array<out String>) {
            this.messages.addAll(messages)
        }
        
        override fun sendMessage(sender: java.util.UUID?, message: String) {
            messages.add(message)
        }
        
        override fun sendMessage(sender: java.util.UUID?, vararg messages: String) {
            this.messages.addAll(messages)
        }
        
        override fun getServer() = Bukkit.getServer()
        
        override fun getName() = "TelegramBot"
        
        override fun name(): Component = Component.text("TelegramBot")
        
        override fun spigot() = object : org.bukkit.command.CommandSender.Spigot() {}
        
        override fun isPermissionSet(name: String) = true
        
        override fun isPermissionSet(perm: org.bukkit.permissions.Permission) = true
        
        override fun hasPermission(name: String) = true
        
        override fun hasPermission(perm: org.bukkit.permissions.Permission) = true
        
        override fun addAttachment(
            plugin: org.bukkit.plugin.Plugin,
            name: String,
            value: Boolean
        ): org.bukkit.permissions.PermissionAttachment {
            throw UnsupportedOperationException()
        }
        
        override fun addAttachment(plugin: org.bukkit.plugin.Plugin) = throw UnsupportedOperationException()
        
        override fun addAttachment(
            plugin: org.bukkit.plugin.Plugin,
            name: String,
            value: Boolean,
            ticks: Int
        ) = throw UnsupportedOperationException()
        
        override fun addAttachment(
            plugin: org.bukkit.plugin.Plugin,
            ticks: Int
        ) = throw UnsupportedOperationException()
        
        override fun removeAttachment(attachment: org.bukkit.permissions.PermissionAttachment) {}
        
        override fun recalculatePermissions() {}
        
        override fun getEffectivePermissions() = java.util.Collections.emptySet<org.bukkit.permissions.PermissionAttachmentInfo>()
        
        override fun isOp() = true
        
        override fun setOp(value: Boolean) {}
        
        fun getMessages(): List<String> = messages.toList()
        
        fun sendResults() {
            if (messages.isNotEmpty()) {
                val result = messages.joinToString("\n")
                this@TelegramBotListener.sendMessage(chatId, "<pre>${this@TelegramBotListener.escapeHtml(result)}</pre>")
            } else {
                this@TelegramBotListener.sendMessage(chatId, "✅ Команда выполнена успешно")
            }
        }
    }
}

