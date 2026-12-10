package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File

/**
 * Конфигурация для меню рангов
 */
class RanksMenuConfig(private val plugin: ManulDrugsPlugin) {
    
    private val ranksFolder = File(plugin.dataFolder, "ranks")
    private val drugConfigs = mutableMapOf<String, DrugConfig>()
    private val rankConfigs = mutableMapOf<String, RankConfig>()
    private val rankTextures = mutableMapOf<String, String>()
    
    init {
        ranksFolder.mkdirs()
        createDefaultConfigs()
        loadConfigs()
    }
    
    fun getTitle(playerName: String, page: Int): String {
        return "Ранги / $playerName [$page/2]"
    }
    
    fun getDrugConfig(drugId: String): DrugConfig? {
        return drugConfigs[drugId.lowercase()]
    }
    
    fun getRankConfig(drugId: String, level: Int): RankConfig? {
        val key = "${drugId.lowercase()}_$level"
        return rankConfigs[key]
    }
    
    fun getRankTexture(drugId: String, level: Int, rankKey: String?): String {
        // Если указан специальный ключ ранга, используем его
        if (rankKey != null) {
            val texture = rankTextures[rankKey.lowercase()]
            if (texture != null) return texture
        }
        
        // Иначе используем стандартные текстуры
        val key = "${drugId.lowercase()}_$level"
        return rankTextures[key] ?: getDefaultRankTexture(level)
    }
    
    private fun getDefaultRankTexture(level: Int): String {
        return when (level) {
            0 -> "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0="
            1 -> "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNGI0ZTI1MzRiNTMwM2QzYmQwYjMwMDBiMWViMWJlYzEwYjllNmVlZjgxMmMwN2I2NTUzZTMyNWI4NzMyMzRjMCJ9fX0="
            2 -> "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNDFhYjczM2JkNDUwODg1MzVjNWY2NDdiMmMyY2M5NDllMGZmMzMzODFkYzk3NDJiY2FmOTQ1MjEzZGZlNDFiNCJ9fX0="
            3 -> "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYzBlY2NlNTE1ODliYjdlYjNiNTFhNzM5ZjkzYWM5ODFlZTUyOGY1ODg4NDllOTMxM2EwNDVmY2ZiYmQ5NDVjOCJ9fX0="
            else -> "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0="
        }
    }
    
    private fun loadConfigs() {
        // Загружаем конфигурации наркотиков
        val drugsFile = File(ranksFolder, "drugs.yml")
        if (drugsFile.exists()) {
            val config = YamlConfiguration.loadConfiguration(drugsFile)
            for (drugId in config.getKeys(false)) {
                val section = config.getConfigurationSection(drugId) ?: continue
                drugConfigs[drugId.lowercase()] = DrugConfig(
                    name = section.getString("name") ?: "",
                    lore = section.getStringList("lore")
                )
            }
        }
        
        // Загружаем конфигурации рангов
        val ranksFile = File(ranksFolder, "ranks.yml")
        if (ranksFile.exists()) {
            val config = YamlConfiguration.loadConfiguration(ranksFile)
            for (key in config.getKeys(false)) {
                val section = config.getConfigurationSection(key) ?: continue
                rankConfigs[key.lowercase()] = RankConfig(
                    name = section.getString("name") ?: "",
                    lore = section.getStringList("lore"),
                    unlocks = section.getStringList("unlocks")
                )
                
                // Загружаем текстуру, если указана
                val texture = section.getString("texture")
                if (texture != null) {
                    rankTextures[key.lowercase()] = texture
                }
            }
        }
        
        // Загружаем текстуры из отдельного файла
        val texturesFile = File(ranksFolder, "textures.yml")
        if (texturesFile.exists()) {
            val config = YamlConfiguration.loadConfiguration(texturesFile)
            for (key in config.getKeys(false)) {
                val texture = config.getString(key)
                if (texture != null) {
                    rankTextures[key.lowercase()] = texture
                }
            }
        }
    }
    
    private fun createDefaultConfigs() {
        // Создаем файл конфигурации наркотиков (только если не существует)
        val drugsFile = File(ranksFolder, "drugs.yml")
        if (!drugsFile.exists()) {
            val drugsConfig = YamlConfiguration()
            
            drugsConfig.set("marijuana.name", "МАРИХУАНА")
            drugsConfig.set("marijuana.lore", emptyList<String>())
            
            drugsConfig.set("cocaine.name", "КОКАИН + КРЭК")
            drugsConfig.set("cocaine.lore", emptyList<String>())
            
            drugsConfig.set("heroin.name", "ГЕРОИН")
            drugsConfig.set("heroin.lore", emptyList<String>())
            
            drugsConfig.set("amphetamine.name", "АМФЕТАМИН")
            drugsConfig.set("amphetamine.lore", emptyList<String>())
            
            drugsConfig.set("mephedrone.name", "МЕФЕДРОН")
            drugsConfig.set("mephedrone.lore", emptyList<String>())
            
            drugsConfig.set("alpha_pvp.name", "АЛЬФА ПВП")
            drugsConfig.set("alpha_pvp.lore", emptyList<String>())
            
            drugsConfig.set("methamphetamine.name", "МЕТАМФЕТАМИН")
            drugsConfig.set("methamphetamine.lore", emptyList<String>())
            
            drugsConfig.set("mdma.name", "MDMA")
            drugsConfig.set("mdma.lore", emptyList<String>())
            
            try {
                drugsConfig.save(drugsFile)
                plugin.logger.info("Создан файл конфигурации: ${drugsFile.name}")
            } catch (e: Exception) {
                plugin.logger.warning("Не удалось создать файл ${drugsFile.name}: ${e.message}")
            }
        }
        
        // Создаем файл конфигурации рангов (только если не существует)
        val ranksFile = File(ranksFolder, "ranks.yml")
        if (!ranksFile.exists()) {
            val ranksConfig = YamlConfiguration()
            
            // Марихуана
            ranksConfig.set("marijuana_0.name", "Дилетант")
            ranksConfig.set("marijuana_0.unlocks", listOf("Марихуана Афганка", "Качество Низкое (Чистота: 15-50%)"))
            ranksConfig.set("marijuana_0.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0=")
            
            ranksConfig.set("marijuana_1.name", "Ученик")
            ranksConfig.set("marijuana_1.unlocks", listOf("Марихуана OGKUSH", "Качество Стандартное (Чистота: 50-80%)"))
            ranksConfig.set("marijuana_1.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMjlmOGY0MDcxNGVkM2FhYjE2YjA2NjkxMTA3N2E1MjJmNTMzNDRlMDVlOTgzNzAzOWQ4ZDkyNzEwOGM2MGRhYiJ9fX0=")
            
            ranksConfig.set("marijuana_2.name", "Гровер")
            ranksConfig.set("marijuana_2.unlocks", listOf("Марихуана WhiteWidow, Purple Rider", "Качество Высокое (Чистота: 80-90%)"))
            ranksConfig.set("marijuana_2.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYjdhM2VkNmE2MjljNWVjYmRhM2JhMDYxOTE1ZTVkMWZmNTg4ZTVhMmVjZGM5Zjg0YmY3MDg4Yjc4NzI2NWEzNSJ9fX0=")
            
            ranksConfig.set("marijuana_3.name", "Культиватор")
            ranksConfig.set("marijuana_3.unlocks", listOf("Все сорта марихуаны", "Качество Легендарное (Чистота: 90-99.9%)"))
            ranksConfig.set("marijuana_3.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNGUyYzVkODFmODNlNjZkZmUzNTRkZTgzNzYwNjViMmY4Yjc4ZjgyMDdjZmU4Y2ZkMWFiMzIxMjcyM2Y1ZjM4MyJ9fX0=")
            
            // Кокаин
            ranksConfig.set("cocaine_0.name", "Дилетант")
            ranksConfig.set("cocaine_0.unlocks", listOf("Кокаин, Крэк", "Качество Низкое (Чистота: 15-50%)"))
            ranksConfig.set("cocaine_0.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0=")
            
            ranksConfig.set("cocaine_1.name", "Ученик")
            ranksConfig.set("cocaine_1.unlocks", listOf("Кокаин, Крэк", "Качество Стандартное (Чистота: 50-80%)"))
            ranksConfig.set("cocaine_1.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNGI0ZTI1MzRiNTMwM2QzYmQwYjMwMDBiMWViMWJlYzEwYjllNmVlZjgxMmMwN2I2NTUzZTMyNWI4NzMyMzRjMCJ9fX0=")
            
            ranksConfig.set("cocaine_2.name", "Колумбийский варщик")
            ranksConfig.set("cocaine_2.unlocks", listOf("Кокаин, Крэк", "Качество Высокое (Чистота: 80-90%)"))
            ranksConfig.set("cocaine_2.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYzcyMTIwYjlmZTc3ZDc3MGIyNTRiMzljN2JlOWIxY2VjY2VmNmFkZmU3YTVjYzY4OWFiMWZkMjNlM2MifX19")
            
            ranksConfig.set("cocaine_3.name", "Эскобар")
            ranksConfig.set("cocaine_3.unlocks", listOf("Кокаин, Крэк", "Качество Легендарное (Чистота: 90-99.9%)"))
            ranksConfig.set("cocaine_3.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMjc2MTcwMjQ0ZDkyOWM1YjdkOTdmYTI1MDYxZTFmNzg2MzYyMjcyMzcyMzI1MzQzMjk0ODkxMWM4Mzg2N2JhNCJ9fX0=")
            
            // Героин
            ranksConfig.set("heroin_0.name", "Дилетант")
            ranksConfig.set("heroin_0.unlocks", listOf("Героин", "Качество Низкое (Чистота: 15-50%)"))
            ranksConfig.set("heroin_0.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0=")
            
            ranksConfig.set("heroin_1.name", "Ученик")
            ranksConfig.set("heroin_1.unlocks", listOf("Героин", "Качество Стандартное (Чистота: 50-80%)"))
            ranksConfig.set("heroin_1.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNGI0ZTI1MzRiNTMwM2QzYmQwYjMwMDBiMWViMWJlYzEwYjllNmVlZjgxMmMwN2I2NTUzZTMyNWI4NzMyMzRjMCJ9fX0=")
            
            ranksConfig.set("heroin_2.name", "Подпольный варщик")
            ranksConfig.set("heroin_2.unlocks", listOf("Героин", "Качество Высокое (Чистота: 80-90%)"))
            ranksConfig.set("heroin_2.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYjVlZGUyY2Y3NmFmMDhlYWRjMjQzYjk0OTU4Y2QxOGQyODM4MjYwMGY1NzNmMmQ0YmUwZWY0YTgwMDk0NjZjYyJ9fX0=")
            
            ranksConfig.set("heroin_3.name", "Афганский варщик")
            ranksConfig.set("heroin_3.unlocks", listOf("Героин", "Качество Легендарное (Чистота: 90-99.9%)"))
            ranksConfig.set("heroin_3.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvOTIzM2UyY2RhNzA3ZjllYzBjZTUyNTEwYzA2NjMwZWNlYWFlZDQ3YzE5ODQ3YzZkYWQ1NTA5MTJkOGQyY2MzMiJ9fX0=")
            
            // Амфетамин
            ranksConfig.set("amphetamine_0.name", "Дилетант")
            ranksConfig.set("amphetamine_0.unlocks", listOf("Амфетамин", "Качество Низкое (Чистота: 15-50%)"))
            ranksConfig.set("amphetamine_0.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0=")
            
            ranksConfig.set("amphetamine_1.name", "Ученик")
            ranksConfig.set("amphetamine_1.unlocks", listOf("Амфетамин", "Качество Стандартное (Чистота: 50-80%)"))
            ranksConfig.set("amphetamine_1.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNGI0ZTI1MzRiNTMwM2QzYmQwYjMwMDBiMWViMWJlYzEwYjllNmVlZjgxMmMwN2I2NTUzZTMyNWI4NzMyMzRjMCJ9fX0=")
            
            ranksConfig.set("amphetamine_2.name", "Подпольный варщик")
            ranksConfig.set("amphetamine_2.unlocks", listOf("Амфетамин", "Качество Высокое (Чистота: 80-90%)"))
            ranksConfig.set("amphetamine_2.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYjVlZGUyY2Y3NmFmMDhlYWRjMjQzYjk0OTU4Y2QxOGQyODM4MjYwMGY1NzNmMmQ0YmUwZWY0YTgwMDk0NjZjYyJ9fX0=")
            
            ranksConfig.set("amphetamine_3.name", "Шейкер")
            ranksConfig.set("amphetamine_3.unlocks", listOf("Амфетамин", "Качество Легендарное (Чистота: 90-99.9%)"))
            ranksConfig.set("amphetamine_3.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYzBlY2NlNTE1ODliYjdlYjNiNTFhNzM5ZjkzYWM5ODFlZTUyOGY1ODg4NDllOTMxM2EwNDVmY2ZiYmQ5NDVjOCJ9fX0=")
            
            // Мефедрон
            ranksConfig.set("mephedrone_0.name", "Дилетант")
            ranksConfig.set("mephedrone_0.unlocks", listOf("Мефедрон", "Качество Низкое (Чистота: 15-50%)"))
            ranksConfig.set("mephedrone_0.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0=")
            
            ranksConfig.set("mephedrone_1.name", "Ученик")
            ranksConfig.set("mephedrone_1.unlocks", listOf("Мефедрон", "Качество Стандартное (Чистота: 50-80%)"))
            ranksConfig.set("mephedrone_1.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNGI0ZTI1MzRiNTMwM2QzYmQwYjMwMDBiMWViMWJlYzEwYjllNmVlZjgxMmMwN2I2NTUzZTMyNWI4NzMyMzRjMCJ9fX0=")
            
            ranksConfig.set("mephedrone_2.name", "Подпольный варщик")
            ranksConfig.set("mephedrone_2.unlocks", listOf("Мефедрон", "Качество Высокое (Чистота: 80-90%)"))
            ranksConfig.set("mephedrone_2.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNDFhYjczM2JkNDUwODg1MzVjNWY2NDdiMmMyY2M5NDllMGZmMzMzODFkYzk3NDJiY2FmOTQ1MjEzZGZlNDFiNCJ9fX0=")
            
            ranksConfig.set("mephedrone_3.name", "Шейкер")
            ranksConfig.set("mephedrone_3.unlocks", listOf("Мефедрон", "Качество Легендарное (Чистота: 90-99.9%)"))
            ranksConfig.set("mephedrone_3.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYzBlY2NlNTE1ODliYjdlYjNiNTFhNzM5ZjkzYWM5ODFlZTUyOGY1ODg4NDllOTMxM2EwNDVmY2ZiYmQ5NDVjOCJ9fX0=")
            
            // Альфа ПВП
            ranksConfig.set("alpha_pvp_0.name", "Дилетант")
            ranksConfig.set("alpha_pvp_0.unlocks", listOf("Альфа ПВП", "Качество Низкое (Чистота: 15-50%)"))
            ranksConfig.set("alpha_pvp_0.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0=")
            
            ranksConfig.set("alpha_pvp_1.name", "Ученик")
            ranksConfig.set("alpha_pvp_1.unlocks", listOf("Альфа ПВП", "Качество Стандартное (Чистота: 50-80%)"))
            ranksConfig.set("alpha_pvp_1.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNGI0ZTI1MzRiNTMwM2QzYmQwYjMwMDBiMWViMWJlYzEwYjllNmVlZjgxMmMwN2I2NTUzZTMyNWI4NzMyMzRjMCJ9fX0=")
            
            ranksConfig.set("alpha_pvp_2.name", "Подпольный варщик")
            ranksConfig.set("alpha_pvp_2.unlocks", listOf("Альфа ПВП", "Качество Высокое (Чистота: 80-90%)"))
            ranksConfig.set("alpha_pvp_2.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNDFhYjczM2JkNDUwODg1MzVjNWY2NDdiMmMyY2M5NDllMGZmMzMzODFkYzk3NDJiY2FmOTQ1MjEzZGZlNDFiNCJ9fX0=")
            
            ranksConfig.set("alpha_pvp_3.name", "Солевой")
            ranksConfig.set("alpha_pvp_3.unlocks", listOf("Альфа ПВП", "Качество Легендарное (Чистота: 90-99.9%)"))
            ranksConfig.set("alpha_pvp_3.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvOTk3ZjUxMjAzMzhlOWNhNGEzYjNjNDY4ZDkyODFkZDIyMzY2MjllZWU0ODlhN2Q0OThiMTg0N2JiOGFmYmY4YiJ9fX0=")
            
            // Метамфетамин
            ranksConfig.set("methamphetamine_0.name", "Дилетант")
            ranksConfig.set("methamphetamine_0.unlocks", listOf("Метамфетамин", "Качество Низкое (Чистота: 15-50%)"))
            ranksConfig.set("methamphetamine_0.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0=")
            
            ranksConfig.set("methamphetamine_1.name", "Ученик")
            ranksConfig.set("methamphetamine_1.unlocks", listOf("Метамфетамин", "Качество Стандартное (Чистота: 50-80%)"))
            ranksConfig.set("methamphetamine_1.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNGI0ZTI1MzRiNTMwM2QzYmQwYjMwMDBiMWViMWJlYzEwYjllNmVlZjgxMmMwN2I2NTUzZTMyNWI4NzMyMzRjMCJ9fX0=")
            
            ranksConfig.set("methamphetamine_2.name", "Подпольный варщик")
            ranksConfig.set("methamphetamine_2.unlocks", listOf("Метамфетамин", "Качество Высокое (Чистота: 80-90%)"))
            ranksConfig.set("methamphetamine_2.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNDFhYjczM2JkNDUwODg1MzVjNWY2NDdiMmMyY2M5NDllMGZmMzMzODFkYzk3NDJiY2FmOTQ1MjEzZGZlNDFiNCJ9fX0=")
            
            ranksConfig.set("methamphetamine_3.name", "Хайзенберг")
            ranksConfig.set("methamphetamine_3.unlocks", listOf("Метамфетамин", "Синий метамфетамин", "Качество Легендарное (Чистота: 90-99.9%)"))
            ranksConfig.set("methamphetamine_3.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYjk1ZmE5OTlmZGNiNTY4MzZhZmU5MDRiOGVjNThhNmNkY2RkMjI2NWJkOTQ2YzNlMWNjNmY5NjIwZGMwZGEwIn19fQ==")
            
            // MDMA
            ranksConfig.set("mdma_0.name", "Дилетант")
            ranksConfig.set("mdma_0.unlocks", listOf("MDMA", "Качество Низкое (Чистота: 15-50%)"))
            ranksConfig.set("mdma_0.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWIxYWJlNGE0YWNmYzg3OGNiYjg4ZmYxZWI2ZDIzYjZmZWM5NGJmZDkzMjdhYjExYTZkOTI5Y2E2NzdhMGExOSJ9fX0=")
            
            ranksConfig.set("mdma_1.name", "Ученик")
            ranksConfig.set("mdma_1.unlocks", listOf("MDMA", "Качество Стандартное (Чистота: 50-80%)"))
            ranksConfig.set("mdma_1.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNGI0ZTI1MzRiNTMwM2QzYmQwYjMwMDBiMWViMWJlYzEwYjllNmVlZjgxMmMwN2I2NTUzZTMyNWI4NzMyMzRjMCJ9fX0=")
            
            ranksConfig.set("mdma_2.name", "Подпольный варщик")
            ranksConfig.set("mdma_2.unlocks", listOf("MDMA", "Качество Высокое (Чистота: 80-90%)"))
            ranksConfig.set("mdma_2.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNDFhYjczM2JkNDUwODg1MzVjNWY2NDdiMmMyY2M5NDllMGZmMzMzODFkYzk3NDJiY2FmOTQ1MjEzZGZlNDFiNCJ9fX0=")
            
            ranksConfig.set("mdma_3.name", "Дизайнер")
            ranksConfig.set("mdma_3.unlocks", listOf("MDMA", "Качество Легендарное (Чистота: 90-99.9%)"))
            ranksConfig.set("mdma_3.texture", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZGRmNWM4MmMxN2FhZjFmZWM2ZDE4MTA0NzMyZGJmZmM0YWQ1NTFjZWE2Y2I1MWU2ODI5YzY0NjE2ZjU4MGYwZSJ9fX0=")
            
            try {
                ranksConfig.save(ranksFile)
                plugin.logger.info("Создан файл конфигурации: ${ranksFile.name}")
            } catch (e: Exception) {
                plugin.logger.warning("Не удалось создать файл ${ranksFile.name}: ${e.message}")
            }
        }
    }
    
    data class DrugConfig(
        val name: String,
        val lore: List<String>
    )
    
    data class RankConfig(
        val name: String,
        val lore: List<String>,
        val unlocks: List<String>
    )
}

