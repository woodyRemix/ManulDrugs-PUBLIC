package me.manulcraft.manuldrugs.v2.machines

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import net.md_5.bungee.api.chat.ClickEvent
import net.md_5.bungee.api.chat.ComponentBuilder
import net.md_5.bungee.api.chat.HoverEvent
import net.md_5.bungee.api.chat.hover.content.Text
import net.md_5.bungee.api.chat.TextComponent
import org.bukkit.Bukkit
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.AsyncPlayerChatEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Менеджер системы именования кастомных лекарств
 * 
 * Flow:
 * 1) Player clicks chat message
 * 2) Player types name in chat
 * 3) Validate against server rules
 * 4) Confirmation message: [Yes] [Rename]
 * 
 * Rules:
 * - Until name is confirmed, item MUST NOT be inserted into output slot
 * - If player disconnects or cancels, item is discarded
 * - First player to name a recipe becomes its author (per wipe)
 */
class CustomDrugNamingManager(
    private val plugin: ManulDrugsPlugin
) : Listener {
    
    private val pendingNaming = ConcurrentHashMap<UUID, PendingNaming>()
    private val recipeNames = ConcurrentHashMap<String, String>()
    private val recipeAuthorNames = ConcurrentHashMap<String, String>()
    private val recipeAuthorUuids = ConcurrentHashMap<String, String>()
    private val recipeCreatedAt = ConcurrentHashMap<String, Long>()
    private val recipeUpdatedAt = ConcurrentHashMap<String, Long>()
    private val recipeUpdatedByName = ConcurrentHashMap<String, String>()
    private val recipeUpdatedByUuid = ConcurrentHashMap<String, String>()
    private val recipeFile = plugin.dataFolder.resolve("mixing_recipes.yml")
    private val expectedFile = plugin.dataFolder.resolve("expected_custom_recipes.yml")
    private val expectedRecipeKeys = ConcurrentHashMap.newKeySet<String>()
    private val mixedComponentsKey = org.bukkit.NamespacedKey("manuldrugs", "mixed_components")
    private val namingTimeoutTicks = 20L * 60L * 3L // 3 минуты
    
    data class RecipeEntry(
        val key: String,
        val name: String,
        val authorName: String?,
        val authorUuid: String?,
        val createdAt: Long?,
        val updatedAt: Long?,
        val updatedByName: String?,
        val updatedByUuid: String?
    )
    
    data class PendingNaming(
        val item: ItemStack,
        val stationState: MixingStationState,
        val stage: NamingStage,
        var enteredName: String? = null,
        val recipeKey: String? = null,
        val baseDisplayName: String? = null
    )
    
    enum class NamingStage {
        WAITING_CLICK, // Ожидание клика по сообщению
        WAITING_NAME,  // Ожидание ввода имени
        WAITING_CONFIRM // Ожидание подтверждения
    }
    
    fun startNaming(player: Player, stationState: MixingStationState) {
        plugin.logger.info("startNaming вызван для игрока ${player.name}")
        val item = stationState.pendingNaming ?: run {
            plugin.logger.warning("startNaming: pendingNaming равен null для игрока ${player.name}")
            return
        }
        plugin.logger.info("startNaming: предмет найден, recipeKey=${stationState.pendingRecipeKey}, baseId=${stationState.pendingBaseDrugId}")
        
        val recipeKey = stationState.pendingRecipeKey
        val baseId = stationState.pendingBaseDrugId
        val baseDisplay = baseId?.let {
            plugin.items.build(it, 1)?.itemMeta?.displayName
                ?: plugin.substanceIndexV2.byItemId(it)?.displayName
        }
        
        pendingNaming[player.uniqueId] = PendingNaming(
            item = item.clone(),
            stationState = stationState,
            stage = NamingStage.WAITING_CLICK,
            enteredName = null,
            recipeKey = recipeKey,
            baseDisplayName = baseDisplay
        )
        
        // Шаг 1: сообщение + кликабельная кнопка
        val baseName = baseDisplay
            ?: plugin.items.build(plugin.items.readId(item) ?: "", 1)?.itemMeta?.displayName
            ?: (plugin.substanceIndexV2.byItemId(plugin.items.readId(item) ?: "")?.displayName ?: "Вещество")
        val components = getMixedComponentNames(item)
        val componentsText = if (components.isEmpty()) "" else components.joinToString(" + ")
        
        plugin.logger.info("startNaming: отправка сообщений игроку ${player.name}, baseName=$baseName")
        
        // Отправляем сообщения синхронно, чтобы гарантировать их доставку
        Bukkit.getScheduler().runTask(plugin, Runnable {
            try {
                player.sendMessage("")
                player.sendMessage(Color.cc("&6&l═════════════════════════════"))
                player.sendMessage(Color.cc("&6&l    НОВОЕ ВЕЩЕСТВО!"))
                player.sendMessage(Color.cc("&6&l═════════════════════════════"))
                player.sendMessage("")
                player.sendMessage(
                    Color.cc("&aПоздравляем! Вы создали новое вещество!")
                )
                player.sendMessage(
                    Color.cc("&7Вещество: &f$baseName${if (componentsText.isNotBlank()) " &7+ $componentsText" else ""}")
                )
                player.sendMessage("")
                player.sendMessage(Color.cc("&7Нажмите по сообщению ниже, чтобы придумать ему название:"))
                player.sendMessage("")
                
                val clickableMessage = TextComponent(Color.cc("&e&l[НАЖМИТЕ ЗДЕСЬ, ЧТОБЫ ПРИДУМАТЬ НАЗВАНИЕ]"))
                // В Minecraft команды в RUN_COMMAND ДОЛЖНЫ начинаться со слэша
                clickableMessage.clickEvent = ClickEvent(ClickEvent.Action.RUN_COMMAND, "/mixingnaming naming start")
                clickableMessage.hoverEvent = HoverEvent(HoverEvent.Action.SHOW_TEXT, Text(Color.cc("&aНажмите, чтобы начать процесс именования")))
                
                plugin.logger.info("startNaming: отправка кликабельного сообщения игроку ${player.name}")
                player.spigot().sendMessage(clickableMessage)
                
                player.sendMessage("")
                player.sendMessage(Color.cc("&6&l═════════════════════════════"))
                // Также отправляем текстовую подсказку на случай, если клик не работает
                //player.sendMessage(Color.cc("&7Или введите команду: &e/mixingnaming naming start"))
                
                plugin.logger.info("startNaming: все сообщения отправлены игроку ${player.name}")
            } catch (e: Exception) {
                plugin.logger.severe("Ошибка при отправке сообщений игроку ${player.name}: ${e.message}")
                e.printStackTrace()
            }
        })
        
        // Звук при показе сообщения (опционально, можно убрать если не нужен)
        player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.5f, 1.0f)
        
        plugin.logger.info("startNaming: все сообщения отправлены игроку ${player.name}")
        
        // Таймаут: если не успел назвать — продукт не выходит
        Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            val p = pendingNaming[player.uniqueId] ?: return@Runnable
            if (p.stage == NamingStage.WAITING_CONFIRM || p.stage == NamingStage.WAITING_NAME || p.stage == NamingStage.WAITING_CLICK) {
                cancelNaming(player, p)
            }
        }, namingTimeoutTicks)
    }
    
    @EventHandler
    fun onChat(event: AsyncPlayerChatEvent) {
        val player = event.player
        val pending = pendingNaming[player.uniqueId] ?: return
        
        if (pending.stage != NamingStage.WAITING_NAME) {
            plugin.logger.info("Игрок ${player.name} написал в чат, но стадия не WAITING_NAME (текущая: ${pending.stage})")
            return
        }
        
        event.isCancelled = true
        
        val name = event.message.trim()
        plugin.logger.info("Игрок ${player.name} ввел название: '$name', recipeKey: ${pending.recipeKey}")
        
        // Валидация имени (исключаем текущий recipeKey из проверки уникальности)
        if (!validateName(name, excludeRecipeKey = pending.recipeKey)) {
            // Проверяем, что именно не прошло валидацию
            if (name.length < 3 || name.length > 32) {
                player.sendMessage(Color.cc("&cНедопустимое имя! Используйте только буквы, цифры, пробелы, дефис и подчеркивание (3-32 символа)"))
            } else if (!name.matches(Regex("^[a-zA-Zа-яА-ЯёЁ0-9\\s_-]+$"))) {
                player.sendMessage(Color.cc("&cНедопустимое имя! Используйте только буквы, цифры, пробелы, дефис и подчеркивание (3-32 символа)"))
            } else {
                player.sendMessage(Color.cc("&cЭто название уже занято! Выберите другое название."))
            }
            return
        }
        
        // Сохраняем имя и переходим к подтверждению
        val updatedPending = pending.copy(stage = NamingStage.WAITING_CONFIRM, enteredName = name)
        pendingNaming[player.uniqueId] = updatedPending
        
        // Отправляем сообщение подтверждения
        player.sendMessage("")
        player.sendMessage(Color.cc("&7Выбранное название: &e$name"))
        
        val yesButton = TextComponent(Color.cc("&a[Да]"))
        yesButton.clickEvent = ClickEvent(ClickEvent.Action.RUN_COMMAND, "/mixingnaming naming confirm")
        yesButton.hoverEvent = HoverEvent(HoverEvent.Action.SHOW_TEXT, Text(Color.cc("&aПодтвердить название")))
        
        val renameButton = TextComponent(Color.cc("&e[Переназвать]"))
        renameButton.clickEvent = ClickEvent(ClickEvent.Action.RUN_COMMAND, "/mixingnaming naming rename")
        renameButton.hoverEvent = HoverEvent(HoverEvent.Action.SHOW_TEXT, Text(Color.cc("&eВвести другое название")))
        
        val cancelButton = TextComponent(Color.cc("&c[Отмена]"))
        cancelButton.clickEvent = ClickEvent(ClickEvent.Action.RUN_COMMAND, "/mixingnaming naming cancel")
        cancelButton.hoverEvent = HoverEvent(HoverEvent.Action.SHOW_TEXT, Text(Color.cc("&cОтменить процесс именования")))
        
        player.spigot().sendMessage(yesButton, TextComponent(" "), renameButton, TextComponent(" "), cancelButton)
        player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.5f, 1.0f)
    }
    
    fun handleCommand(player: Player, action: String) {
        plugin.logger.info("handleCommand вызван для игрока ${player.name}, действие: $action")
        val pending = pendingNaming[player.uniqueId] ?: run {
            plugin.logger.info("Нет активного процесса именования для игрока ${player.name}")
            player.sendMessage(Color.cc("&cНет активного процесса именования"))
            return
        }
        
        plugin.logger.info("Текущая стадия процесса именования: ${pending.stage}")
        
        when (action) {
            "start" -> {
                if (pending.stage != NamingStage.WAITING_CLICK) {
                    plugin.logger.info("Процесс уже запущен, стадия: ${pending.stage}")
                    player.sendMessage(Color.cc("&cПроцесс уже запущен"))
                    return
                }
                pendingNaming[player.uniqueId] = pending.copy(stage = NamingStage.WAITING_NAME)
                plugin.logger.info("Процесс именования запущен для игрока ${player.name}")
                player.sendMessage(Color.cc("&aНапишите в чат название вещества без кавычек. Если в названии содержится нарушение правил сервера, то вы получите наказание, а ваш авторский продукт будет удален."))
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 1.0f, 1.0f)
            }
            "confirm" -> {
                if (pending.stage != NamingStage.WAITING_CONFIRM) {
                    player.sendMessage(Color.cc("&cСначала введите название"))
                    return
                }
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 1.0f, 1.0f)
                // Имя уже сохранено в item, подтверждаем
                confirmNaming(player, pending)
            }
            "rename" -> {
                pendingNaming[player.uniqueId] = pending.copy(stage = NamingStage.WAITING_NAME)
                player.sendMessage(Color.cc("&aНапишите в чат название вещества без кавычек. Если в названии содержится нарушение правил сервера, то вы получите наказание, а ваш авторский продукт будет удален."))
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 1.0f, 1.0f)
            }
            "cancel" -> {
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 1.0f, 1.0f)
                cancelNaming(player, pending)
            }
        }
    }
    
    private fun confirmNaming(player: Player, pending: PendingNaming) {
        val item = pending.item.clone()
        val meta = item.itemMeta ?: return
        
        // Устанавливаем сохраненное имя
        val name = pending.enteredName ?: "Неименованное вещество"
        // Сохраняем имя рецепта, чтобы далее применялось автоматически
        pending.recipeKey?.let { key ->
            recipeNames[key] = name
            // Первый назвавший рецепт становится автором (перезапись запрещаем)
            if (!recipeAuthorNames.containsKey(key)) {
                recipeAuthorNames[key] = player.name
                recipeAuthorUuids[key] = player.uniqueId.toString()
                recipeCreatedAt[key] = System.currentTimeMillis()
            }
            recipeUpdatedAt[key] = System.currentTimeMillis()
            recipeUpdatedByName[key] = player.name
            recipeUpdatedByUuid[key] = player.uniqueId.toString()
            saveRecipeNames()
        }
        
        val base = pending.baseDisplayName ?: (meta.displayName ?: "Вещество")
        meta.setDisplayName(Color.cc("&r$base &f\"$name\""))
        
        item.itemMeta = meta
        
        // Обновляем лор под формат "Категория / Чистота / Смешано с"
        applyMixedLore(item)
        
        // Добавляем опыт за создание собственного продукта
        pending.stationState.pendingBaseDrugId?.let { drugId ->
            val cropItemFactory = plugin.cropItemFactory
            if (cropItemFactory != null) {
                val quality = cropItemFactory.getQuality(item)
                val purity = cropItemFactory.getPurity(item)
                plugin.cartel?.addMachineExperience(
                    player,
                    "mixing_station",
                    drugId,
                    quality,
                    purity,
                    isOwnProduct = true
                )
            }
        }
        
        pending.recipeKey?.let { key ->
            val author = recipeAuthorNames[key]
            if (!author.isNullOrBlank()) {
                val ru = plugin.config.getString("language", "ru") == "ru"
                appendAuthorToLore(item, author, ru)
            }
        }
        
        // Разблокируем выходной слот и размещаем предмет
        pending.stationState.outputLocked = false
        pending.stationState.pendingNaming = null
        pending.stationState.pendingNamingPlayer = null
        pending.stationState.pendingRecipeKey = null
        pending.stationState.pendingBaseDrugId = null
        pending.stationState.lastStateUpdate = System.currentTimeMillis()
        
        // Обновляем предмет в станции - ТЕПЕРЬ можно размещать
        pending.stationState.inv[MixingStationManager.SLOT_RESULT] = item
        
        // Синхронизируем открытые инвентари
        plugin.mixingStationManager?.let { manager ->
            val syncMethod = manager.javaClass.getDeclaredMethod("syncOpenInventories", 
                me.manulcraft.manuldrugs.v2.machines.MixingStationState::class.java)
            syncMethod.isAccessible = true
            syncMethod.invoke(manager, pending.stationState)
        }
        
        pendingNaming.remove(player.uniqueId)
        
        player.sendMessage(Color.cc("&aВы создали новое вещество &f${org.bukkit.ChatColor.stripColor(base) ?: base} &f\"$name\""))
        // Звук успешного создания
        player.playSound(player.location, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f)
    }
    
    private fun cancelNaming(player: Player, pending: PendingNaming) {
        // Удаляем предмет из станции
        pending.stationState.inv[MixingStationManager.SLOT_RESULT] = null
        pending.stationState.outputLocked = false
        pending.stationState.pendingNaming = null
        pending.stationState.pendingRecipeKey = null
        pending.stationState.pendingBaseDrugId = null
        
        pendingNaming.remove(player.uniqueId)
        
        player.sendMessage(Color.cc("&cПроцесс именования отменен или время вышло. Авторский продукт был удален."))
    }
    
    private fun validateName(name: String, excludeRecipeKey: String? = null): Boolean {
        // Проверка длины
        if (name.length < 3 || name.length > 32) {
            plugin.logger.info("Валидация имени не прошла: длина = ${name.length} (требуется 3-32)")
            return false
        }
        
        // Разрешаем только буквы, цифры, пробелы, дефис и подчеркивание
        // Используем правильное экранирование: дефис должен быть в конце или экранирован
        val regex = Regex("^[a-zA-Zа-яА-ЯёЁ0-9\\s_-]+$")
        if (!name.matches(regex)) {
            plugin.logger.info("Валидация имени не прошла: не соответствует regex. Имя: '$name'")
            return false
        }
        
        // Проверяем уникальность названия (case-insensitive)
        val nameLower = name.lowercase().trim()
        for ((key, existingName) in recipeNames) {
            // Пропускаем текущий рецепт (если переименовываем)
            if (key == excludeRecipeKey) continue
            val existingLower = existingName.lowercase().trim()
            if (existingLower == nameLower) {
                plugin.logger.info("Валидация имени не прошла: название '$name' уже занято (ключ: $key, существующее: '$existingName')")
                return false
            }
        }
        
        plugin.logger.info("Валидация имени прошла успешно: '$name'")
        return true
    }
    
    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        val pending = pendingNaming.remove(event.player.uniqueId) ?: return
        
        // Отменяем именование при выходе - удаляем предмет
        pending.stationState.inv[MixingStationManager.SLOT_RESULT] = null
        pending.stationState.outputLocked = false
        pending.stationState.pendingNaming = null
        pending.stationState.pendingNamingPlayer = null
        pending.stationState.lastStateUpdate = System.currentTimeMillis()
    }
    
    /**
     * Восстанавливает процесс именования после перезагрузки сервера
     */
    fun restoreNamingProcess(player: Player, state: MixingStationState) {
        if (state.outputLocked && state.pendingNaming != null && 
            state.pendingNamingPlayer == player.uniqueId) {
            // Восстанавливаем процесс именования
            val item = state.pendingNaming!!
            pendingNaming[player.uniqueId] = PendingNaming(
                item = item.clone(),
                stationState = state,
                stage = NamingStage.WAITING_CLICK,
                enteredName = null,
                recipeKey = state.pendingRecipeKey,
                baseDisplayName = state.pendingBaseDrugId?.let { plugin.substanceIndexV2.byItemId(it)?.displayName }
            )
            startNaming(player, state)
        }
    }
    
    fun getRecipeName(recipeKey: String): String? = recipeNames[recipeKey]
    fun getRecipeAuthorName(recipeKey: String): String? = recipeAuthorNames[recipeKey]
    fun getRecipeEntry(recipeKey: String): RecipeEntry? {
        val name = recipeNames[recipeKey] ?: return null
        return RecipeEntry(
            key = recipeKey,
            name = name,
            authorName = recipeAuthorNames[recipeKey],
            authorUuid = recipeAuthorUuids[recipeKey],
            createdAt = recipeCreatedAt[recipeKey],
            updatedAt = recipeUpdatedAt[recipeKey],
            updatedByName = recipeUpdatedByName[recipeKey],
            updatedByUuid = recipeUpdatedByUuid[recipeKey]
        )
    }
    
    fun listRecipeKeys(): List<String> = recipeNames.keys.toList().sorted()
    
    fun listRecipes(): List<RecipeEntry> =
        recipeNames.keys.mapNotNull { getRecipeEntry(it) }.sortedBy { it.key }
    
    fun renameRecipe(recipeKey: String, newName: String, editor: Player?): Boolean {
        val trimmed = newName.trim()
        // При переименовании исключаем текущий recipeKey из проверки уникальности
        if (!validateName(trimmed, excludeRecipeKey = recipeKey)) return false
        if (!recipeNames.containsKey(recipeKey)) return false
        recipeNames[recipeKey] = trimmed
        recipeUpdatedAt[recipeKey] = System.currentTimeMillis()
        if (editor != null) {
            recipeUpdatedByName[recipeKey] = editor.name
            recipeUpdatedByUuid[recipeKey] = editor.uniqueId.toString()
        }
        saveRecipeNames()
        return true
    }
    
    fun deleteRecipe(recipeKey: String): Boolean {
        if (!recipeNames.containsKey(recipeKey)) return false
        recipeNames.remove(recipeKey)
        recipeAuthorNames.remove(recipeKey)
        recipeAuthorUuids.remove(recipeKey)
        recipeCreatedAt.remove(recipeKey)
        recipeUpdatedAt.remove(recipeKey)
        recipeUpdatedByName.remove(recipeKey)
        recipeUpdatedByUuid.remove(recipeKey)
        saveRecipeNames()
        return true
    }
    
    fun setRecipeAuthor(recipeKey: String, authorName: String, authorUuid: String?, editor: Player?): Boolean {
        if (!recipeNames.containsKey(recipeKey)) return false
        recipeAuthorNames[recipeKey] = authorName
        if (!authorUuid.isNullOrBlank()) {
            recipeAuthorUuids[recipeKey] = authorUuid
        }
        recipeUpdatedAt[recipeKey] = System.currentTimeMillis()
        if (editor != null) {
            recipeUpdatedByName[recipeKey] = editor.name
            recipeUpdatedByUuid[recipeKey] = editor.uniqueId.toString()
        }
        saveRecipeNames()
        return true
    }
    
    fun setExpectedRecipeKey(recipeKey: String) {
        expectedRecipeKeys.add(recipeKey)
        saveExpected()
    }
    
    fun removeExpectedRecipeKey(recipeKey: String): Boolean {
        val ok = expectedRecipeKeys.remove(recipeKey)
        if (ok) saveExpected()
        return ok
    }
    
    fun listExpectedRecipeKeys(): List<String> = expectedRecipeKeys.toList().sorted()
    
    fun listMissingExpectedKeys(): List<String> =
        expectedRecipeKeys.filter { !recipeNames.containsKey(it) }.sorted()
    
    private fun loadRecipeNames() {
        if (!recipeFile.exists()) return
        val yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(recipeFile)
        val sec = yaml.getConfigurationSection("recipes") ?: return
        for (k in sec.getKeys(false)) {
            val name = sec.getString("$k.name") ?: continue
            recipeNames[k] = name
            val authorName = sec.getString("$k.authorName")
            val authorUuid = sec.getString("$k.authorUuid")
            if (!authorName.isNullOrBlank()) recipeAuthorNames[k] = authorName
            if (!authorUuid.isNullOrBlank()) recipeAuthorUuids[k] = authorUuid
            val createdAt = sec.getLong("$k.createdAt", 0L).takeIf { it > 0L }
            val updatedAt = sec.getLong("$k.updatedAt", 0L).takeIf { it > 0L }
            val updatedByName = sec.getString("$k.updatedByName")
            val updatedByUuid = sec.getString("$k.updatedByUuid")
            if (createdAt != null) recipeCreatedAt[k] = createdAt
            if (updatedAt != null) recipeUpdatedAt[k] = updatedAt
            if (!updatedByName.isNullOrBlank()) recipeUpdatedByName[k] = updatedByName
            if (!updatedByUuid.isNullOrBlank()) recipeUpdatedByUuid[k] = updatedByUuid
        }
    }
    
    private fun saveRecipeNames() {
        val yaml = org.bukkit.configuration.file.YamlConfiguration()
        for ((k, v) in recipeNames) {
            yaml.set("recipes.$k.name", v)
            recipeAuthorNames[k]?.let { yaml.set("recipes.$k.authorName", it) }
            recipeAuthorUuids[k]?.let { yaml.set("recipes.$k.authorUuid", it) }
            recipeCreatedAt[k]?.let { yaml.set("recipes.$k.createdAt", it) }
            recipeUpdatedAt[k]?.let { yaml.set("recipes.$k.updatedAt", it) }
            recipeUpdatedByName[k]?.let { yaml.set("recipes.$k.updatedByName", it) }
            recipeUpdatedByUuid[k]?.let { yaml.set("recipes.$k.updatedByUuid", it) }
        }
        runCatching { yaml.save(recipeFile) }
    }
    
    private fun loadExpected() {
        if (!expectedFile.exists()) return
        val yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(expectedFile)
        val list = yaml.getStringList("expected")
        for (k in list) {
            val key = k.trim()
            if (key.isNotEmpty()) expectedRecipeKeys.add(key)
        }
    }
    
    private fun saveExpected() {
        val yaml = org.bukkit.configuration.file.YamlConfiguration()
        yaml.set("expected", expectedRecipeKeys.toList().sorted())
        runCatching { yaml.save(expectedFile) }
    }
    
    init {
        loadRecipeNames()
        loadExpected()
    }
    
    private fun applyMixedLore(item: ItemStack) {
        val cropFactory = plugin.cropItemFactory ?: return
        val itemId = plugin.items.readId(item) ?: return
        val sub = plugin.substanceIndexV2.byItemId(itemId) ?: return
        val ru = plugin.config.getString("language", "ru") == "ru"
        
        val purity = cropFactory.getPurity(item)
        val quality = cropFactory.getQuality(item)
        val purityText = purity?.let { String.format("%.1f", it) } ?: "?"
        
        val componentIds = runCatching {
            val m = item.itemMeta ?: return@runCatching emptyList<String>()
            val raw = m.persistentDataContainer.get(mixedComponentsKey, org.bukkit.persistence.PersistentDataType.STRING) ?: return@runCatching emptyList<String>()
            raw.split(";").mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }.distinct().sorted()
        }.getOrElse { emptyList() }
        
        val lore = mutableListOf<String>()
        val category = sub.category ?: (if (ru) "Другое" else "Other")
        lore.add(Color.cc("&7${if (ru) "Категория" else "Category"}: &f$category"))
        lore.add(Color.cc("&7${if (ru) "Чистота" else "Purity"}: &b$purityText% &7/ ${formatQualityDisplay(quality)}"))
        
        if (componentIds.isNotEmpty()) {
            lore.add("")
            lore.add(Color.cc("&7${if (ru) "Смешано с" else "Mixed with"}:"))
            for (cid in componentIds) {
                val display = plugin.items.build(cid, 1)?.itemMeta?.displayName
                val clean = display?.let { org.bukkit.ChatColor.stripColor(it) } ?: cid
                lore.add(Color.cc("&7- &f$clean"))
            }
        }
        
        val m = item.itemMeta ?: return
        m.lore = lore
        item.itemMeta = m
    }

    private fun getMixedComponentNames(item: ItemStack): List<String> {
        val ids = runCatching {
            val m = item.itemMeta ?: return@runCatching emptyList<String>()
            val raw = m.persistentDataContainer.get(mixedComponentsKey, org.bukkit.persistence.PersistentDataType.STRING) ?: return@runCatching emptyList<String>()
            raw.split(";").mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }.distinct().sorted()
        }.getOrElse { emptyList() }

        return ids.map { cid ->
            val display = plugin.items.build(cid, 1)?.itemMeta?.displayName
            (display?.let { org.bukkit.ChatColor.stripColor(it) } ?: cid)
        }
    }
    
    private fun appendAuthorToLore(item: ItemStack, authorName: String, ru: Boolean) {
        val meta = item.itemMeta ?: return
        val lore = (meta.lore?.toMutableList() ?: mutableListOf())
        // вставляем после первых 2 строк (Категория/Чистота), если они есть
        val line = Color.cc("&7${if (ru) "Автор" else "Author"}: &f$authorName")
        val idx = if (lore.size >= 2) 2 else lore.size
        lore.add(idx, line)
        meta.lore = lore
        item.itemMeta = meta
    }

    private fun formatQualityDisplay(quality: Quality): String {
        return when (quality) {
            Quality.LQ -> "${org.bukkit.ChatColor.RED}${quality.displayName()}"
            Quality.MQ -> "${org.bukkit.ChatColor.YELLOW}${quality.displayName()}"
            Quality.HQ -> "${org.bukkit.ChatColor.GREEN}${quality.displayName()}"
            Quality.LEGENDARY -> Color.cc("&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е")
        }
    }
}

