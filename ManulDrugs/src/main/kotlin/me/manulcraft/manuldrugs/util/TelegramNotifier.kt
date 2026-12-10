package me.manulcraft.manuldrugs.util

import org.bukkit.Bukkit
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Утилита для отправки уведомлений в Telegram
 */
class TelegramNotifier(
    private val botToken: String,
    private val chatId: String
) {
    companion object {
        private const val API_URL = "https://api.telegram.org/bot%s/sendMessage"
        private const val MAX_MESSAGE_LENGTH = 4096
    }

    /**
     * Отправляет сообщение в Telegram
     * @param message Текст сообщения
     * @return true если сообщение успешно отправлено, false в противном случае
     */
    fun sendMessage(message: String): Boolean {
        if (botToken.isEmpty() || chatId.isEmpty()) {
            return false
        }

        // Обрезаем сообщение если оно слишком длинное
        val truncatedMessage = if (message.length > MAX_MESSAGE_LENGTH) {
            message.take(MAX_MESSAGE_LENGTH - 100) + "\n\n... (сообщение обрезано)"
        } else {
            message
        }

        return try {
            val urlString = String.format(API_URL, botToken)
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
            
            val responseCode = connection.responseCode
            if (responseCode == 200) {
                true
            } else {
                // Читаем ошибку для отладки (но не логируем, чтобы избежать бесконечного цикла)
                val errorStream = connection.errorStream
                if (errorStream != null) {
                    BufferedReader(InputStreamReader(errorStream)).use { reader ->
                        reader.readText()
                    }
                }
                false
            }
        } catch (e: Exception) {
            // Не логируем ошибку, чтобы избежать бесконечного цикла
            false
        }
    }

    /**
     * Форматирует лог-сообщение для Telegram
     */
    fun formatLogMessage(level: String, message: String, loggerName: String = "ManulDrugs"): String {
        return buildString {
            append("<b>")
            append(if (level == "ERROR") "🔴 ERROR" else "⚠️ WARN")
            append("</b>\n")
            append("<code>$loggerName</code>\n\n")
            append("<pre>")
            append(escapeHtml(message))
            append("</pre>")
        }
    }

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#039;")
    }
}

