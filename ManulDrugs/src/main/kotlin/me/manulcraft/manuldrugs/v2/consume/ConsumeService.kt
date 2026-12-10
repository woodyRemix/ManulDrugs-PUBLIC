package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.engine.DrugsEngineV2
import me.manulcraft.manuldrugs.v2.engine.SubstanceIndex
import me.manulcraft.manuldrugs.v2.machines.MixingStationManager
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import me.manulcraft.manuldrugs.v2.model.DrugSubstanceConfig
import me.manulcraft.manuldrugs.v2.model.PotionEffectSpec
import me.manulcraft.manuldrugs.v2.model.SubstanceKey
import me.manulcraft.manuldrugs.v2.model.TierEffects
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

data class ConsumeContext(
    val method: ConsumeMethodKey,
    val drug: DrugSubstanceConfig,
    val requiredItemId: String?,
    val debounceMs: Long,
    val preAction: ((Player) -> Unit)? = null,
    val postSuccess: ((Player) -> Unit)? = null
)

class ConsumeService(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val substances: SubstanceIndex,
    private val engine: DrugsEngineV2,
    private val methodsCfg: UseMethodsConfig
) {
    private val lastConsumeAt = HashMap<java.util.UUID, Long>()

    fun resolveSubstanceByDrugId(drugId: String): DrugSubstanceConfig? {
        // Сначала пробуем найти по itemId (правильный способ)
        val byItem = substances.byItemId(drugId)
        if (byItem != null) return byItem
        // Если не нашли по itemId, пробуем найти по ключу вещества (для обратной совместимости)
        val key = runCatching { SubstanceKey(drugId.lowercase()) }.getOrNull() ?: return null
        return plugin.drugsConfigV2.substances[key]
    }

    fun resolveSubstanceByItem(stack: ItemStack?): DrugSubstanceConfig? {
        val itemId = items.readId(stack) ?: return null
        return substances.byItemId(itemId)
    }

    fun hasRequiredItem(p: Player, requiredItemId: String): Boolean {
        if (requiredItemId.isBlank()) return true
        for (st in p.inventory.contents) {
            if (ItemKeyMatcher.matches(st, requiredItemId, items)) return true
        }
        return false
    }

    fun matchesItemKey(stack: ItemStack?, key: String?): Boolean = ItemKeyMatcher.matches(stack, key, items)

    fun buildContext(method: ConsumeMethodKey, drug: DrugSubstanceConfig): ConsumeContext {
        val spec = methodsCfg.methods[method]
        val required = spec?.requiredItemId?.takeIf { it.isNotBlank() }
        return ConsumeContext(
            method = method,
            drug = drug,
            requiredItemId = required,
            debounceMs = methodsCfg.consumeDebounceMs
        )
    }

    /**
     * Единственная точка входа употребления.
     *
     * ВАЖНО: item-cost и возвраты должны делаться в postSuccess, чтобы при блоке (передоз) не было потерь/дюпов.
     */
    fun consumeDrug(p: Player, drugId: String, methodId: ConsumeMethodKey, context: ConsumeContext? = null, quality: me.manulcraft.manuldrugs.v2.crops.Quality? = null, consumedItem: ItemStack? = null): Boolean {
        val baseDrug = resolveSubstanceByDrugId(drugId) ?: run {
            p.sendMessage(Color.cc(plugin.msg("unknownSubstance").replace("{sub}", drugId)))
            return false
        }

        // Apply component effects if present
        val drug = if (consumedItem != null) {
            applyComponentEffectsToDrug(baseDrug, consumedItem)
        } else {
            baseDrug
        }
        if (!drug.methods.containsKey(methodId)) {
            p.sendMessage(Color.cc(plugin.msg("substancesBadMethod")
                .replace("{sub}", drug.displayName)
                .replace("{methods}", drug.methods.keys.joinToString(",") { it.name.lowercase() })))
            return false
        }

        val ctx = context ?: buildContext(methodId, drug)

        val now = System.currentTimeMillis()
        val last = lastConsumeAt[p.uniqueId] ?: 0L
        if (ctx.debounceMs > 0 && now - last < ctx.debounceMs) {
            // silent debounce
            return false
        }
        lastConsumeAt[p.uniqueId] = now

        val req = ctx.requiredItemId
        if (req != null && req.isNotBlank() && !hasRequiredItem(p, req)) {
            p.sendMessage(Color.cc(plugin.msg("needLighter").ifEmpty { "&cНужна зажигалка." }))
            return false
        }

        ctx.preAction?.invoke(p)
        val ok = engine.consume(p, drug, methodId, {
            ctx.postSuccess?.invoke(p)
            // Применяем спец-эффекты компонентов после успешного использования
            if (consumedItem != null) {
                applySpecialComponentEffects(p, consumedItem)
            }
        }, quality)
        if (!ok) {
            plugin.logger.warning("consumeDrug: engine.consume returned false for drugId=$drugId, method=$methodId, player=${p.name}")
            return false
        }
        // Убеждаемся, что вещество добавлено в unlockedSubstances
        val st = engine.loadState(p.uniqueId)
        if (drug.key !in st.unlockedSubstances) {
            plugin.logger.warning("consumeDrug: drug.key=${drug.key} not in unlockedSubstances after consume for player=${p.name}, adding manually")
            engine.unlockSubstance(p.uniqueId, drug.key)
        }
        return true
    }

    /**
     * Применяет эффекты компонентов из смешанного лекарства к конфигурации вещества
     */
    private fun applyComponentEffectsToDrug(baseDrug: DrugSubstanceConfig, consumedItem: ItemStack): DrugSubstanceConfig {
        // Создаем копию конфигурации для модификации
        val modifiedEffectsByTier = baseDrug.effectsByTier.mapValues { (tier, effects) ->
            val componentEffects = getComponentEffects(consumedItem)
            if (componentEffects.isEmpty()) {
                effects
            } else {
                // Добавляем эффекты компонентов к базовым эффектам
                val additionalPotions = componentEffects.mapNotNull { effectStr ->
                    parseComponentEffect(effectStr)
                }
                TierEffects(
                    potions = effects.potions + additionalPotions,
                    custom = effects.custom
                )
            }
        }

        return baseDrug.copy(effectsByTier = modifiedEffectsByTier as Map<Int, TierEffects>)
    }

    /**
     * Получает эффекты компонентов из PDC предмета
     */
    private fun getComponentEffects(item: ItemStack): List<String> {
        if (!item.hasItemMeta()) return emptyList()
        val meta = item.itemMeta ?: return emptyList()
        val key = org.bukkit.NamespacedKey("manuldrugs", "component_effects")
        val effectsString = meta.persistentDataContainer.get(key, org.bukkit.persistence.PersistentDataType.STRING) ?: return emptyList()
        return effectsString.split(";").filter { it.isNotEmpty() }
    }

    /**
     * Парсит строковое представление эффекта компонента в PotionEffectSpec
     */
    private fun parseComponentEffect(effectStr: String): PotionEffectSpec? {
        val parts = effectStr.split(":")
        // Спец-эффекты без параметров (например effect_boost / chorus_teleport) не являются PotionEffectSpec
        if (parts.size == 1) return null
        if (parts.size != 2) return null

        val effectType = parts[0].uppercase()
        val amplifier = parts[1].toIntOrNull() ?: 1

        // Специальная обработка для некоторых эффектов
        return when (effectType) {
            "EFFECT_BOOST" -> null // Этот эффект увеличивает длительность других эффектов
            "CHORUS_TELEPORT" -> null // Этот эффект обрабатывается отдельно
            else -> PotionEffectSpec(
                type = effectType,
                seconds = 30, // Стандартная длительность
                amplifier = amplifier - 1 // PotionEffect использует 0-based индекс
            )
        }
    }

    /**
     * Применяет спец-эффекты компонентов (например, телепорт как chorus fruit)
     */
    private fun applySpecialComponentEffects(p: Player, item: ItemStack) {
        val effects = getComponentEffects(item)
        if (effects.isEmpty()) return
        // Поддерживаем формат "chorus_teleport" и "chorus_teleport:1"
        if (effects.any { it.split(":")[0].equals("chorus_teleport", ignoreCase = true) }) {
            tryChorusTeleport(p)
        }
    }
    
    /**
     * Телепортирует игрока как chorus fruit (случайная телепортация в радиусе 8 блоков)
     */
    private fun tryChorusTeleport(p: Player) {
        val world = p.world
        val rnd = java.util.concurrent.ThreadLocalRandom.current()
        val start = p.location.clone()
        for (i in 0 until 16) {
            val dx = rnd.nextInt(-8, 9)
            val dy = rnd.nextInt(-8, 9)
            val dz = rnd.nextInt(-8, 9)
            val to = start.clone().add(dx.toDouble(), dy.toDouble(), dz.toDouble())
            val feet = world.getBlockAt(to)
            val head = world.getBlockAt(to.clone().add(0.0, 1.0, 0.0))
            val below = world.getBlockAt(to.clone().add(0.0, -1.0, 0.0))
            if (!feet.type.isAir) continue
            if (!head.type.isAir) continue
            if (below.type.isAir) continue
            val ok = p.teleport(to)
            if (ok) {
                p.playSound(p.location, org.bukkit.Sound.ITEM_CHORUS_FRUIT_TELEPORT, 1.0f, 1.0f)
                return
            }
        }
    }

    fun schedule(delayTicks: Long, action: () -> Unit) {
        if (delayTicks <= 0) {
            action()
            return
        }
        Bukkit.getScheduler().runTaskLater(plugin, Runnable { action() }, delayTicks)
    }
}


