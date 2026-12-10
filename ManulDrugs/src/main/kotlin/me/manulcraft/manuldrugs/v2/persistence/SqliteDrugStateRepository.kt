package me.manulcraft.manuldrugs.v2.persistence

import me.manulcraft.manuldrugs.v2.model.ActiveCustomEffect
import me.manulcraft.manuldrugs.v2.model.DrugGroupKey
import me.manulcraft.manuldrugs.v2.model.GroupDrugState
import me.manulcraft.manuldrugs.v2.model.PlayerDrugState
import me.manulcraft.manuldrugs.v2.model.SubstanceKey
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID

/**
 * SQLite is the default persistence: single-server, no external deps, robust enough for player state.
 * We store one row per (player, group).
 */
class SqliteDrugStateRepository(private val plugin: JavaPlugin) : DrugStateRepository {
    private lateinit var dbFile: File
    private var conn: Connection? = null

    override fun init() {
        plugin.dataFolder.mkdirs()
        dbFile = plugin.dataFolder.resolve("drugstate.db")
        conn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        conn!!.createStatement().use { st ->
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS drug_state (
                  uuid TEXT NOT NULL,
                  group_key TEXT NOT NULL,
                  tried INTEGER NOT NULL DEFAULT 0,
                  last_substance_key TEXT NOT NULL DEFAULT '',
                  next_withdrawal_msg_at INTEGER NOT NULL DEFAULT 0,
                  high_expiries TEXT NOT NULL DEFAULT '',
                  tolerance INTEGER NOT NULL DEFAULT 0,
                  dependency INTEGER NOT NULL DEFAULT 0,
                  last_use_at INTEGER NOT NULL DEFAULT 0,
                  next_tol_decay_at INTEGER NOT NULL DEFAULT 0,
                  next_dep_decay_at INTEGER NOT NULL DEFAULT 0,
                  next_craving_at INTEGER NOT NULL DEFAULT 0,
                  withdrawal_active INTEGER NOT NULL DEFAULT 0,
                  comedown_started_at INTEGER NOT NULL DEFAULT 0,
                  overdose_until INTEGER NOT NULL DEFAULT 0,
                  overdose_persist_on_death INTEGER NOT NULL DEFAULT 0,
                  active_custom TEXT NOT NULL DEFAULT '',
                  PRIMARY KEY (uuid, group_key)
                );
                """.trimIndent()
            )
        }
        // Best-effort migration for existing DBs (SQLite lacks IF NOT EXISTS for ADD COLUMN).
        conn!!.createStatement().use { st ->
            try {
                st.executeUpdate("ALTER TABLE drug_state ADD COLUMN comedown_started_at INTEGER NOT NULL DEFAULT 0")
            } catch (_: Throwable) {
                // ignore
            }
            try {
                st.executeUpdate("ALTER TABLE drug_state ADD COLUMN last_substance_key TEXT NOT NULL DEFAULT ''")
            } catch (_: Throwable) {
                // ignore
            }
            try {
                st.executeUpdate("ALTER TABLE drug_state ADD COLUMN next_withdrawal_msg_at INTEGER NOT NULL DEFAULT 0")
            } catch (_: Throwable) {
                // ignore
            }
            try {
                st.executeUpdate("ALTER TABLE drug_state ADD COLUMN next_dep_decay_at INTEGER NOT NULL DEFAULT 0")
            } catch (_: Throwable) {
                // ignore
            }
        }
        conn!!.createStatement().use { st ->
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS drug_unlock (
                  uuid TEXT NOT NULL,
                  substance_key TEXT NOT NULL,
                  PRIMARY KEY (uuid, substance_key)
                );
                """.trimIndent()
            )
        }
    }

    override fun load(uuid: UUID): PlayerDrugState {
        val c = conn ?: error("Repository not initialized")
        val out = PlayerDrugState()
        c.prepareStatement(
            """
            SELECT group_key,tried,last_substance_key,next_withdrawal_msg_at,high_expiries,tolerance,dependency,last_use_at,next_tol_decay_at,next_dep_decay_at,next_craving_at,
                   withdrawal_active,comedown_started_at,overdose_until,overdose_persist_on_death,active_custom
            FROM drug_state WHERE uuid=?
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, uuid.toString())
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val g = DrugGroupKey(rs.getString("group_key"))
                    val st = GroupDrugState(group = g)
                    st.tried = rs.getInt("tried") != 0
                    st.lastSubstanceKey = rs.getString("last_substance_key")?.trim()?.takeIf { it.isNotBlank() }?.let { SubstanceKey(it.lowercase()) }
                    st.nextWithdrawalMsgAt = rs.getLong("next_withdrawal_msg_at")
                    st.highExpiries = decodeLongList(rs.getString("high_expiries")).toMutableList()
                    st.tolerance = rs.getInt("tolerance")
                    st.dependency = rs.getInt("dependency")
                    st.lastUseAt = rs.getLong("last_use_at")
                    st.nextToleranceDecayAt = rs.getLong("next_tol_decay_at")
                    st.nextDependencyDecayAt = rs.getLong("next_dep_decay_at")
                    st.nextCravingAt = rs.getLong("next_craving_at")
                    st.withdrawalActive = rs.getInt("withdrawal_active") != 0
                    st.comedownStartedAt = rs.getLong("comedown_started_at")
                    st.overdoseUntil = rs.getLong("overdose_until")
                    st.overdosePersistOnDeath = rs.getInt("overdose_persist_on_death") != 0
                    st.activeCustomEffects = decodeActiveCustom(rs.getString("active_custom")).toMutableMap()
                    out.groups[g] = st
                }
            }
        }

        c.prepareStatement(
            "SELECT substance_key FROM drug_unlock WHERE uuid=?"
        ).use { ps ->
            ps.setString(1, uuid.toString())
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val key = rs.getString("substance_key") ?: continue
                    runCatching { out.unlockedSubstances.add(SubstanceKey(key.lowercase())) }
                }
            }
        }
        return out
    }

    override fun save(uuid: UUID, state: PlayerDrugState) {
        val c = conn ?: error("Repository not initialized")
        c.autoCommit = false
        try {
            c.prepareStatement("DELETE FROM drug_state WHERE uuid=?").use { del ->
                del.setString(1, uuid.toString())
                del.executeUpdate()
            }
            c.prepareStatement("DELETE FROM drug_unlock WHERE uuid=?").use { del ->
                del.setString(1, uuid.toString())
                del.executeUpdate()
            }
            c.prepareStatement(
                """
                INSERT INTO drug_state(uuid,group_key,tried,last_substance_key,next_withdrawal_msg_at,high_expiries,tolerance,dependency,last_use_at,next_tol_decay_at,next_dep_decay_at,next_craving_at,
                                       withdrawal_active,comedown_started_at,overdose_until,overdose_persist_on_death,active_custom)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """.trimIndent()
            ).use { ins ->
                for ((g, st) in state.groups) {
                    ins.setString(1, uuid.toString())
                    ins.setString(2, g.key)
                    ins.setInt(3, if (st.tried) 1 else 0)
                    ins.setString(4, st.lastSubstanceKey?.key ?: "")
                    ins.setLong(5, st.nextWithdrawalMsgAt)
                    ins.setString(6, encodeLongList(st.highExpiries))
                    ins.setInt(7, st.tolerance)
                    ins.setInt(8, st.dependency)
                    ins.setLong(9, st.lastUseAt)
                    ins.setLong(10, st.nextToleranceDecayAt)
                    ins.setLong(11, st.nextDependencyDecayAt)
                    ins.setLong(12, st.nextCravingAt)
                    ins.setInt(13, if (st.withdrawalActive) 1 else 0)
                    ins.setLong(14, st.comedownStartedAt)
                    ins.setLong(15, st.overdoseUntil)
                    ins.setInt(16, if (st.overdosePersistOnDeath) 1 else 0)
                    ins.setString(17, encodeActiveCustom(st.activeCustomEffects))
                    ins.addBatch()
                }
                ins.executeBatch()
            }
            c.prepareStatement(
                "INSERT INTO drug_unlock(uuid, substance_key) VALUES(?, ?)"
            ).use { ins ->
                for (s in state.unlockedSubstances) {
                    ins.setString(1, uuid.toString())
                    ins.setString(2, s.key)
                    ins.addBatch()
                }
                ins.executeBatch()
            }
            c.commit()
        } catch (t: Throwable) {
            try { c.rollback() } catch (_: Throwable) {}
            throw t
        } finally {
            try { c.autoCommit = true } catch (_: Throwable) {}
        }
    }

    override fun close() {
        try { conn?.close() } catch (_: Throwable) {}
        conn = null
    }

    private fun encodeLongList(list: List<Long>): String = list.joinToString(",")
    private fun decodeLongList(s: String?): List<Long> {
        if (s.isNullOrBlank()) return emptyList()
        return s.split(',').mapNotNull { it.trim().toLongOrNull() }
    }

    /**
     * Very small custom serialization: id|type|level|until|everyTicks;...
     * We keep it text-based to avoid JSON deps in the plugin jar.
     */
    private fun encodeActiveCustom(map: Map<String, ActiveCustomEffect>): String {
        if (map.isEmpty()) return ""
        return map.values.joinToString(";") {
            listOf(it.id, it.type, it.level.toString(), it.until.toString(), it.everyTicks.toString()).joinToString("|")
        }
    }

    private fun decodeActiveCustom(s: String?): Map<String, ActiveCustomEffect> {
        if (s.isNullOrBlank()) return emptyMap()
        val out = mutableMapOf<String, ActiveCustomEffect>()
        for (chunk in s.split(';')) {
            val parts = chunk.split('|')
            if (parts.size < 5) continue
            val id = parts[0]
            val type = parts[1]
            val level = parts[2].toIntOrNull() ?: 1
            val until = parts[3].toLongOrNull() ?: 0L
            val every = parts[4].toIntOrNull() ?: 20
            out[id] = ActiveCustomEffect(id, type, level, until, every)
        }
        return out
    }

    init {
        // no-op; keep file structure stable
    }
}


