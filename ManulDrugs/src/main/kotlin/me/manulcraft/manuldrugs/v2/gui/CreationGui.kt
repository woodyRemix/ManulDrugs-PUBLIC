package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.cartel.CartelManager
import me.manulcraft.manuldrugs.v2.model.DrugSubstanceConfig
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack

/**
 * GUI для просмотра информации о лекарствах и их производстве
 */
class CreationGui(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cartelManager: CartelManager
) : Listener {

    private class Holder : InventoryHolder {
        lateinit var inv: Inventory
        override fun getInventory(): Inventory = inv
    }

    fun open(player: Player) {
        if (plugin.cartel == null) {
            player.sendMessage(Color.cc("&cСистема картеля не инициализирована"))
            return
        }

        val holder = Holder()
        val inv = Bukkit.createInventory(holder, 54, "${ChatColor.DARK_RED}Система создания лекарств")
        holder.inv = inv

        fillBackground(inv)
        renderDrugs(inv, player)
        renderCloseButton(inv)

        player.openInventory(inv)
    }

    private fun fillBackground(inv: Inventory) {
        val pane = ItemStack(Material.GRAY_STAINED_GLASS_PANE)
        val meta = pane.itemMeta
        meta?.setDisplayName(" ")
        pane.itemMeta = meta
        for (i in 0 until inv.size) {
            inv.setItem(i, pane)
        }
    }

    private fun renderDrugs(inv: Inventory, player: Player) {
        val playerData = cartelManager.getPlayerData(player.uniqueId)
        val substances = plugin.drugsConfigV2.substances

        // Группируем лекарства по категориям
        val drugsByCategory = substances.values.groupBy { it.category ?: "Другое" }
        val sortedCategories = drugsByCategory.keys.sorted()

        // Слоты для предметов (первые 45 слотов, исключая последнюю строку)
        val itemSlots = intArrayOf(
            0, 1, 2, 3, 4, 5, 6, 7, 8,
            9, 10, 11, 12, 13, 14, 15, 16, 17,
            18, 19, 20, 21, 22, 23, 24, 25, 26,
            27, 28, 29, 30, 31, 32, 33, 34, 35,
            36, 37, 38, 39, 40, 41, 42, 43, 44
        )

        var slotIndex = 0
        for (category in sortedCategories) {
            val drugs = drugsByCategory[category]?.sortedBy { it.displayName } ?: continue

            for (drug in drugs) {
                if (slotIndex >= itemSlots.size) break
                
                // Пропускаем табак
                if (drug.itemId.lowercase() == "tobacco") {
                    continue
                }

                val license = playerData.licenses.find { it.drugId == drug.itemId }
                // Уровень 0 означает "нет лицензии" или "уровень Дилетант"
                // Если лицензии нет, level = -1, чтобы отличать от уровня 0
                val level = license?.level ?: -1

                val drugItem = createDrugItem(drug, level, plugin, player)
                inv.setItem(itemSlots[slotIndex], drugItem)
                slotIndex++
            }
        }
    }

    private fun createDrugItem(
        drug: DrugSubstanceConfig,
        level: Int,
        plugin: ManulDrugsPlugin,
        player: Player
    ): ItemStack {
        // Пытаемся создать предмет лекарства для отображения
        val item = try {
            items.build(drug.itemId, 1) ?: ItemStack(Material.PAPER)
        } catch (e: Exception) {
            ItemStack(Material.PAPER)
        }

        val meta = item.itemMeta ?: return item
        val lore = mutableListOf<String>()

        // Название лекарства
        meta.setDisplayName("${ChatColor.GOLD}${ChatColor.BOLD}${drug.displayName}")

        // Уровень и ранг
        val levelText = if (level >= 0) {
            val rankName = cartelManager.getBrewerRankName(drug.itemId, level)
            "${ChatColor.GREEN}Уровень $level - $rankName"
        } else {
            "${ChatColor.RED}Нет лицензии"
        }
        lore.add("${ChatColor.GRAY}Ранг: $levelText")

        // Качество (отдельно от чистоты)
        val qualityText = when (level) {
            -1 -> "${ChatColor.RED}Нет доступа"
            0 -> "${ChatColor.GRAY}Низкое"
            1 -> "${ChatColor.GRAY}Стандартное"
            2 -> "${ChatColor.GRAY}Высокое"
            3 -> "${ChatColor.GRAY}Легендарное"
            else -> "${ChatColor.GRAY}Легендарное"
        }
        lore.add("${ChatColor.GRAY}Качество: $qualityText")
        
        // Диапазон чистоты
        val purityRange = when (level) {
            -1 -> "${ChatColor.RED}Нет доступа"
            0 -> "${ChatColor.GRAY}15-50%"
            1 -> "${ChatColor.GRAY}50-80%"
            2 -> "${ChatColor.GRAY}80-90%"
            3 -> "${ChatColor.GRAY}90-99.9%"
            else -> "${ChatColor.GRAY}90-99.9%"
        }
        lore.add("${ChatColor.GRAY}Чистота: $purityRange")

        // Разрешение
        val permissionText = if (level >= 0) {
            "${ChatColor.GREEN}✓ Разрешено"
        } else {
            "${ChatColor.RED}✗ Запрещено"
        }
        lore.add("${ChatColor.GRAY}Разрешение: $permissionText")

        // Цена лицензии (если нет доступа)
        if (level == -1) {
            val licensePrice = plugin.config.getDouble("cartel.licensePrice", 100.0)
            lore.add("")
            lore.add("${ChatColor.GRAY}Цена лицензии: ${ChatColor.YELLOW}${licensePrice.toInt()} тенге")
        }

        lore.add("")
        lore.add("${ChatColor.DARK_GRAY}Используйте ${ChatColor.YELLOW}/md cartel license${ChatColor.DARK_GRAY} для покупки лицензий")

        meta.lore = lore.map { Color.cc(it) }
        item.itemMeta = meta

        return item
    }

    private fun renderCloseButton(inv: Inventory) {
        val close = ItemStack(Material.BARRIER)
        val meta = close.itemMeta
        meta?.setDisplayName("${ChatColor.RED}Закрыть")
        close.itemMeta = meta
        inv.setItem(49, close)
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onInventoryClick(event: InventoryClickEvent) {
        if (event.whoClicked !is Player) return
        val player = event.whoClicked as Player

        val holder = event.inventory.holder as? Holder ?: return
        if (holder.inv != event.inventory) return

        event.isCancelled = true

        val slot = event.slot

        // Кнопка закрытия
        if (slot == 49) {
            player.closeInventory()
            return
        }

        // Предметы лекарств - просто информационные, ничего не делаем при клике
    }
}

