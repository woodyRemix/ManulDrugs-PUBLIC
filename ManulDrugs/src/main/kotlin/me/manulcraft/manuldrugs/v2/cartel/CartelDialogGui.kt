package me.manulcraft.manuldrugs.v2.cartel

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.inventory.meta.SkullMeta
import java.util.UUID

/**
 * GUI для диалога с картелем
 */
class CartelDialogGui(
    private val plugin: ManulDrugsPlugin,
    private val cartelManager: CartelManager,
    private val player: Player,
    private val dialogState: CartelDialogs.DialogState,
    private val npcName: String = "Хуян Букето",
    private val dialogText: String,
    private val options: List<DialogOption>
) : InventoryHolder, Listener {
    
    data class DialogOption(
        val number: Int,
        val text: String,
        val choice: Int // Номер выбора для handleDialogChoice
    )
    
    private val inventory: Inventory
    
    companion object {
        private const val SIZE = 54
        // Слоты для вариантов ответа (по центру)
        private val OPTION_SLOTS = intArrayOf(20, 22, 24, 30, 32, 34)
        // Текстура головы картеля
        private const val CARTEL_HEAD_TEXTURE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZDg0NzdkNmI0ZDFjZTY1NDBlNGY5NDVkMjNlZDAyOGMzMzJkY2M4ZGYxYWNiMmQyNTlhNmYxZGY0NWY1NTg5NiJ9fX0="
        // Текстура головы для ответов
        private const val OPTION_HEAD_TEXTURE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYjAyYWYzY2EyZDVhMTYwY2ExMTE0MDQ4Yjc5NDc1OTQyNjlhZmUyYjFiNWVjMjU1ZWU3MmI2ODNiNjBiOTliOSJ9fX0="
    }
    
    init {
        inventory = Bukkit.createInventory(this, SIZE, "${ChatColor.DARK_RED}Диалог с картелем")
        fillInventory()
        plugin.server.pluginManager.registerEvents(this, plugin)
    }
    
    override fun getInventory(): Inventory = inventory
    
    fun open() {
        player.openInventory(inventory)
    }
    
    private fun fillInventory() {
        // Заполняем фон черными панелями
        val filler = ItemStack(Material.BLACK_STAINED_GLASS_PANE)
        val fillerMeta = filler.itemMeta
        fillerMeta?.setDisplayName(" ")
        filler.itemMeta = fillerMeta
        
        for (i in 0 until SIZE) {
            inventory.setItem(i, filler.clone())
        }
        
        // Создаем предмет с текстом диалога (в слоте 4 - по центру верхней строки)
        val dialogItem = createDialogItem()
        inventory.setItem(4, dialogItem)
        
        // Создаем варианты ответа
        for ((index, option) in options.withIndex()) {
            if (index < OPTION_SLOTS.size) {
                val optionItem = createOptionItem(option)
                inventory.setItem(OPTION_SLOTS[index], optionItem)
            }
        }
    }
    
    private fun createDialogItem(): ItemStack {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as? SkullMeta ?: return item
        applyTexture(meta, CARTEL_HEAD_TEXTURE)
        meta.setDisplayName("${ChatColor.DARK_RED}[${ChatColor.RED}El Manulo${ChatColor.DARK_RED}] ${ChatColor.WHITE}$npcName")
        
        val lore = mutableListOf<String>()
        lore.add("")
        // Разбиваем текст диалога на строки по длине
        val words = dialogText.split(" ")
        var currentLine = ""
        for (word in words) {
            if ((currentLine + word).length > 40) {
                if (currentLine.isNotEmpty()) {
                    lore.add("${ChatColor.GRAY}$currentLine")
                    currentLine = word
                } else {
                    lore.add("${ChatColor.GRAY}$word")
                }
            } else {
                currentLine = if (currentLine.isEmpty()) word else "$currentLine $word"
            }
        }
        if (currentLine.isNotEmpty()) {
            lore.add("${ChatColor.GRAY}$currentLine")
        }
        lore.add("")
        lore.add("${ChatColor.YELLOW}Выберите вариант ответа:")
        
        meta.lore = lore
        item.itemMeta = meta
        return item
    }
    
    private fun createOptionItem(option: DialogOption): ItemStack {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as? SkullMeta ?: return item
        applyTexture(meta, OPTION_HEAD_TEXTURE)
        meta.setDisplayName("${ChatColor.WHITE}${option.text}")
        
        val lore = mutableListOf<String>()
        lore.add("")
        lore.add("${ChatColor.YELLOW}Кликните, чтобы выбрать этот вариант")
        
        meta.lore = lore
        
        // Сохраняем номер выбора в custom model data для идентификации
        meta.setCustomModelData(option.choice)
        
        item.itemMeta = meta
        return item
    }
    
    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        if (event.view.topInventory.holder != this) return
        if (event.whoClicked != player) return
        
        event.isCancelled = true
        
        val clickedItem = event.currentItem ?: return
        if (clickedItem.type == Material.AIR) return
        
        // Проверяем, кликнули ли по варианту ответа (должен быть PLAYER_HEAD с customModelData)
        if (clickedItem.type == Material.PLAYER_HEAD) {
            val meta = clickedItem.itemMeta
            val choice = meta?.customModelData ?: return // Если нет customModelData, значит это голова диалога, пропускаем
            
            // Проигрываем звук клика по кнопке
            player.playSound(player.location, org.bukkit.Sound.UI_BUTTON_CLICK, 1.0f, 1.0f)
            
            // Обрабатываем выбор (это может открыть новый диалог)
            // Используем runTaskLater с небольшой задержкой, чтобы GUI успел закрыться
            Bukkit.getScheduler().runTask(plugin, Runnable {
                player.closeInventory()
                // Обрабатываем выбор в следующем тике, чтобы GUI успел закрыться
                Bukkit.getScheduler().runTask(plugin, Runnable {
                    cartelManager.handleDialogChoice(player, choice)
                })
            })
        }
    }
    
    @EventHandler
    fun onInventoryClose(event: InventoryCloseEvent) {
        if (event.view.topInventory.holder != this) return
        if (event.player != player) return
        
        // Проигрываем звук закрытия диалога
        player.playSound(player.location, org.bukkit.Sound.ENTITY_VILLAGER_TRADE, 1.0f, 1.0f)
        
        // Отписываемся от событий
        org.bukkit.event.HandlerList.unregisterAll(this)
    }
    
    private fun applyTexture(skull: SkullMeta, texture: String) {
        try {
            val gameProfileClass = Class.forName("com.mojang.authlib.GameProfile")
            val profile = gameProfileClass.getConstructor(UUID::class.java, String::class.java)
                .newInstance(UUID.randomUUID(), null)
            val propertyClass = Class.forName("com.mojang.authlib.properties.Property")
            val property = propertyClass.getConstructor(String::class.java, String::class.java)
                .newInstance("textures", texture)
            val propertyMap = gameProfileClass.getMethod("getProperties").invoke(profile)
            val put = propertyMap.javaClass.getMethod("put", Any::class.java, Any::class.java)
            put.invoke(propertyMap, "textures", property)
            val mtd = skull.javaClass.getDeclaredMethod("setProfile", gameProfileClass)
            mtd.isAccessible = true
            mtd.invoke(skull, profile)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

