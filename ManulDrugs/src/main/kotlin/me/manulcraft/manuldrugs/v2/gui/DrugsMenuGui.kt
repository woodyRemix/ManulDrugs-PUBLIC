package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.engine.DrugsEngineV2
import me.manulcraft.manuldrugs.v2.model.DrugSubstanceConfig
import me.manulcraft.manuldrugs.v2.model.PlayerDrugState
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

class DrugsMenuGui(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val engine: DrugsEngineV2,
    private val menu: DrugsMenuConfig
) : Listener {

    private class Holder : InventoryHolder {
        lateinit var inv: Inventory
        override fun getInventory(): Inventory = inv
    }

    fun open(p: Player) {
        if (!p.hasPermission("manuldrugs.drugs")) {
            p.sendMessage(Color.cc(plugin.msg("noPerm")))
            return
        }
        val holder = Holder()
        val inv = Bukkit.createInventory(holder, menu.size, Color.cc(menu.title))
        holder.inv = inv
        fillBackground(inv)

        val st = engine.loadState(p.uniqueId)
        val byCategory = groupByCategory(plugin.drugsConfigV2.substances.values.toList())

        for (cat in menu.categoryOrder) {
            val slots = menu.slotsByCategory[cat].orEmpty()
            val subs = byCategory[cat].orEmpty().sortedBy { it.displayName.lowercase() }
            var idx = 0
            for (slot in slots) {
                if (idx >= subs.size) break
                val sub = subs[idx++]
                val unlocked = st.unlockedSubstances.contains(sub.key)
                inv.setItem(slot, buildDrugItem(st, sub, cat, unlocked))
            }
            if (idx < subs.size) {
                plugin.logger.warning("[drugs-menu] Category '$cat': not enough slots (${slots.size}) for ${subs.size} substances (skipped ${subs.size - idx}).")
            }
        }

        p.openInventory(inv)
    }

    private fun fillBackground(inv: Inventory) {
        val bgMatName = menu.backgroundMaterial ?: return
        val mat = Material.matchMaterial(bgMatName) ?: return
        val pane = ItemStack(mat)
        val meta = pane.itemMeta
        if (meta != null) {
            meta.setDisplayName("§r" + Color.cc(menu.backgroundName))
            meta.lore = null
            pane.itemMeta = meta
        }
        for (i in 0 until inv.size) inv.setItem(i, pane)
    }

    private fun groupByCategory(subs: List<DrugSubstanceConfig>): Map<String, List<DrugSubstanceConfig>> {
        val out = linkedMapOf<String, MutableList<DrugSubstanceConfig>>()
        for (s in subs) {
            val cat = resolveCategoryKey(s)
            out.getOrPut(cat) { mutableListOf() }.add(s)
        }
        return out
    }

    private fun resolveCategoryKey(sub: DrugSubstanceConfig): String {
        // 1) per-substance explicit category
        sub.category?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { return normalizeCategoryKey(it) }
        // 2) menu.yml mapping by group
        menu.categoryMapByGroup[sub.group.key]?.takeIf { it.isNotBlank() }?.let { return normalizeCategoryKey(it) }
        // 3) group config category from substances.yml groups.<group>.category
        val groupCat = plugin.drugsConfigV2.groups[sub.group]?.category?.trim().orEmpty()
        if (groupCat.isNotBlank()) return normalizeCategoryKey(groupCat)
        return "synthetic"
    }

    private fun normalizeCategoryKey(raw: String): String {
        val s = raw.lowercase()
        val key = when {
            s == "natural" || s.contains("натурал") -> "natural"
            s == "semi" || s.contains("полусин") || s.contains("semi") -> "semi"
            s == "synthetic" || s.contains("синтет") -> "synthetic"
            else -> s
        }
        // Strictly keep 3 categories in GUI: anything unknown goes to synthetic.
        return if (key in setOf("natural", "semi", "synthetic")) key else "synthetic"
    }

    private fun categoryDisplayName(catKey: String): String =
        menu.categoryDisplayNames[catKey.lowercase()] ?: catKey

    private fun buildDrugItem(st: PlayerDrugState, sub: DrugSubstanceConfig, categoryKey: String, unlocked: Boolean): ItemStack {
        val lockedMat = Material.matchMaterial(menu.lockedMaterial) ?: Material.BARRIER
        val stack = if (unlocked) {
            items.build(sub.itemId, 1) ?: ItemStack(Material.PAPER)
        } else {
            ItemStack(lockedMat)
        }
        val meta = stack.itemMeta ?: return stack

        val tol = st.groups[sub.group]?.tolerance ?: 0
        val dep = st.groups[sub.group]?.dependency ?: 0
        val noneSubtype = plugin.msg("drugsMenu.placeholders.noneSubtype").ifEmpty { "—" }

        val placeholders = linkedMapOf<String, String>()
        placeholders["{drug_name}"] = sub.displayName
        placeholders["{category}"] = categoryDisplayName(categoryKey)
        placeholders["{subtype}"] = sub.subtype ?: noneSubtype
        placeholders["{tol_value}"] = tol.toString()
        placeholders["{dep_value}"] = dep.toString()
        placeholders["{tol_bar}"] = buildBar("drugsMenu.bar.tol", tol)
        placeholders["{dep_bar}"] = buildBar("drugsMenu.bar.dep", dep)

        val nameKey = if (unlocked) "drugsMenu.templates.unlocked.name" else "drugsMenu.templates.locked.name"
        val loreKey = if (unlocked) "drugsMenu.templates.unlocked.lore" else "drugsMenu.templates.locked.lore"

        val rawName = plugin.msg(nameKey).ifEmpty { sub.displayName }
        meta.setDisplayName("§r" + Color.cc(applyPlaceholders(rawName, placeholders)))

        val rawLore = plugin.messages.list(loreKey)
        meta.lore = rawLore.map { "§r" + Color.cc(applyPlaceholders(it, placeholders)) }
        stack.itemMeta = meta
        return stack
    }

    private fun applyPlaceholders(text: String, map: Map<String, String>): String {
        var out = text
        for ((k, v) in map) out = out.replace(k, v)
        return out
    }

    private fun buildBar(prefix: String, value010: Int): String {
        val len = plugin.msg("$prefix.length").toIntOrNull()?.coerceIn(1, 20) ?: 10
        val v = value010.coerceIn(0, 10).coerceIn(0, len)
        val filledChar = plugin.msg("$prefix.filledChar").ifEmpty { "I" }
        val emptyChar = plugin.msg("$prefix.emptyChar").ifEmpty { "I" }
        val filledColor = plugin.msg("$prefix.filledColor").ifEmpty { "&a" }
        val emptyColor = plugin.msg("$prefix.emptyColor").ifEmpty { "&7" }
        return Bars.bar010(v, len, filledChar, emptyChar, filledColor, emptyColor)
    }

    @EventHandler
    fun onClick(e: InventoryClickEvent) {
        val holder = e.view.topInventory.holder
        if (holder !is Holder) return
        e.isCancelled = true
        val p = e.whoClicked as? Player ?: return
        if (menu.clickEnabled) {
            p.sendMessage(Color.cc(menu.clickMessage))
        }
    }

    @EventHandler
    fun onDrag(e: InventoryDragEvent) {
        if (e.view.topInventory.holder !is Holder) return
        e.isCancelled = true
    }
}


