package me.manulcraft.manuldrugs.commands

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.command.TabExecutor
import org.bukkit.entity.Player

class CraftsCommand(private val plugin: ManulDrugsPlugin) : TabExecutor {
    override fun onCommand(sender: CommandSender, cmd: Command, label: String, args: Array<String>): Boolean {
        val p = sender as? Player ?: run {
            sender.sendMessage(Color.cc(plugin.msg("playerOnly")))
            return true
        }
        
        if (!p.hasPermission("manuldrugs.menu")) {
            sender.sendMessage(Color.cc("&cНет прав."))
            return true
        }
        
        // Открываем меню крафтов
        plugin.craftsMenuGui?.open(p) ?: run {
            p.sendMessage(Color.cc("&cМеню крафтов еще не загружено, попробуйте позже."))
        }
        return true
    }

    override fun onTabComplete(sender: CommandSender, cmd: Command, alias: String, args: Array<String>): MutableList<String> {
        return mutableListOf()
    }
}

