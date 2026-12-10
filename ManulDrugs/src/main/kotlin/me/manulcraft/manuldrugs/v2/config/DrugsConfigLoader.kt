package me.manulcraft.manuldrugs.v2.config

import me.manulcraft.manuldrugs.v2.model.*
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.InputStreamReader

class DrugsConfigLoader(private val plugin: JavaPlugin) {
    fun load(): DrugsConfig {
        val f = plugin.dataFolder.resolve("substances.yml")
        // If user still has legacy v1 config, back it up and replace with v2 defaults (hard requirement by new TЗ).
        if (f.exists()) {
            val existing = YamlConfiguration.loadConfiguration(f)
            val version = existing.getInt("version", 1)
            if (version != 2) {
                val bak = plugin.dataFolder.resolve("substances.yml.bak-${System.currentTimeMillis()}")
                f.copyTo(bak, overwrite = true)
                plugin.logger.warning("Legacy substances.yml (version=$version) detected. Backed up to ${bak.name} and replacing with v2 default.")
                plugin.getResource("substances.yml")?.use { stream ->
                    f.outputStream().use { out -> stream.copyTo(out) }
                } ?: throw IllegalStateException("Missing bundled substances.yml resource (v2)")
            }
        }

        // Merge defaults (non-destructive for v2).
        try {
            plugin.getResource("substances.yml")?.use { stream ->
                val defaults = YamlConfiguration.loadConfiguration(InputStreamReader(stream, Charsets.UTF_8))
                val current = YamlConfiguration.loadConfiguration(f)
                current.setDefaults(defaults)
                current.options().copyDefaults(true)
                current.save(f)
            }
        } catch (_: Throwable) {}

        val yml = YamlConfiguration.loadConfiguration(f)
        val version = yml.getInt("version", 1)
        if (version != 2) throw IllegalStateException("substances.yml: expected version=2, got $version")

        val groupsSec = yml.getConfigurationSection("groups")
            ?: throw IllegalStateException("substances.yml: missing 'groups' section")
        val subsSec = yml.getConfigurationSection("substances")
            ?: throw IllegalStateException("substances.yml: missing 'substances' section")

        val groups = loadGroups(groupsSec)
        val subs = loadSubstances(subsSec, groups)
        return DrugsConfig(groups = groups, substances = subs)
    }

    private fun loadGroups(sec: ConfigurationSection): Map<DrugGroupKey, DrugGroupConfig> {
        val out = linkedMapOf<DrugGroupKey, DrugGroupConfig>()
        for (rawKey in sec.getKeys(false)) {
            val s = sec.getConfigurationSection(rawKey) ?: continue
            val key = DrugGroupKey(rawKey.lowercase())
            val displayName = s.getString("displayName") ?: rawKey
            val category = s.getString("category") ?: "UNKNOWN"
            val comedownProfile = s.getString("comedownProfile")?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            val high = HighConfig(pointDurationSeconds = s.getInt("high.pointDurationSeconds", 300).coerceAtLeast(1))

            val tolSec = s.getConfigurationSection("tolerance")
                ?: throw IllegalStateException("substances.yml: groups.$rawKey.tolerance missing")
            val decayMinutes = tolSec.getInt("decayMinutes", 30).coerceAtLeast(1)
            val durationPenalty = readDoubleMap010(tolSec.getConfigurationSection("durationPenaltyByPoint"), "groups.$rawKey.tolerance.durationPenaltyByPoint")
            val tierPenalty = readIntMap010(tolSec.getConfigurationSection("tierPenaltyByPoint"), "groups.$rawKey.tolerance.tierPenaltyByPoint")

            val depSec = s.getConfigurationSection("dependency")
                ?: throw IllegalStateException("substances.yml: groups.$rawKey.dependency missing")
            val craving = readIntMap010(depSec.getConfigurationSection("cravingMinutesByPoint"), "groups.$rawKey.dependency.cravingMinutesByPoint")
            val withdrawalEffects = readTierEffectsMap(depSec.getConfigurationSection("withdrawalEffectsByPoint"), "groups.$rawKey.dependency.withdrawalEffectsByPoint")
            val depDecayMinutes = depSec.getInt("decayMinutes", 60).coerceAtLeast(1)
            val dep = DependencyConfig(
                suppressWithdrawalWhileHigh = depSec.getBoolean("suppressWithdrawalWhileHigh", true),
                suppressWhileHighMaxDependency = depSec.getInt("suppressWhileHighMaxDependency").takeIf { depSec.contains("suppressWhileHighMaxDependency") },
                decayMinutes = depDecayMinutes,
                cravingMinutesByPoint = craving,
                withdrawalEffectsByPoint = withdrawalEffects
            )

            val tol = ToleranceConfig(
                decayMinutes = decayMinutes,
                durationPenaltyByPoint = durationPenalty,
                tierPenaltyByPoint = tierPenalty
            )
            out[key] = DrugGroupConfig(key, displayName, category, comedownProfile, high, tol, dep)
        }
        if (out.isEmpty()) throw IllegalStateException("substances.yml: groups is empty")
        return out
    }

    private fun loadSubstances(sec: ConfigurationSection, groups: Map<DrugGroupKey, DrugGroupConfig>): Map<SubstanceKey, DrugSubstanceConfig> {
        val out = linkedMapOf<SubstanceKey, DrugSubstanceConfig>()
        for (rawKey in sec.getKeys(false)) {
            val s = sec.getConfigurationSection(rawKey) ?: continue
            val key = SubstanceKey(rawKey.lowercase())
            val display = s.getString("displayName") ?: rawKey
            val nameGenitive = s.getString("nameGenitive")?.trim()?.takeIf { it.isNotBlank() }
            val subtype = s.getString("subtype")?.trim()?.takeIf { it.isNotBlank() }
            val category = s.getString("category")?.trim()?.takeIf { it.isNotBlank() }?.lowercase()
            val groupKey = DrugGroupKey((s.getString("group") ?: "").lowercase())
            if (!groups.containsKey(groupKey)) {
                throw IllegalStateException("substances.yml: substances.$rawKey.group='$groupKey' not found in groups")
            }
            val itemId = (s.getString("itemId") ?: "").trim().lowercase()
            if (itemId.isBlank()) throw IllegalStateException("substances.yml: substances.$rawKey.itemId is blank")

            val methodsSec = s.getConfigurationSection("methods")
                ?: throw IllegalStateException("substances.yml: substances.$rawKey.methods missing")
            val methods = linkedMapOf<ConsumeMethodKey, MethodDelta>()
            for (mKey in methodsSec.getKeys(false)) {
                val ms = methodsSec.getConfigurationSection(mKey) ?: continue
                val method = runCatching { ConsumeMethodKey.valueOf(mKey.uppercase()) }.getOrNull()
                    ?: throw IllegalStateException("substances.yml: substances.$rawKey.methods.$mKey unknown method")
                val dh = ms.getInt("deltaHigh")
                val dt = ms.getInt("deltaTolerance")
                val dd = ms.getInt("deltaDependency")
                methods[method] = MethodDelta(high = dh, tolerance = dt, dependency = dd)
            }
            if (methods.isEmpty()) throw IllegalStateException("substances.yml: substances.$rawKey.methods is empty")

            val tiersSec = s.getConfigurationSection("effectsByTier")
                ?: throw IllegalStateException("substances.yml: substances.$rawKey.effectsByTier missing")
            val tiers = readTierEffectsMap(tiersSec, "substances.$rawKey.effectsByTier")
            for (tier in 1..10) {
                if (!tiers.containsKey(tier)) {
                    throw IllegalStateException("substances.yml: substances.$rawKey.effectsByTier missing tier $tier")
                }
            }

            val overdose = s.getConfigurationSection("overdose")?.let { od ->
                val eff = readTierEffects(od.getConfigurationSection("effects"), "substances.$rawKey.overdose.effects")
                OverdoseConfig(
                    effects = eff,
                    durationSeconds = od.getInt("durationSeconds").takeIf { od.contains("durationSeconds") },
                    killAfterSeconds = od.getInt("killAfterSeconds").takeIf { od.contains("killAfterSeconds") },
                    persistOnDeath = od.getBoolean("persistOnDeath", false)
                )
            }

            val tolCustom = s.getConfigurationSection("toleranceCustomByPoint")?.let { tsec ->
                val map = linkedMapOf<Int, List<CustomEffectSpec>>()
                for (k in tsec.getKeys(false)) {
                    val tol = k.toIntOrNull() ?: continue
                    map[tol] = readCustomEffectsList(tsec.getList(k), "substances.$rawKey.toleranceCustomByPoint.$k")
                }
                map
            } ?: emptyMap()

            out[key] = DrugSubstanceConfig(
                key = key,
                displayName = display,
                nameGenitive = nameGenitive,
                subtype = subtype,
                category = category,
                group = groupKey,
                itemId = itemId,
                methods = methods,
                effectsByTier = tiers,
                overdose = overdose,
                toleranceCustomByPoint = tolCustom
            )
        }
        if (out.isEmpty()) throw IllegalStateException("substances.yml: substances is empty")
        return out
    }

    private fun readDoubleMap010(sec: ConfigurationSection?, path: String): Map<Int, Double> {
        if (sec == null) return emptyMap()
        val out = linkedMapOf<Int, Double>()
        for (k in sec.getKeys(false)) {
            val idx = k.toIntOrNull() ?: throw IllegalStateException("$path: key '$k' is not int")
            out[idx] = sec.getDouble(k)
        }
        return out
    }

    private fun readIntMap010(sec: ConfigurationSection?, path: String): Map<Int, Int> {
        if (sec == null) return emptyMap()
        val out = linkedMapOf<Int, Int>()
        for (k in sec.getKeys(false)) {
            val idx = k.toIntOrNull() ?: throw IllegalStateException("$path: key '$k' is not int")
            out[idx] = sec.getInt(k)
        }
        return out
    }

    private fun readTierEffectsMap(sec: ConfigurationSection?, path: String): Map<Int, TierEffects> {
        if (sec == null) return emptyMap()
        val out = linkedMapOf<Int, TierEffects>()
        for (k in sec.getKeys(false)) {
            val tier = k.toIntOrNull() ?: continue
            out[tier] = readTierEffects(sec.getConfigurationSection(k), "$path.$k")
        }
        return out
    }

    private fun readTierEffects(sec: ConfigurationSection?, path: String): TierEffects {
        if (sec == null) return TierEffects()
        val potions = readPotionList(sec.getList("potions"), "$path.potions")
        val custom = readCustomEffectsList(sec.getList("custom"), "$path.custom")
        return TierEffects(potions = potions, custom = custom)
    }

    private fun readPotionList(list: Any?, path: String): List<PotionEffectSpec> {
        val out = mutableListOf<PotionEffectSpec>()
        if (list !is List<*>) return out
        for (any in list) {
            if (any !is Map<*, *>) continue
            val type = any["type"]?.toString()?.uppercase() ?: continue
            val seconds = any["seconds"]?.toString()?.toIntOrNull() ?: 1
            val amp = any["amplifier"]?.toString()?.toIntOrNull() ?: 0
            out += PotionEffectSpec(type, seconds, amp)
        }
        return out
    }

    private fun readCustomEffectsList(list: Any?, path: String): List<CustomEffectSpec> {
        val out = mutableListOf<CustomEffectSpec>()
        if (list !is List<*>) return out
        for (any in list) {
            if (any !is Map<*, *>) continue
            val type = any["type"]?.toString()?.lowercase() ?: continue
            val level = any["level"]?.toString()?.toIntOrNull() ?: 1
            val seconds = any["seconds"]?.toString()?.toIntOrNull()
            val chance = any["chance"]?.toString()?.toDoubleOrNull() ?: 1.0
            val every = any["everyTicks"]?.toString()?.toIntOrNull() ?: 20
            val data = (any["data"] as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v } ?: emptyMap()
            out += CustomEffectSpec(type = type, level = level, seconds = seconds, chance = chance, everyTicks = every, data = data)
        }
        return out
    }
}


