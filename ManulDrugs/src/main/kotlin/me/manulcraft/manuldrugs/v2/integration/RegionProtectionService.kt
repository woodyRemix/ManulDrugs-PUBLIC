package me.manulcraft.manuldrugs.v2.integration

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.v2.crops.WorldGuardHook
import org.bukkit.Location
import org.bukkit.entity.Player
import java.util.logging.Level

/**
 * Service for handling region protection integration (WorldGuard).
 * Centralizes permission checks for placing, breaking, and interacting with machines.
 */
class RegionProtectionService(private val plugin: ManulDrugsPlugin) {

    private var worldGuardHook: WorldGuardHook? = null
    private val debug: Boolean
        get() = plugin.config.getBoolean("plugin.debug", false)

    init {
        initializeHook()
    }

    private fun initializeHook() {
        try {
            // WorldGuardHook is initialized in ManulDrugsPlugin.initializeCropSystem
            // But we can also create our own valid instance or reflectively get the one from plugin
            // For stability, let's try to get the existing one from plugin first via reflection (if it was private)
            // or just instantiate a new one since it's just a wrapper.
            // Looking at ManulDrugsPlugin, worldGuardHook is private var.
            // But we can just create a new instance, it's cheap.
            worldGuardHook = WorldGuardHook(plugin)
            log("RegionProtectionService: Initialized WorldGuardHook.")
        } catch (e: Exception) {
            plugin.logger.log(Level.WARNING, "RegionProtectionService: Failed to initialize WorldGuardHook", e)
        }
    }

    /**
     * Checks if a player can place a machine at the given location.
     */
    fun canPlaceMachine(player: Player, location: Location): Boolean {
        if (worldGuardHook == null) {
            log("canPlaceMachine: WorldGuardHook is null, allowing by default.")
            return true
        }

        // Check if location is in a region
        val inRegion = worldGuardHook!!.isInRegion(location)
        log("canPlaceMachine: Player ${player.name} at ${fmt(location)}. In Region: $inRegion")

        // If strict mode is requested ("mechanisms cannot be placed in other's regions"),
        // we essentially defer to WorldGuard's 'BUILD' flag check.
        val canBuild = worldGuardHook!!.canBuild(player, location)
        
        log("canPlaceMachine: WorldGuard canBuild result: $canBuild")

        if (!canBuild) {
            log("canPlaceMachine: BLOCKED. Player ${player.name} tried to place mechanism at ${fmt(location)} but WG denied build.")
            return false
        }

        return true
    }

    /**
     * Checks if a player can break a machine at the given location.
     */
    fun canBreakMachine(player: Player, location: Location): Boolean {
        if (worldGuardHook == null) {
            return true
        }

        // Проверяем, есть ли регионы в этой локации
        val inRegion = worldGuardHook!!.isInRegion(location)
        
        // Если регионов нет - разрешаем
        if (!inRegion) {
            return true
        }
        
        // Проверяем права через WorldGuard
        val canBuild = worldGuardHook!!.canBuild(player, location)

        if (!canBuild) {
            return false
        }

        return true
    }

    /**
     * Checks if a player can interact with a machine (Right Click).
     */
    fun canInteractMachine(player: Player, location: Location): Boolean {
        if (worldGuardHook == null) {
            log("canInteractMachine: WorldGuardHook is null, allowing by default.")
            return true
        }

        // Проверяем, есть ли регионы в этой локации
        val inRegion = worldGuardHook!!.isInRegion(location)
        log("canInteractMachine: Location is in region: $inRegion")
        
        // Если регионов нет - разрешаем
        if (!inRegion) {
            log("canInteractMachine: No regions at location, allowing interaction")
            return true
        }

        // For interaction (opening GUI), we check the INTERACT flag or USE flag.
        // WorldGuardHook has canInteract which checks INTERACT flag.
        val canInteract = worldGuardHook!!.canInteract(player, location)
        log("canInteractMachine: Player ${player.name} at ${fmt(location)}. WG canInteract: $canInteract")

        if (!canInteract) {
             // Some servers might want to allow looking at machines but not modifying. 
             // But usually restricted regions mean NO interaction.
             log("canInteractMachine: BLOCKED. Player ${player.name} tried to interact with mechanism at ${fmt(location)} but WG denied.")
             return false
        }

        // Additionally, we might want to ensure they can BUILD if the interaction modifies the machine (like putting items in)
        // usage of inventories often requires build access in some configs, but usually INTERACT is enough for GUI access.
        // We will stick to INTERACT flag for now.

        return true
    }

    private fun log(message: String) {
        if (debug) {
            plugin.logger.info("[RegionProtection] $message")
        }
    }

    private fun fmt(loc: Location): String {
        return "${loc.world?.name},${loc.blockX},${loc.blockY},${loc.blockZ}"
    }
}
