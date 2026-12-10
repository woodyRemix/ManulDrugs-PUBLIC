package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.cartel.CartelManager
import me.manulcraft.manuldrugs.v2.engine.DrugsEngineV2
import me.manulcraft.manuldrugs.v2.model.PlayerDrugState
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import java.util.*

class MainMenuGui(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val engine: DrugsEngineV2,
    private val cartelManager: CartelManager?,
    private val config: MainMenuConfig,
    private val growerRankManager: me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRankManager?
) : Listener {
    
    val ranksMenuGui = RanksMenuGui(plugin, cartelManager, growerRankManager)

    private class Holder : InventoryHolder {
        lateinit var inv: Inventory
        override fun getInventory(): Inventory = inv
    }

    fun open(player: Player) {
        val holder = Holder()
        val title = config.mainMenu.title.replace("{player}", player.name)
        val inv = Bukkit.createInventory(holder, config.mainMenu.size, Color.cc(title))
        holder.inv = inv
        
        fillBackground(inv)
        placeCategoryPapers(inv, player)
        placeMenuItems(inv, player)
        placePlayerHead(inv, player)
        
        player.openInventory(inv)
    }

    private fun fillBackground(inv: Inventory) {
        val bg = config.mainMenu.background
        val material = try {
            Material.valueOf(bg.material)
        } catch (e: IllegalArgumentException) {
            Material.BLUE_STAINED_GLASS_PANE
        }
        
        val filler = ItemStack(material)
        val meta = filler.itemMeta
        meta?.setDisplayName(" ")
        meta?.lore = null
        filler.itemMeta = meta
        
        val slots = if (bg.fillAll) {
            (0 until inv.size).toList()
        } else {
            bg.slots ?: emptyList()
        }
        
        for (slot in slots) {
            inv.setItem(slot, filler.clone())
        }
    }

    private fun placeCategoryPapers(inv: Inventory, player: Player) {
        val st = engine.loadState(player.uniqueId)
        val cfg = plugin.drugsConfigV2
        
        for ((catKey, catConfig) in config.mainMenu.categories) {
            // Считаем по количеству items в конфиге категории, а не по группам
            val categoryMenu = config.categoryMenus[catKey]
            val total = categoryMenu?.items?.size ?: 0
            val unlocked = if (categoryMenu != null) {
                categoryMenu.items.count { item ->
                    val substanceKey = try {
                        me.manulcraft.manuldrugs.v2.model.SubstanceKey(item.substanceKey.lowercase())
                    } catch (e: Exception) {
                        null
                    }
                    substanceKey != null && st.unlockedSubstances.contains(substanceKey)
                }
            } else {
                0
            }
            val percent = if (total > 0) ((unlocked.toDouble() / total.toDouble()) * 100.0).toInt() else 0
            
            val material = try {
                Material.valueOf(catConfig.material)
            } catch (e: IllegalArgumentException) {
                Material.PAPER
            }
            
            val paper = ItemStack(material)
            val meta = paper.itemMeta
            meta?.setDisplayName("${org.bukkit.ChatColor.GOLD}Категория: ${org.bukkit.ChatColor.WHITE}${catConfig.displayName}")
            
            // Применяем текстуру, если это PLAYER_HEAD и texture указан
            if (meta is SkullMeta && catConfig.texture != null) {
                applyTexture(meta, catConfig.texture)
            }
            
            val lore = if (catConfig.lore != null) {
                // Используем лор из конфига, заменяя плейсхолдеры
                catConfig.lore.map { line ->
                    line.replace("{unlocked}", unlocked.toString())
                        .replace("{total}", total.toString())
                        .replace("{percent}", percent.toString())
                }
            } else if (catConfig.comingSoon) {
                listOf("${org.bukkit.ChatColor.RED}COMING SOON")
            } else {
                listOf(
                    "${org.bukkit.ChatColor.GRAY}Открыто веществ: ${org.bukkit.ChatColor.WHITE}$unlocked${org.bukkit.ChatColor.GRAY}/${org.bukkit.ChatColor.WHITE}$total ${org.bukkit.ChatColor.GRAY}($percent%)"
                )
            }
            meta?.lore = lore.map { Color.cc(it) }
            meta?.setCustomModelData(catConfig.modelData)
            // Устанавливаем itemMeta после всех изменений, включая текстуру
            paper.itemMeta = meta
            inv.setItem(catConfig.slot, paper)
        }
    }

    private fun categoryGroups(catKey: String): Set<String> {
        return when (catKey.lowercase()) {
            "natural" -> setOf("marijuana", "opium", "coca", "tobacco")
            "semi" -> setOf("heroin", "cocaine")
            "synthetic" -> setOf("amphetamine", "methamphetamine", "mephedrone", "alpha_pvp", "mdma")
            "psychedelic" -> setOf("lsd", "mushroom")
            else -> emptySet()
        }
    }

    private fun placeMenuItems(inv: Inventory, player: Player) {
        for ((key, itemConfig) in config.mainMenu.items) {
            if (key == "playerHead") continue // Обрабатывается отдельно
            
            val material = try {
                Material.valueOf(itemConfig.material)
            } catch (e: IllegalArgumentException) {
                Material.PAPER
            }
            
            val item = ItemStack(material)
            val meta = item.itemMeta
            meta?.setDisplayName(Color.cc(itemConfig.displayName))
            
            // Применяем текстуру, если это PLAYER_HEAD и texture указан
            if (meta is SkullMeta && itemConfig.texture != null) {
                applyTexture(meta, itemConfig.texture)
            }
            
            meta?.lore = itemConfig.lore.map { Color.cc(it) }
            item.itemMeta = meta
            inv.setItem(itemConfig.slot, item)
        }
    }

    private fun placePlayerHead(inv: Inventory, player: Player) {
        val head = ItemStack(Material.PLAYER_HEAD)
        val meta = head.itemMeta as? SkullMeta ?: return
        meta.owningPlayer = player
        val displayName = config.profile.displayName.replace("{player}", player.name)
        meta.setDisplayName(Color.cc(displayName))
        meta.lore = buildProfileLore(player).map { Color.cc(it) }
        head.itemMeta = meta
        inv.setItem(config.profile.slot, head)
    }

    private fun buildProfileLore(p: Player): List<String> {
        val cfg = plugin.drugsConfigV2
        val st = engine.loadState(p.uniqueId)
        val loreConfig = config.profile.lore ?: ProfileLoreConfig()
        
        val totalSubs = cfg.substances.size
        val unlockedSubs = st.unlockedSubstances.size
        val totalGroups = cfg.groups.size
        val fullyUnlockedGroups = cfg.groups.keys.count { gk ->
            val groups = categoryGroups("natural") + categoryGroups("semi") + categoryGroups("synthetic") + categoryGroups("psychedelic")
            val total = cfg.substances.values.count { it.group.key in groups && it.group == gk }
            val unlocked = st.unlockedSubstances.count { k -> cfg.substances[k]?.group == gk }
            total > 0 && unlocked == total
        }

        val mode = plugin.config.getString("uiV2.statsHighMode", "per_group")!!.lowercase()
        val highLines = if (mode == "active_group") {
            val active = st.groups.values.maxByOrNull { it.lastUseAt }?.group
            val h = if (active != null) st.groups[active]?.high() ?: 0 else 0
            listOf(loreConfig.highItemFormat
                .replace("{name}", active?.key ?: "—")
                .replace("{value}", h.toString()))
        } else {
            cfg.groups.values.sortedBy { it.displayName.lowercase() }.map { g ->
                val h = st.groups[g.key]?.high() ?: 0
                loreConfig.highItemFormat
                    .replace("{name}", g.displayName)
                    .replace("{value}", h.toString())
            }
        }

        fun maxTolDepForCategory(catKey: String): Pair<Int, Int> {
            val groups = categoryGroups(catKey)
            var mt = 0
            var md = 0
            for (gk in cfg.groups.keys) {
                if (gk.key !in groups) continue
                val gs = st.groups[gk] ?: continue
                mt = maxOf(mt, gs.tolerance)
                md = maxOf(md, gs.dependency)
            }
            return mt to md
        }
        val (natTol, natDep) = maxTolDepForCategory("natural")
        val (semiTol, semiDep) = maxTolDepForCategory("semi")
        val (synTol, synDep) = maxTolDepForCategory("synthetic")

        val out = mutableListOf<String>()
        out += loreConfig.highTitle
        out += highLines
        out += loreConfig.unlockedSubsFormat
            .replace("{unlocked}", unlockedSubs.toString())
            .replace("{total}", totalSubs.toString())
        out += loreConfig.unlockedGroupsFormat
            .replace("{unlocked}", fullyUnlockedGroups.toString())
            .replace("{total}", totalGroups.toString())
        out += loreConfig.separator
        out += loreConfig.tolDepTitle
        
        // Категории
        val categories = listOf("natural", "semi", "synthetic")
        val tolDepValues = listOf(natTol to natDep, semiTol to semiDep, synTol to synDep)
        categories.forEachIndexed { index, catKey ->
            val (tol, dep) = tolDepValues[index]
            val color = loreConfig.categoryColors[catKey] ?: "&7"
            val name = loreConfig.categoryNames[catKey] ?: catKey
            out += loreConfig.tolDepCategoryFormat
                .replace("{color}", color)
                .replace("{name}", name)
                .replace("{tolerance}", tol.toString())
                .replace("{dependency}", dep.toString())
        }
        
        return out
    }

    private fun buildTolDepLore(substanceKeyObj: me.manulcraft.manuldrugs.v2.model.SubstanceKey, st: PlayerDrugState, cfg: me.manulcraft.manuldrugs.v2.model.DrugsConfig): List<String> {
        val substance = cfg.substances[substanceKeyObj] ?: return emptyList()
        val groupKey = substance.group
        val gs = st.groups[groupKey]
        
        val dependency = gs?.dependency ?: 0
        val tolerance = gs?.tolerance ?: 0
        
        val depBars = buildBar(dependency, 10, org.bukkit.ChatColor.RED)
        val tolBars = buildBar(tolerance, 10, org.bukkit.ChatColor.GREEN)
        
        return listOf(
            "",
            "${org.bukkit.ChatColor.GRAY}Зависимость: $depBars &8($dependency/10)",
            "${org.bukkit.ChatColor.GRAY}Толерантность: $tolBars &8($tolerance/10)"
        )
    }
    
    private fun buildBar(value: Int, max: Int, filledColor: org.bukkit.ChatColor): String {
        return Color.buildBar(value, max, filledColor.toString())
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
        event.isCancelled = true

        val player = event.whoClicked as? Player ?: return
        val slot = event.slot
        val title = event.view.title?.let { org.bukkit.ChatColor.stripColor(it) } ?: ""
        
        // Проверяем, это ли подменю категории
        if (title.contains("Категория:")) {
            // Обработка клика в подменю категории
            // Проверяем стрелку назад во всех конфигах категорий
            for (categoryMenu in config.categoryMenus.values) {
                if (slot == categoryMenu.backArrow.slot) {
                    // Стрелка назад - открываем главное меню
                    open(player)
                    return
                }
            }
            // Для других слотов пока ничего не делаем
            return
        }
        
        // Обработка главного меню
        // Проверяем категории
        for ((catKey, catConfig) in config.mainMenu.categories) {
            if (catConfig.slot == slot) {
                // Если кликнули на психоделики - проигрываем звук недовольного жителя и ничего не делаем
                if (catKey == "psychedelic") {
                    player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 1.0f, 1.0f)
                    return
                }
                openCategoryMenu(player, catKey)
                return
            }
        }
        
        // Проверяем элементы меню
        for ((key, itemConfig) in config.mainMenu.items) {
            if (itemConfig.slot == slot) {
                handleItemAction(player, itemConfig.action)
                return
            }
        }
    }
    
    private fun handleItemAction(player: Player, action: ActionConfig) {
        when (action.type) {
            "command" -> {
                player.closeInventory()
                if (action.value != null) {
                    Bukkit.dispatchCommand(player, action.value)
                }
            }
            "message" -> {
                if (action.value != null) {
                    player.sendMessage(Color.cc(action.value))
                }
                player.closeInventory()
            }
            "menu" -> {
                if (action.value == "ranks") {
                    ranksMenuGui.open(player, 1)
                }
            }
            "none" -> {
                // Ничего не делаем
            }
        }
    }
    
    private fun openCategoryMenu(player: Player, categoryKey: String) {
        when (categoryKey.lowercase()) {
            "natural" -> openNaturalCategoryMenu(player)
            "semi" -> openSemiCategoryMenu(player)
            "synthetic" -> openSyntheticCategoryMenu(player)
            else -> {
                // Для других категорий пока открываем старое меню
                player.closeInventory()
                plugin.drugsMenuGui?.open(player)
            }
        }
    }
    
    private fun openNaturalCategoryMenu(player: Player) {
        val categoryMenu = config.categoryMenus["natural"] ?: return
        openCategoryMenuInternal(player, categoryMenu)
    }
    
    private fun openSemiCategoryMenu(player: Player) {
        val categoryMenu = config.categoryMenus["semi"] ?: return
        openCategoryMenuInternal(player, categoryMenu)
    }
    
    private fun openSyntheticCategoryMenu(player: Player) {
        val categoryMenu = config.categoryMenus["synthetic"] ?: return
        openCategoryMenuInternal(player, categoryMenu)
    }
    
    private fun openCategoryMenuInternal(player: Player, categoryMenu: CategoryMenuConfig) {
        val holder = Holder()
        val inv = Bukkit.createInventory(holder, categoryMenu.size, Color.cc(categoryMenu.title))
        holder.inv = inv
        
        // Заполняем фон
        val bg = categoryMenu.background
        val bgMaterial = try {
            Material.valueOf(bg.material)
        } catch (e: IllegalArgumentException) {
            Material.BLUE_STAINED_GLASS_PANE
        }
        val filler = ItemStack(bgMaterial)
        val fillerMeta = filler.itemMeta
        fillerMeta?.setDisplayName(" ")
        filler.itemMeta = fillerMeta
        
        if (bg.fillAll) {
            for (i in 0 until categoryMenu.size) {
                inv.setItem(i, filler.clone())
            }
        } else if (bg.slots != null) {
            for (slot in bg.slots) {
                inv.setItem(slot, filler.clone())
            }
        }
        
        // Получаем состояние игрока для проверки изученности
        val st = engine.loadState(player.uniqueId)
        val cfg = plugin.drugsConfigV2
        
        // Размещаем предметы
        for (itemConfig in categoryMenu.items) {
            val substanceKeyObj = cfg.substances.keys.firstOrNull { it.key == itemConfig.substanceKey }
            val isUnlocked = substanceKeyObj != null && substanceKeyObj in st.unlockedSubstances
            
            val itemStack = if (isUnlocked && substanceKeyObj != null) {
                // Если изучено - показываем нормальный предмет с лором
                val material = try {
                    Material.valueOf(itemConfig.material)
                } catch (e: IllegalArgumentException) {
                    Material.PAPER
                }
                val normalItem = ItemStack(material)
                val meta = normalItem.itemMeta
                meta?.setDisplayName("${org.bukkit.ChatColor.GOLD}${itemConfig.name}")
                meta?.setCustomModelData(itemConfig.modelData)
                // Используем лор из конфига, если указан, иначе генерируем автоматически
                val lore = if (itemConfig.lore != null && itemConfig.lore.isNotEmpty()) {
                    // Используем лор из конфига, добавляя информацию о зависимости и толерантности в конец
                    val tolDepLore = buildTolDepLore(substanceKeyObj, st, cfg)
                    itemConfig.lore.map { Color.cc(it) } + tolDepLore.map { Color.cc(it) }
                } else {
                    // Генерируем автоматически
                    val tolDepLore = buildTolDepLore(substanceKeyObj, st, cfg)
                    tolDepLore.map { Color.cc(it) }
                }
                meta?.lore = lore
                normalItem.itemMeta = meta
                normalItem
            } else {
                // Если не изучено - показываем голову с "???"
                val unknownItem = ItemStack(Material.PLAYER_HEAD)
                val meta = unknownItem.itemMeta as? SkullMeta
                if (meta != null) {
                    applyTexture(meta, categoryMenu.unknownTexture)
                    meta.setDisplayName("${org.bukkit.ChatColor.GRAY}???")
                    meta.lore = listOf(
                        "${org.bukkit.ChatColor.RED}ВЫ ЕЩЕ НЕ ПРОБОВАЛИ",
                        "${org.bukkit.ChatColor.RED}ДАННОЕ ВЕЩЕСТВО!"
                    )
                    unknownItem.itemMeta = meta
                }
                unknownItem
            }
            inv.setItem(itemConfig.slot, itemStack)
        }
        
        // Стрелка назад
        val backArrow = ItemStack(Material.PLAYER_HEAD)
        val arrowMeta = backArrow.itemMeta as? SkullMeta
        if (arrowMeta != null) {
            applyTexture(arrowMeta, categoryMenu.backArrow.texture)
            arrowMeta.setDisplayName("${org.bukkit.ChatColor.GRAY}Назад")
            backArrow.itemMeta = arrowMeta
        }
        inv.setItem(categoryMenu.backArrow.slot, backArrow)
        
        player.openInventory(inv)
    }

    

    @EventHandler
    fun onDrag(event: InventoryDragEvent) {
        if (event.view.topInventory.holder is Holder) {
            event.isCancelled = true
        }
    }
}
