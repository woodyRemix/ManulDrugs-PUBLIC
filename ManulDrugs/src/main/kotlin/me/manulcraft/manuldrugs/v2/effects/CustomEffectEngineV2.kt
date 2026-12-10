package me.manulcraft.manuldrugs.v2.effects

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.engine.DrugsEngineV2
import me.manulcraft.manuldrugs.v2.model.DrugGroupKey
import me.manulcraft.manuldrugs.v2.model.PlayerDrugState
import me.manulcraft.manuldrugs.v2.model.SubstanceKey
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.AsyncPlayerChatEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class CustomEffectEngineV2(
    private val plugin: ManulDrugsPlugin,
    private val engine: DrugsEngineV2
) : Listener {
    private var tick: Long = 0L

    private data class SkinAttemptInfo(
        var attempts: Int = 0,
        var applied: Boolean = false,
        var lastAttemptTime: Long = 0L
    )
    
    private val skinAttempts = HashMap<java.util.UUID, SkinAttemptInfo>()
    
    // Храним последние yaw/pitch для блокировки поворота при героиновом кумаре
    private val lastCameraAngles = HashMap<java.util.UUID, Pair<Float, Float>>()
    // Храним состояние героинового кумара (активен ли эффект)
    private val heroinComaActive = HashMap<java.util.UUID, Boolean>()
    // Храним время начала героинового кумара для плавного поднятия камеры
    private val heroinStartTime = HashMap<java.util.UUID, Long>()

    // Кэш состояний игроков для оптимизации (обновляется реже)
    private val playerStateCache = HashMap<java.util.UUID, Pair<PlayerDrugState, Long>>()
    private val CACHE_TTL_MS = 500L // Кэш на 500мс (обновляется 2 раза в секунду)
    
    // Кэш активных эффектов для оптимизации
    private val activeEffectsCache = HashMap<java.util.UUID, Pair<List<me.manulcraft.manuldrugs.v2.model.ActiveCustomEffect>, Long>>()
    private val EFFECTS_CACHE_TTL_MS = 200L // Кэш на 200мс (обновляется 5 раз в секунду)
    
    // Кэш последних позиций игроков для оптимизации PlayerMoveEvent
    private val lastPlayerPositions = HashMap<java.util.UUID, org.bukkit.Location>()
    
    fun start() {
        // Оптимизация: выполняем каждые 2 тика вместо каждого тика (10 раз в секунду вместо 20)
        // Это снижает нагрузку в 2 раза, но эффекты все еще работают плавно
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable { onTick() }, 2L, 2L)
    }

    private fun onTick() {
        tick++
        val now = System.currentTimeMillis()
        for (p in Bukkit.getOnlinePlayers()) {
            // Не применяем эффекты, если игрок мертв
            if (p.isDead) {
                // Очищаем все блокировки при смерти
                lastCameraAngles.remove(p.uniqueId)
                heroinComaActive.remove(p.uniqueId)
                heroinStartTime.remove(p.uniqueId)
                playerStateCache.remove(p.uniqueId) // Очищаем кэш
                activeEffectsCache.remove(p.uniqueId) // Очищаем кэш эффектов
                continue
            }
            
            // Оптимизация: быстро проверяем наличие эффектов через кэш
            val effects = getCachedActiveEffects(p.uniqueId, now)
            
            // Если нет эффектов, проверяем только паранойю реже и пропускаем остальное
            if (effects.isEmpty()) {
                // Проверяем паранойю только раз в 5 секунд (50 тиков при частоте 10 раз/сек)
                if (tick % 50 == 0L) {
                    checkParanoia(p, now)
                }
                continue
            }
            
            // Clean up skin attempts if equip_wtf_mask effect is no longer active
            val hasWtfMask = effects.any { it.type.equals("equip_wtf_mask", true) && it.until > now }
            if (!hasWtfMask) {
                skinAttempts.remove(p.uniqueId)
            }
            
            // Проверяем паранойю (только если есть эффекты или нужно проверить состояние)
            // Проверяем паранойю реже - раз в 2 секунды (20 тиков при частоте 10 раз/сек)
            if (tick % 20 == 0L) {
                checkParanoia(p, now)
            }
            
            // Проверяем эффекты движений (только если есть эффекты)
            checkMovementEffects(p, now)
            
            for (eff in effects) {
                if (eff.until <= now) continue
                val every = eff.everyTicks.coerceAtLeast(1)
                if (tick % every != 0L) continue
                apply(p, eff.type.lowercase(), eff.level)
            }
        }
    }
    
    private fun checkParanoia(p: org.bukkit.entity.Player, now: Long) {
        val playerState = getCachedPlayerState(p.uniqueId)
        var shouldPlayParanoia = false
        var intensity = 1 // 1 = иногда, 2 = часто, 3 = постоянно
        
        // Проверяем марихуану (8, 9, 10 балл)
        val marijuanaGroup = me.manulcraft.manuldrugs.v2.model.DrugGroupKey("marijuana")
        val marijuanaState = playerState.groups[marijuanaGroup]
        marijuanaState?.let { gs ->
            val high = gs.high()
            if (high >= 8) {
                shouldPlayParanoia = true
                intensity = when (high) {
                    8 -> 1 // иногда
                    9 -> 2 // часто
                    10 -> 3 // постоянно
                    else -> 1
                }
            }
        }
        
        // Проверяем стимуляторы (передоз)
        val stimulantGroups = listOf(
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("amphetamine"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("methamphetamine"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("mephedrone"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("alpha_pvp"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("cocaine")
        )
        
        for (groupKey in stimulantGroups) {
            val gs = playerState.groups[groupKey] ?: continue
            if (now < gs.overdoseUntil) {
                shouldPlayParanoia = true
                intensity = 3 // постоянно при передозе
                break
            }
        }
        
        // Проверяем эйфоретики (передоз)
        val mdmaGroup = me.manulcraft.manuldrugs.v2.model.DrugGroupKey("mdma")
        val mdmaState = playerState.groups[mdmaGroup]
        mdmaState?.let { gs ->
            if (now < gs.overdoseUntil) {
                shouldPlayParanoia = true
                intensity = 3 // постоянно при передозе
            }
        }
        
        if (shouldPlayParanoia) {
            playParanoiaSound(p, intensity)
        }
    }
    
    private val paranoiaSounds = listOf(
        "ambient.cave",
        "ambient.basalt_deltas.loop",
        "ambient.nether_wastes.mood",
        "ambient.soul_sand_valley.mood",
        "ambient.warped_forest.mood",
        "ambient.crimson_forest.mood",
        "entity.phantom.bite",
        "entity.vex.charge",
        "entity.enderman.scream",
        "entity.evoker.prepare_attack",
        "entity.evoker.cast_spell",
        "entity.warden.sonic_charge",
        "block.sculk_shrieker.shriek",
        "entity.creeper.primed",
        "entity.warden.heartbeat",
        "entity.warden.agitated",
        "entity.warden.listening",
        "entity.elder_guardian.ambient",
        "entity.ravager.roar",
        "entity.ender_dragon.growl",
        "entity.enderman.stare",
        "entity.zombie_villager.converted",
        "block.conduit.ambient.short",
        "entity.strider.hurt_screaming",
        "block.sculk_sensor.clicking",
        "entity.silverfish.ambient",
        "entity.bat.takeoff",
        "entity.spider.ambient",
        "entity.warden.step",
        "entity.player.death",
        "block.campfire.crackle",
        "block.candle.ambient",
        "block.furnace.fire_crackle",
        "weather.rain",
        "item.bottle.empty",
        "block.bubble_column.whirlpool.inside",
        "item.chorus_fruit.teleport",
        "entity.player.hurt",
        "entity.player.hurt_small",
        "entity.puffer_fish.blow_out",
        "entity.player.burp",
        "block.lava.extinguish",
        "block.conduit.ambient",
        "particle.soul_escape",
        "entity.item.pickup",
        "block.sand.break",
        "block.gravel.break",
        "entity.generic.eat",
        "entity.experience_orb.pickup",
        "entity.illusioner.prepare_blindness",
        "block.beacon.ambient",
        "particle.soul_escape"
    )
    
    // Храним последний тик, когда играл звук паранойи для каждого игрока
    private val lastParanoiaSoundTick = HashMap<java.util.UUID, Long>()
    
    private fun playParanoiaSound(p: org.bukkit.entity.Player, intensity: Int) {
        // Определяем интервал проигрывания в зависимости от интенсивности
        val intervalTicks = when (intensity) {
            1 -> 200L + Random.nextLong(0, 200L) // иногда: каждые 10-20 секунд (200-400 тиков)
            2 -> 100L + Random.nextLong(0, 100L) // часто: каждые 5-10 секунд (100-200 тиков)
            3 -> 40L + Random.nextLong(0, 40L) // постоянно: каждые 2-4 секунды (40-80 тиков)
            else -> 200L
        }
        
        val lastTick = lastParanoiaSoundTick.getOrDefault(p.uniqueId, 0L)
        if (tick - lastTick < intervalTicks) return
        
        // Выбираем случайный звук
        val soundName = paranoiaSounds[Random.nextInt(paranoiaSounds.size)]
        
        // Пытаемся воспроизвести звук
        try {
            // Пробуем как enum Sound (конвертируем имя: ambient.cave -> AMBIENT_CAVE)
            val soundEnumName = soundName.uppercase().replace(".", "_")
            val sound = runCatching {
                org.bukkit.Sound.valueOf(soundEnumName)
            }.getOrNull()
            
            if (sound != null) {
                p.playSound(p.location, sound, 0.5f, 1.0f)
            } else {
                // Если не нашли как enum, пробуем как строку (для кастомных звуков из resource pack)
                // В Paper/Spigot можно проигрывать звуки по имени напрямую
                try {
                    p.playSound(p.location, soundName, 0.5f, 1.0f)
                } catch (e: Exception) {
                    // Если и это не сработало, используем fallback звук
                    p.playSound(p.location, org.bukkit.Sound.AMBIENT_CAVE, 0.5f, 1.0f)
                }
            }
        } catch (e: Exception) {
            // Игнорируем ошибки проигрывания звуков
        }
        
        lastParanoiaSoundTick[p.uniqueId] = tick
    }
    
    // Храним последние тики для эффектов движения
    private val lastArmSwingTick = HashMap<java.util.UUID, Long>()
    private val lastJumpTick = HashMap<java.util.UUID, Long>()
    private val lastMoveDriftTick = HashMap<java.util.UUID, Long>()
    
    private fun checkMovementEffects(p: org.bukkit.entity.Player, now: Long) {
        val playerState = getCachedPlayerState(p.uniqueId)
        
        // Ударение рукой: кокаин, метамфетамин с 7 балла, при передозе часто (каждые 2 секунды)
        val cocaineGroup = me.manulcraft.manuldrugs.v2.model.DrugGroupKey("cocaine")
        val methGroup = me.manulcraft.manuldrugs.v2.model.DrugGroupKey("methamphetamine")
        
        val cocaineState = playerState.groups[cocaineGroup]
        val methState = playerState.groups[methGroup]
        
        var shouldArmSwing = false
        var armSwingInterval = 100L // По умолчанию каждые 5 секунд
        
        cocaineState?.let { gs ->
            val high = gs.high()
            val isOverdosed = now < gs.overdoseUntil
            if (high >= 7 || isOverdosed) {
                shouldArmSwing = true
                if (isOverdosed) {
                    armSwingInterval = 40L // При передозе каждые 2 секунды (40 тиков)
                }
            }
        }
        
        if (!shouldArmSwing) {
            methState?.let { gs ->
                val high = gs.high()
                val isOverdosed = now < gs.overdoseUntil
                if (high >= 7 || isOverdosed) {
                    shouldArmSwing = true
                    if (isOverdosed) {
                        armSwingInterval = 40L // При передозе каждые 2 секунды
                    }
                }
            }
        }
        
        if (shouldArmSwing) {
            val lastTick = lastArmSwingTick.getOrDefault(p.uniqueId, 0L)
            if (tick - lastTick >= armSwingInterval) {
                p.swingMainHand()
                lastArmSwingTick[p.uniqueId] = tick
            }
        } else {
            lastArmSwingTick.remove(p.uniqueId)
        }
        
        // Прыжки: мефедрон, мдма, крэк, альфа пвп с 7 балла, при передозе часто
        val jumpGroups = listOf(
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("mephedrone"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("mdma"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("cocaine"), // крэк в группе cocaine
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("alpha_pvp")
        )
        
        var shouldJump = false
        var jumpInterval = 100L // По умолчанию каждые 5 секунд
        var isJumpOverdosed = false
        
        for (groupKey in jumpGroups) {
            val gs = playerState.groups[groupKey] ?: continue
            val high = gs.high()
            val isOverdosed = now < gs.overdoseUntil
            if (high >= 7 || isOverdosed) {
                shouldJump = true
                if (isOverdosed) {
                    jumpInterval = 60L // При передозе часто (каждые 3 секунды)
                    isJumpOverdosed = true
                }
                break
            }
        }
        
        if (shouldJump) {
            val lastTick = lastJumpTick.getOrDefault(p.uniqueId, 0L)
            if (tick - lastTick >= jumpInterval) {
                if (Random.nextDouble() < 0.3) { // 30% шанс
                    // Ванильная высота прыжка (стандартная высота прыжка игрока в Minecraft)
                    // Используем стандартную высоту прыжка, чтобы прыжки были как обычные
                    if (p.isOnGround) {
                        p.velocity = p.velocity.setY(0.42) // Стандартная ванильная высота прыжка
                    }
                    lastJumpTick[p.uniqueId] = tick
                }
            }
        } else {
            lastJumpTick.remove(p.uniqueId)
        }
        
        // Случайные движения: все стимуляторы, эйфоретики с 5 балла, при передозе часто у всех кроме героина
        val stimulantGroups = listOf(
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("amphetamine"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("methamphetamine"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("mephedrone"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("alpha_pvp"),
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("cocaine")
        )
        val euphoriantGroups = listOf(
            me.manulcraft.manuldrugs.v2.model.DrugGroupKey("mdma")
        )
        
        var shouldMoveDrift = false
        var moveDriftInterval = 100L // По умолчанию каждые 5 секунд
        
        // Проверяем стимуляторы и эйфоретики с 5 балла
        for (groupKey in stimulantGroups + euphoriantGroups) {
            val gs = playerState.groups[groupKey] ?: continue
            val high = gs.high()
            val isOverdosed = now < gs.overdoseUntil
            if (high >= 5 || isOverdosed) {
                shouldMoveDrift = true
                if (isOverdosed) {
                    moveDriftInterval = 60L // При передозе часто (каждые 3 секунды)
                }
                break
            }
        }
        
        // При передозе часто у всех кроме героина
        if (!shouldMoveDrift) {
            val heroinGroup = me.manulcraft.manuldrugs.v2.model.DrugGroupKey("heroin")
            for ((groupKey, gs) in playerState.groups) {
                if (groupKey == heroinGroup) continue // Пропускаем героин
                if (now < gs.overdoseUntil) {
                    shouldMoveDrift = true
                    moveDriftInterval = 60L // При передозе часто
                    break
                }
            }
        }
        
        if (shouldMoveDrift) {
            val lastTick = lastMoveDriftTick.getOrDefault(p.uniqueId, 0L)
            if (tick - lastTick >= moveDriftInterval) {
                // Применяем случайное движение только когда игрок не двигается
                if (p.velocity.lengthSquared() <= 0.01) {
                    val chance = 0.3 // 30% шанс
                    if (Random.nextDouble() < chance) {
                        val yawRad = Math.toRadians(p.location.yaw.toDouble())
                        val strength = 0.02 // Немного увеличиваем силу
                        val dir = if (Random.nextBoolean()) 1.0 else -1.0
                        val vx = -sin(yawRad) * strength * dir
                        val vz = cos(yawRad) * strength * dir
                        p.velocity = p.velocity.add(org.bukkit.util.Vector(vx, 0.0, vz))
                    }
                }
                lastMoveDriftTick[p.uniqueId] = tick
            }
        } else {
            lastMoveDriftTick.remove(p.uniqueId)
        }
    }
    
    // Кэшированная загрузка состояния игрока для оптимизации
    private fun getCachedPlayerState(uuid: java.util.UUID): PlayerDrugState {
        val cached = playerStateCache[uuid]
        val now = System.currentTimeMillis()
        
        if (cached != null && (now - cached.second) < CACHE_TTL_MS) {
            // Используем кэш
            return cached.first
        }
        
        // Загружаем новое состояние и обновляем кэш
        val state = engine.loadState(uuid)
        playerStateCache[uuid] = Pair(state, now)
        return state
    }
    
    // Кэшированная загрузка активных эффектов для оптимизации
    private fun getCachedActiveEffects(uuid: java.util.UUID, now: Long): List<me.manulcraft.manuldrugs.v2.model.ActiveCustomEffect> {
        val cached = activeEffectsCache[uuid]
        
        if (cached != null && (now - cached.second) < EFFECTS_CACHE_TTL_MS) {
            // Используем кэш, но фильтруем по времени
            return cached.first.filter { it.until > now }
        }
        
        // Загружаем новые эффекты и обновляем кэш
        val effects = engine.activeCustomEffects(uuid)
        activeEffectsCache[uuid] = Pair(effects, now)
        return effects.filter { it.until > now }
    }

    private fun apply(p: Player, type: String, level: Int) {
        when (type) {
            "random_jump" -> {
                // Прыжки теперь обрабатываются в checkMovementEffects
                return
            }
            "arm_swing" -> {
                // Ударение рукой теперь обрабатывается в checkMovementEffects
                return
            }
            "move_drift" -> {
                // Случайные движения теперь обрабатываются в checkMovementEffects
                return
            }
            "camera_shake" -> {
                // Покачивания теперь обрабатываются через PlayerMoveEvent
                // Здесь ничего не делаем, эффект применяется в onPlayerMove
                return
            }
            "camera_shake_horizontal" -> {
                // Покачивания влево-вправо - обрабатываются через PlayerMoveEvent
                return
            }
            "camera_shake_vertical" -> {
                // Покачивания вверх-вниз - обрабатываются через PlayerMoveEvent
                return
            }
            "camera_shake_mixed" -> {
                // Покачивания во все стороны - обрабатываются через PlayerMoveEvent
                return
            }
            "heroin_coma" -> {
                // Героиновый кумар - обрабатывается через PlayerMoveEvent
                return
            }
            "chat_yell" -> {
                val msg = when (level.coerceIn(1, 3)) {
                    1 -> "ААААА"
                    2 -> "АААААААА"
                    else -> "АААААААААА"
                }
                // Bukkit.broadcastMessage(Color.cc("&c${p.name}: &f$msg"))
                p.performCommand("lc АААААААААА")
            }
            "dispatch_lay" -> {
                val cmd = plugin.config.getString("integrations.lay.command", "lay {player}") ?: "lay {player}"
                dispatchConsole(cmd.replace("{player}", p.name))
            }
            "equip_wtf_mask" -> {
                // Apply skin only once per effect activation, with max 10 attempts
                val info = skinAttempts.getOrPut(p.uniqueId) { SkinAttemptInfo() }
                
                // If already applied or exceeded max attempts, skip silently
                if (info.applied || info.attempts >= 10) return
                
                // Throttle: don't spam attempts (max 1 per second)
                val now = System.currentTimeMillis()
                if (now - info.lastAttemptTime < 1000L) return
                info.lastAttemptTime = now
                
                // Try to apply skin (silently, no error logging)
                // We assume success after first attempt, but track attempts in case it fails
                runCatching {
                    p.performCommand("skin szalonazocha")
                    // PENIS Assume success after first attempt (we can't reliably check command result)
                    if (info.attempts == 0) {
                        info.applied = true
                    }
                }.onFailure {
                    // Only count failures, don't log to avoid spam
                    info.attempts++
                    // If exceeded max attempts, log once
                    if (info.attempts >= 10) {
                        plugin.logger.warning("Failed to apply skin for ${p.name} after 10 attempts, giving up")
                    }
                }
            }
        }
    }

    private fun dispatchConsole(commandLine: String) {
        try {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), commandLine)
        } catch (t: Throwable) {
            plugin.logger.warning("dispatchCommand failed for '$commandLine': ${t.message}")
        }
    }

    @EventHandler
    fun onChat(e: AsyncPlayerChatEvent) {
        val p = e.player
        val active = engine.activeCustomEffects(p.uniqueId)
        if (active.isEmpty()) return
        val types = active.map { it.type.lowercase() }.toSet()

        if ("alpha_chat_shout" in types) {
            val lvl = levelOf(active, "alpha_chat_shout").coerceIn(1, 2)
            val chance = if (lvl == 1) 0.30 else 0.60
            if (Random.nextDouble() < chance) {
                e.message = if (Random.nextBoolean()) "ААААААА" else "ААААААААА"
                return
            }
        }

        if ("chat_mute" in types) {
            if (Random.nextDouble() < 0.8) {
                e.isCancelled = true
                p.sendMessage(Color.cc(plugin.msg("chatMuted").ifEmpty { "&7Ты настолько вштыренный, что не можешь говорить." }))
                return
            }
        }

        var msg = e.message
        if ("chat_smile" in types) msg = applySmile(msg, levelOf(active, "chat_smile"))
        if ("chat_haha" in types) msg = applyHaha(msg, levelOf(active, "chat_haha"))
        if ("chat_dude" in types) msg = applyDude(msg, levelOf(active, "chat_dude"))
        e.message = msg
    }

    private fun levelOf(list: List<me.manulcraft.manuldrugs.v2.model.ActiveCustomEffect>, type: String): Int {
        return list.filter { it.type.equals(type, true) }.maxOfOrNull { it.level } ?: 1
    }

    private fun applySmile(msg: String, level: Int): String {
        val smiles = listOf("xd", ":D", "", "XD", "=D", "._.")
        val count = when (level.coerceIn(1, 3)) { 1 -> 1; 2 -> 3; else -> 5 }
        val words = msg.split(" ")
        if (words.isEmpty()) return msg
        val rnd = Random
        val insertions = (0 until count).map { rnd.nextInt(words.size + 1) }.sorted()
        val out = mutableListOf<String>()
        var idx = 0
        for (i in words.indices) {
            while (idx < insertions.size && insertions[idx] == i) {
                out += smiles[rnd.nextInt(smiles.size)]
                idx++
            }
            out += words[i]
        }
        while (idx < insertions.size) {
            out += smiles[rnd.nextInt(smiles.size)]
            idx++
        }
        return out.joinToString(" ")
    }

    private fun applyHaha(msg: String, level: Int): String {
        val reps = Random.nextInt(1, 4)
        val text = if (level <= 1) listOf("хаха", "ахавха", "вхахах").random() else listOf("ХАХАХА", "АВХАХ", "ХАЫХВХ").random()
        return "$msg ${text.repeat(reps)}"
    }

    private fun applyDude(msg: String, level: Int): String {
        val words = msg.split(" ").toMutableList()
        if (words.isEmpty()) return msg
        
        // Слова для вставки: "бро, бро...", "БРО..., БРО", "ЧУВАК..., ЧУВАК", "чел..., чел"
        val dudeWords = listOf("бро, бро...", "БРО..., БРО", "ЧУВАК..., ЧУВАК", "чел..., чел")
        
        val inserts = Random.nextInt(1, 2 + level.coerceAtMost(3))
        repeat(inserts) {
            val pos = Random.nextInt(0, words.size + 1)
            val dudeWord = dudeWords[Random.nextInt(dudeWords.size)]
            words.add(pos, dudeWord)
        }
        return words.joinToString(" ")
    }

    @EventHandler
    fun onPlayerMove(e: PlayerMoveEvent) {
        val p = e.player
        // Не применяем эффекты, если игрок мертв
        if (p.isDead) {
            // Очищаем все блокировки при смерти
            lastCameraAngles.remove(p.uniqueId)
            heroinComaActive.remove(p.uniqueId)
            lastPlayerPositions.remove(p.uniqueId)
            return
        }
        
        // Оптимизация: проверяем, изменилась ли позиция игрока (не обрабатываем если не изменилась)
        val lastPos = lastPlayerPositions[p.uniqueId]
        val currentPos = e.to
        if (lastPos != null) {
            // Проверяем изменение позиции с небольшой погрешностью (0.01 блока)
            val dx = kotlin.math.abs(currentPos.x - lastPos.x)
            val dy = kotlin.math.abs(currentPos.y - lastPos.y)
            val dz = kotlin.math.abs(currentPos.z - lastPos.z)
            val dyaw = kotlin.math.abs(currentPos.yaw - lastPos.yaw)
            val dpitch = kotlin.math.abs(currentPos.pitch - lastPos.pitch)
            
            // Если позиция и углы не изменились значительно, пропускаем обработку
            if (dx < 0.01 && dy < 0.01 && dz < 0.01 && dyaw < 0.1 && dpitch < 0.1) {
                return
            }
        }
        lastPlayerPositions[p.uniqueId] = currentPos.clone()
        
        val now = System.currentTimeMillis()
        val effects = getCachedActiveEffects(p.uniqueId, now)
        
        // Проверяем эффекты покачиваний
        val shakeHorizontal = effects.firstOrNull { it.type.equals("camera_shake_horizontal", true) && it.until > now }
        val shakeVertical = effects.firstOrNull { it.type.equals("camera_shake_vertical", true) && it.until > now }
        val shakeMixed = effects.firstOrNull { it.type.equals("camera_shake_mixed", true) && it.until > now }
        
        // Применяем покачивания
        when {
            shakeMixed != null -> {
                applyCameraShakeMixed(p, e, shakeMixed.level)
            }
            shakeHorizontal != null -> {
                applyCameraShakeHorizontal(p, e, shakeHorizontal.level)
            }
            shakeVertical != null -> {
                applyCameraShakeVertical(p, e, shakeVertical.level)
            }
        }
        
        // Проверяем героиновый кумар (с гистерезисом: включается с 8, отключается с 6)
        val heroinGroup = DrugGroupKey("heroin")
        val playerState = getCachedPlayerState(p.uniqueId)
        val heroinState = playerState.groups[heroinGroup]
        
        val isHeroinComaActive = heroinState?.let { gs ->
            val high = gs.high()
            val lastSubstance = gs.lastSubstanceKey
            val isHeroin = lastSubstance?.key?.equals("heroin", true) == true
            
            if (!isHeroin) {
                false
            } else {
                val wasActive = heroinComaActive.getOrDefault(p.uniqueId, false)
                when {
                    high >= 8 -> true // Включаем с 8
                    high < 6 -> false // Отключаем с 6
                    else -> wasActive // Между 6 и 8 оставляем как было (гистерезис)
                }
            }
        } ?: false
        
        // Сохраняем состояние
        if (isHeroinComaActive) {
            heroinComaActive[p.uniqueId] = true
            applyHeroinComa(p, e)
        } else {
            heroinComaActive[p.uniqueId] = false
            // Очищаем сохраненные углы и время, если эффект не активен
            lastCameraAngles.remove(p.uniqueId)
            heroinStartTime.remove(p.uniqueId)
        }
    }
    
    private fun applyCameraShakeHorizontal(p: Player, e: PlayerMoveEvent, level: Int) {
        val strength = (0.5 + 0.3 * level.coerceIn(1, 3)).toFloat()
        val shakeAmount = ((Random.nextDouble() * 2 - 1) * strength).toFloat() // -strength до +strength
        
        val newYaw = normalizeYaw(e.to.yaw + shakeAmount)
        val newPitch = e.to.pitch
        
        e.to.yaw = newYaw
        e.to.pitch = newPitch
    }
    
    private fun applyCameraShakeVertical(p: Player, e: PlayerMoveEvent, level: Int) {
        val strength = (0.5 + 0.3 * level.coerceIn(1, 3)).toFloat()
        val shakeAmount = ((Random.nextDouble() * 2 - 1) * strength).toFloat()
        
        val newYaw = e.to.yaw
        val newPitch = (e.to.pitch + shakeAmount).coerceIn(-90f, 90f)
        
        e.to.yaw = newYaw
        e.to.pitch = newPitch
    }
    
    private fun applyCameraShakeMixed(p: Player, e: PlayerMoveEvent, level: Int) {
        val strength = (0.8 + 0.4 * level.coerceIn(1, 3)).toFloat()
        val shakeYaw = ((Random.nextDouble() * 2 - 1) * strength).toFloat()
        val shakePitch = ((Random.nextDouble() * 2 - 1) * strength).toFloat()
        
        val newYaw = normalizeYaw(e.to.yaw + shakeYaw)
        val newPitch = (e.to.pitch + shakePitch).coerceIn(-90f, 90f)
        
        e.to.yaw = newYaw
        e.to.pitch = newPitch
    }
    
    private fun applyHeroinComa(p: Player, e: PlayerMoveEvent) {
        // Получаем или инициализируем начальные углы (сохраняем при первом применении эффекта)
        val initialAngles = lastCameraAngles.getOrPut(p.uniqueId) {
            Pair(e.from.yaw, e.from.pitch)
        }
        
        // Получаем время начала для плавного эффекта
        val startTime = heroinStartTime.getOrPut(p.uniqueId) { System.currentTimeMillis() }
        val elapsedSec = (System.currentTimeMillis() - startTime) / 1000f
        
        // Плавно увеличиваем смещение вверх (4 градуса в секунду)
        val offset = elapsedSec * 4f
        
        // Тянем экран вверх (уменьшаем pitch, делая его более отрицательным)
        val targetPitch = (initialAngles.second - offset).coerceIn(-90f, 90f)
        
        // Блокируем поворот взгляда игроком - фиксируем yaw и pitch на начальных значениях (с плавным смещением pitch вверх)
        e.to.yaw = initialAngles.first
        e.to.pitch = targetPitch
    }
    
    private fun normalizeYaw(yaw: Float): Float {
        var normalized = yaw
        while (normalized < -180f) normalized += 360f
        while (normalized > 180f) normalized -= 360f
        return normalized
    }
    
    @EventHandler
    fun onPlayerQuit(e: PlayerQuitEvent) {
        // Очищаем данные при выходе игрока
        val uuid = e.player.uniqueId
        lastCameraAngles.remove(uuid)
        heroinComaActive.remove(uuid)
        heroinStartTime.remove(uuid)
        lastParanoiaSoundTick.remove(uuid)
        lastArmSwingTick.remove(uuid)
        lastJumpTick.remove(uuid)
        lastMoveDriftTick.remove(uuid)
        playerStateCache.remove(uuid) // Очищаем кэш состояния
        activeEffectsCache.remove(uuid) // Очищаем кэш эффектов
        lastPlayerPositions.remove(uuid) // Очищаем кэш позиций
    }
    
    @EventHandler
    fun onPlayerDeath(e: org.bukkit.event.entity.PlayerDeathEvent) {
        // Очищаем данные эффектов при смерти игрока
        val uuid = e.entity.uniqueId
        lastCameraAngles.remove(uuid)
        heroinComaActive.remove(uuid)
        heroinStartTime.remove(uuid)
        lastParanoiaSoundTick.remove(uuid)
        lastArmSwingTick.remove(uuid)
        lastJumpTick.remove(uuid)
        lastMoveDriftTick.remove(uuid)
        skinAttempts.remove(uuid)
        playerStateCache.remove(uuid) // Очищаем кэш состояния
        activeEffectsCache.remove(uuid) // Очищаем кэш эффектов
        lastPlayerPositions.remove(uuid) // Очищаем кэш позиций
    }
    
    @EventHandler
    fun onPlayerRespawn(e: org.bukkit.event.player.PlayerRespawnEvent) {
        // Очищаем все блокировки при респавне игрока (на всякий случай)
        val uuid = e.player.uniqueId
        lastCameraAngles.remove(uuid)
        heroinComaActive.remove(uuid)
        heroinStartTime.remove(uuid)
        lastParanoiaSoundTick.remove(uuid)
        lastArmSwingTick.remove(uuid)
        lastJumpTick.remove(uuid)
        lastMoveDriftTick.remove(uuid)
        skinAttempts.remove(uuid)
        playerStateCache.remove(uuid) // Очищаем кэш состояния
        activeEffectsCache.remove(uuid) // Очищаем кэш эффектов
        lastPlayerPositions.remove(uuid) // Очищаем кэш позиций
    }
}


