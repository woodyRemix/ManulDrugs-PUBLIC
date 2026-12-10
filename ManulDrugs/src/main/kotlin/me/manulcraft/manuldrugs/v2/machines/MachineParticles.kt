package me.manulcraft.manuldrugs.v2.machines

import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.util.logging.Logger

/**
 * Manages machine particle effects
 */
class MachineParticles private constructor() {
    
    data class ParticleConfig(
        val enabled: Boolean,
        val particle: Particle,
        val count: Int,
        val x: Double,
        val y: Double,
        val z: Double,
        val offsetX: Double,
        val offsetY: Double,
        val offsetZ: Double,
        val extra: Double,
        val interval: Double // Only for idle/work particles
    )
    
    data class MachineParticle(
        val idle: ParticleConfig?,
        val work: ParticleConfig?,
        val done: ParticleConfig?
    )
    
    private val machineParticles = mutableMapOf<String, MachineParticle>()
    private var plugin: JavaPlugin? = null
    private var logger: Logger? = null
    
    companion object {
        /**
         * Load machine particles from configuration
         */
        fun load(plugin: JavaPlugin, logger: Logger): MachineParticles {
            val particles = MachineParticles()
            particles.plugin = plugin
            particles.logger = logger
            particles.loadFromFile()
            return particles
        }
    }
    
    /**
     * Reload machine particles from configuration file
     */
    fun reload() {
        machineParticles.clear()
        loadFromFile()
    }
    
    /**
     * Load particles from configuration file
     */
    private fun loadFromFile() {
        val plugin = this.plugin ?: return
        val logger = this.logger ?: return
        
        val file = File(plugin.dataFolder, "data/machine-particles.yml")
        if (!file.exists()) {
            plugin.saveResource("data/machine-particles.yml", false)
        }
        
        if (!file.exists()) {
            logger.warning("[MachineParticles] machine-particles.yml not found!")
            return
        }
        
        val config = YamlConfiguration.loadConfiguration(file)
        
        for (machineId in config.getKeys(false)) {
            val machineSection = config.getConfigurationSection(machineId) ?: continue
            val particlesSection = machineSection.getConfigurationSection("particles") ?: continue
            
            val idleParticle = loadParticleConfig(particlesSection.getConfigurationSection("idle"), logger, machineId, "idle")
            val workParticle = loadParticleConfig(particlesSection.getConfigurationSection("work"), logger, machineId, "work")
            val doneParticle = loadParticleConfig(particlesSection.getConfigurationSection("done"), logger, machineId, "done")
            
            if (idleParticle != null || workParticle != null || doneParticle != null) {
                machineParticles[machineId] = MachineParticle(idleParticle, workParticle, doneParticle)
                logger.info("[MachineParticles] Loaded particles for: $machineId")
            }
        }
    }
    
    /**
     * Load particle configuration from section
     */
    private fun loadParticleConfig(section: ConfigurationSection?, logger: Logger, machineId: String, type: String): ParticleConfig? {
        if (section == null) return null
        
        val enabled = section.getBoolean("enabled", true)
        val particleName = section.getString("particle") ?: run {
            logger.warning("[MachineParticles] Missing particle for $machineId.$type")
            return null
        }
        
        return try {
            val particle = Particle.valueOf(particleName.uppercase())
            val count = section.getInt("count", 1)
            val x = section.getDouble("x", 0.0)
            val y = section.getDouble("y", 0.5)
            val z = section.getDouble("z", 0.0)
            val offsetX = section.getDouble("offsetX", 0.0)
            val offsetY = section.getDouble("offsetY", 0.0)
            val offsetZ = section.getDouble("offsetZ", 0.0)
            val extra = section.getDouble("extra", 0.0)
            val interval = section.getDouble("interval", 1.0)
            
            ParticleConfig(enabled, particle, count, x, y, z, offsetX, offsetY, offsetZ, extra, interval)
        } catch (e: IllegalArgumentException) {
            logger.warning("[MachineParticles] Invalid particle '$particleName' for $machineId.$type")
            null
        }
    }
    
    /**
     * Get machine particle configuration
     */
    fun get(machineId: String): MachineParticle? {
        return machineParticles[machineId]
    }
    
    /**
     * Play idle particles at location
     */
    fun playIdle(machineId: String, location: Location) {
        val particle = machineParticles[machineId]
        if (particle?.idle != null && particle.idle.enabled) {
            spawnParticle(particle.idle, location)
        }
    }
    
    /**
     * Play work particles at location
     */
    fun playWork(machineId: String, location: Location) {
        val particle = machineParticles[machineId]
        if (particle?.work != null && particle.work.enabled) {
            spawnParticle(particle.work, location)
        }
    }
    
    /**
     * Play done particles at location
     */
    fun playDone(machineId: String, location: Location) {
        val particle = machineParticles[machineId]
        if (particle?.done != null && particle.done.enabled) {
            spawnParticle(particle.done, location)
        }
    }
    
    /**
     * Spawn particle at location with config
     */
    private fun spawnParticle(config: ParticleConfig, location: Location) {
        val spawnLoc = location.clone().add(config.x, config.y, config.z)
        location.world?.spawnParticle(
            config.particle,
            spawnLoc,
            config.count,
            config.offsetX,
            config.offsetY,
            config.offsetZ,
            config.extra
        )
    }
    
    /**
     * Get idle particle interval in seconds
     */
    fun getIdleInterval(machineId: String): Double {
        val particle = machineParticles[machineId]
        return particle?.idle?.interval ?: 3.0 // Default 3 seconds
    }
    
    /**
     * Get work particle interval in seconds
     */
    fun getWorkInterval(machineId: String): Double {
        val particle = machineParticles[machineId]
        return particle?.work?.interval ?: 1.0 // Default 1 second
    }
}

