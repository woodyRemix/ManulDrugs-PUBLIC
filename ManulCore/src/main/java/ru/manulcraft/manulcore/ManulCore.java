package ru.manulcraft.manulcore;

import org.bukkit.plugin.java.JavaPlugin;

public final class ManulCore extends JavaPlugin {
   private static ManulCore instance;

   public ManulCore() {
   }

   public void onEnable() {
      instance = this;
   }

   public void onDisable() {
   }

   public static ManulCore getInstance() {
      return instance;
   }
}
