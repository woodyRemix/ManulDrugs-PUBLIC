package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import java.util.concurrent.ConcurrentHashMap

/**
 * Обработчик механики химического костюма
 * Полностью переделанная логика проверки химзащиты
 */
class ChemicalSuitListener(
    private val plugin: ManulDrugsPlugin
) : Listener {
    
    companion object {
        private const val RADIUS = 10.0
        private const val EFFECT_DURATION_TICKS = 600 // 30 секунд

        private val DEBUFF_EFFECTS: List<Pair<PotionEffectType, Int>> = listOf(
            PotionEffectType.NAUSEA to 0,
            PotionEffectType.BLINDNESS to 0,
            PotionEffectType.WITHER to 1
        )
    }

    // Track players currently in hazard zones
    private val playersInHazardZone = ConcurrentHashMap<String, Boolean>()
    // Кэш для машин по чанкам - обновляется реже
    // Ключ: "world;chunkX;chunkZ", Значение: список локаций машин в этом чанке
    private val machinesCacheByChunk = ConcurrentHashMap<String, MutableList<Location>>()
    // Кэш всех машин для быстрого поиска
    private val allMachinesCache = ConcurrentHashMap<Location, Boolean>() // Location -> isWorking
    private var cacheUpdateTick = 0L

    init {
        // Start repeating task to check player proximity every 5 seconds
        startHazardZoneTask()
    }

    private fun startHazardZoneTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            // Обновляем кэш машин каждые 5 секунд
            val currentTick = Bukkit.getServer().currentTick.toLong()
            if (currentTick - cacheUpdateTick > 100) { // 5 секунд
                updateMachinesCache()
                cacheUpdateTick = currentTick
            }
            checkAllPlayers()
        }, 100L, 100L) // Every 100 ticks = 5 seconds
    }
    
    private fun updateMachinesCache() {
        // Собираем все машины из всех менеджеров плагина через рефлексию
        // Это медленно, но выполняется только раз в 5 секунд
        val newMachinesCache = ConcurrentHashMap<Location, Boolean>()
        val newChunkCache = ConcurrentHashMap<String, MutableList<Location>>()
        
        // Собираем машины из всех менеджеров
        val managers = listOf(
            "drugCauldronManager" to "cauldrons",
            "labFurnaceManager" to "furnaces",
            "laboratoryManager" to "labs",
            "crystalSynthesizerManager" to "synths",
            "mixingStationManager" to "stations",
            "dryerManager" to "dryers",
            "growboxManager" to "growboxes",
            "dryingTableManager" to "tables"
        )
        
        for ((managerName, fieldName) in managers) {
            try {
                val managerField = plugin.javaClass.getDeclaredField(managerName)
                managerField.isAccessible = true
                val manager = managerField.get(plugin) ?: continue
                
                val field = manager.javaClass.getDeclaredField(fieldName)
                field.isAccessible = true
                val machines = field.get(manager) as? Map<*, *> ?: continue
                
                for ((loc, _) in machines) {
                    if (loc is Location) {
                        val normalized = loc.clone().apply {
                            yaw = 0f
                            pitch = 0f
                        }
                        val isWorking = plugin.isMachineWorking(normalized)
                        newMachinesCache[normalized] = isWorking
                        
                        // Добавляем в кэш по чанкам
                        val chunkKey = "${normalized.world?.name ?: "world"};${normalized.blockX shr 4};${normalized.blockZ shr 4}"
                        newChunkCache.getOrPut(chunkKey) { mutableListOf() }.add(normalized)
                    }
                }
            } catch (e: Exception) {
                // Игнорируем ошибки рефлексии
            }
        }
        
        // Обновляем кэши
        allMachinesCache.clear()
        allMachinesCache.putAll(newMachinesCache)
        machinesCacheByChunk.clear()
        machinesCacheByChunk.putAll(newChunkCache)
    }

    private fun checkAllPlayers() {
        for (player in Bukkit.getOnlinePlayers()) {
            // Проверяем только в overworld (NORMAL мире)
            val world = player.world
            if (world.environment != World.Environment.NORMAL) {
                // Если игрок не в overworld, убираем его из списка и удаляем эффекты
                val playerName = player.name
                if (playersInHazardZone.getOrDefault(playerName, false)) {
                    playersInHazardZone[playerName] = false
                    removeDebuffs(player)
                }
                continue
            }
            
            val playerName = player.name
            val isInHazardZone = checkNearbyHazardousMachines(player)
            val wasInHazardZone = playersInHazardZone.getOrDefault(playerName, false)

            if (isInHazardZone) {
                // Player is in hazard zone
                if (!wasInHazardZone) {
                    // Just entered
                    playersInHazardZone[playerName] = true
                }
                // Apply or remove effects based on suit status
                updatePlayerEffects(player)
            } else {
                // Player is not in hazard zone
                if (wasInHazardZone) {
                    // Just left
                    playersInHazardZone[playerName] = false
                    removeDebuffs(player)
                }
            }
        }
    }

    private fun updatePlayerEffects(player: Player) {
        val hasChemicalSuit = checkChemicalSuit(player)
        if (hasChemicalSuit) {
            // Player has full chemical suit - remove effects
            removeDebuffs(player)
        } else {
            // Player doesn't have full chemical suit - apply effects
            applyDebuffs(player)
        }
    }
    
    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        playersInHazardZone.remove(event.player.name)
        removeDebuffs(event.player)
    }

    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        val player = event.whoClicked as? Player ?: return

        // Check if armor slots were modified
        val slot = event.rawSlot
        if (slot in 5..8) { // Armor slots (helmet=5, chestplate=6, leggings=7, boots=8)
            // Schedule a check for next tick to ensure inventory is updated
            Bukkit.getScheduler().runTask(plugin, Runnable {
                if (playersInHazardZone.getOrDefault(player.name, false)) {
                    updatePlayerEffects(player)
                }
            })
        }
    }

    @EventHandler
    fun onInventoryDrag(event: InventoryDragEvent) {
        val player = event.whoClicked as? Player ?: return

        // Check if any armor slots were modified
        val armorSlots = setOf(5, 6, 7, 8) // Armor slots
        if (event.rawSlots.any { it in armorSlots }) {
            // Schedule a check for next tick to ensure inventory is updated
            Bukkit.getScheduler().runTask(plugin, Runnable {
                if (playersInHazardZone.getOrDefault(player.name, false)) {
                    updatePlayerEffects(player)
                }
            })
        }
    }

    private fun checkNearbyHazardousMachines(player: Player): Boolean {
        val location = player.location
        val world = location.world ?: return false
        
        // Проверяем только в overworld (NORMAL мире)
        if (world.environment != World.Environment.NORMAL) {
            return false
        }

        // КРИТИЧЕСКАЯ ОПТИМИЗАЦИЯ: используем кэш машин вместо сканирования блоков!
        // Проверяем только известные машины из кэша
        
        val playerX = location.blockX
        val playerY = location.blockY
        val playerZ = location.blockZ
        val radiusSquared = RADIUS * RADIUS
        val worldName = world.name
        
        // Проверяем только ближайшие чанки
        val chunkX = playerX shr 4
        val chunkZ = playerZ shr 4
        val radiusChunks = 1 // Проверяем только соседние чанки
        
        for (cx in (chunkX - radiusChunks)..(chunkX + radiusChunks)) {
            for (cz in (chunkZ - radiusChunks)..(chunkZ + radiusChunks)) {
                val chunkKey = "$worldName;$cx;$cz"
                val machinesInChunk = machinesCacheByChunk[chunkKey] ?: continue
                
                // Проверяем только машины из кэша в этом чанке
                for (machineLoc in machinesInChunk) {
                    val dx = (machineLoc.blockX - playerX).toDouble()
                    val dy = (machineLoc.blockY - playerY).toDouble()
                    val dz = (machineLoc.blockZ - playerZ).toDouble()
                    val distSq = dx * dx + dy * dy + dz * dz
                    
                    if (distSq > radiusSquared) continue
                    
                    // Проверяем, работает ли машина (из кэша)
                    val isWorking = allMachinesCache[machineLoc] ?: false
                    if (isWorking) {
                        return true
                    }
                }
            }
        }
        return false
    }
    
    private fun isHazardousMachine(location: Location): Boolean {
        // Проверяем только кастомные машины плагина
        val normalized = location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        return plugin.isMachineLocation(normalized)
    }
    
    /**
     * Проверяет, полностью ли одет игрок в химкостюм
     * Два варианта:
     * 1. Тыква (CARVED_PUMPKIN) + кожаная броня (LEATHER_CHESTPLATE, LEATHER_LEGGINGS, LEATHER_BOOTS)
     * 2. Полный hazmat набор (hazmat_helmet, hazmat_chestplate, hazmat_leggings, hazmat_boots)
     */
    private fun checkChemicalSuit(player: Player): Boolean {
        val inv = player.inventory
        val helmet = inv.helmet
        val chestplate = inv.chestplate
        val leggings = inv.leggings
        val boots = inv.boots
        
        // Вариант 1: Проверка полного hazmat набора
        val hasHazmatHelmet = isHazmatItem(helmet, "hazmat_helmet")
        val hasHazmatChestplate = isHazmatItem(chestplate, "hazmat_chestplate")
        val hasHazmatLeggings = isHazmatItem(leggings, "hazmat_leggings")
        val hasHazmatBoots = isHazmatItem(boots, "hazmat_boots")
        
        if (hasHazmatHelmet && hasHazmatChestplate && hasHazmatLeggings && hasHazmatBoots) {
            return true
        }
        
        // Вариант 2: Проверка тыквы + кожаной брони
        val hasPumpkinHelmet = helmet?.type == Material.CARVED_PUMPKIN
        val hasLeatherChestplate = chestplate?.type == Material.LEATHER_CHESTPLATE
        val hasLeatherLeggings = leggings?.type == Material.LEATHER_LEGGINGS
        val hasLeatherBoots = boots?.type == Material.LEATHER_BOOTS
        
        if (hasPumpkinHelmet && hasLeatherChestplate && hasLeatherLeggings && hasLeatherBoots) {
            return true
        }
        
        return false
    }
    
    /**
     * Проверяет, является ли предмет hazmat элементом с указанным ID
     */
    private fun isHazmatItem(item: org.bukkit.inventory.ItemStack?, expectedId: String): Boolean {
        if (item == null) return false
        val itemId = plugin.items.readId(item) ?: return false
        return itemId.lowercase() == expectedId.lowercase()
    }

    private fun applyDebuffs(player: Player) {
        DEBUFF_EFFECTS.forEach { (effectType, amplifier) ->
            val effect = PotionEffect(effectType, EFFECT_DURATION_TICKS, amplifier, false, false, false)
            player.addPotionEffect(effect)
        }
    }

    private fun removeDebuffs(player: Player) {
        DEBUFF_EFFECTS.forEach { (effectType, _) ->
            player.removePotionEffect(effectType)
        }
    }
}
