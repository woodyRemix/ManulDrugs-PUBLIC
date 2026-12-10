package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.engine.DrugsEngineV2
import me.manulcraft.manuldrugs.v2.engine.SubstanceIndex
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerItemConsumeEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import java.util.UUID

class InteractListener(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val substances: SubstanceIndex,
    private val engine: DrugsEngineV2,
    private val cfg: UseMethodsConfig,
    private val pdc: ConsumePdc,
    private val factory: MethodItemFactory,
    private val consume: ConsumeService,
    private val bulik: BulikBrewingManager
    ) : Listener {
    
    // Храним ArmorStand и задачу для каждого игрока, который курит
    private val smokingStands = HashMap<UUID, ArmorStand>()
    private val smokingTasks = HashMap<UUID, Int>()
    
    // Храним кулдауны для consumable предметов (itemId -> время последнего использования)
    private val consumableCooldowns = HashMap<UUID, HashMap<String, Long>>()

    @EventHandler
    fun onUse(e: PlayerInteractEvent) {
        // Обработка экипировки hazmat_helmet при правом клике
        if (e.action.name.contains("RIGHT_CLICK") && (e.hand == EquipmentSlot.HAND || e.hand == EquipmentSlot.OFF_HAND)) {
            val p = e.player
            val item = if (e.hand == EquipmentSlot.HAND) p.inventory.itemInMainHand else p.inventory.itemInOffHand
            if (item != null) {
                val itemId = items.readId(item)?.lowercase()
                if (itemId == "hazmat_helmet") {
                    val currentHelmet = p.inventory.helmet
                    val helmetItem = item.clone().apply { amount = 1 }
                    
                    // Если в руке больше 1 предмета, уменьшаем количество
                    if (item.amount > 1) {
                        item.amount = item.amount - 1
                        if (e.hand == EquipmentSlot.HAND) {
                            p.inventory.setItemInMainHand(item)
                        } else {
                            p.inventory.setItemInOffHand(item)
                        }
                    } else {
                        // Если был 1 предмет, убираем из руки
                        if (e.hand == EquipmentSlot.HAND) {
                            p.inventory.setItemInMainHand(null)
                        } else {
                            p.inventory.setItemInOffHand(null)
                        }
                    }
                    
                    // Если был шлем, возвращаем его в инвентарь
                    if (currentHelmet != null) {
                        val remaining = p.inventory.addItem(currentHelmet)
                        // Если инвентарь полон, дропаем на землю
                        remaining.values.forEach { dropped ->
                            p.world.dropItemNaturally(p.location, dropped)
                        }
                    }
                    
                    // Надеваем респиратор
                    p.inventory.helmet = helmetItem
                    p.playSound(p.location, Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 1.0f)
                    e.isCancelled = true
                    return
                }
            }
        }
        
        if (e.hand != EquipmentSlot.HAND) return
        val p = e.player
        val st = p.inventory.itemInMainHand ?: return
        val meta = st.itemMeta ?: return
        val c = meta.persistentDataContainer
        
        // Проверяем, является ли это consumable предметом из items.yml
        val itemId = items.readId(st)?.lowercase()
        if (itemId != null) {
            // Проверяем, есть ли у этого предмета секция consumable в items.yml
            val consumableData = getConsumableData(itemId)
            if (consumableData != null && e.action.name.contains("RIGHT_CLICK")) {
                e.isCancelled = true
                handleConsumableItem(p, st, itemId, consumableData)
                return
            }
        }
        
        // Обработка method_item (косяки, бонги и т.д.)
        if (pdc.getString(c, pdc.keyType) != "method_item") return

        val methodStr = pdc.getString(c, pdc.keyMethod) ?: return
        val method = runCatching { ConsumeMethodKey.valueOf(methodStr.uppercase()) }.getOrNull() ?: return

        // ВАЖНО: проверяем тип клика для method_item
        val spec = cfg.methods[method] ?: MethodSpec()
        val click = spec.click
        
        // Если тип клика не задан в конфиге, по умолчанию используем только правый клик
        // Это предотвращает "принятие" предмета при случайных левых кликах или дропе
        if (click == null) {
            if (!e.action.name.contains("RIGHT_CLICK")) return
        } else {
            val isRight = e.action.name.contains("RIGHT")
            val isLeft = e.action.name.contains("LEFT")
            if (click == ClickType.RIGHT && !isRight) return
            if (click == ClickType.LEFT && !isLeft) return
        }
        
        // Если это водник и действие RIGHT_CLICK_BLOCK - не обрабатываем здесь (размещение обрабатывается в PlaceableVodnikManager)
        if (method == ConsumeMethodKey.VODNIK && e.action.name.contains("RIGHT_CLICK_BLOCK")) {
            return
        }
        
        val state = pdc.getString(c, pdc.keyState).orEmpty()
        val drugId = pdc.getString(c, pdc.keyDrug)

        e.isCancelled = true

        when (method) {
            ConsumeMethodKey.JOINT -> {
                if (state != ConsumeItemState.FILLED.name.lowercase() || drugId == null) {
                    p.sendMessage(Color.cc(plugin.msg("jointEmpty").ifBlank { "&cКосяк пустой." }))
                    return
                }
                
                // Сначала проверяем зажигалку ДО удаления предмета
                val substance = consume.resolveSubstanceByDrugId(drugId) ?: return
                val ctx = consume.buildContext(ConsumeMethodKey.JOINT, substance)
                val req = ctx.requiredItemId
                if (req != null && req.isNotBlank() && !consume.hasRequiredItem(p, req)) {
                    p.sendMessage(Color.cc(plugin.msg("needLighter").ifEmpty { "&cНужна зажигалка." }))
                    return
                }
                
                // Уменьшаем количество
                val current = p.inventory.itemInMainHand
                val currentAmount = current.amount
                val jointItem = current.clone()
                
                if (currentAmount == 1) {
                    p.inventory.setItemInMainHand(null)
                } else {
                    current.amount = currentAmount - 1
                    p.inventory.setItemInMainHand(current)
                }
                
                // Косяк горит 10 секунд
                val jointBurnDuration = 10 // секунд
                
                // Создаем ArmorStand во рту игрока с горящим косяком
                createMouthStand(p, jointItem, spec)
                
                // Звук горения косяка
                p.playSound(p.location, Sound.BLOCK_FIRE_AMBIENT, 0.5f, 1.0f)
                
                // Планируем удаление ArmorStand через 10 секунд
                Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                    // Звук тушения косяка
                    val player = Bukkit.getPlayer(p.uniqueId)
                    if (player != null && player.isOnline) {
                        player.playSound(player.location, Sound.BLOCK_FIRE_EXTINGUISH, 0.5f, 1.0f)
                        removeMouthStand(player, playExtinguishSound = false) // Звук уже сыграли
                    } else {
                        removeMouthStand(p, playExtinguishSound = false)
                    }
                }, jointBurnDuration * 20L) // Конвертируем секунды в тики
                
                // Убираем debounce для косяка (debounceMs = 0)
                val finalCtx = ctx.copy(
                    debounceMs = 0L, // Убираем КД
                    preAction = { playSmoke(it, spec) },
                    postSuccess = {
                        // Дым изо рта после курения
                        mouthSmoke(p)
                        // НЕ удаляем ArmorStand здесь - он должен остаться на весь эффект
                    }
                )
                
                // ВАЖНО: проверяем результат consumeDrug ДО удаления предмета
                val ok = consume.consumeDrug(p, drugId, ConsumeMethodKey.JOINT, finalCtx)
                if (!ok) {
                    // Если consumeDrug вернул false, возвращаем косяк и убираем ArmorStand
                    removeMouthStand(p)
                    if (currentAmount == 1) {
                        p.inventory.setItemInMainHand(jointItem)
                    } else {
                        jointItem.amount = currentAmount
                        p.inventory.setItemInMainHand(jointItem)
                    }
                    return
                }
            }

            ConsumeMethodKey.BONG -> {
                if (state != ConsumeItemState.FILLED.name.lowercase() || drugId == null) {
                    p.sendMessage(Color.cc(plugin.msg("bongEmpty").ifBlank { "&cБонг пустой." }))
                    return
                }
                
                // Сначала проверяем зажигалку ДО изменения предмета
                val substance = consume.resolveSubstanceByDrugId(drugId) ?: return
                val ctx = consume.buildContext(ConsumeMethodKey.BONG, substance)
                val req = ctx.requiredItemId
                if (req != null && req.isNotBlank() && !consume.hasRequiredItem(p, req)) {
                    p.sendMessage(Color.cc(plugin.msg("needLighter").ifEmpty { "&cНужна зажигалка." }))
                    return
                }
                
                val current = p.inventory.itemInMainHand
                val currentAmount = current.amount
                
                // Меняем модельку на 10002 (курящийся бонг)
                val smokingBong = current.clone().apply {
                    val meta = itemMeta
                    if (meta != null) {
                        meta.setCustomModelData(10002)
                        itemMeta = meta
                    }
                }
                
                if (currentAmount == 1) {
                    p.inventory.setItemInMainHand(smokingBong)
                } else {
                    current.amount = currentAmount - 1
                    p.inventory.setItemInMainHand(current)
                    p.inventory.addItem(smokingBong)
                }
                
                // Проигрываем звуки
                p.playSound(p.location, Sound.ITEM_FLINTANDSTEEL_USE, 1.0f, 1.0f)
                p.playSound(p.location, Sound.BLOCK_LAVA_AMBIENT, 1.0f, 1.0f)
                
                // Ждем 5 секунд (100 тиков), затем применяем эффекты и делаем бонг пустым
                Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                    val player = Bukkit.getPlayer(p.uniqueId) ?: return@Runnable
                    
                    // Ищем курящийся бонг (customModelData 10002) в инвентаре
                    var smokingBongItem: ItemStack? = null
                    var smokingBongSlot: Int = -1
                    
                    // Проверяем сначала руку
                    val handItem = player.inventory.itemInMainHand
                    val handMeta = handItem?.itemMeta
                    if (handMeta != null && handMeta.hasCustomModelData() && handMeta.customModelData == 10002) {
                        val handPdc = handMeta.persistentDataContainer
                        val handItemId = pdc.getString(handPdc, pdc.keyType)
                        val handMethod = pdc.getString(handPdc, pdc.keyMethod)
                        val handDrugId = pdc.getString(handPdc, pdc.keyDrug)
                        if (handItemId == "method_item" && handMethod == ConsumeMethodKey.BONG.name.lowercase() && handDrugId == drugId) {
                            smokingBongItem = handItem
                            smokingBongSlot = -1 // -1 означает руку
                        }
                    }
                    
                    // Если не нашли в руке, ищем по всему инвентарю
                    if (smokingBongItem == null) {
                        for ((index, item) in player.inventory.contents.withIndex()) {
                            if (item == null) continue
                            val meta = item.itemMeta ?: continue
                            if (!meta.hasCustomModelData() || meta.customModelData != 10002) continue
                            val itemPdc = meta.persistentDataContainer
                            val itemId = pdc.getString(itemPdc, pdc.keyType)
                            val itemMethod = pdc.getString(itemPdc, pdc.keyMethod)
                            val itemDrugId = pdc.getString(itemPdc, pdc.keyDrug)
                            if (itemId == "method_item" && itemMethod == ConsumeMethodKey.BONG.name.lowercase() && itemDrugId == drugId) {
                                smokingBongItem = item
                                smokingBongSlot = index
                                break
                            }
                        }
                    }
                    
                    // Если нашли курящийся бонг, применяем эффекты и заменяем на пустой
                    if (smokingBongItem != null) {
                        val finalCtx = ctx.copy(
                            debounceMs = 0L,
                            preAction = { playSmoke(it, spec) },
                            postSuccess = {
                                mouthSmoke(player)
                            }
                        )
                        val ok = consume.consumeDrug(player, drugId, ConsumeMethodKey.BONG, finalCtx)
                        
                        if (ok) {
                            // Заменяем бонг на пустой (10001)
                            val emptyBong = factory.buildBongEmpty()
                            if (smokingBongItem.amount == 1) {
                                if (smokingBongSlot == -1) {
                                    player.inventory.setItemInMainHand(emptyBong)
                                } else {
                                    player.inventory.setItem(smokingBongSlot, emptyBong)
                                }
                            } else {
                                smokingBongItem.amount = smokingBongItem.amount - 1
                                if (smokingBongSlot == -1) {
                                    player.inventory.setItemInMainHand(smokingBongItem)
                                } else {
                                    player.inventory.setItem(smokingBongSlot, smokingBongItem)
                                }
                                player.inventory.addItem(emptyBong)
                            }
                        }
                    }
                }, 100L) // 5 секунд = 100 тиков
            }

            ConsumeMethodKey.THE_FLASK -> {
                if (state != ConsumeItemState.FILLED.name.lowercase() || drugId == null) {
                    p.sendMessage(Color.cc(plugin.msg("flaskEmpty").ifBlank { "&cКолба пустая." }))
                    return
                }
                
                // Уменьшаем количество ДО применения эффектов (как при установке блока)
                val current = p.inventory.itemInMainHand
                val currentAmount = current.amount
                val emptyFlask = factory.buildFlaskEmpty()
                val consumedItem = current.clone() // Сохраняем для передачи эффектов компонентов
                
                if (currentAmount == 1) {
                    // Если была 1 колба - заменяем на пустую
                    p.inventory.setItemInMainHand(emptyFlask)
                } else {
                    // Если больше 1 - уменьшаем на 1 и добавляем пустую
                    current.amount = currentAmount - 1
                    p.inventory.setItemInMainHand(current)
                    p.inventory.addItem(emptyFlask)
                }
                
                // Убираем debounce для колбы (debounceMs = 0)
                val ctx = consume.buildContext(ConsumeMethodKey.THE_FLASK, consume.resolveSubstanceByDrugId(drugId) ?: return)
                    .copy(
                        debounceMs = 0L, // Убираем КД
                        preAction = { playSmoke(it, spec) }
                    )
                consume.consumeDrug(p, drugId, ConsumeMethodKey.THE_FLASK, ctx, consumedItem = consumedItem)
            }

            ConsumeMethodKey.SYRINGE -> {
                if (state != ConsumeItemState.FILLED.name.lowercase() || drugId == null) {
                    p.sendMessage(Color.cc(plugin.msg("syringeEmpty").ifBlank { "&cШприц пустой." }))
                    return
                }
                
                // Уменьшаем количество ДО применения эффектов (как колба)
                val current = p.inventory.itemInMainHand
                val currentAmount = current.amount
                val emptySyringe = factory.buildSyringeEmpty()
                val consumedItem = current.clone() // Сохраняем для передачи эффектов компонентов
                
                if (currentAmount == 1) {
                    // Если был 1 шприц - заменяем на пустой
                    p.inventory.setItemInMainHand(emptySyringe)
                } else {
                    // Если больше 1 - уменьшаем на 1 и добавляем пустой
                    current.amount = currentAmount - 1
                    p.inventory.setItemInMainHand(current)
                    p.inventory.addItem(emptySyringe)
                }
                
                val harmAmp = spec.harmAmplifier.coerceAtLeast(0)
                // Убираем debounce для шприца (debounceMs = 0)
                val ctx = consume.buildContext(ConsumeMethodKey.SYRINGE, consume.resolveSubstanceByDrugId(drugId) ?: return)
                    .copy(
                        debounceMs = 0L, // Убираем КД
                        preAction = {
                            // Первый звук: item.flintandsteel.use
                            it.playSound(it.location, Sound.ITEM_FLINTANDSTEEL_USE, 1.0f, 1.0f)
                            // Instant Damage I
                            it.addPotionEffect(org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.INSTANT_DAMAGE, 1, harmAmp, true, false, false))
                            // Второй звук через 1 секунду: MOB_SPIDER_DEATH
                            Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                                val player = Bukkit.getPlayer(it.uniqueId)
                                player?.playSound(player.location, Sound.ENTITY_SPIDER_DEATH, 1.0f, 1.0f)
                            }, 20L) // 1 секунда = 20 тиков
                        }
                    )
                consume.consumeDrug(p, drugId, ConsumeMethodKey.SYRINGE, ctx, consumedItem = consumedItem)
            }

            ConsumeMethodKey.BULIK -> {
                if (state != ConsumeItemState.FILLED.name.lowercase() || drugId == null) {
                    p.sendMessage(Color.cc(plugin.msg("bulikEmpty").ifBlank { "&cБулик пустой." }))
                    return
                }
                bulik.startLighting(p, st)
            }

            ConsumeMethodKey.VODNIK -> {
                if (state != ConsumeItemState.FILLED.name.lowercase() || drugId == null) {
                    p.sendMessage(Color.cc(plugin.msg("vodnikEmpty").ifBlank { "&cВодник пустой." }))
                    return
                }
                
                // Сначала проверяем зажигалку ДО удаления предмета
                val substance = consume.resolveSubstanceByDrugId(drugId) ?: return
                val ctx = consume.buildContext(ConsumeMethodKey.VODNIK, substance)
                val req = ctx.requiredItemId
                if (req != null && req.isNotBlank() && !consume.hasRequiredItem(p, req)) {
                    p.sendMessage(Color.cc(plugin.msg("needLighter").ifEmpty { "&cНужна зажигалка." }))
                    return
                }
                
                // Убираем debounce для водника (debounceMs = 0)
                val finalCtx = ctx.copy(
                    debounceMs = 0L, // Убираем КД
                    preAction = { playSmoke(it, spec) },
                    postSuccess = {
                        mouthSmoke(p)
                    }
                )
                
                // ВАЖНО: проверяем результат consumeDrug ДО удаления предмета, чтобы избежать дюпа
                val ok = consume.consumeDrug(p, drugId, ConsumeMethodKey.VODNIK, finalCtx)
                if (!ok) {
                    // Если consumeDrug вернул false (например, "подожди эффект еще накладывается"),
                    // не удаляем предмет из инвентаря
                    return
                }
                
                // Только если consumeDrug вернул true - уменьшаем количество
                val current = p.inventory.itemInMainHand
                val currentAmount = current.amount
                val emptyVodnik = factory.buildVodnikEmpty()
                
                if (currentAmount == 1) {
                    // Если был 1 водник - заменяем на пустой
                    p.inventory.setItemInMainHand(emptyVodnik)
                } else {
                    // Если больше 1 - уменьшаем на 1 и добавляем пустой
                    current.amount = currentAmount - 1
                    p.inventory.setItemInMainHand(current)
                    p.inventory.addItem(emptyVodnik)
                }
            }

            ConsumeMethodKey.CIGARETTE -> {
                if (state != ConsumeItemState.FILLED.name.lowercase() || drugId == null) {
                    p.sendMessage(Color.cc(plugin.msg("cigaretteEmpty").ifBlank { "&cСигарета пустая." }))
                    return
                }
                
                // Сначала проверяем зажигалку ДО удаления предмета
                val substance = consume.resolveSubstanceByDrugId(drugId) ?: return
                val ctx = consume.buildContext(ConsumeMethodKey.CIGARETTE, substance)
                val req = ctx.requiredItemId
                if (req != null && req.isNotBlank() && !consume.hasRequiredItem(p, req)) {
                    p.sendMessage(Color.cc(plugin.msg("needLighter").ifEmpty { "&cНужна зажигалка." }))
                    return
                }
                
                // Уменьшаем количество
                val current = p.inventory.itemInMainHand
                val currentAmount = current.amount
                val cigaretteItem = current.clone()
                
                if (currentAmount == 1) {
                    p.inventory.setItemInMainHand(null)
                } else {
                    current.amount = currentAmount - 1
                    p.inventory.setItemInMainHand(current)
                }
                
                // Сигарета горит 10 секунд (как косяк)
                val cigaretteBurnDuration = 10 // секунд
                
                // Создаем ArmorStand во рту игрока с горящей сигаретой
                createMouthStand(p, cigaretteItem, spec)
                
                // Звук горения сигареты
                p.playSound(p.location, Sound.BLOCK_FIRE_AMBIENT, 0.5f, 1.0f)
                
                // Планируем удаление ArmorStand через 10 секунд
                Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                    // Звук тушения сигареты
                    val player = Bukkit.getPlayer(p.uniqueId)
                    if (player != null && player.isOnline) {
                        player.playSound(player.location, Sound.BLOCK_FIRE_EXTINGUISH, 0.5f, 1.0f)
                        removeMouthStand(player, playExtinguishSound = false) // Звук уже сыграли
                    } else {
                        removeMouthStand(p, playExtinguishSound = false)
                    }
                }, cigaretteBurnDuration * 20L) // Конвертируем секунды в тики
                
                // Убираем debounce для сигареты (debounceMs = 0)
                val finalCtx = ctx.copy(
                    debounceMs = 0L, // Убираем КД
                    preAction = { playSmoke(it, spec) },
                    postSuccess = {
                        // Дым изо рта после курения
                        mouthSmoke(p)
                        // НЕ удаляем ArmorStand здесь - он должен остаться на весь эффект
                    }
                )
                
                // ВАЖНО: проверяем результат consumeDrug ДО удаления предмета
                val ok = consume.consumeDrug(p, drugId, ConsumeMethodKey.CIGARETTE, finalCtx)
                if (!ok) {
                    // Если consumeDrug вернул false, возвращаем сигарету и убираем ArmorStand
                    removeMouthStand(p)
                    if (currentAmount == 1) {
                        p.inventory.setItemInMainHand(cigaretteItem)
                    } else {
                        cigaretteItem.amount = currentAmount
                        p.inventory.setItemInMainHand(cigaretteItem)
                    }
                    return
                }
            }

            ConsumeMethodKey.CIGARILLO, ConsumeMethodKey.CIGAR -> {
                if (state != ConsumeItemState.FILLED.name.lowercase() || drugId == null) {
                    p.sendMessage(Color.cc(plugin.msg("cigaretteEmpty").ifBlank { "&cСигарета пустая." }))
                    return
                }
                
                // Сначала проверяем зажигалку ДО удаления предмета
                val substance = consume.resolveSubstanceByDrugId(drugId) ?: return
                val ctx = consume.buildContext(method, substance)
                val req = ctx.requiredItemId
                if (req != null && req.isNotBlank() && !consume.hasRequiredItem(p, req)) {
                    p.sendMessage(Color.cc(plugin.msg("needLighter").ifEmpty { "&cНужна зажигалка." }))
                    return
                }
                
                // Уменьшаем количество
                val current = p.inventory.itemInMainHand
                val currentAmount = current.amount
                val cigaretteItem = current.clone()
                
                if (currentAmount == 1) {
                    p.inventory.setItemInMainHand(null)
                } else {
                    current.amount = currentAmount - 1
                    p.inventory.setItemInMainHand(current)
                }
                
                // Вычисляем максимальную длительность эффекта из всех тиров вещества
                val maxEffectDuration = substance.effectsByTier.values.flatMap { tierFx ->
                    val potionMax = tierFx.potions.maxOfOrNull { it.seconds } ?: 0
                    val customMax = tierFx.custom.maxOfOrNull { it.seconds ?: 0 } ?: 0
                    listOf(potionMax, customMax)
                }.maxOrNull() ?: 300 // По умолчанию 300 секунд (5 минут)
                
                // Создаем ArmorStand во рту игрока
                createMouthStand(p, cigaretteItem, spec)
                
                // Планируем удаление ArmorStand через максимальную длительность эффекта
                Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                    removeMouthStand(p)
                }, maxEffectDuration * 20L) // Конвертируем секунды в тики
                
                // Убираем debounce (debounceMs = 0)
                val finalCtx = ctx.copy(
                    debounceMs = 0L,
                    preAction = { playSmoke(it, spec) },
                    postSuccess = {
                        // Дым изо рта после курения
                        mouthSmoke(p)
                        // НЕ удаляем ArmorStand здесь - он должен остаться на весь эффект
                    }
                )
                
                // ВАЖНО: проверяем результат consumeDrug ДО удаления предмета
                val ok = consume.consumeDrug(p, drugId, method, finalCtx)
                if (!ok) {
                    // Если consumeDrug вернул false, возвращаем сигарету и убираем ArmorStand
                    removeMouthStand(p)
                    if (currentAmount == 1) {
                        p.inventory.setItemInMainHand(cigaretteItem)
                    } else {
                        cigaretteItem.amount = currentAmount
                        p.inventory.setItemInMainHand(cigaretteItem)
                    }
                    return
                }
            }

            else -> {
                // Other methods don't use method_item here.
            }
        }
    }

    private fun playSmoke(p: org.bukkit.entity.Player, spec: MethodSpec) {
        // Сначала пробуем кастомный звук, если есть
        spec.customSound?.let { 
            p.playSound(p.location, it.toString(), 1f, 1f)
            return
        }
        // Иначе используем ванильный звук
        spec.sound?.let { p.playSound(p.location, it, 1f, 1f) }
    }

    private fun mouthSmoke(p: org.bukkit.entity.Player) {
        val particle = cfg.mouthSmokeParticle
        val loc = p.eyeLocation.clone().add(p.location.direction.normalize().multiply(0.2))
        p.world.spawnParticle(particle, loc, 6, 0.05, 0.05, 0.05, 0.0)
    }

    private fun consumeOneFromHand(p: org.bukkit.entity.Player) {
        val st = p.inventory.itemInMainHand ?: return
        st.amount = (st.amount - 1).coerceAtLeast(0)
        p.inventory.setItemInMainHand(if (st.amount <= 0) null else st)
    }
    
    private fun createMouthStand(p: Player, item: ItemStack, spec: MethodSpec? = null) {
        // Удаляем старый ArmorStand, если есть
        removeMouthStand(p)
        
        // Вычисляем начальную позицию рта
        val mouthLoc = calculateMouthLocation(p)
        
        // Создаем копию предмета для ArmorStand
        val helmetItem = item.clone().apply { amount = 1 }
        
        // Если это косяк и есть CustomModelData для горящего, устанавливаем его
        if (spec?.jointCmdBurning != null) {
            val meta = helmetItem.itemMeta
            if (meta != null) {
                meta.setCustomModelData(spec.jointCmdBurning)
                helmetItem.itemMeta = meta
            }
        }
        
        // Если это сигарета и есть CustomModelData для горящей, устанавливаем его
        if (spec?.cigaretteCmdBurning != null) {
            val meta = helmetItem.itemMeta
            if (meta != null) {
                meta.setCustomModelData(spec.cigaretteCmdBurning)
                helmetItem.itemMeta = meta
            }
        }
        
        val stand = p.world.spawn(mouthLoc, ArmorStand::class.java) { st ->
            st.isInvisible = true
            st.isMarker = true
            st.isSilent = true
            st.setGravity(false)
            st.isInvulnerable = true
            st.setCanPickupItems(false)
            st.setBasePlate(false)
            st.setArms(false)
            st.isSmall = true
            st.headPose = org.bukkit.util.EulerAngle(0.0, 0.0, 0.0)
            st.equipment?.helmet = helmetItem
        }
        
        smokingStands[p.uniqueId] = stand
        
        // Жестко закрепляем ArmorStand к позиции рта каждый тик
        val taskId = Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            val player = Bukkit.getPlayer(p.uniqueId) ?: run {
                removeMouthStand(p)
                return@Runnable
            }
            val currentStand = smokingStands[player.uniqueId] ?: return@Runnable
            if (!currentStand.isValid) {
                removeMouthStand(player)
                return@Runnable
            }
            
            // Вычисляем точную позицию рта относительно головы игрока
            val mouthLoc = calculateMouthLocation(player)
            
            // Жестко телепортируем без интерполяции
            currentStand.teleport(mouthLoc as org.bukkit.Location)
            // Устанавливаем нулевую скорость для предотвращения любого движения
            currentStand.velocity = org.bukkit.util.Vector(0.0, 0.0, 0.0)
        }, 0L, 1L).taskId
        
        smokingTasks[p.uniqueId] = taskId
    }
    
    /**
     * Вычисляет точную позицию рта игрока относительно его головы.
     * Учитывает yaw и pitch для правильного позиционирования.
     */
    private fun calculateMouthLocation(player: Player): Location {
        val loc = player.location.clone()
        val eyeLoc = player.eyeLocation
        
        // Вычисляем направление взгляда с учетом pitch и yaw
        val yawRad = Math.toRadians(loc.yaw.toDouble())
        val pitchRad = Math.toRadians(loc.pitch.toDouble())
        
        // Вычисляем смещение относительно головы игрока
        // Рот находится примерно на 0.12 блока ниже глаз и немного вперед
        val forwardX = -Math.sin(yawRad) * Math.cos(pitchRad) * 0.12
        val forwardZ = Math.cos(yawRad) * Math.cos(pitchRad) * 0.12
        val forwardY = -Math.sin(pitchRad) * 0.12 - 0.12 - 1.0 // Вниз от глаз + немного вперед по вертикали - корректировка на 1 блок
        
        // Позиция рта = позиция глаз + смещение
        val mouthLoc = eyeLoc.clone()
        mouthLoc.add(forwardX, forwardY, forwardZ)
        
        // Сохраняем ориентацию игрока
        mouthLoc.yaw = loc.yaw
        mouthLoc.pitch = loc.pitch
        
        return mouthLoc
    }
    
    private fun removeMouthStand(p: Player, playExtinguishSound: Boolean = false) {
        val stand = smokingStands.remove(p.uniqueId)
        val taskId = smokingTasks.remove(p.uniqueId)
        
        taskId?.let { Bukkit.getScheduler().cancelTask(it) }
        // Звук тушения косяка (только если явно запрошен)
        if (playExtinguishSound && stand != null && p.isOnline) {
            p.playSound(p.location, Sound.BLOCK_FIRE_EXTINGUISH, 0.5f, 1.0f)
        }
        stand?.remove()
    }
    
    /**
     * Получает данные о consumable предмете из items.yml
     */
    private fun getConsumableData(itemId: String): org.bukkit.configuration.ConfigurationSection? {
        // Проверяем сначала data/items.yml (новый формат)
        val dataItemsFile = plugin.dataFolder.resolve("data/items.yml")
        if (dataItemsFile.exists()) {
            val dataYml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dataItemsFile)
            val itemSec = dataYml.getConfigurationSection("items.$itemId")
            if (itemSec != null && itemSec.contains("consumable")) {
                return itemSec.getConfigurationSection("consumable")
            }
        }
        
        // Проверяем items.yml (старый формат)
        val itemsFile = plugin.dataFolder.resolve("items.yml")
        if (itemsFile.exists()) {
            val yml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(itemsFile)
            val itemSec = yml.getConfigurationSection("items.$itemId")
            if (itemSec != null && itemSec.contains("consumable")) {
                return itemSec.getConfigurationSection("consumable")
            }
        }
        
        return null
    }
    
    /**
     * Обрабатывает потребление consumable предмета из items.yml
     */
    private fun handleConsumableItem(
        p: Player,
        item: ItemStack,
        itemId: String,
        consumableData: org.bukkit.configuration.ConfigurationSection
    ) {
        // Проверяем кулдаун
        val cooldown = consumableData.getInt("cooldown", 0)
        if (cooldown > 0) {
            val playerCooldowns = consumableCooldowns.getOrPut(p.uniqueId) { HashMap() }
            val lastUse = playerCooldowns[itemId] ?: 0L
            val currentTime = System.currentTimeMillis()
            val timeSinceLastUse = (currentTime - lastUse) / 1000.0 // секунды
            
            if (timeSinceLastUse < cooldown) {
                val remaining = (cooldown - timeSinceLastUse).toInt()
                p.sendMessage(Color.cc("&cПодождите еще $remaining секунд перед использованием."))
                return
            }
            
            // Обновляем время последнего использования
            playerCooldowns[itemId] = currentTime
        }
        
        // Применяем эффекты
        val effects = consumableData.getList("effects") as? List<Map<*, *>>
        if (effects != null) {
            for (effectMap in effects) {
                val typeStr = effectMap["type"]?.toString() ?: continue
                val duration = (effectMap["duration"] as? Number)?.toInt() ?: 20
                val amplifier = (effectMap["amplifier"] as? Number)?.toInt() ?: 0
                
                val effectType = try {
                    org.bukkit.potion.PotionEffectType.getByName(typeStr.uppercase())
                } catch (e: Exception) {
                    continue
                } ?: continue
                
                val effect = org.bukkit.potion.PotionEffect(effectType, duration * 20, amplifier)
                p.addPotionEffect(effect)
            }
        }
        
        // Уменьшаем количество предмета
        if (item.amount > 1) {
            item.amount = item.amount - 1
            p.inventory.setItemInMainHand(item)
        } else {
            p.inventory.setItemInMainHand(null)
        }
        
        // Звук использования
        p.playSound(p.location, Sound.ENTITY_PLAYER_BURP, 1.0f, 1.0f)
    }
    
    @EventHandler
    fun onPlayerQuit(e: PlayerQuitEvent) {
        // Удаляем ArmorStand при выходе игрока
        removeMouthStand(e.player)
        // Очищаем кулдауны при выходе игрока
        consumableCooldowns.remove(e.player.uniqueId)
    }
    
    @EventHandler
    fun onPlayerDeath(e: PlayerDeathEvent) {
        // Удаляем ArmorStand при смерти игрока
        removeMouthStand(e.entity)
    }
    
    @EventHandler
    fun onConsume(e: PlayerItemConsumeEvent) {
        // Обрабатываем method items с типом POTION (булик и т.д.)
        val item = e.item
        if (item.type != org.bukkit.Material.POTION && 
            item.type != org.bukkit.Material.SPLASH_POTION && 
            item.type != org.bukkit.Material.LINGERING_POTION) {
            return
        }
        
        val meta = item.itemMeta ?: return
        val c = meta.persistentDataContainer
        if (pdc.getString(c, pdc.keyType) != "method_item") return
        
        val methodStr = pdc.getString(c, pdc.keyMethod) ?: return
        val method = runCatching { ConsumeMethodKey.valueOf(methodStr.uppercase()) }.getOrNull() ?: return
        
        // Обрабатываем только BULIK для POTION (другие методы могут обрабатываться через PlayerInteractEvent)
        if (method != ConsumeMethodKey.BULIK) {
            // Блокируем потребление других method items с типом POTION
            e.isCancelled = true
            return
        }
        
        val state = pdc.getString(c, pdc.keyState).orEmpty()
        val drugId = pdc.getString(c, pdc.keyDrug)
        
        if (state != ConsumeItemState.FILLED.name.lowercase() || drugId == null) {
            e.isCancelled = true
            e.player.sendMessage(Color.cc(plugin.msg("bulikEmpty").ifBlank { "&cБулик пустой." }))
            return
        }
        
        // Блокируем стандартное потребление и запускаем процесс курения булика
        e.isCancelled = true
        bulik.startLighting(e.player, item)
    }
}


