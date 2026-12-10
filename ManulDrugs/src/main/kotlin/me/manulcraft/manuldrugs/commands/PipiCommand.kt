package me.manulcraft.manuldrugs.commands

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.util.Color
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.command.TabExecutor
import org.bukkit.entity.Player

class PipiCommand(private val plugin: ManulDrugsPlugin) : TabExecutor {
    
    override fun onCommand(sender: CommandSender, cmd: Command, label: String, args: Array<String>): Boolean {
        if (!sender.hasPermission("manuldrugs.pipi") && !sender.hasPermission("manuldrugs.admin")) {
            sender.sendMessage(Color.cc("&cНет прав."))
            return true
        }
        
        if (sender !is Player) {
            sender.sendMessage(Color.cc("&cКоманда доступна только игрокам."))
            return true
        }
        
        plugin.drugsV2.triggerPeeEffect(sender)
        sender.sendMessage(Color.cc("&aЭффект применен!"))
        return true
    }
    
    override fun onTabComplete(sender: CommandSender, cmd: Command, label: String, args: Array<String>): List<String> {
        return emptyList()
    }
}

