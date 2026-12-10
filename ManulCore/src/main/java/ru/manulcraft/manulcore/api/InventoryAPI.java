package ru.manulcraft.manulcore.api;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public class InventoryAPI {
   public InventoryAPI() {
   }

   public static void safeClearItems(Player player, Material material, int amount) {
      for (ItemStack item : player.getInventory().getContents()) {
         if (item != null && item.getType() == material) {
            ItemMeta meta = item.getItemMeta();
            if (meta == null || !meta.hasDisplayName()) {
               int remove = Math.min(item.getAmount(), amount);
               item.setAmount(item.getAmount() - remove);
               if (remove >= amount) {
                  break;
               }
            }
         }
      }
   }
}
