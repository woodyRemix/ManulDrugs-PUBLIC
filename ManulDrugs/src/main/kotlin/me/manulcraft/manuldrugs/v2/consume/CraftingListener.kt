package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.engine.SubstanceIndex
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import me.manulcraft.manuldrugs.v2.model.SubstanceKey
import org.bukkit.Material
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack

class CraftingListener(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val substances: SubstanceIndex,
    private val pdc: ConsumePdc,
    private val cfg: UseMethodsConfig,
    private val factory: MethodItemFactory,
    private val cropItemFactory: me.manulcraft.manuldrugs.v2.crops.CropItemFactory? = null
) : Listener {

    private enum class CustomRecipeId {
        // Все крафты удалены
    }

    private data class Match(val id: CustomRecipeId, val result: ItemStack)
    
    // Anti-dupe: track pending return-items to prevent double execution
    private val pendingReturns = HashMap<java.util.UUID, MutableSet<Int>>()

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = false)
    fun onPrepare(e: PrepareItemCraftEvent) {
        val inv = e.inventory as? CraftingInventory ?: return
        val m = inv.matrix
        val match = match(m) ?: return
        // Always provide a fresh clone to avoid any shared mutable state edge cases.
        val resultItem = match.result.clone()
        
        // Устанавливаем результат в следующем тике, чтобы другие обработчики не перезаписали его
        org.bukkit.Bukkit.getScheduler().runTask(plugin, Runnable {
            // Проверяем, что инвентарь все еще существует и матрица не изменилась
            if (inv.viewers.isEmpty()) return@Runnable
            val currentMatrix = inv.matrix
            // Проверяем, что матрица все еще соответствует нашему рецепту
            val currentMatch = match(currentMatrix)
            if (currentMatch?.id == match.id) {
                inv.result = resultItem.clone()
            }
        })
        
        // Также устанавливаем сразу, на случай если следующий тик не сработает
        inv.result = resultItem
    }

    @EventHandler
    fun onCraft(e: CraftItemEvent) {
        val inv = e.inventory as? CraftingInventory ?: return
        val who = e.whoClicked
        val p = who as? org.bukkit.entity.Player ?: return

        val match = match(inv.matrix) ?: return

        // Anti-dupe: these recipes are dynamic and/or have return-items.
        val click = e.click
        val action = e.action
        val hotbar = e.hotbarButton
        if (
            e.isShiftClick ||
            click == ClickType.NUMBER_KEY ||
            click == ClickType.SWAP_OFFHAND ||
            hotbar >= 0 ||
            action == InventoryAction.MOVE_TO_OTHER_INVENTORY ||
            action == InventoryAction.HOTBAR_SWAP ||
            action == InventoryAction.HOTBAR_MOVE_AND_READD
        ) {
            e.isCancelled = true
            val msg = plugin.msg("craftShiftBlocked").ifBlank { "&cКрафт через Shift запрещён для этого рецепта." }
            p.sendMessage(Color.cc(msg))
            return
        }

        // Note: Bukkit automatically consumes ingredients for custom recipes.

    }

    private fun match(matrix: Array<ItemStack?>): Match? {
        // Все крафты удалены
        return null
    }

    @EventHandler
    fun onDrag(e: InventoryDragEvent) {
        val inv = e.inventory as? CraftingInventory ?: return
        if (match(inv.matrix) == null) return
        // Drag-crafting can bypass some click-based protections -> cancel entirely.
        e.isCancelled = true
    }

    private fun substancesByDrugId(drugId: String): me.manulcraft.manuldrugs.v2.model.DrugSubstanceConfig? {
        val k = runCatching { SubstanceKey(drugId.lowercase()) }.getOrNull() ?: return null
        return plugin.drugsConfigV2.substances[k]
    }

    private fun isPlainCigarette(st: ItemStack?): Boolean {
        if (st == null) return false
        val itemId = items.readId(st) ?: return false
        return itemId.equals(cfg.itemIds.cigaretteBaseItemId, true)
    }

    private fun normalizeToTopLeft2x2(matrix: Array<ItemStack?>): Array<ItemStack?>? {
        return when (matrix.size) {
            4 -> arrayOf(matrix[0], matrix[1], matrix[2], matrix[3])
            9 -> {
                // Require non-2x2 slots empty to match "inventory craft" layout.
                val extraIdx = listOf(2, 5, 6, 7, 8)
                if (extraIdx.any { (matrix[it] != null && matrix[it]!!.type != Material.AIR) }) return null
                arrayOf(matrix[0], matrix[1], matrix[3], matrix[4])
            }
            else -> null
        }
    }
}

