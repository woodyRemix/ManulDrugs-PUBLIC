package me.manulcraft.manuldrugs.v2.engine

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.model.*
import me.manulcraft.manuldrugs.v2.persistence.DrugStateRepository
import me.manulcraft.manuldrugs.v2.crops.Quality
import me.manulcraft.manuldrugs.v2.crops.growbox.MarijuanaQualityEffects
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Item
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Vector
import java.util.UUID
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

class DrugsEngineV2(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val repo: DrugStateRepository,
    private val cfg: DrugsConfig,
    private val actionBar: ActionBarRenderer
) : Listener {
    private val cache = HashMap<UUID, PlayerDrugState>()
    private val pending = HashMap<UUID, PendingConsume>()
    private val actionBarShowUntil = HashMap<UUID, Long>()
    // Храним UUID предметов, которые нельзя подобрать (эффект "вырывания" при передозе)
    private val nonPickupableItems = HashSet<java.util.UUID>()
    // Список материалов для эффекта "вырывания" (загружается из конфига)
    private val vomitMaterials: List<Material> = loadVomitMaterials()

    private data class PendingConsume(
        val taskId: Int,
        val untilMs: Long
    )
    
    /**
     * Загружает список материалов для эффекта "вырывания" из конфига
     */
    private fun loadVomitMaterials(): List<Material> {
        val defaultMaterials = listOf(
            "GREEN_TERRACOTTA",
            "SOUL_SAND",
            "LIME_CONCRETE_POWDER" // Зеленый песок (lime concrete powder)
        )
        
        val materialsList = plugin.config.getStringList("mechanics.overdose.vomitMaterials")
        val materials = if (materialsList.isNotEmpty()) {
            materialsList.mapNotNull { materialName ->
                try {
                    Material.valueOf(materialName.uppercase())
                } catch (e: IllegalArgumentException) {
                    plugin.logger.warning("[DrugsEngine] Unknown vomit material: $materialName, skipping")
                    null
                }
            }
        } else {
            // Используем материалы по умолчанию
            defaultMaterials.mapNotNull { materialName ->
                try {
                    Material.valueOf(materialName)
                } catch (e: IllegalArgumentException) {
                    plugin.logger.warning("[DrugsEngine] Unknown default vomit material: $materialName, skipping")
                    null
                }
            }
        }
        
        if (materials.isEmpty()) {
            plugin.logger.warning("[DrugsEngine] No valid vomit materials found, using default: GREEN_TERRACOTTA")
            return listOf(Material.GREEN_TERRACOTTA)
        }
        
        plugin.logger.info("[DrugsEngine] Loaded ${materials.size} vomit materials: ${materials.map { it.name }}")
        return materials
    }

    fun tickAllOnline() {
        val now = System.currentTimeMillis()
        for (p in Bukkit.getOnlinePlayers()) {
            val st = state(p.uniqueId)
            // Оптимизация: пропускаем игроков без активных состояний (нет кайфа, комедown, зависимости)
            val hasActiveState = st.groups.values.any { gs ->
                gs.high() > 0 || 
                gs.comedownStartedAt > 0 || 
                gs.dependency > 0 || 
                gs.overdoseUntil > now ||
                gs.highExpiries.isNotEmpty() ||
                gs.nextToleranceDecayAt > 0 ||
                gs.nextDependencyDecayAt > 0 ||
                gs.nextCravingAt > 0
            }
            // Если нет активных состояний, пропускаем обработку (экономия ресурсов)
            if (!hasActiveState) continue
            tickPlayer(p, st, now)
        }
    }

    fun activeCustomEffects(uuid: UUID): List<ActiveCustomEffect> {
        val ps = cache[uuid] ?: return emptyList()
        return ps.groups.values.flatMap { it.activeCustomEffects.values }
    }

    /**
     * @return true if consume succeeded and state/effects were applied; false if blocked (e.g. wrong method / overdose).
     */
    fun consume(
        p: Player,
        substance: DrugSubstanceConfig,
        method: ConsumeMethodKey,
        onApplied: (() -> Unit)? = null,
        quality: me.manulcraft.manuldrugs.v2.crops.Quality? = null
    ): Boolean {
        val now = System.currentTimeMillis()

        // Pending lock: while Darkness delay is running, block any other consumes.
        pending[p.uniqueId]?.let { pend ->
            if (now < pend.untilMs) {
                plugin.logger.info("[DrugsEngine] consume blocked: pending lock for substance=${substance.key.key}, method=$method, player=${p.name}, until=${pend.untilMs}, now=$now")
                p.sendMessage(Color.cc(plugin.msg("consumePending").ifBlank { "&cПодожди немного..." }))
                return false
            } else {
                // stale
                pending.remove(p.uniqueId)
            }
        }

        val ps = state(p.uniqueId)
        val gs = ps.groups.getOrPut(substance.group) { GroupDrugState(substance.group) }

        val groupCfg = cfg.groups[substance.group] ?: run {
            plugin.logger.warning("[DrugsEngine] consume failed: no group config for group=${substance.group}, substance=${substance.key.key}, method=$method, player=${p.name}")
            return false
        }
        val delta = substance.methods[method] ?: run {
            plugin.logger.warning("[DrugsEngine] consume failed: no method $method for substance=${substance.key.key}, available methods=${substance.methods.keys}, player=${p.name}")
            p.sendMessage(Color.cc("&cНельзя употребить этим способом."))
            return false
        }

        // Overdose behavior: blocking re-use must be configurable (TЗ requirement).
        val blockDuringOverdose = plugin.config.getBoolean("mechanics.overdose.blockConsume", false)
        if (blockDuringOverdose && now < gs.overdoseUntil) {
            plugin.logger.info("[DrugsEngine] consume blocked: overdose active for substance=${substance.key.key}, method=$method, player=${p.name}, overdoseUntil=${gs.overdoseUntil}, now=$now")
            p.sendMessage(Color.cc(plugin.msg("overdoseActive").ifEmpty { "&cТы в передозе, подожди." }))
            return false
        }

        // mark tried
        gs.tried = true
        // remember last substance for withdrawal prompts
        // если это ляпка, запоминаем как основной гашиш
        val recordSubstanceKey = when (substance.key.key) {
            "hashish_lump_manul" -> SubstanceKey("hashish_manul_ferruginea")
            "hashish_lump_pakistan" -> SubstanceKey("hashish_pakistan")
            else -> substance.key
        }
        gs.lastSubstanceKey = recordSubstanceKey
        
        // unlock substance by default policy (consume succeeded)
        ps.unlockedSubstances.add(substance.key)
        // если это ляпка, также открываем основной гашиш
        if (substance.key.key == "hashish_lump_manul") ps.unlockedSubstances.add(SubstanceKey("hashish_manul_ferruginea"))
        if (substance.key.key == "hashish_lump_pakistan") ps.unlockedSubstances.add(SubstanceKey("hashish_pakistan"))

        // Clear comedown on new use (as per requirement: "если принять вещество, отхода убираются").
        // Но для марихуаны высокого качества может не быть отходов
        // Проверяем, является ли вещество марихуаной по ключу, а не по наличию quality
        val isMarijuana = quality != null && (
            substance.key.key.contains("marijuana", ignoreCase = true) ||
            substance.key.key.contains("hashish", ignoreCase = true) ||
            substance.key.key.contains("weed", ignoreCase = true)
        )
        if (!isMarijuana) {
            gs.comedownStartedAt = 0L
        } else {
            // Для марихуаны проверяем качество - может не быть отходов
            // Если отходов не будет, то comedownStartedAt остается как есть (не устанавливаем в 0)
            if (quality != null && MarijuanaQualityEffects.shouldHaveComedown(quality)) {
                gs.comedownStartedAt = 0L
            }
            // Если отходов не будет (shouldHaveComedown вернул false), то comedownStartedAt не трогаем
        }

        // Apply deltas with clamp 0..10
        // Для марихуаны применяем модификаторы качества
        val (applyTolerance, applyDependency) = if (isMarijuana && quality != null) {
            MarijuanaQualityEffects.shouldApplyToleranceAndDependency(quality)
        } else {
            Pair(true, true)
        }
        
        if (applyTolerance) {
            gs.tolerance = Clamp.score010(gs.tolerance + delta.tolerance)
        }
        if (applyDependency) {
            gs.dependency = Clamp.score010(gs.dependency + delta.dependency)
        }

        // High is timer-based: each +1 is a point expiring after configured duration
        // Для марихуаны добавляем бонус к эффекту в зависимости от качества
        val effectBonus = if (isMarijuana && quality != null) {
            MarijuanaQualityEffects.getEffectBonus(quality)
        } else {
            0
        }
        val pointMs = groupCfg.high.pointDurationSeconds.coerceAtLeast(1) * 1000L
        val addHigh = (delta.high.coerceAtLeast(0) + effectBonus)
        val canAdd = (10 - gs.high()).coerceAtLeast(0)
        val willAdd = min(addHigh, canAdd)
        repeat(willAdd) { gs.highExpiries.add(now + pointMs) }
        normalizeHigh(gs, now)

        // Schedule tolerance decay
        gs.lastUseAt = now
        gs.nextToleranceDecayAt = now + groupCfg.tolerance.decayMinutes.coerceAtLeast(1) * 60_000L

        // Schedule dependency decay (similar to tolerance decay)
        // Время распада зависит от текущего уровня зависимости:
        // 10 баллов - каждую минуту (1 минута)
        // 9 баллов - каждые 2 минуты
        // 8 баллов - каждые 3 минуты
        // и т.д. (формула: decayMinutes = 11 - dependency)
        // Всегда обновляем таймер при употреблении, если зависимость > 0
        if (gs.dependency > 0) {
            val decayMinutes = (11 - gs.dependency).coerceAtLeast(1) // 10 -> 1, 9 -> 2, ..., 1 -> 10
            gs.nextDependencyDecayAt = now + decayMinutes * 60_000L
        }

        // Schedule craving deadline
        val dep = gs.dependency
        val craveMins = groupCfg.dependency.cravingMinutesByPoint[dep] ?: groupCfg.dependency.cravingMinutesByPoint[1] ?: 60
        gs.nextCravingAt = now + craveMins * 60_000L

        // Clear withdrawal on use (but it may re-trigger depending on rules)
        gs.withdrawalActive = false
        gs.nextWithdrawalMsgAt = 0L

        // Apply immediate darkness (global rule)
        val darkSeconds = plugin.config.getInt("mechanics.darknessSecondsOnUse", 3).coerceAtLeast(0)
        if (darkSeconds > 0) {
            val pt = org.bukkit.potion.PotionEffectType.DARKNESS
            p.addPotionEffect(org.bukkit.potion.PotionEffect(pt, darkSeconds * 20, 0, true, false, false))
        }

        // Determine tier from current High (after use) + tolerance penalties
        val high = gs.high()
        // Tier используется только для вычисления штрафов толерантности
        val tier = DrugMath.finalTier(high, gs.tolerance, groupCfg.tolerance.tierPenaltyByPoint)
        var mult = DrugMath.durationMultiplierFromTolerance(gs.tolerance, groupCfg.tolerance.durationPenaltyByPoint)
        
        // Для марихуаны применяем модификаторы времени эффектов
        if (isMarijuana && quality != null) {
            val positiveMult = MarijuanaQualityEffects.getPositiveEffectDurationMultiplier(quality)
            mult *= positiveMult
        }
        
        // Эффекты применяются по high, а не по tier
        // Если high = 10, применяется передоз, иначе эффекты тира = high
        // ВАЖНО: если high = 10, передоз должен срабатывать ВСЕГДА при каждом употреблении
        // Проверяем передоз: high >= 10 И у вещества есть конфигурация передоза
        val baseShouldOverdose = high >= 10 && substance.overdose != null
        if (high >= 10 && substance.overdose == null) {
            // Логируем, если high >= 10, но у вещества нет конфигурации передоза
            plugin.logger.warning("[DrugsEngine] High >= 10 (${high}) for substance ${substance.key.key}, but no overdose config found!")
        }
        val shouldOverdose = if (isMarijuana && quality != null) {
            if (quality == Quality.LQ && baseShouldOverdose) {
                // Для LQ: +25% шанс передоза (увеличиваем базовый шанс на 25%)
                // Если базовый шанс был 100% (high >= 10), то теперь шанс передоза = 100% * 1.25 = 125% -> всегда передоз
                true // Всегда передоз для LQ, если базовый шанс был
            } else {
                MarijuanaQualityEffects.shouldOverdose(quality, baseShouldOverdose)
            }
        } else {
            baseShouldOverdose
        }
        
        // Логирование для отладки передоза (до отложенной задачи)
        if (high >= 10) {
            plugin.logger.info("[DrugsEngine] Overdose check (before delay): player=${p.name}, substance=${substance.key.key}, high=$high, hasOverdoseConfig=${substance.overdose != null}, baseShouldOverdose=$baseShouldOverdose, isMarijuana=$isMarijuana, quality=$quality, shouldOverdose=$shouldOverdose")
        }
        
        // Эффекты применяются по high: high = 0 -> tier 1, high = 1 -> tier 2, ..., high = 9 -> tier 10
        // Но если high = 10, применяется передоз, а не эффекты тира 10
        val effectsTier = if (high >= 10) {
            // При high >= 10 применяется передоз, эффекты тира не нужны
            10 // Но они не будут применены, так как shouldOverdose = true
        } else {
            // Эффекты применяются по high: high = 9 -> tier 10 (high + 1)
            high + 1
        }
        val delayTicks = (darkSeconds * 20L).coerceAtLeast(0L)
        // "3 секунды перед эффектами" => эффекты вещества применяем ПОСЛЕ задержки.
        // We also set pending lock for the same period to avoid race/stacking and keep context stable.
        val untilMs = now + darkSeconds * 1000L
        val taskId = Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            val uuid = p.uniqueId
            try {
                // Проверяем, что игрок все еще онлайн
                val onlinePlayer = Bukkit.getPlayer(uuid) ?: run {
                    //plugin.logger.warning("[DrugsEngine] Player $uuid is not online when applying effects")
                    return@Runnable
                }
                if (!onlinePlayer.isOnline) {
                    //plugin.logger.warning("[DrugsEngine] Player ${onlinePlayer.name} is not online when applying effects")
                    return@Runnable
                }
                
                // Re-fetch the current cached state object (it may have been reloaded),
                // but keep tier/mult frozen by pending lock policy.
                val ps2 = state(uuid)
                val gs2 = ps2.groups.getOrPut(substance.group) { GroupDrugState(substance.group) }
                val now2 = System.currentTimeMillis()

                // Для марихуаны применяем модификатор времени негативных эффектов
                var effectMult = mult
                if (isMarijuana && quality != null) {
                    val negativeMult = MarijuanaQualityEffects.getNegativeEffectDurationMultiplier(quality)
                    // Применяем модификатор к негативным эффектам
                    // Для упрощения применяем ко всем эффектам (в будущем можно разделить на позитивные и негативные)
                    effectMult *= negativeMult
                }
                
                // Эффекты применяются по high, а не по tier
                // Если high = 9, применяются эффекты тира 9
                // Если high = 10, применяется передоз
                val currentHigh = gs2.high()
                // Эффекты применяются напрямую по high: high = 1 -> tier 1, high = 2 -> tier 2, ..., high = 9 -> tier 9
                // high = 0 не должен давать эффекты, high = 10 дает передоз
                val effectsTier = if (currentHigh <= 0) {
                    1 // Минимальный тир, но эффекты не должны применяться при high = 0
                } else if (currentHigh >= 10) {
                    10 // Для передоза, но передоз применяется отдельно
                } else {
                    currentHigh // high = 1 -> tier 1, high = 9 -> tier 9
                }
                
                // Логирование для отладки передоза (в отложенной задаче)
                // ВАЖНО: shouldOverdose был вычислен ДО отложенной задачи, но currentHigh может измениться
                if (currentHigh >= 10) {
                    // Пересчитываем shouldOverdose на основе актуального currentHigh
                    val currentBaseShouldOverdose = currentHigh >= 10 && substance.overdose != null
                    val currentShouldOverdose = if (isMarijuana && quality != null) {
                        if (quality == Quality.LQ && currentBaseShouldOverdose) {
                            true
                        } else {
                            MarijuanaQualityEffects.shouldOverdose(quality, currentBaseShouldOverdose)
                        }
                    } else {
                        currentBaseShouldOverdose
                    }
                    plugin.logger.info("[DrugsEngine] High >= 10 detected (in delayed task): player=${onlinePlayer.name}, substance=${substance.key.key}, currentHigh=$currentHigh, hasOverdoseConfig=${substance.overdose != null}, originalShouldOverdose=$shouldOverdose, recalculatedShouldOverdose=$currentShouldOverdose")
                    // Используем пересчитанное значение
                    if (currentShouldOverdose && !shouldOverdose) {
                        plugin.logger.warning("[DrugsEngine] Overdose should trigger but original shouldOverdose was false! Using recalculated value.")
                    }
                }
                
                // Применяем эффекты по high, а не по tier
                // ВАЖНО: Пересчитываем shouldOverdose на основе актуального currentHigh
                // потому что high мог измениться между вычислением shouldOverdose и выполнением этой задачи
                val currentBaseShouldOverdose = currentHigh >= 10 && substance.overdose != null
                val currentShouldOverdose = if (isMarijuana && quality != null) {
                    if (quality == Quality.LQ && currentBaseShouldOverdose) {
                        true
                    } else {
                        MarijuanaQualityEffects.shouldOverdose(quality, currentBaseShouldOverdose)
                    }
                } else {
                    currentBaseShouldOverdose
                }
                
                // Используем пересчитанное значение currentShouldOverdose вместо старого shouldOverdose
                if (currentShouldOverdose) {
                    applyOverdose(onlinePlayer, substance, groupCfg, now2, gs2, effectMult)
                } else if (currentHigh > 0) {
                    // Применяем эффекты только если high > 0
                    // Если high >= 10, но передоз не сработал (нет конфигурации), применяем эффекты тира 10
                    if (currentHigh >= 10) {
                        // Если нет конфигурации передоза, применяем эффекты максимального тира
                        val maxTier = substance.effectsByTier.keys.maxOrNull() ?: 10
                        applyTierEffects(onlinePlayer, substance, maxTier, effectMult, now2, gs2)
                    } else {
                        applyTierEffects(onlinePlayer, substance, effectsTier, effectMult, now2, gs2)
                    }
                }

                save(uuid, ps2)
                onApplied?.invoke()
            } finally {
                pending.remove(uuid)
            }
        }, delayTicks).taskId
        pending[p.uniqueId] = PendingConsume(taskId = taskId, untilMs = untilMs)

        // Persist
        save(p.uniqueId, ps)
        // Show actionbar for 1 minute after consumption
        actionBarShowUntil[p.uniqueId] = now + 60_000L
        // Передоз показывается только если high >= 10 И overdoseUntil > now
        val currentHigh = gs.high()
        val isOverdosed = currentHigh >= 10 && now < gs.overdoseUntil
        actionBar.render(p, currentHigh.toDouble(), overdosed = isOverdosed)
        p.sendMessage(Color.cc(plugin.msg("used").replace("{substance}", substance.displayName).ifEmpty { "&aУпотреблено: &f${substance.displayName}" }))
        return true
    }

    private fun withdrawalPromptEnabled(): Boolean =
        plugin.config.getBoolean("mechanics.withdrawalPrompt.enabled", true)

    private fun withdrawalPromptMinSec(): Int =
        plugin.config.getInt("mechanics.withdrawalPrompt.minSeconds", 10).coerceIn(10, 300)

    private fun withdrawalPromptMaxSec(): Int =
        plugin.config.getInt("mechanics.withdrawalPrompt.maxSeconds", 300).coerceIn(10, 300)

    /**
     * Вычисляет интервал между сообщениями "хочу еще" в зависимости от уровня зависимости.
     * зависимость 0/10 - никогда (не вызывается)
     * зависимость 1/10 - каждые 10 минут (600 секунд)
     * зависимость 2/10 - каждые 9 минут (540 секунд)
     * зависимость 3/10 - каждые 8 минут (480 секунд)
     * зависимость 4/10 - каждые 7 минут (420 секунд)
     * зависимость 5/10 - каждые 6 минут (360 секунд)
     * зависимость 6/10 - каждые 5 минут (300 секунд)
     * зависимость 7/10 - каждые 4 минут (240 секунд)
     * зависимость 8/10 - каждые 3 минут (180 секунд)
     * зависимость 9/10 - каждые 2 минут (120 секунд)
     * зависимость 10/10 - каждую минуту (60 секунд)
     */
    private fun getWithdrawalPromptInterval(dependency: Int): Int {
        if (dependency <= 0) return Int.MAX_VALUE // Никогда
        if (dependency >= 10) return 60 // Каждую минуту
        // Формула: (11 - dependency) * 60 секунд
        return (11 - dependency) * 60
    }

    private fun scheduleNextWithdrawalMsg(now: Long, gs: GroupDrugState) {
        val dependency = gs.dependency
        val intervalSec = getWithdrawalPromptInterval(dependency)
        gs.nextWithdrawalMsgAt = now + intervalSec * 1000L
    }

    private fun withdrawalDrugName(gs: GroupDrugState, groupCfg: DrugGroupConfig): String {
        val last = gs.lastSubstanceKey ?: return groupCfg.displayName
        val sub = cfg.substances[last] ?: return groupCfg.displayName
        return sub.nameGenitive ?: sub.displayName
    }

    private fun getDependencyLevelText(dependency: Int): String {
        return when {
            dependency <= 2 -> plugin.msg("dependency.level.low").ifEmpty { "низкая" }
            dependency <= 5 -> plugin.msg("dependency.level.medium").ifEmpty { "средняя" }
            dependency <= 8 -> plugin.msg("dependency.level.high").ifEmpty { "высокая" }
            else -> plugin.msg("dependency.level.extreme").ifEmpty { "экстремальная" }
        }
    }

    private fun getToleranceLevelText(tolerance: Int): String {
        return when {
            tolerance <= 2 -> plugin.msg("tolerance.level.low").ifEmpty { "низкая" }
            tolerance <= 5 -> plugin.msg("tolerance.level.medium").ifEmpty { "средняя" }
            tolerance <= 8 -> plugin.msg("tolerance.level.high").ifEmpty { "высокая" }
            else -> plugin.msg("tolerance.level.extreme").ifEmpty { "экстремальная" }
        }
    }

    private fun sendWithdrawalPrompt(p: Player, gs: GroupDrugState, groupCfg: DrugGroupConfig) {
        val drug = withdrawalDrugName(gs, groupCfg)
        val variants = plugin.messages.list("withdrawalNeedMoreVariants")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val template = if (variants.isNotEmpty()) variants.random() else plugin.msg("withdrawalNeedMore")
        p.sendMessage(Color.cc(template.replace("{drug}", drug)))
    }

    enum class AdminUseMode { EFFECTS_ONLY, SIMULATE_CONSUME }

    /**
     * Admin command backend for `/md substances use <player> <substanceId> [tier] [-force]`.
     *
     * - If [tierOverride] is null: tier is computed from current High (+1) and (optionally) tolerance penalties.
     * - If [tierOverride] is set: that tier is used as base, then (optionally) tolerance tierPenalty/duration penalty apply.
     * - If player is overdosed (overdoseUntil > now) and [force] is false: returns blocked.
     */
    fun adminUse(
        adminName: String,
        target: Player,
        substance: DrugSubstanceConfig,
        tierOverride: Int?,
        force: Boolean,
        methodOverride: ConsumeMethodKey? = null
    ): Result<String> {
        val now = System.currentTimeMillis()
        val ps = state(target.uniqueId)
        val gs = ps.groups.getOrPut(substance.group) { GroupDrugState(substance.group) }

        if (!force && now < gs.overdoseUntil) {
            return Result.failure(IllegalStateException("blocked: overdosed"))
        }

        val mode = runCatching {
            AdminUseMode.valueOf(plugin.config.getString("admin.useMode", "EFFECTS_ONLY")!!.uppercase())
        }.getOrDefault(AdminUseMode.EFFECTS_ONLY)
        val includeTol = plugin.config.getBoolean("admin.includeTolerancePenalties", true)

        val groupCfg = cfg.groups[substance.group] ?: return Result.failure(IllegalStateException("unknown group"))

        // audit log
        plugin.logger.info(
            "[md-admin-use] by=$adminName target=${target.name} sub=${substance.key.key} mode=$mode tierOverride=${tierOverride ?: "auto"} force=$force includeTol=$includeTol"
        )

        return when (mode) {
            AdminUseMode.EFFECTS_ONLY -> {
                val applyDarkness = plugin.config.getBoolean("admin.effectsOnly.applyDarkness", false)
                if (applyDarkness) {
                    val darkSeconds = plugin.config.getInt("mechanics.darknessSecondsOnUse", 3).coerceAtLeast(0)
                    if (darkSeconds > 0) {
                        val pt = org.bukkit.potion.PotionEffectType.DARKNESS
                        target.addPotionEffect(org.bukkit.potion.PotionEffect(pt, darkSeconds * 20, 0, true, false, false))
                    }
                }

                // unlock
                ps.unlockedSubstances.add(substance.key)

                val baseTier = tierOverride?.coerceIn(1, 10) ?: DrugMath.computeTierFromHigh(gs.high())
                val tierPenalty = if (includeTol) DrugMath.tierPenaltyFromTolerance(gs.tolerance, groupCfg.tolerance.tierPenaltyByPoint) else 0
                val finalTier = (baseTier - tierPenalty).coerceAtLeast(1)
                val mult = if (includeTol) DrugMath.durationMultiplierFromTolerance(gs.tolerance, groupCfg.tolerance.durationPenaltyByPoint) else 1.0

                // tier 10 may map to overdose table if present
                if (baseTier == 10 && substance.overdose != null) {
                    applyOverdose(target, substance, groupCfg, now, gs, mult)
                    save(target.uniqueId, ps)
                    actionBarShowUntil[target.uniqueId] = now + 60_000L
                    val targetHigh = gs.high()
                    val isOverdosed = targetHigh >= 10 && now < gs.overdoseUntil
                    actionBar.render(target, targetHigh.toDouble(), overdosed = isOverdosed)
                    Result.success("ok: overdose tier10 applied (finalTier=$finalTier, mult=$mult)")
                } else {
                    val fx = substance.effectsByTier[finalTier] ?: TierEffects()
                    val amplifierMult = if (includeTol) DrugMath.durationMultiplierFromTolerance(gs.tolerance, groupCfg.tolerance.durationPenaltyByPoint) else 1.0
                    applyTierEffectsRaw(target, fx, durationMultiplier = mult, amplifierMultiplier = amplifierMult, now = now, gs = gs)
                    save(target.uniqueId, ps)
                    actionBarShowUntil[target.uniqueId] = now + 60_000L
                    val targetHigh = gs.high()
                    val isOverdosed = targetHigh >= 10 && now < gs.overdoseUntil
                    actionBar.render(target, targetHigh.toDouble(), overdosed = isOverdosed)
                    Result.success("ok: tier=$finalTier applied (baseTier=$baseTier, mult=$mult)")
                }
            }

            AdminUseMode.SIMULATE_CONSUME -> {
                // Choose method for deltas; default to first configured method.
                val method = methodOverride ?: substance.methods.keys.firstOrNull()
                if (method == null) return Result.failure(IllegalStateException("no methods"))

                // Simulate consume logic, but allow tier override.
                // mark tried + unlock
                gs.tried = true
                ps.unlockedSubstances.add(substance.key)

                val delta = substance.methods[method] ?: return Result.failure(IllegalStateException("bad method"))
                gs.tolerance = Clamp.score010(gs.tolerance + delta.tolerance)
                gs.dependency = Clamp.score010(gs.dependency + delta.dependency)

                val pointMs = groupCfg.high.pointDurationSeconds.coerceAtLeast(1) * 1000L
                val addHigh = delta.high.coerceAtLeast(0)
                val canAdd = (10 - gs.high()).coerceAtLeast(0)
                repeat(min(addHigh, canAdd)) { gs.highExpiries.add(now + pointMs) }
                normalizeHigh(gs, now)

                gs.lastUseAt = now
                gs.nextToleranceDecayAt = now + groupCfg.tolerance.decayMinutes.coerceAtLeast(1) * 60_000L
                // Schedule dependency decay
                // Время распада зависит от текущего уровня зависимости:
                // 10 баллов - каждую минуту (1 минута)
                // 9 баллов - каждые 2 минуты
                // 8 баллов - каждые 3 минуты
                // и т.д. (формула: decayMinutes = 11 - dependency)
                if (gs.dependency > 0) {
                    val decayMinutes = (11 - gs.dependency).coerceAtLeast(1) // 10 -> 1, 9 -> 2, ..., 1 -> 10
                    gs.nextDependencyDecayAt = now + decayMinutes * 60_000L
                }
                val dep = gs.dependency
                val craveMins = groupCfg.dependency.cravingMinutesByPoint[dep] ?: groupCfg.dependency.cravingMinutesByPoint[1] ?: 60
                gs.nextCravingAt = now + craveMins * 60_000L
                gs.withdrawalActive = false

                // Tier selection: override or by current high (after deltas)
                val baseTier = tierOverride?.coerceIn(1, 10) ?: DrugMath.computeTierFromHigh(gs.high())
                val tierPenalty = if (includeTol) DrugMath.tierPenaltyFromTolerance(gs.tolerance, groupCfg.tolerance.tierPenaltyByPoint) else 0
                val finalTier = (baseTier - tierPenalty).coerceAtLeast(1)
                val mult = if (includeTol) DrugMath.durationMultiplierFromTolerance(gs.tolerance, groupCfg.tolerance.durationPenaltyByPoint) else 1.0

                // Apply effects
                if (baseTier == 10 && substance.overdose != null) {
                    applyOverdose(target, substance, groupCfg, now, gs, mult)
                } else {
                    val fx = substance.effectsByTier[finalTier] ?: TierEffects()
                    val amplifierMult = if (includeTol) DrugMath.durationMultiplierFromTolerance(gs.tolerance, groupCfg.tolerance.durationPenaltyByPoint) else 1.0
                    applyTierEffectsRaw(target, fx, durationMultiplier = mult, amplifierMultiplier = amplifierMult, now = now, gs = gs)
                }

                save(target.uniqueId, ps)
                actionBarShowUntil[target.uniqueId] = now + 60_000L
                actionBar.render(target, gs.high().toDouble(), overdosed = now < gs.overdoseUntil)
                Result.success("ok: simulate-consume applied (method=$method, baseTier=$baseTier, finalTier=$finalTier)")
            }
        }
    }

    fun loadState(uuid: UUID): PlayerDrugState = state(uuid)

    fun saveState(uuid: UUID) {
        val st = cache[uuid] ?: return
        save(uuid, st)
    }

    fun saveAllStates() {
        for ((uuid, state) in cache) {
            save(uuid, state)
        }
    }

    fun setMetric(uuid: UUID, group: DrugGroupKey, metric: String, value: Int) {
        val st = state(uuid)
        val gs = st.groups.getOrPut(group) { GroupDrugState(group) }
        when (metric.lowercase()) {
            "high" -> {
                val now = System.currentTimeMillis()
                val beforeHigh = gs.high()
                gs.highExpiries.clear()
                val pointMs = (cfg.groups[group]?.high?.pointDurationSeconds ?: 300).coerceAtLeast(1) * 1000L
                val v = Clamp.score010(value)
                repeat(v) { gs.highExpiries.add(now + pointMs) }
                normalizeHigh(gs, now)
                // Если кайф обнулился, очищаем кастомные эффекты чата
                if (beforeHigh > 0 && gs.high() == 0) {
                    gs.activeCustomEffects.clear()
                }
            }
            "tol", "tolerance" -> gs.tolerance = Clamp.score010(value)
            "dep", "dependency" -> gs.dependency = Clamp.score010(value)
            else -> return
        }
        save(uuid, st)
    }

    fun addMetric(uuid: UUID, group: DrugGroupKey, metric: String, delta: Int) {
        val st = state(uuid)
        val gs = st.groups.getOrPut(group) { GroupDrugState(group) }
        when (metric.lowercase()) {
            "high" -> {
                val now = System.currentTimeMillis()
                val pointMs = (cfg.groups[group]?.high?.pointDurationSeconds ?: 300).coerceAtLeast(1) * 1000L
                val add = delta.coerceAtLeast(0)
                val canAdd = (10 - gs.high()).coerceAtLeast(0)
                repeat(min(add, canAdd)) { gs.highExpiries.add(now + pointMs) }
                normalizeHigh(gs, now)
            }
            "tol", "tolerance" -> gs.tolerance = Clamp.score010(gs.tolerance + delta)
            "dep", "dependency" -> gs.dependency = Clamp.score010(gs.dependency + delta)
            else -> return
        }
        save(uuid, st)
    }

    fun reset(uuid: UUID, group: DrugGroupKey? = null) {
        val st = state(uuid)
        if (group == null) {
            st.groups.clear()
            st.unlockedSubstances.clear()
        } else {
            st.groups.remove(group)
            // keep unlocked substances unless admin explicitly locks; default reset(group) keeps unlocks.
        }
        save(uuid, st)
    }

    fun unlockSubstance(uuid: UUID, key: SubstanceKey) {
        val st = state(uuid)
        st.unlockedSubstances.add(key)
        save(uuid, st)
    }

    fun lockSubstance(uuid: UUID, key: SubstanceKey) {
        val st = state(uuid)
        st.unlockedSubstances.remove(key)
        save(uuid, st)
    }

    fun unlockGroup(uuid: UUID, group: DrugGroupKey) {
        val st = state(uuid)
        // Unlocking a group means: mark the family as "tried/visible", but do NOT unlock individual substances.
        // Individual unlock is handled by unlockSubstance(...) or by actually consuming.
        val gs = st.groups.getOrPut(group) { GroupDrugState(group) }
        gs.tried = true
        save(uuid, st)
    }

    fun lockGroup(uuid: UUID, group: DrugGroupKey) {
        val st = state(uuid)
        // Locking a group hides it again (does not wipe metrics).
        st.groups[group]?.tried = false
        save(uuid, st)
    }

    fun unlockCategory(uuid: UUID, categoryKeyRaw: String) {
        val cat = normalizeCategoryKey(categoryKeyRaw)
        val groups = plugin.config.getStringList("uiV2.categoryMap.$cat")
            .mapNotNull { it.trim().takeIf { s -> s.isNotBlank() } }
            .map { DrugGroupKey(it.lowercase()) }
            .filter { cfg.groups.containsKey(it) }
        val st = state(uuid)
        for (g in groups) {
            st.groups.getOrPut(g) { GroupDrugState(g) }.tried = true
        }
        save(uuid, st)
    }

    fun lockCategory(uuid: UUID, categoryKeyRaw: String) {
        val cat = normalizeCategoryKey(categoryKeyRaw)
        val groups = plugin.config.getStringList("uiV2.categoryMap.$cat")
            .mapNotNull { it.trim().takeIf { s -> s.isNotBlank() } }
            .map { DrugGroupKey(it.lowercase()) }
            .filter { cfg.groups.containsKey(it) }
        val st = state(uuid)
        for (g in groups) {
            st.groups[g]?.tried = false
        }
        save(uuid, st)
    }

    private fun normalizeCategoryKey(raw: String): String {
        val s = raw.trim().lowercase()
        return when {
            s == "natural" || s.contains("натурал") || s == "nat" -> "natural"
            s == "semi" || s.contains("полусин") || s.contains("semi") -> "semi"
            s == "synthetic" || s.contains("синтет") || s == "syn" -> "synthetic"
            else -> s
        }
    }

    private fun tickPlayer(p: Player, ps: PlayerDrugState, now: Long) {
        var dirty = false
        for ((gk, gs) in ps.groups) {
            val groupCfg = cfg.groups[gk] ?: continue

            val beforeHigh = gs.high()
            gs.highExpiries.removeIf { it <= now }
            normalizeHigh(gs, now)
            if (gs.high() != beforeHigh) dirty = true

            // Start global comedown when High ends (drops to 0).
            if (beforeHigh > 0 && gs.high() == 0) {
                // Очищаем все кастомные эффекты чата при обнулении кайфа
                if (gs.activeCustomEffects.isNotEmpty()) {
                    gs.activeCustomEffects.clear()
                    dirty = true
                }
                
                val enabled = plugin.config.getBoolean("mechanics.comedown.enabled", true)
                if (enabled && now >= gs.overdoseUntil) {
                    val profile = groupCfg.comedownProfile
                    if (!profile.isNullOrBlank()) {
                        gs.comedownStartedAt = now
                        dirty = true
                    }
                }
            }

            // Tolerance decay: -1 point each decayMinutes when not using
            while (gs.tolerance > 0 && gs.nextToleranceDecayAt > 0 && now >= gs.nextToleranceDecayAt) {
                val oldTolerance = gs.tolerance
                gs.tolerance = Clamp.score010(gs.tolerance - 1)
                // Устанавливаем таймер на следующий распад от текущего времени, а не добавляем к прошедшему
                gs.nextToleranceDecayAt = now + groupCfg.tolerance.decayMinutes.coerceAtLeast(1) * 60_000L
                dirty = true
                
                // Отправляем сообщение о снижении толерантности
                val drugName = withdrawalDrugName(gs, groupCfg)
                val newLevel = getToleranceLevelText(gs.tolerance)
                val messageTemplate = plugin.msg("tolerance.decreased")
                val finalMessage = if (messageTemplate.isBlank() || messageTemplate == "tolerance.decreased") {
                    "&aВаша толерантность к &f$drugName &aснизилась на 1 балл и теперь у вас &f${gs.tolerance} &aиз 10 баллов толерантности (&f$newLevel толерантность&a)"
                } else {
                    messageTemplate
                        .replace("{drug}", drugName)
                        .replace("{old}", oldTolerance.toString())
                        .replace("{new}", gs.tolerance.toString())
                        .replace("{level}", newLevel)
                }
                // Отправляем сообщение напрямую (tickPlayer уже на главном потоке)
                p.sendMessage(Color.cc(finalMessage))
            }

            // Dependency decay: -1 point each decayMinutes when not using (similar to tolerance)
            // Время распада зависит от текущего уровня зависимости:
            // 10 баллов - каждую минуту (1 минута)
            // 9 баллов - каждые 2 минуты
            // 8 баллов - каждые 3 минуты
            // и т.д. (формула: decayMinutes = 11 - dependency)
            // Инициализируем nextDependencyDecayAt, если зависимость > 0, но таймер не установлен (для старых данных)
            if (gs.dependency > 0 && gs.nextDependencyDecayAt <= 0) {
                val decayMinutes = (11 - gs.dependency).coerceAtLeast(1) // 10 -> 1, 9 -> 2, ..., 1 -> 10
                gs.nextDependencyDecayAt = now + decayMinutes * 60_000L
                dirty = true
            }
            while (gs.dependency > 0 && gs.nextDependencyDecayAt > 0 && now >= gs.nextDependencyDecayAt) {
                val oldDependency = gs.dependency
                gs.dependency = Clamp.score010(gs.dependency - 1)
                // Устанавливаем таймер на следующий распад от текущего времени с учетом нового уровня зависимости
                val decayMinutes = if (gs.dependency > 0) {
                    (11 - gs.dependency).coerceAtLeast(1) // 10 -> 1, 9 -> 2, ..., 1 -> 10
                } else {
                    60 // Если зависимость стала 0, используем стандартное значение (не должно произойти, но на всякий случай)
                }
                gs.nextDependencyDecayAt = now + decayMinutes * 60_000L
                dirty = true
                
                // Отправляем сообщение о снижении зависимости
                val drugName = withdrawalDrugName(gs, groupCfg)
                val newLevel = getDependencyLevelText(gs.dependency)
                val messageTemplate = plugin.msg("dependency.decreased")
                val finalMessage = if (messageTemplate.isBlank() || messageTemplate == "dependency.decreased") {
                    "&aВаша зависимость от &f$drugName &aснизилась на 1 балл и теперь у вас &f${gs.dependency} &aиз 10 баллов зависимости (&f$newLevel&a)"
                } else {
                    messageTemplate
                        .replace("{drug}", drugName)
                        .replace("{old}", oldDependency.toString())
                        .replace("{new}", gs.dependency.toString())
                        .replace("{level}", newLevel)
                }
                // Отправляем сообщение напрямую (tickPlayer уже на главном потоке)
                p.sendMessage(Color.cc(finalMessage))
                
                // Если зависимость снизилась до 0, отключаем withdrawal
                if (gs.dependency == 0) {
                    gs.withdrawalActive = false
                    gs.nextCravingAt = 0L
                    gs.nextWithdrawalMsgAt = 0L
                    gs.nextDependencyDecayAt = 0L
                }
            }

            // Overdose end
            if (gs.overdoseUntil > 0 && now >= gs.overdoseUntil) {
                gs.overdoseUntil = 0L
                gs.overdosePersistOnDeath = false
                dirty = true
            }
            
            // Apply overdose effects continuously while overdose is active
            // Эффекты передоза должны применяться постоянно, пока активен передоз
            if (gs.overdoseUntil > 0 && now < gs.overdoseUntil && gs.high() >= 10) {
                // Находим вещество с передозом для этой группы
                val substanceWithOverdose = cfg.substances.values.firstOrNull { 
                    it.group == gk && it.overdose != null 
                }
                if (substanceWithOverdose != null) {
                    val od = substanceWithOverdose.overdose!!
                    // Применяем эффекты передоза с длительностью 15 секунд (обновляем каждую секунду)
                    // Это гарантирует, что эффекты передоза будут активны постоянно
                    applyTierEffectsRaw(p, od.effects, durationSeconds = 15, now = now, gs = gs, applyCustom = false)
                }
            }

            // Withdrawal check
            val dep = gs.dependency
            if (dep > 0 && gs.nextCravingAt > 0 && now >= gs.nextCravingAt) {
                val suppress = groupCfg.dependency.suppressWithdrawalWhileHigh &&
                    gs.high() > 0 &&
                    (groupCfg.dependency.suppressWhileHighMaxDependency?.let { dep <= it } ?: true)
                if (!suppress) {
                    if (!gs.withdrawalActive) {
                        gs.withdrawalActive = true
                        dirty = true
                        if (withdrawalPromptEnabled()) {
                            sendWithdrawalPrompt(p, gs, groupCfg)
                            scheduleNextWithdrawalMsg(now, gs)
                        }
                    }
                    if (withdrawalPromptEnabled()) {
                        if (gs.nextWithdrawalMsgAt <= 0L) {
                            scheduleNextWithdrawalMsg(now, gs)
                            dirty = true
                        } else if (now >= gs.nextWithdrawalMsgAt) {
                            sendWithdrawalPrompt(p, gs, groupCfg)
                            scheduleNextWithdrawalMsg(now, gs)
                            dirty = true
                        }
                    }
                    // Apply withdrawal effects (kept "until use" by reapplying every tick cycle)
                    val fx = groupCfg.dependency.withdrawalEffectsByPoint[dep] ?: groupCfg.dependency.withdrawalEffectsByPoint[1]
                    // Продлеваем длительность эффектов абстиненции до 15 секунд (ранее 3с)
                    if (fx != null) applyTierEffectsRaw(p, fx, durationSeconds = 15, now = now, gs = gs)
                }
            }

            // Comedown tick: apply profile potions for their durations, cleared on consume.
            dirty = applyComedownIfActive(p, groupCfg, gs, now) || dirty

            // Tolerance-triggered custom effects (e.g. camera shake at tol>=7)
            val tolCustom = substanceToleranceCustomForGroup(ps, gk, gs.tolerance)
            if (tolCustom.isNotEmpty()) {
                // refresh as 2s windows; runner is handled later
                for (ce in tolCustom) {
                    ensureCustomEffect(gs, ce, now + 2000L)
                }
            }
        }

        // cleanup expired custom effects
        dirty = cleanupCustom(ps, now) || dirty

        // Update actionbar: show only if within 1 minute after consumption
        val showUntil = actionBarShowUntil[p.uniqueId] ?: 0L
        if (now < showUntil) {
            val maxHigh = ps.groups.values.maxOfOrNull { it.high() } ?: 0
            // Передоз показывается только если high >= 10 И overdoseUntil > now
            val hasOverdose = ps.groups.values.any { gs -> 
                gs.high() >= 10 && now < gs.overdoseUntil 
            }
            actionBar.render(p, maxHigh.toDouble(), overdosed = hasOverdose)
        } else {
            // Clean up expired entries
            actionBarShowUntil.remove(p.uniqueId)
        }

        if (dirty) save(p.uniqueId, ps)
    }

    private data class ComedownProfile(val potions: List<PotionEffectSpec>) {
        val maxSeconds: Int = potions.maxOfOrNull { it.seconds } ?: 0
    }

    private fun applyComedownIfActive(p: Player, groupCfg: DrugGroupConfig, gs: GroupDrugState, now: Long): Boolean {
        val startedAt = gs.comedownStartedAt
        if (startedAt <= 0L) return false
        if (gs.high() > 0) return false // comedown is post-high
        if (now < gs.overdoseUntil) return false // overdose overrides comedown
        val enabled = plugin.config.getBoolean("mechanics.comedown.enabled", true)
        if (!enabled) return false

        val profileKey = groupCfg.comedownProfile?.trim()?.lowercase().orEmpty()
        if (profileKey.isBlank()) return false

        val profile = readComedownProfile(profileKey) ?: return false
        if (profile.maxSeconds <= 0) {
            gs.comedownStartedAt = 0L
            return true
        }

        val refreshSeconds = plugin.config.getInt("mechanics.comedown.refreshSeconds", 60).coerceIn(5, 120)
        val endAllAt = startedAt + profile.maxSeconds * 1000L
        if (now >= endAllAt) {
            gs.comedownStartedAt = 0L
            return true
        }

        val outPotions = mutableListOf<PotionEffectSpec>()
        for (pe in profile.potions) {
            val endAt = startedAt + pe.seconds * 1000L
            if (now >= endAt) continue
            val remaining = ((endAt - now) / 1000.0).toInt().coerceAtLeast(1)
            val dur = min(refreshSeconds, remaining)
            outPotions += PotionEffectSpec(type = pe.type, seconds = dur, amplifier = pe.amplifier)
        }
        if (outPotions.isNotEmpty()) {
            // Не передаем durationSeconds, чтобы использовались правильные значения из outPotions
            // Это предотвращает бесконечное обновление эффектов
            applyTierEffectsRaw(p, TierEffects(potions = outPotions), durationSeconds = null, now = now, gs = gs)
        }
        return false
    }

    private fun readComedownProfile(key: String): ComedownProfile? {
        val sec = plugin.config.getConfigurationSection("mechanics.comedown.profiles.$key") ?: return null
        val list = sec.getList("potions") ?: return null
        val potions = mutableListOf<PotionEffectSpec>()
        for (any in list) {
            val m = any as? Map<*, *> ?: continue
            val type = m["type"]?.toString()?.trim()?.uppercase() ?: continue
            val seconds = m["seconds"]?.toString()?.toIntOrNull() ?: continue
            val amp = m["amplifier"]?.toString()?.toIntOrNull() ?: 0
            potions += PotionEffectSpec(type = type, seconds = seconds.coerceAtLeast(1), amplifier = amp.coerceAtLeast(0))
        }
        return ComedownProfile(potions)
    }

    private fun cleanupCustom(ps: PlayerDrugState, now: Long): Boolean {
        var dirty = false
        for (gs in ps.groups.values) {
            val before = gs.activeCustomEffects.size
            gs.activeCustomEffects.entries.removeIf { it.value.until <= now }
            if (gs.activeCustomEffects.size != before) dirty = true
        }
        return dirty
    }

    private fun substanceToleranceCustomForGroup(ps: PlayerDrugState, group: DrugGroupKey, tol: Int): List<CustomEffectSpec> {
        // We don't track "current substance" here; config puts tolerance-custom per substance.
        // Minimal implementation: apply union of all matching toleranceCustomByPoint for that group.
        val out = mutableListOf<CustomEffectSpec>()
        for (sub in cfg.substances.values) {
            if (sub.group != group) continue
            val list = sub.toleranceCustomByPoint[tol] ?: continue
            out += list
        }
        return out
    }

    private fun applyTierEffects(p: Player, substance: DrugSubstanceConfig, tier: Int, mult: Double, now: Long, gs: GroupDrugState) {
        val fx = substance.effectsByTier[tier] ?: run {
            plugin.logger.warning("[DrugsEngine] No effects found for tier $tier of substance ${substance.key.key}. Available tiers: ${substance.effectsByTier.keys.sorted()}")
            return
        }
        // Отключаем логирование, чтобы не засорять консоль
        // plugin.logger.info("[DrugsEngine] applyTierEffects: player=${p.name}, substance=${substance.key.key}, tier=$tier, potions=${fx.potions.size}, custom=${fx.custom.size}, durationMult=$mult")
        // Тихий звук при наступлении эффекта
        p.playSound(p.location, org.bukkit.Sound.AMBIENT_CAVE, 0.3f, 1.0f)
        // Получаем группу и конфиг для применения штрафа толерантности к силе эффектов
        val groupCfg = cfg.groups[substance.group]
        val tolerance = gs.tolerance
        val amplifierMultiplier = groupCfg?.let { 
            // Применяем штраф к силе эффектов на основе толерантности
            // Чем выше толерантность, тем меньше сила эффектов
            val penalty = it.tolerance.durationPenaltyByPoint[tolerance] ?: 0.0
            (1.0 - penalty).coerceIn(0.0, 1.0)
        } ?: 1.0
        // Отключаем логирование, чтобы не засорять консоль
        // plugin.logger.info("[DrugsEngine] Tolerance penalty: tolerance=$tolerance, penalty=${groupCfg?.tolerance?.durationPenaltyByPoint?.get(tolerance)}, amplifierMult=$amplifierMultiplier")
        applyTierEffectsRaw(p, fx, durationMultiplier = mult, amplifierMultiplier = amplifierMultiplier, now = now, gs = gs)
    }

    private fun applyTierEffectsRaw(
        p: Player,
        fx: TierEffects,
        durationMultiplier: Double = 1.0,
        amplifierMultiplier: Double = 1.0,
        durationSeconds: Int? = null,
        now: Long,
        gs: GroupDrugState,
        applyCustom: Boolean = true
    ) {
        val maxPotionSec = fx.potions.maxOfOrNull { it.seconds } ?: 10
        val defaultCustomSec = durationSeconds ?: maxPotionSec
        // Отключаем логирование, чтобы не засорять консоль
        // plugin.logger.info("[DrugsEngine] applyTierEffectsRaw: player=${p.name}, potions=${fx.potions.size}, durationMult=$durationMultiplier, amplifierMult=$amplifierMultiplier")
        // potions
        for (pe in fx.potions) {
            val ptName = pe.type.uppercase()
            val pt = org.bukkit.potion.PotionEffectType.getByName(ptName)
            if (pt == null) {
                plugin.logger.warning("[DrugsEngine] Unknown potion effect type: ${pe.type}")
                continue
            }
            val baseSec = durationSeconds ?: pe.seconds
            val sec = max(1, floor(baseSec * durationMultiplier).toInt())
            // Применяем штраф толерантности к силе эффектов (amplifier)
            // Уменьшаем amplifier пропорционально толерантности
            val baseAmp = pe.amplifier
            val adjustedAmp = max(0, floor(baseAmp * amplifierMultiplier).toInt())
            // Limit SLOW effect to prevent movement blocking (max amplifier 2 = Slowness III, which is still movable)
            val amp = if (pt == org.bukkit.potion.PotionEffectType.SLOWNESS) {
                adjustedAmp.coerceAtMost(2)
            } else {
                adjustedAmp
            }
            //plugin.logger.info("[DrugsEngine] Applying potion effect: type=${pt.name}, duration=${sec}s, amplifier=$amp (base=$baseAmp, adjusted=$adjustedAmp, mult=$amplifierMultiplier)")
            // Apply effect with force=false to allow movement (ambient=true, particles=true, icon=true)
            // Если эффект не применился из-за более сильного существующего эффекта, это нормально
            val effect = org.bukkit.potion.PotionEffect(pt, sec * 20, amp, true, true, true)
            val applied = p.addPotionEffect(effect)
        }
        // custom (registered later in CustomEffectEngine; for now we just store actives)
        // Постоянные эффекты выдаются каждые 15 секунд и длятся 30 секунд
        if (applyCustom) {
            for (ce in fx.custom) {
                if (ce.chance < 1.0) {
                    if (Math.random() > ce.chance) continue
                }
                // Устанавливаем длительность на 30 секунд для постоянных эффектов
                val sec = 30
                val until = now + (sec * 1000L)
                ensureCustomEffect(gs, ce, until)
            }
        }
    }

    private fun ensureCustomEffect(gs: GroupDrugState, ce: CustomEffectSpec, until: Long) {
        val id = "${ce.type}:${ce.level}"
        val existing = gs.activeCustomEffects[id]
            // Постоянные эффекты выдаются каждые 15 секунд
        // Тик выполняется каждые 2 тика, поэтому 15 секунд = 15 * 20 / 2 = 150 тиков
        val everyTicksForPersistent = 150
        if (existing == null || existing.until < until) {
            gs.activeCustomEffects[id] = ActiveCustomEffect(id, ce.type, ce.level, until, everyTicksForPersistent)
        }
    }

    private fun applyOverdose(p: Player, substance: DrugSubstanceConfig, groupCfg: DrugGroupConfig, now: Long, gs: GroupDrugState, durationMult: Double) {
        val od = substance.overdose ?: return
        // Determine overdose duration
        val maxPotionSec = od.effects.potions.maxOfOrNull { it.seconds } ?: 60
        val base = od.durationSeconds ?: maxPotionSec
        val sec = max(1, floor(base * durationMult).toInt())
        // Проверяем, был ли передоз активен ДО установки нового таймера
        val wasOverdosed = gs.overdoseUntil > now
        val oldOverdoseUntil = gs.overdoseUntil
        gs.overdoseUntil = now + sec * 1000L
        gs.overdosePersistOnDeath = od.persistOnDeath
        // apply effects (no tierPenalty here; only duration penalty)
        // При передозе не применяем кастомные эффекты (эффекты чата и т.д.)
        applyTierEffectsRaw(p, od.effects, durationMultiplier = durationMult, now = now, gs = gs, applyCustom = false)
        
        // Эффект "вырывания" - выбрасываем предметы только один раз при начале передоза
        // Логирование для отладки
        plugin.logger.info("[DrugsEngine] applyOverdose: player=${p.name}, substance=${substance.key.key}, wasOverdosed=$wasOverdosed, oldOverdoseUntil=$oldOverdoseUntil, now=$now, newOverdoseUntil=${gs.overdoseUntil}")
        if (!wasOverdosed) {
            plugin.logger.info("[DrugsEngine] Triggering vomiting effect for player=${p.name}, substance=${substance.key.key}")
            triggerVomitingEffect(p)
        } else {
            plugin.logger.info("[DrugsEngine] Skipping vomiting effect - player=${p.name} was already overdosed")
        }
        
        // kill after (e.g. heroin)
        od.killAfterSeconds?.let { killSec ->
            Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                val online = Bukkit.getPlayer(p.uniqueId) ?: return@Runnable
                val ps = cache[online.uniqueId] ?: return@Runnable
                val g = ps.groups[gs.group] ?: return@Runnable
                if (System.currentTimeMillis() < g.overdoseUntil) {
                    online.health = 0.0
                }
            }, killSec * 20L)
        }
    }
    
    /**
     * Эффект "писания" для админской команды /md pee
     * Выбрасывает желтые панели на высоте 0.3 блока
     */
    fun triggerPeeEffect(p: Player) {
        // Список желтых панелей/блоков
        val peeMaterials = listOf(
            // Material.YELLOW_WOOL,
            // Material.YELLOW_CONCRETE,
            // Material.YELLOW_CONCRETE_POWDER,
            // Material.YELLOW_TERRACOTTA,
            // Material.YELLOW_GLAZED_TERRACOTTA,
            // Material.YELLOW_STAINED_GLASS,
            Material.YELLOW_STAINED_GLASS_PANE
        )
        
        val world = p.world
        
        // Выбрасываем много блоков (20-30) в течение 5 секунд
        val itemCount = Random.nextInt(20, 31)
        val peeDurationTicks = 100L // 5 секунд = 100 тиков
        val delayBetweenItems = peeDurationTicks / itemCount // Равномерное распределение блоков в течение 5 секунд
        
        for (i in 0 until itemCount) {
            val delayTicks = (i * delayBetweenItems).toLong()
            Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                if (!p.isOnline) return@Runnable
                
                // Получаем актуальное направление взгляда (на случай, если игрок повернулся)
                val currentLocation = p.location
                val currentDirection = currentLocation.direction
                
                val material = peeMaterials.random()
                val itemStack = ItemStack(material, 1)
                
                // Выбрасываем предмет перед игроком (в направлении взгляда)
                // Добавляем небольшой разброс по горизонтали и вертикали
                val forwardOffset = 0.3 + Random.nextDouble() * 0.2 // 0.3-0.5 блока вперед (ближе к игроку)
                val horizontalSpread = (Random.nextDouble() - 0.5) * 0.2 // Небольшой разброс влево-вправо
                val verticalSpread = Random.nextDouble() * 0.1 - 0.05 // Небольшой разброс вверх-вниз
                
                // Вычисляем перпендикулярный вектор для горизонтального разброса
                val right = Vector(-currentDirection.z, 0.0, currentDirection.x).normalize()
                
                // Выбрасываем на высоте 0.3 блока (из нижней части тела)
                val peeHeight = 0.3 + verticalSpread
                
                val dropLocation = currentLocation.clone().add(
                    currentDirection.clone().multiply(forwardOffset)
                        .add(right.clone().multiply(horizontalSpread))
                        .add(Vector(0.0, peeHeight, 0.0)) // На высоте 0.3 блока
                )
                
                val droppedItem = world.dropItem(dropLocation, itemStack)
                // Делаем предмет неподбираемым
                nonPickupableItems.add(droppedItem.uniqueId)
                
                // Добавляем скорость в направлении взгляда с небольшим разбросом (меньшая скорость)
                val baseVelocity = currentDirection.clone().multiply(0.15 + Random.nextDouble() * 0.1) // 0.15-0.25 вперед (медленнее)
                val randomSpread = Vector(
                    (Random.nextDouble() - 0.5) * 0.1,
                    Random.nextDouble() * 0.05 + 0.02,
                    (Random.nextDouble() - 0.5) * 0.1
                )
                val velocity = baseVelocity.add(randomSpread)
                droppedItem.velocity = velocity
                
                // Удаляем предмет через 10 секунд
                Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                    if (droppedItem.isValid) {
                        droppedItem.remove()
                    }
                    nonPickupableItems.remove(droppedItem.uniqueId)
                }, 200L) // 10 секунд = 200 тиков
            }, delayTicks) // Равномерное распределение блоков в течение 5 секунд
        }
    }
    
    private fun triggerVomitingEffect(p: Player) {
        // Используем материалы из конфига (загружены при инициализации)
        val world = p.world
        
        // Выбрасываем много блоков (20-30) в течение 5 секунд
        val itemCount = Random.nextInt(20, 31)
        val vomitDurationTicks = 100L // 5 секунд = 100 тиков
        val delayBetweenItems = vomitDurationTicks / itemCount // Равномерное распределение блоков в течение 5 секунд
        
        for (i in 0 until itemCount) {
            val delayTicks = (i * delayBetweenItems).toLong()
            Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                if (!p.isOnline) return@Runnable
                
                // Получаем актуальное направление взгляда (на случай, если игрок повернулся)
                val currentLocation = p.location
                val currentDirection = currentLocation.direction
                
                val material = vomitMaterials.random()
                val itemStack = ItemStack(material, 1)
                
                // Выбрасываем предмет перед игроком (в направлении взгляда)
                // Добавляем небольшой разброс по горизонтали и вертикали
                val forwardOffset = 0.3 + Random.nextDouble() * 0.2 // 0.3-0.5 блока вперед (ближе к игроку)
                val horizontalSpread = (Random.nextDouble() - 0.5) * 0.2 // Небольшой разброс влево-вправо
                val verticalSpread = Random.nextDouble() * 0.1 - 0.05 // Небольшой разброс вверх-вниз
                
                // Вычисляем перпендикулярный вектор для горизонтального разброса
                val right = Vector(-currentDirection.z, 0.0, currentDirection.x).normalize()
                
                // Выбрасываем из головы игрока (примерно на высоте глаз)
                // В Minecraft голова игрока находится примерно на 1.5-1.6 блока выше ног
                val headHeight = 1.5 + verticalSpread
                
                val dropLocation = currentLocation.clone().add(
                    currentDirection.clone().multiply(forwardOffset)
                        .add(right.clone().multiply(horizontalSpread))
                        .add(Vector(0.0, headHeight, 0.0)) // Из головы игрока
                )
                
                val droppedItem = world.dropItem(dropLocation, itemStack)
                // Делаем предмет неподбираемым
                nonPickupableItems.add(droppedItem.uniqueId)
                
                // Добавляем скорость в направлении взгляда с небольшим разбросом (меньшая скорость)
                val baseVelocity = currentDirection.clone().multiply(0.15 + Random.nextDouble() * 0.1) // 0.15-0.25 вперед (медленнее)
                val randomSpread = Vector(
                    (Random.nextDouble() - 0.5) * 0.1,
                    Random.nextDouble() * 0.05 + 0.02,
                    (Random.nextDouble() - 0.5) * 0.1
                )
                val velocity = baseVelocity.add(randomSpread)
                droppedItem.velocity = velocity
                
                // Удаляем предмет через 10 секунд
                Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                    if (droppedItem.isValid) {
                        droppedItem.remove()
                    }
                    nonPickupableItems.remove(droppedItem.uniqueId)
                }, 200L) // 10 секунд = 200 тиков
            }, delayTicks) // Равномерное распределение блоков в течение 5 секунд
        }
    }

    private fun normalizeHigh(gs: GroupDrugState, now: Long) {
        // hard clamp: keep only sane expiries and max 10 points
        val minTime = now - 30L * 24 * 60 * 60 * 1000
        val maxTime = now + 30L * 24 * 60 * 60 * 1000
        val norm = gs.highExpiries.filter { it in minTime..maxTime }.sorted().take(10)
        gs.highExpiries.clear()
        gs.highExpiries.addAll(norm)
    }

    private fun state(uuid: UUID): PlayerDrugState {
        return cache.getOrPut(uuid) { repo.load(uuid) }
    }

    private fun save(uuid: UUID, st: PlayerDrugState) {
        try {
            repo.save(uuid, st)
        } catch (t: Throwable) {
            plugin.logger.warning("DrugState save failed for $uuid: ${t.message}")
        }
    }

    @EventHandler
    fun onJoin(e: PlayerJoinEvent) {
        // warm cache
        state(e.player.uniqueId)
    }

    @EventHandler
    fun onQuit(e: PlayerQuitEvent) {
        val uuid = e.player.uniqueId
        cache[uuid]?.let { save(uuid, it) }
        cache.remove(uuid)
        pending.remove(uuid)?.let { Bukkit.getScheduler().cancelTask(it.taskId) }
        actionBarShowUntil.remove(uuid)
    }
    
    @EventHandler
    fun onItemPickup(e: EntityPickupItemEvent) {
        // Блокируем подбор предметов из эффекта "вырывания"
        if (e.entity is Player && nonPickupableItems.contains(e.item.uniqueId)) {
            e.isCancelled = true
        }
    }

    @EventHandler
    fun onDeath(e: PlayerDeathEvent) {
        val uuid = e.entity.uniqueId
        val st = cache[uuid] ?: return
        val now = System.currentTimeMillis()
        
        // Clear high for all groups on death
        for (gs in st.groups.values) {
            gs.highExpiries.clear()
            normalizeHigh(gs, now)
            
            // If overdose is not persistent, clear it on death.
            if (gs.overdoseUntil > 0 && !gs.overdosePersistOnDeath) {
                gs.overdoseUntil = 0
            }
        }
        save(uuid, st)
        pending.remove(uuid)?.let { Bukkit.getScheduler().cancelTask(it.taskId) }
        // Убираем actionbar при смерти
        actionBarShowUntil.remove(uuid)
    }
}


