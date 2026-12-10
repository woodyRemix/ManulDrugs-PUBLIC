package me.manulcraft.manuldrugs.commands

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.crops.Quality
import me.manulcraft.manuldrugs.v2.model.DrugGroupKey
import me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey
import me.manulcraft.manuldrugs.v2.model.SubstanceKey
import org.bukkit.Bukkit
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.command.TabExecutor
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import net.md_5.bungee.api.chat.ClickEvent
import net.md_5.bungee.api.chat.TextComponent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MdCommand(private val plugin: ManulDrugsPlugin) : TabExecutor {

    companion object {
        // Градиентный текст для легендарного качества
        private const val LEGENDARY_GRADIENT = "&x&D&E&E&6&2&4Л&x&E&1&D&D&2&2е&x&E&5&D&4&2&1г&x&E&8&C&B&1&Fе&x&E&B&C&2&1&Dн&x&E&F&B&9&1&Cд&x&F&2&B&0&1&Aа&x&F&5&A&7&1&8р&x&F&8&9&E&1&6н&x&F&C&9&5&1&5о&x&F&F&8&C&1&3е"
        
        /**
         * Получает отображение качества с цветом.
         * Для LEGENDARY возвращает градиентный текст.
         */
        fun getQualityDisplayName(quality: me.manulcraft.manuldrugs.v2.crops.Quality): String {
            return when (quality) {
                me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> LEGENDARY_GRADIENT
                else -> {
                    val color = when (quality) {
                        me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> "&c"
                        me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> "&e"
                        me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> "&a"
                        me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> "&d"
                    }
                    "$color${quality.displayName()}"
                }
            }
        }
        
        /**
         * Получает отображение качества с цветом для использования в Lore (с ChatColor).
         */
        fun getQualityDisplayNameForLore(quality: me.manulcraft.manuldrugs.v2.crops.Quality): String {
            return when (quality) {
                me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> Color.cc(LEGENDARY_GRADIENT)
                else -> {
                    val color = when (quality) {
                        me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> org.bukkit.ChatColor.RED
                        me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> org.bukkit.ChatColor.YELLOW
                        me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> org.bukkit.ChatColor.GREEN
                        me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> org.bukkit.ChatColor.LIGHT_PURPLE
                    }
                    "$color${quality.displayName()}"
                }
            }
        }
    }
    
    private fun getStrainFallbackName(strain: String): String {
        return when (strain.lowercase(Locale.ROOT)) {
            "ogkush" -> "OG KUSH"
            "ak47" -> "AK-47"
            "whitewidow" -> "White Widow"
            "purple_rider" -> "Purple Rider"
            "afganka" -> "Афганка"
            else -> strain.replace("_", " ").split(" ").joinToString(" ") { word ->
                word.lowercase().replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            }
        }
    }

    override fun onCommand(sender: CommandSender, cmd: Command, label: String, args: Array<String>): Boolean {
        val a = args.toList()
        val admin = isAdmin(sender)
        if (a.isEmpty()) {
            help(sender, admin)
            return true
        }
        return try {
            when (a[0].lowercase(Locale.ROOT)) {
                "help", "h", "?" -> help(sender, admin)
                "reload" -> cmdReload(sender)
                "items", "item" -> cmdItems(sender, a.drop(1))
                "substances", "sub", "substance" -> cmdSubstances(sender, a.drop(1))
                "stats" -> cmdStats(sender)
                "menu" -> cmdMenu(sender)
                "admin" -> cmdAdmin(sender, a.drop(1))
                "player", "p" -> cmdPlayer(sender, a.drop(1))
                "give" -> cmdGive(sender, a.drop(1))
                "test" -> cmdTest(sender)
                "cheat" -> cmdCheat(sender)
                "guide" -> cmdGuide(sender)
                "cartel" -> cmdCartel(sender, a.drop(1))
                "grower" -> cmdGrower(sender, a.drop(1))
                "bud" -> cmdBud(sender, a.drop(1))
                "telegram" -> cmdTelegram(sender, a.drop(1))
                "recipes" -> cmdRecipes(sender, a.drop(1))
                "drugs" -> cmdDrugs(sender, a.drop(1))
                "setquality" -> cmdSetQuality(sender, a.drop(1))
                "setpurity" -> cmdSetPurity(sender, a.drop(1))
                "pipi" -> cmdPipi(sender)
                "dep" -> cmdDep(sender)
                "tol" -> cmdTol(sender)
                "fixstand" -> cmdFixStand(sender)
                else -> help(sender, admin)
            }
            true
        } catch (t: Throwable) {
            plugin.logger.warning("MdCommand error: ${t.message}")
            send(sender, "&cОшибка: &f${t.message ?: "unknown"}")
            true
        }
    }

    override fun onTabComplete(sender: CommandSender, cmd: Command, alias: String, args: Array<String>): MutableList<String> {
        val a = args.toList()
        if (a.isEmpty()) return mutableListOf()
        val admin = isAdmin(sender)

        fun filterPrefix(list: List<String>, prefix: String): MutableList<String> =
            list.filter { it.startsWith(prefix, ignoreCase = true) }.distinct().sorted().toMutableList()

        if (a.size == 1) {
            val root = mutableListOf("help", "stats", "menu", "items", "substances", "cartel", "drugs")
            if (admin) root += listOf("admin", "player", "reload", "give", "test", "cheat", "guide", "grower", "bud", "telegram", "recipes", "setquality", "setpurity")
            if (admin || sender.hasPermission("manuldrugs.admin.fixstand")) root += "fixstand"
            return filterPrefix(root, a[0])
        }

        val root = a[0].lowercase(Locale.ROOT)
        val sub1 = a.getOrNull(1)?.lowercase(Locale.ROOT).orEmpty()
        
        // Таб-комплит для команды "grower" (только rank)
        if (root == "grower") {
            return when (a.size) {
                2 -> filterPrefix(listOf("rank"), a[1])
                3 -> {
                    when (sub1) {
                        "rank" -> if (admin) filterPrefix(onlineNames(), a[2]) else mutableListOf()
                        else -> mutableListOf()
                    }
                }
                4 -> {
                    when (sub1) {
                        "rank" -> if (admin) filterPrefix(listOf("0", "1", "2", "3"), a[3]) else mutableListOf()
                        else -> mutableListOf()
                    }
                }
                else -> mutableListOf()
            }
        }
        
        // Таб-комплит для команды "bud" (только give)
        if (root == "bud") {
            return when (a.size) {
                2 -> filterPrefix(listOf("give"), a[1])
                3 -> {
                    when (sub1) {
                        "give" -> if (admin) filterPrefix(onlineNames(), a[2]) else mutableListOf()
                        else -> mutableListOf()
                    }
                }
                4 -> {
                    when (sub1) {
                        "give" -> if (admin) filterPrefix(listOf("marijuana", "hashish", "poppy", "coca"), a[3]) else mutableListOf()
                        else -> mutableListOf()
                    }
                }
                5 -> {
                    when (sub1) {
                        "give" -> if (admin) filterPrefix(listOf("lq", "mq", "hq", "legendary"), a[4]) else mutableListOf()
                        else -> mutableListOf()
                    }
                }
                6 -> {
                    when (sub1) {
                        "give" -> {
                            // Если тип marijuana, предлагаем сорта, иначе количество
                            val cropType = a.getOrNull(3)?.lowercase(Locale.ROOT)
                            if (cropType == "marijuana" || cropType == "bud") {
                                if (admin) filterPrefix(listOf("afganka", "ogkush", "ak47", "whitewidow", "purple_rider", "silver_haze"), a[5]) else mutableListOf()
                            } else if (cropType == "hashish" || cropType == "hasish" || cropType == "hash") {
                                // hashish: можно указать сорт ИЛИ сразу количество
                                if (!admin) return mutableListOf()
                                val variants = listOf("manul_ferruginea", "pakistan", "hashish_manul_ferruginea", "hashish_pakistan")
                                val amounts = listOf("1", "2", "3", "4", "5", "10", "16", "32", "64")
                                filterPrefix(variants + amounts, a[5])
                            } else {
                                if (admin) filterPrefix(listOf("1", "2", "3", "4", "5", "10", "16", "32", "64"), a[5]) else mutableListOf()
                            }
                        }
                        else -> mutableListOf()
                    }
                }
                7 -> {
                    when (sub1) {
                        "give" -> {
                            // Для marijuana это количество (7-й аргумент)
                            val cropType = a.getOrNull(3)?.lowercase(Locale.ROOT)
                            if (cropType == "marijuana" || cropType == "bud") {
                                if (admin) filterPrefix(listOf("1", "2", "3", "4", "5", "10", "16", "32", "64"), a[6]) else mutableListOf()
                            } else if (cropType == "hashish" || cropType == "hasish" || cropType == "hash") {
                                // hashish: если на 6-м аргументе был выбран сорт, здесь подсказываем количество
                                if (admin) filterPrefix(listOf("1", "2", "3", "4", "5", "10", "16", "32", "64"), a[6]) else mutableListOf()
                            } else {
                                mutableListOf()
                            }
                        }
                        else -> mutableListOf()
                    }
                }
                else -> mutableListOf()
            }
        }
        
        // Таб-комплит для команды "drugs"
        if (root == "drugs") {
            return when (a.size) {
                2 -> filterPrefix(listOf("creation", "naming"), a[1])
                3 -> {
                    if (a[1].lowercase(Locale.ROOT) == "naming") {
                        filterPrefix(listOf("start", "confirm", "rename", "cancel"), a[2])
                    } else {
                        mutableListOf()
                    }
                }
                else -> mutableListOf()
            }
        }
        
        // Таб-комплит для команды "recipes" (admin only)
        if (root == "recipes") {
            if (!admin) return mutableListOf()
            val mgr = plugin.customDrugNamingManager
            val keys = mgr?.listRecipeKeys()?.take(200) ?: emptyList()
            val expected = mgr?.listExpectedRecipeKeys()?.take(200) ?: emptyList()
            return when (a.size) {
                2 -> filterPrefix(listOf("help", "list", "info", "search", "rename", "delete", "missing", "expected"), a[1])
                3 -> when (sub1) {
                    "info", "rename", "delete" -> filterPrefix(keys, a[2])
                    "expected" -> filterPrefix(listOf("list", "add", "remove"), a[2])
                    "search" -> mutableListOf()
                    else -> mutableListOf()
                }
                4 -> when (sub1) {
                    "expected" -> {
                        val sub2 = a.getOrNull(2)?.lowercase(Locale.ROOT).orEmpty()
                        when (sub2) {
                            "remove" -> filterPrefix(expected, a[3])
                            else -> mutableListOf()
                        }
                    }
                    else -> mutableListOf()
                }
                else -> mutableListOf()
            }
        }
        
        // Таб-комплит для команды "telegram"
        if (root == "telegram") {
            val telegramSubcommands = listOf("test-warn", "test-error", "test-exception")
            return when (a.size) {
                2 -> filterPrefix(telegramSubcommands, a[1])
                else -> mutableListOf()
            }
        }
        
        // Таб-комплит для команды "setquality"
        if (root == "setquality" && admin) {
            return when (a.size) {
                2 -> filterPrefix(listOf("LQ", "MQ", "HQ", "LEGENDARY"), a[1])
                else -> mutableListOf()
            }
        }
        
        // Таб-комплит для команды "setpurity"
        if (root == "setpurity" && admin) {
            return when (a.size) {
                2 -> filterPrefix(listOf("0", "25", "50", "75", "100"), a[1])
                else -> mutableListOf()
            }
        }
        
        // Таб-комплит для команды "cartel"
        if (root == "cartel") {
            val cartelAdmin = admin || sender.hasPermission("manuldrugs.admin.cartel")
            val cartelSubcommands = if (cartelAdmin) {
                listOf("talk", "dialog", "shop", "license", "order_add", "orders", "help", "reset", "give", "resetfirsttime", "rankup", "rankdown", "setrank", "growerrankup", "growerrankdown", "setgrowerrank", "shopprice", "shop-price")
            } else {
                listOf("talk", "dialog", "shop", "license", "orders", "help")
            }
            
                return when (a.size) {
                2 -> filterPrefix(cartelSubcommands, a[1])
                3 -> {
                    when (sub1) {
                        "dialog" -> filterPrefix(listOf("1", "2", "3", "4", "5"), a[2])
                        "license" -> if (cartelAdmin) filterPrefix(listOf("list", "add", "remove", "setlevel", "setexp", "extend", "expire"), a[2]) else mutableListOf()
                        "reset", "resetfirsttime", "rankup", "rankdown", "setrank", "growerrankup", "growerrankdown", "setgrowerrank" -> if (cartelAdmin) filterPrefix(onlineNames(), a[2]) else mutableListOf()
                        "give", "order_add" -> if (cartelAdmin) filterPrefix(onlineNames(), a[2]) else mutableListOf()
                        "shopprice", "shop-price" -> if (cartelAdmin) filterPrefix(listOf("set", "get", "list"), a[2]) else mutableListOf()
                        else -> mutableListOf()
                    }
                }
                4 -> {
                    when (sub1) {
                        "license" -> {
                            if (cartelAdmin) {
                                val licenseSub = a.getOrNull(2)?.lowercase(Locale.ROOT)
                                when (licenseSub) {
                                    "list", "add", "remove", "setlevel", "setexp", "extend", "expire" -> filterPrefix(onlineNames(), a[3])
                                    else -> mutableListOf()
                                }
                            } else {
                                mutableListOf()
                            }
                        }
                        "give", "rankup", "rankdown" -> {
                            if (cartelAdmin) {
                                // Предлагаем ID лекарств
                                val drugIds = listOf("cocaine", "crack", "heroin", "amphetamine", "mephedrone", "alpha_pvp", "methamphetamine", "mdma")
                                filterPrefix(drugIds, a[3])
                            } else {
                                mutableListOf()
                            }
                        }
                        "setrank" -> {
                            if (admin && a.size == 4) {
                                filterPrefix(listOf("1", "2", "3"), a[3])
                            } else {
                                mutableListOf()
                            }
                        }
                        "setgrowerrank" -> {
                            if (cartelAdmin) {
                                // Предлагаем уровни ранга гровера (0-3)
                                filterPrefix(listOf("0", "1", "2", "3"), a[3])
                            } else {
                                mutableListOf()
                            }
                        }
                        "order_add" -> {
                            if (cartelAdmin) {
                                // Предлагаем ID лекарств или "-force"
                                val drugIds = listOf("cocaine", "crack", "heroin", "amphetamine", "mephedrone", "alpha_pvp", "methamphetamine", "mdma", "-force")
                                filterPrefix(drugIds, a[3])
                            } else {
                                mutableListOf()
                            }
                        }
                        "shopprice", "shop-price" -> {
                            if (admin && a.size >= 3) {
                                when (a[2]) {
                                    "set", "get" -> {
                                        if (a.size >= 4) {
                                            filterPrefix(listOf("workbench", "ingredients", "seeds"), a[3])
                                        } else {
                                            mutableListOf()
                                        }
                                    }
                                    "list" -> {
                                        if (a.size >= 4) {
                                            filterPrefix(listOf("workbench", "ingredients", "seeds"), a[3])
                                        } else {
                                            mutableListOf()
                                        }
                                    }
                                    "license" -> {
                                        if (a.size >= 4) {
                                            filterPrefix(listOf("buy", "renew"), a[3])
                                        } else {
                                            mutableListOf()
                                        }
                                    }
                                    else -> mutableListOf()
                                }
                            } else {
                                mutableListOf()
                            }
                        }
                        else -> mutableListOf()
                    }
                }
                5 -> {
                    when (sub1) {
                        "license" -> {
                            if (cartelAdmin) {
                                val licenseSub = a.getOrNull(2)?.lowercase(Locale.ROOT)
                                when (licenseSub) {
                                    "add", "remove", "setlevel", "setexp", "extend", "expire" -> {
                                        // Предлагаем ID лекарств
                                        val drugIds = listOf("cocaine", "crack", "heroin", "amphetamine", "mephedrone", "alpha_pvp", "methamphetamine", "mdma")
                                        filterPrefix(drugIds, a[4])
                                    }
                                    else -> mutableListOf()
                                }
                            } else {
                                mutableListOf()
                            }
                        }
                        "give" -> {
                            if (cartelAdmin) {
                                // Предлагаем количество дней (опциональный параметр)
                                filterPrefix(listOf("7", "14", "30", "60", "90"), a[4])
                            } else {
                                mutableListOf()
                            }
                        }
                        "setrank" -> {
                            if (cartelAdmin) {
                                // Предлагаем уровни ранга
                                filterPrefix(listOf("1", "2", "3"), a[4])
                            } else {
                                mutableListOf()
                            }
                        }
                        "order_add" -> {
                            if (cartelAdmin) {
                                // Предлагаем количество или "-force"
                                filterPrefix(listOf("64", "128", "256", "384", "512", "-force"), a[4])
                            } else {
                                mutableListOf()
                            }
                        }
                        "shopprice", "shop-price" -> {
                            if (admin && a[2] == "set") {
                                // Можно предложить itemId, но это сложно без базы данных
                                mutableListOf()
                            } else {
                                mutableListOf()
                            }
                        }
                        else -> mutableListOf()
                    }
                }
                6 -> {
                    when (sub1) {
                        "license" -> {
                            if (cartelAdmin) {
                                val licenseSub = a.getOrNull(2)?.lowercase(Locale.ROOT)
                                when (licenseSub) {
                                    "add" -> {
                                        // Предлагаем количество дней
                                        filterPrefix(listOf("7", "14", "30", "60", "90"), a[5])
                                    }
                                    "setlevel" -> {
                                        // Предлагаем уровни (0-3)
                                        filterPrefix(listOf("0", "1", "2", "3"), a[5])
                                    }
                                    "setexp" -> {
                                        // Предлагаем примеры опыта
                                        filterPrefix(listOf("0", "10", "50", "100", "500", "1000"), a[5])
                                    }
                                    "extend" -> {
                                        // Предлагаем количество дней
                                        filterPrefix(listOf("7", "14", "30", "60", "90"), a[5])
                                    }
                                    else -> mutableListOf()
                                }
                            } else {
                                mutableListOf()
                            }
                        }
                        "order_add" -> {
                            if (cartelAdmin) {
                        // Предлагаем чистоту или "-force"
                        filterPrefix(listOf("0", "50", "100", "-force"), a[5])
                    } else {
                        mutableListOf()
                            }
                        }
                        else -> mutableListOf()
                    }
                }
                7 -> {
                    when (sub1) {
                        "license" -> {
                            if (cartelAdmin) {
                                val licenseSub = a.getOrNull(2)?.lowercase(Locale.ROOT)
                                when (licenseSub) {
                                    "add" -> {
                                        // Предлагаем уровни (0-3)
                                        filterPrefix(listOf("0", "1", "2", "3"), a[6])
                                    }
                                    else -> mutableListOf()
                                }
                            } else {
                                mutableListOf()
                            }
                        }
                        "order_add" -> {
                            if (cartelAdmin) {
                        // Предлагаем "-force"
                        filterPrefix(listOf("-force"), a[6])
                    } else {
                        mutableListOf()
                            }
                        }
                        else -> mutableListOf()
                    }
                }
                else -> mutableListOf()
            }
        }
        
        // Таб-комплит для команды "give"
        if (root == "give" && admin) {
            return when (a.size) {
                2 -> filterPrefix(onlineNames(), a[1])
                3 -> {
                    // Показываем все itemId лекарств
                    val allItemIds = plugin.drugsConfigV2.substances.values.map { it.itemId }.distinct().sorted()
                    filterPrefix(allItemIds, a[2])
                }
                4 -> {
                    // Показываем только методы, которые поддерживаются выбранным лекарством
                    val itemId = a[2]
                    val substance = plugin.substanceIndexV2.byItemId(itemId)
                    if (substance != null) {
                        val supportedMethods = substance.methods.keys
                            .map { it.name.lowercase(Locale.ROOT) }
                            .distinct()
                            .sorted()
                        filterPrefix(supportedMethods, a[3])
                    } else {
                        mutableListOf()
                    }
                }
                else -> mutableListOf()
            }
        }

        if (root == "admin") {
            if (!admin) return mutableListOf()
            if (a.size == 2) return filterPrefix(listOf("info", "depstat", "setdep", "tolstat", "settol", "set", "add", "reset", "unlock", "lock", "unlockgroup", "lockgroup", "high"), a[1])
            val sub = sub1
            return when (sub) {
                "info", "depstat", "setdep", "tolstat", "settol" -> when (a.size) {
                    3 -> filterPrefix(onlineNames(), a[2])
                    4 -> if (sub == "setdep" || sub == "settol") filterPrefix(plugin.drugsConfigV2.groups.keys.map { it.key }, a[3]) else mutableListOf()
                    else -> mutableListOf()
                }
                "set", "add" -> when (a.size) {
                    3 -> filterPrefix(onlineNames(), a[2])
                    4 -> filterPrefix(plugin.drugsConfigV2.groups.keys.map { it.key }, a[3])
                    5 -> filterPrefix(listOf("high", "tol", "dep"), a[4])
                    else -> mutableListOf()
                }
                "reset" -> when (a.size) {
                    3 -> filterPrefix(onlineNames(), a[2])
                    4 -> filterPrefix(listOf("all") + plugin.drugsConfigV2.groups.keys.map { it.key }, a[3])
                    else -> mutableListOf()
                }
                "unlock", "lock" -> when (a.size) {
                    3 -> filterPrefix(onlineNames(), a[2])
                    4 -> filterPrefix(plugin.drugsConfigV2.substances.keys.map { it.key }, a[3])
                    else -> mutableListOf()
                }
                "unlockgroup", "lockgroup" -> when (a.size) {
                    3 -> filterPrefix(onlineNames(), a[2])
                    4 -> filterPrefix(listOf("natural", "semi", "synthetic"), a[3])
                    else -> mutableListOf()
                }
                "high" -> when (a.size) {
                    3 -> filterPrefix(onlineNames(), a[2])
                    4 -> filterPrefix(listOf("all") + plugin.drugsConfigV2.groups.keys.map { it.key }, a[3])
                    5 -> filterPrefix(listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10"), a[4])
                    else -> mutableListOf()
                }
                else -> mutableListOf()
            }
        }

        if (root == "items" || root == "item") {
            if (a.size == 2) {
                val opts = mutableListOf("list")
                if (admin) opts += listOf("give", "info")
                return filterPrefix(opts, a[1])
            }
            return when (sub1) {
                "give" -> when (a.size) {
                    3 -> filterPrefix(onlineNames(), a[2])
                    4 -> {
                        // Добавляем метод-предметы к обычным предметам
                        val methodItems = listOf(
                            "vodnik", "vodnik_empty",
                            "bong", "bong_empty",
                            "bulik", "bulik_empty",
                            "flask", "flask_empty", "the_flask_empty",
                            "syringe", "syringe_empty",
                            "joint"
                        )
                        val allItems = (plugin.items.ids() + methodItems).distinct().sorted()
                        filterPrefix(allItems, a[3])
                    }
                    else -> mutableListOf()
                }
                "info" -> if (a.size == 3) {
                    val methodItems = listOf(
                        "vodnik", "vodnik_empty",
                        "bong", "bong_empty",
                        "bulik", "bulik_empty",
                        "flask", "flask_empty", "the_flask_empty",
                        "syringe", "syringe_empty",
                        "joint"
                    )
                    val allItems = (plugin.items.ids() + methodItems).distinct().sorted()
                    filterPrefix(allItems, a[2])
                } else mutableListOf()
                else -> mutableListOf()
            }
        }

        if (root == "substances" || root == "sub" || root == "substance") {
            if (a.size == 2) {
                val opts = mutableListOf("list")
                if (admin) opts += listOf("info", "use")
                return filterPrefix(opts, a[1])
            }
            return when (sub1) {
                "info" -> if (a.size == 3) filterPrefix(plugin.drugsConfigV2.substances.keys.map { it.key }, a[2]) else mutableListOf()
                "use" -> when (a.size) {
                    3 -> filterPrefix(onlineNames(), a[2])
                    4 -> filterPrefix(plugin.drugsConfigV2.substances.keys.map { it.key }, a[3])
                    5 -> filterPrefix(ConsumeMethodKey.entries.map { it.name.lowercase(Locale.ROOT) }, a[4])
                    else -> mutableListOf()
                }
                else -> mutableListOf()
            }
        }

        if (root == "player" || root == "p") {
            if (!admin) return mutableListOf()
            return when (a.size) {
                2 -> filterPrefix(onlineNames(), a[1])
                3 -> filterPrefix(listOf("info"), a[2])
                else -> mutableListOf()
            }
        }

        return mutableListOf()
    }

    private fun help(sender: CommandSender, admin: Boolean) {
        send(sender, "&9------------------------------------")
        send(sender, "&9------------MANUL DRUGS-------------")
        send(sender, "&9------------------------------------")
        send(sender, "&b/md items list")
        send(sender, "&b/md substances list")
        send(sender, "&b/md stats")
        send(sender, "&b/md menu")
        if (admin) {
            send(sender, "&7--- &fAdmin &7(manuldrugs.admin) ---")
            send(sender, "&b/md admin info <player>")
            send(sender, "&b/md admin depstat <player> &7- Статистика зависимостей")
            send(sender, "&b/md admin setdep <player> <group> <time> &7- Установить время распада зависимости (например: 10s, 1m)")
            send(sender, "&b/md admin tolstat <player> &7- Статистика толерантности")
            send(sender, "&b/md admin settol <player> <group> <time> &7- Установить время распада толерантности (например: 10s, 1m)")
            send(sender, "&b/md admin set <player> <group> <high|tol|dep> <value>")
            send(sender, "&b/md admin add <player> <group> <high|tol|dep> <delta>")
            send(sender, "&b/md admin reset <player> <all|group>")
            send(sender, "&b/md admin unlock <player> <substance>")
            send(sender, "&b/md admin lock <player> <substance>")
            send(sender, "&b/md admin unlockgroup <player> <natural|semi|synthetic>")
            send(sender, "&b/md admin lockgroup <player> <natural|semi|synthetic>")
            send(sender, "&b/md items give <player> <itemId> &8[amount]")
            send(sender, "&b/md items info <itemId>")
            send(sender, "&b/md substances info <subId>")
            send(sender, "&b/md substances use <player> <subId> &8[tier 1..10] [-force]")
            send(sender, "&b/md player <player> info")
            send(sender, "&b/md reload")
            send(sender, "&b/md test")
            send(sender, "&b/md cheat")
            send(sender, "&b/md guide")
            send(sender, "&b/md recipes help")
            send(sender, "&b/md cartel help")
            send(sender, "&b/md setquality <LQ|MQ|HQ|LEGENDARY> &7- Установить качество на предмет в руке")
            send(sender, "&b/md setpurity <0-100> &7- Установить чистоту на предмет в руке")
            send(sender, "&b/md fixstand &7- Удалить забагавшийся стенд механизма (смотреть на него)")

        }
        send(sender, "&9------------------------------------")
    }

    private fun cmdFixStand(sender: CommandSender) {
        if (!isAdmin(sender) && !sender.hasPermission("manuldrugs.admin.fixstand")) {
            send(sender, "&cНет прав.")
            return
        }
        if (sender !is Player) {
            send(sender, "&cТолько для игроков.")
            return
        }

        val target = sender.getTargetEntity(5)
        if (target == null || target !is org.bukkit.entity.ArmorStand) {
            send(sender, "&cВы должны смотреть на арморстенд (ближе 5 блоков).")
            return
        }

        val tags = target.scoreboardTags
        val knownTags = listOf(
            "mdg_mixing_station_display",
            "mdg_laboratory_display",
            "mdg_labfurnace_display",
            "ManulDrugs_Dryer",
            "mdg_cauldron_display",
            "mdg_crystal_synth_display",
            "mdg_brick_press_display",
            "mdg_drying_table_display",
            "mdg_hashish_press_display",
            "mdg_growbox_display"
        )

        if (tags.any { it in knownTags } || tags.any { it.startsWith("mdg_") }) {
            target.remove()
            send(sender, "&aАрморстенд удален! (Tags: ${tags.joinToString(", ")})")
        } else {
            send(sender, "&cЭтот арморстенд не похож на часть механизма ManulDrugs. Теги: ${tags.joinToString(", ")}")
            send(sender, "&eИспользуйте &f/minecraft:kill &eесли уверены.")
        }
    }

    private fun cmdReload(sender: CommandSender) {
        if (!isAdmin(sender)) {
            send(sender, "&cНет прав.")
            return
        }
        plugin.reloadConfig()
        plugin.messages.reload()
        plugin.items.reload()
        
        // Перезагружаем настройки кулдауна механизмов
        plugin.machinePlacementCooldownManager?.loadCooldownFromConfig()
        
        // Перезагружаем звуки и партиклы механизмов
        plugin.machineSounds?.reload()
        plugin.machineParticles?.reload()
        
        // Перезагружаем рецепты
        try {
            plugin.reloadRecipeSystem()
        } catch (e: Exception) {
            plugin.logger.warning("Failed to reload recipe system: ${e.message}")
            e.printStackTrace()
            send(sender, "&aReloaded config/messages/items. &cFailed to reload recipes.")
            return
        }
        
        // Перезагружаем main menu GUI
        try {
            val oldGui = plugin.mainMenuGui
            if (oldGui != null) {
                // Отменяем регистрацию старого слушателя
                org.bukkit.event.HandlerList.unregisterAll(oldGui)
            }
            
            // Загружаем новый конфиг и создаем новый GUI
            val mainMenuConfig = me.manulcraft.manuldrugs.v2.gui.MainMenuConfigLoader(plugin).load()
            val newGui = me.manulcraft.manuldrugs.v2.gui.MainMenuGui(plugin, plugin.items, plugin.drugsV2, plugin.cartel, mainMenuConfig, plugin.growerRankManager)
            // Используем рефлексию для доступа к приватному сеттеру
            val field = plugin.javaClass.getDeclaredField("mainMenuGui")
            field.isAccessible = true
            field.set(plugin, newGui)
            plugin.server.pluginManager.registerEvents(newGui, plugin)
            send(sender, "&aReloaded config/messages/items/recipes/mainMenu. (substances v2 reload: restart пока что)")
        } catch (e: Exception) {
            plugin.logger.warning("Failed to reload main menu GUI: ${e.message}")
            e.printStackTrace()
            send(sender, "&aReloaded config/messages/items/recipes. &cFailed to reload mainMenu GUI. (substances v2 reload: restart пока что)")
        }
    }

    private fun cmdItems(sender: CommandSender, args: List<String>) {
        val sub = args.getOrNull(0)?.lowercase(Locale.ROOT) ?: "list"
        when (sub) {
            "list" -> {
                send(sender, "&7Items:")
                plugin.items.ids().forEach { send(sender, "&f- &b$it") }
            }
            "give" -> {
                if (!isAdmin(sender)) { send(sender, "&cНет прав."); return }
                val p = Bukkit.getPlayer(args.getOrNull(1) ?: "") ?: run { send(sender, "&cИгрок не найден."); return }
                val itemId = args.getOrNull(2) ?: run { send(sender, "&cУкажи itemId."); return }
                val amount = args.getOrNull(3)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                
                // Проверяем, не метод-предмет ли это
                val methodItem = when (itemId.lowercase()) {
                    "vodnik", "vodnik_empty" -> plugin.methodItemFactory.buildVodnikEmpty()
                    "bong", "bong_empty" -> plugin.methodItemFactory.buildBongEmpty()
                    "bulik", "bulik_empty" -> plugin.methodItemFactory.buildBulikEmpty()
                    "flask", "flask_empty", "the_flask_empty" -> plugin.methodItemFactory.buildFlaskEmpty()
                    "syringe", "syringe_empty" -> plugin.methodItemFactory.buildSyringeEmpty()
                    "joint" -> {
                        // Joint всегда заполнен лекарством, находим первое вещество с методом JOINT
                        val jointSubstance = plugin.drugsConfigV2.substances.values
                            .firstOrNull { it.methods.containsKey(me.manulcraft.manuldrugs.v2.model.ConsumeMethodKey.JOINT) }
                        if (jointSubstance != null) {
                            plugin.methodItemFactory.buildJoint(jointSubstance)
                        } else {
                            null
                        }
                    }
                    else -> null
                }
                
                if (methodItem != null) {
                    // Клонируем предмет и устанавливаем amount, чтобы не потерять метаданные
                    val finalItem = methodItem.clone()
                    finalItem.amount = amount
                    p.inventory.addItem(finalItem)
                    send(sender, "&aВыдано &f$amount&ax метод-предмет &b$itemId&a игроку &f${p.name}&a.")
                } else {
                    var stack = plugin.items.build(itemId, amount) ?: run { send(sender, "&cНеизвестный itemId."); return }
                    
                    // Для тестовых предметов устанавливаем quality/purity чтобы плейсхолдеры работали
                    if (itemId == "test_item_quality" || itemId == "test_item_purity") {
                        val cropItemFactory = plugin.cropItemFactory
                        if (cropItemFactory != null) {
                            // Устанавливаем качество HQ для тестирования
                            stack = cropItemFactory.createRegistryItem(itemId, Quality.HQ, amount, true) ?: stack
                            
                            // Для test_item_purity также устанавливаем чистоту
                            if (itemId == "test_item_purity") {
                                stack = cropItemFactory.setPurity(stack, 85.5) ?: stack
                            }
                        }
                    }
                    
                    p.inventory.addItem(stack)
                    send(sender, "&aВыдано &f$amount&ax &b$itemId&a игроку &f${p.name}&a.")
                }
            }
            "info" -> {
                if (!isAdmin(sender)) { send(sender, "&cНет прав."); return }
                val itemId = args.getOrNull(1) ?: run { send(sender, "&cУкажи itemId."); return }
                val stack = plugin.items.build(itemId, 1) ?: run { send(sender, "&cНеизвестный itemId."); return }
                send(sender, "&7Item &b$itemId&7 -> &f${stack.type}&7 cmd=&f${stack.itemMeta?.customModelData}")
            }
            else -> help(sender, isAdmin(sender))
        }
    }

    private fun cmdSubstances(sender: CommandSender, args: List<String>) {
        val sub = args.getOrNull(0)?.lowercase(Locale.ROOT) ?: "list"
        when (sub) {
            "list" -> {
                for ((k, v) in plugin.drugsConfigV2.substances) {
                    send(sender, "&f- &b${k.key}&7: &f${v.displayName}&7 (group=&f${v.group.key}&7)")
                }
            }
            "info" -> {
                if (!isAdmin(sender)) { send(sender, "&cНет прав."); return }
                val id = args.getOrNull(1)?.lowercase(Locale.ROOT) ?: run { send(sender, "&cУкажи subId."); return }
                val subCfg = plugin.drugsConfigV2.substances.entries.firstOrNull { it.key.key == id }?.value
                    ?: run { send(sender, "&cНеизвестный subId."); return }
                send(sender, "&b${subCfg.key.key}&7 itemId=&f${subCfg.itemId}&7 methods=&f${subCfg.methods.keys.joinToString(",")}")
            }
            "use" -> {
                if (!isAdmin(sender)) { send(sender, "&cНет прав."); return }
                val p = Bukkit.getPlayer(args.getOrNull(1) ?: "") ?: run { send(sender, "&cИгрок не найден."); return }
                val id = args.getOrNull(2)?.lowercase(Locale.ROOT) ?: run { send(sender, "&cУкажи subId."); return }
                val subCfg = plugin.drugsConfigV2.substances.entries.firstOrNull { it.key.key == id }?.value
                    ?: run { send(sender, "&cНеизвестный subId."); return }

                // New syntax: /md substances use <player> <subId> [tier] [-force]
                // Backward compatible: if a token matches a method name, we accept it as methodOverride.
                var tierOverride: Int? = null
                var force = false
                var methodOverride: ConsumeMethodKey? = null

                for (tok in args.drop(3)) {
                    val t = tok.trim()
                    if (t.equals("-force", true)) {
                        force = true
                        continue
                    }
                    val asInt = t.toIntOrNull()
                    if (asInt != null && tierOverride == null) {
                        tierOverride = asInt.coerceIn(1, 10)
                        continue
                    }
                    val m = runCatching { ConsumeMethodKey.valueOf(t.uppercase(Locale.ROOT)) }.getOrNull()
                    if (m != null) {
                        methodOverride = m
                        continue
                    }
                }

                val res = plugin.drugsV2.adminUse(
                    adminName = sender.name,
                    target = p,
                    substance = subCfg,
                    tierOverride = tierOverride,
                    force = force,
                    methodOverride = methodOverride
                )
                if (res.isSuccess) {
                    send(sender, "&aOK: &f${res.getOrNull()}")
                } else {
                    send(sender, "&c${res.exceptionOrNull()?.message ?: "blocked"}")
                }
            }
            else -> help(sender, isAdmin(sender))
        }
    }

    private fun cmdPlayer(sender: CommandSender, args: List<String>) {
        if (!isAdmin(sender)) { send(sender, "&cНет прав."); return }
        val p = Bukkit.getPlayer(args.getOrNull(0) ?: "") ?: run { send(sender, "&cИгрок не найден."); return }
        val sub = args.getOrNull(1)?.lowercase(Locale.ROOT) ?: "info"
        if (sub != "info") { send(sender, "&cТолько info."); return }
        
        val st = plugin.drugsV2.loadState(p.uniqueId)
        val cfg = plugin.drugsConfigV2
        val now = System.currentTimeMillis()
        
        send(sender, "&9========================================")
        send(sender, "&9  Информация об игроке: &f${p.name}")
        send(sender, "&9========================================")
        
        if (st.groups.isEmpty()) {
            send(sender, "&7Игрок ещё не употреблял лекарства.")
            return
        }
        
        send(sender, "")
        send(sender, "&8╔═══════════════════════════════════════════════════════════════════════════════╗")
        send(sender, "&8║ &fСемейство        &7│ &fВещество         &7│ &fКайф &7│ &fТол &7│ &fЗав &7│ &fЛомка &7│ &fПоследний раз &8║")
        send(sender, "&8╠═══════════════════════════════════════════════════════════════════════════════╣")
        
        val sortedGroups = st.groups.values.sortedByDescending { it.lastUseAt }
        for (gs in sortedGroups) {
            val groupCfg = cfg.groups[gs.group]
            val groupName = groupCfg?.displayName ?: gs.group.key
            val lastSub = gs.lastSubstanceKey?.let { key ->
                cfg.substances[key]?.displayName ?: key.key
            } ?: "—"
            
            val high = gs.high()
            val tol = gs.tolerance
            val dep = gs.dependency
            
            // Форматируем время последнего использования
            val lastUseStr = if (gs.lastUseAt > 0) {
                val diffMs = now - gs.lastUseAt
                "&7${formatTimeAgo(diffMs)} назад"
            } else {
                "&7—"
            }
            
            // Форматируем информацию о ломке
            val withdrawalStr = if (gs.withdrawalActive) {
                "&c&lАКТИВНА"
            } else if (gs.dependency > 0 && gs.nextCravingAt > 0) {
                val nextCravingMs = gs.nextCravingAt - now
                if (nextCravingMs > 0) {
                    "&eЧерез ${formatTimeAgo(nextCravingMs)}"
                } else {
                    "&eСкоро"
                }
            } else {
                "&7—"
            }
            
            // Цвета для метрик
            val highColor = when {
                high >= 8 -> "&c"
                high >= 5 -> "&e"
                else -> "&a"
            }
            val tolColor = when {
                tol >= 8 -> "&c"
                tol >= 5 -> "&e"
                else -> "&7"
            }
            val depColor = when {
                dep >= 8 -> "&c"
                dep >= 5 -> "&e"
                else -> "&7"
            }
            
            // Обрезаем длинные названия для компактности
            val groupNameShort = if (groupName.length > 14) groupName.take(11) + "..." else groupName.padEnd(14)
            val lastSubShort = if (lastSub.length > 16) lastSub.take(13) + "..." else lastSub.padEnd(16)
            
            // Первая строка: основная информация
            send(sender, "&8║ &f$groupNameShort &7│ &f$lastSubShort &7│ ${highColor}$high&7/10 &7│ ${tolColor}$tol&7/10 &7│ ${depColor}$dep&7/10 &7│ $withdrawalStr &7│ $lastUseStr &8║")
        }
        
        send(sender, "&8╚═══════════════════════════════════════════════════════════════════════════════╝")
        send(sender, "")
        send(sender, "&7&lЛегенда: &r&7Кайф (уровень кайфа) &7│ &7Тол (толерантность) &7│ &7Зав (зависимость) &7│ &7Ломка (статус/время до начала)")
        send(sender, "")
        send(sender, "&7Всего открыто веществ: &f&l${st.unlockedSubstances.size}")
    }

    
    private fun formatTimeAgo(ms: Long): String {
        val seconds = ms / 1000
        val minutes = seconds / 60
        val hours = minutes / 60
        val days = hours / 24
        
        return when {
            days > 0 -> "${days}д ${hours % 24}ч"
            hours > 0 -> "${hours}ч ${minutes % 60}м"
            minutes > 0 -> "${minutes}м ${seconds % 60}с"
            else -> "${seconds}с"
        }
    }

    private fun cmdStats(sender: CommandSender) {
        val p = sender as? Player ?: run {
            send(sender, "&cТолько для игрока.")
            return
        }
        val cfg = plugin.drugsConfigV2
        val st = plugin.drugsV2.loadState(p.uniqueId)

        val totalSubs = cfg.substances.size
        val unlockedSubs = st.unlockedSubstances.size
        val totalGroups = cfg.groups.size
        val fullyUnlockedGroups = cfg.groups.keys.count { gk ->
            val total = cfg.substances.values.count { it.group == gk }
            val unlocked = st.unlockedSubstances.count { k -> cfg.substances[k]?.group == gk }
            total > 0 && unlocked == total
        }

        send(p, "&7Открыто лекарств: &f$unlockedSubs&7/&f$totalSubs")
        send(p, "&7Полностью открыто семейств: &f$fullyUnlockedGroups&7/&f$totalGroups")

        val mode = plugin.config.getString("uiV2.statsHighMode", "per_group")!!.lowercase(Locale.ROOT)
        if (mode == "active_group") {
            val active = st.groups.values.maxByOrNull { it.lastUseAt }?.group
            if (active != null) {
                val gs = st.groups[active]
                send(p, "&7Текущий кайф (&f${cfg.groups[active]?.displayName ?: active.key}&7): &f${gs?.high() ?: 0}&7/&f10")
            } else {
                send(p, "&7Текущий кайф: &f0&7/&f10")
            }
        } else {
            send(p, "&7Текущий кайф (по семействам):")
            for ((gk, gcfg) in cfg.groups) {
                val h = st.groups[gk]?.high() ?: 0
                send(p, "&8- &f${gcfg.displayName}&7: &f$h&7/&f10")
            }
        }
    }

    private fun cmdMenu(sender: CommandSender) {
        val p = sender as? Player ?: run {
            send(sender, "&cТолько для игрока.")
            return
        }
        if (!p.hasPermission("manuldrugs.menu")) {
            send(sender, "&cНет прав.")
            return
        }
        // /md menu = меню семейств (старое V2 меню) - устаревшая команда, оставлена для совместимости
        plugin.menuV2.openMenu(p)
    }
    
    private fun cmdDrugs(sender: CommandSender, args: List<String>) {
        val p = sender as? Player ?: run {
            send(sender, "&cТолько для игрока.")
            return
        }
        
        // Подкоманда creation для просмотра ранга производителя
        if (args.isNotEmpty() && args[0].equals("creation", ignoreCase = true)) {
            plugin.creationGui?.open(p)
            return
        }
        
        // Подкоманда naming для системы именования
        if (args.isNotEmpty() && args[0].equals("naming", ignoreCase = true)) {
            if (args.size >= 2) {
                val action = args[1].lowercase()
                plugin.customDrugNamingManager?.handleCommand(p, action)
            }
            return
        }
        
        // Подкоманда crafts для просмотра крафтов
        if (args.isNotEmpty() && args[0].equals("crafts", ignoreCase = true)) {
            plugin.craftsMenuGui?.open(p) ?: run {
                send(sender, "&cМеню крафтов еще не загружено, попробуйте позже.")
            }
            return
        }
        
        // По умолчанию открываем GUI лекарств
        plugin.drugsMenuGui.open(p)
    }

    private fun cmdAdmin(sender: CommandSender, args: List<String>) {
        if (!isAdmin(sender)) { send(sender, "&cНет прав."); return }
        val sub = args.getOrNull(0)?.lowercase(Locale.ROOT) ?: run { help(sender, true); return }
        fun player(name: String?): Player = Bukkit.getPlayer(name ?: "") ?: error("Игрок не найден")
        when (sub) {
            "info" -> {
                val p = player(args.getOrNull(1))
                val st = plugin.drugsV2.loadState(p.uniqueId)
                send(sender, "&7--- &f${p.name} &7---")
                send(sender, "&7Unlocked substances: &f${st.unlockedSubstances.size}")
                for ((g, gs) in st.groups) {
                    send(sender, "&8- &f${g.key}&7: tried=${gs.tried} high=${gs.high()}/10 tol=${gs.tolerance}/10 dep=${gs.dependency}/10 withdrawal=${gs.withdrawalActive}")
                }
            }
            "set", "add" -> {
                val p = player(args.getOrNull(1))
                val group = DrugGroupKey((args.getOrNull(2) ?: error("group")).lowercase(Locale.ROOT))
                val metric = args.getOrNull(3) ?: error("metric")
                val value = args.getOrNull(4)?.toIntOrNull() ?: error("number")
                if (sub == "set") plugin.drugsV2.setMetric(p.uniqueId, group, metric, value)
                else plugin.drugsV2.addMetric(p.uniqueId, group, metric, value)
                send(sender, "&aOK")
            }
            "reset" -> {
                val p = player(args.getOrNull(1))
                val which = args.getOrNull(2)?.lowercase(Locale.ROOT) ?: "all"
                if (which == "all") plugin.drugsV2.reset(p.uniqueId, null)
                else plugin.drugsV2.reset(p.uniqueId, DrugGroupKey(which))
                send(sender, "&aOK")
            }
            "unlock", "lock" -> {
                val p = player(args.getOrNull(1))
                val key = SubstanceKey((args.getOrNull(2) ?: error("substance")).lowercase(Locale.ROOT))
                if (sub == "unlock") plugin.drugsV2.unlockSubstance(p.uniqueId, key) else plugin.drugsV2.lockSubstance(p.uniqueId, key)
                send(sender, "&aOK")
            }
            "unlockgroup", "lockgroup" -> {
                val p = player(args.getOrNull(1))
                val token = (args.getOrNull(2) ?: error("category")).lowercase(Locale.ROOT)
                if (sub == "unlockgroup") plugin.drugsV2.unlockCategory(p.uniqueId, token) else plugin.drugsV2.lockCategory(p.uniqueId, token)
                send(sender, "&aOK")
            }
            "high" -> {
                val p = player(args.getOrNull(1))
                val groupOrAll = args.getOrNull(2)?.lowercase(Locale.ROOT) ?: error("Укажите группу наркотиков или 'all'")
                val value = args.getOrNull(3)?.toIntOrNull() ?: error("Укажите значение (0-10)")
                
                if (value < 0 || value > 10) {
                    send(sender, "&cЗначение должно быть от 0 до 10")
                    return
                }
                
                if (groupOrAll == "all") {
                    // Установить high для всех групп
                    val groups = plugin.drugsConfigV2.groups.keys
                    for (group in groups) {
                        plugin.drugsV2.setMetric(p.uniqueId, group, "high", value)
                    }
                    send(sender, "&aКайф установлен на &f$value&a для всех наркотиков игрока &f${p.name}")
                } else {
                    // Установить high для конкретной группы
                    val group = DrugGroupKey(groupOrAll)
                    if (!plugin.drugsConfigV2.groups.containsKey(group)) {
                        send(sender, "&cГруппа наркотиков &f$groupOrAll&c не найдена")
                        send(sender, "&7Доступные группы: &f${plugin.drugsConfigV2.groups.keys.joinToString(", ") { it.key }}")
                        return
                    }
                    plugin.drugsV2.setMetric(p.uniqueId, group, "high", value)
                    val groupName = plugin.drugsConfigV2.groups[group]?.displayName ?: groupOrAll
                    send(sender, "&aКайф установлен на &f$value&a для &f$groupName&a игрока &f${p.name}")
                }
            }
            "depstat" -> {
                val playerName = args.getOrNull(1) ?: run {
                    send(sender, "&cУкажи ник игрока.")
                    return
                }
                val p = Bukkit.getPlayer(playerName) ?: run {
                    send(sender, "&cИгрок не найден.")
                    return
                }
                val st = plugin.drugsV2.loadState(p.uniqueId)
                val now = System.currentTimeMillis()
                val groupsWithDependency = st.groups.filter { it.value.dependency > 0 }
                
                if (groupsWithDependency.isEmpty()) {
                    send(sender, "&7--- &f${p.name} &7---")
                    send(sender, "&7У игрока нет зависимостей")
                    return
                }
                
                send(sender, "&7--- &f${p.name} &7---")
                send(sender, "&7Зависимости:")
                
                for ((groupKey, gs) in groupsWithDependency.entries.sortedBy { (key, _) -> key.key }) {
                    val groupCfg = plugin.drugsConfigV2.groups[groupKey]
                    val groupName = groupCfg?.displayName ?: groupKey.key
                    val dependency = gs.dependency
                    
                    // Рассчитываем время до распада одной полоски
                    val decayMinutes = groupCfg?.dependency?.decayMinutes ?: 60
                    val timeUntilDecay = if (gs.nextDependencyDecayAt > 0) {
                        val remaining = gs.nextDependencyDecayAt - now
                        if (remaining > 0) {
                            val minutes = (remaining / 60_000L).toInt()
                            val seconds = ((remaining % 60_000L) / 1_000L).toInt()
                            if (minutes > 0) {
                                "&f$minutes мин $seconds сек"
                            } else if (seconds > 0) {
                                "&f$seconds сек"
                            } else {
                                "&aСейчас"
                            }
                        } else {
                            "&aСейчас"
                        }
                    } else {
                        "&aСейчас"
                    }
                    
                    send(sender, "&8- &f$groupName&7: &cЗависимость $dependency/10&7, распад через: $timeUntilDecay")
                }
            }
            "setdep" -> {
                val playerName = args.getOrNull(1) ?: run {
                    send(sender, "&cУкажи ник игрока.")
                    return
                }
                val p = Bukkit.getPlayer(playerName) ?: run {
                    send(sender, "&cИгрок не найден.")
                    return
                }
                val groupKeyStr = args.getOrNull(2)?.lowercase(Locale.ROOT) ?: run {
                    send(sender, "&cУкажи группу наркотиков.")
                    return
                }
                val timeStr = args.getOrNull(3) ?: run {
                    send(sender, "&cУкажи время (например: 10s, 1m, 5m30s).")
                    return
                }
                
                val groupKey = DrugGroupKey(groupKeyStr)
                val st = plugin.drugsV2.loadState(p.uniqueId)
                val gs = st.groups[groupKey] ?: run {
                    send(sender, "&cУ игрока нет данных для группы &f$groupKeyStr")
                    return
                }
                
                if (gs.dependency <= 0) {
                    send(sender, "&cУ игрока нет зависимости для группы &f$groupKeyStr")
                    return
                }
                
                val timeMs = parseTimeToMillis(timeStr) ?: run {
                    send(sender, "&cНеверный формат времени. Используй: 10s, 1m, 5m30s и т.д.")
                    return
                }
                
                val now = System.currentTimeMillis()
                gs.nextDependencyDecayAt = now + timeMs
                // Сохраняем состояние
                plugin.drugsV2.saveState(p.uniqueId)
                
                val groupName = plugin.drugsConfigV2.groups[groupKey]?.displayName ?: groupKeyStr
                val minutes = (timeMs / 60_000L).toInt()
                val seconds = ((timeMs % 60_000L) / 1_000L).toInt()
                val timeDisplay = if (minutes > 0) {
                    "$minutes мин $seconds сек"
                } else {
                    "$seconds сек"
                }
                    send(sender, "&aВремя распада зависимости установлено на &f$timeDisplay&a для &f$groupName&a игрока &f${p.name}")
            }
            "tolstat" -> {
                val playerName = args.getOrNull(1) ?: run {
                    send(sender, "&cУкажи ник игрока.")
                    return
                }
                val p = Bukkit.getPlayer(playerName) ?: run {
                    send(sender, "&cИгрок не найден.")
                    return
                }
                val st = plugin.drugsV2.loadState(p.uniqueId)
                val now = System.currentTimeMillis()
                val groupsWithTolerance = st.groups.filter { it.value.tolerance > 0 }
                
                if (groupsWithTolerance.isEmpty()) {
                    send(sender, "&7--- &f${p.name} &7---")
                    send(sender, "&7У игрока нет толерантности")
                    return
                }
                
                send(sender, "&7--- &f${p.name} &7---")
                send(sender, "&7Толерантность:")
                
                for ((groupKey, gs) in groupsWithTolerance.entries.sortedBy { (key, _) -> key.key }) {
                    val groupCfg = plugin.drugsConfigV2.groups[groupKey]
                    val groupName = groupCfg?.displayName ?: groupKey.key
                    val tolerance = gs.tolerance
                    
                    // Рассчитываем время до распада одной полоски
                    val decayMinutes = groupCfg?.tolerance?.decayMinutes ?: 60
                    val timeUntilDecay = if (gs.nextToleranceDecayAt > 0) {
                        val remaining = gs.nextToleranceDecayAt - now
                        if (remaining > 0) {
                            val minutes = (remaining / 60_000L).toInt()
                            val seconds = ((remaining % 60_000L) / 1_000L).toInt()
                            if (minutes > 0) {
                                "&f$minutes мин $seconds сек"
                            } else if (seconds > 0) {
                                "&f$seconds сек"
                            } else {
                                "&aСейчас"
                            }
                        } else {
                            "&aСейчас"
                        }
                    } else {
                        "&aСейчас"
                    }
                    
                    send(sender, "&8- &f$groupName&7: &eТолерантность $tolerance/10&7, распад через: $timeUntilDecay")
                }
            }
            "settol" -> {
                val playerName = args.getOrNull(1) ?: run {
                    send(sender, "&cУкажи ник игрока.")
                    return
                }
                val p = Bukkit.getPlayer(playerName) ?: run {
                    send(sender, "&cИгрок не найден.")
                    return
                }
                val groupKeyStr = args.getOrNull(2)?.lowercase(Locale.ROOT) ?: run {
                    send(sender, "&cУкажи группу наркотиков.")
                    return
                }
                val timeStr = args.getOrNull(3) ?: run {
                    send(sender, "&cУкажи время (например: 10s, 1m, 5m30s).")
                    return
                }
                
                val groupKey = DrugGroupKey(groupKeyStr)
                val st = plugin.drugsV2.loadState(p.uniqueId)
                val gs = st.groups[groupKey] ?: run {
                    send(sender, "&cУ игрока нет данных для группы &f$groupKeyStr")
                    return
                }
                
                if (gs.tolerance <= 0) {
                    send(sender, "&cУ игрока нет толерантности для группы &f$groupKeyStr")
                    return
                }
                
                val timeMs = parseTimeToMillis(timeStr) ?: run {
                    send(sender, "&cНеверный формат времени. Используй: 10s, 1m, 5m30s и т.д.")
                    return
                }
                
                val now = System.currentTimeMillis()
                gs.nextToleranceDecayAt = now + timeMs
                // Сохраняем состояние
                plugin.drugsV2.saveState(p.uniqueId)
                
                val groupName = plugin.drugsConfigV2.groups[groupKey]?.displayName ?: groupKeyStr
                val minutes = (timeMs / 60_000L).toInt()
                val seconds = ((timeMs % 60_000L) / 1_000L).toInt()
                val timeDisplay = if (minutes > 0) {
                    "$minutes мин $seconds сек"
                } else {
                    "$seconds сек"
                }
                send(sender, "&aВремя распада толерантности установлено на &f$timeDisplay&a для &f$groupName&a игрока &f${p.name}")
            }
            else -> help(sender, true)
        }
    }

    private fun cmdGive(sender: CommandSender, args: List<String>) {
        if (!isAdmin(sender)) {
            send(sender, "&cНет прав.")
            return
        }
        
        val playerName = args.getOrNull(0) ?: run {
            send(sender, "&cУкажи ник игрока.")
            return
        }
        val p = Bukkit.getPlayer(playerName) ?: run {
            send(sender, "&cИгрок не найден.")
            return
        }
        
        val itemId = args.getOrNull(1) ?: run {
            send(sender, "&cУкажи itemId лекарства.")
            return
        }
        
        val methodName = args.getOrNull(2) ?: run {
            send(sender, "&cУкажи метод употребления.")
            return
        }
        
        // Находим вещество по itemId
        val substance = plugin.substanceIndexV2.byItemId(itemId) ?: run {
            send(sender, "&cНаркотик с itemId &f$itemId&c не найден.")
            return
        }
        
        // Парсим метод
        val method = try {
            ConsumeMethodKey.valueOf(methodName.uppercase(Locale.ROOT))
        } catch (e: IllegalArgumentException) {
            send(sender, "&cНеизвестный метод: &f$methodName")
            return
        }
        
        // Проверяем, что лекарство поддерживает этот метод
        if (!substance.methods.containsKey(method)) {
            val supportedMethods = substance.methods.keys.joinToString(", ") { it.name.lowercase(Locale.ROOT) }
            send(sender, "&cНаркотик &f${substance.displayName}&c не поддерживает метод &f$methodName&c.")
            send(sender, "&7Поддерживаемые методы: &f$supportedMethods")
            return
        }
        
        // Парсим quality и purity (опциональные аргументы)
        val qualityArg = args.getOrNull(3)
        val quality = qualityArg?.let {
            try {
                me.manulcraft.manuldrugs.v2.crops.Quality.valueOf(it.uppercase(Locale.ROOT))
            } catch (e: IllegalArgumentException) {
                send(sender, "&cНеизвестное качество: &f$it&c. Доступные: LQ, MQ, HQ, LEGENDARY")
                return
            }
        }
        
        val purityArg = args.getOrNull(4)
        val purity = purityArg?.toDoubleOrNull()?.let {
            if (it < 0.0 || it > 100.0) {
                send(sender, "&cЧистота должна быть от 0 до 100.")
                return
            }
            it
        }
        
        // Создаем предмет в зависимости от метода
        val item = when (method) {
            ConsumeMethodKey.SNIFF, ConsumeMethodKey.EAT -> {
                // Для sniff и eat выдаем сам лекарство
                plugin.items.build(itemId, 1) ?: run {
                    send(sender, "&cНе удалось создать предмет с itemId &f$itemId&c.")
                    return
                }
            }
            ConsumeMethodKey.JOINT -> plugin.methodItemFactory.buildJoint(substance, quality)
            ConsumeMethodKey.BONG -> plugin.methodItemFactory.buildBongFilled(substance, quality, purity)
            ConsumeMethodKey.THE_FLASK -> plugin.methodItemFactory.buildFlaskFilled(substance)
            ConsumeMethodKey.BULIK -> plugin.methodItemFactory.buildBulikFilled(substance, quality, purity)
            ConsumeMethodKey.SYRINGE -> plugin.methodItemFactory.buildSyringeFilled(substance, quality, purity)
            ConsumeMethodKey.VODNIK -> plugin.methodItemFactory.buildVodnikFilled(substance)
            ConsumeMethodKey.CIGARETTE -> plugin.methodItemFactory.buildCigaretteFilled(substance, quality)
            ConsumeMethodKey.CIGARILLO -> plugin.methodItemFactory.buildCigarilloFilled(substance)
            ConsumeMethodKey.CIGAR -> plugin.methodItemFactory.buildCigarFilled(substance)
            else -> {
                send(sender, "&cМетод &f$methodName&c не поддерживается для выдачи через команду.")
                return
            }
        }
        
        p.inventory.addItem(item)
        val displayName = item.itemMeta?.displayName ?: substance.displayName
        send(sender, "&aВыдано &f$displayName&a игроку &f${p.name}&a.")
    }

    private fun onlineNames(): List<String> = Bukkit.getOnlinePlayers().map { it.name }

    private fun isAdmin(sender: CommandSender): Boolean =
        sender.hasPermission("manuldrugs.admin")

    private fun cmdTest(sender: CommandSender) {
        if (sender !is Player) {
            send(sender, "&cТолько для игроков")
            return
        }
        
        val player = sender
        val playerName = player.name
    }

    private fun cmdCheat(sender: CommandSender) {
        if (sender !is Player) {
            send(sender, "&cТолько для игрока.")
            return
        }
        if (!sender.hasPermission("manuldrugs.cheat")) {
            send(sender, "&cНет прав.")
            return
        }
        val menu = me.manulcraft.manuldrugs.v2.gui.CheatMenu(
            plugin = plugin,
            player = sender,
            items = plugin.items,
            cropItemFactory = plugin.cropItemFactory!!,
            cropConfigs = plugin.cropConfigs,
            isRussian = { plugin.config.getString("language", "ru") == "ru" }
        )
        menu.open()
    }

    private fun cmdGuide(sender: CommandSender) {
        if (sender !is Player) {
            send(sender, "&cТолько для игрока.")
            return
        }
        if (!sender.hasPermission("manuldrugs.guide")) {
            send(sender, "&cНет прав.")
            return
        }
        val menu = me.manulcraft.manuldrugs.v2.gui.GuideMenu(
            plugin = plugin,
            player = sender,
            items = plugin.items,
            cropItemFactory = plugin.cropItemFactory!!,
            cropConfigs = plugin.cropConfigs,
            isRussian = { plugin.config.getString("language", "ru") == "ru" }
        )
        menu.open()
    }

    private fun cmdCartel(sender: CommandSender, args: List<String>) {
        val cartelManager = plugin.cartel ?: run {
            send(sender, "&cСистема картеля не инициализирована.")
            return
        }
        
        val admin = isAdmin(sender) || sender.hasPermission("manuldrugs.admin.cartel")
        
        val sub = args.getOrNull(0)?.lowercase(Locale.ROOT) ?: "help"
        
        // Административные команды (не требуют Player)
        when (sub) {
            "reset" -> {
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                val targetName = args.getOrNull(1)
                if (targetName == null) {
                    send(sender, "&cИспользование: &f/md cartel reset <игрок>")
                    return
                }
                val target = Bukkit.getOfflinePlayer(targetName)
                if (cartelManager.resetPlayerData(target.uniqueId)) {
                    send(sender, "&aДанные картеля игрока &f${target.name}&a сброшены.")
                } else {
                    send(sender, "&cОшибка при сбросе данных игрока.")
                }
            }
            "give" -> {
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                val targetName = args.getOrNull(1)
                val drugId = args.getOrNull(2)
                val days = args.getOrNull(3)?.toIntOrNull() ?: 7
                
                if (targetName == null || drugId == null) {
                    send(sender, "&cИспользование: &f/md cartel give <игрок> <drugId> [дни]")
                    send(sender, "&7Пример: &f/md cartel give Player cocaine 30")
                    send(sender, "&7По умолчанию лицензия выдается на 7 дней")
                    return
                }
                
                val target = Bukkit.getOfflinePlayer(targetName)
                if (cartelManager.giveLicense(target.uniqueId, drugId, days)) {
                    send(sender, "&aЛицензия на &f$drugId&a выдана игроку &f${target.name}&a на &f$days&a дней.")
                } else {
                    send(sender, "&cОшибка при выдаче лицензии.")
                }
            }
            "resetfirsttime", "resetfirst" -> {
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                val targetName = args.getOrNull(1)
                if (targetName == null) {
                    send(sender, "&cИспользование: &f/md cartel resetfirsttime <игрок>")
                    return
                }
                val target = Bukkit.getOfflinePlayer(targetName)
                if (cartelManager.resetFirstTimeStatus(target.uniqueId)) {
                    send(sender, "&aСтатус первого визита игрока &f${target.name}&a сброшен.")
                } else {
                    send(sender, "&cОшибка при сбросе статуса.")
                }
            }
            "rankup" -> {
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                val targetName = args.getOrNull(1)
                val drugId = args.getOrNull(2)
                if (targetName == null || drugId == null) {
                    send(sender, "&cИспользование: &f/md cartel rankup <игрок> <drugId>")
                    send(sender, "&7Пример: &f/md cartel rankup Player cocaine")
                    return
                }
                val target = Bukkit.getOfflinePlayer(targetName)
                if (cartelManager.increaseRank(target.uniqueId, drugId)) {
                    send(sender, "&aРанг игрока &f${target.name}&a для &f$drugId&a увеличен на 1 уровень.")
                } else {
                    send(sender, "&cОшибка при увеличении ранга. Возможно, ранг уже максимальный или нет лицензии.")
                }
            }
            "rankdown" -> {
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                val targetName = args.getOrNull(1)
                val drugId = args.getOrNull(2)
                if (targetName == null || drugId == null) {
                    send(sender, "&cИспользование: &f/md cartel rankdown <игрок> <drugId>")
                    send(sender, "&7Пример: &f/md cartel rankdown Player cocaine")
                    return
                }
                val target = Bukkit.getOfflinePlayer(targetName)
                if (cartelManager.decreaseRank(target.uniqueId, drugId)) {
                    send(sender, "&aРанг игрока &f${target.name}&a для &f$drugId&a уменьшен на 1 уровень.")
                } else {
                    send(sender, "&cОшибка при уменьшении ранга. Возможно, ранг уже минимальный или нет лицензии.")
                }
            }
            "setrank" -> {
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                val targetName = args.getOrNull(1)
                val drugId = args.getOrNull(2)
                val level = args.getOrNull(3)?.toIntOrNull()
                if (targetName == null || drugId == null || level == null) {
                    send(sender, "&cИспользование: &f/md cartel setrank <игрок> <drugId> <уровень>")
                    send(sender, "&7Пример: &f/md cartel setrank Player cocaine 3")
                    send(sender, "&7Уровень должен быть от 1 до 3")
                    return
                }
                if (level < 1 || level > 3) {
                    send(sender, "&cУровень должен быть от 1 до 3")
                    return
                }
                val target = Bukkit.getOfflinePlayer(targetName)
                if (cartelManager.setRank(target.uniqueId, drugId, level)) {
                    send(sender, "&aРанг игрока &f${target.name}&a для &f$drugId&a установлен на уровень &f$level&a.")
                } else {
                    send(sender, "&cОшибка при установке ранга. Возможно, нет лицензии.")
                }
            }
            "growerrankup" -> {
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                val targetName = args.getOrNull(1)
                if (targetName == null) {
                    send(sender, "&cИспользование: &f/md cartel growerrankup <игрок>")
                    send(sender, "&7Пример: &f/md cartel growerrankup Player")
                    return
                }
                val target = Bukkit.getOfflinePlayer(targetName)
                val growerRankManager = me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRankManager(plugin, cartelManager)
                if (growerRankManager.increaseGrowerRank(target.uniqueId)) {
                    val newRank = growerRankManager.getGrowerRank(target.uniqueId)
                    send(sender, "&aРанг гровера игрока &f${target.name}&a повышен до &f${newRank.displayName}&a (Уровень ${newRank.level}).")
                } else {
                    send(sender, "&cОшибка при повышении ранга гровера. Возможно, ранг уже максимальный.")
                }
            }
            "growerrankdown" -> {
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                val targetName = args.getOrNull(1)
                if (targetName == null) {
                    send(sender, "&cИспользование: &f/md cartel growerrankdown <игрок>")
                    send(sender, "&7Пример: &f/md cartel growerrankdown Player")
                    return
                }
                val target = Bukkit.getOfflinePlayer(targetName)
                val growerRankManager = me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRankManager(plugin, cartelManager)
                val currentRank = growerRankManager.getGrowerRank(target.uniqueId)
                val previousRank = me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRank.values().firstOrNull { it.level == currentRank.level - 1 }
                if (previousRank != null) {
                    growerRankManager.setGrowerRank(target.uniqueId, previousRank)
                    send(sender, "&aРанг гровера игрока &f${target.name}&a понижен до &f${previousRank.displayName}&a (Уровень ${previousRank.level}).")
                } else {
                    send(sender, "&cОшибка при понижении ранга гровера. Возможно, ранг уже минимальный.")
                }
            }
            "setgrowerrank" -> {
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                val targetName = args.getOrNull(1)
                val level = args.getOrNull(2)?.toIntOrNull()
                if (targetName == null || level == null) {
                    send(sender, "&cИспользование: &f/md cartel setgrowerrank <игрок> <уровень>")
                    send(sender, "&7Пример: &f/md cartel setgrowerrank Player 2")
                    send(sender, "&7Уровень должен быть от 0 до 3")
                    send(sender, "&7(0 = Дилетант, 1 = Ученик, 2 = Гровер, 3 = Культиватор)")
                    return
                }
                if (level < 0 || level > 3) {
                    send(sender, "&cУровень должен быть от 0 до 3")
                    return
                }
                val target = Bukkit.getOfflinePlayer(targetName)
                val growerRankManager = me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRankManager(plugin, cartelManager)
                val rank = me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRank.fromLevel(level)
                growerRankManager.setGrowerRank(target.uniqueId, rank)
                send(sender, "&aРанг гровера игрока &f${target.name}&a установлен на &f${rank.displayName}&a (Уровень ${rank.level}).")
            }
            "order_add" -> {
                // Административная команда для выдачи заказа
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                
                if (args.size < 2) {
                    send(sender, "&cИспользование: &f/md cartel order_add <игрок> [drugId] [кол-во] [чистота] [-force]")
                    return
                }
                
                val targetName = args[1]
                val drugId = args.getOrNull(2)
                val amount = args.getOrNull(3)?.toIntOrNull()
                val purity = args.getOrNull(4)?.toIntOrNull()
                val force = args.lastOrNull()?.lowercase(Locale.ROOT) == "-force"
                
                val target = Bukkit.getOfflinePlayer(targetName)
                val order = cartelManager.giveOrder(
                    target.uniqueId,
                    drugId = drugId,
                    amount = amount,
                    purity = purity,
                    force = force
                )
                
                if (order != null) {
                    send(sender, "&aЗаказ успешно выдан игроку &f${target.name}&a.")
                    send(sender, "&7Наркотик: &f${order.drugId}&7, Количество: &f${order.amount}&7, Чистота: &f${order.requiredPurity}%")
                } else {
                    send(sender, "&cНе удалось выдать заказ. Проверьте:")
                    send(sender, "&7- Есть ли у игрока активный заказ")
                    send(sender, "&7- Есть ли у игрока лицензия на указанный лекарство")
                    if (amount != null && !force) {
                        send(sender, "&7- Соответствует ли количество уровню лицензии")
                    }
                }
            }
            "license" -> {
                val licenseSub = args.getOrNull(1)?.lowercase(Locale.ROOT)
                
                // Если нет подкоманды, открываем GUI (для всех игроков)
                if (licenseSub == null) {
                    if (sender !is Player) {
                        send(sender, "&cТолько для игрока.")
                        return
                    }
                    val gui = me.manulcraft.manuldrugs.v2.cartel.CartelLicenseGui(plugin, cartelManager, sender)
                    gui.open()
                    return
                }
                
                // Административные команды для управления лицензиями
                if (!admin) {
                    send(sender, "&cНет прав.")
                    return
                }
                
                when (licenseSub) {
                    "list" -> {
                        val targetName = args.getOrNull(2)
                        if (targetName == null) {
                            send(sender, "&cИспользование: &f/md cartel license list <игрок>")
                            return
                        }
                        val target = Bukkit.getOfflinePlayer(targetName)
                        val data = cartelManager.getPlayerData(target.uniqueId)
                        
                        send(sender, "&7--- &fЛицензии игрока ${target.name} &7---")
                        if (data.licenses.isEmpty()) {
                            send(sender, "&7У игрока нет лицензий.")
                            return
                        }
                        
                        val now = System.currentTimeMillis()
                        val dateFormatter = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                        val zoneId = java.time.ZoneId.systemDefault()
                        
                        for (license in data.licenses.sortedBy { it.drugId }) {
                            val isExpired = license.nextPaymentDue < now
                            val status = if (isExpired) "&cПросрочена" else "&aАктивна"
                            val nextPaymentDate = java.time.Instant.ofEpochMilli(license.nextPaymentDue)
                                .atZone(zoneId)
                                .format(dateFormatter)
                            
                            val rankName = when (license.level) {
                                0 -> "Дилетант"
                                1 -> "Ученик"
                                2 -> "Варщик"
                                3 -> "Мастер"
                                else -> "Уровень ${license.level}"
                            }
                            
                            send(sender, "&7- &f${license.drugId}&7:")
                            send(sender, "  &7Уровень: &f$rankName&7 (${license.level})")
                            send(sender, "  &7Опыт: &f${String.format("%.2f", license.experience)}")
                            send(sender, "  &7Статус: $status")
                            send(sender, "  &7Следующая оплата: &f$nextPaymentDate")
                        }
                    }
                    "add" -> {
                        val targetName = args.getOrNull(2)
                        val drugId = args.getOrNull(3)
                        val days = args.getOrNull(4)?.toIntOrNull() ?: 7
                        val level = args.getOrNull(5)?.toIntOrNull() ?: 0
                        
                        if (targetName == null || drugId == null) {
                            send(sender, "&cИспользование: &f/md cartel license add <игрок> <drugId> [дни] [уровень]")
                            send(sender, "&7Пример: &f/md cartel license add Player cocaine 30 2")
                            send(sender, "&7По умолчанию: 7 дней, уровень 0")
                            return
                        }
                        
                        if (level < 0 || level > 3) {
                            send(sender, "&cУровень должен быть от 0 до 3")
                            return
                        }
                        
                        val target = Bukkit.getOfflinePlayer(targetName)
                        if (cartelManager.giveLicense(target.uniqueId, drugId, days, level)) {
                            send(sender, "&aЛицензия на &f$drugId&a выдана игроку &f${target.name}&a на &f$days&a дней (уровень $level).")
                        } else {
                            send(sender, "&cОшибка при выдаче лицензии.")
                        }
                    }
                    "remove" -> {
                        val targetName = args.getOrNull(2)
                        val drugId = args.getOrNull(3)
                        
                        if (targetName == null || drugId == null) {
                            send(sender, "&cИспользование: &f/md cartel license remove <игрок> <drugId>")
                            send(sender, "&7Пример: &f/md cartel license remove Player cocaine")
                            return
                        }
                        
                        val target = Bukkit.getOfflinePlayer(targetName)
                        if (cartelManager.removeLicense(target.uniqueId, drugId)) {
                            send(sender, "&aЛицензия на &f$drugId&a удалена у игрока &f${target.name}&a.")
                        } else {
                            send(sender, "&cЛицензия не найдена.")
                        }
                    }
                    "setlevel" -> {
                        val targetName = args.getOrNull(2)
                        val drugId = args.getOrNull(3)
                        val level = args.getOrNull(4)?.toIntOrNull()
                        
                        if (targetName == null || drugId == null || level == null) {
                            send(sender, "&cИспользование: &f/md cartel license setlevel <игрок> <drugId> <уровень>")
                            send(sender, "&7Пример: &f/md cartel license setlevel Player cocaine 3")
                            send(sender, "&7Уровень должен быть от 0 до 3")
                            return
                        }
                        
                        if (level < 0 || level > 3) {
                            send(sender, "&cУровень должен быть от 0 до 3")
                            return
                        }
                        
                        val target = Bukkit.getOfflinePlayer(targetName)
                        if (cartelManager.setLicenseLevel(target.uniqueId, drugId, level)) {
                            val rankName = when (level) {
                                0 -> "Дилетант"
                                1 -> "Ученик"
                                2 -> "Варщик"
                                3 -> "Мастер"
                                else -> "Уровень $level"
                            }
                            send(sender, "&aУровень лицензии на &f$drugId&a для игрока &f${target.name}&a установлен на &f$rankName&a ($level).")
                        } else {
                            send(sender, "&cОшибка. Лицензия не найдена.")
                        }
                    }
                    "setexp" -> {
                        val targetName = args.getOrNull(2)
                        val drugId = args.getOrNull(3)
                        val experience = args.getOrNull(4)?.toDoubleOrNull()
                        
                        if (targetName == null || drugId == null || experience == null) {
                            send(sender, "&cИспользование: &f/md cartel license setexp <игрок> <drugId> <опыт>")
                            send(sender, "&7Пример: &f/md cartel license setexp Player cocaine 100.5")
                            return
                        }
                        
                        if (experience < 0) {
                            send(sender, "&cОпыт не может быть отрицательным")
                            return
                        }
                        
                        val target = Bukkit.getOfflinePlayer(targetName)
                        if (cartelManager.setLicenseExperience(target.uniqueId, drugId, experience)) {
                            send(sender, "&aОпыт лицензии на &f$drugId&a для игрока &f${target.name}&a установлен на &f$experience&a.")
                        } else {
                            send(sender, "&cОшибка. Лицензия не найдена.")
                        }
                    }
                    "extend" -> {
                        val targetName = args.getOrNull(2)
                        val drugId = args.getOrNull(3)
                        val days = args.getOrNull(4)?.toIntOrNull()
                        
                        if (targetName == null || drugId == null || days == null) {
                            send(sender, "&cИспользование: &f/md cartel license extend <игрок> <drugId> <дни>")
                            send(sender, "&7Пример: &f/md cartel license extend Player cocaine 30")
                            return
                        }
                        
                        if (days <= 0) {
                            send(sender, "&cКоличество дней должно быть больше 0")
                            return
                        }
                        
                        val target = Bukkit.getOfflinePlayer(targetName)
                        if (cartelManager.extendLicense(target.uniqueId, drugId, days)) {
                            send(sender, "&aЛицензия на &f$drugId&a для игрока &f${target.name}&a продлена на &f$days&a дней.")
                        } else {
                            send(sender, "&cОшибка. Лицензия не найдена.")
                        }
                    }
                    "expire" -> {
                        val targetName = args.getOrNull(2)
                        val drugId = args.getOrNull(3)
                        
                        if (targetName == null || drugId == null) {
                            send(sender, "&cИспользование: &f/md cartel license expire <игрок> <drugId>")
                            send(sender, "&7Пример: &f/md cartel license expire Player cocaine")
                            return
                        }
                        
                        val target = Bukkit.getOfflinePlayer(targetName)
                        if (cartelManager.expireLicense(target.uniqueId, drugId)) {
                            send(sender, "&aЛицензия на &f$drugId&a для игрока &f${target.name}&a сделана просроченной.")
                        } else {
                            send(sender, "&cОшибка. Лицензия не найдена.")
                        }
                    }
                    else -> {
                        send(sender, "&cИспользование: &f/md cartel license <команда>")
                        send(sender, "&7Доступные команды:")
                        send(sender, "&7  &flist &7- Показать все лицензии игрока")
                        send(sender, "&7  &fadd &7- Добавить лицензию")
                        send(sender, "&7  &fremove &7- Удалить лицензию")
                        send(sender, "&7  &fsetlevel &7- Установить уровень лицензии")
                        send(sender, "&7  &fsetexp &7- Установить опыт лицензии")
                        send(sender, "&7  &fextend &7- Продлить лицензию")
                        send(sender, "&7  &fexpire &7- Сделать лицензию просроченной")
                    }
                }
            }
            else -> {
                // Команды для игроков (требуют Player)
                if (sender !is Player) {
                    send(sender, "&cТолько для игрока.")
                    return
                }
                
                when (sub) {
                            "shop" -> {
                        val gui = me.manulcraft.manuldrugs.v2.cartel.CartelShopGui(plugin, cartelManager, sender, plugin.cropItemFactory!!)
                        gui.open()
                    }
                    "shopprice", "shop-price" -> {
                        if (!admin) {
                            send(sender, "&cНет прав.")
                            return
                        }
                        handleShopPriceCommand(sender, args.drop(1))
                    }
                    "orders" -> {
                        val data = cartelManager.getPlayerData(sender.uniqueId)
                        if (data.currentOrder == null) {
                            send(sender, "&cУ вас нет активного заказа. Дождитесь следующего заказа от картеля.")
                            return
                        }
                        val gui = me.manulcraft.manuldrugs.v2.cartel.CartelOrderGui(plugin, cartelManager, sender)
                        gui.open()
                    }
                    "talk" -> {
                        // Начать диалог с картелем
                        cartelManager.startDialog(sender)
                    }
                    "dialog" -> {
                        // Обработать выбор в диалоге
                        val choice = args.getOrNull(1)?.toIntOrNull()
                        if (choice == null || choice < 1) {
                            send(sender, "&cИспользование: &f/md cartel dialog <номер>")
                            send(sender, "&7Выберите номер ответа из диалога (1, 2, 3, 4, 5...)")
                            return
                        }
                        cartelManager.handleDialogChoice(sender, choice)
                    }
                    "help", "h" -> {
                        send(sender, "&9--- &cEl Manulo &9---")
                        send(sender, "&b/md cartel talk &7- Начать разговор с картелем")
                        send(sender, "&b/md cartel dialog <номер> &7- Выбрать ответ в диалоге")
                        send(sender, "&b/md cartel shop &7- Открыть магазин картеля")
                        send(sender, "&b/md cartel license &7- Купить лицензии")
                        send(sender, "&b/md cartel orders &7- Сдать заказ")
                        if (admin) {
                            send(sender, "")
                            send(sender, "&9--- &cАдмин команды &9---")
                            send(sender, "&b/md cartel reset <игрок> &7- Сбросить все данные картеля")
                            send(sender, "&b/md cartel give <игрок> <drugId> [дни] &7- Выдать лицензию")
                            send(sender, "&b/md cartel resetfirsttime <игрок> &7- Сбросить статус первого визита")
                            send(sender, "&b/md cartel rankup <игрок> <drugId> &7- Увеличить ранг на 1")
                            send(sender, "&b/md cartel rankdown <игрок> <drugId> &7- Уменьшить ранг на 1")
                            send(sender, "&b/md cartel setrank <игрок> <drugId> <уровень> &7- Установить ранг")
                            send(sender, "&b/md cartel growerrankup <игрок> &7- Увеличить ранг гровера на 1")
                            send(sender, "&b/md cartel growerrankdown <игрок> &7- Уменьшить ранг гровера на 1")
                            send(sender, "&b/md cartel setgrowerrank <игрок> <уровень> &7- Установить ранг гровера (0-3)")
                            send(sender, "&b/md cartel order_add <игрок> [drugId] [кол-во] [чистота] [-force] &7- Выдать заказ")
                        send(sender, "&b/md cartel shopprice set <категория> <itemId> <цена> &7- Установить цену")
                        send(sender, "&b/md cartel shopprice get <категория> <itemId> &7- Получить цену")
                        send(sender, "&b/md cartel shopprice list [категория] &7- Список всех цен")
                            send(sender, "")
                            send(sender, "&9--- &cУправление лицензиями &9---")
                            send(sender, "&b/md cartel license list <игрок> &7- Показать все лицензии игрока")
                            send(sender, "&b/md cartel license add <игрок> <drugId> [дни] [уровень] &7- Добавить лицензию")
                            send(sender, "&b/md cartel license remove <игрок> <drugId> &7- Удалить лицензию")
                            send(sender, "&b/md cartel license setlevel <игрок> <drugId> <уровень> &7- Установить уровень (0-3)")
                            send(sender, "&b/md cartel license setexp <игрок> <drugId> <опыт> &7- Установить опыт")
                            send(sender, "&b/md cartel license extend <игрок> <drugId> <дни> &7- Продлить лицензию")
                            send(sender, "&b/md cartel license expire <игрок> <drugId> &7- Сделать лицензию просроченной")
                        send(sender, "&b/md cartel shopprice license <buy|renew> [цена] &7- Управление ценами лицензий")
                        send(sender, "&7  Категории: &fworkbench&7, &fingredients&7, &fseeds")
                        }
                    }
                    else -> {
                        send(sender, "&cНеизвестная команда. Используйте &f/md cartel help")
                    }
                }
            }
        }
    }
    
    private fun handleShopPriceCommand(sender: CommandSender, args: List<String>) {
        val cartelManager = plugin.cartel ?: run {
            send(sender, "&cСистема картеля не инициализирована.")
            return
        }
        
        if (args.isEmpty()) {
            send(sender, "&6=== Управление ценами магазина картеля ===")
            send(sender, "&b/md cartel shopprice set <категория> <itemId> <цена> &7- Установить цену")
            send(sender, "&b/md cartel shopprice get <категория> <itemId> &7- Получить цену")
            send(sender, "&b/md cartel shopprice list [категория] &7- Список всех цен")
            send(sender, "&b/md cartel shopprice license <buy|renew> [цена] &7- Управление ценами лицензий")
            send(sender, "&7Категории: &fworkbench&7 (механизмы), &fingredients&7 (ингредиенты), &fseeds&7 (семена)")
            send(sender, "&7Примеры:")
            send(sender, "&7  /md cartel shopprice set workbench drug_cauldron 15000")
            send(sender, "&7  /md cartel shopprice get ingredients acid")
            send(sender, "&7  /md cartel shopprice list workbench")
            send(sender, "&7  /md cartel shopprice license buy 150")
            send(sender, "&7  /md cartel shopprice license renew 15")
            return
        }
        
        val action = args[0].lowercase(Locale.ROOT)
        
        when (action) {
            "license" -> {
                if (args.size < 2) {
                    send(sender, "&cИспользование: &f/md cartel shopprice license <buy|renew> [цена]")
                    send(sender, "&7Примеры:")
                    send(sender, "&7  /md cartel shopprice license buy &7- показать цену покупки")
                    send(sender, "&7  /md cartel shopprice license buy 150 &7- установить цену покупки")
                    send(sender, "&7  /md cartel shopprice license renew &7- показать цену продления")
                    send(sender, "&7  /md cartel shopprice license renew 15 &7- установить цену продления")
                    return
                }
                
                val licenseType = args[1].lowercase(Locale.ROOT)
                
                if (args.size >= 3) {
                    // Установка цены
                    val price = args[2].toDoubleOrNull()
                    if (price == null || price < 0) {
                        send(sender, "&cЦена должна быть положительным числом")
                        return
                    }
                    
                    val success = when (licenseType) {
                        "buy" -> cartelManager.shopConfig.setLicensePrice(price)
                        "renew" -> cartelManager.shopConfig.setLicenseRenewalPrice(price)
                        else -> {
                            send(sender, "&cНеизвестный тип лицензии: &f$licenseType")
                            send(sender, "&7Используйте: &fbuy&7 или &frenew")
                            return
                        }
                    }
                    
                    if (success) {
                        val typeName = if (licenseType == "buy") "покупки" else "продления"
                        send(sender, "&aЦена $typeName лицензии установлена на &f$price&a тенге")
                        send(sender, "&7Изменения сохранены в конфиг и применены немедленно")
                    } else {
                        send(sender, "&cОшибка при установке цены. Проверьте логи сервера.")
                    }
                } else {
                    // Получение цены
                    val price = when (licenseType) {
                        "buy" -> cartelManager.shopConfig.getLicensePrice()
                        "renew" -> cartelManager.shopConfig.getLicenseRenewalPrice()
                        else -> {
                            send(sender, "&cНеизвестный тип лицензии: &f$licenseType")
                            send(sender, "&7Используйте: &fbuy&7 или &frenew")
                            return
                        }
                    }
                    
                    val typeName = if (licenseType == "buy") "покупки" else "продления"
                    send(sender, "&7Цена $typeName лицензии: &a$price&7 тенге")
                }
            }
            "set" -> {
                if (args.size < 4) {
                    send(sender, "&cИспользование: &f/md cartel shopprice set <категория> <itemId> <цена>")
                    send(sender, "&7Пример: &f/md cartel shopprice set workbench drug_cauldron 15000")
                    return
                }
                
                val category = args[1].lowercase(Locale.ROOT)
                val itemId = args[2]
                val price = args[3].toIntOrNull()
                
                if (price == null || price < 0) {
                    send(sender, "&cЦена должна быть положительным числом")
                    return
                }
                
                val success = when (category) {
                    "workbench" -> cartelManager.shopConfig.setWorkbenchPrice(itemId, price)
                    "ingredients" -> cartelManager.shopConfig.setIngredientPrice(itemId, price)
                    "seeds" -> cartelManager.shopConfig.setSeedPrice(itemId, price)
                    else -> {
                        send(sender, "&cНеизвестная категория: &f$category")
                        send(sender, "&7Доступные категории: &fworkbench&7, &fingredients&7, &fseeds")
                        return
                    }
                }
                
                if (success) {
                    send(sender, "&aЦена для &f$itemId&a в категории &f$category&a установлена на &f$price&a тенге")
                    send(sender, "&7Изменения сохранены в конфиг и применены немедленно")
                } else {
                    send(sender, "&cОшибка при установке цены. Проверьте логи сервера.")
                }
            }
            "get" -> {
                if (args.size < 3) {
                    send(sender, "&cИспользование: &f/md cartel shopprice get <категория> <itemId>")
                    send(sender, "&7Пример: &f/md cartel shopprice get workbench drug_cauldron")
                    return
                }
                
                val category = args[1].lowercase(Locale.ROOT)
                val itemId = args[2]
                
                val price = when (category) {
                    "workbench" -> cartelManager.shopConfig.getWorkbenchPrice(itemId)
                    "ingredients" -> cartelManager.shopConfig.getIngredientPrice(itemId)
                    "seeds" -> cartelManager.shopConfig.getSeedPrice(itemId)
                    else -> {
                        send(sender, "&cНеизвестная категория: &f$category")
                        send(sender, "&7Доступные категории: &fworkbench&7, &fingredients&7, &fseeds")
                        return
                    }
                }
                
                send(sender, "&7Цена для &f$itemId&7 в категории &f$category&7: &a$price&7 тенге")
            }
            "list" -> {
                val category = args.getOrNull(1)?.lowercase(Locale.ROOT)
                
                if (category == null) {
                    // Показываем все категории
                    send(sender, "&6=== Все цены магазина картеля ===")
                    
                    val workbenchPrices = cartelManager.shopConfig.getAllWorkbenchPrices()
                    send(sender, "&e--- Механизмы (workbench) ---")
                    if (workbenchPrices.isEmpty()) {
                        send(sender, "&7Нет предметов")
                    } else {
                        workbenchPrices.forEach { (itemId, price) ->
                            send(sender, "&7  $itemId: &a$price&7 тенге")
                        }
                    }
                    
                    val ingredientsPrices = cartelManager.shopConfig.getAllIngredientPrices()
                    send(sender, "&e--- Ингредиенты (ingredients) ---")
                    if (ingredientsPrices.isEmpty()) {
                        send(sender, "&7Нет предметов")
                    } else {
                        ingredientsPrices.forEach { (itemId, price) ->
                            send(sender, "&7  $itemId: &a$price&7 тенге")
                        }
                    }
                    
                    val seedsPrices = cartelManager.shopConfig.getAllSeedPrices()
                    send(sender, "&e--- Семена (seeds) ---")
                    if (seedsPrices.isEmpty()) {
                        send(sender, "&7Нет предметов")
                    } else {
                        seedsPrices.forEach { (itemId, price) ->
                            send(sender, "&7  $itemId: &a$price&7 тенге")
                        }
                    }
                } else {
                    // Показываем конкретную категорию
                    val prices = when (category) {
                        "workbench" -> {
                            send(sender, "&e--- Механизмы (workbench) ---")
                            cartelManager.shopConfig.getAllWorkbenchPrices()
                        }
                        "ingredients" -> {
                            send(sender, "&e--- Ингредиенты (ingredients) ---")
                            cartelManager.shopConfig.getAllIngredientPrices()
                        }
                        "seeds" -> {
                            send(sender, "&e--- Семена (seeds) ---")
                            cartelManager.shopConfig.getAllSeedPrices()
                        }
                        else -> {
                            send(sender, "&cНеизвестная категория: &f$category")
                            send(sender, "&7Доступные категории: &fworkbench&7, &fingredients&7, &fseeds")
                            return
                        }
                    }
                    
                    if (prices.isEmpty()) {
                        send(sender, "&7Нет предметов")
                    } else {
                        prices.forEach { (itemId, price) ->
                            send(sender, "&7  $itemId: &a$price&7 тенге")
                        }
                    }
                }
            }
            else -> {
                send(sender, "&cНеизвестное действие: &f$action")
                send(sender, "&7Используйте: &fset&7, &fget&7, &flist")
            }
        }
    }

    private fun cmdGrower(sender: CommandSender, args: List<String>) {
        if (!isAdmin(sender)) {
            send(sender, "&cНет прав.")
            return
        }
        
        if (args.isEmpty()) {
            send(sender, "&6=== Команды для ранга гровера ===")
            send(sender, "&b/md grower rank <игрок> <уровень> &7- Установить ранг гровера")
            send(sender, "&7  Уровни: &f0&7 (Дилетант), &f1&7 (Ученик), &f2&7 (Гровер), &f3&7 (Культиватор)")
            return
        }
        
        when (args[0].lowercase(Locale.ROOT)) {
            "rank" -> {
                if (args.size < 3) {
                    send(sender, "&cИспользование: &f/md grower rank <игрок> <уровень>")
                    send(sender, "&7Пример: &f/md grower rank Player 3")
                    send(sender, "&7Уровень должен быть от 0 до 3")
                    send(sender, "&7(0 = Дилетант, 1 = Ученик, 2 = Гровер, 3 = Культиватор)")
                    return
                }
                
                val targetName = args[1]
                val level = args[2].toIntOrNull()
                
                if (level == null || level < 0 || level > 3) {
                    send(sender, "&cУровень должен быть от 0 до 3")
                    return
                }
                
                val target = Bukkit.getOfflinePlayer(targetName)
                val cartelManager = plugin.cartel
                if (cartelManager == null) {
                    send(sender, "&cСистема картеля не инициализирована.")
                    return
                }
                
                val growerRankManager = me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRankManager(plugin, cartelManager)
                val rank = me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRank.fromLevel(level)
                growerRankManager.setGrowerRank(target.uniqueId, rank)
                send(sender, "&aРанг гровера игрока &f${target.name}&a установлен на &f${rank.displayName}&a (Уровень ${rank.level}).")
            }
            else -> {
                send(sender, "&cНеизвестная подкоманда. Используйте: &frank")
            }
        }
    }
    
    private fun cmdBud(sender: CommandSender, args: List<String>) {
        if (!isAdmin(sender)) {
            send(sender, "&cНет прав.")
            return
        }
        
        if (args.isEmpty()) {
            send(sender, "&6=== Команды для выдачи культур ===")
            send(sender, "&b/md bud give <игрок> <тип> <качество> [сорт/параметры] [количество] &7- Выдать культуру")
            send(sender, "&7  Типы: &fmarijuana&7 (шишки), &fhashish&7 (гашиш), &fpoppy&7 (мак), &fcoca&7 (кока)")
            send(sender, "&7  Качества: &flq&7, &fmq&7, &fhq&7, &flegendary")
            send(sender, "&7  Виды гашиша: &fmanul_ferruginea&7, &fpakistan")
            send(sender, "&7  Сорта марихуаны: &fafganka&7, &fogkush&7, &fak47&7, &fwhitewidow&7, &fpurple_rider&7, &fsilver_haze")
            return
        }
        
        when (args[0].lowercase(Locale.ROOT)) {
            "give" -> {
                if (args.size < 4) {
                    send(sender, "&cИспользование: &f/md bud give <игрок> <тип> <качество> [сорт/параметры] [количество]")
                    send(sender, "&7Примеры:")
                    send(sender, "&7  /md bud give Player marijuana hq ogkush 5 &7- шишки марихуаны")
                    send(sender, "&7  /md bud give Player hashish legendary pakistan 2 &7- гашиш")
                    send(sender, "&7  /md bud give Player poppy hq 10 &7- мак")
                    send(sender, "&7  /md bud give Player coca hq 10 &7- кока")
                    return
                }
                
                val targetName = args[1]
                val target = Bukkit.getPlayer(targetName)
                if (target == null) {
                    send(sender, "&cИгрок &f$targetName&c не найден или не онлайн.")
                    return
                }
                
                val cropType = args[2].lowercase(Locale.ROOT)
                val qualityStr = args.getOrNull(3)?.lowercase(Locale.ROOT)
                
                if (qualityStr == null) {
                    send(sender, "&cНе указано качество.")
                    return
                }
                
                val quality = when (qualityStr) {
                    "lq" -> me.manulcraft.manuldrugs.v2.crops.Quality.LQ
                    "mq" -> me.manulcraft.manuldrugs.v2.crops.Quality.MQ
                    "hq" -> me.manulcraft.manuldrugs.v2.crops.Quality.HQ
                    "legendary" -> me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY
                    else -> {
                        send(sender, "&cНеверное качество. Используйте: lq, mq, hq, legendary")
                        return
                    }
                }
                
                val cropItemFactory = plugin.cropItemFactory
                val items = plugin.items
                val cropConfigs = plugin.cropConfigs
                
                if (cropItemFactory == null) {
                    send(sender, "&cОшибка: CropItemFactory не инициализирован.")
                    plugin.logger.warning("CropItemFactory is null when trying to give crop")
                    return
                }
                
                var cropItem: ItemStack? = null
                var itemName = ""
                var strain: String? = null
                var amount = args.getOrNull(4)?.toIntOrNull() ?: 1
                
                when (cropType) {
                    "marijuana", "bud" -> {
                        strain = args.getOrNull(4) ?: "afganka"
                        amount = args.getOrNull(5)?.toIntOrNull() ?: 1
                        
                        // Используем ID сорта напрямую (например, "afganka", "ogkush")
                        // Предмет будет создан через CropItemFactory с указанием качества
                        val itemId = strain.lowercase(Locale.ROOT)
                        
                        itemName = "шишек марихуаны"
                        
                        // Пытаемся создать предмет через CropItemFactory
                        var baseItem = cropItemFactory.createRegistryItem(itemId, quality, amount, true)
                        
                        // Если не получилось, пробуем через items.build
                        if (baseItem == null) {
                            plugin.logger.warning("CropItemFactory.createRegistryItem failed for $itemId, trying items.build")
                            baseItem = items?.build(itemId, amount)
                        }
                        
                        // Если все еще null, создаем предмет вручную через Material.WHEAT
                        if (baseItem == null) {
                            plugin.logger.warning("items.build failed for $itemId, creating manually with Material.WHEAT")
                            baseItem = org.bukkit.inventory.ItemStack(org.bukkit.Material.WHEAT, amount)
                            val meta = baseItem.itemMeta
                            if (meta != null) {
                                // Добавляем ID предмета в PDC для идентификации (используем тот же ключ, что и ItemRegistry)
                                val itemIdKey = org.bukkit.NamespacedKey(plugin, "md_item")
                                meta.persistentDataContainer.set(itemIdKey, org.bukkit.persistence.PersistentDataType.STRING, itemId)
                                
                                // Получаем базовый CustomModelData из конфига или используем значение по умолчанию
                                val baseModelData = plugin.config.getInt("marijuana.bud.customModelData.base", 4000)
                                val modelData = baseModelData + quality.ordinal
                                meta.setCustomModelData(modelData)
                                
                                // Используем fallback название (предмет должен создаваться через items.build из items.yml)
                                val strainDisplayName = getStrainFallbackName(strain)
                                meta.setDisplayName("${org.bukkit.ChatColor.GREEN}Шишка марихуаны $strainDisplayName")
                                
                                // Добавляем Lore
                                val lore = mutableListOf<String>()
                                lore.add("${org.bukkit.ChatColor.GRAY}Качество: ${getQualityDisplayNameForLore(quality)}")
                                // Описание будет взято из items.yml, если предмет создан через items.build
                                // Здесь оставляем только качество для fallback случая
                                meta.lore = lore
                                
                                baseItem.itemMeta = meta
                            }
                        }
                        
                        if (baseItem == null) {
                            send(sender, "&cКритическая ошибка: не удалось создать предмет.")
                            return
                        }
                        
                        // Добавляем качество в PDC и обновляем Lore с цветом
                        val meta = baseItem.itemMeta
                        if (meta != null) {
                            val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
                            meta.persistentDataContainer.set(qualityKey, org.bukkit.persistence.PersistentDataType.STRING, quality.name)
                            
                            // Добавляем сорт в PDC
                            val strainKey = org.bukkit.NamespacedKey(plugin, "marijuana_strain")
                            meta.persistentDataContainer.set(strainKey, org.bukkit.persistence.PersistentDataType.STRING, strain)
                            
                            // Устанавливаем название "шишка марихуаны [СОРТ]"
                            val strainDisplayName = getStrainFallbackName(strain)
                            meta.setDisplayName("${org.bukkit.ChatColor.GREEN}Шишка марихуаны $strainDisplayName")
                            
                            // Обновляем Lore с цветным качеством
                            val existingLore = meta.lore ?: mutableListOf()
                            val qualityLore = "${org.bukkit.ChatColor.GRAY}Качество: ${getQualityDisplayNameForLore(quality)}"
                            // Ищем и заменяем строку с качеством или добавляем в начало
                            val qualityIndex = existingLore.indexOfFirst { it.contains("Качество:") }
                            if (qualityIndex >= 0) {
                                existingLore[qualityIndex] = qualityLore
                            } else {
                                existingLore.add(0, qualityLore)
                            }
                            meta.lore = existingLore
                            
                            baseItem.itemMeta = meta
                        }
                        
                        cropItem = baseItem
                    }
                    "poppy" -> {
                        amount = args.getOrNull(4)?.toIntOrNull() ?: 1
                        itemName = "мака"
                        val config = cropConfigs?.get("poppy")
                        if (config != null) {
                            val createdItem = cropItemFactory.createCropItem(config, true, quality)
                            if (createdItem != null) {
                                createdItem.amount = amount
                                cropItem = createdItem
                            }
                        } else {
                            // Fallback: пробуем найти через items
                            val itemId = when (quality) {
                                me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> "poppy_lq"
                                me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> "poppy_mq"
                                me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> "poppy_hq"
                                me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> "poppy_legendary"
                            }
                            cropItem = cropItemFactory.createRegistryItem(itemId, quality, amount, true)
                                ?: items?.build(itemId, amount)
                        }
                        
                        // Добавляем качество в Lore для мака
                        if (cropItem != null) {
                            val meta = cropItem.itemMeta
                            if (meta != null) {
                                val existingLore = meta.lore ?: mutableListOf()
                                val qualityLore = "${org.bukkit.ChatColor.GRAY}Качество: ${getQualityDisplayNameForLore(quality)}"
                                // Добавляем в начало, если там еще нет качества
                                if (!existingLore.any { it.contains("Качество:") }) {
                                    existingLore.add(0, qualityLore)
                                } else {
                                    // Заменяем существующую строку с качеством
                                    val index = existingLore.indexOfFirst { it.contains("Качество:") }
                                    if (index >= 0) {
                                        existingLore[index] = qualityLore
                                    } else {
                                        existingLore.add(0, qualityLore)
                                    }
                                }
                                meta.lore = existingLore
                                cropItem.itemMeta = meta
                            }
                        }
                    }
                    "coca" -> {
                        amount = args.getOrNull(4)?.toIntOrNull() ?: 1
                        itemName = "коки"
                        val config = cropConfigs?.get("coca")
                        if (config != null) {
                            val createdItem = cropItemFactory.createCropItem(config, true, quality)
                            if (createdItem != null) {
                                createdItem.amount = amount
                                cropItem = createdItem
                            }
                        } else {
                            // Fallback: пробуем найти через items
                            val itemId = when (quality) {
                                me.manulcraft.manuldrugs.v2.crops.Quality.LQ -> "coca_lq"
                                me.manulcraft.manuldrugs.v2.crops.Quality.MQ -> "coca_mq"
                                me.manulcraft.manuldrugs.v2.crops.Quality.HQ -> "coca_hq"
                                me.manulcraft.manuldrugs.v2.crops.Quality.LEGENDARY -> "coca_legendary"
                            }
                            cropItem = cropItemFactory.createRegistryItem(itemId, quality, amount, true)
                                ?: items?.build(itemId, amount)
                        }
                        
                        // Добавляем качество в Lore для коки
                        if (cropItem != null) {
                            val meta = cropItem.itemMeta
                            if (meta != null) {
                                val existingLore = meta.lore ?: mutableListOf()
                                val qualityLore = "${org.bukkit.ChatColor.GRAY}Качество: ${getQualityDisplayNameForLore(quality)}"
                                // Добавляем в начало, если там еще нет качества
                                if (!existingLore.any { it.contains("Качество:") }) {
                                    existingLore.add(0, qualityLore)
                                } else {
                                    // Заменяем существующую строку с качеством
                                    val index = existingLore.indexOfFirst { it.contains("Качество:") }
                                    if (index >= 0) {
                                        existingLore[index] = qualityLore
                                    } else {
                                        existingLore.add(0, qualityLore)
                                    }
                                }
                                meta.lore = existingLore
                                cropItem.itemMeta = meta
                            }
                        }
                    }
                    "hashish", "hasish", "hash" -> {
                        // /md bud give <player> hashish <quality> [variant] [amount]
                        // variant = manul_ferruginea / pakistan (можно и полные itemId)
                        val paramAfterQuality = args.getOrNull(4)
                        val paramSecond = args.getOrNull(5)
                        
                        val parsedAmountFirst = paramAfterQuality?.toIntOrNull()
                        val parsedAmountSecond = paramSecond?.toIntOrNull()
                        
                        val variant = if (parsedAmountFirst != null) {
                            // указали сразу количество, без варианта
                            "manul_ferruginea"
                        } else {
                            paramAfterQuality?.lowercase(Locale.ROOT) ?: "manul_ferruginea"
                        }
                        
                        amount = parsedAmountFirst ?: parsedAmountSecond ?: 1
                        itemName = "гашиша"
                        
                        val (hashishId, variantDisplay) = when (variant) {
                            "hashish_manul_ferruginea", "manul_ferruginea", "manul", "ferruginea" -> "hashish_manul_ferruginea" to "Manul Ferruginea"
                            "hashish_pakistan", "pakistan", "pak" -> "hashish_pakistan" to "PAKISTAN"
                            else -> {
                                send(sender, "&cНеверный вид гашиша. Используйте manul_ferruginea или pakistan")
                                return
                            }
                        }
                        
                        var baseItem = cropItemFactory.createRegistryItem(hashishId, quality, amount, true)
                            ?: items?.build(hashishId, amount)
                        
                        if (baseItem == null) {
                            send(sender, "&cКритическая ошибка: не удалось создать гашиш ($hashishId).")
                            return
                        }
                        
                        val meta = baseItem.itemMeta
                        if (meta != null) {
                            val qualityKey = org.bukkit.NamespacedKey(plugin, "quality")
                            meta.persistentDataContainer.set(qualityKey, org.bukkit.persistence.PersistentDataType.STRING, quality.name)
                            
                            val existingLore = meta.lore ?: mutableListOf()
                            val qualityLore = "${org.bukkit.ChatColor.GRAY}Качество: ${getQualityDisplayNameForLore(quality)}"
                            val qualityIndex = existingLore.indexOfFirst { it.contains("Качество:") }
                            if (qualityIndex >= 0) {
                                existingLore[qualityIndex] = qualityLore
                            } else {
                                existingLore.add(0, qualityLore)
                            }
                            
                            meta.lore = existingLore
                            baseItem.itemMeta = meta
                        }
                        
                        cropItem = baseItem
                        strain = variantDisplay
                    }
                    else -> {
                        send(sender, "&cНеверный тип культуры. Используйте: &fmarijuana&c, &fhashish&c, &fpoppy&c или &fcoca")
                        return
                    }
                }
                
                if (amount < 1 || amount > 64) {
                    send(sender, "&cКоличество должно быть от 1 до 64")
                    return
                }
                
                if (cropItem == null) {
                    send(sender, "&cОшибка при создании предмета. Проверьте конфигурацию.")
                    plugin.logger.severe("Failed to create crop item: type=$cropType, quality=${quality.name}, amount=$amount")
                    plugin.logger.severe("CropItemFactory: ${if (cropItemFactory != null) "initialized" else "null"}")
                    plugin.logger.severe("Items: ${if (items != null) "initialized" else "null"}")
                    plugin.logger.severe("CropConfigs: ${if (cropConfigs != null) "initialized, keys: ${cropConfigs.keys}" else "null"}")
                    return
                }
                
                // Добавляем предмет в инвентарь
                val remainingItems = target.inventory.addItem(cropItem)
                if (remainingItems.isNotEmpty()) {
                    // Если инвентарь полон, выкидываем предметы на землю
                    for ((_, item) in remainingItems) {
                        target.world.dropItemNaturally(target.location, item)
                    }
                    val strainText = if (strain != null) " сорта $strain" else ""
                    send(sender, "&aВыдано &f$amount&a $itemName качества ${getQualityDisplayName(quality)}$strainText&a игроку &f${target.name}&a. (Инвентарь был полон, часть предметов выброшена на землю)")
                    send(target, "&aВам выдано &f$amount&a $itemName качества ${getQualityDisplayName(quality)}$strainText&a. (Инвентарь был полон, часть предметов выброшена на землю)")
                } else {
                    val strainText = if (strain != null) " сорта $strain" else ""
                    send(sender, "&aВыдано &f$amount&a $itemName качества ${getQualityDisplayName(quality)}$strainText&a игроку &f${target.name}&a.")
                    send(target, "&aВам выдано &f$amount&a $itemName качества ${getQualityDisplayName(quality)}$strainText&a.")
                }
            }
            else -> {
                send(sender, "&cНеизвестная подкоманда. Используйте: &fgive")
            }
        }
    }

    private fun cmdRecipes(sender: CommandSender, args: List<String>) {
        if (!isAdmin(sender)) {
            send(sender, "&cНет прав.")
            return
        }
        val mgr = plugin.customDrugNamingManager
        if (mgr == null) {
            send(sender, "&cCustomDrugNamingManager не инициализирован.")
            return
        }

        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
        fun fmtTs(ms: Long?): String =
            if (ms == null || ms <= 0L) "&7?"
            else "&f${fmt.format(Instant.ofEpochMilli(ms))}"

        fun parseQuality(tok: String?): Quality? {
            val t = tok?.lowercase(Locale.ROOT) ?: return null
            return when (t) {
                "lq", "low" -> Quality.LQ
                "mq", "med", "medium" -> Quality.MQ
                "hq", "high" -> Quality.HQ
                "legendary", "leg" -> Quality.LEGENDARY
                else -> null
            }
        }

        fun buildRecipeKey(baseId: String, quality: Quality, components: List<String>): String {
            val comps = components.map { it.lowercase(Locale.ROOT) }
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != "-" }
                .distinct()
                .sorted()
                .joinToString("+")
            return "${baseId.lowercase(Locale.ROOT)}|${quality.name}|$comps"
        }

        fun recipeHelp() {
            send(sender, "&6=== &f/md recipes &6(админ) ===")
            send(sender, "&b/md recipes list &8[page] [filter]")
            send(sender, "&b/md recipes info <recipeKey>")
            send(sender, "&b/md recipes search <query>")
            send(sender, "&b/md recipes rename <recipeKey> <newName...>")
            send(sender, "&b/md recipes delete <recipeKey> confirm")
            send(sender, "&b/md recipes setauthor <recipeKey> <playerName>")
            send(sender, "&b/md recipes missing &8[page]")
            send(sender, "&b/md recipes expected list")
            send(sender, "&b/md recipes expected add <recipeKey> &8| <baseId> <quality> <comp1,comp2...|->")
            send(sender, "&b/md recipes expected remove <recipeKey> &8| <baseId> <quality> <comp1,comp2...|->")
        }

        val sub = args.getOrNull(0)?.lowercase(Locale.ROOT) ?: "help"
        when (sub) {
            "help", "h", "?" -> recipeHelp()

            "list" -> {
                val page = args.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                val filter = args.drop(2).joinToString(" ").trim().lowercase(Locale.ROOT)
                var all = mgr.listRecipes()
                if (filter.isNotBlank()) {
                    all = all.filter { e ->
                        e.key.lowercase(Locale.ROOT).contains(filter) ||
                            e.name.lowercase(Locale.ROOT).contains(filter) ||
                            (e.authorName?.lowercase(Locale.ROOT)?.contains(filter) == true)
                    }
                }
                val perPage = 10
                val totalPages = ((all.size + perPage - 1) / perPage).coerceAtLeast(1)
                val p = page.coerceAtMost(totalPages)
                val slice = all.drop((p - 1) * perPage).take(perPage)

                send(sender, "&6=== Рецепты (${all.size}) стр. $p/$totalPages ===")
                if (slice.isEmpty()) {
                    send(sender, "&7(пусто)")
                    return
                }
                for (e in slice) {
                    val author = e.authorName ?: "?"
                    val created = fmtTs(e.createdAt)
                    send(sender, "&7- &f${e.key} &8| &e${e.name} &8| &7Автор: &f$author &8| &7Создано: $created")
                }
            }

            "info" -> {
                val key = args.getOrNull(1)
                if (key.isNullOrBlank()) {
                    send(sender, "&cИспользуйте: &f/md recipes info <recipeKey>")
                    return
                }
                val e = mgr.getRecipeEntry(key)
                if (e == null) {
                    send(sender, "&cРецепт не найден: &f$key")
                    return
                }
                send(sender, "&6=== Recipe ===")
                send(sender, "&7Key: &f${e.key}")
                send(sender, "&7Name: &e${e.name}")
                send(sender, "&7Author: &f${e.authorName ?: "?"} &8(${e.authorUuid ?: "?"})")
                send(sender, "&7Created: ${fmtTs(e.createdAt)}")
                send(sender, "&7Updated: ${fmtTs(e.updatedAt)} &8by &f${e.updatedByName ?: "?"} &8(${e.updatedByUuid ?: "?"})")
            }

            "search" -> {
                val q = args.drop(1).joinToString(" ").trim().lowercase(Locale.ROOT)
                if (q.isBlank()) {
                    send(sender, "&cИспользуйте: &f/md recipes search <query>")
                    return
                }
                val found = mgr.listRecipes().filter { e ->
                    e.key.lowercase(Locale.ROOT).contains(q) ||
                        e.name.lowercase(Locale.ROOT).contains(q) ||
                        (e.authorName?.lowercase(Locale.ROOT)?.contains(q) == true)
                }.take(50)
                send(sender, "&6=== Найдено: ${found.size} ===")
                for (e in found) {
                    send(sender, "&7- &f${e.key} &8| &e${e.name} &8| &7Автор: &f${e.authorName ?: "?"}")
                }
            }

            "rename" -> {
                val key = args.getOrNull(1)
                val newName = args.drop(2).joinToString(" ").trim()
                if (key.isNullOrBlank() || newName.isBlank()) {
                    send(sender, "&cИспользуйте: &f/md recipes rename <recipeKey> <newName...>")
                    return
                }
                val ok = mgr.renameRecipe(key, newName, sender as? Player)
                if (!ok) {
                    send(sender, "&cНе удалось переименовать. Проверьте key и имя (3-32, буквы/цифры/пробел/._-)")
                    return
                }
                send(sender, "&aГотово. Рецепт &f$key&a переименован в &e$newName&a.")
            }

            "setauthor" -> {
                val key = args.getOrNull(1)
                val authorName = args.getOrNull(2)
                if (key.isNullOrBlank() || authorName.isNullOrBlank()) {
                    send(sender, "&cИспользуйте: &f/md recipes setauthor <recipeKey> <playerName>")
                    return
                }
                val offline = Bukkit.getOfflinePlayer(authorName)
                val uuid = offline.uniqueId?.toString()
                val ok = mgr.setRecipeAuthor(key, offline.name ?: authorName, uuid, sender as? Player)
                if (!ok) {
                    send(sender, "&cРецепт не найден: &f$key")
                    return
                }
                send(sender, "&aГотово. Автор рецепта &f$key&a установлен: &f${offline.name ?: authorName}&a.")
            }

            "delete", "del", "remove" -> {
                val key = args.getOrNull(1)
                val confirm = args.getOrNull(2)?.equals("confirm", ignoreCase = true) == true
                if (key.isNullOrBlank()) {
                    send(sender, "&cИспользуйте: &f/md recipes delete <recipeKey> confirm")
                    return
                }
                if (!confirm) {
                    send(sender, "&cПодтвердите удаление: &f/md recipes delete $key confirm")
                    return
                }
                val ok = mgr.deleteRecipe(key)
                if (!ok) {
                    send(sender, "&cРецепт не найден: &f$key")
                    return
                }
                send(sender, "&aУдалено: &f$key")
            }

            "missing" -> {
                val page = args.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                val all = mgr.listMissingExpectedKeys()
                val perPage = 12
                val totalPages = ((all.size + perPage - 1) / perPage).coerceAtLeast(1)
                val p = page.coerceAtMost(totalPages)
                val slice = all.drop((p - 1) * perPage).take(perPage)
                send(sender, "&6=== Missing recipes (${all.size}) стр. $p/$totalPages ===")
                if (slice.isEmpty()) {
                    send(sender, "&7(пусто)")
                    return
                }
                for (k in slice) {
                    send(sender, "&7- &f$k")
                }
            }

            "expected" -> {
                val sub2 = args.getOrNull(1)?.lowercase(Locale.ROOT) ?: "list"
                when (sub2) {
                    "list" -> {
                        val list = mgr.listExpectedRecipeKeys()
                        send(sender, "&6=== Expected recipes (${list.size}) ===")
                        if (list.isEmpty()) {
                            send(sender, "&7(пусто)")
                            return
                        }
                        for (k in list.take(100)) {
                            send(sender, "&7- &f$k")
                        }
                        if (list.size > 100) send(sender, "&7... и ещё ${list.size - 100}")
                    }
                    "add" -> {
                        val raw = args.getOrNull(2)
                        if (raw.isNullOrBlank()) {
                            send(sender, "&cИспользуйте: &f/md recipes expected add <recipeKey> &8| <baseId> <quality> <comp1,comp2...|->")
                            return
                        }
                        val key = if (raw.contains("|")) {
                            raw
                        } else {
                            val baseId = raw
                            val q = parseQuality(args.getOrNull(3))
                            if (q == null) {
                                send(sender, "&cКачество: lq/mq/hq/legendary")
                                return
                            }
                            val compsRaw = args.drop(4).joinToString(" ").trim()
                            val comps = if (compsRaw.isBlank() || compsRaw == "-") emptyList()
                            else compsRaw.split(",", "+", " ").map { it.trim() }.filter { it.isNotEmpty() }
                            buildRecipeKey(baseId, q, comps)
                        }
                        mgr.setExpectedRecipeKey(key)
                        send(sender, "&aДобавлено в expected: &f$key")
                    }
                    "remove", "del", "delete" -> {
                        val raw = args.getOrNull(2)
                        if (raw.isNullOrBlank()) {
                            send(sender, "&cИспользуйте: &f/md recipes expected remove <recipeKey> &8| <baseId> <quality> <comp1,comp2...|->")
                            return
                        }
                        val key = if (raw.contains("|")) {
                            raw
                        } else {
                            val baseId = raw
                            val q = parseQuality(args.getOrNull(3))
                            if (q == null) {
                                send(sender, "&cКачество: lq/mq/hq/legendary")
                                return
                            }
                            val compsRaw = args.drop(4).joinToString(" ").trim()
                            val comps = if (compsRaw.isBlank() || compsRaw == "-") emptyList()
                            else compsRaw.split(",", "+", " ").map { it.trim() }.filter { it.isNotEmpty() }
                            buildRecipeKey(baseId, q, comps)
                        }
                        val ok = mgr.removeExpectedRecipeKey(key)
                        if (!ok) {
                            send(sender, "&cНе найдено в expected: &f$key")
                            return
                        }
                        send(sender, "&aУдалено из expected: &f$key")
                    }
                    else -> recipeHelp()
                }
            }

            else -> recipeHelp()
        }
    }

    private fun cmdTelegram(sender: CommandSender, args: List<String>) {
        if (!isAdmin(sender)) {
            send(sender, "&cНет прав.")
            return
        }
        
        val sub = args.getOrNull(0)?.lowercase(Locale.ROOT) ?: "help"
        
        when (sub) {
            "test-warn" -> {
                plugin.logger.warning("Тестовое WARNING сообщение для проверки Telegram уведомлений")
                send(sender, "&aТестовое WARNING сообщение отправлено в лог. Проверьте Telegram!")
            }
            "test-error" -> {
                try {
                    throw RuntimeException("Тестовое ERROR сообщение для проверки Telegram уведомлений")
                } catch (e: Exception) {
                    plugin.logger.severe("Тестовое ERROR сообщение: ${e.message}")
                    plugin.logger.severe("Это исключение было вызвано специально для тестирования Telegram уведомлений")
                    e.printStackTrace()
                }
                send(sender, "&aТестовое ERROR сообщение отправлено в лог. Проверьте Telegram!")
            }
            "test-exception" -> {
                try {
                    val x: Int? = null
                    @Suppress("UNUSED_VARIABLE")
                    val y = x!! + 1 // Вызовет NullPointerException
                } catch (e: Exception) {
                    plugin.logger.severe("Тестовое исключение для проверки Telegram: ${e.javaClass.simpleName}")
                    plugin.logger.severe("Сообщение: ${e.message}")
                    e.printStackTrace()
                }
                send(sender, "&aТестовое исключение отправлено в лог. Проверьте Telegram!")
            }
            else -> {
                send(sender, "&6=== Команды для тестирования Telegram ===")
                send(sender, "&b/md telegram test-warn &7- Отправить тестовое WARNING")
                send(sender, "&b/md telegram test-error &7- Отправить тестовое ERROR")
                send(sender, "&b/md telegram test-exception &7- Отправить тестовое исключение")
            }
        }
    }

    private fun cmdSetQuality(sender: CommandSender, args: List<String>) {
        if (!isAdmin(sender)) { send(sender, "&cНет прав."); return }
        if (sender !is Player) { send(sender, "&cКоманда доступна только игрокам."); return }
        
        val qualityStr = args.getOrNull(0)?.uppercase(Locale.getDefault()) ?: run {
            send(sender, "&cИспользование: /md setquality <LQ|MQ|HQ|LEGENDARY>")
            send(sender, "&7Установить качество на предмет в руке")
            return
        }
        
        val quality = try {
            Quality.valueOf(qualityStr)
        } catch (e: IllegalArgumentException) {
            send(sender, "&cНеверное качество. Доступные: LQ, MQ, HQ, LEGENDARY")
            return
        }
        
        val itemInHand = sender.inventory.itemInMainHand
        if (itemInHand.type == org.bukkit.Material.AIR) {
            send(sender, "&cВозьмите предмет в руку")
            return
        }
        
        val cropItemFactory = plugin.cropItemFactory ?: run {
            send(sender, "&cCropItemFactory не инициализирован")
            return
        }
        
        val result = cropItemFactory.setQuality(itemInHand, quality)
        if (result != null) {
            sender.inventory.setItemInMainHand(result)
            send(sender, "&aКачество установлено: ${getQualityDisplayName(quality)}")
        } else {
            send(sender, "&cНе удалось установить качество")
        }
    }
    
    private fun cmdSetPurity(sender: CommandSender, args: List<String>) {
        if (!isAdmin(sender)) { send(sender, "&cНет прав."); return }
        if (sender !is Player) { send(sender, "&cКоманда доступна только игрокам."); return }
        
        val purityStr = args.getOrNull(0) ?: run {
            send(sender, "&cИспользование: /md setpurity <0-100>")
            send(sender, "&7Установить чистоту (в процентах) на предмет в руке")
            return
        }
        
        val purity = purityStr.toDoubleOrNull() ?: run {
            send(sender, "&cНеверное значение чистоты. Укажите число от 0 до 100")
            return
        }
        
        if (purity < 0 || purity > 100) {
            send(sender, "&cЧистота должна быть от 0 до 100")
            return
        }
        
        val itemInHand = sender.inventory.itemInMainHand
        if (itemInHand.type == org.bukkit.Material.AIR) {
            send(sender, "&cВозьмите предмет в руку")
            return
        }
        
        val cropItemFactory = plugin.cropItemFactory ?: run {
            send(sender, "&cCropItemFactory не инициализирован")
            return
        }
        
        val result = cropItemFactory.setPurity(itemInHand, purity)
        if (result != null) {
            sender.inventory.setItemInMainHand(result)
            send(sender, "&aЧистота установлена: ${String.format("%.1f", purity)}%")
        } else {
            send(sender, "&cНе удалось установить чистоту")
        }
    }
    
    private fun cmdPipi(sender: CommandSender) {
        if (!sender.hasPermission("manuldrugs.pipi") && !isAdmin(sender)) { 
            send(sender, "&cНет прав.") 
            return 
        }
        if (sender !is Player) { 
            send(sender, "&cКоманда доступна только игрокам.") 
            return 
        }
        
        plugin.drugsV2.triggerPeeEffect(sender as Player)
        send(sender, "&aЭффект применен!")
    }
    
    private fun cmdDep(sender: CommandSender) {
        if (sender !is Player) {
            send(sender, "&cКоманда доступна только игрокам.")
            return
        }
        
        val p = sender as Player
        val st = plugin.drugsV2.loadState(p.uniqueId)
        val now = System.currentTimeMillis()
        val groupsWithDependency = st.groups.filter { it.value.dependency > 0 }
        
        if (groupsWithDependency.isEmpty()) {
            send(sender, "&7--- &f${p.name} &7---")
            send(sender, "&7У вас нет зависимостей")
            return
        }
        
        send(sender, "&7--- &fВаши зависимости &7---")
        
        for ((groupKey, gs) in groupsWithDependency.entries.sortedBy { (key, _) -> key.key }) {
            val groupCfg = plugin.drugsConfigV2.groups[groupKey]
            val groupName = groupCfg?.displayName ?: groupKey.key
            val dependency = gs.dependency
            
            // Рассчитываем время до распада одной полоски
            val timeUntilDecay = if (gs.nextDependencyDecayAt > 0) {
                val remaining = gs.nextDependencyDecayAt - now
                if (remaining > 0) {
                    val minutes = (remaining / 60_000L).toInt()
                    val seconds = ((remaining % 60_000L) / 1_000L).toInt()
                    if (minutes > 0) {
                        "&f$minutes мин $seconds сек"
                    } else if (seconds > 0) {
                        "&f$seconds сек"
                    } else {
                        "&aСейчас"
                    }
                } else {
                    "&aСейчас"
                }
            } else {
                "&aСейчас"
            }
            
            send(sender, "&8- &f$groupName&7: &cЗависимость $dependency/10&7, распад через: $timeUntilDecay")
        }
    }
    
    private fun cmdTol(sender: CommandSender) {
        if (sender !is Player) {
            send(sender, "&cКоманда доступна только игрокам.")
            return
        }
        
        val p = sender as Player
        val st = plugin.drugsV2.loadState(p.uniqueId)
        val now = System.currentTimeMillis()
        val groupsWithTolerance = st.groups.filter { it.value.tolerance > 0 }
        
        if (groupsWithTolerance.isEmpty()) {
            send(sender, "&7--- &f${p.name} &7---")
            send(sender, "&7У вас нет толерантности")
            return
        }
        
        send(sender, "&7--- &fВаша толерантность &7---")
        
        for ((groupKey, gs) in groupsWithTolerance.entries.sortedBy { (key, _) -> key.key }) {
            val groupCfg = plugin.drugsConfigV2.groups[groupKey]
            val groupName = groupCfg?.displayName ?: groupKey.key
            val tolerance = gs.tolerance
            
            // Рассчитываем время до распада одной полоски
            val timeUntilDecay = if (gs.nextToleranceDecayAt > 0) {
                val remaining = gs.nextToleranceDecayAt - now
                if (remaining > 0) {
                    val minutes = (remaining / 60_000L).toInt()
                    val seconds = ((remaining % 60_000L) / 1_000L).toInt()
                    if (minutes > 0) {
                        "&f$minutes мин $seconds сек"
                    } else if (seconds > 0) {
                        "&f$seconds сек"
                    } else {
                        "&aСейчас"
                    }
                } else {
                    "&aСейчас"
                }
            } else {
                "&aСейчас"
            }
            
            send(sender, "&8- &f$groupName&7: &eТолерантность $tolerance/10&7, распад через: $timeUntilDecay")
        }
    }

    private fun send(sender: CommandSender, msg: String) =
        sender.sendMessage(Color.cc(msg))
    
    /**
     * Парсит строку времени в миллисекунды.
     * Поддерживает форматы: "10s", "1m", "5m30s", "1h", "1h30m", "1h30m15s" и т.д.
     * @return миллисекунды или null если формат неверный
     */
    private fun parseTimeToMillis(timeStr: String): Long? {
        val trimmed = timeStr.trim().lowercase(Locale.ROOT)
        if (trimmed.isEmpty()) return null
        
        var totalMs = 0L
        var currentNum = StringBuilder()
        
        for (char in trimmed) {
            when {
                char.isDigit() -> currentNum.append(char)
                char == 's' -> {
                    val seconds = currentNum.toString().toLongOrNull() ?: return null
                    totalMs += seconds * 1_000L
                    currentNum.clear()
                }
                char == 'm' -> {
                    val minutes = currentNum.toString().toLongOrNull() ?: return null
                    totalMs += minutes * 60_000L
                    currentNum.clear()
                }
                char == 'h' -> {
                    val hours = currentNum.toString().toLongOrNull() ?: return null
                    totalMs += hours * 3_600_000L
                    currentNum.clear()
                }
                else -> return null // Неизвестный символ
            }
        }
        
        // Если остались цифры без единицы измерения, считаем как секунды
        if (currentNum.isNotEmpty()) {
            val seconds = currentNum.toString().toLongOrNull() ?: return null
            totalMs += seconds * 1_000L
        }
        
        return if (totalMs > 0) totalMs else null
    }
}


