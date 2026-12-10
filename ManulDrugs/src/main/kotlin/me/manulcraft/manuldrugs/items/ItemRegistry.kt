package me.manulcraft.manuldrugs.items

import me.manulcraft.manuldrugs.util.Color
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.plugin.java.JavaPlugin
import java.io.InputStreamReader

data class ItemDef(
    val id: String,
    val material: Material,
    val cmd: Int?,
    val name: String,
    val lore: List<String>,
    val glow: Boolean = false
)

class ItemRegistry(private val plugin: ManulDrugsPlugin) {
    private val map = mutableMapOf<String, ItemDef>()
    private val keyItemId = NamespacedKey(plugin, "md_item")

    fun reload() {
        map.clear()
        
        // Load from main items.yml (old format)
        val f = plugin.dataFolder.resolve("items.yml")
        // Merge new defaults into existing file (non-destructive for user edits).
        try {
            plugin.getResource("items.yml")?.use { stream ->
                val defaults = YamlConfiguration.loadConfiguration(InputStreamReader(stream, Charsets.UTF_8))
                val current = YamlConfiguration.loadConfiguration(f)
                current.setDefaults(defaults)
                current.options().copyDefaults(true)
                current.save(f)
            }
        } catch (_: Throwable) {
            // ignore; best-effort
        }

        val yml = YamlConfiguration.loadConfiguration(f)
        val sec = yml.getConfigurationSection("items")
        if (sec != null) {
            for (rawId in sec.getKeys(false)) {
                val id = rawId.lowercase()
                val s = sec.getConfigurationSection(rawId) ?: continue
                val mat = Material.matchMaterial(s.getString("material") ?: "") ?: continue
                val cmd = if (s.contains("customModelData")) s.getInt("customModelData") else null
                val name = s.getString("name") ?: rawId
                val lore = s.getStringList("lore")
                val glow = s.getBoolean("glow", false)

                map[id] = ItemDef(id, mat, cmd, name, lore, glow)
            }
        }
        
        // Also load from data/items.yml (new format)
        val dataDir = plugin.dataFolder.resolve("data")
        if (!dataDir.exists()) {
            runCatching { dataDir.mkdirs() }
        }
        val dataItemsFile = dataDir.resolve("items.yml")
        
        // Merge new defaults into existing data/items.yml (non-destructive for user edits).
        try {
            plugin.getResource("data/items.yml")?.use { stream ->
                val defaults = YamlConfiguration.loadConfiguration(InputStreamReader(stream, Charsets.UTF_8))
                val current = YamlConfiguration.loadConfiguration(dataItemsFile)
                current.setDefaults(defaults)
                current.options().copyDefaults(true)
                current.save(dataItemsFile)
            }
        } catch (_: Throwable) {
            // ignore; best-effort
        }
        
        if (dataItemsFile.exists()) {
            try {
                val dataYml = YamlConfiguration.loadConfiguration(dataItemsFile)
                val dataSec = dataYml.getConfigurationSection("items")
                if (dataSec != null) {
                    // Определяем язык из конфига плагина, если доступен
                    val ru = try {
                        val lang = (plugin as? org.bukkit.plugin.java.JavaPlugin)?.config?.getString("language", "ru")
                        lang == "ru"
                    } catch (e: Exception) {
                        java.util.Locale.getDefault().language == "ru"
                    }
                    plugin.logger.info("Загрузка предметов из data/items.yml (язык: ${if (ru) "ru" else "en"})")
                    var loadedCount = 0
                    for (rawId in dataSec.getKeys(false)) {
                        val id = rawId.lowercase()
                        // Перезаписываем предметы из data/items.yml (они имеют приоритет)
                        // Skip if already loaded from main items.yml - УБРАНО, чтобы загружать все предметы
                        
                        val s = dataSec.getConfigurationSection(rawId) ?: continue
                        val mat = Material.matchMaterial(s.getString("material") ?: "") ?: continue
                        
                        // Support both "model-data" and "customModelData"
                        val cmd = when {
                            s.contains("model-data") -> s.getInt("model-data")
                            s.contains("customModelData") -> s.getInt("customModelData")
                            else -> null
                        }
                        
                        // Support new format with display.en/display.ru
                        val name = when {
                            s.contains("display") -> {
                                val displaySec = s.getConfigurationSection("display")
                                if (ru && displaySec?.contains("ru") == true) {
                                    displaySec.getString("ru") ?: displaySec.getString("en") ?: rawId
                                } else {
                                    displaySec?.getString("en") ?: rawId
                                }
                            }
                            s.contains("name") -> s.getString("name") ?: rawId
                            else -> rawId
                        }
                        
                        // Support both "lore" (list) and legacy format
                        val lore = if (s.contains("lore")) {
                            s.getStringList("lore")
                        } else {
                            emptyList()
                        }
                        
                        val glow = s.getBoolean("glow", false)

                        val wasAlreadyLoaded = map.containsKey(id)
                        map[id] = ItemDef(id, mat, cmd, name, lore, glow)
                        loadedCount++
                        if (wasAlreadyLoaded) {
                            plugin.logger.info("Предмет $id перезаписан из data/items.yml (был загружен из items.yml)")
                        }
                    }
                    plugin.logger.info("Загружено $loadedCount предметов из data/items.yml (всего в файле: ${dataSec.getKeys(false).size})")
                } else {
                    plugin.logger.warning("Секция 'items' не найдена в data/items.yml")
                }
            } catch (e: Throwable) {
                plugin.logger.warning("Failed to load items from data/items.yml: ${e.message}")
                e.printStackTrace()
            }
        } else {
            plugin.logger.warning("Файл data/items.yml не найден: ${dataItemsFile.absolutePath}")
        }
    }

    fun size(): Int = map.size
    fun ids(): List<String> = map.keys.sorted()
    fun all(): List<ItemDef> = map.values.toList()

    fun build(id: String, amount: Int = 1): ItemStack? {
        return build(id, amount, null)
    }
    
    fun build(id: String, amount: Int = 1, player: Player? = null): ItemStack? {
        val def = map[id.lowercase()] ?: return null
        val it = ItemStack(def.material, amount.coerceAtLeast(1))
        val meta = it.itemMeta ?: return it

        // Make sure lore is NOT italic and not "vanilla purple style".
        // We keep legacy colors (& -> §) and forcibly reset formatting with §r.
        fun normalize(raw: String, defaultColor: String): String {
            var processed = raw
            
            // Заменяем простые плейсхолдеры
            processed = processed.replace("{amount}", amount.toString())
            
            // Заменяем плейсхолдеры через PlaceholderAPI, если доступен и есть игрок
            if (player != null) {
                processed = replacePlaceholders(processed, player, id)
            }
            
            val hasColor = processed.contains('&') || processed.contains('§')
            val colored = Color.cc(if (hasColor) processed else (defaultColor + processed))
            return "§r$colored"
        }
        meta.setDisplayName(normalize(def.name, "&b"))
        meta.lore = def.lore.map { normalize(it, "&7") }
        def.cmd?.let { meta.setCustomModelData(it) }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ADDITIONAL_TOOLTIP)
        if (def.glow) {
            it.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.UNBREAKING, 1)
        }
        meta.persistentDataContainer.set(keyItemId, PersistentDataType.STRING, def.id)
        it.itemMeta = meta
        
        // После создания предмета, если в PDC есть quality/purity, обновляем лор
        return updateLoreWithQualityAndPurity(it)
    }
    
    /**
     * Обновляет лор предмета, заменяя плейсхолдеры {quality} и {purity} на значения из PDC
     * Может быть вызван после установки quality/purity в ItemStack
     */
    fun updateLoreWithQualityAndPurity(item: ItemStack?): ItemStack? {
        if (item == null) return null
        val meta = item.itemMeta ?: return item
        val pdc = meta.persistentDataContainer
        
        // Читаем quality и purity из PDC
        val qualityKey = NamespacedKey(plugin, "quality")
        val purityKey = NamespacedKey(plugin, "purity")
        val qualityStr = pdc.get(qualityKey, PersistentDataType.STRING)
        val purityValue = pdc.get(purityKey, PersistentDataType.DOUBLE)
        
        // Если нет quality и purity, возвращаем предмет как есть
        // (это нормально для предметов, которые не должны иметь качества/чистоты)
        if (qualityStr == null && purityValue == null) {
            return item
        }
        
        // Получаем текущий лор
        val currentLore = meta.lore ?: mutableListOf()
        val updatedLore = currentLore.map { line ->
            var updated = line
            
            // Удаляем цветовые коды для проверки плейсхолдеров
            val lineWithoutColor = updated.replace(Regex("§[0-9a-fk-or]"), "")
            
            // Заменяем {quality} - используем replace с ignoreCase
            if (qualityStr != null && lineWithoutColor.contains("{quality}", ignoreCase = true)) {
                val qualityDisplay = getQualityDisplayName(qualityStr)
                // Заменяем с учетом того, что может быть с цветовыми кодами
                updated = updated.replace(Regex("\\{quality\\}", RegexOption.IGNORE_CASE), qualityDisplay)
            } else if (qualityStr != null && lineWithoutColor.contains("Качество", ignoreCase = true)) {
                // Если плейсхолдера нет, но есть строка "Качество: ...", заменяем значение качества
                val qualityDisplay = getQualityDisplayName(qualityStr)
                // Простой подход: находим "Качество:" и заменяем всё после ":" до конца строки
                val qualityPattern = Regex("(.*?Качество\\s*:?\\s*)(.*)", RegexOption.IGNORE_CASE)
                val match = qualityPattern.find(updated)
                if (match != null) {
                    val prefix = match.groupValues[1] // "Качество: " с цветовыми кодами
                    // Заменяем всё после "Качество:" на новое значение качества
                    updated = prefix + qualityDisplay
                }
            }
            
            // Заменяем {purity} - используем replace с ignoreCase
            if (purityValue != null && lineWithoutColor.contains("{purity}", ignoreCase = true)) {
                val purityDisplay = "§b${String.format("%.1f", purityValue)}"
                // Заменяем с учетом того, что может быть с цветовыми кодами
                updated = updated.replace(Regex("\\{purity\\}", RegexOption.IGNORE_CASE), purityDisplay)
            }
            
            updated
        }
        
        meta.lore = updatedLore
        item.itemMeta = meta
        return item
    }
    
    /**
     * Получает отображаемое имя качества с цветовой подсветкой
     */
    private fun getQualityDisplayName(qualityStr: String): String {
        // Градиент для легендарного качества
        val LEGENDARY_GRADIENT = "&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е"
        
        return when (qualityStr) {
            "LQ" -> {
                // Низкое качество - красный цвет
                "${org.bukkit.ChatColor.RED}Низкое"
            }
            "MQ" -> {
                // Стандартное качество - желтый цвет
                "${org.bukkit.ChatColor.YELLOW}Стандартное"
            }
            "HQ" -> {
                // Высокое качество - зеленый цвет
                "${org.bukkit.ChatColor.GREEN}Высокое"
            }
            "LEGENDARY" -> {
                // Легендарное качество - градиент
                Color.cc(LEGENDARY_GRADIENT)
            }
            else -> qualityStr
        }
    }
    
    /**
     * Заменяет плейсхолдеры в строке через PlaceholderAPI (если доступен) или простые плейсхолдеры
     */
    private fun replacePlaceholders(text: String, player: Player?, itemId: String): String {
        var result = text
        
        // Простые плейсхолдеры
        if (player != null) {
            result = result.replace("{player}", player.name)
            
            // Плейсхолдеры зависимости и толерантности
            if (result.contains("{tol_") || result.contains("{dep_")) {
                val substance = plugin.substanceIndexV2.byItemId(itemId)
                if (substance != null) {
                    val st = plugin.drugsV2.loadState(player.uniqueId)
                    val gs = st.groups[substance.group]
                    val tolValue = gs?.tolerance ?: 0
                    val depValue = gs?.dependency ?: 0
                    
                    result = result.replace("{tol_value}", tolValue.toString())
                        .replace("{dep_value}", depValue.toString())
                        .replace("{tol_bar}", Color.buildBar(tolValue, 10, "&e"))
                        .replace("{dep_bar}", Color.buildBar(depValue, 10, "&c"))
                }
            }
        }
        
        // Плейсхолдеры для качества и чистоты (будут заменяться из PDC предмета, если доступны)
        // Эти плейсхолдеры можно использовать в конфиге, но они будут заменяться только если предмет имеет эти данные
        
        // PlaceholderAPI плейсхолдеры (формат %placeholder%)
        if (player != null) {
            try {
                val placeholderApi = Bukkit.getPluginManager().getPlugin("PlaceholderAPI")
                if (placeholderApi != null && placeholderApi.isEnabled) {
                    // Используем рефлексию для вызова PlaceholderAPI.setPlaceholders
                    val papiClass = Class.forName("me.clip.placeholderapi.PlaceholderAPI")
                    val setPlaceholdersMethod = papiClass.getMethod("setPlaceholders", Player::class.java, String::class.java)
                    result = setPlaceholdersMethod.invoke(null, player, result) as String
                }
            } catch (e: Exception) {
                // PlaceholderAPI недоступен или произошла ошибка - игнорируем
            }
        }
        
        return result
    }

    fun readId(stack: ItemStack?): String? {
        val meta = stack?.itemMeta ?: return null
        return meta.persistentDataContainer.get(keyItemId, PersistentDataType.STRING)
    }
}
