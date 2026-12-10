package me.manulcraft.manuldrugs.v2.persistence

import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID

class SqlitePlacedDeviceRepository(private val plugin: JavaPlugin) : PlacedDeviceRepository {
    private lateinit var dbFile: File
    private var conn: Connection? = null

    override fun init() {
        plugin.dataFolder.mkdirs()
        dbFile = plugin.dataFolder.resolve("devices.db")
        conn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        conn!!.createStatement().use { st ->
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS vodnik_device (
                  device_id TEXT PRIMARY KEY,
                  owner_uuid TEXT NOT NULL,
                  world TEXT NOT NULL,
                  x REAL NOT NULL,
                  y REAL NOT NULL,
                  z REAL NOT NULL,
                  yaw REAL NOT NULL,
                  pitch REAL NOT NULL,
                  state TEXT NOT NULL,
                  drug_id TEXT NOT NULL DEFAULT ''
                );
                """.trimIndent()
            )
        }
    }

    override fun loadVodnikAll(): List<VodnikDeviceRecord> {
        val c = conn ?: error("Repository not initialized")
        val out = mutableListOf<VodnikDeviceRecord>()
        c.prepareStatement("SELECT device_id,owner_uuid,world,x,y,z,yaw,pitch,state,drug_id FROM vodnik_device").use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val deviceId = runCatching { UUID.fromString(rs.getString("device_id")) }.getOrNull() ?: continue
                    val owner = runCatching { UUID.fromString(rs.getString("owner_uuid")) }.getOrNull() ?: continue
                    val world = rs.getString("world") ?: continue
                    val x = rs.getDouble("x")
                    val y = rs.getDouble("y")
                    val z = rs.getDouble("z")
                    val yaw = rs.getDouble("yaw").toFloat()
                    val pitch = rs.getDouble("pitch").toFloat()
                    val state = runCatching { VodnikDeviceState.valueOf(rs.getString("state").uppercase()) }.getOrDefault(VodnikDeviceState.EMPTY)
                    val drug = rs.getString("drug_id")?.trim()?.takeIf { it.isNotBlank() }
                    out += VodnikDeviceRecord(deviceId, owner, world, x, y, z, yaw, pitch, state, drug)
                }
            }
        }
        return out
    }

    override fun upsertVodnik(rec: VodnikDeviceRecord) {
        val c = conn ?: error("Repository not initialized")
        c.prepareStatement(
            """
            INSERT INTO vodnik_device(device_id,owner_uuid,world,x,y,z,yaw,pitch,state,drug_id)
            VALUES(?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT(device_id) DO UPDATE SET
              owner_uuid=excluded.owner_uuid,
              world=excluded.world,
              x=excluded.x,
              y=excluded.y,
              z=excluded.z,
              yaw=excluded.yaw,
              pitch=excluded.pitch,
              state=excluded.state,
              drug_id=excluded.drug_id
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, rec.deviceId.toString())
            ps.setString(2, rec.owner.toString())
            ps.setString(3, rec.world)
            ps.setDouble(4, rec.x)
            ps.setDouble(5, rec.y)
            ps.setDouble(6, rec.z)
            ps.setDouble(7, rec.yaw.toDouble())
            ps.setDouble(8, rec.pitch.toDouble())
            ps.setString(9, rec.state.name.lowercase())
            ps.setString(10, rec.drugId ?: "")
            ps.executeUpdate()
        }
    }

    override fun deleteVodnik(deviceId: UUID) {
        val c = conn ?: error("Repository not initialized")
        c.prepareStatement("DELETE FROM vodnik_device WHERE device_id=?").use { ps ->
            ps.setString(1, deviceId.toString())
            ps.executeUpdate()
        }
    }

    override fun close() {
        try { conn?.close() } catch (_: Throwable) {}
        conn = null
    }
}


