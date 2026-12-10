package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.commands.MdCommand
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.NamespacedKey
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.util.UUID

/**
 * GUI для кирпичного пресса (Brick Press) - ХАШИШ И ЛЯПКИ
 * Inventory type: Large Chest (6x9, 54 slots)
 * Background: gray glass panes (non-interactive). Входные слоты остаются пустыми.
 * 
 * ВАЛИДНЫЕ РЕЦЕПТЫ:
 * - 12× OGKUSH buds → Hashish Brick "Manul Ferruginea"
 * - 12× PURPLE RIDER buds → Hashish Brick "PAKISTAN"
 * - 1× Hashish Brick "Manul Ferruginea" → 12× Hashish Lump "Manul Ferruginea"
 * - 1× Hashish Brick "PAKISTAN" → 12× Hashish Lump "PAKISTAN"
 * 
 * Input slots: 11, 12, 13, 20, 21, 22, 29, 30, 31, 38, 39, 40, 47, 48, 49 (15 slots, первые 12 валидных используются)
 * Press button / Output slot: 25 (кнопка показывается если выход пустой)
 */
class BrickPressGui(
    private val plugin: ManulDrugsPlugin,
    private val items: ItemRegistry,
    private val player: Player,
    private val pressData: BrickPressData,
    private val pressManager: BrickPressManager
) : InventoryHolder {
    
    private val inventory: Inventory
    
    // Hashish strain PDC key
    private val strainKey = NamespacedKey(plugin, "marijuana_strain")
    private val qualityKey = NamespacedKey(plugin, "quality")
    
    companion object {
        private const val SIZE = 54
        // Кулдаун для сообщений о лицензии (UUID игрока -> время последней отправки)
        private val licenseMessageCooldown = HashMap<UUID, Long>()
        private const val LICENSE_MESSAGE_COOLDOWN_MS = 5000L // 5 секунд
        
        // Input slots: EXACTLY 12 slots (rows 2-5, columns 2-4)
        // Row 2 (indices 9-17): columns 2-4 = indices 11, 12, 13
        // Row 3 (indices 18-26): columns 2-4 = indices 20, 21, 22
        // Row 4 (indices 27-35): columns 2-4 = indices 29, 30, 31
        // Row 5 (indices 36-44): columns 2-4 = indices 38, 39, 40
        // Row 6 (indices 45-53): columns 2-4 убраны под фон
        val INPUT_SLOTS = intArrayOf(11, 12, 13, 20, 21, 22, 29, 30, 31, 38, 39, 40)
        
        // Press button: slot 25 (отдельный от выхода)
        const val SLOT_PRESS_BUTTON = 25
        
        // Output slot: перенесён на 34 (рядом с кнопкой)
        const val SLOT_OUTPUT = 34
        
        // Background filler (gray glass pane)
        private val BACKGROUND_FILLER: ItemStack = ItemStack(Material.GRAY_STAINED_GLASS_PANE).apply {
            val meta = itemMeta
            meta?.setDisplayName(" ")
            itemMeta = meta
        }
    }
    
    init {
        inventory = Bukkit.createInventory(this, SIZE, "${ChatColor.DARK_PURPLE}Кирпичный Пресс")
        setupGui()
        loadItems()
    }
    
    override fun getInventory(): Inventory = inventory
    
    fun open() {
        player.openInventory(inventory)
    }
    
    /**
     * Получает location пресса
     */
    fun getLocation(): org.bukkit.Location {
        return pressData.location
    }
    
    /**
     * Настраивает GUI: заполняет фоновые слоты
     */
    private fun setupGui() {
        // Очистим выходной слот от стекла/филлеров, чтобы там мог появиться результат
        val existingOutput = inventory.getItem(SLOT_OUTPUT)
        if (existingOutput != null && isFiller(existingOutput)) {
            inventory.setItem(SLOT_OUTPUT, null)
        }
        
        // Заполняем все слоты фоновыми панелями
        for (i in 0 until SIZE) {
            if (i == SLOT_OUTPUT) continue
            // Не трогаем входные слоты: оставляем их пустыми, чтобы туда можно было класть шишки
            if (i in INPUT_SLOTS) continue
            // Фоновые слоты (серые панели)
            inventory.setItem(i, BACKGROUND_FILLER.clone())
        }
        
        // Устанавливаем кнопку пресса (в слот 25, если там нет выхода)
        val outputItem = inventory.getItem(SLOT_OUTPUT)
        if (outputItem == null || outputItem.type == Material.AIR || isFiller(outputItem)) {
            updatePressButton()
        }
    }
    
    /**
     * Получает сорт из PDC предмета или из itemId
     */
    private fun getStrain(item: ItemStack?): String? {
        if (item == null || !item.hasItemMeta()) return null
        val meta = item.itemMeta ?: return null
        
        // Сначала пытаемся получить из PDC
        val pdcStrain = meta.persistentDataContainer.get(strainKey, PersistentDataType.STRING)
        if (pdcStrain != null) return pdcStrain
        
        // Если в PDC нет, пытаемся получить из itemId
        val itemId = items.readId(item) ?: return null
        
        if (itemId.startsWith("marijuana_bud_")) {
            // Извлекаем сорт из itemId (например, marijuana_bud_purple_rider_hq -> purple_rider)
            var strain = itemId.substring("marijuana_bud_".length)
            // Удаляем суффиксы качества
            strain = strain.replace("_lq", "")
                .replace("_mq", "")
                .replace("_hq", "")
                .replace("_legendary", "")
            return strain.lowercase()
        }
        
        // Fallback: само название предмета может быть сортом
        return itemId.lowercase()
    }
    
    /**
     * Получает качество из PDC предмета (по умолчанию MQ, если не указано)
     */
    private fun getQuality(item: ItemStack?): Quality {
        if (item == null || !item.hasItemMeta()) return Quality.MQ
        val meta = item.itemMeta ?: return Quality.MQ
        val qualityStr = meta.persistentDataContainer.get(qualityKey, PersistentDataType.STRING) ?: return Quality.MQ
        return runCatching { Quality.valueOf(qualityStr) }.getOrElse { Quality.MQ }
    }
    
    /**
     * Нормализует название сорта для проверки
     */
    private fun normalizeStrainForCheck(strain: String): String? {
        val lower = strain.lowercase()
        return when {
            lower.contains("ogkush") || lower.contains("og_kush") || lower.contains("og-kush") -> "og_kush"
            lower.contains("purplerider") || lower.contains("purple_rider") || lower.contains("purple-rider") -> "purple_rider"
            else -> null
        }
    }
    
    /**
     * Проверяет, является ли предмет валидной шишкой для прессования
     */
    private fun isValidHashishBud(item: ItemStack?): Boolean {
        if (item == null || item.type == Material.AIR || isFiller(item)) return false
        val strain = getStrain(item) ?: return false
        val normalized = normalizeStrainForCheck(strain) ?: return false
        return normalized == "og_kush" || normalized == "purple_rider"
    }
    
    /**
     * Проверяет, является ли предмет валидным гашишем для создания ляпок
     */
    private fun isValidHashishBrick(item: ItemStack?): Boolean {
        if (item == null || item.type == Material.AIR || isFiller(item)) return false
        val itemId = items.readId(item) ?: return false
        return itemId == "hashish_manul_ferruginea" || itemId == "hashish_pakistan"
    }

    /**
     * Проверяет, является ли предмет кнопкой пресса
     */
    private fun isPressButtonItem(item: ItemStack?): Boolean {
        if (item == null) return false
        if (item.type != Material.CHEST) return false
        val name = item.itemMeta?.displayName ?: return false
        return name.contains("Прессовать")
    }
    
    private data class PressContext(
        val strain: String?,
        val hashishId: String?,
        val score: Double?,
        val baseQuality: Quality,
        val nextQuality: Quality?,
        val upgradeChance: Double,
        val isLumpMode: Boolean // true если создаем ляпки из гашиша, false если создаем гашиш из шишек
    )
    
    /**
     * Обновляет кнопку пресса (показывается только если выходной слот пустой)
     */
    fun updatePressButton() {
        val outputItem = inventory.getItem(SLOT_OUTPUT)
        // Если в выходном слоте есть реальный предмет (не кнопка), не показываем кнопку
        if (outputItem != null && outputItem.type != Material.AIR &&
            outputItem.type != Material.CHEST &&
            !isFiller(outputItem)) {
            // Выходной слот занят - кнопка не нужна
            return
        }
        
        val (canPress, context) = canPress()
        val button = ItemStack(Material.CHEST).apply {
            val meta = itemMeta
            if (canPress && context != null) {
                if (context.isLumpMode) {
                    // Режим создания ляпок из гашиша
                    val hashishName = when (context.hashishId) {
                        "hashish_manul_ferruginea" -> "Manul Ferruginea"
                        "hashish_pakistan" -> "PAKISTAN"
                        else -> "гашиш"
                    }
                    meta?.setDisplayName("${ChatColor.GREEN}Прессовать")
                    meta?.lore = listOf(
                        "${ChatColor.GRAY}Рецепт: ${ChatColor.YELLOW}1× Hashish Brick \"$hashishName\"",
                        "${ChatColor.GRAY}Результат: ${ChatColor.GOLD}12× Hashish Lump \"$hashishName\"",
                        "${ChatColor.GREEN}Готово к прессованию"
                    )
                } else {
                    // Режим создания гашиша из шишек
                    val hashishName = when (context.strain?.lowercase()) {
                        "og_kush" -> "Manul Ferruginea"
                        "purple_rider" -> "PAKISTAN"
                        else -> "гашиш"
                    }
                    val qualityLore = if (context.nextQuality != null) {
                        val baseChancePct = ((1.0 - context.upgradeChance) * 100.0).coerceIn(0.0, 100.0)
                        val nextChancePct = (context.upgradeChance * 100.0).coerceIn(0.0, 100.0)
                        "${ChatColor.GRAY}Качество: ${qualityText(context.baseQuality)} ${"%.1f".format(baseChancePct)}% | ${qualityText(context.nextQuality)} ${"%.1f".format(nextChancePct)}%"
                    } else {
                        "${ChatColor.GRAY}Качество: ${qualityText(context.baseQuality)} 100.0%"
                    }
                    meta?.setDisplayName("${ChatColor.GREEN}Прессовать")
                    meta?.lore = listOf(
                        "${ChatColor.GRAY}Рецепт: ${ChatColor.YELLOW}12× ${context.strain}",
                        "${ChatColor.GRAY}Результат: ${ChatColor.GOLD}Hashish Brick \"$hashishName\"",
                        qualityLore,
                        "${ChatColor.GREEN}Готово к прессованию"
                    )
                }
            } else {
                meta?.setDisplayName("${ChatColor.RED}Прессовать")
                meta?.lore = listOf(
                    "${ChatColor.GRAY}Требуется:",
                    "${ChatColor.GRAY}- ${ChatColor.YELLOW}12${ChatColor.GRAY} одинаковых шишек (OGKUSH/PURPLE RIDER)",
                    "${ChatColor.GRAY}- ИЛИ ${ChatColor.YELLOW}1${ChatColor.GRAY} гашиш (Manul/Pakistan)",
                    "${ChatColor.RED}Недостаточно предметов или неправильный тип"
                )
            }
            itemMeta = meta
        }
        inventory.setItem(SLOT_PRESS_BUTTON, button)
    }
    
    /**
     * Проверяет, можно ли прессовать
     * Возвращает пару (можно ли прессовать, контекст или null)
     * Поддерживает два режима:
     * 1. Создание гашиша из шишек (12 шишек → 1 гашиш)
     * 2. Создание ляпок из гашиша (1 гашиш → 12 ляпок)
     */
    private fun canPress(): Pair<Boolean, PressContext?> {
        // Сначала проверяем режим создания ляпок из гашиша (1 гашиш → 12 ляпок)
        for (slot in INPUT_SLOTS) {
            val item = inventory.getItem(slot) ?: continue
            if (isValidHashishBrick(item) && item.amount >= 1) {
                val itemId = items.readId(item) ?: continue
                val quality = getQuality(item)
                return Pair(true, PressContext(
                    strain = null,
                    hashishId = itemId,
                    score = null,
                    baseQuality = quality,
                    nextQuality = null,
                    upgradeChance = 0.0,
                    isLumpMode = true
                ))
            }
        }
        
        // Если не нашли гашиш, проверяем режим создания гашиша из шишек (12 шишек → 1 гашиш)
        data class Collected(val strain: String, val quality: Quality, var amount: Int)
        
        val collected = mutableListOf<Collected>()
        var total = 0
        var strainName: String? = null
        
        // Собираем до 12 валидных шишек (один сорт, качества могут различаться)
        for (i in 0 until minOf(12, INPUT_SLOTS.size)) {
            if (total >= 12) break
            val slot = INPUT_SLOTS[i]
            val itemNullable = inventory.getItem(slot) ?: continue
            val item: ItemStack = itemNullable
            if (!isValidHashishBud(item)) continue
            val rawStrain = getStrain(item) ?: continue
            val normalizedStrain = normalizeStrainForCheck(rawStrain) ?: continue
            if (strainName == null) {
                strainName = normalizedStrain
            } else if (strainName != normalizedStrain) {
                return Pair(false, null) // смешивание сортов не допускается
            }
            val toTake = minOf(item.amount, 12 - total)
            total += toTake
            collected.add(Collected(normalizedStrain, getQuality(item), toTake))
        }
        
        if (total < 12) {
            return Pair(false, null)
        }
        
        val strain = strainName ?: return Pair(false, null)
        if (strain != "og_kush" && strain != "purple_rider") {
            return Pair(false, null) // Только эти два сорта
        }
        
        // Баллы по качеству
        val pointsByQuality = mapOf(
            Quality.LQ to 0.5,
            Quality.MQ to 1.0,
            Quality.HQ to 1.5,
            Quality.LEGENDARY to 2.0
        )
        var totalPoints = 0.0
        for (c in collected) {
            val pts = pointsByQuality[c.quality] ?: 1.0
            totalPoints += pts * c.amount
        }
        val score = totalPoints / 12.0
        
        // Определяем базовое и следующее качество + шанс апгрейда (дробная часть сегмента)
        val tierStarts = listOf(
            Quality.LQ to 0.5,
            Quality.MQ to 1.0,
            Quality.HQ to 1.5,
            Quality.LEGENDARY to 2.0
        )
        
        var baseQuality = Quality.LEGENDARY
        var nextQuality: Quality? = null
        var upgradeChance = 0.0
        
        if (score >= 2.0) {
            baseQuality = Quality.LEGENDARY
            nextQuality = null
            upgradeChance = 0.0
        } else {
            for (idx in 0 until tierStarts.size - 1) {
                val (q, start) = tierStarts[idx]
                val (nextQ, nextStart) = tierStarts[idx + 1]
                if (score >= start && score < nextStart) {
                    baseQuality = q
                    nextQuality = nextQ
                    upgradeChance = (score - start).coerceIn(0.0, 1.0)
                    break
                }
            }
        }
        
        return Pair(true, PressContext(strain, null, score, baseQuality, nextQuality, upgradeChance, false))
    }
    
    /**
     * Выполняет прессование: потребляет 12 одинаковых шишек и создает 1 кирпич гашиша
     * Возвращает true только при успешном прессовании, false при любой ошибке (silent fail)
     */
    fun performPress(): Boolean {
        val (canPress, context) = canPress()
        
        // Silent fail: если валидация не прошла, ничего не делаем (нет звука, нет сообщений)
        if (!canPress || context == null) {
            return false
        }
        
        // Проверка лицензии на гашиш
        val cartelManager = plugin.cartel
        if (cartelManager != null) {
            if (!cartelManager.hasLicense(player.uniqueId, "hashish")) {
                sendNoLicenseMessage(player)
                return false
            }
        }
        
        if (context.isLumpMode) {
            // Режим создания ляпок из гашиша (1 гашиш → 12 ляпок)
            var hashishFound = false
            var hashishQuality = Quality.MQ
            
            // Ищем и потребляем 1 гашиш
            for (slot in INPUT_SLOTS) {
                val item = inventory.getItem(slot) ?: continue
                if (isValidHashishBrick(item) && item.amount >= 1) {
                    val itemId = items.readId(item) ?: continue
                    if (itemId == context.hashishId) {
                        hashishQuality = getQuality(item)
                        hashishFound = true
                        
                        // Потребляем 1 гашиш
                        if (item.amount > 1) {
                            item.amount -= 1
                            inventory.setItem(slot, item)
                        } else {
                            inventory.setItem(slot, null)
                        }
                        break
                    }
                }
            }
            
            if (!hashishFound) {
                return false
            }
            
            // Определяем ID ляпки на основе гашиша
            val lumpId = when (context.hashishId) {
                "hashish_manul_ferruginea" -> "hashish_lump_manul"
                "hashish_pakistan" -> "hashish_lump_pakistan"
                else -> return false
            }
            
            // Создаем 12 ляпок
            val lump = items.build(lumpId, 12)
            if (lump == null) {
                plugin.logger.warning("Brick Press: Failed to create hashish lump with ID: $lumpId")
                return false
            }
            
            // Проставляем качество и обновляем лор
            applyQualityMeta(lump, hashishQuality)
            
            // Кладём в выходной слот
            inventory.setItem(SLOT_OUTPUT, null)
            inventory.setItem(SLOT_OUTPUT, lump)
            
            // Воспроизводим звук только при успехе
            player.playSound(player.location, Sound.BLOCK_PISTON_EXTEND, 1.0f, 1.0f)
            
            updatePressButton()
            return true
        } else {
            // Режим создания гашиша из шишек (12 шишек → 1 гашиш)
            // Определяем результат на основе сорта
            val hashishId = when (context.strain?.lowercase()) {
                "og_kush" -> "hashish_manul_ferruginea"
                "purple_rider" -> "hashish_pakistan"
                else -> return false // Не должно произойти, но на всякий случай
            }
        
        // Проверяем выходной слот
        val output = inventory.getItem(SLOT_OUTPUT)
        if (output != null && output.type != Material.AIR && !isFiller(output) && !isPressButtonItem(output)) {
            // Выходной слот занят - silent fail
            return false
        }
        
        // Потребляем ровно 12 шишек из первых 12 входных слотов (качество может различаться, сорт один)
        var consumed = 0
        for (i in 0 until minOf(12, INPUT_SLOTS.size)) {
            if (consumed >= 12) break
            
            val slot = INPUT_SLOTS[i]
            val itemNullable = inventory.getItem(slot) ?: continue
            val item: ItemStack = itemNullable  // Explicit type for smart cast
            if (isValidHashishBud(item)) {
                val rawStrain = getStrain(item)
                val itemStrain = if (rawStrain != null) normalizeStrainForCheck(rawStrain) else null
                if (itemStrain == context.strain) {
                    val toConsume = minOf(item.amount, 12 - consumed)
                    consumed += toConsume
                    
                    if (item.amount > toConsume) {
                        item.amount -= toConsume
                        inventory.setItem(slot, item)
                    } else {
                        inventory.setItem(slot, null)
                    }
                }
            }
        }
        
        // Если не удалось потребить ровно 12, откатываем изменения (не должно произойти)
        if (consumed != 12) {
            return false
        }
        
        // Определяем финальное качество (возможен апгрейд по шансам)
        val finalQuality = if (context.nextQuality != null && Math.random() < context.upgradeChance) {
            context.nextQuality
        } else {
            context.baseQuality
        }
        
        // Создаем кирпич гашиша
        val brick = items.build(hashishId, 1)
        if (brick == null) {
            plugin.logger.warning("Brick Press: Failed to create hashish brick with ID: $hashishId")
            return false
        }
        
        // Проставляем качество и обновляем лор, чтобы сохранить редкость гашиша
        applyQualityMeta(brick, finalQuality)
        
        // Кладём в выходной слот, очищаем его перед этим
        inventory.setItem(SLOT_OUTPUT, null)
        inventory.setItem(SLOT_OUTPUT, brick)
        
            // Воспроизводим звук только при успехе
            player.playSound(player.location, Sound.BLOCK_PISTON_EXTEND, 1.0f, 1.0f)

            updatePressButton()
            return true
        }
    }
    
    /**
     * Добавляет качество в PDC и лор предмета
     */
    private fun applyQualityMeta(item: ItemStack, quality: Quality) {
        val meta = item.itemMeta ?: return
        meta.persistentDataContainer.set(qualityKey, PersistentDataType.STRING, quality.name)
        item.itemMeta = meta
        
        // Используем централизованную логику из реестра предметов для обновления всех плейсхолдеров {quality}
        items.updateLoreWithQualityAndPurity(item)
    }
    
    private fun qualityText(quality: Quality): String =
        MdCommand.getQualityDisplayNameForLore(quality)
    
    /**
     * Загружает предметы из данных пресса в инвентарь
     */
    private fun loadItems() {
        for (i in 0 until SIZE.coerceAtMost(pressData.items.size)) {
            val item = pressData.items[i]
            if (item != null && item.type != Material.AIR) {
                inventory.setItem(i, item.clone())
            }
        }
        setupGui() // Перерисовываем фон после загрузки
    }
    
    /**
     * Сохраняет содержимое инвентаря в данные пресса
     */
    fun saveItems() {
        val itemsList = mutableListOf<ItemStack?>()
        for (i in 0 until SIZE) {
            val item = inventory.getItem(i)
            if (item != null && item.type != Material.AIR && !isFiller(item) && !isPressButtonItem(item)) {
                itemsList.add(item.clone())
            } else {
                itemsList.add(null)
            }
        }
        // Обновляем данные пресса
        val updatedData = pressData.copy(items = itemsList)
        pressManager.updatePress(pressData.location, updatedData)
    }
    
    /**
     * Выкидывает все предметы из GUI в мир
     */
    fun dropAllItems() {
        val loc = pressData.location
        
        for (i in 0 until SIZE) {
            val item = inventory.getItem(i)
            if (item != null && item.type != Material.AIR && !isFiller(item)) {
                loc.world?.dropItemNaturally(loc, item.clone())
            }
        }
    }
    
    /**
     * Проверяет, является ли предмет фоновым заполнителем
     */
    private fun isFiller(item: ItemStack?): Boolean {
        if (item == null) return false
        if (item.type != Material.GRAY_STAINED_GLASS_PANE && item.type != Material.BLACK_STAINED_GLASS_PANE) return false
        val meta = item.itemMeta
        return meta != null && " " == meta.displayName
    }
    
    /**
     * Отправляет сообщение игроку об отсутствии лицензии
     */
    private fun sendNoLicenseMessage(player: Player) {
        val now = System.currentTimeMillis()
        val lastSent = licenseMessageCooldown[player.uniqueId] ?: 0L
        
        // Проверяем кулдаун
        if (now - lastSent < LICENSE_MESSAGE_COOLDOWN_MS) {
            return // Сообщение уже было отправлено недавно
        }
        
        // Обновляем время последней отправки
        licenseMessageCooldown[player.uniqueId] = now
        
        val msg = plugin.msg("machine.no_license")
        if (msg.isNotEmpty() && msg != "machine.no_license") {
            // Если сообщение содержит перенос строки, отправляем каждую строку отдельно
            if (msg.contains("\n")) {
                val lines = msg.split("\n").filter { it.isNotBlank() }
                for (line in lines) {
                    val cleanLine = line.trim()
                    if (cleanLine.isNotEmpty()) {
                        player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(cleanLine))
                    }
                }
            } else {
                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc(msg))
            }
        } else {
            // Fallback сообщение
            player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cХуан Букето все знает, чем вы занимаетесь."))
            player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&7Приобретите разрешение на варку этого вещества у картеля в &e/drugs &7раздел лицензии."))
        }
    }
}

