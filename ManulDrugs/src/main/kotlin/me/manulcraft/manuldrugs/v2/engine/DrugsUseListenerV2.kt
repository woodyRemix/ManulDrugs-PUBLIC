package me.manulcraft.manuldrugs.v2.engine

import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.consume.UseMethodsConfig
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import me.manulcraft.manuldrugs.v2.model.DrugSubstanceConfig
import me.manulcraft.manuldrugs.v2.model.PotionEffectSpec
import me.manulcraft.manuldrugs.v2.model.TierEffects
import org.bukkit.persistence.PersistentDataType
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerItemConsumeEvent
import org.bukkit.inventory.EquipmentSlot

class DrugsUseListenerV2(
    private val items: ItemRegistry,
    private val substances: SubstanceIndex,
    private val engine: DrugsEngineV2,
    private val methodsCfg: UseMethodsConfig? = null,
    private val cropItemFactory: CropItemFactory? = null
) : Listener {

    @EventHandler
    fun onUse(e: PlayerInteractEvent) {
        if (e.hand != EquipmentSlot.HAND) return
        
        // ВАЖНО: обрабатываем только правый клик (использование предмета)
        // Иначе наркотик может быть употреблен при левом клике или других действиях
        if (!e.action.name.contains("RIGHT_CLICK")) return
        
        val p = e.player
        val stack = p.inventory.itemInMainHand
        val itemId = items.readId(stack) ?: return
        val sub = substances.byItemId(itemId) ?: return

        val method = pickMethodForRightClick(sub) ?: return
        e.isCancelled = true
        
        // Воспроизводим звук для sniff, если есть конфигурация
        if (method == ConsumeMethodKey.SNIFF && methodsCfg != null) {
            val spec = methodsCfg.methods[ConsumeMethodKey.SNIFF]
            spec?.let { playSound(p, it) }
        }
        
        // Извлекаем качество из предмета, если это марихуана
        val quality = cropItemFactory?.getQuality(stack)

        // Apply component effects from mixed drugs
        val modifiedSub = applyComponentEffectsToDrug(sub, stack)
        
        // Сохраняем предмет ДО использования, чтобы эффекты компонентов были доступны
        val originalItem = stack.clone()

        // consume 1 item (for direct substances only).
        val ok = engine.consume(p, modifiedSub, method, quality = quality)
        if (!ok) return
            stack.amount = (stack.amount - 1).coerceAtLeast(0)
            p.inventory.setItemInMainHand(if (stack.amount <= 0) null else stack)
        
        // Спец-эффекты компонентов (например, телепорт как chorus fruit)
        // Используем оригинальный предмет, так как stack уже изменен
        applySpecialComponentEffects(p, originalItem)
    }

    /**
     * Применяет эффекты компонентов из смешанного лекарства к конфигурации вещества
     */
    private fun applyComponentEffectsToDrug(baseDrug: DrugSubstanceConfig, consumedItem: org.bukkit.inventory.ItemStack): DrugSubstanceConfig {
        val componentEffects = getComponentEffects(consumedItem)
        if (componentEffects.isEmpty()) return baseDrug

        val itemId = items.readId(consumedItem)?.lowercase()
        val isBlueMeth = itemId == "blue_methamphetamine"
        val positiveTypes = setOf(
            "SPEED", "FAST_DIGGING", "INCREASE_DAMAGE",
            "DAMAGE_RESISTANCE", "LUCK"
        )

        val hasEffectBoost = componentEffects.any { it.equals("effect_boost", ignoreCase = true) }

        // Создаем копию конфигурации для модификации
        val modifiedEffectsByTier = baseDrug.effectsByTier.mapValues { (_, effects) ->
            // Добавляем эффекты компонентов к базовым эффектам
            val additionalPotions = componentEffects.mapNotNull { effectStr ->
                parseComponentEffect(effectStr)
            }
            // Компоненты должны иметь приоритет над дефолтными эффектами вещества:
            // если компонент добавляет эффект того же типа, он заменяет базовый.
            val overrideTypes = additionalPotions.map { it.type }.toSet()
            val basePotions = effects.potions.filterNot { it.type in overrideTypes }
            
            val combined = basePotions + additionalPotions
            val boosted = if (hasEffectBoost) combined.map { it.copy(amplifier = it.amplifier + 1) } else combined
            val finalPotions = if (isBlueMeth) {
                boosted.map { spec ->
                    val upType = spec.type.uppercase()
                    if (positiveTypes.contains(upType)) spec.copy(amplifier = spec.amplifier + 2) else spec
                }
            } else boosted
            TierEffects(
                potions = finalPotions,
                custom = effects.custom
            )
        }

        return baseDrug.copy(effectsByTier = modifiedEffectsByTier as Map<Int, TierEffects>)
    }

    /**
     * Получает эффекты компонентов из PDC предмета
     */
    private fun getComponentEffects(item: org.bukkit.inventory.ItemStack): List<String> {
        if (!item.hasItemMeta()) return emptyList()
        val meta = item.itemMeta ?: return emptyList()
        val key = org.bukkit.NamespacedKey("manuldrugs", "component_effects")
        val effectsString = meta.persistentDataContainer.get(key, PersistentDataType.STRING) ?: return emptyList()
        return effectsString.split(";").filter { it.isNotEmpty() }
    }

    /**
     * Парсит строковое представление эффекта компонента в PotionEffectSpec
     */
    private fun parseComponentEffect(effectStr: String): PotionEffectSpec? {
        val parts = effectStr.split(":")
        if (parts.isEmpty()) return null
        // Флаги без параметров (например effect_boost / chorus_teleport) не являются PotionEffectSpec
        if (parts.size == 1) return null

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

    private fun playSound(p: org.bukkit.entity.Player, spec: me.manulcraft.manuldrugs.v2.consume.MethodSpec) {
        // Сначала пробуем кастомный звук, если есть
        spec.customSound?.let { 
            p.playSound(p.location, it.toString(), 1f, 1f)
            return
        }
        // Иначе используем ванильный звук
        spec.sound?.let { p.playSound(p.location, it, 1f, 1f) }
    }

    @EventHandler
    fun onEat(e: PlayerItemConsumeEvent) {
        val p = e.player
        val item = e.item
        
        // Блокируем потребление кастомных POTION предметов плагина (method items обрабатываются через InteractListener)
        if (item.type == org.bukkit.Material.POTION || item.type == org.bukkit.Material.SPLASH_POTION || item.type == org.bukkit.Material.LINGERING_POTION) {
            val meta = item.itemMeta
            if (meta != null) {
                val pdc = meta.persistentDataContainer
                // Проверяем наличие PDC ключей плагина (md_item или md_type)
                val keyItem = org.bukkit.NamespacedKey("manuldrugs", "md_item")
                val keyType = org.bukkit.NamespacedKey("manuldrugs", "md_type")
                // Если это method_item - блокируем, он обрабатывается через InteractListener
                if (pdc.has(keyType, PersistentDataType.STRING)) {
                    val typeValue = pdc.get(keyType, PersistentDataType.STRING)
                    if (typeValue == "method_item") {
                        e.isCancelled = true
                        return
                    }
                }
                // Если это обычный кастомный предмет с md_item - тоже блокируем
                if (pdc.has(keyItem, PersistentDataType.STRING)) {
                    e.isCancelled = true
                    return
                }
            }
        }
        
        val itemId = items.readId(item) ?: return
        val sub = substances.byItemId(itemId) ?: return
        if (!sub.methods.containsKey(ConsumeMethodKey.EAT)) return
        e.isCancelled = true
        // consume 1 item
        val stack = p.inventory.itemInMainHand
        if (items.readId(stack) == itemId) {
            // Сохраняем предмет ДО использования, чтобы эффекты компонентов были доступны
            val originalItem = stack.clone()
            
            // Извлекаем качество из предмета, если это марихуана
            val quality = cropItemFactory?.getQuality(stack)
            val ok = engine.consume(p, sub, ConsumeMethodKey.EAT, quality = quality)
            if (!ok) return
            stack.amount = (stack.amount - 1).coerceAtLeast(0)
            p.inventory.setItemInMainHand(if (stack.amount <= 0) null else stack)
            
            // Спец-эффекты компонентов (например, телепорт как chorus fruit)
            // Используем оригинальный предмет, так как stack уже изменен
            applySpecialComponentEffects(p, originalItem)
        }
    }
    
    private fun applySpecialComponentEffects(p: org.bukkit.entity.Player, item: org.bukkit.inventory.ItemStack) {
        val effects = getComponentEffects(item)
        if (effects.isEmpty()) return
        // Поддерживаем формат "chorus_teleport" и "chorus_teleport:1"
        if (effects.any { it.split(":")[0].equals("chorus_teleport", ignoreCase = true) }) {
            tryChorusTeleport(p)
        }
    }
    
    private fun tryChorusTeleport(p: org.bukkit.entity.Player) {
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

    private fun pickMethodForRightClick(sub: DrugSubstanceConfig): ConsumeMethodKey? {
        // v2 direct-use is only for methods that consume the substance item itself.
        // All device-based methods (joint/bong/vodnik/bulik/the_flask/syringe crafting) are handled by the "consume" module.
        return when {
            sub.methods.containsKey(ConsumeMethodKey.SNIFF) -> ConsumeMethodKey.SNIFF
            sub.methods.containsKey(ConsumeMethodKey.EAT) -> ConsumeMethodKey.EAT
            else -> null
        }
    }
}


