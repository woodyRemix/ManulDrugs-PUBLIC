package me.manulcraft.manuldrugs.i18n

import me.manulcraft.manuldrugs.util.Color
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.io.InputStreamReader

class Messages(private val plugin: JavaPlugin) {
    private val file: File = plugin.dataFolder.resolve("messages.yml")
    private var yml: YamlConfiguration = YamlConfiguration()

    fun reload() {
        if (!plugin.dataFolder.exists()) plugin.dataFolder.mkdirs()
        if (!file.exists()) {
            // если в jar есть resources/messages.yml — он скопируется
            plugin.saveResource("messages.yml", false)
        }

        // Merge new defaults into existing file (non-destructive for user edits).
        try {
            plugin.getResource("messages.yml")?.use { stream ->
                val defaults = YamlConfiguration.loadConfiguration(InputStreamReader(stream, Charsets.UTF_8))
                val current = YamlConfiguration.loadConfiguration(file)
                current.setDefaults(defaults)
                current.options().copyDefaults(true)
                current.save(file)
            }
        } catch (_: Throwable) {
            // ignore; best-effort
        }

        yml = YamlConfiguration.loadConfiguration(file)
    }

    fun get(key: String): String {
        val raw = yml.getString(key)
            ?: yml.getString("fallback")?.replace("{key}", key)
            ?: "&c[ManulDrugs] missing message key: &f{key}"

        return Color.cc(raw.replace("{key}", key))
    }

    fun list(key: String): List<String> {
        val raw = yml.getStringList(key)
        return raw.map { Color.cc(it) }
    }
    
    fun getRaw(key: String): String {
        val raw = yml.getString(key)
            ?: yml.getString("fallback")?.replace("{key}", key)
            ?: "[ManulDrugs] missing message key: {key}"
        return Color.cc(raw.replace("{key}", key))
    }
}
