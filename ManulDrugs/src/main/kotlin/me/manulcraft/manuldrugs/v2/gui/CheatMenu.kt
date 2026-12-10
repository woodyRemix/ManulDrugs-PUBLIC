package me.manulcraft.manuldrugs.v2.gui

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.v2.crops.CropItemFactory
import me.manulcraft.manuldrugs.v2.crops.CropConfig
import me.manulcraft.manuldrugs.v2.crops.Quality
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.inventory.meta.SkullMeta
import java.lang.reflect.Method
import java.util.*

/**
 * Paged chest GUI for /md cheat with categories.
 */
class CheatMenu(
    private val plugin: ManulDrugsPlugin,
    private val player: Player,
    private val items: ItemRegistry,
    private val cropItemFactory: CropItemFactory,
    private val cropConfigs: Map<String, CropConfig>,
    private val isRussian: () -> Boolean
) : InventoryHolder {

    private enum class Category {
        SEEDS, CROPS, MACHINES, PRODUCTS, INTERMEDIATES, OTHER, GEAR
    }

    private var selected: Quality = Quality.MQ
    private var category: Category = Category.SEEDS
    private var page: Int = 0
    private var viewingCategories: Boolean = true
    private val inventory: Inventory

    companion object {
        private const val TEX_LQ = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvM2NjNDcwYWUyNjMxZWZkZmFmOTY3YjM2OTQxM2JjMjQ1MWNkN2EzOTQ2NWRhNzgzNmE2YzdhMTRlODc3In19fQ=="
        private const val TEX_MQ = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYWIyY2RmNDgxNzQ3ZjExOTkzNjQ3OTM3ZTljNDg5ZDhiZWJjYWY1ZjJkODg2ZmQ5OGMyMDMyODQ0ZDEifX19"
        private const val TEX_HQ = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZWJjMzdjOWIzN2Y0ZGYzNmU0ZTUwNDM1ZmQ0MWVjZDZhN2E3MTFkMTFiOTFhNmU1MDdkMjg1ZThlODViZCJ9fX0="
        private const val TEX_SEEDS = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvN2FhZGIzN2RkNTU2ZjllZWZiYjhlYTU0OTQzZTFmNjU3ZmFjNDU0MDllMzRjZDk5YzgxMGQ0ZGQ0NjFiYzYzMyJ9fX0="
        private const val TEX_CROPS = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZTVmZjkyMWQxYzJhZDVmOGE4YzI3NTZlMmRjMTRkNGJkMDg2OGQ1MDUzNTIwMjMxOGUwNGJkZjA5OGRiYmQ2YSJ9fX0="
        private const val TEX_MACHINES = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMzgzZGZjMjM2ZmJkZWZlZTM3YmY2YjZkMTYyYTk3ZDdiZmQ1NGQ5ZDQxM2JkOGQ5YmFkMzdhOTdhMWU0ZDcxMCJ9fX0="
        private const val TEX_PRODUCTS = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNDY2YTVmN2JjZDNjMWMyMjVhOTM2NmVlZTZkZmFiMWNjNjZhNmJmNzM2M2ZlZDA4NzUxMmU2ZWY0N2ExZCJ9fX0="
        private const val TEX_INTERMEDIATES = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvOWYzMGZmYmMwMTEwZWZhMzRlMDMwODYwZGExOGM4YTFkNmIyMjNkZTBmMDBkOWU0YzVkMGNmYTdlY2ZhZmE0OCJ9fX0="
        private const val TEX_OTHER = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvN2Q2MjhkYTk2NjY2ZjZjYTdlNjdiMTJjZjU1ODlhODgxZmE2ZWEzNTVmMTJhYmU2NTJmMmM2Mjc5NGExZGQ3In19fQ=="
        private const val TEX_GEAR = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZDFkMmI3ZGQ2NmZmZDg2YWQ0NzA5OTI3YjE3NWU4M2YxYTllMTBmYmM4NjRiMjM5MDQwMzcwOGYzOWQ4ZWZkOCJ9fX0="
        private const val TEX_ARROW_LEFT = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZGUxZGZjMTFhODM3MTExZDIyYjAwMWExNDQ2MWY5YTdmYzA5MzUyMmY4OGM1OGZhZWZkNmFkZWZmY2Q0ZTlhYiJ9fX0="
        private const val TEX_ARROW_RIGHT = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvN2M2OWQ0MTA3NmE4ZGVhNGYwNmQzZjFhOWFjNDdjYzk5Njk4OGI3NGEwOTEzYWIyYWMxYTc0Y2FmNzA4MTkxOCJ9fX0="
        private const val TEX_CLOSE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMjc1NDgzNjJhMjRjMGZhODQ1M2U0ZDkzZTY4YzU5NjlkZGJkZTU3YmY2NjY2YzAzMTljMWVkMWU4NGQ4OTA2NSJ9fX0="
        private const val TEX_BACK = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZTg4N2NjMzg4YzhkY2ZjZjFiYThhYTVjM2MxMDJkY2U5Y2Y3YjFiNjNlNzg2YjM0ZDRmMWMzNzk2ZDNlOWQ2MSJ9fX0="

        private const val SIZE = 54
        private const val SLOT_QUALITY = 0
        private const val SLOT_PREV = 48
        private const val SLOT_NEXT = 50
        private const val SLOT_CLOSE = 49
        private val CATEGORY_SLOTS = intArrayOf(10, 11, 12, 13, 14, 15, 16)
        private val ITEM_SLOTS = intArrayOf(
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
        )
    }

    init {
        inventory = Bukkit.createInventory(this, SIZE, "${ChatColor.DARK_RED}MDG Cheat")
        refresh()
    }

    override fun getInventory(): Inventory = inventory

    fun open() {
        player.openInventory(inventory)
    }

    private fun refresh() {
        inventory.clear()
        inventory.setItem(SLOT_QUALITY, qualityItem(selected))
        renderNav()
        renderCloseOrBack()
        if (viewingCategories) {
            renderCategories()
        } else {
            renderItems()
        }
        fillFiller()
    }

    private fun renderCategories() {
        val cats = Category.values()
        val textures = arrayOf(TEX_SEEDS, TEX_CROPS, TEX_MACHINES, TEX_PRODUCTS, TEX_INTERMEDIATES, TEX_OTHER, TEX_GEAR)
        val namesRu = arrayOf("Семена", "Культуры", "Механизмы", "Продукты", "Полуфабрикаты", "Прочее", "Снаряжение")
        val namesEn = arrayOf("Seeds", "Crops", "Machines", "Products", "Intermediates", "Other", "Gear")
        val ru = isRussian()
        for (i in cats.indices) {
            val head = headItem(textures[i], if (ru) namesRu[i] else namesEn[i])
            if (cats[i] == category) {
                addGlow(head, "${ChatColor.GOLD}${head.itemMeta?.displayName}")
            }
            inventory.setItem(CATEGORY_SLOTS[i], head)
        }
    }

    private fun renderItems() {
        val items = buildItemsForCategory()
        val perPage = ITEM_SLOTS.size
        val start = page * perPage
        val end = minOf(items.size, start + perPage)
        for ((idx, i) in (start until end).withIndex()) {
            if (idx < ITEM_SLOTS.size) {
                inventory.setItem(ITEM_SLOTS[idx], items[i])
            }
        }
    }

    private fun renderNav() {
        if (viewingCategories) {
            inventory.setItem(SLOT_PREV, filler())
            inventory.setItem(SLOT_NEXT, filler())
            return
        }
        val totalPages = maxOf(1, (buildItemsForCategory().size + ITEM_SLOTS.size - 1) / ITEM_SLOTS.size)
        if (totalPages <= 1) {
            inventory.setItem(SLOT_PREV, filler())
            inventory.setItem(SLOT_NEXT, filler())
            return
        }
        inventory.setItem(SLOT_PREV, navHead(false, page + 1, totalPages))
        inventory.setItem(SLOT_NEXT, navHead(true, page + 1, totalPages))
    }

    private fun renderCloseOrBack() {
        val ru = isRussian()
        if (viewingCategories) {
            inventory.setItem(SLOT_CLOSE, headItem(TEX_CLOSE, if (ru) "Закрыть" else "Close"))
        } else {
            inventory.setItem(SLOT_CLOSE, headItem(TEX_BACK, if (ru) "Назад" else "Back"))
        }
    }

    private fun qualityItem(q: Quality): ItemStack {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as? SkullMeta ?: return item
        val ru = isRussian()
        meta.setDisplayName("${colorFor(q)}${if (ru) "Качество" else "Quality"}")
        val lore = mutableListOf<String>()
        lore.add(formatOption(Quality.LQ))
        lore.add(formatOption(Quality.MQ))
        lore.add(formatOption(Quality.HQ))
        meta.lore = lore
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
        if (q == selected) {
            meta.addEnchant(Enchantment.UNBREAKING, 1, true)
        }
        val tex = when (q) {
            Quality.LQ -> TEX_LQ
            Quality.MQ -> TEX_MQ
            Quality.HQ -> TEX_HQ
            Quality.LEGENDARY -> TEX_HQ // Используем HQ текстуру для LEGENDARY
        }
        applyTexture(meta, tex)
        item.itemMeta = meta
        return item
    }

    private fun navHead(next: Boolean, currentPage: Int, totalPages: Int): ItemStack {
        val item = headItem(if (next) TEX_ARROW_RIGHT else TEX_ARROW_LEFT, if (next) "${ChatColor.GREEN}▶" else "${ChatColor.YELLOW}◀")
        val meta = item.itemMeta
        if (meta != null) {
            meta.lore = listOf("${ChatColor.GRAY}$currentPage/$totalPages")
            item.itemMeta = meta
        }
        return item
    }

    private fun headItem(texture: String, name: String): ItemStack {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as? SkullMeta ?: return item
        meta.setDisplayName("${ChatColor.GOLD}$name")
        applyTexture(meta, texture)
        item.itemMeta = meta
        return item
    }

    private fun addGlow(item: ItemStack, name: String) {
        val meta = item.itemMeta ?: return
        meta.addEnchant(Enchantment.UNBREAKING, 1, true)
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
        meta.setDisplayName(name)
        item.itemMeta = meta
    }

    private fun filler(): ItemStack {
        val it = ItemStack(Material.BLACK_STAINED_GLASS_PANE)
        val meta = it.itemMeta
        meta?.setDisplayName(" ")
        it.itemMeta = meta
        return it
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

    private fun formatOption(q: Quality): String {
        val ru = isRussian()
        val label = q.label()
        val prefix = if (q == selected) "${ChatColor.GREEN}> ${ChatColor.BOLD}" else "${ChatColor.DARK_GRAY}  "
        val nameColor = if (q == selected) colorFor(q) else ChatColor.GRAY
        val text = (if (ru) "Качество " else "Quality ") + label
        return "$prefix$nameColor$text"
    }

    private fun buildItemsForCategory(): List<ItemStack> {
        val ru = isRussian()
        val list = mutableListOf<ItemStack>()
        
        // Get items from ItemRegistry
        for (itemId in items.ids()) {
            val itemCat = resolveCategory(itemId)
            if (itemCat == category) {
                val stack = items.build(itemId, 1) ?: continue
                if (stack.type == Material.AIR) continue
                
                // Check if item supports quality
                val quality = if (shouldUseQuality(itemId)) selected else null
                val finalStack = if (quality != null) {
                    cropItemFactory.createRegistryItem(itemId, quality, 1, ru) ?: stack
                } else {
                    stack
                }
                
                if (itemCat == Category.MACHINES) {
                    decorateMachine(finalStack, itemId, ru)
                }
                list.add(finalStack)
            }
        }
        
        return list
    }

    private fun shouldUseQuality(itemId: String): Boolean {
        // Check if item supports quality (simplified - can be improved with ItemsRegistry)
        return itemId.contains("hemp") || itemId.contains("tobacco") || itemId.contains("coca") ||
               itemId.contains("poppy") || itemId.contains("psilocybe") || itemId.contains("dried") ||
               itemId.contains("joint") || itemId.contains("cigarette") || itemId.contains("_mix") ||
               itemId.contains("_frozen") || itemId.contains("_cooked") || itemId.contains("_crystal") ||
               itemId.contains("_powder") || itemId.contains("crack") || itemId.contains("heroin") ||
               itemId.contains("amphetamine") || itemId.contains("mephedrone") || itemId.contains("meth") ||
               itemId.contains("mdma") || itemId.contains("alpha_pvp") || itemId.contains("reagent")
    }

    private fun resolveCategory(itemId: String): Category {
        val id = itemId.lowercase()
        
        // Check crops first
        for (config in cropConfigs.values) {
            val items = config.getItems()
            if (items?.seedsItemId?.lowercase() == id) return Category.SEEDS
            if (items?.cropItemId?.lowercase() == id) return Category.CROPS
            if (items?.driedItemId?.lowercase() == id) return Category.CROPS
            if (items?.jointItemId?.lowercase() == id) return Category.PRODUCTS
        }
        
        // Check if it's a machine
        if (isMachineId(id)) return Category.MACHINES
        
        // Check category from item (simplified - would need ItemsRegistry with category info)
        if (id.contains("seed") || id.contains("spore")) return Category.SEEDS
        if (id.contains("_mix") || id.contains("_frozen") || id.contains("_cooked") || 
            id.contains("reagent") || id.contains("paste") || id.contains("slurry")) return Category.INTERMEDIATES
        if (id.contains("joint") || id.contains("cigarette") || id.contains("syringe") || 
            id.contains("powder") || id.contains("crack") || id.contains("heroin") ||
            id.contains("amphetamine") || id.contains("mephedrone") || id.contains("meth") ||
            id.contains("mdma") || id.contains("alpha_pvp") || id.contains("tea")) return Category.PRODUCTS
        if (id.contains("hazmat") || id.contains("syringe") && !id.contains("heroin")) return Category.GEAR
        
        return Category.OTHER
    }

    private fun isMachineId(id: String): Boolean {
        return id == "drug_cauldron" || id == "lab_furnace" || id == "laboratory" || id == "crystal_synthesizer"
    }

    private fun decorateMachine(stack: ItemStack, id: String, ru: Boolean): ItemStack {
        val meta = stack.itemMeta ?: return stack
        val (title, lore) = when (id) {
            "drug_cauldron" -> (if (ru) "Котёл" else "Cauldron") to 
                listOf("${ChatColor.GRAY}${if (ru) "Механизм для смешивания компонентов" else "Machine for mixing components"}")
            "lab_furnace" -> (if (ru) "Лабораторная печь" else "Lab Furnace") to
                listOf("${ChatColor.GRAY}${if (ru) "Механизм для сушки веществ" else "Machine for drying substances"}")
            "laboratory" -> (if (ru) "Лаборатория" else "Laboratory") to
                listOf("${ChatColor.GRAY}${if (ru) "Механизм для нагрева и кристаллизации" else "Machine for heating and crystallizing"}")
            "crystal_synthesizer" -> (if (ru) "Синтезатор кристаллов" else "Crystal Synthesizer") to
                listOf("${ChatColor.GRAY}${if (ru) "Механизм для синтеза кристаллов" else "Machine for crystal synthesis"}")
            else -> null to null
        }
        if (title != null && lore != null) {
            meta.setDisplayName("${ChatColor.GOLD}$title")
            meta.lore = lore
            stack.itemMeta = meta
        }
        return stack
    }

    private fun colorFor(q: Quality): ChatColor {
        return when (q) {
            Quality.LQ -> ChatColor.RED
            Quality.MQ -> ChatColor.YELLOW
            Quality.HQ -> ChatColor.GREEN
            Quality.LEGENDARY -> ChatColor.LIGHT_PURPLE
        }
    }

    fun handleClick(rawSlot: Int, current: ItemStack?): Boolean {
        if (rawSlot == SLOT_CLOSE) {
            if (viewingCategories) {
                player.closeInventory()
            } else {
                viewingCategories = true
                page = 0
                refresh()
            }
            return true
        }
        if (rawSlot == SLOT_QUALITY) {
            selected = nextQuality(selected)
            page = 0
            refresh()
            return true
        }
        if (viewingCategories) {
            for (i in CATEGORY_SLOTS.indices) {
                if (rawSlot == CATEGORY_SLOTS[i]) {
                    category = Category.values()[i]
                    page = 0
                    viewingCategories = false
                    refresh()
                    return true
                }
            }
        } else {
            if (rawSlot == SLOT_PREV) {
                if (page > 0) {
                    page--
                    refresh()
                }
                return true
            }
            if (rawSlot == SLOT_NEXT) {
                val maxPage = maxOf(0, (buildItemsForCategory().size - 1) / ITEM_SLOTS.size)
                if (page < maxPage) {
                    page++
                    refresh()
                }
                return true
            }
            for (idx in ITEM_SLOTS.indices) {
                if (rawSlot == ITEM_SLOTS[idx]) {
                    if (current != null) {
                        giveItem(current)
                    }
                    return true
                }
            }
        }
        return true
    }

    private fun nextQuality(q: Quality): Quality {
        return when (q) {
            Quality.LQ -> Quality.MQ
            Quality.MQ -> Quality.HQ
            Quality.HQ -> Quality.LEGENDARY
            Quality.LEGENDARY -> Quality.LQ
        }
    }

    private fun giveItem(source: ItemStack) {
        val toGive = source.clone()
        toGive.amount = 1
        player.inventory.addItem(toGive)
        val ru = isRussian()
        player.sendMessage("${ChatColor.GREEN}${if (ru) "Выдано: " else "Given: "}${toGive.itemMeta?.displayName ?: toGive.type.name}")
    }

    private fun fillFiller() {
        val pane = filler()
        val isContentSlot = BooleanArray(SIZE)
        for (s in ITEM_SLOTS) {
            if (s >= 0 && s < SIZE) isContentSlot[s] = true
        }
        for (slot in 0 until SIZE) {
            if (isContentSlot[slot]) continue
            if (inventory.getItem(slot) != null) continue
            inventory.setItem(slot, pane)
        }
    }
}

