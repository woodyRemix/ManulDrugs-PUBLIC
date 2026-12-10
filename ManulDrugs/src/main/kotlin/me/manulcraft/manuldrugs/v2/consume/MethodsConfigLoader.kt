package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import org.bukkit.NamespacedKey
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.InputStreamReader

class MethodsConfigLoader(private val plugin: JavaPlugin) {

    fun load(): UseMethodsConfig {
        val f = plugin.dataFolder.resolve("methods.yml")
        // Merge defaults (non-destructive) like ItemRegistry does.
        try {
            plugin.getResource("methods.yml")?.use { stream ->
                val defaults = YamlConfiguration.loadConfiguration(InputStreamReader(stream, Charsets.UTF_8))
                val current = YamlConfiguration.loadConfiguration(f)
                current.setDefaults(defaults)
                current.options().copyDefaults(true)
                current.save(f)
            }
        } catch (_: Throwable) {
            // ignore
        }

        val yml = YamlConfiguration.loadConfiguration(f)

        val debounceMs = yml.getLong("global.consumeDebounceMs", 250L).coerceAtLeast(0L)
        val particleName = yml.getString("global.mouthSmokeParticle", "CAMPFIRE_COSY_SMOKE") ?: "CAMPFIRE_COSY_SMOKE"
        val mouthSmoke = runCatching { Particle.valueOf(particleName.uppercase()) }.getOrDefault(Particle.CAMPFIRE_COSY_SMOKE)

        fun str(path: String, def: String): String = (yml.getString(path)?.trim().orEmpty()).ifEmpty { def }

        val items = MethodsItemIds(
            lighterItemId = str("items.lighterItemId", "lighter"),
            emptySyringeItemId = str("items.emptySyringeItemId", "syringe_empty"),
            flaskItemId = str("items.flaskItemId", "flask"),
            bulikBaseItemId = str("items.bulikBaseItemId", "bulik"),
            cigaretteBaseItemId = str("items.cigaretteBaseItemId", "cigarette"),
            hashishLumpBaseItemId = str("items.hashishLumpBaseItemId", "hashish_lump")
        )

        val placeholderMap = mapOf(
            "lighterItemId" to items.lighterItemId,
            "emptySyringeItemId" to items.emptySyringeItemId,
            "flaskItemId" to items.flaskItemId,
            "bulikBaseItemId" to items.bulikBaseItemId,
            "cigaretteBaseItemId" to items.cigaretteBaseItemId,
            "hashishLumpBaseItemId" to items.hashishLumpBaseItemId
        )

        fun expandPlaceholders(s: String): String {
            var out = s
            for ((k, v) in placeholderMap) out = out.replace("{$k}", v)
            return out
        }

        val methodsSec = yml.getConfigurationSection("methods") ?: error("methods.yml: missing 'methods' section")
        val specs = linkedMapOf<ConsumeMethodKey, MethodSpec>()

        for (rawKey in methodsSec.getKeys(false)) {
            val key = runCatching { ConsumeMethodKey.valueOf(rawKey.uppercase()) }.getOrNull() ?: continue
            val s = methodsSec.getConfigurationSection(rawKey) ?: continue

            val enabled = s.getBoolean("enabled", true)
            val click = s.getString("click")?.trim()?.uppercase()?.let { runCatching { ClickType.valueOf(it) }.getOrNull() }
            val required = expandPlaceholders(s.getString("requiredItemId")?.trim().orEmpty()).ifBlank { null }

            val lore = s.getStringList("lore").map { expandPlaceholders(it) }
            val displayName = s.getString("displayName")?.let { expandPlaceholders(it) }
            val displayNameEmpty = s.getString("displayNameEmpty")?.let { expandPlaceholders(it) }
            val displayNameFilled = s.getString("displayNameFilled")?.let { expandPlaceholders(it) }

            val delayTicks = s.getLong("smoke.delayTicks", s.getLong("ignite.delayTicks", 0L)).coerceAtLeast(0L)
            val returnTicks = s.getLong("smoke.returnEmptyAfterTicks", 0L).coerceAtLeast(0L)
            val brewSeconds = s.getInt("brew.durationSeconds", 15).coerceAtLeast(0)
            val harmAmp = s.getInt("onUse.harmAmplifier", 0).coerceAtLeast(0)

            val soundName = s.getString("sound") ?: s.getString("smoke.sound") ?: s.getString("ignite.sound") ?: s.getString("onUse.sound")
            val trimmedName = soundName?.trim()?.takeIf { it.isNotEmpty() }
            
            // Определяем, кастомный это звук или ванильный
            val isCustom = trimmedName?.let { it.startsWith("custom:") || it.contains("/") } ?: false
            
            val sound = if (!isCustom && trimmedName != null) {
                // Пробуем загрузить как ванильный звук Minecraft
                runCatching { Sound.valueOf(trimmedName.uppercase()) }.getOrNull()
            } else {
                null
            }
            
            // Загружаем кастомный звук, если указан
            val customSoundName = if (isCustom && trimmedName != null) {
                // Убираем префикс "custom:" если есть
                val cleanName = trimmedName.removePrefix("custom:").trim()
                // Если содержит "/", используем как namespace:key, иначе используем plugin namespace
                if (cleanName.contains("/")) {
                    val parts = cleanName.split("/", limit = 2)
                    if (parts.size == 2) {
                        runCatching { NamespacedKey(parts[0], parts[1]) }.getOrNull()
                    } else {
                        runCatching { NamespacedKey(plugin, cleanName) }.getOrNull()
                    }
                } else {
                    // Просто имя файла - используем namespace плагина (например, manuldrugs:sniff)
                    runCatching { NamespacedKey(plugin, cleanName) }.getOrNull()
                }
            } else {
                null
            }
            val soundFinishName = s.getString("brew.soundFinish")?.trim()?.takeIf { it.isNotEmpty() }
            val soundFinish = soundFinishName?.let { runCatching { Sound.valueOf(it.uppercase()) }.getOrNull() }

            val off = s.getConfigurationSection("armorStandOffset")?.let {
                VodnikOffset(
                    x = it.getDouble("x", 0.5),
                    y = it.getDouble("y", 0.0),
                    z = it.getDouble("z", 0.5)
                )
            }

            val vodnikModel = s.getConfigurationSection("model")
            val vodnikMat = vodnikModel?.getString("material")?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { runCatching { org.bukkit.Material.valueOf(it.uppercase()) }.getOrNull() }
            val cmdEmpty = vodnikModel?.getInt("cmdEmpty")
            val cmdFilled = vodnikModel?.getInt("cmdFilled")
            val cmdBurning = vodnikModel?.getInt("cmdBurning")
            
            // Joint CustomModelData
            val jointModel = s.getConfigurationSection("jointModel")
            val jointCmdInHand = jointModel?.getInt("cmdInHand")
            val jointCmdBurning = jointModel?.getInt("cmdBurning")
            
            // Cigarette CustomModelData
            val cigaretteModel = s.getConfigurationSection("cigaretteModel")
            val cigaretteCmdInHand = cigaretteModel?.getInt("cmdInHand")
            val cigaretteCmdBurning = cigaretteModel?.getInt("cmdBurning")

            specs[key] = MethodSpec(
                enabled = enabled,
                click = click,
                requiredItemId = required,
                displayName = displayName,
                displayNameEmpty = displayNameEmpty,
                displayNameFilled = displayNameFilled,
                lore = lore,
                delayTicks = delayTicks,
                returnEmptyAfterTicks = returnTicks,
                brewSeconds = brewSeconds,
                harmAmplifier = harmAmp,
                sound = sound,
                customSound = customSoundName,
                soundFinish = soundFinish,
                mouthSmokeParticle = null,
                vodnikOffset = off,
                vodnikModelMaterial = vodnikMat,
                vodnikCmdEmpty = cmdEmpty,
                vodnikCmdFilled = cmdFilled,
                vodnikCmdBurning = cmdBurning,
                jointCmdInHand = jointCmdInHand,
                jointCmdBurning = jointCmdBurning,
                cigaretteCmdInHand = cigaretteCmdInHand,
                cigaretteCmdBurning = cigaretteCmdBurning
            )
        }

        return UseMethodsConfig(
            consumeDebounceMs = debounceMs,
            mouthSmokeParticle = mouthSmoke,
            itemIds = items,
            methods = specs
        )
    }
}


