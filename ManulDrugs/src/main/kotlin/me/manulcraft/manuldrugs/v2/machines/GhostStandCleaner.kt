package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.ArmorStand
import org.bukkit.scheduler.BukkitRunnable
import java.util.logging.Level

class GhostStandCleaner(private val plugin: ManulDrugsPlugin) : BukkitRunnable() {
    
    // Интервал проверки в тиках (5 минут = 300 секунд = 6000 тиков)
    private val CHECK_INTERVAL = 6000L

    companion object {
        // Tag -> IsMachineWorking check
        private val MACHINE_TAGS = listOf(
            "mdg_mixing_station_display",
            "mdg_laboratory_display",
            "mdg_labfurnace_display",
            "ManulDrugs_Dryer",
            "mdg_cauldron_display",
            "mdg_crystal_synth_display",
            "mdg_brick_press_display",
            "mdg_drying_table_display",
            "mdg_hashish_press_display",
            "mdg_growbox_display"
        )
    }

    fun start() {
        // Запускаем задачу с задержкой 1 минута и повторением каждые 5 минут
        runTaskTimer(plugin, 1200L, CHECK_INTERVAL)
        plugin.logger.info("Ghost stand cleaner task started (interval: 5m)")
    }

    override fun run() {
        var removedCount = 0
        
        for (world in Bukkit.getWorlds()) {
            // Итерируемся по загруженным энтити, чтобы не грузить чанки
            // В новых версиях API лучше использовать world.entities, но для совместимости оставим так
            for (entity in world.entities) {
                if (entity !is ArmorStand) continue
                
                val tags = entity.scoreboardTags
                // Проверяем, есть ли у стенда один из наших тегов
                val matchingTag = MACHINE_TAGS.find { tags.contains(it) } ?: continue
                
                // Проверяем валидность стенда
                if (isGhostStand(entity, matchingTag)) {
                    // Это призрак - удаляем
                    val loc = entity.location
                    plugin.logger.info("Removing ghost stand '${matchingTag}' at ${loc.world?.name} ${loc.blockX},${loc.blockY},${loc.blockZ}")
                    entity.remove()
                    removedCount++
                }
            }
        }
        
        if (removedCount > 0) {
            plugin.logger.info("[GhostStandCleaner] Removed $removedCount ghost armor stands.")
        }
    }

    private fun isGhostStand(stand: ArmorStand, tag: String): Boolean {
        // Получаем локацию стенда.
        // Обычно стенд стоит внутри блока или по центру (x.5, z.5).
        // Нам нужно получить блок, где ДОЛЖЕН быть механизм.
        val loc = stand.location
        val block = loc.block
        
        // 1. Проверяем, есть ли зарегистрированный механизм на этой локации через API плагина
        // isMachineLocation проверяет internal maps всех менеджеров.
        // Важно: isMachineLocation использует block coordinates.
        if (plugin.isMachineLocation(loc)) {
            // Механизм логически существует в пгине.
            // Теперь проверим, существует ли физический блок (барьер или специфичный блок).
            // Если блока нет (AIR/WATER/etc), то это рассинхрон -> "призрак", но удалять опасно,
            // вдруг игрок просто сломал барьер WorldEdit'ом, а данные остались?
            // Но пользователь жаловался "барьер исчезает".
            // Если барьер исчез, механизм сломан. 
            // Однако, если мы удалим стенд, данные в HashMap останутся, и игрок не сможет поставить новый механизм.
            // Поэтому, если данные ЕСТЬ, мы НЕ должны удалять стенд, иначе будет "фантомный регион".
            // Лучше восстановить барьер? Или оставить как есть?
            
            // Если механизм есть в памяти, считаем стэнд валидным.
            return false
        }
        
        // 2. Если isMachineLocation вернул FALSE, значит в памяти плагина НЕТ механизма на этих координатах.
        // Значит этот стенд - "мусор", оставшийся после некорректного удаления или сбоя.
        // Его можно смело удалять.
        return true
    }
}
