package me.manulcraft.manuldrugs.v2.cartel

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Менеджер для управления ценами магазина картеля
 */
class CartelShopConfigManager(
    private val plugin: ManulDrugsPlugin
) {
    private val cartelFile: File
    private val lock = ReentrantReadWriteLock()
    
    init {
        plugin.dataFolder.mkdirs()
        cartelFile = plugin.dataFolder.resolve("cartel.yml")
        initializeDefaults()
    }
    
    /**
     * Инициализирует значения по умолчанию, если их нет в конфиге
     */
    private fun initializeDefaults() {
        lock.write {
            val yaml = if (cartelFile.exists()) {
                YamlConfiguration.loadConfiguration(cartelFile)
            } else {
                YamlConfiguration()
            }
            
            var needsSave = false
            
            // Инициализируем цены лицензий
            if (!yaml.contains("licensePrice")) {
                yaml.set("licensePrice", 100.0)
                needsSave = true
            }
            if (!yaml.contains("licenseRenewalPrice")) {
                yaml.set("licenseRenewalPrice", 10.0)
                needsSave = true
            }
            
            // Инициализируем секцию workbench (механизмы)
            if (!yaml.isConfigurationSection("workbench")) {
                yaml.createSection("workbench")
                needsSave = true
                
                // Добавляем механизмы с ценами по умолчанию
                val defaultMachines = mapOf(
                    "drug_cauldron" to 10000,
                    "lab_furnace" to 10000,
                    "laboratory" to 10000,
                    "crystal_synthesizer" to 10000,
                    "dryer" to 10000,
                    "mixing_station" to 10000,
                    "brick_press" to 10000,
                    "growbox" to 10000,
                    "hazmat_helmet" to 250,
                    "hazmat_chestplate" to 250,
                    "hazmat_leggings" to 250,
                    "hazmat_boots" to 250
                )
                
                val workbenchSection = yaml.getConfigurationSection("workbench")!!
                for ((machineId, price) in defaultMachines) {
                    if (!workbenchSection.contains(machineId)) {
                        workbenchSection.set(machineId, price)
                    }
                }
            }
            
            // Инициализируем секцию ingredients (ингредиенты)
            if (!yaml.isConfigurationSection("ingredients")) {
                yaml.createSection("ingredients")
                needsSave = true
                
                // Добавляем ингредиенты с ценами по умолчанию
                val defaultIngredients = mapOf(
                    "gas_canister" to 30,
                    "phosphor" to 20,
                    "acid" to 20,
                    "acetone" to 20,
                    "lumin_powder" to 30,
                    "phenethylamine" to 30,
                    "potassium_iodide" to 40,
                    "six_apa" to 30,
                    "ephedrine" to 30,
                    "salicylic_acid" to 40,
                    "cephalosporin" to 30,
                    "dextromethorphan" to 30,
                    "pseudoephedrine" to 40,
                    "isopropyl_alcohol" to 40,
                    "gaba_acid" to 30,
                    "fertilizer" to 100,
                    "growth_accelerator" to 100,
                    "chemical_fertilizer" to 100
                )
                
                val ingredientsSection = yaml.getConfigurationSection("ingredients")!!
                for ((itemId, price) in defaultIngredients) {
                    if (!ingredientsSection.contains(itemId)) {
                        ingredientsSection.set(itemId, price)
                    }
                }
            }
            
            // Инициализируем секцию seeds, если её нет (из ресурсов)
            if (!yaml.isConfigurationSection("seeds")) {
                try {
                    val resourceStream = plugin.getResource("cartel.yml")
                    if (resourceStream != null) {
                        val defaultConfig = YamlConfiguration.loadConfiguration(
                            java.io.InputStreamReader(resourceStream, java.nio.charset.StandardCharsets.UTF_8)
                        )
                        val defaultSeeds = defaultConfig.getConfigurationSection("seeds")
                        if (defaultSeeds != null) {
                            yaml.set("seeds", defaultSeeds)
                            needsSave = true
                        }
                    }
                } catch (e: Exception) {
                    plugin.logger.warning("Ошибка при инициализации seeds из ресурсов: ${e.message}")
                }
            }
            
            if (needsSave) {
                try {
                    yaml.save(cartelFile)
                    plugin.logger.info("Инициализированы секции конфигурации магазина картеля")
                } catch (e: Exception) {
                    plugin.logger.severe("Ошибка при сохранении cartel.yml: ${e.message}")
                    e.printStackTrace()
                }
            }
        }
    }
    
    /**
     * Получает цену механизма
     */
    fun getWorkbenchPrice(machineId: String): Int {
        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val workbenchSection = yaml.getConfigurationSection("workbench") ?: return 10000
            workbenchSection.getInt(machineId, 10000)
        }
    }
    
    /**
     * Получает цену ингредиента
     */
    fun getIngredientPrice(itemId: String): Int {
        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val ingredientsSection = yaml.getConfigurationSection("ingredients") ?: return 30
            ingredientsSection.getInt(itemId, 30)
        }
    }
    
    /**
     * Получает цену семени
     */
    fun getSeedPrice(seedId: String): Int {
        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val seedsSection = yaml.getConfigurationSection("seeds") ?: return 10
            val seedSection = seedsSection.getConfigurationSection(seedId) ?: return 10
            seedSection.getInt("price", 10)
        }
    }
    
    /**
     * Устанавливает цену механизма
     */
    fun setWorkbenchPrice(machineId: String, price: Int): Boolean {
        return lock.write {
            try {
                val yaml = YamlConfiguration.loadConfiguration(cartelFile)
                val workbenchSection = yaml.getConfigurationSection("workbench") ?: yaml.createSection("workbench")
                workbenchSection.set(machineId, price)
                yaml.save(cartelFile)
                true
            } catch (e: Exception) {
                plugin.logger.severe("Ошибка при установке цены механизма $machineId: ${e.message}")
                e.printStackTrace()
                false
            }
        }
    }
    
    /**
     * Устанавливает цену ингредиента
     */
    fun setIngredientPrice(itemId: String, price: Int): Boolean {
        return lock.write {
            try {
                val yaml = YamlConfiguration.loadConfiguration(cartelFile)
                val ingredientsSection = yaml.getConfigurationSection("ingredients") ?: yaml.createSection("ingredients")
                ingredientsSection.set(itemId, price)
                yaml.save(cartelFile)
                true
            } catch (e: Exception) {
                plugin.logger.severe("Ошибка при установке цены ингредиента $itemId: ${e.message}")
                e.printStackTrace()
                false
            }
        }
    }
    
    /**
     * Устанавливает цену семени
     */
    fun setSeedPrice(seedId: String, price: Int): Boolean {
        return lock.write {
            try {
                val yaml = YamlConfiguration.loadConfiguration(cartelFile)
                val seedsSection = yaml.getConfigurationSection("seeds") ?: yaml.createSection("seeds")
                val seedSection = seedsSection.getConfigurationSection(seedId) ?: seedsSection.createSection(seedId)
                seedSection.set("price", price)
                yaml.save(cartelFile)
                true
            } catch (e: Exception) {
                plugin.logger.severe("Ошибка при установке цены семени $seedId: ${e.message}")
                e.printStackTrace()
                false
            }
        }
    }
    
    /**
     * Получает все цены механизмов
     */
    fun getAllWorkbenchPrices(): Map<String, Int> {
        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val workbenchSection = yaml.getConfigurationSection("workbench") ?: return emptyMap()
            workbenchSection.getKeys(false).associateWith { workbenchSection.getInt(it, 10000) }
        }
    }
    
    /**
     * Получает все цены ингредиентов
     */
    fun getAllIngredientPrices(): Map<String, Int> {
        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val ingredientsSection = yaml.getConfigurationSection("ingredients") ?: return emptyMap()
            ingredientsSection.getKeys(false).associateWith { ingredientsSection.getInt(it, 30) }
        }
    }
    
    /**
     * Получает все цены семян
     */
    fun getAllSeedPrices(): Map<String, Int> {
        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val seedsSection = yaml.getConfigurationSection("seeds") ?: return emptyMap()
            seedsSection.getKeys(false).associateWith { seedId ->
                val seedSection = seedsSection.getConfigurationSection(seedId) ?: return@associateWith 10
                seedSection.getInt("price", 10)
            }
        }
    }
    
    /**
     * Получает цену покупки лицензии
     */
    fun getLicensePrice(): Double {
        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            yaml.getDouble("licensePrice", 100.0)
        }
    }
    
    /**
     * Получает цену продления лицензии
     */
    fun getLicenseRenewalPrice(): Double {
        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            yaml.getDouble("licenseRenewalPrice", 10.0)
        }
    }
    
    /**
     * Устанавливает цену покупки лицензии
     */
    fun setLicensePrice(price: Double): Boolean {
        return lock.write {
            try {
                val yaml = YamlConfiguration.loadConfiguration(cartelFile)
                yaml.set("licensePrice", price)
                yaml.save(cartelFile)
                true
            } catch (e: Exception) {
                plugin.logger.severe("Ошибка при установке цены покупки лицензии: ${e.message}")
                e.printStackTrace()
                false
            }
        }
    }
    
    /**
     * Устанавливает цену продления лицензии
     */
    fun setLicenseRenewalPrice(price: Double): Boolean {
        return lock.write {
            try {
                val yaml = YamlConfiguration.loadConfiguration(cartelFile)
                yaml.set("licenseRenewalPrice", price)
                yaml.save(cartelFile)
                true
            } catch (e: Exception) {
                plugin.logger.severe("Ошибка при установке цены продления лицензии: ${e.message}")
                e.printStackTrace()
                false
            }
        }
    }
    
    /**
     * Определяет категорию предмета по его ID
     */
    fun getCategory(itemId: String): String? {
        return lock.read {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            
            // Проверяем workbench
            val workbenchSection = yaml.getConfigurationSection("workbench")
            if (workbenchSection?.contains(itemId) == true) {
                return "workbench"
            }
            
            // Проверяем ingredients
            val ingredientsSection = yaml.getConfigurationSection("ingredients")
            if (ingredientsSection?.contains(itemId) == true) {
                return "ingredients"
            }
            
            // Проверяем seeds
            val seedsSection = yaml.getConfigurationSection("seeds")
            if (seedsSection?.contains(itemId) == true) {
                return "seeds"
            }
            
            null
        }
    }
}

