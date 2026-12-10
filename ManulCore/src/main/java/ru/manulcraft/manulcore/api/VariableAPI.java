package ru.manulcraft.manulcore.api;

import java.util.HashMap;
import java.util.Map;

public class VariableAPI {
   private static Map<String, String> globalMap = new HashMap<>();

   public VariableAPI() {
   }

   public static void set(String key, String value) {
      if (contains(key)) {
         globalMap.replace(key, value);
      } else {
         globalMap.put(key, value);
      }
   }

   public static String get(String key) {
      return globalMap.get(key);
   }

   public static boolean contains(String key) {
      return globalMap.containsKey(key);
   }

   public static void remove(String key) {
      globalMap.remove(key);
   }

   public static boolean equals(String key, String value) {
      return !globalMap.containsKey(key) ? false : globalMap.get(key).equals(value);
   }

   public static void clear() {
      globalMap.clear();
   }
}
