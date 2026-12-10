package me.manulcraft.manuldrugs.v2.cartel

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.v2.model.DrugsConfig
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Bukkit
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import java.io.File
import java.util.UUID
import kotlin.random.Random
import kotlin.math.max
import me.manulcraft.manuldrugs.v2.cartel.CartelDialogs

/**
 * Менеджер картеля - управляет всей логикой картеля
 */
class CartelManager(
    private val plugin: ManulDrugsPlugin,
    val repository: CartelRepository,
    private val drugsConfig: DrugsConfig
) {
    val economy = CartelEconomy(plugin)
    val shopConfig = CartelShopConfigManager(plugin)
    private val formulaParser = ExperienceFormulaParser()
    private var experienceConfig: YamlConfiguration? = null
    
    init {
        loadExperienceConfig()
    }
    
    private fun loadExperienceConfig() {
        val configFile = File(plugin.dataFolder, "data/rank_experience.yml")
        if (!configFile.exists()) {
            plugin.saveResource("data/rank_experience.yml", false)
        }
        val file = File(plugin.dataFolder, "data/rank_experience.yml")
        if (file.exists()) {
            experienceConfig = YamlConfiguration.loadConfiguration(file)
            plugin.logger.info("Loaded rank_experience.yml configuration")
        } else {
            plugin.logger.warning("rank_experience.yml not found, using default formulas")
        }
    }
    
    fun reloadExperienceConfig() {
        loadExperienceConfig()
    }
    // Маппинг лекарств для картеля (ID лекарства -> множитель оплаты)
    private val drugPaymentMultipliers = mapOf(
        "cocaine" to 1.7,
        "crack" to 1.0,
        "heroin" to 1.9,
        "amphetamine" to 1.5,
        "mephedrone" to 1.3,
        "alpha_pvp" to 1.8,
        "methamphetamine" to 2.0,
        "mdma" to 1.7
    )

    // Маппинг уровней лицензии к количеству заказа
    private val orderAmountByLevel = mapOf(
        0 to (32..128),   // Дилетант
        1 to (64..256),   // Ученик
        2 to (128..384),  // Варщик
        3 to (256..512)   // Мастер
    )
    
    // Хранилище текущих состояний диалогов для игроков
    private val playerDialogStates = mutableMapOf<UUID, CartelDialogs.DialogState>()
    
    // Экземпляр диалогов для переиспользования
    private val dialogs = CartelDialogs(this, plugin)

    /**
     * Нормализует уровни игрока: ограничивает их диапазоном 0-3
     */
    private fun normalizeLevels(data: CartelPlayerData): CartelPlayerData {
        var normalizedData = data
        
        // Нормализуем growerLevel (0-3)
        val normalizedGrowerLevel = data.growerLevel.coerceIn(0, 3)
        
        // Нормализуем уровни в лицензиях (0-3)
        val normalizedLicenses = data.licenses.map { license ->
            license.copy(level = license.level.coerceIn(0, 3))
        }.toMutableList()
        
        // Нормализуем rank.level (0-3)
        val normalizedRank = data.rank.copy(level = data.rank.level.coerceIn(0, 3))
        
        // Если были изменения, обновляем данные
        if (normalizedGrowerLevel != data.growerLevel || 
            normalizedLicenses != data.licenses || 
            normalizedRank.level != data.rank.level) {
            normalizedData = data.copy(
                growerLevel = normalizedGrowerLevel,
                licenses = normalizedLicenses,
                rank = normalizedRank
            )
        }
        
        return normalizedData
    }

    fun getPlayerData(uuid: UUID): CartelPlayerData {
        val data = repository.loadPlayerData(uuid)
        val normalizedData = normalizeLevels(data)
        
        // Если данные были изменены, сохраняем нормализованные данные
        if (normalizedData != data) {
            repository.savePlayerData(normalizedData)
        }
        
        return normalizedData
    }

    fun savePlayerData(data: CartelPlayerData) {
        repository.savePlayerData(data)
    }
    
    /**
     * Сохраняет данные всех игроков
     * Используется при выключении сервера для гарантии сохранения всех изменений
     */
    fun saveAll() {
        // Сохраняем данные всех игроков, которые есть в файле
        val allUuids = repository.getAllPlayerUuids().toMutableSet()
        
        // Также добавляем всех онлайн игроков, чтобы сохранить их данные
        Bukkit.getOnlinePlayers().forEach { player ->
            allUuids.add(player.uniqueId)
        }
        
        // Сохраняем данные всех игроков
        for (uuid in allUuids) {
            val data = getPlayerData(uuid)
            savePlayerData(data)
        }
    }

    /**
     * Покупка лицензии на лекарство
     */
    fun purchaseLicense(player: Player, drugId: String): Boolean {
        var data = getPlayerData(player.uniqueId)
        
        // Проверяем, есть ли уже лицензия на этот лекарство
        if (data.licenses.any { it.drugId == drugId }) {
            return false
        }

        // Получаем цену лицензии из конфига (в реальном времени)
        val licensePrice = shopConfig.getLicensePrice()
        
        if (!economy.isEnabled()) {
            plugin.logger.warning("Экономика не доступна. Лицензия выдана без оплаты.")
        } else {
            // Снимаем деньги (команда /money take сама проверит баланс)
            if (!economy.withdrawPlayer(player, licensePrice)) {
                return false
            }
        }
        
        val license = CartelLicense(drugId = drugId, level = 0, experience = 0.0) // Новый варщик начинает с уровня 0 (Дилетант)
        data = data.copy(licenses = (data.licenses + license).toMutableList())
        savePlayerData(data)
        
        return true
    }

    /**
     * Получить доступные лицензии для заказов (только активные, не просроченные)
     */
    fun getAvailableLicensesForOrders(uuid: UUID): List<CartelLicense> {
        val data = getPlayerData(uuid)
        val now = System.currentTimeMillis()
        return data.licenses.filter { 
            drugPaymentMultipliers.containsKey(it.drugId) && it.nextPaymentDue > now
        }
    }
    
    /**
     * Проверить, просрочена ли лицензия
     */
    fun isLicenseExpired(license: CartelLicense): Boolean {
        return System.currentTimeMillis() > license.nextPaymentDue
    }
    
    /**
     * Проверить, есть ли у игрока активная лицензия на лекарство
     */
    fun hasLicense(uuid: UUID, drugId: String): Boolean {
        val data = getPlayerData(uuid)
        val now = System.currentTimeMillis()
        return data.licenses.any { 
            it.drugId.equals(drugId, ignoreCase = true) && it.nextPaymentDue > now
        }
    }
    
    /**
     * Получить drug ID из crop ID
     * Афганка (afganka) не требует лицензии, поэтому не маппится
     */
    fun getDrugIdFromCropId(cropId: String): String? {
        val cropIdLower = cropId.lowercase()
        
        // Афганка не требует лицензии
        if (cropIdLower == "afganka") {
            return null
        }
        
        // Маппинг crop ID -> drug ID
        val mapping = mapOf(
            "marijuana" to "marijuana",
            "poppy" to "heroin", // Мак используется для производства героина
            "coca" to "cocaine",
            "psilocybe" to "psilocybe",
            "hemp" to "hemp"
        )
        return mapping[cropIdLower]
    }
    
    /**
     * Оплатить лицензию (продлить на неделю)
     */
    fun payLicenseFee(player: Player, drugId: String): Boolean {
        var data = getPlayerData(player.uniqueId)
        val license = data.licenses.find { it.drugId == drugId } ?: return false
        
        // Получаем цену продления лицензии из конфига (в реальном времени)
        val fee = shopConfig.getLicenseRenewalPrice()
        
        if (!economy.isEnabled()) {
            plugin.logger.warning("Экономика не доступна. Оплата не принята.")
            return false
        }
        
        // Проверяем баланс перед списанием
        val balance = economy.getBalance(player)
        if (balance < fee) {
            return false
        }
        
        // Снимаем деньги - если операция успешна, обновляем лицензию
        if (!economy.withdrawPlayer(player, fee)) {
            return false
        }
        
        // Деньги успешно списаны - обновляем дату следующей оплаты
        // Если лицензия еще не истекла, добавляем неделю к текущему сроку
        // Если лицензия истекла, добавляем неделю от текущего момента
        val now = System.currentTimeMillis()
        val oneWeekInMs = 7 * 24 * 60 * 60 * 1000L
        val nextPayment = if (license.nextPaymentDue > now) {
            // Лицензия еще действует - добавляем неделю к текущему сроку
            license.nextPaymentDue + oneWeekInMs
        } else {
            // Лицензия истекла - добавляем неделю от текущего момента
            now + oneWeekInMs
        }
        
        val updatedLicense = license.copy(nextPaymentDue = nextPayment)
        // Используем более надежный способ обновления: удаляем старую лицензию и добавляем обновленную
        val updatedLicenses = data.licenses.toMutableList()
        updatedLicenses.remove(license) // Удаляем старую лицензию
        updatedLicenses.add(updatedLicense) // Добавляем обновленную
        
        data = data.copy(licenses = updatedLicenses)
        savePlayerData(data)
        
        return true
    }
    
    /**
     * Проверить и удалить просроченные лицензии для всех игроков
     */
    fun checkAndRemoveExpiredLicenses() {
        val allUuids = repository.getAllPlayerUuids()
        val now = System.currentTimeMillis()
        
        for (uuid in allUuids) {
            var data = getPlayerData(uuid)
            val activeLicenses = data.licenses.filter { it.nextPaymentDue > now }
            
            if (activeLicenses.size != data.licenses.size) {
                // Есть просроченные лицензии
                val expiredLicenses = data.licenses.filter { it.nextPaymentDue <= now }
                plugin.logger.info("Удалено ${expiredLicenses.size} просроченных лицензий для игрока $uuid")
                
                // Уведомляем игрока, если он онлайн
                val player = Bukkit.getPlayer(uuid)
                if (player != null && expiredLicenses.isNotEmpty()) {
                    val expiredDrugs = expiredLicenses.joinToString(", ") { it.drugId }
                    player.sendMessage("${org.bukkit.ChatColor.RED}Ваши лицензии просрочены и были отозваны: $expiredDrugs")
                }
                
                data = data.copy(licenses = activeLicenses.toMutableList())
                savePlayerData(data)
            }
        }
    }

    /**
     * Генерация нового заказа для игрока
     */
    fun generateOrder(uuid: UUID): CartelOrder? {
        var data = getPlayerData(uuid)
        
        // Проверяем, есть ли уже активный заказ
        val currentOrder = data.currentOrder
        if (currentOrder != null && currentOrder.status == CartelOrder.OrderStatus.PENDING) {
            return null
        }

        // Проверяем, есть ли лицензия уровня 1+
        val availableLicenses = getAvailableLicensesForOrders(uuid)
        if (availableLicenses.isEmpty()) {
            return null
        }

        // Выбираем случайную лицензию
        val license = availableLicenses.random()
        
        // Генерируем количество в зависимости от уровня
        val amountRange = orderAmountByLevel[license.level] ?: (64..256)
        val amount = Random.nextInt(amountRange.first, amountRange.last + 1)
        
        // Генерируем требуемую чистоту (0-100)
        val requiredPurity = Random.nextInt(0, 101)
        
        // Генерируем дедлайн (через неделю)
        val deadline = System.currentTimeMillis() + (7 * 24 * 60 * 60 * 1000L)
        
        // Генерируем ID заказа
        val orderId = generateOrderId()
        
        // Получаем координаты из конфига
        val pickupLocation = plugin.config.getString("cartel.pickupLocation", "0 0 0") ?: "0 0 0"
        
        val order = CartelOrder(
            orderId = orderId,
            playerUuid = uuid,
            drugId = license.drugId,
            amount = amount,
            requiredPurity = requiredPurity,
            deadline = deadline,
            pickupLocation = pickupLocation
        )

        data = data.copy(
            currentOrder = order,
            lastOrderTime = System.currentTimeMillis()
        )
        savePlayerData(data)
        
        return order
    }

    /**
     * Проверка, нужно ли генерировать новый заказ (раз в неделю)
     */
    fun shouldGenerateOrder(uuid: UUID): Boolean {
        val data = getPlayerData(uuid)
        val currentOrder = data.currentOrder
        if (currentOrder != null && currentOrder.status == CartelOrder.OrderStatus.PENDING) {
            return false
        }
        val weekInMs = 7 * 24 * 60 * 60 * 1000L
        return System.currentTimeMillis() - data.lastOrderTime >= weekInMs
    }

    /**
     * Получить оплату за заказ
     */
    fun calculatePayment(order: CartelOrder): Double {
        val multiplier = drugPaymentMultipliers[order.drugId] ?: 1.0
        return order.amount * multiplier
    }

    /**
     * Результат завершения заказа
     */
    data class OrderCompletionResult(
        val success: Boolean,
        val paymentReceived: Boolean,
        val payment: Double = 0.0
    )
    
    /**
     * Завершение заказа
     * @return OrderCompletionResult с информацией о результате выполнения заказа
     */
    fun completeOrder(player: Player, order: CartelOrder): OrderCompletionResult {
        var data = getPlayerData(player.uniqueId)
        
        if (data.currentOrder?.orderId != order.orderId) {
            return OrderCompletionResult(success = false, paymentReceived = false)
        }

        val payment = calculatePayment(order)
        
        // 15% шанс не выдать деньги (Random.nextDouble() возвращает 0.0..1.0)
        // Если значение < 0.15, то не платим (15% шанс)
        val paymentReceived = Random.nextDouble() >= 0.15
        
        val completedOrder = order.copy(
            status = CartelOrder.OrderStatus.COMPLETED,
            completedAt = System.currentTimeMillis(),
            paymentReceived = paymentReceived
        )

        data = data.copy(
            currentOrder = null,
            totalOrdersCompleted = data.totalOrdersCompleted + 1
        )
        
        savePlayerData(data)

        // Выдать деньги и опыт (только если получили оплату - успешная доставка)
        if (paymentReceived) {
            // Добавляем опыт за выполнение заказа (только при успешной доставке)
            addDrugExperience(player, order.drugId, calculateExperienceFromOrder(order))
            
            if (economy.isEnabled()) {
                economy.depositPlayer(player, payment)
            } else {
                plugin.logger.warning("Экономика не доступна. Оплата не выдана игроку ${player.name}.")
            }
        }

        return OrderCompletionResult(success = true, paymentReceived = paymentReceived, payment = payment)
    }

    /**
     * Рассчитывает опыт за выполнение заказа
     * Использует формулу из конфига или дефолтную
     */
    private fun calculateExperienceFromOrder(order: CartelOrder): Double {
        val config = experienceConfig ?: return calculateDefaultOrderExperience(order)
        
        val baseExp = config.getDouble("order.base_experience", 10.0)
        val formula = config.getString("order.experience_formula")
        
        if (formula != null && formula.isNotBlank()) {
            val variables = mapOf(
                "base_exp" to baseExp,
                "amount" to order.amount.toDouble(),
                "required_purity" to order.requiredPurity.toDouble(),
                "purity" to (order.requiredPurity.toDouble()) // Если есть фактическая чистота, можно добавить
            )
            return formulaParser.evaluate(formula, variables)
        }
        
        return calculateDefaultOrderExperience(order)
    }
    
    private fun calculateDefaultOrderExperience(order: CartelOrder): Double {
        val baseExp = 10.0
        val amountMultiplier = (order.amount / 100.0).coerceIn(0.5, 2.0)
        val purityMultiplier = (order.requiredPurity / 100.0).coerceIn(0.5, 1.5)
        return baseExp * amountMultiplier * purityMultiplier
    }
    
    /**
     * Добавляет опыт для конкретного наркотика и проверяет повышение уровня
     * Формула опыта для уровня N → N+1: (N+1) * 100
     * Например, для уровня 0 → 1 нужно 100 опыта, для 1 → 2 нужно 200 опыта, для 2 → 3 нужно 300 опыта
     */
    fun addDrugExperience(player: Player, drugId: String, amount: Double) {
        // Если опыт равен 0, не показываем сообщение и не проигрываем звук
        if (amount == 0.0) return
        
        var data = getPlayerData(player.uniqueId)
        var license = data.licenses.find { it.drugId == drugId } ?: return
        
        var currentLevel = license.level
        var currentExperience = license.experience
        
        // Добавляем опыт
        var newExperience = currentExperience + amount
        
        // Проверяем, можно ли повысить уровень
        while (true) {
            val maxLevel = experienceConfig?.getInt("drugs.max_level", 3) ?: 3
            val requiredExperience = calculateRequiredExperienceForDrug(currentLevel)
            
            // Бесконечный рост только если ранг достиг максимального уровня
            val canLevelUp = if (currentLevel >= maxLevel) {
                // На максимальном ранге - бесконечный рост
                true
            } else {
                // До максимального ранга можно повышать только до maxLevel
                currentLevel < maxLevel
            }
            
            // Если достигнут максимальный уровень, используем формулу для бесконечного роста
            val requiredExp = if (currentLevel >= maxLevel) {
                calculateInfiniteGrowthExperienceForDrug()
            } else {
                requiredExperience
            }
            
            if (canLevelUp && newExperience >= requiredExp) {
                // Повышаем уровень
                currentLevel++
                newExperience -= requiredExp
                
                // Обновляем лицензию
                license = license.copy(level = currentLevel, experience = newExperience)
                val newLicenses = data.licenses.toMutableList()
                newLicenses.removeAll { it.drugId == drugId }
                newLicenses.add(license)
                
                data = data.copy(licenses = newLicenses)
                savePlayerData(data)
                
                // Обновляем rank через существующий метод (он обновит только rank, не license)
                levelUpRank(player.uniqueId, drugId, currentLevel)
                
                // Перезагружаем данные после повышения ранга для следующей проверки
                data = getPlayerData(player.uniqueId)
                license = data.licenses.find { it.drugId == drugId } ?: break
                currentExperience = license.experience
                newExperience = currentExperience
            } else {
                // Недостаточно опыта для повышения уровня или достигнут максимум (если не на 4-м ранге)
                license = license.copy(experience = newExperience)
                val newLicenses = data.licenses.toMutableList()
                newLicenses.removeAll { it.drugId == drugId }
                newLicenses.add(license)
                
                data = data.copy(licenses = newLicenses)
                savePlayerData(data)
                
                // Показываем сообщение об опыте
                if (!canLevelUp && currentLevel < 3) {
                    // Достигнут максимум уровня (3) без четвертого ранга - не должно происходить, но на всякий случай
                    player.sendMessage("${org.bukkit.ChatColor.GRAY}Вы заработали ${org.bukkit.ChatColor.YELLOW}${String.format("%.1f", amount)}${org.bukkit.ChatColor.GRAY} очков опыта. Максимальный уровень достигнут.")
                } else {
                    // Получаем название следующего ранга
                    val nextRankName = getBrewerRankName(drugId, currentLevel + 1)
                    
                    // newExperience - это текущий опыт игрока после добавления amount
                    // requiredExperience - это требуемый опыт для следующего уровня
                    val currentExp = newExperience // Текущий опыт для следующего уровня
                    
                    // Если уровень 3 или выше (четвертый ранг), показываем "X/∞"
                    val experienceMessage = if (currentLevel == 3) {
                        // На уровне 3 показываем накопленный опыт до следующего "уровня" (400 опыта)
                        val remainingExp = requiredExperience - currentExp
                        "${org.bukkit.ChatColor.GRAY}Вы заработали ${org.bukkit.ChatColor.YELLOW}${String.format("%.1f", amount)}${org.bukkit.ChatColor.GRAY} очков опыта. " +
                                "Осталось до прокачки до ${org.bukkit.ChatColor.YELLOW}$nextRankName${org.bukkit.ChatColor.GRAY}: ${org.bukkit.ChatColor.YELLOW}${String.format("%.1f", maxOf(0.0, remainingExp))}${org.bukkit.ChatColor.GRAY}/∞"
                    } else {
                        "${org.bukkit.ChatColor.GRAY}Вы заработали ${org.bukkit.ChatColor.YELLOW}${String.format("%.1f", amount)}${org.bukkit.ChatColor.GRAY} очков опыта. " +
                                "Осталось до прокачки до ${org.bukkit.ChatColor.YELLOW}$nextRankName${org.bukkit.ChatColor.GRAY}: ${org.bukkit.ChatColor.YELLOW}${String.format("%.1f", currentExp)}${org.bukkit.ChatColor.GRAY}/${org.bukkit.ChatColor.YELLOW}${requiredExperience.toInt()}"
                    }
                    player.sendMessage(experienceMessage)
                }
                break
            }
        }
    }
    
    /**
     * Получает текущий опыт игрока для конкретного наркотика
     */
    fun getDrugExperience(uuid: UUID, drugId: String): Double {
        val data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId == drugId } ?: return 0.0
        return license.experience
    }
    
    /**
     * Получает требуемый опыт для следующего уровня
     */
    fun getRequiredExperienceForNextLevel(currentLevel: Int): Int {
        return if (currentLevel >= 3) {
            -1 // Максимальный уровень
        } else {
            (currentLevel + 1) * 15
        }
    }
    
    /**
     * Получает позицию игрока в лидерборде по опыту для конкретного наркотика
     */
    fun getLeaderboardPosition(uuid: UUID, drugId: String): Int {
        val allUuids = repository.getAllPlayerUuids().toMutableSet()
        // Добавляем текущего игрока, если его еще нет в списке
        allUuids.add(uuid)
        
        val playerExperiences = allUuids.mapNotNull { playerUuid ->
            val playerData = getPlayerData(playerUuid)
            if (drugId.equals("marijuana", ignoreCase = true)) {
                // Для марихуаны используем growerLevel и growerExperience
                val score = playerData.growerLevel * 1000.0 + playerData.growerExperience
                if (score > 0) {
                    playerUuid to score
                } else {
                    null
                }
            } else {
                val license = playerData.licenses.find { it.drugId.equals(drugId, ignoreCase = true) }
                if (license != null) {
                    val score = license.level * 1000.0 + license.experience // Общий "score" = уровень*1000 + опыт
                    if (score > 0) {
                        playerUuid to score
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        }.sortedByDescending { it.second }
        
        val position = playerExperiences.indexOfFirst { it.first == uuid } + 1
        
        return if (position == 0) {
            // Игрок не найден в списке (нет опыта)
            -1
        } else {
            position
        }
    }
    
    /**
     * Повышение ранга игрока
     */
    fun levelUpRank(uuid: UUID, drugId: String, newLevel: Int) {
        var data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId == drugId }
        
        // Нормализуем уровень (0-3)
        val normalizedLevel = newLevel.coerceIn(0, 3)
        
        if (license != null && normalizedLevel > license.level && normalizedLevel <= 3) {
            val updatedLicense = license.copy(level = normalizedLevel)
            val newLicenses = data.licenses.toMutableList()
            newLicenses.remove(license)
            newLicenses.add(updatedLicense)
            
            // Получаем название лекарства и ранга
            val substanceKey = runCatching { 
                me.manulcraft.manuldrugs.v2.model.SubstanceKey(drugId.lowercase()) 
            }.getOrNull()
            val substance = substanceKey?.let { drugsConfig.substances[it] }
            val drugName = substance?.displayName ?: drugId
            val rankName = getBrewerRankName(drugId, normalizedLevel)
            
            // Обновляем ранг и устанавливаем флаг для показа диалога прокачки
            data = data.copy(
                licenses = newLicenses,
                rank = CartelRank(
                    level = normalizedLevel,
                    drugId = drugId,
                    qualityLevel = rankName
                ),
                pendingRankUpDialog = true // Устанавливаем флаг для показа диалога при следующем взаимодействии с NPC
            )
            
            savePlayerData(data)
            
            // Отправляем уведомления игроку, если он онлайн
            val player = Bukkit.getPlayer(uuid)
            if (player != null) {
                val dialogs = CartelDialogs(this, plugin)
                // Отправляем личное сообщение
                dialogs.showRankUpNotification(player)
                // Диалог будет показан через showRankUpDialog когда игрок подойдет к NPC
            }
        }
    }

    private fun getQualityLevelForRank(level: Int): String {
        return when (level) {
            1 -> "Начинающий"
            2 -> "Опытный"
            3 -> "Мастер"
            else -> "Новичок"
        }
    }
    
    /**
     * Получает название ранга варщика для конкретного лекарства
     * @param drugId ID лекарства
     * @param level Уровень (0-3)
     * @return Название ранга
     */
    fun getBrewerRankName(drugId: String, level: Int): String {
        val drugIdLower = drugId.lowercase()
        
        return when (level) {
            0 -> "Дилетант"
            1 -> "Ученик"
            2 -> when (drugIdLower) {
                "cocaine", "crack" -> "Колумбийский варщик"
                else -> "Подпольный варщик"
            }
            3 -> when (drugIdLower) {
                "cocaine", "crack" -> "Эскобар"
                "heroin" -> "Афганский варщик"
                "amphetamine", "mephedrone" -> "Шейкер"
                "alpha_pvp" -> "Солевой"
                "methamphetamine" -> "Хайзенберг"
                "mdma" -> "Дизайнер"
                else -> "Мастер"
            }
            else -> "Дилетант"
        }
    }

    private fun generateOrderId(): String {
        return Random.nextInt(10000, 99999).toString()
    }
    
    /**
     * Проверить, соответствует ли предмет заказу
     */
    fun validateOrderItem(item: org.bukkit.inventory.ItemStack, order: CartelOrder): Boolean {
        // Получаем itemId предмета
        val itemId = plugin.items.readId(item) ?: return false
        
        // Получаем вещество по drugId из заказа
        val substanceKey = runCatching { 
            me.manulcraft.manuldrugs.v2.model.SubstanceKey(order.drugId.lowercase()) 
        }.getOrNull() ?: return false
        
        val expectedSubstance = drugsConfig.substances[substanceKey] ?: return false
        
        // Используем substanceIndex для проверки с учетом алиасов (white_meth, blue_meth -> methamphetamine)
        val actualSubstance = plugin.substanceIndexV2?.byItemId(itemId)
        
        // Проверяем, что вещество совпадает (с учетом алиасов)
        return actualSubstance != null && actualSubstance.key == expectedSubstance.key
    }
    
    /**
     * Получить чистоту предмета (в процентах 0-100)
     * Использует реальные сохраненные значения чистоты
     */
    fun getItemPurity(item: org.bukkit.inventory.ItemStack): Int {
        val cropFactory = plugin.cropItemFactory ?: return 50 // По умолчанию 50%

        // Получаем реальную чистоту из предмета
        val purity = cropFactory.getPurity(item)
        if (purity != null) {
            return purity.toInt() // Возвращаем как целое число
        }

        // Fallback: если чистота не установлена, конвертируем quality
        val quality = cropFactory.getQuality(item)
        return when (quality) {
            me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> 30
            me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> 60
            me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> 90
            me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> 100
            null -> 50
        }
    }
    
    /**
     * Проверить всех онлайн игроков и сгенерировать заказы, если нужно
     */
    fun checkAndGenerateOrders() {
        for (player in Bukkit.getOnlinePlayers()) {
            val uuid = player.uniqueId
            if (shouldGenerateOrder(uuid)) {
                val order = generateOrder(uuid)
                if (order != null) {
                    // Получаем название лекарства
                    val substanceKey = runCatching { 
                        me.manulcraft.manuldrugs.v2.model.SubstanceKey(order.drugId.lowercase()) 
                    }.getOrNull()
                    val substance = substanceKey?.let { drugsConfig.substances[it] }
                    val drugName = substance?.displayName ?: order.drugId
                    
                    // Отправляем сообщение игроку
                    dialogs.showOrderMessage(player, order, drugName)
                }
            }
        }
    }
    
    /**
     * Начать диалог с картелем (вызывается при взаимодействии с NPC или через команду)
     */
    fun startDialog(player: Player) {
        var data = getPlayerData(player.uniqueId)
        
        // Проверяем, нужно ли показать диалог прокачки ранга
        if (data.pendingRankUpDialog && data.rank.level > 0) {
            // Получаем данные для диалога прокачки
            val drugId = data.rank.drugId ?: return
            val substanceKey = runCatching { 
                me.manulcraft.manuldrugs.v2.model.SubstanceKey(drugId.lowercase()) 
            }.getOrNull()
            val substance = substanceKey?.let { drugsConfig.substances[it] }
            val drugName = substance?.displayName ?: drugId
            val qualityLevel = data.rank.qualityLevel ?: (data.rank.drugId?.let { 
                getBrewerRankName(it, data.rank.level) 
            } ?: getQualityLevelForRank(data.rank.level))
            val rankText = "уровень ${data.rank.level}" // Текст ранга для диалога
            
            // Сбрасываем флаг
            data = data.copy(pendingRankUpDialog = false)
            savePlayerData(data)
            
            // Показываем диалог прокачки
            dialogs.showDialog(player, CartelDialogs.DialogState.RANK_UP, drugName, rankText, qualityLevel)
            playerDialogStates[player.uniqueId] = CartelDialogs.DialogState.RANK_UP
            
            // Проигрываем звук начала диалога
            player.playSound(player.location, org.bukkit.Sound.ENTITY_VILLAGER_YES, 1.0f, 1.0f)
            return
        }
        
        val isFirstTime = data.licenses.isEmpty() && data.currentOrder == null
        // Определяем реальное состояние диалога
        val actualState = if (isFirstTime) {
            CartelDialogs.DialogState.START
        } else {
            CartelDialogs.DialogState.RETURNING_PLAYER
        }
        dialogs.showDialog(player, CartelDialogs.DialogState.START)
        playerDialogStates[player.uniqueId] = actualState
        
        // Проигрываем звук начала диалога
        player.playSound(player.location, org.bukkit.Sound.ENTITY_VILLAGER_YES, 1.0f, 1.0f)
    }
    
    /**
     * Обработать ответ игрока в диалоге
     * @param player Игрок
     * @param choice Номер выбора (1, 2, 3, 4, 5 и т.д.)
     */
    fun handleDialogChoice(player: Player, choice: Int) {
        val currentState = playerDialogStates[player.uniqueId] ?: CartelDialogs.DialogState.START
        
        val nextState = when (currentState) {
            CartelDialogs.DialogState.START -> {
                when (choice) {
                    1 -> CartelDialogs.DialogState.NOT_UNDERSTAND
                    2 -> CartelDialogs.DialogState.WANT_PURCHASE
                    3 -> CartelDialogs.DialogState.WANT_COOK
                    else -> return // Неверный выбор
                }
            }
            CartelDialogs.DialogState.NOT_UNDERSTAND -> {
                when (choice) {
                    2 -> CartelDialogs.DialogState.WANT_PURCHASE
                    3 -> CartelDialogs.DialogState.WANT_COOK
                    else -> return // Неверный выбор
                }
            }
            CartelDialogs.DialogState.WANT_PURCHASE -> {
                when (choice) {
                    4 -> {
                        // Открываем магазин
                        val gui = CartelShopGui(plugin, this, player, plugin.cropItemFactory!!)
                        gui.open()
                        return // Не переходим в следующее состояние, так как открыли GUI
                    }
                    else -> return
                }
            }
            CartelDialogs.DialogState.WANT_COOK -> {
                when (choice) {
                    5 -> {
                        // Открываем меню покупки лицензий
                        val gui = CartelLicenseGui(plugin, this, player)
                        gui.open()
                        return // Не переходим в следующее состояние, так как открыли GUI
                    }
                    else -> return
                }
            }
            CartelDialogs.DialogState.RETURNING_PLAYER -> {
                when (choice) {
                    1 -> CartelDialogs.DialogState.HELP_COOK
                    2 -> {
                        // Открываем магазин
                        val gui = CartelShopGui(plugin, this, player, plugin.cropItemFactory!!)
                        gui.open()
                        return // Не переходим в следующее состояние, так как открыли GUI
                    }
                    3 -> {
                        // Открываем меню покупки лицензий
                        val gui = CartelLicenseGui(plugin, this, player)
                        gui.open()
                        return // Не переходим в следующее состояние, так как открыли GUI
                    }
                    else -> return
                }
            }
            CartelDialogs.DialogState.RANK_UP -> {
                when (choice) {
                    2 -> {
                        // Открываем магазин
                        val gui = CartelShopGui(plugin, this, player, plugin.cropItemFactory!!)
                        gui.open()
                        return
                    }
                    3 -> {
                        // Открываем меню покупки лицензий
                        val gui = CartelLicenseGui(plugin, this, player)
                        gui.open()
                        return
                    }
                    else -> return
                }
            }
            else -> return // Неожиданное состояние
        }
        
        // Показываем следующий диалог и сохраняем состояние
        dialogs.showDialog(player, nextState)
        playerDialogStates[player.uniqueId] = nextState
    }
    
    /**
     * Очистить состояние диалога для игрока
     */
    fun clearDialogState(player: Player) {
        playerDialogStates.remove(player.uniqueId)
    }
    
    /**
     * Административная команда: сбросить все данные игрока в картеле
     */
    fun resetPlayerData(uuid: UUID): Boolean {
        val emptyData = CartelPlayerData(uuid = uuid)
        savePlayerData(emptyData)
        // Очищаем состояние диалога, если игрок онлайн
        val player = Bukkit.getPlayer(uuid)
        if (player != null) {
            clearDialogState(player)
        }
        return true
    }
    
    /**
     * Административная команда: выдать лицензию игроку
     * @param uuid UUID игрока
     * @param drugId ID лекарства
     * @param durationDays Количество дней действия лицензии (по умолчанию 7)
     * @param level Уровень лицензии (по умолчанию 0 - новый варщик)
     */
    fun giveLicense(uuid: UUID, drugId: String, durationDays: Int = 7, level: Int = 0): Boolean {
        var data = getPlayerData(uuid)
        
        // Удаляем существующую лицензию на этот лекарство, если есть
        data = data.copy(licenses = data.licenses.filter { it.drugId != drugId }.toMutableList())
        
        // Выдаем новую лицензию
        val now = System.currentTimeMillis()
        val nextPaymentDue = now + (durationDays * 24 * 60 * 60 * 1000L)
        val license = CartelLicense(
            drugId = drugId,
            level = level,
            purchasedAt = now,
            nextPaymentDue = nextPaymentDue,
            experience = 0.0
        )
        
        data = data.copy(licenses = (data.licenses + license).toMutableList())
        savePlayerData(data)
        
        return true
    }
    
    /**
     * Административная команда: сбросить статус "первого визита" игрока
     * (удаляет все лицензии и заказы, чтобы игрок считался новичком)
     */
    fun resetFirstTimeStatus(uuid: UUID): Boolean {
        var data = getPlayerData(uuid)
        
        // Оставляем только базовую структуру, удаляя лицензии и заказы
        data = data.copy(
            licenses = mutableListOf(),
            currentOrder = null,
            rank = CartelRank(),
            lastOrderTime = 0,
            totalOrdersCompleted = 0,
            pendingRankUpDialog = false
        )
        
        savePlayerData(data)
        
        // Очищаем состояние диалога, если игрок онлайн
        val player = Bukkit.getPlayer(uuid)
        if (player != null) {
            clearDialogState(player)
        }
        
        return true
    }
    
    /**
     * Административная команда: увеличить ранг игрока на 1
     */
    fun increaseRank(uuid: UUID, drugId: String): Boolean {
        var data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId == drugId } ?: return false
        
        val newLevel = (license.level + 1).coerceAtMost(3) // Максимум 3 уровень
        if (newLevel == license.level) {
            return false // Уже максимальный уровень
        }
        
        levelUpRank(uuid, drugId, newLevel)
        return true
    }
    
    /**
     * Административная команда: уменьшить ранг игрока на 1
     */
    fun decreaseRank(uuid: UUID, drugId: String): Boolean {
        var data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId == drugId } ?: return false
        
        val newLevel = (license.level - 1).coerceAtLeast(0) // Минимум 0 уровень (Дилетант)
        if (newLevel == license.level) {
            return false // Уже минимальный уровень
        }
        
        val updatedLicense = license.copy(level = newLevel)
        val newLicenses = data.licenses.toMutableList()
        newLicenses.remove(license)
        newLicenses.add(updatedLicense)
        
            val rankName = getBrewerRankName(drugId, newLevel)
        
        data = data.copy(
            licenses = newLicenses,
            rank = CartelRank(
                level = newLevel,
                drugId = drugId,
                qualityLevel = rankName
            )
        )
        savePlayerData(data)
        
        return true
    }
    
    /**
     * Административная команда: установить ранг игрока на конкретный уровень
     */
    fun setRank(uuid: UUID, drugId: String, level: Int): Boolean {
        if (level < 0 || level > 3) {
            return false // Недопустимый уровень (0-3)
        }
        
        var data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId == drugId } ?: return false
        
        if (license.level == level) {
            return true // Уже установлен этот уровень
        }
        
        if (level > license.level) {
            // Используем существующий метод для повышения
            levelUpRank(uuid, drugId, level)
        } else {
            // Уменьшаем ранг
            val updatedLicense = license.copy(level = level)
            val newLicenses = data.licenses.toMutableList()
            newLicenses.remove(license)
            newLicenses.add(updatedLicense)
            
            val rankName = getBrewerRankName(drugId, level)
            
            data = data.copy(
                licenses = newLicenses,
                rank = CartelRank(
                    level = level,
                    drugId = drugId,
                    qualityLevel = rankName
                )
            )
            savePlayerData(data)
        }
        
        return true
    }
    
    /**
     * Административная команда: выдать заказ игроку
     * @param uuid UUID игрока
     * @param drugId ID лекарства (опционально, если null - выбирается случайный)
     * @param amount Количество (опционально, если null - выбирается случайно в зависимости от уровня)
     * @param purity Чистота (опционально, если null - выбирается случайно 0-100)
     * @param force Игнорировать проверку уровня для количества
     * @return Созданный заказ или null, если не удалось создать
     */
    fun giveOrder(uuid: UUID, drugId: String? = null, amount: Int? = null, purity: Int? = null, force: Boolean = false): CartelOrder? {
        var data = getPlayerData(uuid)
        
        // Проверяем, есть ли уже активный заказ (если force = false)
        val currentOrder = data.currentOrder
        if (!force && currentOrder != null && currentOrder.status == CartelOrder.OrderStatus.PENDING) {
            return null // Уже есть активный заказ
        }
        
        // Получаем доступные лицензии
        val availableLicenses = getAvailableLicensesForOrders(uuid)
        if (availableLicenses.isEmpty()) {
            return null // Нет доступных лицензий
        }
        
        // Выбираем лицензию
        val license = if (drugId != null) {
            availableLicenses.find { it.drugId == drugId } ?: return null
        } else {
            availableLicenses.random()
        }
        
        // Определяем количество
        val finalAmount = if (amount != null) {
            if (!force) {
                // Проверяем лимиты по уровню
                val maxAmount = when (license.level) {
                    0 -> 128
                    1 -> 256
                    2 -> 384
                    3 -> 512
                    else -> 128
                }
                val minAmount = when (license.level) {
                    0 -> 32
                    1 -> 64
                    2 -> 128
                    3 -> 256
                    else -> 32
                }
                
                if (amount < minAmount || amount > maxAmount) {
                    return null // Количество не соответствует уровню
                }
            }
            amount
        } else {
            // Случайное количество в зависимости от уровня
            val amountRange = orderAmountByLevel[license.level] ?: (64..256)
            Random.nextInt(amountRange.first, amountRange.last + 1)
        }
        
        // Определяем чистоту
        val finalPurity = purity ?: Random.nextInt(0, 101)
        
        // Генерируем дедлайн (через неделю)
        val deadline = System.currentTimeMillis() + (7 * 24 * 60 * 60 * 1000L)
        
        // Генерируем ID заказа
        val orderId = generateOrderId()
        
        // Получаем координаты из конфига
        val pickupLocation = plugin.config.getString("cartel.pickupLocation", "0 0 0") ?: "0 0 0"
        
        val order = CartelOrder(
            orderId = orderId,
            playerUuid = uuid,
            drugId = license.drugId,
            amount = finalAmount,
            requiredPurity = finalPurity,
            deadline = deadline,
            pickupLocation = pickupLocation
        )
        
        data = data.copy(
            currentOrder = order,
            lastOrderTime = System.currentTimeMillis()
        )
        savePlayerData(data)
        
        // Отправляем сообщение игроку, если он онлайн
        val player = Bukkit.getPlayer(uuid)
        if (player != null) {
            val substanceKey = runCatching { 
                me.manulcraft.manuldrugs.v2.model.SubstanceKey(order.drugId.lowercase()) 
            }.getOrNull()
            val substance = substanceKey?.let { drugsConfig.substances[it] }
            val drugName = substance?.displayName ?: order.drugId
            
            dialogs.showOrderMessage(player, order, drugName)
        }
        
        return order
    }
    
    /**
     * Добавляет опыт гровера и проверяет повышение уровня
     * Формула опыта для уровня N: (N+1)*10
     * Например, для уровня 0 → 1 нужно 10 опыта, для 1 → 2 нужно 20 опыта
     * Для уровня 3 и выше: всегда требуется 10 опыта для следующего уровня (бесконечное повышение)
     */
    fun addGrowerExperience(player: Player, amount: Double) {
        // Если опыт равен 0, не показываем сообщение и не проигрываем звук
        if (amount == 0.0) return
        
        var data = getPlayerData(player.uniqueId)
        var currentLevel = data.growerLevel
        var currentExperience = data.growerExperience
        
        // Добавляем опыт
        var newExperience = currentExperience + amount
        
        // Нормализуем текущий уровень (на случай, если он выше 3)
        currentLevel = currentLevel.coerceIn(0, 3)
        
        // Проверяем, можно ли повысить уровень (максимум 3)
        val maxLevel = 3
        if (currentLevel < maxLevel) {
            val requiredExperience = calculateRequiredExperienceForMarijuana(currentLevel)
            
            if (newExperience >= requiredExperience) {
                // Повышаем уровень (но не выше 3)
                currentLevel = (currentLevel + 1).coerceAtMost(maxLevel)
                newExperience -= requiredExperience
                data = data.copy(growerLevel = currentLevel, growerExperience = newExperience)
                player.sendMessage("${org.bukkit.ChatColor.GREEN}Поздравляем! Ваш уровень гровера повышен до ${org.bukkit.ChatColor.YELLOW}$currentLevel${org.bukkit.ChatColor.GREEN}!")
                
                // Получаем список новых сортов, доступных на этом уровне
                if (currentLevel <= 3) {
                    val newSeeds = getSeedsAvailableAtLevel(currentLevel)
                    if (newSeeds.isNotEmpty()) {
                        val seedsList = newSeeds.joinToString(", ")
                        player.sendMessage("${org.bukkit.ChatColor.GRAY}Теперь вы можете выращивать: ${org.bukkit.ChatColor.YELLOW}$seedsList")
                        player.sendMessage("${org.bukkit.ChatColor.GRAY}Проверьте доступные семена командой: ${org.bukkit.ChatColor.YELLOW}/md cartel shop")
                    }
                }
            } else {
                // Недостаточно опыта для повышения уровня
                data = data.copy(growerExperience = newExperience)
                
                // Получаем название следующего ранга (если не достигнут максимум)
                val requiredExp = calculateRequiredExperienceForMarijuana(currentLevel)
                val currentExp = newExperience
                val experienceMessage = "${org.bukkit.ChatColor.GRAY}Вы заработали ${org.bukkit.ChatColor.YELLOW}${String.format("%.1f", amount)}${org.bukkit.ChatColor.GRAY} очков опыта. " +
                        "Осталось до прокачки: ${org.bukkit.ChatColor.YELLOW}${String.format("%.1f", currentExp)}${org.bukkit.ChatColor.GRAY}/${org.bukkit.ChatColor.YELLOW}${requiredExp.toInt()}"
                player.sendMessage(experienceMessage)
            }
        } else {
            // Достигнут максимальный уровень (3)
            data = data.copy(growerExperience = newExperience)
            player.sendMessage("${org.bukkit.ChatColor.GRAY}Вы заработали ${org.bukkit.ChatColor.YELLOW}${String.format("%.1f", amount)}${org.bukkit.ChatColor.GRAY} очков опыта. Максимальный уровень достигнут.")
        }
        
        savePlayerData(data)
    }
    
    /**
     * Получает список названий семян, которые стали доступны на указанном уровне
     */
    private fun getSeedsAvailableAtLevel(level: Int): List<String> {
        val cartelFile = File(plugin.dataFolder, "cartel.yml")
        if (!cartelFile.exists()) {
            return emptyList()
        }
        
        try {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val seedsConfig = yaml.getConfigurationSection("seeds") ?: return emptyList()
            
            val availableSeeds = mutableListOf<String>()
            
            for (seedId in seedsConfig.getKeys(false)) {
                val seedSection = seedsConfig.getConfigurationSection(seedId) ?: continue
                val requiredLevel = seedSection.getInt("growerLevelRequired", 0)
                
                // Если требуемый уровень равен текущему, значит этот сорт стал доступен
                if (requiredLevel == level) {
                    // Пытаемся получить название через ItemRegistry
                    val seedItem = plugin.items.build(seedId, 1)
                    val seedName = if (seedItem != null && seedItem.itemMeta?.hasDisplayName() == true) {
                        // Убираем все цветовые коды из названия (и § и & форматы)
                        val displayName = seedItem.itemMeta?.displayName ?: ""
                        var cleanName = org.bukkit.ChatColor.stripColor(displayName) ?: displayName
                        // Убираем оставшиеся & коды (stripColor работает только с §)
                        cleanName = cleanName.replace(Regex("&[0-9a-fklmnorxA-FKLMNORX]"), "")
                        cleanName
                    } else {
                        // Если названия нет, используем маппинг ID -> читаемое название
                        when (seedId) {
                            "marijuana_ogkush_seeds" -> "OGKUSH"
                            "marijuana_ak47_seeds" -> "AK47"
                            "marijuana_whitewidow_seeds" -> "WhiteWidow"
                            "marijuana_purple_rider_seeds" -> "PURPLE RIDER"
                            "afganka_seeds" -> "Афганка"
                            "poppy_seeds" -> "Мак"
                            "coca_seeds" -> "Кока"
                            else -> seedId.replace("_", " ").split(" ").joinToString(" ") { 
                                it.replaceFirstChar { char -> char.uppercaseChar() }
                            }
                        }
                    }
                    availableSeeds.add(seedName)
                }
            }
            
            return availableSeeds
        } catch (e: Exception) {
            plugin.logger.warning("Ошибка при получении списка семян для уровня $level: ${e.message}")
            return emptyList()
        }
    }
    
    /**
     * Возвращает минимальный уровень гровера, требуемый для посадки указанного семени.
     * Если семя не найдено в конфиге или произошла ошибка, вернет 0.
     */
    fun getGrowerLevelRequiredForSeed(seedId: String): Int {
        val cartelFile = File(plugin.dataFolder, "cartel.yml")
        if (!cartelFile.exists()) {
            return 0
        }
        
        return try {
            val yaml = YamlConfiguration.loadConfiguration(cartelFile)
            val seedsConfig = yaml.getConfigurationSection("seeds") ?: return 0
            val seedSection = seedsConfig.getConfigurationSection(seedId) ?: return 0
            seedSection.getInt("growerLevelRequired", 0).coerceAtLeast(0)
        } catch (e: Exception) {
            plugin.logger.warning("Не удалось получить требуемый уровень гровера для $seedId: ${e.message}")
            0
        }
    }
    
    /**
     * Возвращает, сколько опыта нужно игроку, чтобы достичь указанного уровня гровера.
     * @param currentLevel текущий уровень гровера (0-3)
     * @param currentExperience текущий накопленный опыт внутри текущего уровня
     * @param targetLevel целевой уровень гровера (0-3)
     * @return количество недостающего опыта (0, если уровень уже достигнут или выше)
     */
    fun getGrowerExperienceToReachLevel(currentLevel: Int, currentExperience: Double, targetLevel: Int): Double {
        val clampedCurrent = currentLevel.coerceIn(0, 3)
        val clampedTarget = targetLevel.coerceIn(0, 3)
        if (clampedTarget <= clampedCurrent) {
            return 0.0
        }
        
        var level = clampedCurrent
        var expInLevel = currentExperience
        var needed = 0.0
        
        while (level < clampedTarget) {
            val requiredForThisLevel = calculateRequiredExperienceForMarijuana(level)
            // Для текущего уровня учитываем уже накопленный опыт
            val remainingHere = max(0.0, requiredForThisLevel - expInLevel)
            needed += remainingHere
            level += 1
            expInLevel = 0.0 // на следующих уровнях начинаем с 0
        }
        
        return needed
    }
    
    /**
     * Удалить лицензию у игрока
     */
    fun removeLicense(uuid: UUID, drugId: String): Boolean {
        var data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId.equals(drugId, ignoreCase = true) } ?: return false
        
        data = data.copy(licenses = data.licenses.filter { it.drugId != license.drugId }.toMutableList())
        savePlayerData(data)
        return true
    }
    
    /**
     * Установить уровень лицензии
     */
    fun setLicenseLevel(uuid: UUID, drugId: String, level: Int): Boolean {
        if (level < 0 || level > 3) return false
        
        var data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId.equals(drugId, ignoreCase = true) } ?: return false
        
        val updatedLicense = license.copy(level = level)
        val newLicenses = data.licenses.toMutableList()
        newLicenses.remove(license)
        newLicenses.add(updatedLicense)
        
        data = data.copy(licenses = newLicenses)
        savePlayerData(data)
        return true
    }
    
    /**
     * Установить опыт лицензии
     */
    fun setLicenseExperience(uuid: UUID, drugId: String, experience: Double): Boolean {
        if (experience < 0) return false
        
        var data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId.equals(drugId, ignoreCase = true) } ?: return false
        
        val updatedLicense = license.copy(experience = experience)
        val newLicenses = data.licenses.toMutableList()
        newLicenses.remove(license)
        newLicenses.add(updatedLicense)
        
        data = data.copy(licenses = newLicenses)
        savePlayerData(data)
        return true
    }
    
    /**
     * Продлить лицензию на указанное количество дней
     */
    fun extendLicense(uuid: UUID, drugId: String, days: Int): Boolean {
        if (days <= 0) return false
        
        var data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId.equals(drugId, ignoreCase = true) } ?: return false
        
        val now = System.currentTimeMillis()
        val newNextPaymentDue = if (license.nextPaymentDue > now) {
            // Лицензия еще активна - продлеваем от текущей даты
            license.nextPaymentDue + (days * 24 * 60 * 60 * 1000L)
        } else {
            // Лицензия просрочена - продлеваем от текущего момента
            now + (days * 24 * 60 * 60 * 1000L)
        }
        
        val updatedLicense = license.copy(nextPaymentDue = newNextPaymentDue)
        val newLicenses = data.licenses.toMutableList()
        newLicenses.remove(license)
        newLicenses.add(updatedLicense)
        
        data = data.copy(licenses = newLicenses)
        savePlayerData(data)
        return true
    }
    
    /**
     * Сделать лицензию просроченной (установить дату оплаты в прошлое)
     */
    fun expireLicense(uuid: UUID, drugId: String): Boolean {
        var data = getPlayerData(uuid)
        val license = data.licenses.find { it.drugId.equals(drugId, ignoreCase = true) } ?: return false
        
        val updatedLicense = license.copy(nextPaymentDue = System.currentTimeMillis() - 1)
        val newLicenses = data.licenses.toMutableList()
        newLicenses.remove(license)
        newLicenses.add(updatedLicense)
        
        data = data.copy(licenses = newLicenses)
        savePlayerData(data)
        return true
    }
    
    /**
     * Вычисляет требуемый опыт для повышения уровня наркотика (не марихуаны)
     */
    private fun calculateRequiredExperienceForDrug(level: Int): Double {
        val config = experienceConfig ?: return (level + 1) * 15.0
        
        val formula = config.getString("drugs.required_experience_formula")
        if (formula != null && formula.isNotBlank()) {
            val variables = mapOf(
                "level" to level.toDouble(),
                "next_level" to (level + 1).toDouble()
            )
            return formulaParser.evaluate(formula, variables)
        }
        
        return (level + 1) * 15.0
    }
    
    /**
     * Вычисляет требуемый опыт для бесконечного роста наркотика (не марихуаны)
     */
    private fun calculateInfiniteGrowthExperienceForDrug(): Double {
        val config = experienceConfig ?: return 15.0
        
        val formula = config.getString("drugs.infinite_growth_formula", "15") ?: "15"
        val variables = mapOf<String, Double>()
        return formulaParser.evaluate(formula, variables)
    }
    
    /**
     * Вычисляет требуемый опыт для повышения уровня марихуаны
     */
    private fun calculateRequiredExperienceForMarijuana(level: Int): Double {
        val config = experienceConfig ?: return (level + 1) * 10.0
        
        val formula = config.getString("marijuana.required_experience_formula")
        if (formula != null && formula.isNotBlank()) {
            val variables = mapOf(
                "level" to level.toDouble(),
                "next_level" to (level + 1).toDouble()
            )
            return formulaParser.evaluate(formula, variables)
        }
        
        return (level + 1) * 10.0
    }
    
    /**
     * Вычисляет требуемый опыт для бесконечного роста марихуаны
     */
    private fun calculateInfiniteGrowthExperienceForMarijuana(): Double {
        val config = experienceConfig ?: return 10.0
        
        val formula = config.getString("marijuana.infinite_growth_formula", "10") ?: "10"
        val variables = mapOf<String, Double>()
        return formulaParser.evaluate(formula, variables)
    }
    
    /**
     * Рассчитывает и добавляет опыт за создание продукта в машине
     * @param player Игрок
     * @param machineType Тип машины (mixing_station, laboratory, crystal_synthesizer, drug_cauldron, lab_furnace)
     * @param drugId ID наркотика
     * @param quality Качество продукта
     * @param purity Чистота продукта (опционально)
     * @param isOwnProduct Для mixing_station: true если собственный продукт, false если известный рецепт
     */
    fun addMachineExperience(player: Player, machineType: String, drugId: String, quality: Quality, purity: Double? = null, isOwnProduct: Boolean = false) {
        val config = experienceConfig ?: return
        
        val qualityValue = quality.ordinal.toDouble()
        val purityValue = purity ?: 0.0
        
        // Определяем путь к конфигу в зависимости от типа машины
        val configPath = when (machineType) {
            "mixing_station" -> {
                if (isOwnProduct) {
                    "machines.mixing_station.own_product"
                } else {
                    "machines.mixing_station.known_recipe"
                }
            }
            else -> "machines.$machineType"
        }
        
        val baseExp = config.getDouble("$configPath.base_experience", 0.0)
        val formula = config.getString("$configPath.experience_formula")
        
        val exp = if (formula != null && formula.isNotBlank()) {
            val variables = mapOf(
                "base_experience" to baseExp,
                "quality" to qualityValue,
                "purity" to purityValue,
                "drug_id" to 0.0 // Можно использовать числовое значение, но в формуле не используется
            )
            formulaParser.evaluate(formula, variables)
        } else {
            baseExp
        }
        
        if (exp > 0) {
            // Создаем лицензию автоматически, если ее нет
            var data = getPlayerData(player.uniqueId)
            var license = data.licenses.find { it.drugId == drugId }
            if (license == null) {
                license = CartelLicense(drugId = drugId, level = 0, experience = 0.0)
                val newLicenses = data.licenses.toMutableList()
                newLicenses.add(license)
                data = data.copy(licenses = newLicenses)
                savePlayerData(data)
            }
            addDrugExperience(player, drugId, exp)
        }
    }
}

