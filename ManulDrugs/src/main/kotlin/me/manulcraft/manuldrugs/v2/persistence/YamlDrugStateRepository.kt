package me.manulcraft.manuldrugs.v2.persistence

import me.manulcraft.manuldrugs.v2.model.ActiveCustomEffect
import me.manulcraft.manuldrugs.v2.model.DrugGroupKey
import me.manulcraft.manuldrugs.v2.model.GroupDrugState
import me.manulcraft.manuldrugs.v2.model.PlayerDrugState
import me.manulcraft.manuldrugs.v2.model.SubstanceKey
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.util.UUID
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * YAML-based persistence for player drug state.
 * Stores one file per player: data/players/{uuid}.yml
 */
class YamlDrugStateRepository(private val plugin: JavaPlugin) : DrugStateRepository {
    private val playersDir: File
    private val lock = ReentrantReadWriteLock()

    init {
        plugin.dataFolder.mkdirs()
        playersDir = plugin.dataFolder.resolve("players")
        playersDir.mkdirs()
    }

    override fun init() {
        // YAML files are created on-demand, no initialization needed
    }

    override fun load(uuid: UUID): PlayerDrugState {
        val file = getPlayerFile(uuid)
        if (!file.exists()) {
            return PlayerDrugState()
        }

        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(file)
            val state = PlayerDrugState()

            // Load groups
            val groupsSection = yaml.getConfigurationSection("groups")
            if (groupsSection != null) {
                for (groupKeyStr in groupsSection.getKeys(false)) {
                    val groupKey = DrugGroupKey(groupKeyStr)
                    val groupSection = groupsSection.getConfigurationSection(groupKeyStr) ?: continue
                    val groupState = GroupDrugState(group = groupKey)

                    groupState.tried = groupSection.getBoolean("tried", false)
                    groupState.lastSubstanceKey = groupSection.getString("last_substance_key")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { SubstanceKey(it.lowercase()) }
                    groupState.nextWithdrawalMsgAt = groupSection.getLong("next_withdrawal_msg_at", 0L)
                    groupState.highExpiries = groupSection.getLongList("high_expiries").toMutableList()
                    groupState.tolerance = groupSection.getInt("tolerance", 0)
                    groupState.dependency = groupSection.getInt("dependency", 0)
                    groupState.lastUseAt = groupSection.getLong("last_use_at", 0L)
                    groupState.nextToleranceDecayAt = groupSection.getLong("next_tol_decay_at", 0L)
                    groupState.nextDependencyDecayAt = groupSection.getLong("next_dep_decay_at", 0L)
                    groupState.nextCravingAt = groupSection.getLong("next_craving_at", 0L)
                    groupState.withdrawalActive = groupSection.getBoolean("withdrawal_active", false)
                    groupState.comedownStartedAt = groupSection.getLong("comedown_started_at", 0L)
                    groupState.overdoseUntil = groupSection.getLong("overdose_until", 0L)
                    groupState.overdosePersistOnDeath = groupSection.getBoolean("overdose_persist_on_death", false)

                    // Load active custom effects
                    val customSection = groupSection.getConfigurationSection("active_custom")
                    if (customSection != null) {
                        for (effectId in customSection.getKeys(false)) {
                            val effectSection = customSection.getConfigurationSection(effectId) ?: continue
                            val effect = ActiveCustomEffect(
                                id = effectId,
                                type = effectSection.getString("type") ?: "",
                                level = effectSection.getInt("level", 1),
                                until = effectSection.getLong("until", 0L),
                                everyTicks = effectSection.getInt("every_ticks", 20)
                            )
                            groupState.activeCustomEffects[effectId] = effect
                        }
                    }

                    state.groups[groupKey] = groupState
                }
            }

            // Load unlocked substances
            state.unlockedSubstances.addAll(
                yaml.getStringList("unlocked_substances")
                    .mapNotNull { it.trim().takeIf { s -> s.isNotBlank() }?.let { SubstanceKey(it.lowercase()) } }
            )

            state
        }
    }

    override fun save(uuid: UUID, state: PlayerDrugState) {
        val file = getPlayerFile(uuid)
        lock.write {
            val yaml = YamlConfiguration()

            // Save groups
            for ((groupKey, groupState) in state.groups) {
                val groupPath = "groups.${groupKey.key}"
                yaml.set("$groupPath.tried", groupState.tried)
                yaml.set("$groupPath.last_substance_key", groupState.lastSubstanceKey?.key ?: "")
                yaml.set("$groupPath.next_withdrawal_msg_at", groupState.nextWithdrawalMsgAt)
                yaml.set("$groupPath.high_expiries", groupState.highExpiries)
                yaml.set("$groupPath.tolerance", groupState.tolerance)
                yaml.set("$groupPath.dependency", groupState.dependency)
                yaml.set("$groupPath.last_use_at", groupState.lastUseAt)
                yaml.set("$groupPath.next_tol_decay_at", groupState.nextToleranceDecayAt)
                yaml.set("$groupPath.next_dep_decay_at", groupState.nextDependencyDecayAt)
                yaml.set("$groupPath.next_craving_at", groupState.nextCravingAt)
                yaml.set("$groupPath.withdrawal_active", groupState.withdrawalActive)
                yaml.set("$groupPath.comedown_started_at", groupState.comedownStartedAt)
                yaml.set("$groupPath.overdose_until", groupState.overdoseUntil)
                yaml.set("$groupPath.overdose_persist_on_death", groupState.overdosePersistOnDeath)

                // Save active custom effects
                for ((effectId, effect) in groupState.activeCustomEffects) {
                    val effectPath = "$groupPath.active_custom.$effectId"
                    yaml.set("$effectPath.type", effect.type)
                    yaml.set("$effectPath.level", effect.level)
                    yaml.set("$effectPath.until", effect.until)
                    yaml.set("$effectPath.every_ticks", effect.everyTicks)
                }
            }

            // Save unlocked substances
            yaml.set("unlocked_substances", state.unlockedSubstances.map { it.key })

            try {
                yaml.save(file)
            } catch (e: Exception) {
                plugin.logger.severe("Failed to save player state for ${uuid}: ${e.message}")
                e.printStackTrace()
            }
        }
    }

    override fun close() {
        // YAML files don't need explicit closing
    }

    private fun getPlayerFile(uuid: UUID): File = playersDir.resolve("${uuid}.yml")
}

