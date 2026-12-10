package me.manulcraft.manuldrugs.v2.cartel

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta

/**
 * GUI магазина картеля
 */
class CartelShopGui(
    private val plugin: ManulDrugsPlugin,
    private val cartelManager: CartelManager,
    private val player: Player,
    private val cropItemFactory: CropItemFactory
) : InventoryHolder {

    private enum class Category {
        WORKBENCH, // Верстак (столы для варки)
        INGREDIENTS, // Мука (ингредиенты)
        SEEDS // Семена
    }

    private var category: Category = Category.WORKBENCH
    private var inventory: Inventory

    companion object {
        private const val SIZE = 54
        private val CATEGORY_SLOTS = intArrayOf(12, 13, 14)
        private val ITEM_SLOTS = intArrayOf(
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
        )
    }

    init {
        inventory = Bukkit.createInventory(this, SIZE, getInventoryTitle())
        refresh()
    }
    
    private fun getInventoryTitle(): String {
        return when (category) {
            Category.SEEDS -> "${ChatColor.DARK_RED}Магазин El Manulo / Семена"
            else -> "${ChatColor.DARK_RED}Магазин El Manulo"
        }
    }
    
    private fun recreateInventoryIfNeeded() {
        val newTitle = getInventoryTitle()
        // Проверяем, нужно ли пересоздать инвентарь (только если название изменилось)
        val currentViewer = inventory.viewers.firstOrNull()
        val currentTitle = try {
            currentViewer?.openInventory?.topInventory?.let { 
                it.javaClass.getMethod("getTitle").invoke(it) as? String
            } ?: ""
        } catch (e: Exception) {
            ""
        }
        
        if (currentTitle != newTitle) {
            // Пересоздаем инвентарь с новым названием
            val wasOpen = inventory.viewers.isNotEmpty()
            if (wasOpen) {
                player.closeInventory()
            }
            inventory = Bukkit.createInventory(this, SIZE, newTitle)
            if (wasOpen) {
                // Открываем новый инвентарь через тик, чтобы избежать проблем
                Bukkit.getScheduler().runTask(plugin) { task ->
                    player.openInventory(inventory)
                }
            }
        }
    }

    override fun getInventory(): Inventory = inventory

    fun open() {
        player.openInventory(inventory)
    }

    private fun refresh() {
        recreateInventoryIfNeeded()
        inventory.clear()
        // Сначала заполняем панельками, чтобы был фон
        fillFiller()
        // Затем отрисовываем категории, предметы и кнопки поверх панелек
        renderCategories()
        renderItems()
        renderBackButton()
    }

    private fun renderCategories() {
        val ru = plugin.config.getString("language", "ru") == "ru"
        val categories = Category.values()
        val names = if (ru) {
            arrayOf("Механизмы", "Ингредиенты", "Семена")
        } else {
            arrayOf("Mechanisms", "Ingredients", "Seeds")
        }
        
        val materials = arrayOf(
            Material.CRAFTING_TABLE,  // Механизмы
            Material.QUARTZ,          // Ингредиенты
            Material.WHEAT_SEEDS      // Семена
        )

        for (i in categories.indices) {
            val item = ItemStack(materials[i])
            val meta = item.itemMeta ?: continue
            val name = if (categories[i] == category) {
                "${ChatColor.GOLD}${ChatColor.BOLD}${names[i]}"
            } else {
                "${ChatColor.GRAY}${names[i]}"
            }
            meta.setDisplayName(name)
            item.itemMeta = meta
            inventory.setItem(CATEGORY_SLOTS[i], item)
        }

        // Кнопка назад
        val close = ItemStack(Material.BARRIER)
        val closeMeta = close.itemMeta
        closeMeta?.setDisplayName("${ChatColor.GRAY}Назад")
        close.itemMeta = closeMeta
        inventory.setItem(49, close)
    }
    
    private fun renderBackButton() {
        // Кнопка "назад" (стрела) только для раздела семян
        if (category == Category.SEEDS) {
            val back = ItemStack(Material.ARROW)
            val backMeta = back.itemMeta
            backMeta?.setDisplayName("${ChatColor.YELLOW}← Назад")
            back.itemMeta = backMeta
            inventory.setItem(45, back)
        }
    }

    private fun renderItems() {
        // Сначала очищаем все слоты для предметов
        for (slot in ITEM_SLOTS) {
            inventory.setItem(slot, null)
        }
        
        val shopItems = when (category) {
            Category.WORKBENCH -> getWorkbenchItems()
            Category.INGREDIENTS -> getIngredientsItems()
            Category.SEEDS -> getSeedsItems()
        }

        plugin.logger.info("Магазин картеля: категория ${category}, предметов: ${shopItems.size}")
        
        if (shopItems.isEmpty()) {
            plugin.logger.warning("В категории ${category} нет предметов для отображения!")
            // Показываем доступные ID предметов для отладки
            plugin.logger.info("Доступные ID предметов в ItemRegistry: ${plugin.items.ids().take(20).joinToString(", ")}")
        }
        
        for ((index, shopItem) in shopItems.withIndex()) {
            if (index >= ITEM_SLOTS.size) break
            inventory.setItem(ITEM_SLOTS[index], shopItem)
        }
    }

    private fun getWorkbenchItems(): List<ItemStack> {
        val items = mutableListOf<ItemStack>()
        val ru = plugin.config.getString("language", "ru") == "ru"
        val machines = mapOf(
            "drug_cauldron" to Pair(if (ru) "Котёл" else "Cauldron", if (ru) "Механизм для смешивания компонентов" else "Machine for mixing components"),
            "lab_furnace" to Pair(if (ru) "Лабораторная печь" else "Lab Furnace", if (ru) "Механизм для сушки веществ" else "Machine for drying substances"),
            "laboratory" to Pair(if (ru) "Лаборатория" else "Laboratory", if (ru) "Механизм для нагрева и кристаллизации" else "Machine for heating and crystallizing"),
            "crystal_synthesizer" to Pair(if (ru) "Синтезатор кристаллов" else "Crystal Synthesizer", if (ru) "Механизм для синтеза кристаллов" else "Machine for crystal synthesis"),
            "dryer" to Pair(if (ru) "Сушилка" else "Dryer", if (ru) "Механизм для сушки растений" else "Machine for drying plants"),
            "mixing_station" to Pair(if (ru) "Станция Смешивания" else "Mixing Station", if (ru) "Механизм для смешивания лекарств" else "Machine for mixing drugs"),
            "brick_press" to Pair(if (ru) "Брик-пресс" else "Brick Press", if (ru) "Механизм для прессования лекарств в кирпичи" else "Machine for pressing drugs into bricks"),
            "growbox" to Pair(if (ru) "Гроубокс" else "Growbox", if (ru) "Механизм для выращивания растений" else "Machine for growing plants")
        )
        
        for ((machineId, data) in machines) {
            val (title, description) = data
            // Получаем цену из конфига
            val price = cartelManager.shopConfig.getWorkbenchPrice(machineId)
            // Пробуем создать через cropItemFactory, если не получается - через items.build
            val baseItem = cropItemFactory.createRegistryItem(machineId, Quality.MQ, 1, ru)
                ?: plugin.items.build(machineId, 1)
            
            if (baseItem == null) {
                plugin.logger.warning("Не удалось создать предмет $machineId для магазина")
                continue
            }
            
            val decorated = decorateMachine(baseItem, machineId, ru)
            val item = decorated ?: baseItem
            val meta = item.itemMeta ?: continue
            // Добавляем цену в lore
            val lore = meta.lore?.toMutableList() ?: mutableListOf()
            lore.add("")
            lore.add("${ChatColor.GREEN}Цена: ${ChatColor.GOLD}$price тенге")
            meta.lore = lore
            item.itemMeta = meta
            items.add(item)
        }
        
        // Добавляем предметы химзащиты
        val hazmatItems = listOf(
            "hazmat_helmet",
            "hazmat_chestplate",
            "hazmat_leggings",
            "hazmat_boots"
        )
        
        for (hazmatId in hazmatItems) {
            // Получаем цену из конфига
            val price = cartelManager.shopConfig.getWorkbenchPrice(hazmatId)
            val item = plugin.items.build(hazmatId, 1)
            
            if (item == null) {
                plugin.logger.warning("Не удалось создать предмет $hazmatId для магазина")
                continue
            }
            
            val meta = item.itemMeta ?: continue
            val lore = meta.lore?.toMutableList() ?: mutableListOf()
            lore.add("")
            lore.add("${ChatColor.GREEN}Цена: ${ChatColor.GOLD}$price тенге")
            meta.lore = lore
            item.itemMeta = meta
            items.add(item)
        }
        
        return items
    }
    
    private fun getIngredientsItems(): List<ItemStack> {
        val items = mutableListOf<ItemStack>()
        
        // Список всех ингредиентов
        val ingredients = listOf(
            "gas_canister",
            "phosphor",
            "acid",
            "acetone",
            "lumin_powder",
            "phenethylamine",
            "potassium_iodide",
            "six_apa",
            "ephedrine",
            "salicylic_acid",
            "cephalosporin",
            "dextromethorphan",
            "pseudoephedrine",
            "isopropyl_alcohol",
            "gaba_acid",
            // Удобрения
            "fertilizer",
            "growth_accelerator",
            "chemical_fertilizer"
        )
        
        for (itemId in ingredients) {
            // Получаем цену из конфига
            val price = cartelManager.shopConfig.getIngredientPrice(itemId)
            val item = plugin.items.build(itemId, 1)
            if (item == null) {
                plugin.logger.warning("Не удалось создать предмет $itemId для магазина (ингредиенты). Доступные ID: ${plugin.items.ids().filter { it.contains(itemId.substringBefore('_')) }.take(5).joinToString(", ")}")
                continue
            }
            val meta = item.itemMeta ?: continue
            val lore = (meta.lore ?: mutableListOf()).toMutableList()
            lore.add("")
            lore.add("${ChatColor.GREEN}Цена: ${ChatColor.GOLD}$price тенге")
            meta.lore = lore
            item.itemMeta = meta
            items.add(item)
        }
        
        plugin.logger.info("Создано ${items.size} ингредиентов для магазина из ${ingredients.size} запрошенных")
        
        return items
    }

    private fun getSeedsItems(): List<ItemStack> {
        val items = mutableListOf<ItemStack>()
        val playerData = cartelManager.getPlayerData(player.uniqueId)
        val growerLevel = playerData.growerLevel
        
        // Конфигурация семян из cartel.yml (загружаем напрямую из файла)
        val cartelFile = plugin.dataFolder.resolve("cartel.yml")
        val cartelConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(cartelFile)
        
        // Если секция seeds отсутствует, добавляем её из ресурсов
        if (!cartelConfig.isConfigurationSection("seeds")) {
            plugin.logger.warning("Секция seeds не найдена в cartel.yml! Пытаемся добавить из ресурсов...")
            try {
                val resourceStream = plugin.getResource("cartel.yml")
                if (resourceStream != null) {
                    val defaultConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                        java.io.InputStreamReader(resourceStream, java.nio.charset.StandardCharsets.UTF_8)
                    )
                    val defaultSeeds = defaultConfig.getConfigurationSection("seeds")
                    if (defaultSeeds != null) {
                        cartelConfig.set("seeds", defaultSeeds)
                        cartelConfig.save(cartelFile)
                        plugin.logger.info("Секция seeds успешно добавлена в cartel.yml из ресурсов")
                    } else {
                        plugin.logger.warning("Не удалось загрузить секцию seeds из ресурсов")
                        return items
                    }
                } else {
                    plugin.logger.warning("Ресурс cartel.yml не найден")
                    return items
                }
            } catch (e: Exception) {
                plugin.logger.warning("Ошибка при добавлении секции seeds: ${e.message}")
                return items
            }
        }
        
        val seedsConfig = cartelConfig.getConfigurationSection("seeds")
        if (seedsConfig == null) {
            plugin.logger.warning("Секция seeds все еще не найдена после попытки добавления")
            plugin.logger.info("Доступные секции в cartel.yml: ${cartelConfig.getKeys(false).joinToString(", ")}")
            return items
        }
        
        plugin.logger.info("Найдена секция seeds с ${seedsConfig.getKeys(false).size} элементами: ${seedsConfig.getKeys(false).joinToString(", ")}")
        
        // Проверяем и добавляем недостающие семена из ресурсов
        try {
            val resourceStream = plugin.getResource("cartel.yml")
            if (resourceStream != null) {
                val defaultConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    java.io.InputStreamReader(resourceStream, java.nio.charset.StandardCharsets.UTF_8)
                )
                val defaultSeeds = defaultConfig.getConfigurationSection("seeds")
                if (defaultSeeds != null) {
                    var needsSave = false
                    for (seedKey in defaultSeeds.getKeys(false)) {
                        if (!seedsConfig.contains(seedKey)) {
                            plugin.logger.info("Добавляем недостающие семена $seedKey из ресурсов")
                            seedsConfig.set(seedKey, defaultSeeds.getConfigurationSection(seedKey))
                            needsSave = true
                        }
                    }
                    if (needsSave) {
                        cartelConfig.save(cartelFile)
                        plugin.logger.info("Обновленный cartel.yml сохранен")
                    }
                }
            }
        } catch (e: Exception) {
            plugin.logger.warning("Ошибка при проверке недостающих семян: ${e.message}")
        }
        
        // Список семян в порядке отображения
        val seedsOrder = listOf(
            "afganka_seeds",
            "poppy_seeds",
            "coca_seeds",
            "tobacco_seeds",
            "marijuana_ogkush_seeds",
            "marijuana_ak47_seeds",
            "marijuana_whitewidow_seeds",
            "marijuana_purple_rider_seeds"
        )
        
        val ru = plugin.config.getString("language", "ru") == "ru"
        
        for (seedId in seedsOrder) {
            plugin.logger.info("Обработка семян: $seedId")
            val seedSection = seedsConfig.getConfigurationSection(seedId)
            if (seedSection == null) {
                plugin.logger.warning("Секция для семян $seedId не найдена в cartel.yml")
                plugin.logger.info("Доступные секции в seedsConfig: ${seedsConfig.getKeys(false).joinToString(", ")}")
                continue
            }
            plugin.logger.info("Секция для $seedId найдена: price=${seedSection.getInt("price", -1)}, level=${seedSection.getInt("growerLevelRequired", -1)}")
            // Получаем цену из конфига (в реальном времени)
            val price = cartelManager.shopConfig.getSeedPrice(seedId)
            val requiredLevel = seedSection.getInt("growerLevelRequired", 0)
            
            // Пробуем создать через cropItemFactory, если не получается - через items.build
            var item = cropItemFactory.createRegistryItem(seedId, Quality.MQ, 1, ru)
            if (item == null) {
                plugin.logger.info("cropItemFactory не создал $seedId, пробуем items.build")
                item = plugin.items.build(seedId, 1)
            }
            
            if (item == null) {
                plugin.logger.warning("Не удалось создать семена $seedId для магазина")
                plugin.logger.info("Доступные ID семян в ItemRegistry: ${plugin.items.ids().filter { it.contains("seed") || it.contains("afganka") || it.contains("poppy") || it.contains("coca") || it.contains("marijuana") || it.contains("tobacco") }.take(20).joinToString(", ")}")
                continue
            }
            plugin.logger.info("Успешно созданы семена: $seedId, добавляем в список (текущий размер: ${items.size})")
            
            val meta = item.itemMeta
            if (meta == null) {
                plugin.logger.warning("Не удалось получить itemMeta для семян $seedId")
                continue
            }
            
            val lore = meta.lore?.toMutableList() ?: mutableListOf()
            
            lore.add("")
            lore.add("${ChatColor.GREEN}Цена: ${ChatColor.GOLD}$price тенге")
            
            // Проверка уровня гровера
            if (requiredLevel > 0) {
                if (growerLevel >= requiredLevel) {
                    lore.add("${ChatColor.GREEN}✓ Доступно (Уровень гровера: $growerLevel)")
                } else {
                    lore.add("${ChatColor.RED}✗ Требуется уровень гровера: $requiredLevel")
                    // Делаем предмет недоступным (можно добавить визуальное обозначение)
                    val displayName = meta.displayName ?: ""
                    meta.setDisplayName("${ChatColor.STRIKETHROUGH}${ChatColor.GRAY}$displayName")
                }
            } else {
                lore.add("${ChatColor.GREEN}✓ Доступно")
            }
            
            meta.lore = lore
            item.itemMeta = meta
            items.add(item)
        }
        
        return items
    }

    private fun fillFiller() {
        val pane = ItemStack(Material.BLACK_STAINED_GLASS_PANE)
        val meta = pane.itemMeta
        meta?.setDisplayName(" ")
        pane.itemMeta = meta
        
        // Заполняем все слоты панельками, кроме тех, где должны быть предметы, категории и кнопки
        for (i in 0 until SIZE) {
            // Пропускаем слоты для категорий, предметов и кнопок
            if (i in CATEGORY_SLOTS || i in ITEM_SLOTS || i == 45 || i == 49) {
                continue
            }
            // Заполняем все остальные слоты панельками
            inventory.setItem(i, pane)
        }
    }

    fun handleClick(event: org.bukkit.event.inventory.InventoryClickEvent): Boolean {
        val slot = event.rawSlot
        
        // Если клик был в нижнем инвентаре (инвентаре игрока), не обрабатываем
        if (event.clickedInventory == event.whoClicked.inventory) {
            return false
        }
        
        // Очищаем курсор, если клик был в верхнем инвентаре (магазине)
        if (event.clickedInventory == inventory) {
            event.whoClicked.setItemOnCursor(org.bukkit.inventory.ItemStack.empty())
        }
        
        if (slot == 49) {
            // Открываем главное меню /drugs
            player.closeInventory()
            plugin.mainMenuGui?.open(player)
            return true
        }
        
        // Кнопка "назад" для раздела семян
        if (slot == 45 && category == Category.SEEDS) {
            // Возвращаемся к первой категории (WORKBENCH)
            category = Category.WORKBENCH
            refresh()
            return true
        }
        
        for (i in CATEGORY_SLOTS.indices) {
            if (slot == CATEGORY_SLOTS[i]) {
                category = Category.values()[i]
                refresh()
                return true
            }
        }
        
        // Обработка покупки предмета
        val clicked = inventory.getItem(slot)
        if (clicked != null && ITEM_SLOTS.contains(slot)) {
            purchaseItem(clicked)
        }
        
        return true
    }
    
    private fun purchaseItem(item: ItemStack) {
        // Проверяем, не зачеркнут ли предмет (недоступен)
        val displayName = item.itemMeta?.displayName ?: ""
        if (displayName.contains("§m") || displayName.contains("§7")) {
            // Предмет зачеркнут - недоступен
            player.sendMessage("${ChatColor.RED}Этот предмет недоступен! Проверьте требования.")
            return
        }
        
        // Определяем ID предмета
        val itemId = getItemIdFromShopItem(item) ?: run {
            player.sendMessage("${ChatColor.RED}Ошибка: не удалось определить тип предмета")
            return
        }
        
        // Для семян проверяем уровень гровера
        if (category == Category.SEEDS) {
            val cartelFile = plugin.dataFolder.resolve("cartel.yml")
            val cartelConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(cartelFile)
            val seedsConfig = cartelConfig.getConfigurationSection("seeds") ?: return
            val seedSection = seedsConfig.getConfigurationSection(itemId) ?: return
            val requiredLevel = seedSection.getInt("growerLevelRequired", 0)
            
            if (requiredLevel > 0) {
                val playerData = cartelManager.getPlayerData(player.uniqueId)
                if (playerData.growerLevel < requiredLevel) {
                    player.sendMessage("${ChatColor.RED}Недостаточный уровень гровера! Требуется: $requiredLevel, у вас: ${playerData.growerLevel}")
                    return
                }
            }
        }
        
        // Получаем цену из конфига в реальном времени
        val price = when (category) {
            Category.WORKBENCH -> cartelManager.shopConfig.getWorkbenchPrice(itemId).toDouble()
            Category.INGREDIENTS -> cartelManager.shopConfig.getIngredientPrice(itemId).toDouble()
            Category.SEEDS -> cartelManager.shopConfig.getSeedPrice(itemId).toDouble()
        }
        
        // Проверяем экономику
        val economy = cartelManager.economy
        if (!economy.isEnabled()) {
            player.sendMessage("${ChatColor.RED}Экономика не доступна. Покупка невозможна.")
            return
        }
        
        // Проверяем баланс перед покупкой (теперь через Vault API)
        val balance = economy.getBalance(player)
        if (balance < price) {
            player.sendMessage("${ChatColor.RED}Недостаточно средств. У вас ${economy.format(balance)}, требуется ${economy.format(price)}")
            return
        }
        
        // Снимаем деньги (теперь через Vault API с проверкой баланса)
        val withdrawResult = economy.withdrawPlayer(player, price)
        if (!withdrawResult) {
            player.sendMessage("${ChatColor.RED}Ошибка при списании средств. Проверьте баланс.")
            return
        }
        
        // Проверяем, не является ли это специальным предметом за 100000
        val itemDisplayName = item.itemMeta?.displayName ?: ""
        val isSpecialItem = itemDisplayName.contains("Премиум Лицензия") || itemDisplayName.contains("Premium License")
        
        val itemToGive: ItemStack = if (isSpecialItem) {
            // Для специального предмета просто клонируем его
            val cloned = item.clone()
            cloned.amount = 1
            val meta = cloned.itemMeta
            if (meta != null) {
                val lore = meta.lore?.filterNot { 
                    it.contains("Цена:") || it.contains("Price:") || it.isBlank()
                } ?: emptyList()
                meta.lore = lore
                cloned.itemMeta = meta
            }
            cloned
        } else {
            // itemId уже определен выше, используем его
            // Создаем новый предмет через cropItemFactory (для механизмов и семян) или items.build (для остального)
            val ru = plugin.config.getString("language", "ru") == "ru"
            val isMachine = itemId in listOf("drug_cauldron", "lab_furnace", "laboratory", "crystal_synthesizer", "dryer", "mixing_station", "brick_press", "growbox")
            val isSeed = itemId.contains("_seeds")
            
            when {
                isMachine -> {
                    // Для механизмов используем cropItemFactory, чтобы предмет был идентичен выпадающему
                    val baseItem = cropItemFactory.createRegistryItem(itemId, Quality.MQ, 1, ru)
                        ?: run {
                            player.sendMessage("${ChatColor.RED}Ошибка: не удалось создать предмет")
                            return
                        }
                    decorateMachine(baseItem, itemId, ru) ?: baseItem
                }
                isSeed -> {
                    // Для семян также используем cropItemFactory
                    cropItemFactory.createRegistryItem(itemId, Quality.MQ, 1, ru)
                        ?: plugin.items.build(itemId, 1)
                        ?: run {
                            player.sendMessage("${ChatColor.RED}Ошибка: не удалось создать семена")
                            return
                        }
                }
                else -> {
                    // Для остальных предметов используем items.build
                    plugin.items.build(itemId, 1) ?: run {
                        player.sendMessage("${ChatColor.RED}Ошибка: не удалось создать предмет")
                        return
                    }
                }
            }
        }
        
        val remaining = player.inventory.addItem(itemToGive)
        if (remaining.isNotEmpty()) {
            // Если инвентарь полон, возвращаем деньги
            economy.depositPlayer(player, price)
            player.sendMessage("${ChatColor.RED}Инвентарь полон! Освободите место для предмета.")
            return
        }
        
        player.sendMessage("${ChatColor.GREEN}Предмет куплен за ${economy.format(price)}")
    }
    
    /**
     * Получает ID предмета из предмета магазина
     */
    private fun getItemIdFromShopItem(item: ItemStack): String? {
        // Пытаемся определить ID по названию
        val displayName = item.itemMeta?.displayName ?: return null
        val ru = plugin.config.getString("language", "ru") == "ru"
        
        // Маппинг названий механизмов
        val machineNames = if (ru) {
            mapOf(
                "Котёл" to "drug_cauldron",
                "Лабораторная печь" to "lab_furnace",
                "Лаборатория" to "laboratory",
                "Синтезатор кристаллов" to "crystal_synthesizer",
                "Сушилка" to "dryer"
            )
        } else {
            mapOf(
                "Drug Cauldron" to "drug_cauldron",
                "Lab Furnace" to "lab_furnace",
                "Laboratory" to "laboratory",
                "Crystal Synthesizer" to "crystal_synthesizer",
                "Dryer" to "dryer"
            )
        }
        
        // Убираем цветовые коды из названия
        val cleanName = displayName.replace(Regex("§[0-9a-fk-or]"), "")
        for ((name, id) in machineNames) {
            if (cleanName.contains(name)) {
                return id
            }
        }
        
        // Маппинг ингредиентов (из getIngredientsItems)
        val ingredients = mapOf(
            "gas_canister" to "gas_canister",
            "phosphor" to "phosphor",
            "acid" to "acid",
            "lumin_powder" to "lumin_powder",
            "phenethylamine" to "phenethylamine",
            "potassium_iodide" to "potassium_iodide",
            "six_apa" to "six_apa",
            "ephedrine" to "ephedrine",
            "salicylic_acid" to "salicylic_acid",
            "cephalosporin" to "cephalosporin",
            "dextromethorphan" to "dextromethorphan",
            "pseudoephedrine" to "pseudoephedrine",
            "isopropyl_alcohol" to "isopropyl_alcohol",
            "gaba_acid" to "gaba_acid",
            "fertilizer" to "fertilizer",
            "growth_accelerator" to "growth_accelerator",
            "chemical_fertilizer" to "chemical_fertilizer"
        )
        
        // Маппинг семян (из getSeedsItems) - используем правильные ID
        val seeds = listOf(
            "afganka_seeds", "poppy_seeds", "coca_seeds", "tobacco_seeds",
            "marijuana_ogkush_seeds", "marijuana_ak47_seeds", 
            "marijuana_whitewidow_seeds", "marijuana_purple_rider_seeds"
        )
        
        // Пытаемся найти ID через ItemRegistry по типу материала и другим признакам
        // Для простоты, если это не механизм, используем оригинальный предмет
        // Но лучше попробовать получить ID из PDC или других метаданных
        val material = item.type
        val itemId = plugin.items.readId(item)
        if (itemId != null) {
            return itemId
        }
        
        // Если не удалось определить, возвращаем null
        return null
    }
    
    /**
     * Декорирует механизм с правильным названием и lore (как при выпадении)
     */
    private fun decorateMachine(stack: ItemStack?, machineId: String, ru: Boolean): ItemStack? {
        if (stack == null) return null
        val meta = stack.itemMeta
        if (meta != null) {
            val (title, description) = when (machineId) {
                "drug_cauldron" -> (if (ru) "Котёл" else "Cauldron") to (if (ru) "Механизм для смешивания компонентов" else "Machine for mixing components")
                "lab_furnace" -> (if (ru) "Лабораторная печь" else "Lab Furnace") to (if (ru) "Механизм для сушки веществ" else "Machine for drying substances")
                "laboratory" -> (if (ru) "Лаборатория" else "Laboratory") to (if (ru) "Механизм для нагрева и кристаллизации" else "Machine for heating and crystallizing")
                "crystal_synthesizer" -> (if (ru) "Синтезатор кристаллов" else "Crystal Synthesizer") to (if (ru) "Механизм для синтеза кристаллов" else "Machine for crystal synthesis")
                "dryer" -> (if (ru) "Сушилка" else "Dryer") to (if (ru) "Механизм для сушки растений" else "Machine for drying plants")
                "mixing_station" -> (if (ru) "Станция Смешивания" else "Mixing Station") to (if (ru) "Механизм для смешивания лекарств" else "Machine for mixing drugs")
                "brick_press" -> (if (ru) "Брик-пресс" else "Brick Press") to (if (ru) "Механизм для прессования лекарств в кирпичи" else "Machine for pressing marijuana buds into hashish bricks")
                "growbox" -> (if (ru) "Гроубокс" else "Growbox") to (if (ru) "Механизм для выращивания растений" else "Machine for growing plants")
                else -> return stack
            }
            meta.setDisplayName("${ChatColor.GOLD}$title")
            meta.lore = listOf("${ChatColor.GRAY}$description")
            stack.itemMeta = meta
        }
        return stack
    }
}

