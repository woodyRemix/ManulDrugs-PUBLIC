package me.manulcraft.manuldrugs.v2.cartel

import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.util.UUID
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Репозиторий для хранения данных картеля
 */
class CartelRepository(plugin: JavaPlugin) {
    private val plugin: JavaPlugin = plugin
    private val cartelFile: File
    private val lock = ReentrantReadWriteLock()

    init {
        plugin.dataFolder.mkdirs()
        cartelFile = plugin.dataFolder.resolve("cartel.yml")
    }

    fun loadPlayerData(uuid: UUID): CartelPlayerData {
        if (!cartelFile.exists()) {
            return CartelPlayerData(uuid)
        }

        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val playersSection = yaml.getConfigurationSection("players") ?: return CartelPlayerData(uuid)
            val playerSection = playersSection.getConfigurationSection(uuid.toString()) ?: return CartelPlayerData(uuid)

            val licenses = mutableListOf<CartelLicense>()
            val licensesSection = playerSection.getConfigurationSection("licenses")
            if (licensesSection != null) {
                for (drugId in licensesSection.getKeys(false)) {
                    val licenseSection = licensesSection.getConfigurationSection(drugId) ?: continue
                    val purchasedAt = licenseSection.getLong("purchasedAt", System.currentTimeMillis())
                    val nextPaymentDue = licenseSection.getLong("nextPaymentDue", purchasedAt + (7 * 24 * 60 * 60 * 1000L))
                    licenses.add(
                        CartelLicense(
                            drugId = drugId,
                            level = licenseSection.getInt("level", 0),
                            purchasedAt = purchasedAt,
                            nextPaymentDue = nextPaymentDue,
                            experience = licenseSection.getDouble("experience", 0.0)
                        )
                    )
                }
            }

            val currentOrder = playerSection.getConfigurationSection("currentOrder")?.let { orderSection ->
                CartelOrder(
                    orderId = orderSection.getString("orderId") ?: "",
                    playerUuid = uuid,
                    drugId = orderSection.getString("drugId") ?: "",
                    amount = orderSection.getInt("amount", 0),
                    requiredPurity = orderSection.getInt("requiredPurity", 0),
                    deadline = orderSection.getLong("deadline", 0),
                    pickupLocation = orderSection.getString("pickupLocation") ?: "",
                    status = CartelOrder.OrderStatus.valueOf(orderSection.getString("status") ?: "PENDING"),
                    completedAt = if (orderSection.contains("completedAt")) orderSection.getLong("completedAt") else null,
                    paymentReceived = orderSection.getBoolean("paymentReceived", false)
                )
            }

            val rankSection = playerSection.getConfigurationSection("rank")
            val rank = if (rankSection != null) {
                CartelRank(
                    level = rankSection.getInt("level", 0),
                    drugId = rankSection.getString("drugId"),
                    qualityLevel = rankSection.getString("qualityLevel")
                )
            } else {
                CartelRank()
            }

            CartelPlayerData(
                uuid = uuid,
                licenses = licenses,
                currentOrder = currentOrder,
                rank = rank,
                lastOrderTime = playerSection.getLong("lastOrderTime", 0),
                totalOrdersCompleted = playerSection.getInt("totalOrdersCompleted", 0),
                pendingRankUpDialog = playerSection.getBoolean("pendingRankUpDialog", false),
                growerLevel = playerSection.getInt("growerLevel", 0),
                growerExperience = playerSection.getDouble("growerExperience", 0.0)
            )
        }
    }

    fun savePlayerData(data: CartelPlayerData) {
        lock.write {
            val yaml = if (cartelFile.exists()) {
                YamlConfiguration.loadConfiguration(cartelFile)
            } else {
                YamlConfiguration()
            }

            val playersSection = yaml.getConfigurationSection("players") ?: yaml.createSection("players")
            val playerSection = playersSection.getConfigurationSection(data.uuid.toString()) ?: playersSection.createSection(data.uuid.toString())

            // Save licenses
            val licensesSection = playerSection.getConfigurationSection("licenses") ?: playerSection.createSection("licenses")
            licensesSection.getKeys(false).forEach { licensesSection.set(it, null) } // Clear old licenses
            for (license in data.licenses) {
                val licenseSection = licensesSection.createSection(license.drugId)
                licenseSection.set("level", license.level)
                licenseSection.set("purchasedAt", license.purchasedAt)
                licenseSection.set("nextPaymentDue", license.nextPaymentDue)
                licenseSection.set("experience", license.experience)
            }

            // Save current order
            if (data.currentOrder != null) {
                val orderSection = playerSection.createSection("currentOrder")
                orderSection.set("orderId", data.currentOrder.orderId)
                orderSection.set("drugId", data.currentOrder.drugId)
                orderSection.set("amount", data.currentOrder.amount)
                orderSection.set("requiredPurity", data.currentOrder.requiredPurity)
                orderSection.set("deadline", data.currentOrder.deadline)
                orderSection.set("pickupLocation", data.currentOrder.pickupLocation)
                orderSection.set("status", data.currentOrder.status.name)
                data.currentOrder.completedAt?.let { orderSection.set("completedAt", it) }
                orderSection.set("paymentReceived", data.currentOrder.paymentReceived)
            } else {
                playerSection.set("currentOrder", null)
            }

            // Save rank
            val rankSection = playerSection.createSection("rank")
            rankSection.set("level", data.rank.level)
            rankSection.set("drugId", data.rank.drugId)
            rankSection.set("qualityLevel", data.rank.qualityLevel)

            playerSection.set("lastOrderTime", data.lastOrderTime)
            playerSection.set("totalOrdersCompleted", data.totalOrdersCompleted)
            playerSection.set("pendingRankUpDialog", data.pendingRankUpDialog)
            playerSection.set("growerLevel", data.growerLevel)
            playerSection.set("growerExperience", data.growerExperience)

            try {
                yaml.save(cartelFile)
            } catch (e: Exception) {
                plugin.logger.severe("Failed to save cartel data for ${data.uuid}: ${e.message}")
                e.printStackTrace()
            }
        }
    }

    fun getAllPlayerUuids(): List<UUID> {
        if (!cartelFile.exists()) {
            return emptyList()
        }

        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val playersSection = yaml.getConfigurationSection("players") ?: return emptyList()
            playersSection.getKeys(false).mapNotNull { 
                try {
                    UUID.fromString(it)
                } catch (e: Exception) {
                    null
                }
            }
        }
    }
}

