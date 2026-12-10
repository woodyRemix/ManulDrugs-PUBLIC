package me.manulcraft.manuldrugs.v2.cartel

import java.util.UUID

/**
 * Лицензия на варку лекарства для картеля
 */
data class CartelLicense(
    val drugId: String, // ID лекарства (например, "cocaine", "meth")
    val level: Int = 0, // Уровень лицензии (0 = Дилетант, 1 = Ученик, 2 = Варщик, 3 = Мастер)
    val purchasedAt: Long = System.currentTimeMillis(),
    val nextPaymentDue: Long = System.currentTimeMillis() + (7 * 24 * 60 * 60 * 1000L), // Дата следующей оплаты (через неделю после покупки)
    val experience: Double = 0.0 // Опыт для этого наркотика (для повышения ранга)
)

/**
 * Заказ от картеля
 */
data class CartelOrder(
    val orderId: String, // Уникальный ID заказа
    val playerUuid: UUID,
    val drugId: String, // ID лекарства
    val amount: Int, // Количество
    val requiredPurity: Int, // Требуемая чистота (0-100)
    val deadline: Long, // Время дедлайна (timestamp)
    val pickupLocation: String, // Координаты вывоза (например, "1415 -34 -525")
    val status: OrderStatus = OrderStatus.PENDING,
    val completedAt: Long? = null,
    val paymentReceived: Boolean = false
) {
    enum class OrderStatus {
        PENDING, // Ожидает выполнения
        COMPLETED, // Выполнен
        EXPIRED // Просрочен
    }
}

/**
 * Ранг игрока в картеле
 */
data class CartelRank(
    val level: Int = 0, // 0 = нет ранга, 1-3 = уровни
    val drugId: String? = null, // Для какого лекарства ранг
    val qualityLevel: String? = null // Качество ранга
)

/**
 * Данные игрока в картеле
 */
data class CartelPlayerData(
    val uuid: UUID,
    val licenses: MutableList<CartelLicense> = mutableListOf(),
    val currentOrder: CartelOrder? = null,
    val rank: CartelRank = CartelRank(),
    val lastOrderTime: Long = 0, // Время последнего заказа
    val totalOrdersCompleted: Int = 0,
    val pendingRankUpDialog: Boolean = false, // Флаг для показа диалога прокачки ранга при следующем взаимодействии с NPC
    val growerLevel: Int = 0, // Уровень гровера (0 = нет уровня, 1+ = уровни)
    val growerExperience: Double = 0.0 // Опыт гровера (для повышения уровня)
)

