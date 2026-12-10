package ru.manulcraft.manulcore.api;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.bukkit.entity.Player;

public class LanguageAPI {
   public LanguageAPI() {
   }

   public static String getClientLanguage(Player p) {
      try {
         Object ep = getMethod("getHandle", p.getClass()).invoke(p, (Object[])null);
         Field f = ep.getClass().getDeclaredField("locale");
         f.setAccessible(true);
         return (String)f.get(ep);
      } catch (NoSuchFieldException var3) {
         var3.printStackTrace();
         return "No Such Field Exception!";
      } catch (IllegalAccessException var4) {
         var4.printStackTrace();
         return "Illegal Access Exception";
      } catch (InvocationTargetException var5) {
         var5.printStackTrace();
         return "Invocation Target Exception";
      } catch (NullPointerException var6) {
         var6.printStackTrace();
         return "Null Pointer Exception";
      }
   }

   private static Method getMethod(String name, Class<?> clazz) {
      for (Method m : clazz.getDeclaredMethods()) {
         if (m.getName().equals(name)) {
            return m;
         }
      }

      return null;
   }
}
