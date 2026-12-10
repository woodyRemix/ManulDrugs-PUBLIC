package me.manulcraft.manuldrugs.v2.machines

import org.bukkit.Location
import org.bukkit.Sound
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.util.logging.Logger

/**
 * Manages machine sound effects
 */
class MachineSounds private constructor() {
    
    data class SoundConfig(
        val enabled: Boolean,
        val sound: Sound,
        val pitch: Float,
        val volume: Float,
        val interval: Double // Only for idle/work sounds
    )
    
    data class MachineSound(
        val idle: SoundConfig?,
        val work: SoundConfig?,
        val done: SoundConfig?
    )
    
    private val machineSounds = mutableMapOf<String, MachineSound>()
    private var plugin: JavaPlugin? = null
    private var logger: Logger? = null
    
    companion object {
        /**
         * Load machine sounds from configuration
         */
        fun load(plugin: JavaPlugin, logger: Logger): MachineSounds {
            val sounds = MachineSounds()
            sounds.plugin = plugin
            sounds.logger = logger
            sounds.loadFromFile()
            return sounds
        }
    }
    
    /**
     * Reload machine sounds from configuration file
     */
    fun reload() {
        machineSounds.clear()
        loadFromFile()
    }
    
    /**
     * Load sounds from configuration file
     */
    private fun loadFromFile() {
        val plugin = this.plugin ?: return
        val logger = this.logger ?: return
        
        val file = File(plugin.dataFolder, "data/machine-sounds.yml")
        if (!file.exists()) {
            plugin.saveResource("data/machine-sounds.yml", false)
        }
        
        if (!file.exists()) {
            logger.warning("[MachineSounds] machine-sounds.yml not found!")
            return
        }
        
        val config = YamlConfiguration.loadConfiguration(file)
        
        for (machineId in config.getKeys(false)) {
            val machineSection = config.getConfigurationSection(machineId) ?: continue
            val soundsSection = machineSection.getConfigurationSection("sounds") ?: continue
            
            val idleSound = loadSoundConfig(soundsSection.getConfigurationSection("idle"), logger, machineId, "idle")
            val workSound = loadSoundConfig(soundsSection.getConfigurationSection("work"), logger, machineId, "work")
            val doneSound = loadSoundConfig(soundsSection.getConfigurationSection("done"), logger, machineId, "done")
            
            if (idleSound != null || workSound != null || doneSound != null) {
                machineSounds[machineId] = MachineSound(idleSound, workSound, doneSound)
                logger.info("[MachineSounds] Loaded sounds for: $machineId")
            }
        }
    }
    
    /**
     * Load sound configuration from section
     */
    private fun loadSoundConfig(section: ConfigurationSection?, logger: Logger, machineId: String, type: String): SoundConfig? {
        if (section == null) return null
        
        val enabled = section.getBoolean("enabled", true)
        val soundName = section.getString("sound") ?: run {
            logger.warning("[MachineSounds] Missing sound for $machineId.$type")
            return null
        }
        
        return try {
            val sound = Sound.valueOf(soundName.uppercase())
            val pitch = section.getDouble("pitch", 1.0).toFloat()
            val volume = section.getDouble("volume", 1.0).toFloat()
            val interval = section.getDouble("interval", 1.0)
            
            SoundConfig(enabled, sound, pitch, volume, interval)
        } catch (e: IllegalArgumentException) {
            logger.warning("[MachineSounds] Invalid sound '$soundName' for $machineId.$type")
            null
        }
    }
    
    /**
     * Get machine sound configuration
     */
    fun get(machineId: String): MachineSound? {
        return machineSounds[machineId]
    }
    
    /**
     * Play idle sound at location
     */
    fun playIdle(machineId: String, location: Location) {
        val sound = machineSounds[machineId]
        if (sound?.idle != null && sound.idle.enabled) {
            location.world?.playSound(location, sound.idle.sound, sound.idle.volume, sound.idle.pitch)
        }
    }
    
    /**
     * Play work sound at location
     */
    fun playWork(machineId: String, location: Location) {
        val sound = machineSounds[machineId]
        if (sound?.work != null && sound.work.enabled) {
            location.world?.playSound(location, sound.work.sound, sound.work.volume, sound.work.pitch)
        }
    }
    
    /**
     * Play done sound at location
     */
    fun playDone(machineId: String, location: Location) {
        val sound = machineSounds[machineId]
        if (sound?.done != null && sound.done.enabled) {
            location.world?.playSound(location, sound.done.sound, sound.done.volume, sound.done.pitch)
        }
    }
    
    /**
     * Get idle sound interval in seconds
     */
    fun getIdleInterval(machineId: String): Double {
        val sound = machineSounds[machineId]
        return sound?.idle?.interval ?: 3.0 // Default 3 seconds
    }
    
    /**
     * Get work sound interval in seconds
     */
    fun getWorkInterval(machineId: String): Double {
        val sound = machineSounds[machineId]
        return sound?.work?.interval ?: 1.0 // Default 1 second
    }
}

