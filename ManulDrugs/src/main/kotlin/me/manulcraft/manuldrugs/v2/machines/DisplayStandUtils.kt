package me.manulcraft.manuldrugs.v2.machines

import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack

/**
 * Utility for spawning and finding invisible armor stands used as machine displays.
 */
object DisplayStandUtils {
    fun spawnDisplayStand(loc: Location, display: ItemStack, tag: String): ArmorStand? {
        val world = loc.world ?: return null
        val spawnLoc = loc.clone()
        spawnLoc.pitch = 0f
        // Raise above barrier so clicks are not blocked
        val stand = world.spawnEntity(spawnLoc.add(0.5, 0.8, 0.5), EntityType.ARMOR_STAND) as ArmorStand
        stand.setRotation(loc.yaw + 180f, 0f)
        stand.isInvisible = true
        stand.isMarker = false // Keep hitbox for clicks
        stand.isSmall = true
        stand.setGravity(false)
        stand.setCanPickupItems(false)
        stand.isCustomNameVisible = false
        stand.isSilent = true
        stand.setBasePlate(false)
        stand.setArms(false)
        stand.isInvulnerable = false // Allow breaking with left click
        stand.addEquipmentLock(EquipmentSlot.HAND, ArmorStand.LockType.ADDING_OR_CHANGING)
        stand.addEquipmentLock(EquipmentSlot.HEAD, ArmorStand.LockType.ADDING_OR_CHANGING)
        // Only helmet, not in hand (as per Java version)
        stand.equipment.helmet = display
        if (tag.isNotEmpty()) {
            stand.addScoreboardTag(tag)
        }
        return stand
    }

    fun findDisplayStand(loc: Location, tag: String): ArmorStand? {
        val world = loc.world ?: return null
        val nearby = world.getNearbyEntities(loc.clone().add(0.5, 0.5, 0.5), 0.6, 1.0, 0.6)
        for (e in nearby) {
            if (e !is ArmorStand) continue
            if (tag.isNotEmpty() && !e.scoreboardTags.contains(tag)) continue
            if (e.isDead) continue
            return e
        }
        return null
    }

    fun removeDisplayStand(loc: Location, tag: String) {
        val stand = findDisplayStand(loc, tag) ?: return
        // Очищаем предметы перед удалением, чтобы они не выпали
        stand.equipment.helmet = null
        stand.remove()
    }
    
    /**
     * Удалить все манекены с указанным тегом в радиусе от локации
     */
    fun removeAllDisplayStands(loc: Location, tag: String) {
        val world = loc.world ?: return
        val nearby = world.getNearbyEntities(loc.clone().add(0.5, 0.5, 0.5), 0.6, 1.0, 0.6)
        for (e in nearby) {
            if (e !is ArmorStand) continue
            if (tag.isNotEmpty() && !e.scoreboardTags.contains(tag)) continue
            if (e.isDead) continue
            // Очищаем предметы перед удалением, чтобы они не выпали
            e.equipment.helmet = null
            e.remove()
        }
    }

    fun barrierBlock(): ItemStack = ItemStack(Material.BARRIER)
}

