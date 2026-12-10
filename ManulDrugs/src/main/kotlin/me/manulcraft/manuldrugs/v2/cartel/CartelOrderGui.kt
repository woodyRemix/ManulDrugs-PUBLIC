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

/**
 * GUI для сдачи заказа картелю
 */
class CartelOrderGui(
    private val plugin: ManulDrugsPlugin,
    private val cartelManager: CartelManager,
    private val player: Player
) : InventoryHolder {

    private val inventory: Inventory
    val order: CartelOrder?

    companion object {
        private const val SIZE = 54
        // Слоты для заказа: 20-24 и 29-33
        val ORDER_SLOTS = intArrayOf(
            20, 21, 22, 23, 24,
            29, 30, 31, 32, 33
        )
    }

    init {
        val data = cartelManager.getPlayerData(player.uniqueId)
        order = data.currentOrder
        inventory = Bukkit.createInventory(this, SIZE, "${ChatColor.DARK_RED}Сдача заказа El Manulo")
        refresh()
    }

    override fun getInventory(): Inventory = inventory

    fun open() {
        player.openInventory(inventory)
    }

    private fun refresh() {
        inventory.clear()
        
        if (order == null) {
            renderNoOrder()
        } else {
            renderOrderInfo()
        }
        
        fillFiller()
    }

    private fun renderNoOrder() {
        val item = ItemStack(Material.BARRIER)
        val meta = item.itemMeta
        meta?.setDisplayName("${ChatColor.RED}Нет активного заказа")
        val lore = mutableListOf<String>()
        lore.add("${ChatColor.GRAY}У вас нет активного заказа от картеля")
        meta?.lore = lore
        item.itemMeta = meta
        inventory.setItem(22, item)
    }

    private fun renderOrderInfo() {
        if (order == null) return
        
        val drugName = getDrugDisplayName(order.drugId)
        
        // Информация о заказе
        val info = ItemStack(Material.PAPER)
        val infoMeta = info.itemMeta
        infoMeta?.setDisplayName("${ChatColor.GOLD}Заказ №${order.orderId}")
        val lore = mutableListOf<String>()
        lore.add("${ChatColor.GRAY}Наркотик: ${ChatColor.WHITE}$drugName")
        lore.add("${ChatColor.GRAY}Количество: ${ChatColor.WHITE}${order.amount} шт")
        lore.add("${ChatColor.GRAY}Требуемая чистота: ${ChatColor.WHITE}${order.requiredPurity}%")
        // lore.add("${ChatColor.GRAY}Адрес вывоза: ${ChatColor.WHITE}${order.pickupLocation}")
        lore.add("")
        lore.add("${ChatColor.YELLOW}Положите лекарства в свободные слоты")
        lore.add("${ChatColor.YELLOW}и нажмите кнопку 'Сдать заказ'")
        infoMeta?.lore = lore
        info.itemMeta = infoMeta
        inventory.setItem(4, info)

        // Кнопка сдачи заказа
        val submit = ItemStack(Material.EMERALD_BLOCK)
        val submitMeta = submit.itemMeta
        submitMeta?.setDisplayName("${ChatColor.GREEN}${ChatColor.BOLD}Сдать заказ")
        val submitLore = mutableListOf<String>()
        submitLore.add("${ChatColor.GRAY}Нажмите, чтобы сдать заказ")
        submitMeta?.lore = submitLore
        submit.itemMeta = submitMeta
        inventory.setItem(49, submit)
    }

    private fun getDrugDisplayName(drugId: String): String {
        val drugNames = mapOf(
            "cocaine" to "Кокаин",
            "crack" to "Крэк",
            "heroin" to "Героин",
            "amphetamine" to "Амфетамин",
            "mephedrone" to "Мефедрон",
            "alpha_pvp" to "Альфа-ПВП",
            "methamphetamine" to "Метамфетамин",
            "mdma" to "MDMA"
        )
        return drugNames[drugId] ?: drugId
    }

    private fun fillFiller() {
        val pane = ItemStack(Material.BLACK_STAINED_GLASS_PANE)
        val meta = pane.itemMeta
        meta?.setDisplayName(" ")
        pane.itemMeta = meta
        
        for (i in 0 until SIZE) {
            if (i == 4 || i == 49) continue // Пропускаем слоты с информацией и кнопкой
            if (ORDER_SLOTS.contains(i)) continue // Пропускаем слоты заказа
            if (inventory.getItem(i) == null) {
                inventory.setItem(i, pane)
            }
        }
    }

    fun handleClick(slot: Int): Boolean {
        if (order == null) {
            if (slot == 22) {
                player.closeInventory()
            }
            return true
        }
        
        if (slot == 49) {
            // Кнопка сдачи заказа
            submitOrder()
            return true
        }
        
        // Разрешаем класть предметы только в слоты заказа
        if (ORDER_SLOTS.contains(slot)) {
            return false // Разрешаем взаимодействие с инвентарем
        }
        
        return true
    }

    private fun submitOrder() {
        if (order == null) return
        
        // Собираем все предметы из слотов заказа
        val items = mutableListOf<ItemStack>()
        var totalAmount = 0
        val invalidItems = mutableListOf<String>()
        
        for (slot in ORDER_SLOTS) {
            val item = inventory.getItem(slot)
            if (item != null && !item.type.isAir) {
                // Пропускаем filler items (черные панели)
                if (item.type == Material.BLACK_STAINED_GLASS_PANE) {
                    continue
                }
                
                // Проверяем, что это правильный лекарство
                if (!cartelManager.validateOrderItem(item, order)) {
                    invalidItems.add("${item.type} x${item.amount}")
                    continue
                }
                
                // Проверяем чистоту (опционально - если есть система чистоты)
                val purity = cartelManager.getItemPurity(item)
                if (purity < order.requiredPurity) {
                    player.sendMessage("${ChatColor.YELLOW}Предупреждение: чистота ${item.type} ($purity%) ниже требуемой (${order.requiredPurity}%)")
                }
                
                totalAmount += item.amount
                items.add(item)
            }
        }
        
        if (invalidItems.isNotEmpty()) {
            player.sendMessage("${ChatColor.RED}Некоторые предметы не соответствуют заказу: ${invalidItems.joinToString(", ")}")
            return
        }
        
        if (totalAmount < order.amount) {
            player.sendMessage("${ChatColor.RED}Недостаточно предметов! Нужно ${order.amount}, у вас $totalAmount")
            return
        }
        
        // Удаляем предметы из инвентаря
        for (item in items) {
            inventory.removeItem(item)
        }
        
        // Завершаем заказ
        val result = cartelManager.completeOrder(player, order)
        if (result.success) {
            if (result.paymentReceived) {
                player.sendMessage("${ChatColor.GREEN}Заказ выполнен! Получено: ${ChatColor.GOLD}${cartelManager.economy.format(result.payment)}")
            } else {
                // Случайное насмешливое сообщение при обмане картеля
                val scamMessages = listOf(
                    "&cЕбать ты лох, тебя картель наебал",
                    "&cТы настолько беспомощен, что картель даже плюнул тебе на лицо после наеба",
                    "&cКартель посмотрел на тебя и решил не платить. Умное решение, кстати",
                    "&cПоздравляю, ты только что получил бесплатный урок доверия. Картель его преподал",
                    "&cКартель взял товар, посмотрел на тебя и сказал: 'Деньги? Ахаха, нет'",
                    "&cТвоя наивность привела к тому, что картель просто ушел с твоим товаром",
                    "&cКартель кивнул, улыбнулся и наебал тебя. Классика",
                    "&cТы думал, что картель честный? Какой милый. Деньги? Не-а",
                    "&cКартель посмотрел на твоё лицо и понял - этому можно не платить",
                    "&cЗаказ выполнен, но картель решил, что твоя честность стоит дороже, чем твой товар"
                )
                val randomMessage = scamMessages.random()
                player.sendMessage(Color.cc(randomMessage))
            }
            player.closeInventory()
        } else {
            player.sendMessage("${ChatColor.RED}Ошибка при завершении заказа")
        }
    }
}

