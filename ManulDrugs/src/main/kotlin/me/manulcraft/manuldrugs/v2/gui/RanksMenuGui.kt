package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.cartel.CartelManager
import me.manulcraft.manuldrugs.v2.cartel.CartelLicense
import me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRankManager
import me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRank
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import java.util.*

/**
 * GUI для отображения рангов наркотиков
 */
class RanksMenuGui(
    private val plugin: ManulDrugsPlugin,
    private val cartelManager: CartelManager?,
    private val growerRankManager: GrowerRankManager?
) : Listener {
    
    private class Holder : InventoryHolder {
        lateinit var inv: Inventory
        override fun getInventory(): Inventory = inv
    }
    
    private val config = RanksMenuConfig(plugin)
    
    fun open(player: Player, page: Int = 1) {
        val holder = Holder()
        val title = config.getTitle(player.name, page)
        val inv = Bukkit.createInventory(holder, 54, Color.cc(title))
        holder.inv = inv
        
        // Заполняем фон серым стеклом
        fillBackground(inv)
        
        // Отображаем страницу
        when (page) {
            1 -> renderPage1(inv, player)
            2 -> renderPage2(inv, player)
        }
        
        // Размещаем навигацию (стрелки и назад)
        placeNavigation(inv, page)
        
        player.openInventory(inv)
    }
    
    private fun fillBackground(inv: Inventory) {
        val glass = ItemStack(Material.GRAY_STAINED_GLASS_PANE)
        val meta = glass.itemMeta
        meta?.setDisplayName(" ")
        glass.itemMeta = meta
        
        val fillerSlots = listOf(0, 2, 4, 6, 8, 9, 11, 13, 15, 17, 18, 20, 22, 24, 26, 27, 29, 31, 33, 35, 36, 38, 40, 42, 44, 46, 47, 48, 50, 51, 52)
        for (slot in fillerSlots) {
            inv.setItem(slot, glass.clone())
        }
    }
    
    private fun renderPage1(inv: Inventory, player: Player) {
        val playerData = cartelManager?.getPlayerData(player.uniqueId)
        
        // Иконки наркотиков
        placeDrugIcon(inv, 1, Material.GREEN_DYE, 1004, "marijuana", player, playerData)
        placeDrugIcon(inv, 3, Material.GREEN_DYE, 1001, "cocaine", player, playerData) // Кокаин + Крэк
        placeDrugIcon(inv, 5, Material.LIGHT_GRAY_DYE, 1002, "heroin", player, playerData)
        placeDrugIcon(inv, 7, Material.LIGHT_GRAY_DYE, 1001, "amphetamine", player, playerData)
        
        // Ранги для марихуаны (используем growerRank вместо license)
        val marijuanaLevel = growerRankManager?.getGrowerRank(player.uniqueId)?.level ?: 0
        placeRankIcon(inv, 10, 0, "marijuana", marijuanaLevel, player, playerData)
        placeRankIcon(inv, 12, 0, "cocaine", playerData?.licenses?.find { it.drugId == "cocaine" || it.drugId == "crack" }?.level ?: 0, player, playerData)
        placeRankIcon(inv, 14, 0, "heroin", playerData?.licenses?.find { it.drugId == "heroin" }?.level ?: 0, player, playerData)
        placeRankIcon(inv, 16, 0, "amphetamine", playerData?.licenses?.find { it.drugId == "amphetamine" }?.level ?: 0, player, playerData)
        
        // Ранг 1 марихуаны
        placeRankIcon(inv, 19, 1, "marijuana", marijuanaLevel, player, playerData, "marijuana_1")
        
        // Ранги 1 для других наркотиков
        placeRankIcon(inv, 21, 1, "cocaine", playerData?.licenses?.find { it.drugId == "cocaine" || it.drugId == "crack" }?.level ?: 0, player, playerData)
        placeRankIcon(inv, 23, 1, "heroin", playerData?.licenses?.find { it.drugId == "heroin" }?.level ?: 0, player, playerData)
        placeRankIcon(inv, 25, 1, "amphetamine", playerData?.licenses?.find { it.drugId == "amphetamine" }?.level ?: 0, player, playerData)
        
        // Ранг 2 марихуаны
        placeRankIcon(inv, 28, 2, "marijuana", marijuanaLevel, player, playerData, "marijuana_2")
        
        // Ранги 2 для других наркотиков
        placeRankIcon(inv, 30, 2, "cocaine", playerData?.licenses?.find { it.drugId == "cocaine" || it.drugId == "crack" }?.level ?: 0, player, playerData, "cocaine_2")
        placeRankIcon(inv, 32, 2, "heroin", playerData?.licenses?.find { it.drugId == "heroin" }?.level ?: 0, player, playerData, "heroin_2")
        placeRankIcon(inv, 34, 2, "amphetamine", playerData?.licenses?.find { it.drugId == "amphetamine" }?.level ?: 0, player, playerData, "amphetamine_2")
        
        // Ранг 3 марихуаны
        placeRankIcon(inv, 37, 3, "marijuana", marijuanaLevel, player, playerData, "marijuana_3")
        
        // Ранги 3 для других наркотиков
        placeRankIcon(inv, 39, 3, "cocaine", playerData?.licenses?.find { it.drugId == "cocaine" || it.drugId == "crack" }?.level ?: 0, player, playerData, "cocaine_3")
        placeRankIcon(inv, 41, 3, "heroin", playerData?.licenses?.find { it.drugId == "heroin" }?.level ?: 0, player, playerData, "heroin_3")
        placeRankIcon(inv, 43, 3, "amphetamine", playerData?.licenses?.find { it.drugId == "amphetamine" }?.level ?: 0, player, playerData, "amphetamine_3")
    }
    
    private fun renderPage2(inv: Inventory, player: Player) {
        val playerData = cartelManager?.getPlayerData(player.uniqueId)
        
        // Иконки наркотиков
        val methamphetamineLevel = playerData?.licenses?.find { it.drugId == "methamphetamine" }?.level ?: 0
        val isHeisenberg = methamphetamineLevel >= 3
        
        placeDrugIcon(inv, 1, if (isHeisenberg) Material.BLUE_DYE else Material.WHITE_DYE, if (isHeisenberg) 1001 else 1018, "mephedrone", player, playerData)
        placeDrugIcon(inv, 3, Material.WHITE_DYE, 1001, "alpha_pvp", player, playerData)
        placeDrugIcon(inv, 5, Material.WHITE_DYE, 1017, "methamphetamine", player, playerData)
        placeDrugIcon(inv, 7, Material.ORANGE_DYE, 1001, "mdma", player, playerData)
        
        // Ранги 0
        placeRankIcon(inv, 10, 0, "mephedrone", playerData?.licenses?.find { it.drugId == "mephedrone" }?.level ?: 0, player, playerData)
        placeRankIcon(inv, 12, 0, "alpha_pvp", playerData?.licenses?.find { it.drugId == "alpha_pvp" }?.level ?: 0, player, playerData)
        placeRankIcon(inv, 14, 0, "methamphetamine", methamphetamineLevel, player, playerData)
        placeRankIcon(inv, 16, 0, "mdma", playerData?.licenses?.find { it.drugId == "mdma" }?.level ?: 0, player, playerData)
        
        // Ранги 1
        placeRankIcon(inv, 19, 1, "mephedrone", playerData?.licenses?.find { it.drugId == "mephedrone" }?.level ?: 0, player, playerData)
        placeRankIcon(inv, 21, 1, "alpha_pvp", playerData?.licenses?.find { it.drugId == "alpha_pvp" }?.level ?: 0, player, playerData)
        placeRankIcon(inv, 23, 1, "methamphetamine", methamphetamineLevel, player, playerData)
        placeRankIcon(inv, 25, 1, "mdma", playerData?.licenses?.find { it.drugId == "mdma" }?.level ?: 0, player, playerData)
        
        // Ранги 2
        placeRankIcon(inv, 28, 2, "mephedrone", playerData?.licenses?.find { it.drugId == "mephedrone" }?.level ?: 0, player, playerData, "mephedrone_2")
        placeRankIcon(inv, 30, 2, "alpha_pvp", playerData?.licenses?.find { it.drugId == "alpha_pvp" }?.level ?: 0, player, playerData, "alpha_pvp_2")
        placeRankIcon(inv, 32, 2, "methamphetamine", methamphetamineLevel, player, playerData, "methamphetamine_2")
        placeRankIcon(inv, 34, 2, "mdma", playerData?.licenses?.find { it.drugId == "mdma" }?.level ?: 0, player, playerData, "mdma_2")
        
        // Ранги 3
        placeRankIcon(inv, 37, 3, "mephedrone", playerData?.licenses?.find { it.drugId == "mephedrone" }?.level ?: 0, player, playerData, "mephedrone_3")
        placeRankIcon(inv, 39, 3, "alpha_pvp", playerData?.licenses?.find { it.drugId == "alpha_pvp" }?.level ?: 0, player, playerData, "alpha_pvp_3")
        placeRankIcon(inv, 41, 3, "methamphetamine", methamphetamineLevel, player, playerData, "methamphetamine_3")
        placeRankIcon(inv, 43, 3, "mdma", playerData?.licenses?.find { it.drugId == "mdma" }?.level ?: 0, player, playerData, "mdma_3")
    }
    
    private fun placeDrugIcon(inv: Inventory, slot: Int, material: Material, modelData: Int, drugId: String, player: Player, playerData: me.manulcraft.manuldrugs.v2.cartel.CartelPlayerData?) {
        val item = ItemStack(material)
        val meta = item.itemMeta
        meta?.setCustomModelData(modelData)
        
        val drugConfig = config.getDrugConfig(drugId)
        val displayName = drugConfig?.name ?: getDrugDisplayName(drugId)
        meta?.setDisplayName(" ")
        
        val lore = mutableListOf<String>()
        lore.add(Color.cc("&x&f&8&c&b&5&7&l$displayName"))
        lore.add(" ")
        
        // Нормализуем drugId для поиска лицензии (используем ту же логику, что и в RecipeMatcher)
        // ВАЖНО: Проверяем более специфичные случаи ПЕРВЫМИ (например, "methamphetamine" перед "amphetamine")
        val normalizedDrugId = when {
            drugId.contains("methamphetamine") || (drugId.contains("meth") && !drugId.contains("amphetamine")) -> "methamphetamine"
            drugId.contains("cocaine") || drugId.contains("coca") -> "cocaine"
            drugId.contains("crack") -> "crack"
            drugId.contains("heroin") -> "heroin"
            drugId.contains("amphetamine") || drugId.contains("amph") -> "amphetamine"
            drugId.contains("mephedrone") || drugId.contains("meph") -> "mephedrone"
            drugId.contains("alpha_pvp") || drugId.contains("alpha") -> "alpha_pvp"
            drugId.contains("mdma") -> "mdma"
            else -> drugId
        }
        
        // Получаем текущий ранг игрока для этого наркотика
        val license = when (normalizedDrugId) {
            "cocaine" -> playerData?.licenses?.find { it.drugId == "cocaine" || it.drugId == "crack" }
            "marijuana" -> {
                // Для марихуаны используем гровер ранг (опыт гровера хранится отдельно)
                val growerRank = growerRankManager?.getGrowerRank(player.uniqueId)
                // Создаем фиктивную лицензию для марихуаны на основе гровер ранга
                if (growerRank != null) {
                    val playerData = cartelManager?.getPlayerData(player.uniqueId)
                    CartelLicense(drugId = "marijuana", level = growerRank.level, experience = playerData?.growerExperience ?: 0.0)
                } else null
            }
            else -> playerData?.licenses?.find { it.drugId == normalizedDrugId }
        }
        
        val currentLevel = license?.level ?: 0
        val rankName = if (normalizedDrugId == "marijuana") {
            // Для марихуаны используем GrowerRank
            val growerRank = growerRankManager?.getGrowerRank(player.uniqueId)
            growerRank?.displayName ?: "Дилетант"
        } else {
            cartelManager?.getBrewerRankName(normalizedDrugId, currentLevel) ?: "Дилетант"
        }
        
        lore.add(Color.cc("&fВаш текущий ранг: &e$rankName"))
        
        val requiredExp = if (normalizedDrugId == "marijuana") {
            // Для марихуаны используем формулу гровера: (level + 1) * 10
            if (currentLevel >= 3) -1 else (currentLevel + 1) * 10
        } else {
            cartelManager?.getRequiredExperienceForNextLevel(currentLevel) ?: -1
        }

        // Получаем текущий опыт
        val currentExp = if (normalizedDrugId == "marijuana") {
            cartelManager?.getPlayerData(player.uniqueId)?.growerExperience ?: 0.0
        } else {
            cartelManager?.getDrugExperience(player.uniqueId, normalizedDrugId) ?: 0.0
        }
        
        if (license == null) {
            // Нет лицензии
            lore.add(Color.cc("&fДо нового ранга: &cНет лицензии"))
        } else if (normalizedDrugId == "marijuana" && currentLevel == 3) {
            // Для марихуаны на 4-м ранге (level 3) - бесконечный рост
            lore.add(Color.cc("&fДо нового ранга: &a∞"))
        } else if (currentLevel >= 3) {
            // Максимальный уровень - бесконечный рост
            lore.add(Color.cc("&fДо нового ранга: &a∞"))
        } else if (requiredExp > 0) {
            // Показываем опыт до следующего уровня
            val currentExpFormatted = String.format("%.1f", currentExp)
            lore.add(Color.cc("&fДо нового ранга: &e$currentExpFormatted&7/&e${requiredExp.toDouble()} очков"))
        } else {
            // Если requiredExp <= 0, все равно показываем опыт
            val currentExpFormatted = String.format("%.1f", currentExp)
            val nextLevelExp = if (normalizedDrugId == "marijuana") {
                (currentLevel + 1) * 10
            } else {
                cartelManager?.getRequiredExperienceForNextLevel(currentLevel) ?: ((currentLevel + 1) * 35)
            }
            lore.add(Color.cc("&fДо нового ранга: &e$currentExpFormatted&7/&e${nextLevelExp.toDouble()} очков"))
        }
        lore.add(" ")
        
        // Место в топе
        val leaderboardPos = cartelManager?.getLeaderboardPosition(player.uniqueId, drugId) ?: -1
        val leaderboardPosition = if (leaderboardPos > 0) {
            "#$leaderboardPos"
        } else {
            "N/A"
        }
        lore.add(Color.cc("&FМесто в топе: &x&f&8&c&b&5&7$leaderboardPosition"))
        lore.add(" ")
        
        meta?.lore = lore
        item.itemMeta = meta
        inv.setItem(slot, item)
    }
    
    private fun placeRankIcon(inv: Inventory, slot: Int, rankLevel: Int, drugId: String, playerLevel: Int, player: Player, playerData: me.manulcraft.manuldrugs.v2.cartel.CartelPlayerData?, rankKey: String? = null) {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as? SkullMeta ?: return
        
        // Нормализуем drugId для поиска лицензии и опыта
        // ВАЖНО: Проверяем более специфичные случаи ПЕРВЫМИ (например, "methamphetamine" перед "amphetamine")
        val normalizedDrugId = when {
            drugId.contains("methamphetamine") || (drugId.contains("meth") && !drugId.contains("amphetamine")) -> "methamphetamine"
            drugId.contains("cocaine") || drugId.contains("coca") -> "cocaine"
            drugId.contains("crack") -> "crack"
            drugId.contains("heroin") -> "heroin"
            drugId.contains("amphetamine") || drugId.contains("amph") -> "amphetamine"
            drugId.contains("mephedrone") || drugId.contains("meph") -> "mephedrone"
            drugId.contains("alpha_pvp") || drugId.contains("alpha") -> "alpha_pvp"
            drugId.contains("mdma") -> "mdma"
            else -> drugId
        }
        
        // Получаем текстуру для ранга
        val texture = config.getRankTexture(drugId, rankLevel, rankKey)
        applyTexture(meta, texture)
        
        meta.setDisplayName(" ")
        
        val rankConfig = config.getRankConfig(drugId, rankLevel)
        val rankName = if (normalizedDrugId == "marijuana") {
            // Для марихуаны используем GrowerRank
            GrowerRank.fromLevel(rankLevel).displayName
        } else {
            rankConfig?.name ?: cartelManager?.getBrewerRankName(normalizedDrugId, rankLevel) ?: "Дилетант"
        }
        
        val lore = mutableListOf<String>()
        lore.add(Color.cc("&x&f&8&c&b&5&7&l$rankName"))
        lore.add(" ")
        lore.add(Color.cc("&fОткрывает:"))
        
        // Получаем информацию о том, что открывает ранг
        val unlocks = rankConfig?.unlocks ?: getDefaultUnlocks(drugId, rankLevel)
        unlocks.forEach { unlock ->
            lore.add(Color.cc("&7- &e$unlock"))
        }
        lore.add(" ")
        
        // Статус ранга
        when {
            playerLevel == rankLevel -> {
                lore.add(Color.cc("&aВаш текущий ранг"))
                
                val playerCurrentExp = if (normalizedDrugId == "marijuana") {
                    cartelManager?.getPlayerData(player.uniqueId)?.growerExperience ?: 0.0
                } else {
                    cartelManager?.getDrugExperience(player.uniqueId, normalizedDrugId) ?: 0.0
                }

                if (playerLevel < 3) {
                    val requiredExpForNextLevel = if (normalizedDrugId == "marijuana") {
                        val currentGrowerLevel = growerRankManager?.getGrowerRank(player.uniqueId)?.level ?: 0
                        if (currentGrowerLevel == 3) -1 else (currentGrowerLevel + 1) * 10 
                    } else {
                        cartelManager?.getRequiredExperienceForNextLevel(playerLevel) ?: -1
                    }
                    
                    if (requiredExpForNextLevel > 0) {
                        lore.add(" ")
                        val currentExpFormatted = String.format("%.1f", playerCurrentExp)
                        lore.add(Color.cc("&fТребуется для прокачки: &e$currentExpFormatted&7/&a${requiredExpForNextLevel.toDouble()}"))
                    } else if (playerCurrentExp > 0.0) {
                        // Если опыт есть, но requiredExp <= 0, все равно показываем опыт
                        lore.add(" ")
                        val currentExpFormatted = String.format("%.1f", playerCurrentExp)
                        val nextLevelExp = if (normalizedDrugId == "marijuana") {
                            (playerLevel + 1) * 10
                        } else {
                            cartelManager?.getRequiredExperienceForNextLevel(playerLevel) ?: ((playerLevel + 1) * 35)
                        }
                        lore.add(Color.cc("&fТребуется для прокачки: &e$currentExpFormatted&7/&a${nextLevelExp.toDouble()}"))
                    }
                } else {
                    // Последний ранг (level 3) - показываем прогресс в бесконечность
                    lore.add(" ")
                    val currentExpFormatted = String.format("%.1f", playerCurrentExp)
                    lore.add(Color.cc("&fТекущий опыт: &e$currentExpFormatted&7/&a∞"))
                }
            }
            playerLevel > rankLevel -> {
                // Если ранг игрока выше, показываем сообщение о том, что уже достигли
                val currentRankName = if (normalizedDrugId == "marijuana") {
                    val growerRank = growerRankManager?.getGrowerRank(player.uniqueId)
                    growerRank?.displayName ?: "Ученик"
                } else {
                    cartelManager?.getBrewerRankName(normalizedDrugId, playerLevel) ?: "Ученик"
                }
                lore.add(Color.cc("&eВы уже достигли ранее этого уровня"))
                lore.add(Color.cc("&EВаш ранг: &f$currentRankName"))
                // Не показываем "Требуется для прокачки" для рангов, которые уже пройдены
            }
            else -> {
                lore.add(Color.cc("&CВам не доступен этот ранг"))
                
                // Для 3-го ранга скрываем опыт, пока он не достигнут (по требованию пользователя)
                if (rankLevel < 3) {
                    val playerCurrentExp = if (normalizedDrugId == "marijuana") {
                        cartelManager?.getPlayerData(player.uniqueId)?.growerExperience ?: 0.0
                    } else {
                        cartelManager?.getDrugExperience(player.uniqueId, normalizedDrugId) ?: 0.0
                    }
                    val requiredExpForThisLevel = getRequiredExperience(rankLevel, normalizedDrugId).toDouble()
                    lore.add(" ")
                    val currentExpFormatted = String.format("%.1f", playerCurrentExp)
                    lore.add(Color.cc("&fТребуется для прокачки: &e$currentExpFormatted&7/&a$requiredExpForThisLevel"))
                }
            }
        }
        lore.add(" ")
        
        meta.lore = lore
        item.itemMeta = meta
        inv.setItem(slot, item)
    }
    
    private fun placeNavigation(inv: Inventory, currentPage: Int) {
        // Стрелка назад (слот 45)
        if (currentPage > 1) {
            val prevArrow = createPlayerHead(
                "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYmQ2OWUwNmU1ZGFkZmQ4NGU1ZjNkMWMyMTA2M2YyNTUzYjJmYTk0NWVlMWQ0ZDcxNTJmZGM1NDI1YmMxMmE5In19fQ==",
                " ",
                listOf(" ", Color.cc("&7Прошлая страница"), " ")
            )
            inv.setItem(45, prevArrow)
        }
        
        // Кнопка назад (слот 49)
        val exitButton = createPlayerHead(
            "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMzkxZDZlZGE4M2VkMmMyNGRjZGNjYjFlMzNkZjM2OTRlZWUzOTdhNTcwMTIyNTViZmM1NmEzYzI0NGJjYzQ3NCJ9fX0=",
            " ",
            listOf(" ", Color.cc("&7Назад"), " ")
        )
        inv.setItem(49, exitButton)
        
        // Стрелка вперед (слот 53)
        if (currentPage < 2) {
            val nextArrow = createPlayerHead(
                "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMTliZjMyOTJlMTI2YTEwNWI1NGViYTcxM2FhMWIxNTJkNTQxYTFkODkzODgyOWM1NjM2NGQxNzhlZDIyYmYifX19",
                " ",
                listOf(" ", Color.cc("&7Следующая страница"), " ")
            )
            inv.setItem(53, nextArrow)
        }
    }
    
    private fun createPlayerHead(texture: String, displayName: String, lore: List<String>): ItemStack {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as? SkullMeta ?: return item
        applyTexture(meta, texture)
        meta.setDisplayName(displayName)
        meta.lore = lore
        item.itemMeta = meta
        return item
    }
    
    private fun applyTexture(skull: SkullMeta, texture: String) {
        try {
            val gameProfileClass = Class.forName("com.mojang.authlib.GameProfile")
            val profile = gameProfileClass.getConstructor(UUID::class.java, String::class.java)
                .newInstance(UUID.randomUUID(), null)
            val propertyClass = Class.forName("com.mojang.authlib.properties.Property")
            val property = propertyClass.getConstructor(String::class.java, String::class.java)
                .newInstance("textures", texture)
            val propertyMap = gameProfileClass.getMethod("getProperties").invoke(profile)
            val put = propertyMap.javaClass.getMethod("put", Any::class.java, Any::class.java)
            put.invoke(propertyMap, "textures", property)
            val mtd = skull.javaClass.getDeclaredMethod("setProfile", gameProfileClass)
            mtd.isAccessible = true
            mtd.invoke(skull, profile)
        } catch (e: Exception) {
            // Ignore
        }
    }
    
    private fun getDrugDisplayName(drugId: String): String {
        return when (drugId.lowercase()) {
            "marijuana" -> "МАРИХУАНА"
            "cocaine" -> "КОКАИН + КРЭК"
            "heroin" -> "ГЕРОИН"
            "amphetamine" -> "АМФЕТАМИН"
            "mephedrone" -> "МЕФЕДРОН"
            "alpha_pvp" -> "АЛЬФА ПВП"
            "methamphetamine" -> "МЕТАМФЕТАМИН"
            "mdma" -> "MDMA"
            else -> drugId.uppercase()
        }
    }
    
    private fun getDefaultUnlocks(drugId: String, rankLevel: Int): List<String> {
        // Базовые разблокировки на основе ранга
        return when (rankLevel) {
            0 -> listOf("Базовые вещества", "Качество Низкое (Чистота: 15-50%)")
            1 -> listOf("Средние вещества", "Качество Стандартное (Чистота: 50-80%)")
            2 -> listOf("Продвинутые вещества", "Качество Высокое (Чистота: 80-90%)")
            3 -> listOf("Все вещества", "Качество Легендарное (Чистота: 90-99.9%)")
            else -> emptyList()
        }
    }
    
    private fun getRequiredExperience(rankLevel: Int, drugId: String): Int {
        // Формула опыта для следующего ранга
        return if (drugId.equals("marijuana", ignoreCase = true)) {
            (rankLevel + 1) * 10
        } else {
            (rankLevel + 1) * 15
        }
    }
    
    @EventHandler
    fun onClick(event: InventoryClickEvent) {
        if (event.view.topInventory.holder !is Holder) return
        
        val player = event.whoClicked as? Player ?: return
        val rawSlot = event.rawSlot
        
        // Блокируем все клики в верхнем инвентаре
        if (rawSlot < event.view.topInventory.size) {
            event.isCancelled = true
            
            // Определяем текущую страницу из заголовка
            val title = event.view.title?.let { org.bukkit.ChatColor.stripColor(it) } ?: ""
            val currentPage = if (title.contains("[2/2]")) 2 else 1
            
            when (rawSlot) {
                45 -> {
                    // Стрелка назад
                    if (currentPage > 1) {
                        open(player, currentPage - 1)
                    }
                }
            49 -> {
                // Кнопка назад
                player.closeInventory()
            }
                53 -> {
                    // Стрелка вперед
                    if (currentPage < 2) {
                        open(player, currentPage + 1)
                    }
                }
            }
        }
    }
    
    @EventHandler
    fun onDrag(event: InventoryDragEvent) {
        if (event.view.topInventory.holder is Holder) {
            event.isCancelled = true
        }
    }
}

