package me.manulcraft.manuldrugs.v2.consume

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import me.manulcraft.manuldrugs.v2.model.DrugSubstanceConfig
import org.bukkit.Material
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

class MethodItemFactory(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val pdc: ConsumePdc,
    private val cfg: UseMethodsConfig
) {
    private fun applyMeta(
        stack: ItemStack,
        displayName: String,
        lore: List<String>,
        isDevice: Boolean = false,
        drugName: String? = null,
        method: ConsumeMethodKey? = null,
        quality: me.manulcraft.manuldrugs.v2.crops.Quality? = null
    ): ItemStack {
        val meta = stack.itemMeta ?: return stack
        // Название с голубым цветом (&b)
        meta.setDisplayName("§r" + Color.cc("&b$displayName"))
        
        // Автоматически добавляем lore для ВСЕХ устройств
        val finalLore = mutableListOf<String>()
        if (isDevice) {
            finalLore.add("&7Устройство")
            // Добавляем строку "Употребление" только если указан drugName или method
            if (drugName != null) {
                finalLore.add("&7Употребление: &f$drugName")
            } else if (method != null) {
                // Для пустых устройств показываем категории лекарств (первое слово из displayName)
                // Например: "Гашиш Manul Ferruginea" -> "Гашиш", "Марихуана OG KUSH" -> "Марихуана"
                val categories = plugin.drugsConfigV2.substances.values
                    .filter { it.methods.containsKey(method) }
                    .mapNotNull { substance ->
                        // Берем первое слово из displayName как категорию
                        substance.displayName.split(" ").firstOrNull()?.takeIf { it.isNotBlank() }
                    }
                    .distinct()
                    .sorted()
                if (categories.isNotEmpty()) {
                    finalLore.add("&7Употребление: &f${categories.joinToString(", ")}")
                } else {
                    finalLore.add("&7Употребление: &fлекарства")
                }
            }
            // Добавляем качество, если оно указано
            if (quality != null) {
                val qualityDisplay = when (quality) {
                    me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> "${org.bukkit.ChatColor.RED}Низкое"
                    me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> "${org.bukkit.ChatColor.YELLOW}Стандартное"
                    me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> "${org.bukkit.ChatColor.GREEN}Высокое"
                    me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> Color.cc("&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е")
                }
                finalLore.add("&7Качество: $qualityDisplay")
            }
        }
        // Добавляем кастомный lore из конфига
        finalLore.addAll(lore)
        
        meta.lore = finalLore.map { "§r" + Color.cc(it) }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ADDITIONAL_TOOLTIP)
        stack.itemMeta = meta
        return stack
    }

    private fun withConsumeTags(
        stack: ItemStack,
        type: String,
        method: ConsumeMethodKey?,
        drugId: String?,
        state: ConsumeItemState
    ): ItemStack {
        val meta = stack.itemMeta ?: return stack
        val c = meta.persistentDataContainer
        pdc.setString(c, pdc.keyType, type)
        if (method != null) pdc.setString(c, pdc.keyMethod, method.name.lowercase())
        if (drugId != null) pdc.setString(c, pdc.keyDrug, drugId.lowercase())
        pdc.setString(c, pdc.keyState, state.name.lowercase())
        stack.itemMeta = meta
        return stack
    }

    fun buildJoint(sub: DrugSubstanceConfig, quality: me.manulcraft.manuldrugs.v2.crops.Quality? = null): ItemStack {
        val spec = cfg.methods[ConsumeMethodKey.JOINT] ?: MethodSpec()
        // Используем название сорта из displayName (например, "Марихуана PURPLE RIDER" -> "PURPLE RIDER")
        // Если displayName начинается с "Марихуана", убираем это слово и берем остальное
        val drugName = if (sub.displayName.startsWith("Марихуана")) {
            sub.displayName.substring("Марихуана".length).trim()
        } else {
            sub.displayName
        }
        var name = (spec.displayName ?: "Косяк с {drug}").replace("{drug}", drugName)
        var lore = spec.lore.map { it.replace("{drug}", drugName) }
        
        // Добавляем качество в название и лор, если оно указано
        if (quality != null) {
            val qualityDisplay = when (quality) {
                me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> "&c[Низкое]"
                me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> "&e[Стандартное]"
                me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> "&a[Высокое]"
                me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> "&x&D&E&E&6&2&4[&x&E&1&D&D&2&2Л&x&E&5&D&4&2&1е&x&E&8&C&B&1&Fг&x&E&B&C&2&1&Dе&x&E&F&B&9&1&Cн&x&F&2&B&0&1&Aд&x&F&5&A&7&1&8а&x&F&8&9&E&1&6р&x&F&C&9&5&1&5н&x&F&F&8&C&1&3ое]"
            }
            // Качество отображается в лоре, не добавляем в название
        }
        
        val base = ItemStack(Material.TORCH, 1)
        applyMeta(base, name, lore, isDevice = true, drugName = sub.displayName, method = ConsumeMethodKey.JOINT, quality = quality)
        
        // Сохраняем качество в PDC
        val meta = base.itemMeta ?: return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.JOINT, drugId = sub.key.key, state = ConsumeItemState.FILLED)
        if (quality != null) {
            val pdc = meta.persistentDataContainer
            val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
            pdc.set(qualityKey, org.bukkit.persistence.PersistentDataType.STRING, quality.name)
        }
        
        // Устанавливаем CustomModelData для косяка в руках
        if (spec.jointCmdInHand != null) {
            meta.setCustomModelData(spec.jointCmdInHand)
        }
        base.itemMeta = meta
        
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.JOINT, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }

    fun buildBongEmpty(): ItemStack {
        val spec = cfg.methods[ConsumeMethodKey.BONG] ?: MethodSpec()
        val name = (spec.displayNameEmpty ?: "Бонг").replace("{drug}", "")
        val base = ItemStack(Material.POTION, 1)
        applyMeta(base, name, spec.lore, isDevice = true, drugName = null, method = ConsumeMethodKey.BONG)
        // Устанавливаем CustomModelData 10001 для пустого бонга
        val meta = base.itemMeta
        if (meta != null) {
            meta.setCustomModelData(10001)
            base.itemMeta = meta
        }
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.BONG, drugId = null, state = ConsumeItemState.EMPTY)
    }

    fun buildBongFilled(
        sub: DrugSubstanceConfig,
        quality: me.manulcraft.manuldrugs.v2.crops.Quality? = null,
        purity: Double? = null
    ): ItemStack {
        val spec = cfg.methods[ConsumeMethodKey.BONG] ?: MethodSpec()
        val drugNameGenitive = sub.nameGenitive ?: sub.displayName
        // Для названия используем displayName (например, "Марихуана PURPLE RIDER")
        // Для лора используем nameGenitive (например, "марихуаны PURPLE RIDER")
        val name = (spec.displayName ?: "Бонг с {drug}").replace("{drug}", sub.displayName)
        val lore = spec.lore.map { it.replace("{drug}", drugNameGenitive) }
        val base = ItemStack(Material.POTION, 1)
        applyMeta(base, name, lore, isDevice = true, drugName = sub.displayName, method = ConsumeMethodKey.BONG, quality = quality)
        
        // Сохраняем качество и чистоту в PDC
        val meta = base.itemMeta ?: return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.BONG, drugId = sub.key.key, state = ConsumeItemState.FILLED)
        val pdc = meta.persistentDataContainer
        val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
        val purityKey = org.bukkit.NamespacedKey(plugin, "purity")
        
        if (quality != null) {
            pdc.set(qualityKey, org.bukkit.persistence.PersistentDataType.STRING, quality.name)
        }
        if (purity != null) {
            pdc.set(purityKey, org.bukkit.persistence.PersistentDataType.DOUBLE, purity)
        }
        
        // Обновляем лор: добавляем качество с цветом (если оно еще не добавлено через applyMeta)
        val currentLore = meta.lore ?: mutableListOf()
        val updatedLore = currentLore.toMutableList()
        
        // Удаляем старую строку с качеством, если она есть (applyMeta уже могла добавить)
        val existingQualityIndex = updatedLore.indexOfFirst { it.contains("Качество") }
        if (existingQualityIndex >= 0) {
            updatedLore.removeAt(existingQualityIndex)
        }
        
        // Добавляем качество с цветом
        if (quality != null) {
            val qualityDisplay = when (quality) {
                me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> "${org.bukkit.ChatColor.RED}Низкое"
                me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> "${org.bukkit.ChatColor.YELLOW}Стандартное"
                me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> "${org.bukkit.ChatColor.GREEN}Высокое"
                me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> Color.cc("&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е")
            }
            updatedLore.add("&7Качество: $qualityDisplay")
        }
        
        // Добавляем чистоту с цветом &b, если она есть
        if (purity != null) {
            val purityLine = "&7Чистота: &b${String.format("%.1f", purity)}%"
            val currentQualityIndex = updatedLore.indexOfFirst { it.contains("Качество") }
            if (currentQualityIndex >= 0) {
                updatedLore.add(currentQualityIndex + 1, purityLine)
            } else {
                updatedLore.add(purityLine)
            }
        }
        
        meta.lore = updatedLore.map { "§r" + Color.cc(it) }
        
        // Устанавливаем CustomModelData 10001 для заполненного бонга (с травой)
        meta.setCustomModelData(10001)
        base.itemMeta = meta
        
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.BONG, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }

    fun buildVodnikEmpty(): ItemStack {
        val spec = cfg.methods[ConsumeMethodKey.VODNIK] ?: MethodSpec()
        val name = spec.displayNameEmpty ?: "Водник"
        val base = ItemStack(Material.GLASS_BOTTLE, 1)
        applyMeta(base, name, spec.lore, isDevice = true, drugName = null, method = ConsumeMethodKey.VODNIK)
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.VODNIK, drugId = null, state = ConsumeItemState.EMPTY)
    }

    fun buildVodnikFilled(sub: DrugSubstanceConfig): ItemStack {
        val spec = cfg.methods[ConsumeMethodKey.VODNIK] ?: MethodSpec()
        val drugNameGenitive = sub.nameGenitive ?: sub.displayName
        val name = (spec.displayName ?: "Водник с {drug}").replace("{drug}", drugNameGenitive)
        val lore = spec.lore.map { it.replace("{drug}", drugNameGenitive) }
        val base = ItemStack(Material.GLASS_BOTTLE, 1)
        applyMeta(base, name, lore, isDevice = true, drugName = sub.displayName, method = ConsumeMethodKey.VODNIK)
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.VODNIK, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }

    fun buildFlaskEmpty(): ItemStack {
        val base = items.build(cfg.itemIds.flaskItemId, 1) ?: ItemStack(Material.GLASS_BOTTLE, 1)
        val spec = cfg.methods[ConsumeMethodKey.THE_FLASK] ?: MethodSpec()
        val name = spec.displayNameEmpty ?: "Колба"
        applyMeta(base, name, spec.lore, isDevice = true, drugName = null, method = ConsumeMethodKey.THE_FLASK)
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.THE_FLASK, drugId = null, state = ConsumeItemState.EMPTY)
    }

    fun buildFlaskFilled(sub: DrugSubstanceConfig): ItemStack {
        val base = items.build(cfg.itemIds.flaskItemId, 1) ?: ItemStack(Material.GLASS_BOTTLE, 1)
        val spec = cfg.methods[ConsumeMethodKey.THE_FLASK] ?: MethodSpec()
        val drugNameGenitive = sub.nameGenitive ?: sub.displayName
        val name = (spec.displayNameFilled ?: "Колба с {drug}").replace("{drug}", drugNameGenitive)
        val lore = spec.lore.map { it.replace("{drug}", drugNameGenitive) }
        applyMeta(base, name, lore, isDevice = true, drugName = sub.displayName, method = ConsumeMethodKey.THE_FLASK)
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.THE_FLASK, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }

    fun buildBulikEmpty(): ItemStack {
        // По ТЗ: пустой булик - POTION 1010
        val base = ItemStack(Material.POTION, 1)
        val spec = cfg.methods[ConsumeMethodKey.BULIK] ?: MethodSpec()
        val name = spec.displayNameEmpty ?: "Булик"
        applyMeta(base, name, spec.lore, isDevice = true, drugName = null, method = ConsumeMethodKey.BULIK)
        // Устанавливаем CustomModelData 1010 для пустого булика
        val meta = base.itemMeta
        if (meta != null) {
            meta.setCustomModelData(1010)
            base.itemMeta = meta
        }
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.BULIK, drugId = null, state = ConsumeItemState.EMPTY)
    }

    fun buildBulikFilled(
        sub: DrugSubstanceConfig,
        quality: me.manulcraft.manuldrugs.v2.crops.Quality? = null,
        purity: Double? = null
    ): ItemStack {
        // По ТЗ: булик с сигой, но не заваривается - POTION 9999
        val base = ItemStack(Material.POTION, 1)
        val spec = cfg.methods[ConsumeMethodKey.BULIK] ?: MethodSpec()
        val drugNameGenitive = sub.nameGenitive ?: sub.displayName
        val name = (spec.displayNameFilled ?: "Булик с {drug}").replace("{drug}", drugNameGenitive)
        val lore = spec.lore.map { it.replace("{drug}", drugNameGenitive) }
        applyMeta(base, name, lore, isDevice = true, drugName = sub.displayName, method = ConsumeMethodKey.BULIK, quality = quality)
        
        // Сохраняем качество и чистоту в PDC и добавляем их в лор
        val meta = base.itemMeta ?: return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.BULIK, drugId = sub.key.key, state = ConsumeItemState.FILLED)
        
        val pdc = meta.persistentDataContainer
        val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
        val purityKey = org.bukkit.NamespacedKey(plugin, "purity")
        
        if (quality != null) {
            pdc.set(qualityKey, org.bukkit.persistence.PersistentDataType.STRING, quality.name)
        }
        if (purity != null) {
            pdc.set(purityKey, org.bukkit.persistence.PersistentDataType.DOUBLE, purity)
        }
        
        // Обновляем лор: добавляем чистоту, если она есть (качество уже добавлено через applyMeta)
        val currentLore = meta.lore ?: mutableListOf()
        val updatedLore = currentLore.toMutableList()
        
        // Добавляем чистоту с цветом &b, если она есть
        if (purity != null) {
            // Проверяем, не добавлена ли уже чистота
            val purityIndex = updatedLore.indexOfFirst { it.contains("Чистота") }
            if (purityIndex < 0) {
                updatedLore.add("&7Чистота: &b${String.format("%.1f", purity)}%")
            }
        }
        
        meta.lore = updatedLore.map { "§r" + Color.cc(it) }
        
        // Устанавливаем CustomModelData 9999 для заполненного булика (не заваривается)
        meta.setCustomModelData(9999)
        base.itemMeta = meta
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.BULIK, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }
    
    fun buildBulikBrewing(sub: DrugSubstanceConfig): ItemStack {
        // По ТЗ: булик когда заваривается - POTION 1011
        val base = ItemStack(Material.POTION, 1)
        val spec = cfg.methods[ConsumeMethodKey.BULIK] ?: MethodSpec()
        val drugNameGenitive = sub.nameGenitive ?: sub.displayName
        val name = (spec.displayNameFilled ?: "Булик с {drug}").replace("{drug}", drugNameGenitive)
        val lore = spec.lore.map { it.replace("{drug}", drugNameGenitive) }
        applyMeta(base, name, lore, isDevice = true, drugName = sub.displayName, method = ConsumeMethodKey.BULIK)
        // Устанавливаем CustomModelData 1011 для заваривающегося булика
        val meta = base.itemMeta
        if (meta != null) {
            meta.setCustomModelData(1011)
            base.itemMeta = meta
        }
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.BULIK, drugId = sub.key.key, state = ConsumeItemState.BREWING)
    }

    fun buildSyringeEmpty(): ItemStack {
        val base = items.build(cfg.itemIds.emptySyringeItemId, 1) ?: ItemStack(Material.IRON_NUGGET, 1)
        val spec = cfg.methods[ConsumeMethodKey.SYRINGE] ?: MethodSpec()
        val name = spec.displayNameEmpty ?: "Пустой шприц"
        applyMeta(base, name, spec.lore, isDevice = true, drugName = null, method = ConsumeMethodKey.SYRINGE)
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.SYRINGE, drugId = null, state = ConsumeItemState.EMPTY)
    }

    fun buildSyringeFilled(
        sub: DrugSubstanceConfig,
        quality: me.manulcraft.manuldrugs.v2.crops.Quality? = null,
        purity: Double? = null
    ): ItemStack {
        val base = items.build(cfg.itemIds.emptySyringeItemId, 1) ?: ItemStack(Material.IRON_NUGGET, 1)
        val meta = base.itemMeta ?: return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.SYRINGE, drugId = sub.key.key, state = ConsumeItemState.FILLED)
        
        // Используем фиксированное название "Шприц с Героином"
        val name = "Шприц с Героином"
        meta.setDisplayName("§r" + Color.cc("&b$name"))
        
        // Создаем новый лор только с "Устройство", качеством и чистотой
        val lore = mutableListOf<String>()
        lore.add("&7Устройство")
        
        // Добавляем качество с цветом
        if (quality != null) {
            val qualityDisplay = when (quality) {
                me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> "${org.bukkit.ChatColor.RED}Низкое"
                me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> "${org.bukkit.ChatColor.YELLOW}Стандартное"
                me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> "${org.bukkit.ChatColor.GREEN}Высокое"
                me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> Color.cc("&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е")
            }
            lore.add("&7Качество: $qualityDisplay")
        }
        
        // Добавляем чистоту с цветом &b
        if (purity != null) {
            lore.add("&7Чистота: &b${String.format("%.1f", purity)}%")
        }
        
        meta.lore = lore.map { "§r" + Color.cc(it) }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ADDITIONAL_TOOLTIP)
        
        // Сохраняем качество и чистоту в PDC
        val pdc = meta.persistentDataContainer
        val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
        val purityKey = org.bukkit.NamespacedKey(plugin, "purity")
        
        if (quality != null) {
            pdc.set(qualityKey, org.bukkit.persistence.PersistentDataType.STRING, quality.name)
        }
        if (purity != null) {
            pdc.set(purityKey, org.bukkit.persistence.PersistentDataType.DOUBLE, purity)
        }
        
        base.itemMeta = meta
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.SYRINGE, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }

    fun buildHashishLump(sub: DrugSubstanceConfig, amount: Int): ItemStack {
        val base = items.build(cfg.itemIds.hashishLumpBaseItemId, amount.coerceAtLeast(1)) ?: ItemStack(Material.BROWN_DYE, amount.coerceAtLeast(1))
        // Optional: keep current name/lore from items.yml; identification is PDC.
        return withConsumeTags(base, type = "ingredient", method = null, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }

    fun buildCigaretteWithDrug(sub: DrugSubstanceConfig): ItemStack {
        val base = items.build(cfg.itemIds.cigaretteBaseItemId, 1) ?: ItemStack(Material.STICK, 1)
        applyMeta(base, "Сигарета с {drug}".replace("{drug}", sub.displayName), listOf())
        return withConsumeTags(base, type = "ingredient", method = ConsumeMethodKey.BULIK, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }

    fun buildCigaretteFilled(
        sub: DrugSubstanceConfig,
        quality: me.manulcraft.manuldrugs.v2.crops.Quality? = null
    ): ItemStack {
        val spec = cfg.methods[ConsumeMethodKey.CIGARETTE] ?: MethodSpec()
        val drugNameGenitive = sub.nameGenitive ?: sub.displayName
        val name = (spec.displayName ?: "Сигарета с {drug}").replace("{drug}", drugNameGenitive)
        val lore = spec.lore.map { it.replace("{drug}", drugNameGenitive) }
        val base = ItemStack(Material.TORCH, 1)
        applyMeta(base, name, lore, isDevice = true, drugName = sub.displayName, method = ConsumeMethodKey.CIGARETTE, quality = quality)
        
        // Сохраняем качество в PDC
        val meta = base.itemMeta ?: return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.CIGARETTE, drugId = sub.key.key, state = ConsumeItemState.FILLED)
        if (quality != null) {
            val pdc = meta.persistentDataContainer
            val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
            pdc.set(qualityKey, org.bukkit.persistence.PersistentDataType.STRING, quality.name)
        }
        
        // Устанавливаем CustomModelData для сигареты в руках (не горит)
        if (spec.cigaretteCmdInHand != null) {
            meta.setCustomModelData(spec.cigaretteCmdInHand)
        }
        base.itemMeta = meta
        
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.CIGARETTE, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }

    fun buildCigarilloFilled(sub: DrugSubstanceConfig): ItemStack {
        val spec = cfg.methods[ConsumeMethodKey.CIGARILLO] ?: MethodSpec()
        val drugNameGenitive = sub.nameGenitive ?: sub.displayName
        val name = (spec.displayName ?: "Сигарила с {drug}").replace("{drug}", drugNameGenitive)
        val lore = spec.lore.map { it.replace("{drug}", drugNameGenitive) }
        val base = items.build("cigarillo", 1) ?: ItemStack(Material.STICK, 1)
        applyMeta(base, name, lore, isDevice = true, drugName = sub.displayName, method = ConsumeMethodKey.CIGARILLO)
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.CIGARILLO, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }

    fun buildCigarFilled(sub: DrugSubstanceConfig): ItemStack {
        val spec = cfg.methods[ConsumeMethodKey.CIGAR] ?: MethodSpec()
        val drugNameGenitive = sub.nameGenitive ?: sub.displayName
        val name = (spec.displayName ?: "Кубинская сигара с {drug}").replace("{drug}", drugNameGenitive)
        val lore = spec.lore.map { it.replace("{drug}", drugNameGenitive) }
        val base = items.build("cigar", 1) ?: ItemStack(Material.STICK, 1)
        applyMeta(base, name, lore, isDevice = true, drugName = sub.displayName, method = ConsumeMethodKey.CIGAR)
        return withConsumeTags(base, type = "method_item", method = ConsumeMethodKey.CIGAR, drugId = sub.key.key, state = ConsumeItemState.FILLED)
    }
}


