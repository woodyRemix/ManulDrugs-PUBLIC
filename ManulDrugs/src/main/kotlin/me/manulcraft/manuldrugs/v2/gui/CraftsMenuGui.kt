package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.recipes.RecipeDefinition
import me.manulcraft.manuldrugs.v2.recipes.RecipeRegistry
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.inventory.meta.SkullMeta
import java.util.*

/**
 * GUI для отображения крафтов по механизмам
 */
class CraftsMenuGui(
    private val plugin: ManulDrugsPlugin,
    private val recipeRegistry: RecipeRegistry?,
    private val items: ItemRegistry
) : Listener {
    
    private class Holder : InventoryHolder {
        lateinit var inv: Inventory
        override fun getInventory(): Inventory = inv
    }
    
    enum class ViewMode {
        STATIONS, // Выбор механизма
        RECIPES   // Просмотр рецептов механизма
    }
    
    // Маппинг типов станций на их отображаемые имена и материалы
    private val stationDisplayInfo = mapOf(
        RecipeDefinition.StationType.CAULDRON to StationInfo("Котёл", Material.CAULDRON),
        RecipeDefinition.StationType.LAB_HEAT to StationInfo("Лаборатория (Нагрев)", Material.BREWING_STAND),
        RecipeDefinition.StationType.LAB_CRYSTALLIZE to StationInfo("Лаборатория (Кристаллизация)", Material.ENCHANTING_TABLE),
        RecipeDefinition.StationType.CRYSTAL_SYNTH to StationInfo("Кристальный Синтезатор", Material.END_CRYSTAL),
        RecipeDefinition.StationType.LAB_FURNACE to StationInfo("Лабораторная Печь", Material.BLAST_FURNACE),
        RecipeDefinition.StationType.FURNACE to StationInfo("Печь", Material.FURNACE),
        RecipeDefinition.StationType.CRAFTING_SHAPELESS to StationInfo("Крафт (Бесформенный)", Material.CRAFTING_TABLE),
        RecipeDefinition.StationType.CRAFTING_SHAPED to StationInfo("Крафт (Формованный)", Material.CRAFTING_TABLE)
    )
    
    data class StationInfo(val displayName: String, val material: Material)
    
    private val RECIPES_PER_PAGE = 21 // Слоты 10-34 (кроме 17, 26, 35, 44)
    private val AVAILABLE_SLOTS = listOf(10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34)
    
    fun open(player: Player, station: RecipeDefinition.StationType? = null, page: Int = 1) {
        val holder = Holder()
        val viewMode = if (station != null) ViewMode.RECIPES else ViewMode.STATIONS
        val title = when (viewMode) {
            ViewMode.STATIONS -> "Крафты §7- Выбор механизма"
            ViewMode.RECIPES -> {
                val stationName = stationDisplayInfo[station]?.displayName ?: "Неизвестный"
                "Крафты §7- $stationName §7[${page}]"
            }
        }
        val inv = Bukkit.createInventory(holder, 54, Color.cc(title))
        holder.inv = inv
        
        // Заполняем фон серым стеклом
        fillBackground(inv)
        
        when (viewMode) {
            ViewMode.STATIONS -> renderStationsPage(inv)
            ViewMode.RECIPES -> renderRecipesPage(inv, station!!, page)
        }
        
        // Размещаем навигацию
        placeNavigation(inv, viewMode, station, page)
        
        player.openInventory(inv)
    }
    
    private fun fillBackground(inv: Inventory) {
        val glass = ItemStack(Material.GRAY_STAINED_GLASS_PANE)
        val meta = glass.itemMeta
        meta?.setDisplayName(" ")
        glass.itemMeta = meta
        
        val fillerSlots = listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 17, 18, 26, 27, 35, 36, 44, 45, 46, 47, 48, 50, 51, 52, 53)
        for (slot in fillerSlots) {
            inv.setItem(slot, glass.clone())
        }
    }
    
    private fun renderStationsPage(inv: Inventory) {
        val stationsWithRecipes = RecipeDefinition.StationType.values()
            .filter { stationType ->
                recipeRegistry?.get(stationType)?.isNotEmpty() == true
            }
            .filter { stationType ->
                // Исключаем mixing station, так как это отдельный механизм без рецептов в RecipeRegistry
                stationType != RecipeDefinition.StationType.CAULDRON || 
                stationDisplayInfo.containsKey(stationType)
            }
        
        // Добавляем mixing station вручную, если нужно (но у него нет рецептов в RecipeRegistry)
        // Пока оставим только те, что есть в RecipeRegistry
        
        stationsWithRecipes.forEachIndexed { index, stationType ->
            if (index < AVAILABLE_SLOTS.size) {
                val slot = AVAILABLE_SLOTS[index]
                val stationInfo = stationDisplayInfo[stationType]
                if (stationInfo != null) {
                    val item = ItemStack(stationInfo.material)
                    val meta = item.itemMeta
                    meta?.setDisplayName(Color.cc("&e&l${stationInfo.displayName}"))
                    
                    val recipes = recipeRegistry?.get(stationType) ?: emptyList()
                    val lore = mutableListOf<String>()
                    lore.add(" ")
                    lore.add(Color.cc("&7Рецептов: &e${recipes.size}"))
                    lore.add(" ")
                    lore.add(Color.cc("&a▶ Нажмите для просмотра"))
                    
                    meta?.lore = lore
                    item.itemMeta = meta
                    inv.setItem(slot, item)
                }
            }
        }
    }
    
    private fun renderRecipesPage(inv: Inventory, station: RecipeDefinition.StationType, page: Int) {
        val recipes = recipeRegistry?.get(station) ?: emptyList()
        val totalPages = (recipes.size + RECIPES_PER_PAGE - 1) / RECIPES_PER_PAGE
        val startIndex = (page - 1) * RECIPES_PER_PAGE
        val endIndex = minOf(startIndex + RECIPES_PER_PAGE, recipes.size)
        
        for (i in startIndex until endIndex) {
            val recipe = recipes[i]
            val slotIndex = i - startIndex
            if (slotIndex < AVAILABLE_SLOTS.size) {
                val slot = AVAILABLE_SLOTS[slotIndex]
                val item = createRecipeItem(recipe)
                inv.setItem(slot, item)
            }
        }
    }
    
    private fun createRecipeItem(recipe: RecipeDefinition): ItemStack {
        // Пытаемся создать ItemStack для выхода
        val outputItem = try {
            items.build(recipe.output.itemId, recipe.output.amount)
        } catch (e: Exception) {
            null
        }
        
        val displayItem = outputItem ?: ItemStack(Material.PAPER)
        val meta = displayItem.itemMeta ?: Bukkit.getItemFactory().getItemMeta(Material.PAPER)!!
        
        // Получаем имя предмета
        val itemName = outputItem?.itemMeta?.displayName 
            ?: outputItem?.type?.name?.replace("_", " ")?.lowercase()?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            ?: recipe.output.itemId.replace("_", " ").replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        
        meta.setDisplayName(Color.cc("&e&l$itemName &7x${recipe.output.amount}"))
        
        val lore = mutableListOf<String>()
        lore.add(" ")
        lore.add(Color.cc("&7Время: &e${recipe.timeSeconds} сек &7(${formatTime(recipe.timeSeconds)})"))
        lore.add(" ")
        lore.add(Color.cc("&7Ингредиенты:"))
        
        // Показываем ингредиенты
        recipe.inputs.forEach { input ->
            val inputName = if (input.itemId != null) {
                try {
                    val inputItem = items.build(input.itemId, 1)
                    inputItem?.itemMeta?.displayName 
                        ?: inputItem?.type?.name?.replace("_", " ")?.lowercase()?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
                        ?: input.itemId.replace("_", " ").replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
                } catch (e: Exception) {
                    input.itemId.replace("_", " ").replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
                }
            } else if (input.material != null) {
                input.material.name.replace("_", " ").lowercase().replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            } else {
                "Неизвестный"
            }
            
            lore.add(Color.cc("&7  • &f$inputName &7x${input.amount}"))
        }
        
        lore.add(" ")
        lore.add(Color.cc("&7Выход: &a${itemName} &7x${recipe.output.amount}"))
        
        // Показываем режим качества
        val qualityModeText = when (recipe.output.qualityMode) {
            RecipeDefinition.QualityMode.INHERIT -> "Наследуется"
            RecipeDefinition.QualityMode.RANDOM_SYNTH -> "Случайное"
            RecipeDefinition.QualityMode.NONE -> "Без качества"
        }
        lore.add(Color.cc("&7Качество: &e$qualityModeText"))
        
        meta.lore = lore
        displayItem.itemMeta = meta
        return displayItem
    }
    
    private fun formatTime(seconds: Int): String {
        val minutes = seconds / 60
        val secs = seconds % 60
        return if (minutes > 0) {
            "${minutes}м ${secs}с"
        } else {
            "${secs}с"
        }
    }
    
    private fun placeNavigation(inv: Inventory, viewMode: ViewMode, station: RecipeDefinition.StationType?, currentPage: Int) {
        when (viewMode) {
            ViewMode.STATIONS -> {
                // Кнопка назад (слот 49)
                val exitButton = createPlayerHead(
                    "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMzkxZDZlZGE4M2VkMmMyNGRjZGNjYjFlMzNkZjM2OTRlZWUzOTdhNTcwMTIyNTViZmM1NmEzYzI0NGJjYzQ3NCJ9fX0=",
                    " ",
                    listOf(" ", Color.cc("&7Назад"), " ")
                )
                inv.setItem(49, exitButton)
            }
            ViewMode.RECIPES -> {
                val recipes = recipeRegistry?.get(station!!) ?: emptyList()
                val totalPages = (recipes.size + RECIPES_PER_PAGE - 1) / RECIPES_PER_PAGE
                
                // Стрелка назад (слот 45)
                if (currentPage > 1) {
                    val prevArrow = createPlayerHead(
                        "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYmQ2OWUwNmU1ZGFkZmQ4NGU1ZjNkMWMyMTA2M2YyNTUzYjJmYTk0NWVlMWQ0ZDcxNTJmZGM1NDI1YmMxMmE5In19fQ==",
                        " ",
                        listOf(" ", Color.cc("&7Прошлая страница"), " ")
                    )
                    inv.setItem(45, prevArrow)
                }
                
                // Кнопка назад к выбору механизмов (слот 49)
                val backButton = createPlayerHead(
                    "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMzkxZDZlZGE4M2VkMmMyNGRjZGNjYjFlMzNkZjM2OTRlZWUzOTdhNTcwMTIyNTViZmM1NmEzYzI0NGJjYzQ3NCJ9fX0=",
                    " ",
                    listOf(" ", Color.cc("&7Назад к механизмам"), " ")
                )
                inv.setItem(49, backButton)
                
                // Стрелка вперед (слот 53)
                if (currentPage < totalPages) {
                    val nextArrow = createPlayerHead(
                        "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMTliZjMyOTJlMTI2YTEwNWI1NGViYTcxM2FhMWIxNTJkNTQxYTFkODkzODgyOWM1NjM2NGQxNzhlZDIyYmYifX19",
                        " ",
                        listOf(" ", Color.cc("&7Следующая страница"), " ")
                    )
                    inv.setItem(53, nextArrow)
                }
            }
        }
    }
    
    private fun createPlayerHead(texture: String, displayName: String, lore: List<String>): ItemStack {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as? SkullMeta ?: return item
        applyTexture(meta, texture)
        meta.setDisplayName(displayName)
        meta.lore = lore
        item.itemMeta = meta
        return item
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
            // Ignore
        }
    }
    
    @EventHandler
    fun onClick(event: InventoryClickEvent) {
        if (event.view.topInventory.holder !is Holder) return
        
        val player = event.whoClicked as? Player ?: return
        val rawSlot = event.rawSlot
        
        // Блокируем все клики в верхнем инвентаре
        if (rawSlot < event.view.topInventory.size) {
            event.isCancelled = true
            
            val title = event.view.title?.let { org.bukkit.ChatColor.stripColor(it) } ?: ""
            val isStationsView = title.contains("Выбор механизма")
            
            when (rawSlot) {
                45 -> {
                    // Стрелка назад (только в режиме рецептов)
                    if (!isStationsView) {
                        val station = extractStationFromTitle(title)
                        val currentPage = extractPageFromTitle(title) ?: 1
                        if (currentPage > 1 && station != null) {
                            open(player, station, currentPage - 1)
                        }
                    }
                }
                49 -> {
                    // Кнопка назад
                    if (isStationsView) {
                        player.closeInventory()
                    } else {
                        // Возвращаемся к выбору механизмов
                        open(player, null, 1)
                    }
                }
                53 -> {
                    // Стрелка вперед (только в режиме рецептов)
                    if (!isStationsView) {
                        val station = extractStationFromTitle(title)
                        val currentPage = extractPageFromTitle(title) ?: 1
                        if (station != null) {
                            val recipes = recipeRegistry?.get(station) ?: emptyList()
                            val totalPages = (recipes.size + RECIPES_PER_PAGE - 1) / RECIPES_PER_PAGE
                            if (currentPage < totalPages) {
                                open(player, station, currentPage + 1)
                            }
                        }
                    }
                }
                else -> {
                    // Клик по механизму или рецепту
                    val clickedItem = event.currentItem ?: return
                    
                    if (isStationsView) {
                        // Клик по механизму - открываем его рецепты
                        val stationType = findStationByItem(clickedItem)
                        if (stationType != null) {
                            open(player, stationType, 1)
                        }
                    }
                    // В режиме рецептов клики не обрабатываем (только просмотр)
                }
            }
        }
    }
    
    private fun extractStationFromTitle(title: String): RecipeDefinition.StationType? {
        stationDisplayInfo.forEach { (stationType, info) ->
            if (title.contains(info.displayName)) {
                return stationType
            }
        }
        return null
    }
    
    private fun extractPageFromTitle(title: String): Int? {
        val regex = Regex("\\[(\\d+)\\]")
        val match = regex.find(title)
        return match?.groupValues?.get(1)?.toIntOrNull()
    }
    
    private fun findStationByItem(item: ItemStack): RecipeDefinition.StationType? {
        val material = item.type
        stationDisplayInfo.forEach { (stationType, info) ->
            if (info.material == material) {
                return stationType
            }
        }
        return null
    }
    
    @EventHandler
    fun onDrag(event: InventoryDragEvent) {
        if (event.view.topInventory.holder is Holder) {
            event.isCancelled = true
        }
    }
}

