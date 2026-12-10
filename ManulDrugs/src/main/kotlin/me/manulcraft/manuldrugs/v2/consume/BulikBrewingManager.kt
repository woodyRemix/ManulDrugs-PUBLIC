package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import org.bukkit.Bukkit
import org.bukkit.Sound
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerItemHeldEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.ItemStack
import java.util.UUID
import kotlin.random.Random

class BulikBrewingManager(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cfg: UseMethodsConfig,
    private val pdc: ConsumePdc,
    private val consume: ConsumeService,
    private val factory: MethodItemFactory
) : Listener {

    private data class Session(
        val uuid: UUID,
        val slot: Int,
        val drugId: String,
        val startedAtMs: Long,
        val durationSec: Int,
        val taskId: Int,
        val actionBarTaskId: Int
    )

    private val sessions = HashMap<UUID, Session>()

    fun startLighting(p: org.bukkit.entity.Player, inHand: ItemStack) {
        if (sessions.containsKey(p.uniqueId)) {
            p.sendMessage(Color.cc(plugin.msg("bulikAlreadyBrewing").ifBlank { "&cТы уже зажигаешь булик." }))
            return
        }

        val meta = inHand.itemMeta ?: return
        val c = meta.persistentDataContainer
        val method = pdc.getString(c, pdc.keyMethod) ?: return
        val state = pdc.getString(c, pdc.keyState) ?: return
        if (method != ConsumeMethodKey.BULIK.name.lowercase()) return
        if (state != ConsumeItemState.FILLED.name.lowercase()) return
        val drugId = pdc.getString(c, pdc.keyDrug) ?: return

        // Проверяем зажигалку
        val substance = consume.resolveSubstanceByDrugId(drugId) ?: return
        val ctx = consume.buildContext(ConsumeMethodKey.BULIK, substance)
        val req = ctx.requiredItemId
        if (req != null && req.isNotBlank() && !consume.hasRequiredItem(p, req)) {
            p.sendMessage(Color.cc(plugin.msg("needLighter").ifEmpty { "&cНужна зажигалка." }))
            return
        }

        val spec = cfg.methods[ConsumeMethodKey.BULIK] ?: MethodSpec()
        val duration = spec.brewSeconds.coerceAtLeast(15) // По ТЗ: 15 секунд

        // Меняем состояние на BREWING и обновляем предмет (POTION 1011)
        val sub = consume.resolveSubstanceByDrugId(drugId) ?: return
        val brewingBulik = factory.buildBulikBrewing(sub)
        brewingBulik.amount = inHand.amount
        p.inventory.setItemInMainHand(brewingBulik)

        val slot = p.inventory.heldItemSlot
        val start = System.currentTimeMillis()

        // Звук при начале зажигания
        p.playSound(p.location, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 1f)

        // Задача для обновления action bar и проверки времени
        val taskId = Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            val s = sessions[p.uniqueId] ?: return@Runnable
            val now = System.currentTimeMillis()
            val elapsed = ((now - s.startedAtMs) / 1000.0).coerceAtLeast(0.0)
            val remaining = (s.durationSec - elapsed).coerceAtLeast(0.0)
            
            if (!p.isOnline) {
                cancel(p.uniqueId, reasonKey = "bulikCancelled")
                return@Runnable
            }
            
            // Must keep holding same slot + same item
            if (p.inventory.heldItemSlot != s.slot) {
                cancel(p.uniqueId, reasonKey = "bulikCancelledSwitchSlot")
                return@Runnable
            }
            val cur = p.inventory.itemInMainHand
            if (!isSameBrewingBulik(cur, s.drugId)) {
                cancel(p.uniqueId, reasonKey = "bulikCancelled")
                return@Runnable
            }

            if (remaining <= 0) {
                finish(p.uniqueId)
            } else {
                // Звук во время зажигания (каждые 2 секунды)
                if ((elapsed.toInt() % 2) == 0 && elapsed > 0) {
                    p.playSound(p.location, Sound.BLOCK_FIRE_AMBIENT, 0.5f, 1f)
                }
            }
        }, 1L, 20L).taskId

        // Задача для обновления action bar
        val actionBarTaskId = Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            val s = sessions[p.uniqueId] ?: return@Runnable
            val now = System.currentTimeMillis()
            val elapsed = ((now - s.startedAtMs) / 1000.0).coerceAtLeast(0.0)
            val remaining = (s.durationSec - elapsed).coerceAtLeast(0.0).toInt()
            
            val player = Bukkit.getPlayer(s.uuid) ?: return@Runnable
            if (remaining > 0) {
                val msg = Color.cc("&eВы зажигаете булик. Осталось: &f${remaining} &eсекунд")
                player.sendActionBar(msg)
            }
        }, 0L, 20L).taskId

        sessions[p.uniqueId] = Session(
            uuid = p.uniqueId,
            slot = slot,
            drugId = drugId,
            startedAtMs = start,
            durationSec = duration,
            taskId = taskId,
            actionBarTaskId = actionBarTaskId
        )
    }

    private fun finish(uuid: UUID) {
        val s = sessions[uuid] ?: return
        val p = Bukkit.getPlayer(uuid) ?: run {
            cancel(uuid, reasonKey = "bulikCancelled")
            return
        }

        val sub = consume.resolveSubstanceByDrugId(s.drugId) ?: run {
            cancel(uuid, reasonKey = "bulikCancelled")
            return
        }

        // По ТЗ: при завершении ENTITY_CAT_HISS и block.fire.extinguish, затем применяем эффекты
        p.playSound(p.location, Sound.ENTITY_CAT_HISS, 1f, 1f)
        p.playSound(p.location, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 1f)

        // Call engine consume now; return item only AFTER darkness delay + effects applied (postSuccess).
        val spec = cfg.methods[ConsumeMethodKey.BULIK] ?: MethodSpec()
        val ctx = consume.buildContext(ConsumeMethodKey.BULIK, sub).copy(
            postSuccess = {
                // Уменьшаем количество на 1 и добавляем пустую бульку (как колба/бонг/шприц)
                val current = p.inventory.itemInMainHand
                val currentAmount = current.amount
                val emptyBulik = factory.buildBulikEmpty()
                
                if (currentAmount == 1) {
                    // Если была 1 булька - заменяем на пустую
                    p.inventory.setItemInMainHand(emptyBulik)
                } else {
                    // Если больше 1 - уменьшаем на 1 и добавляем пустую
                    current.amount = currentAmount - 1
                    p.inventory.setItemInMainHand(current)
                    p.inventory.addItem(emptyBulik)
                }
            }
        )
        val ok = consume.consumeDrug(p, s.drugId, ConsumeMethodKey.BULIK, ctx)
        if (!ok) {
            cancel(uuid, reasonKey = "bulikCancelled")
            return
        }

        end(uuid)
    }

    private fun cancel(uuid: UUID, reasonKey: String) {
        val p = Bukkit.getPlayer(uuid)
        if (p != null) {
            val msg = plugin.msg(reasonKey).ifBlank { "&cДействие отменено." }
            p.sendMessage(Color.cc(msg))
            // Возвращаем булик в состояние FILLED, если он был в состоянии BREWING
            val cur = p.inventory.itemInMainHand
            val meta = cur?.itemMeta
            if (meta != null) {
                val c = meta.persistentDataContainer
                val state = pdc.getString(c, pdc.keyState)
                if (state == ConsumeItemState.BREWING.name.lowercase()) {
                    val drugId = pdc.getString(c, pdc.keyDrug)
                    if (drugId != null) {
                        val sub = consume.resolveSubstanceByDrugId(drugId)
                        if (sub != null) {
                            // Получаем качество и чистоту из текущего булика (если они есть)
                            val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
                            val purityKey = org.bukkit.NamespacedKey(plugin, "purity")
                            val qualityStr = c.get(qualityKey, org.bukkit.persistence.PersistentDataType.STRING)
                            val purity = c.get(purityKey, org.bukkit.persistence.PersistentDataType.DOUBLE)
                            val quality = qualityStr?.let {
                                try {
                                    me.manulcraft.manuldrugs.v2.crops.Quality.valueOf(it)
                                } catch (e: IllegalArgumentException) {
                                    null
                                }
                            }
                            val filledBulik = factory.buildBulikFilled(sub, quality, purity)
                            filledBulik.amount = cur.amount
                            p.inventory.setItemInMainHand(filledBulik)
                        }
                    }
                }
            }
        }
        end(uuid)
    }

    private fun end(uuid: UUID) {
        val s = sessions.remove(uuid) ?: return
        try { Bukkit.getScheduler().cancelTask(s.taskId) } catch (_: Throwable) {}
        try { Bukkit.getScheduler().cancelTask(s.actionBarTaskId) } catch (_: Throwable) {}
    }

    private fun isSameBrewingBulik(st: ItemStack?, drugId: String): Boolean {
        val meta = st?.itemMeta ?: return false
        val c = meta.persistentDataContainer
        return pdc.getString(c, pdc.keyType) == "method_item" &&
            pdc.getString(c, pdc.keyMethod) == ConsumeMethodKey.BULIK.name.lowercase() &&
            pdc.getString(c, pdc.keyState) == ConsumeItemState.BREWING.name.lowercase() &&
            pdc.getString(c, pdc.keyDrug) == drugId.lowercase()
    }

    @EventHandler
    fun onSlotChange(e: PlayerItemHeldEvent) {
        if (!sessions.containsKey(e.player.uniqueId)) return
        if (e.newSlot != sessions[e.player.uniqueId]!!.slot) {
            cancel(e.player.uniqueId, reasonKey = "bulikCancelledSwitchSlot")
        }
    }

    @EventHandler
    fun onDrop(e: PlayerDropItemEvent) {
        if (!sessions.containsKey(e.player.uniqueId)) return
        e.isCancelled = true
    }

    @EventHandler
    fun onInvClick(e: InventoryClickEvent) {
        val p = e.whoClicked as? org.bukkit.entity.Player ?: return
        if (!sessions.containsKey(p.uniqueId)) return
        e.isCancelled = true
    }

    @EventHandler
    fun onQuit(e: PlayerQuitEvent) {
        if (sessions.containsKey(e.player.uniqueId)) end(e.player.uniqueId)
    }

    @EventHandler
    fun onDeath(e: PlayerDeathEvent) {
        if (sessions.containsKey(e.entity.uniqueId)) end(e.entity.uniqueId)
    }
}


