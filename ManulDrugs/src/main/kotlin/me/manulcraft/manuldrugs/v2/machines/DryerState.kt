package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Location
import org.bukkit.inventory.ItemStack
import java.util.*

class DryerState(
    val location: Location
) {
    val inv: Array<ItemStack?> = arrayOfNulls(54) // Double chest size
    var standId: UUID? = null
    var dropped: Boolean = false // prevents double drops on concurrent break events
    
    // Tracking drying for each slot
    val dryingSlots = HashMap<Int, DryingData>()
    
    // Sound timing
    val lastSoundTime = HashMap<String, Long>()
    
    class DryingData(
        val dryType: String,
        val dryTimeSeconds: Int,
        val inputItem: String,
        val outputItem: String,
        val qualityUpgrade: Boolean
    ) {
        var startedTime: Long = 0 // in milliseconds
        var isDried: Boolean = false
        var originalQuality: Quality = Quality.LQ // Сохраняем оригинальное качество
        
        fun checkDried(): Boolean {
            if (isDried) return true
            val elapsed = System.currentTimeMillis() - startedTime
            val total = dryTimeSeconds * 1000L
            if (elapsed >= total) {
                isDried = true
                return true
            }
            return false
        }
        
        fun getProgress(): Double {
            if (isDried) return 1.0
            val elapsed = System.currentTimeMillis() - startedTime
            val total = dryTimeSeconds * 1000L
            if (total <= 0) return 1.0
            return minOf(1.0, maxOf(0.0, elapsed.toDouble() / total))
        }
    }
}

