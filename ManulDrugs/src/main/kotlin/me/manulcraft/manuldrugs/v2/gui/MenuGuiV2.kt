package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.engine.DrugsEngineV2
import me.manulcraft.manuldrugs.v2.model.DrugGroupKey
import me.manulcraft.manuldrugs.v2.model.SubstanceKey
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.inventory.meta.SkullMeta

class MenuGuiV2(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val engine: DrugsEngineV2
) : Listener {
    private val keyType = NamespacedKey(plugin, "md_gui_type")
    private val keyCategory = NamespacedKey(plugin, "md_gui_cat")

    private class Holder : InventoryHolder {
        lateinit var inv: Inventory
        override fun getInventory(): Inventory = inv
    }

    fun openMenu(p: Player) {
        val size = 54 // strict requirement
        val holder = Holder()
        val inv = Bukkit.createInventory(holder, size, Color.cc("&0ManulDrugs"))
        holder.inv = inv
        fillBackground(inv)
        placeProfileHead(inv, p)
        placeCategoryButtons(inv, p)
        p.openInventory(inv)
    }

    private fun openCategory(p: Player, categoryKey: String) {
        val size = 54
        val holder = Holder()
        val inv = Bukkit.createInventory(holder, size, Color.cc("&0ManulDrugs"))
        holder.inv = inv
        fillBackground(inv)
        placeProfileHead(inv, p)

        val backSlot = plugin.config.getInt("uiV2.menu.backSlot", 0).coerceIn(0, 53)
        inv.setItem(backSlot, backButton())

        val groups = categoryGroups(categoryKey)
        val cfg = plugin.drugsConfigV2
        val st = engine.loadState(p.uniqueId)

        val subs = cfg.substances.values
            .filter { it.group.key in groups }
            .sortedBy { it.displayName.lowercase() } // stable

        var slot = 9
        for (sub in subs) {
            while (slot < inv.size && slot in 0..8) slot++
            if (slot >= inv.size) break
            val unlocked = st.unlockedSubstances.contains(sub.key)
            val icon = if (unlocked) {
                items.build(sub.itemId, 1) ?: ItemStack(Material.PAPER)
            } else {
                ItemStack(Material.BARRIER)
            }
            val meta = icon.itemMeta!!
            meta.setDisplayName("§r" + Color.cc("&f${sub.displayName}"))
            if (!unlocked) {
                meta.lore = listOf(
                    "§r" + Color.cc("&cНе открыто"),
                    "§r" + Color.cc("&7Употреби один раз, чтобы открыть")
                )
            } else {
                val groupCfg = cfg.groups[sub.group]
                val catName = categoryDisplayName(categoryKey)
                meta.lore = listOf(
                    "§r" + Color.cc("&7Категория: &f$catName"),
                    "§r" + Color.cc("&7Семейство: &f${groupCfg?.displayName ?: sub.group.key}"),
                    "§r" + Color.cc("&7Статус: &aОткрыто")
                )
            }
            meta.persistentDataContainer.set(keyType, PersistentDataType.STRING, "sub")
            meta.persistentDataContainer.set(keyCategory, PersistentDataType.STRING, categoryKey)
            icon.itemMeta = meta
            inv.setItem(slot, icon)
            slot++
        }

        p.openInventory(inv)
    }

    private fun fillBackground(inv: Inventory) {
        val pane = ItemStack(Material.BLUE_STAINED_GLASS_PANE)
        val meta = pane.itemMeta!!
        meta.setDisplayName("§r ")
        meta.lore = null
        pane.itemMeta = meta
        for (i in 0 until inv.size) inv.setItem(i, pane)
    }

    private fun placeProfileHead(inv: Inventory, p: Player) {
        val slot = plugin.config.getInt("uiV2.menu.headSlot", 4).coerceIn(0, 53)
        val head = ItemStack(Material.PLAYER_HEAD)
        val meta = head.itemMeta as SkullMeta
        meta.owningPlayer = p
        meta.setDisplayName("§r" + Color.cc("&e${p.name}"))
        meta.lore = buildProfileLore(p).map { "§r" + Color.cc(it) }
        head.itemMeta = meta
        inv.setItem(slot, head)
    }

    private fun placeCategoryButtons(inv: Inventory, p: Player) {
        val cfg = plugin.drugsConfigV2
        val st = engine.loadState(p.uniqueId)
        val categories = listOf("natural", "semi", "synthetic")

        for (cat in categories) {
            val slot = plugin.config.getInt("uiV2.menu.categorySlots.$cat", 22).coerceIn(9, 53)
            val matName = plugin.config.getString("uiV2.menu.categoryIcons.$cat.material", "BOOK")!!
            val mat = Material.matchMaterial(matName) ?: Material.BOOK
            val name = plugin.config.getString("uiV2.menu.categoryIcons.$cat.name", cat.uppercase())!!

            val groups = categoryGroups(cat)
            val total = cfg.substances.values.count { it.group.key in groups }
            val unlocked = st.unlockedSubstances.count { k -> cfg.substances[k]?.group?.key in groups }
            val percent = if (total <= 0) 0 else ((unlocked.toDouble() / total.toDouble()) * 100.0).toInt()

            val it = ItemStack(mat)
            val meta = it.itemMeta!!
            meta.setDisplayName("§r" + Color.cc(name))
            meta.lore = listOf(
                "§r" + Color.cc("&7Открыто: &f$unlocked&7/&f$total"),
                "§r" + Color.cc("&7Открыто: &f$percent&7%")
            )
            meta.persistentDataContainer.set(keyType, PersistentDataType.STRING, "cat")
            meta.persistentDataContainer.set(keyCategory, PersistentDataType.STRING, cat)
            it.itemMeta = meta
            inv.setItem(slot, it)
        }
    }

    private fun backButton(): ItemStack {
        val it = ItemStack(Material.ARROW)
        val meta = it.itemMeta!!
        meta.setDisplayName("§r" + Color.cc(plugin.msg("uiV2.backName").ifEmpty { "&eНазад" }))
        meta.persistentDataContainer.set(keyType, PersistentDataType.STRING, "back")
        it.itemMeta = meta
        return it
    }

    private fun categoryGroups(categoryKey: String): Set<String> {
        val list = plugin.config.getStringList("uiV2.categoryMap.${categoryKey.lowercase()}")
        return list.map { it.lowercase() }.toSet()
    }

    private fun categoryDisplayName(categoryKey: String): String {
        val cfgName = plugin.config.getString("uiV2.menu.categoryIcons.${categoryKey.lowercase()}.name")
        return Color.cc(cfgName ?: categoryKey)
    }

    private fun buildProfileLore(p: Player): List<String> {
        val cfg = plugin.drugsConfigV2
        val st = engine.loadState(p.uniqueId)

        val totalSubs = cfg.substances.size
        val unlockedSubs = st.unlockedSubstances.size
        val totalGroups = cfg.groups.size
        val fullyUnlockedGroups = cfg.groups.keys.count { gk ->
            val total = cfg.substances.values.count { it.group == gk }
            val unlocked = st.unlockedSubstances.count { k -> cfg.substances[k]?.group == gk }
            total > 0 && unlocked == total
        }

        val mode = plugin.config.getString("uiV2.statsHighMode", "per_group")!!.lowercase()
        val highLines = if (mode == "active_group") {
            val active = st.groups.values.maxByOrNull { it.lastUseAt }?.group
            val h = if (active != null) st.groups[active]?.high() ?: 0 else 0
            listOf("&8• &f${active?.key ?: "—"}&7: &f$h&7/&f10")
        } else {
            cfg.groups.values.sortedBy { it.displayName.lowercase() }.map { g ->
                val h = st.groups[g.key]?.high() ?: 0
                "&8• &f${g.displayName}&7: &f$h&7/&f10"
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
        out += "&7Текущий кайф (High):"
        out += highLines
        out += "&7Открыто лекарств: &f$unlockedSubs&7/&f$totalSubs"
        out += "&7Полностью открыто семейств: &f$fullyUnlockedGroups&7/&f$totalGroups"
        out += "&8—"
        out += "&7Tol/Dep (категории):"
        out += "&8• &aНатуральные&7: &e$natTol&7 / &c$natDep"
        out += "&8• &6Полусинт&7: &e$semiTol&7 / &c$semiDep"
        out += "&8• &dСинтетика&7: &e$synTol&7 / &c$synDep"
        return out
    }

    @EventHandler
    fun onClick(e: InventoryClickEvent) {
        // Cancel ANY interaction inside our GUI to prevent taking panes/head/dupes.
        if (e.view.topInventory.holder !is Holder) return
        e.isCancelled = true

        val p = e.whoClicked as? Player ?: return
        val it = e.currentItem ?: return
        val meta = it.itemMeta ?: return
        val type = meta.persistentDataContainer.get(keyType, PersistentDataType.STRING) ?: return
        when (type) {
            "cat" -> {
                val cat = meta.persistentDataContainer.get(keyCategory, PersistentDataType.STRING) ?: return
                openCategory(p, cat)
            }
            "back" -> openMenu(p)
            "sub" -> {
                // do nothing for now; UI only
                p.sendMessage(Color.cc("&7(Инфо-карточка вещества пока не реализована)"))
            }
        }
    }

    @EventHandler
    fun onDrag(e: InventoryDragEvent) {
        if (e.view.topInventory.holder !is Holder) return
        e.isCancelled = true
    }

    fun isUnlocked(uuid: java.util.UUID, sub: SubstanceKey): Boolean =
        engine.loadState(uuid).unlockedSubstances.contains(sub)
}


