package me.manulcraft.manuldrugs.v2.cartel

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import org.bukkit.Sound
import org.bukkit.entity.Player
import java.util.*

/**
 * Система диалогов картеля
 */
class CartelDialogs(
    private val cartelManager: CartelManager,
    private val plugin: ManulDrugsPlugin? = null
) {
    
    enum class DialogState {
        START, // Стартовый диалог
        NOT_UNDERSTAND, // [1] Я ничего не понял
        WANT_PURCHASE, // [2] Хочу приобрести все для производства
        WANT_COOK, // [3] Я хочу начать варить
        HAVE_MONEY_SHOP, // [4] У меня есть деньги (для магазина)
        HAVE_MONEY_LICENSE, // [5] Деньги есть у меня (для лицензии)
        RETURNING_PLAYER, // Игрок возвращается
        HELP_COOK, // [1] Не подскажите, как начать варить?
        RANK_UP // Игрок прокачался на ранг
    }

    /**
     * Показать диалог игроку
     */
    fun showDialog(player: Player, state: DialogState, drugName: String? = null, rank: String? = null, qualityLevel: String? = null) {
        val playerName = player.name
        val data = cartelManager.getPlayerData(player.uniqueId)
        val isFirstTime = data.licenses.isEmpty() && data.currentOrder == null

        // Если plugin доступен, показываем GUI, иначе старый способ через сообщения
        if (plugin != null) {
            when (state) {
                DialogState.START -> {
                    if (isFirstTime) {
                        showStartDialogGui(player, playerName)
                    } else {
                        showReturningDialogGui(player)
                    }
                }
                DialogState.NOT_UNDERSTAND -> showNotUnderstandDialogGui(player)
                DialogState.WANT_PURCHASE -> showWantPurchaseDialogGui(player)
                DialogState.WANT_COOK -> showWantCookDialogGui(player)
                DialogState.HAVE_MONEY_SHOP -> showHaveMoneyShopDialog(player) // Без вариантов ответа
                DialogState.HAVE_MONEY_LICENSE -> showHaveMoneyLicenseDialog(player) // Без вариантов ответа
                DialogState.RETURNING_PLAYER -> showReturningDialogGui(player)
                DialogState.HELP_COOK -> showHelpCookDialog(player) // Без вариантов ответа
                DialogState.RANK_UP -> showRankUpDialogGui(player, drugName ?: "", rank ?: "", qualityLevel ?: "")
            }
        } else {
            // Старый способ через сообщения (для обратной совместимости)
            when (state) {
                DialogState.START -> {
                    if (isFirstTime) {
                        showStartDialog(player, playerName)
                    } else {
                        showReturningDialog(player)
                    }
                }
                DialogState.NOT_UNDERSTAND -> showNotUnderstandDialog(player)
                DialogState.WANT_PURCHASE -> showWantPurchaseDialog(player)
                DialogState.WANT_COOK -> showWantCookDialog(player)
                DialogState.HAVE_MONEY_SHOP -> showHaveMoneyShopDialog(player)
                DialogState.HAVE_MONEY_LICENSE -> showHaveMoneyLicenseDialog(player)
                DialogState.RETURNING_PLAYER -> showReturningDialog(player)
                DialogState.HELP_COOK -> showHelpCookDialog(player)
                DialogState.RANK_UP -> showRankUpDialog(player, drugName ?: "", rank ?: "", qualityLevel ?: "")
            }
        }
    }

    private fun showStartDialog(player: Player, playerName: String) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7Hola, $playerName. Estoy oyendo… Что привело тебя к картель El Manulo? Говори, но думай antes de abrar la boca."))
        player.sendMessage("")
        player.sendMessage(Color.cc("&e[1] &7Я ничего не понял"))
        player.sendMessage(Color.cc("&e[2] &7Хочу приобрести все для производства"))
        player.sendMessage(Color.cc("&e[3] &7Я хочу начать варить"))
    }

    private fun showNotUnderstandDialog(player: Player) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7Хе-хе... Я спросил, ми амиго, чего ты хочешь от меня? От Эль Мануло. Торговать? Работать? Или просто смерть ищешь? Говори понятнее."))
        player.sendMessage("")
        player.sendMessage(Color.cc("&e[2] &7Хочу приобрести все для производства"))
        player.sendMessage(Color.cc("&e[3] &7Я хочу начать варить"))
    }

    private fun showWantPurchaseDialog(player: Player) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7Хочешь всё? Это очень... амбициозно, амиго. Но Эль Мануло не торгует корзиной для покупок. Мы продаём уверенность. Рецепты, оборудование, сырьё... Это дорогой пасьет. ¿Estás listo para pagar? Ты готов платить?"))
        player.sendMessage("")
        player.sendMessage(Color.cc("&e[4] &7У меня есть деньги"))
    }

    private fun showWantCookDialog(player: Player) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7¿En serio? Серьёзно? Хочешь варить... Это мило. Все хотят. Но чтобы варить под крылом Эль Мануло, нужно сначала купить... входной билет. Деньги, амиго. Без этого твоя лаборатория — просто дыра в стене. Готов платить?"))
        player.sendMessage("")
        player.sendMessage(Color.cc("&e[5] &7Деньги есть у меня"))
    }

    private fun showHaveMoneyShopDialog(player: Player) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7А, вот это меняет дело! Деньги — это лучший язык, амиго! С ними ты получаешь ключ ко всему: от чистого псевдоэфедрина до лаборатории под ключ. Скажи, что тебе нужно — оборудование, сырьё, рецептура? У нозотрос есть тодо."))
        player.sendMessage("")
        player.sendMessage(Color.cc("&e[Я хочу посмотреть ассортимент] &7Используй: &f/md cartel shop"))
    }

    private fun showHaveMoneyLicenseDialog(player: Player) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7А, динеро! ¡Qué bien! Но это просто бумага, пока ты не понял правил. Правило первое: плати за вход. 100 тенге. Один раз. Дальше — работаешь. Не платишь... Мои ребята очень творчески подходят к должникам. Рекомендую не проверять."))
        player.sendMessage("")
        player.sendMessage(Color.cc("&e[Начать работу с картелем] &7Используй: &f/md cartel license"))
    }

    private fun showReturningDialog(player: Player) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7Ты снова здесь. Наш договор в силе. Твоя жизнь — в наших руках. Надеюсь, ты не заставишь нас напомнить тебе об этом... неприятным способом. Что ты хочешь?"))
        player.sendMessage("")
        player.sendMessage(Color.cc("&e[1] &7Не подскажите, как начать варить?"))
        player.sendMessage(Color.cc("&e[2] &7Хочу приобрести все для производства"))
        player.sendMessage(Color.cc("&e[3] &7Хочу заплатить за разрешение"))
    }
    
    private fun showHelpCookDialog(player: Player) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7Ах, кломо, ты хочешь, чтобы я тебе рецептик выписал? ¡Ольвидало! Всё, что можно знать, лежит на wiki.manulcraft.ru/features/drugs. Если не разберёшься — значит, ты просто недостаточно умен для этого бизнеса."))
    }

    private fun showRankUpDialog(player: Player, drugName: String, rank: String, qualityLevel: String) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7Ты сделал шаг, амиго. Теперь ты $rank, а твой $drugName — $qualityLevel. Это начало. Раз в неделю мы будем забирать твой товар. Показывай стабильность — и, возможно, получишь шанс на рост. Но помни: наше терпение кончается быстрее, чем твоё сырьё."))
        player.sendMessage("")
        player.sendMessage(Color.cc("&e[2] &7Хочу приобрести все для производства"))
        player.sendMessage(Color.cc("&e[3] &7Хочу заплатить за разрешение"))
    }

    /**
     * Показать сообщение после покупки лицензии
     */
    fun showLicensePurchasedMessage(player: Player, drugName: String) {
        player.sendMessage(Color.cc("&8[&cEl Manulo&8] &fХуян Букето:"))
        player.sendMessage(Color.cc("&7Разрешаем тебе варить $drugName. Правила просты: плати, молчи, не вмешивайся. Нарушишь одно — останешься без пальцев. Нарушишь два — без головы. ¿Компрэндес? Сейчас можешь идти."))
    }

    /**
     * Показать сообщение о заказе
     */
    fun showOrderMessage(player: Player, order: CartelOrder, drugName: String) {
        val messages = listOf(
            "Заказ №${order.orderId}. Партия $drugName ${order.amount} шт. Рекомендуемая чистота: ${order.requiredPurity}%.",
            "Заказ №${order.orderId}. Oye, aprendiz. На этой неделе твоя очередь. Готовь ${order.amount} единиц $drugName. Рекомендуем чистоту: ${order.requiredPurity}%. Не заставляй нас ждать.",
            "Заказ №${order.orderId}. Нам нужен $drugName ${order.amount} шт. Рекомендуемая чистота: ${order.requiredPurity}%. Ждем ${formatDeadline(order.deadline)}."
        )
        
        player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 1.0f)
        player.sendMessage(Color.cc("&8[&cEl Manulo &7-> &fЯ&8]"))
        player.sendMessage(Color.cc("&7${messages.random()}"))
        player.sendMessage(Color.cc("&7Наш человек тебя ждет на координатах &e-25 36 &7Локация:"))
        player.sendMessage(Color.cc("&7Спавн. Не подведи. Последствия будут очень дорогими."))
    }

    /**
     * Показать сообщение о прокачке ранга
     */
    fun showRankUpNotification(player: Player) {
        val messages = listOf(
            "Твой продукт стал заметен. Приходи — обсудим твой рост. Не заставляй ждать.",
            "Босс видел твои цифры. Говорит, пора расти. Ждём тебя на точке. Не откладывай — у роста короткое окно. И да... приходи с пустой головой и полными карманами.",
            "Ваше производство достигло уровня, требующего обсуждения условий расширения. Явка обязательна. Адрес знаете. Время - как можно быстрее."
        )
        
        player.sendMessage(Color.cc("&8[&cEl Manulo &7-> &fЯ&8]"))
        player.sendMessage(Color.cc("&7${messages.random()}"))
    }

    private fun formatDeadline(timestamp: Long): String {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = timestamp
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val month = calendar.get(Calendar.MONTH) + 1
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        return "$day.$month $hour:${String.format("%02d", minute)}"
    }
    
    // ========== GUI методы ==========
    
    private fun showStartDialogGui(player: Player, playerName: String) {
        val dialogText = "Hola, $playerName. Estoy oyendo… Что привело тебя к картель El Manulo? Говори, но думай antes de abrar la boca."
        val options = listOf(
            CartelDialogGui.DialogOption(1, "Я ничего не понял", 1),
            CartelDialogGui.DialogOption(2, "Хочу приобрести все для производства", 2),
            CartelDialogGui.DialogOption(3, "Я хочу начать варить", 3)
        )
        val gui = CartelDialogGui(plugin!!, cartelManager, player, DialogState.START, "Хуян Букето", dialogText, options)
        gui.open()
    }
    
    private fun showNotUnderstandDialogGui(player: Player) {
        val dialogText = "Хе-хе... Я спросил, ми амиго, чего ты хочешь от меня? От Эль Мануло. Торговать? Работать? Или просто смерть ищешь? Говори понятнее."
        val options = listOf(
            CartelDialogGui.DialogOption(2, "Хочу приобрести все для производства", 2),
            CartelDialogGui.DialogOption(3, "Я хочу начать варить", 3)
        )
        val gui = CartelDialogGui(plugin!!, cartelManager, player, DialogState.NOT_UNDERSTAND, "Хуян Букето", dialogText, options)
        gui.open()
    }
    
    private fun showWantPurchaseDialogGui(player: Player) {
        val dialogText = "Хочешь всё? Это очень... амбициозно, амиго. Но Эль Мануло не торгует корзиной для покупок. Мы продаём уверенность. Рецепты, оборудование, сырьё... Это дорогой пасьет. ¿Estás listo para pagar? Ты готов платить?"
        val options = listOf(
            CartelDialogGui.DialogOption(4, "У меня есть деньги", 4)
        )
        val gui = CartelDialogGui(plugin!!, cartelManager, player, DialogState.WANT_PURCHASE, "Хуян Букето", dialogText, options)
        gui.open()
    }
    
    private fun showWantCookDialogGui(player: Player) {
        val dialogText = "¿En serio? Серьёзно? Хочешь варить... Это мило. Все хотят. Но чтобы варить под крылом Эль Мануло, нужно сначала купить... входной билет. Деньги, амиго. Без этого твоя лаборатория — просто дыра в стене. Готов платить?"
        val options = listOf(
            CartelDialogGui.DialogOption(5, "Деньги есть у меня", 5)
        )
        val gui = CartelDialogGui(plugin!!, cartelManager, player, DialogState.WANT_COOK, "Хуян Букето", dialogText, options)
        gui.open()
    }
    
    private fun showReturningDialogGui(player: Player) {
        val dialogText = "Ты снова здесь. Наш договор в силе. Твоя жизнь — в наших руках. Надеюсь, ты не заставишь нас напомнить тебе об этом... неприятным способом. Что ты хочешь?"
        val options = listOf(
            CartelDialogGui.DialogOption(1, "Не подскажите, как начать варить?", 1),
            CartelDialogGui.DialogOption(2, "Хочу приобрести все для производства", 2),
            CartelDialogGui.DialogOption(3, "Хочу заплатить за разрешение", 3)
        )
        val gui = CartelDialogGui(plugin!!, cartelManager, player, DialogState.RETURNING_PLAYER, "Хуян Букето", dialogText, options)
        gui.open()
    }
    
    private fun showRankUpDialogGui(player: Player, drugName: String, rank: String, qualityLevel: String) {
        val dialogText = "Ты сделал шаг, амиго. Теперь ты $rank, а твой $drugName — $qualityLevel. Это начало. Раз в неделю мы будем забирать твой товар. Показывай стабильность — и, возможно, получишь шанс на рост. Но помни: наше терпение кончается быстрее, чем твоё сырьё."
        val options = listOf(
            CartelDialogGui.DialogOption(2, "Хочу приобрести все для производства", 2),
            CartelDialogGui.DialogOption(3, "Хочу заплатить за разрешение", 3)
        )
        val gui = CartelDialogGui(plugin!!, cartelManager, player, DialogState.RANK_UP, "Хуян Букето", dialogText, options)
        gui.open()
    }
}

