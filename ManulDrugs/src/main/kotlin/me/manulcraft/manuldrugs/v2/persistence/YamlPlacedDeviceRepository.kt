package me.manulcraft.manuldrugs.v2.persistence

import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.util.UUID
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * YAML-based persistence for placed vodnik devices.
 * Stores all devices in a single file: data/devices.yml
 */
class YamlPlacedDeviceRepository(private val plugin: JavaPlugin) : PlacedDeviceRepository {
    private val devicesFile: File
    private val lock = ReentrantReadWriteLock()

    init {
        plugin.dataFolder.mkdirs()
        devicesFile = plugin.dataFolder.resolve("devices.yml")
    }

    override fun init() {
        // File is created on first write
    }

    override fun loadVodnikAll(): List<VodnikDeviceRecord> {
        if (!devicesFile.exists()) {
            return emptyList()
        }

        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(devicesFile)
            val devices = mutableListOf<VodnikDeviceRecord>()

            val devicesSection = yaml.getConfigurationSection("devices")
            if (devicesSection != null) {
                for (deviceIdStr in devicesSection.getKeys(false)) {
                    val deviceSection = devicesSection.getConfigurationSection(deviceIdStr) ?: continue

                    val deviceId = runCatching { UUID.fromString(deviceIdStr) }.getOrNull() ?: continue
                    val owner = runCatching { UUID.fromString(deviceSection.getString("owner_uuid") ?: "") }.getOrNull() ?: continue
                    val world = deviceSection.getString("world") ?: continue
                    val x = deviceSection.getDouble("x")
                    val y = deviceSection.getDouble("y")
                    val z = deviceSection.getDouble("z")
                    val yaw = deviceSection.getDouble("yaw").toFloat()
                    val pitch = deviceSection.getDouble("pitch").toFloat()
                    val state = runCatching {
                        VodnikDeviceState.valueOf(deviceSection.getString("state")?.uppercase() ?: "EMPTY")
                    }.getOrDefault(VodnikDeviceState.EMPTY)
                    val drugId = deviceSection.getString("drug_id")?.trim()?.takeIf { it.isNotBlank() }

                    devices.add(
                        VodnikDeviceRecord(
                            deviceId = deviceId,
                            owner = owner,
                            world = world,
                            x = x,
                            y = y,
                            z = z,
                            yaw = yaw,
                            pitch = pitch,
                            state = state,
                            drugId = drugId
                        )
                    )
                }
            }

            devices
        }
    }

    override fun upsertVodnik(rec: VodnikDeviceRecord) {
        lock.write {
            val yaml = if (devicesFile.exists()) {
                YamlConfiguration.loadConfiguration(devicesFile)
            } else {
                YamlConfiguration()
            }

            val devicePath = "devices.${rec.deviceId}"
            yaml.set("$devicePath.owner_uuid", rec.owner.toString())
            yaml.set("$devicePath.world", rec.world)
            yaml.set("$devicePath.x", rec.x)
            yaml.set("$devicePath.y", rec.y)
            yaml.set("$devicePath.z", rec.z)
            yaml.set("$devicePath.yaw", rec.yaw.toDouble())
            yaml.set("$devicePath.pitch", rec.pitch.toDouble())
            yaml.set("$devicePath.state", rec.state.name.lowercase())
            yaml.set("$devicePath.drug_id", rec.drugId ?: "")

            try {
                yaml.save(devicesFile)
            } catch (e: Exception) {
                plugin.logger.severe("Failed to save vodnik device ${rec.deviceId}: ${e.message}")
                e.printStackTrace()
            }
        }
    }

    override fun deleteVodnik(deviceId: UUID) {
        if (!devicesFile.exists()) {
            return
        }

        lock.write {
            val yaml = YamlConfiguration.loadConfiguration(devicesFile)
            yaml.set("devices.${deviceId}", null)
            try {
                yaml.save(devicesFile)
            } catch (e: Exception) {
                plugin.logger.severe("Failed to delete vodnik device ${deviceId}: ${e.message}")
                e.printStackTrace()
            }
        }
    }

    override fun close() {
        // YAML files don't need explicit closing
    }
}

