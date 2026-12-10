package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import me.manulcraft.manuldrugs.v2.model.SubstanceKey
import me.manulcraft.manuldrugs.v2.persistence.PlacedDeviceRepository
import me.manulcraft.manuldrugs.v2.persistence.VodnikDeviceRecord
import me.manulcraft.manuldrugs.v2.persistence.VodnikDeviceState
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import java.util.UUID
import kotlin.math.floor

class PlaceableVodnikManager(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val cfg: UseMethodsConfig,
    private val pdc: ConsumePdc,
    private val factory: MethodItemFactory,
    private val consume: ConsumeService,
    private val repo: PlacedDeviceRepository
) : Listener {

    private val records = HashMap<UUID, VodnikDeviceRecord>()
    private var reconcileTaskId: Int? = null

    fun start() {
        repo.loadVodnikAll().forEach { records[it.deviceId] = it }
        // Spawn for already-loaded chunks
        for (rec in records.values) {
            val w = Bukkit.getWorld(rec.world) ?: continue
            val cx = floor(rec.x / 16.0).toInt()
            val cz = floor(rec.z / 16.0).toInt()
            if (w.isChunkLoaded(cx, cz)) ensureSpawned(rec, w)
        }
        // Periodic reconcile: if ArmorStand was removed by external actions, respawn it (or delete stale records).
        reconcileTaskId = Bukkit.getScheduler().runTaskTimer(plugin, Runnable { reconcileLoadedChunks() }, 20L * 10, 20L * 30).taskId
    }

    fun shutdown(dropItems: Boolean) {
        reconcileTaskId?.let { Bukkit.getScheduler().cancelTask(it) }
        reconcileTaskId = null
        // remove all vodnik entities to avoid orphan/dupe
        for (w in Bukkit.getWorlds()) {
            for (ent in w.entities) {
                val asd = ent as? ArmorStand ?: continue
                if (!isVodnikEntity(asd)) continue
                val rec = recordOf(asd)
                if (dropItems && rec != null) {
                    dropDeviceItems(w, asd.location, rec)
                }
                asd.remove()
            }
        }
    }

    @EventHandler
    fun onChunkLoad(e: ChunkLoadEvent) {
        val w = e.world
        val cx = e.chunk.x
        val cz = e.chunk.z
        for (rec in records.values) {
            if (rec.world != w.name) continue
            if (floor(rec.x / 16.0).toInt() != cx) continue
            if (floor(rec.z / 16.0).toInt() != cz) continue
            ensureSpawned(rec, w)
        }
    }

    private fun reconcileLoadedChunks() {
        for (rec in records.values.toList()) {
            val w = Bukkit.getWorld(rec.world)
            if (w == null) {
                // world gone -> drop nowhere; just delete to avoid eternal stale.
                repo.deleteVodnik(rec.deviceId)
                records.remove(rec.deviceId)
                continue
            }
            val cx = floor(rec.x / 16.0).toInt()
            val cz = floor(rec.z / 16.0).toInt()
            if (!w.isChunkLoaded(cx, cz)) continue
            // If entity is missing -> respawn.
            ensureSpawned(rec, w)
        }
    }

    @EventHandler
    fun onPlace(e: PlayerInteractEvent) {
        if (e.hand != EquipmentSlot.HAND) return
        if (!e.action.name.contains("RIGHT_CLICK_BLOCK")) return
        val p = e.player
        val st = p.inventory.itemInMainHand ?: return
        if (!isVodnikItem(st)) return
        val clicked = e.clickedBlock ?: return
        e.isCancelled = true

        val spec = cfg.methods[ConsumeMethodKey.VODNIK] ?: MethodSpec()
        val off = spec.vodnikOffset?.toVector() ?: org.bukkit.util.Vector(0.5, 0.0, 0.5)
        val loc = clicked.location.add(off)

        // consume the item from hand
        st.amount = (st.amount - 1).coerceAtLeast(0)
        p.inventory.setItemInMainHand(if (st.amount <= 0) null else st)

        val deviceId = UUID.randomUUID()
        val rec = VodnikDeviceRecord(
            deviceId = deviceId,
            owner = p.uniqueId,
            world = loc.world.name,
            x = loc.x,
            y = loc.y,
            z = loc.z,
            yaw = p.location.yaw,
            pitch = 0f,
            state = VodnikDeviceState.EMPTY,
            drugId = null
        )
        records[deviceId] = rec
        repo.upsertVodnik(rec)
        ensureSpawned(rec, loc.world)
        p.sendMessage(Color.cc(plugin.msg("vodnikPlaced").ifBlank { "&aВодник поставлен." }))
    }

    @EventHandler
    fun onRightClickEntity(e: PlayerInteractAtEntityEvent) {
        if (e.hand != EquipmentSlot.HAND) return
        val asd = e.rightClicked as? ArmorStand ?: return
        if (!isVodnikEntity(asd)) return
        val p = e.player
        e.isCancelled = true

        val rec = recordOf(asd) ?: return
        if (rec.owner != p.uniqueId) {
            p.sendMessage(Color.cc(plugin.msg("vodnikNotOwner").ifBlank { "&cЭто не твой водник." }))
            return
        }

        // Защита от дюпа: нельзя забить во время задержки (BURNING)
        if (rec.state == VodnikDeviceState.BURNING) {
            p.sendMessage(Color.cc(plugin.msg("vodnikSmokeAlreadySmoking").ifBlank { "&cНельзя забить во время курения." }))
            return
        }
        
        val inHand = p.inventory.itemInMainHand
        
        // Если водник забит - проверяем зажигалку для курения
        if (rec.state == VodnikDeviceState.FILLED) {
            val isLighter = consume.matchesItemKey(inHand, cfg.itemIds.lighterItemId)
            if (isLighter) {
                ignite(p, asd, rec)
                return
            } else {
                // Водник забит, но в руке нет зажигалки
                p.sendMessage(Color.cc(plugin.msg("needLighter").ifEmpty { "&cНужна зажигалка." }))
                return
            }
        }
        
        // Если водник пустой - можно забить лекарством
        if (rec.state == VodnikDeviceState.EMPTY) {
            val sub = consume.resolveSubstanceByItem(inHand)
            if (sub != null) {
                if (!sub.methods.containsKey(ConsumeMethodKey.VODNIK)) {
                    p.sendMessage(Color.cc(plugin.msg("vodnikSmokeNotAllowed").ifBlank { "&cЭто вещество нельзя через водник." }))
                    return
                }
                // consume 1 drug item from hand
                inHand.amount = (inHand.amount - 1).coerceAtLeast(0)
                p.inventory.setItemInMainHand(if (inHand.amount <= 0) null else inHand)

                val next = rec.copy(state = VodnikDeviceState.FILLED, drugId = sub.key.key)
                records[rec.deviceId] = next
                repo.upsertVodnik(next)
                updateStand(asd, next)
                p.sendMessage(Color.cc(plugin.msg("vodnikLoaded").ifBlank { "&aВодник забит: &f{substance}" }.replace("{substance}", sub.displayName)))
                return
            }
        }
    }

    @EventHandler
    fun onLeftClickEntity(e: EntityDamageByEntityEvent) {
        val asd = e.entity as? ArmorStand ?: return
        if (!isVodnikEntity(asd)) return
        val p = e.damager as? Player ?: return
        e.isCancelled = true

        val rec = recordOf(asd) ?: return
        if (rec.owner != p.uniqueId) {
            p.sendMessage(Color.cc(plugin.msg("vodnikNotOwner").ifBlank { "&cЭто не твой водник." }))
            return
        }

        // If holding lighter -> ignite
        val inHand = p.inventory.itemInMainHand
        val isLighter = consume.matchesItemKey(inHand, cfg.itemIds.lighterItemId)
        if (isLighter && rec.state == VodnikDeviceState.FILLED) {
            ignite(p, asd, rec)
            return
        }

        // Проверка: нельзя удалить водник во время задержки (BURNING состояние)
        if (rec.state == VodnikDeviceState.BURNING) {
            p.sendMessage(Color.cc(plugin.msg("vodnikSmokeAlreadySmoking").ifBlank { "&cНельзя убрать во время курения." }))
            return
        }
        
        // Else remove device and return items.
        removeDevice(p, asd, rec)
    }

    private fun ignite(p: Player, asd: ArmorStand, rec: VodnikDeviceRecord) {
        if (rec.state != VodnikDeviceState.FILLED || rec.drugId.isNullOrBlank()) {
            p.sendMessage(Color.cc(plugin.msg("vodnikSmokeEmpty").ifBlank { "&cНужна загрузка." }))
            return
        }
        if (!consume.hasRequiredItem(p, cfg.itemIds.lighterItemId)) {
            p.sendMessage(Color.cc(plugin.msg("needLighter").ifBlank { "&cНужна зажигалка." }))
            return
        }
        if (rec.state == VodnikDeviceState.BURNING) {
            p.sendMessage(Color.cc(plugin.msg("vodnikSmokeAlreadySmoking").ifBlank { "&cТы уже куришь." }))
            return
        }

        val spec = cfg.methods[ConsumeMethodKey.VODNIK] ?: MethodSpec()
        spec.sound?.let { p.playSound(p.location, it, 1f, 1f) }

        val burning = rec.copy(state = VodnikDeviceState.BURNING)
        records[rec.deviceId] = burning
        repo.upsertVodnik(burning)
        updateStand(asd, burning)

        val drugId = burning.drugId ?: return
        val sub = consume.resolveSubstanceByDrugId(drugId) ?: return
        
        // Вызываем consumeDrug БЕЗ postSuccess, чтобы эффекты применились с задержкой
        // postSuccess вызовем вручную после задержки
        val ctx = consume.buildContext(ConsumeMethodKey.VODNIK, sub).copy(
            postSuccess = null // Не вызываем сразу, вызовем после задержки
        )
        val ok = consume.consumeDrug(p, drugId, ConsumeMethodKey.VODNIK, ctx)
        if (!ok) {
            // revert to filled if blocked
            val back = burning.copy(state = VodnikDeviceState.FILLED)
            records[rec.deviceId] = back
            repo.upsertVodnik(back)
            updateStand(asd, back)
            return
        }
        
        // После успешного вызова consumeDrug, эффекты применятся через 3 секунды (darknessSecondsOnUse)
        // Нужно также через 3 секунды изменить модельку на пустую и спавнить дым
        val darkSeconds = plugin.config.getInt("mechanics.darknessSecondsOnUse", 3).coerceAtLeast(0)
        val delayTicks = (darkSeconds * 20L).coerceAtLeast(0L)
        
        // Задержка для изменения модели и дыма (после применения эффектов)
        Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            if (!p.isOnline) return@Runnable
            val cur = records[rec.deviceId] ?: return@Runnable
            // Меняем модельку на пустую только если все еще в состоянии BURNING
            if (cur.state == VodnikDeviceState.BURNING) {
                val empty = cur.copy(state = VodnikDeviceState.EMPTY, drugId = null)
                records[rec.deviceId] = empty
                repo.upsertVodnik(empty)
                updateStand(asd, empty)
                // Спавним дым изо рта
                val loc = p.eyeLocation.clone().add(p.location.direction.normalize().multiply(0.2))
                p.world.spawnParticle(cfg.mouthSmokeParticle, loc, 10, 0.06, 0.06, 0.06, 0.0)
            }
        }, delayTicks)
    }

    private fun removeDevice(p: Player, asd: ArmorStand, rec: VodnikDeviceRecord) {
        // Защита от дюпа: нельзя удалить во время задержки
        if (rec.state == VodnikDeviceState.BURNING) {
            p.sendMessage(Color.cc(plugin.msg("vodnikSmokeAlreadySmoking").ifBlank { "&cНельзя убрать во время курения." }))
            return
        }
        
        // Выбрасываем предметы на землю вместо добавления в инвентарь
        dropDeviceItems(asd.world, asd.location, rec)
        repo.deleteVodnik(rec.deviceId)
        records.remove(rec.deviceId)
        asd.remove()
        p.sendMessage(Color.cc(plugin.msg("vodnikRemoved").ifBlank { "&aВодник убран." }))
    }

    private fun dropDeviceItems(w: World, loc: Location, rec: VodnikDeviceRecord) {
        w.dropItemNaturally(loc, factory.buildVodnikEmpty())
        if (!rec.drugId.isNullOrBlank()) {
            val sub = plugin.drugsConfigV2.substances[SubstanceKey(rec.drugId!!.lowercase())]
            val drugItem = sub?.itemId?.let { items.build(it, 1) }
            if (drugItem != null) w.dropItemNaturally(loc, drugItem)
        }
    }

    private fun ensureSpawned(rec: VodnikDeviceRecord, w: World) {
        // If an entity with this deviceId already exists in loaded entities, do nothing.
        for (ent in w.entities) {
            val asd = ent as? ArmorStand ?: continue
            if (!isVodnikEntity(asd)) continue
            val did = asd.itemMetaPdcString(pdc.keyDeviceId)
            if (did == rec.deviceId.toString()) return
        }
        val loc = Location(w, rec.x, rec.y, rec.z, rec.yaw, rec.pitch)
        val asd = w.spawn(loc, ArmorStand::class.java) { st ->
            st.isInvisible = true // Водник невидимый
            st.isMarker = false // false чтобы ArmorStand был интерактивным
            st.isSilent = true
            st.setGravity(false)
            st.isInvulnerable = false // false чтобы EntityDamageByEntityEvent срабатывал для ЛКМ
            st.isPersistent = true
            st.setCanPickupItems(false)
            st.setBasePlate(false) // Убираем базовую пластину
            st.setArms(false) // Убираем руки
            // Устанавливаем позицию головы прямо (без наклона)
            st.headPose = org.bukkit.util.EulerAngle(0.0, 0.0, 0.0)
            tagStand(st, rec)
            updateStand(st, rec)
        }
        // ensure no unintended equipment except helmet (model)
        asd.equipment?.apply {
            setItem(EquipmentSlot.CHEST, null)
            setItem(EquipmentSlot.LEGS, null)
            setItem(EquipmentSlot.FEET, null)
            setItem(EquipmentSlot.HAND, null)
            setItem(EquipmentSlot.OFF_HAND, null)
        }
    }

    private fun tagStand(asd: ArmorStand, rec: VodnikDeviceRecord) {
        val meta = asd.persistentDataContainer
        pdc.setString(meta, pdc.keyType, "vodnik_entity")
        pdc.setString(meta, pdc.keyDeviceId, rec.deviceId.toString())
        pdc.setString(meta, pdc.keyOwner, rec.owner.toString())
    }

    private fun updateStand(asd: ArmorStand, rec: VodnikDeviceRecord) {
        val meta = asd.persistentDataContainer
        pdc.setString(meta, pdc.keyState, rec.state.name.lowercase())
        if (rec.drugId != null) pdc.setString(meta, pdc.keyDrug, rec.drugId) else meta.remove(pdc.keyDrug)

        val spec = cfg.methods[ConsumeMethodKey.VODNIK] ?: MethodSpec()
        val mat = spec.vodnikModelMaterial ?: Material.STICK
        val cmd = when (rec.state) {
            VodnikDeviceState.EMPTY -> spec.vodnikCmdEmpty
            VodnikDeviceState.FILLED -> spec.vodnikCmdFilled
            VodnikDeviceState.BURNING -> spec.vodnikCmdBurning
        }
        val helmet = ItemStack(mat, 1)
        val im = helmet.itemMeta
        if (cmd != null) im?.setCustomModelData(cmd)
        helmet.itemMeta = im
        asd.equipment?.helmet = helmet
        
        // Устанавливаем позицию головы прямо (без наклона)
        asd.headPose = org.bukkit.util.EulerAngle(0.0, 0.0, 0.0)
        
        // Устанавливаем customName с информацией о состоянии
        val name = when (rec.state) {
            VodnikDeviceState.EMPTY -> "&7Водник (пустой)"
            VodnikDeviceState.FILLED -> {
                val sub = rec.drugId?.let { 
                    plugin.drugsConfigV2.substances[SubstanceKey(it.lowercase())]
                }
                if (sub != null) {
                    "&7Водник (забит: &f${sub.displayName}&7)"
                } else {
                    "&7Водник (забит)"
                }
            }
            VodnikDeviceState.BURNING -> "&7Водник (курится)"
        }
        asd.customName = Color.cc(name)
        asd.isCustomNameVisible = true
    }

    private fun isVodnikItem(st: ItemStack): Boolean {
        val meta = st.itemMeta ?: return false
        val c = meta.persistentDataContainer
        return pdc.getString(c, pdc.keyType) == "method_item" &&
            pdc.getString(c, pdc.keyMethod) == ConsumeMethodKey.VODNIK.name.lowercase() &&
            pdc.getString(c, pdc.keyState) == ConsumeItemState.EMPTY.name.lowercase()
    }

    private fun isVodnikEntity(ent: Entity): Boolean {
        val c = ent.persistentDataContainer
        return pdc.getString(c, pdc.keyType) == "vodnik_entity" && pdc.getString(c, pdc.keyDeviceId) != null
    }

    private fun recordOf(asd: ArmorStand): VodnikDeviceRecord? {
        val c = asd.persistentDataContainer
        val id = pdc.getString(c, pdc.keyDeviceId) ?: return null
        val uuid = runCatching { UUID.fromString(id) }.getOrNull() ?: return null
        return records[uuid]
    }

    private fun ArmorStand.itemMetaPdcString(key: org.bukkit.NamespacedKey): String? =
        pdc.getString(this.persistentDataContainer, key)
}


