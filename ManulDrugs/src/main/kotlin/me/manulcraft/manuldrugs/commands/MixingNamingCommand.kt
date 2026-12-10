package me.manulcraft.manuldrugs.commands

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.command.TabExecutor
import org.bukkit.entity.Player

class MixingNamingCommand(private val plugin: ManulDrugsPlugin) : TabExecutor {
    override fun onCommand(sender: CommandSender, cmd: Command, label: String, args: Array<String>): Boolean {
        plugin.logger.info("MixingNamingCommand вызван: sender=${sender.name}, label=$label, args=${args.joinToString(", ")}")
        
        val p = sender as? Player ?: run {
            sender.sendMessage(Color.cc(plugin.msg("playerOnly")))
            return true
        }
        
        // Подкоманда naming для системы именования
        if (args.isNotEmpty() && args[0].equals("naming", ignoreCase = true)) {
            if (args.size >= 2) {
                val action = args[1].lowercase()
                plugin.logger.info("Вызывается handleCommand для игрока ${p.name} с действием: $action")
                plugin.customDrugNamingManager?.handleCommand(p, action) ?: run {
                    plugin.logger.warning("customDrugNamingManager равен null!")
                }
            } else {
                plugin.logger.info("Недостаточно аргументов: args.size=${args.size}")
            }
            return true
        }
        
        // Если нет подкоманды, показываем помощь
        sender.sendMessage(Color.cc("&7Использование: &e/mixingnaming naming <start|confirm|rename|cancel>"))
        return true
    }

    override fun onTabComplete(sender: CommandSender, cmd: Command, alias: String, args: Array<String>): MutableList<String> {
        if (args.size == 1) {
            return mutableListOf("naming")
        }
        if (args.size == 2 && args[0].equals("naming", ignoreCase = true)) {
            return mutableListOf("start", "confirm", "rename", "cancel")
        }
        return mutableListOf()
    }
}

