package me.manulcraft.manuldrugs.v2.cartel

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import java.util.Calendar

/**
 * GUI для покупки лицензий
 */
class CartelLicenseGui(
    private val plugin: ManulDrugsPlugin,
    private val cartelManager: CartelManager,
    private val player: Player
) : InventoryHolder {

    private val inventory: Inventory
    private val availableDrugs = listOf(
        "cocaine" to "Кокаин",
        "crack" to "Крэк",
        "heroin" to "Героин",
        "amphetamine" to "Амфетамин",
        "mephedrone" to "Мефедрон",
        "alpha_pvp" to "Альфа-ПВП",
        "methamphetamine" to "Метамфетамин",
        "mdma" to "MDMA",
        "hashish" to "Гашиш"
    )

    companion object {
        private const val SIZE = 54
        private val ITEM_SLOTS = intArrayOf(
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34
        )
    }

    init {
        inventory = Bukkit.createInventory(this, SIZE, "${ChatColor.DARK_RED}Лицензии El Manulo")
        refresh()
    }

    override fun getInventory(): Inventory = inventory

    fun open() {
        player.openInventory(inventory)
    }

    private fun refresh() {
        inventory.clear()
        renderLicenses()
        fillFiller()
    }

    private fun renderLicenses() {
        val data = cartelManager.getPlayerData(player.uniqueId)
        val now = System.currentTimeMillis()
        
        // Создаем маппинг drugId -> license для быстрого поиска
        val licenseMap = data.licenses.associateBy { it.drugId }

        for ((index, drugPair) in availableDrugs.withIndex()) {
            if (index >= ITEM_SLOTS.size) break
            
            val drugId = drugPair.first
            val drugName = drugPair.second
            val license = licenseMap[drugId]
            
            val item: ItemStack
            val meta: ItemMeta
            
            if (license != null) {
                // Лицензия есть
                val isExpired = cartelManager.isLicenseExpired(license)
                
                item = ItemStack(if (isExpired) Material.RED_DYE else Material.GREEN_DYE)
                meta = item.itemMeta ?: continue
                
                if (isExpired) {
                    // Получаем цену продления из конфига (в реальном времени)
                    val renewalPrice = cartelManager.shopConfig.getLicenseRenewalPrice()
                    meta.setDisplayName("${ChatColor.RED}$drugName ${ChatColor.GRAY}(Просрочена)")
                    val lore = mutableListOf<String>()
                    lore.add("${ChatColor.RED}Лицензия просрочена!")
                    lore.add("")
                    lore.add("${ChatColor.GRAY}Продление: ${ChatColor.GOLD}${String.format("%.0f", renewalPrice)} тенге")
                    lore.add("")
                    lore.add("${ChatColor.YELLOW}Нажмите, чтобы оплатить")
                    meta.lore = lore
                } else {
                    val timeRemaining = license.nextPaymentDue - now
                    val timeFormatted = formatTimeRemaining(timeRemaining)
                    
                    // Получаем цену продления из конфига (в реальном времени)
                    val renewalPrice = cartelManager.shopConfig.getLicenseRenewalPrice()
                    meta.setDisplayName("${ChatColor.GREEN}$drugName ${ChatColor.GRAY}(Активна)")
                    val lore = mutableListOf<String>()
                    lore.add("${ChatColor.GRAY}Осталось: ${ChatColor.WHITE}$timeFormatted")
                    lore.add("")
                    lore.add("${ChatColor.GRAY}Продление: ${ChatColor.GOLD}${String.format("%.0f", renewalPrice)} тенге")
                    lore.add("")
                    lore.add("${ChatColor.YELLOW}Нажмите, чтобы продлить на неделю")
                    meta.lore = lore
                }
            } else {
                // Лицензии нет - можно купить
                item = ItemStack(Material.BOOK)
                meta = item.itemMeta ?: continue
                // Получаем цены из конфига (в реальном времени)
                val licensePrice = cartelManager.shopConfig.getLicensePrice()
                val renewalPrice = cartelManager.shopConfig.getLicenseRenewalPrice()
                meta.setDisplayName("${ChatColor.GOLD}$drugName")
                val lore = mutableListOf<String>()
                val licenseDescription = if (drugId == "hashish") {
                    "${ChatColor.GRAY}Лицензия на изготовление $drugName"
                } else {
                    "${ChatColor.GRAY}Лицензия на варку $drugName"
                }
                lore.add(licenseDescription)
                lore.add("")
                lore.add("${ChatColor.GREEN}Купить на неделю: ${ChatColor.GOLD}${String.format("%.0f", licensePrice)} тенге")
                lore.add("${ChatColor.GRAY}Далее продление каждую неделю: ${ChatColor.GOLD}${String.format("%.0f", renewalPrice)} тенге")
                lore.add("")
                lore.add("${ChatColor.YELLOW}Нажмите, чтобы купить")
                meta.lore = lore
            }
            
            item.itemMeta = meta
            inventory.setItem(ITEM_SLOTS[index], item)
        }

        // Кнопка закрытия
        val close = ItemStack(Material.BARRIER)
        val closeMeta = close.itemMeta
        closeMeta?.setDisplayName("${ChatColor.RED}Закрыть")
        close.itemMeta = closeMeta
        inventory.setItem(49, close)
    }

    private fun fillFiller() {
        val pane = ItemStack(Material.BLACK_STAINED_GLASS_PANE)
        val meta = pane.itemMeta
        meta?.setDisplayName(" ")
        pane.itemMeta = meta
        
        for (i in 0 until SIZE) {
            if (inventory.getItem(i) == null) {
                inventory.setItem(i, pane)
            }
        }
    }

    fun handleClick(slot: Int): Boolean {
        if (slot == 49) {
            player.closeInventory()
            return true
        }
        
        if (ITEM_SLOTS.contains(slot)) {
            val clicked = inventory.getItem(slot) ?: return true
            val displayName = clicked.itemMeta?.displayName ?: return true
            
            // Находим лекарство по названию
            for (drugPair in availableDrugs) {
                val drugId = drugPair.first
                val drugName = drugPair.second
                if (displayName.contains(drugName)) {
                    val data = cartelManager.getPlayerData(player.uniqueId)
                    val license = data.licenses.find { it.drugId == drugId }
                    
                    if (license != null) {
                        // Лицензия есть - оплачиваем
                        if (cartelManager.payLicenseFee(player, drugId)) {
                            player.sendMessage("${ChatColor.GREEN}Лицензия на $drugName продлена на неделю!")
                            refresh()
                        } else {
                            player.sendMessage("${ChatColor.RED}Не удалось оплатить лицензию. Проверьте баланс.")
                        }
                    } else {
                        // Лицензии нет - покупаем
                        if (cartelManager.purchaseLicense(player, drugId)) {
                            player.sendMessage("${ChatColor.GREEN}Лицензия на $drugName успешно куплена!")
                            val dialogs = CartelDialogs(cartelManager)
                            dialogs.showLicensePurchasedMessage(player, drugName)
                            player.closeInventory()
                        } else {
                            player.sendMessage("${ChatColor.RED}Не удалось купить лицензию. Проверьте баланс.")
                        }
                    }
                    return true
                }
            }
        }
        
        return true
    }
    
    private fun formatDate(timestamp: Long): String {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = timestamp
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val month = calendar.get(Calendar.MONTH) + 1
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        return "$day.$month $hour:${String.format("%02d", minute)}"
    }
    
    private fun formatTimeRemaining(millis: Long): String {
        val totalSeconds = millis / 1000
        val days = totalSeconds / (24 * 60 * 60)
        val hours = (totalSeconds % (24 * 60 * 60)) / (60 * 60)
        val minutes = (totalSeconds % (60 * 60)) / 60
        
        val parts = mutableListOf<String>()
        if (days > 0) {
            parts.add("$days ${if (days == 1L) "день" else if (days in 2..4) "дня" else "дней"}")
        }
        if (hours > 0) {
            parts.add("$hours ${if (hours == 1L) "час" else if (hours in 2..4) "часа" else "часов"}")
        }
        if (minutes > 0 && days == 0L) {
            // Показываем минуты только если нет дней, чтобы не загромождать
            parts.add("$minutes ${if (minutes == 1L) "минута" else if (minutes in 2..4) "минуты" else "минут"}")
        }
        
        return if (parts.isEmpty()) "менее минуты" else parts.joinToString(" ")
    }
}

