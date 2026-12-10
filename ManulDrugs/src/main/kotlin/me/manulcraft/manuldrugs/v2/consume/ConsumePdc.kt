package me.manulcraft.manuldrugs.v2.consume

import org.bukkit.NamespacedKey
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.java.JavaPlugin

enum class ConsumeItemState { EMPTY, FILLED, BREWING, USED }

class ConsumePdc(plugin: JavaPlugin) {
    val keyType = NamespacedKey(plugin, "md_type")
    val keyMethod = NamespacedKey(plugin, "md_method")
    val keyDrug = NamespacedKey(plugin, "md_drug")
    val keyState = NamespacedKey(plugin, "md_state")
    val keyOwner = NamespacedKey(plugin, "md_owner")
    val keyDeviceId = NamespacedKey(plugin, "md_device_id")

    fun getString(pdc: PersistentDataContainer, key: NamespacedKey): String? =
        pdc.get(key, PersistentDataType.STRING)

    fun setString(pdc: PersistentDataContainer, key: NamespacedKey, value: String) {
        pdc.set(key, PersistentDataType.STRING, value)
    }

    fun getUUIDString(pdc: PersistentDataContainer, key: NamespacedKey): String? =
        pdc.get(key, PersistentDataType.STRING)
}


