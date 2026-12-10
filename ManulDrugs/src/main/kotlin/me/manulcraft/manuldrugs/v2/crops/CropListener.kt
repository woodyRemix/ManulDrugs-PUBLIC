package me.manulcraft.manuldrugs.v2.crops

import me.manulcraft.manuldrugs.ManulDrugsPlugin
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDropItemEvent
import org.bukkit.event.block.BlockGrowEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.BlockSpreadEvent
import org.bukkit.event.world.StructureGrowEvent
import org.bukkit.event.inventory.PrepareAnvilEvent
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.event.inventory.FurnaceSmeltEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRank

/**
 * Handles crop planting, harvesting, and interaction events.
 * Simplified version - will be extended with full functionality later.
 */
class CropListener(
    private val plugin: ManulDrugsPlugin,
    private val cropManager: CropManager,
    private val cropConfigs: Map<String, CropConfig>,
    private val findCropBySeedItemId: (String) -> CropConfig?,
    private val findCropByMaterial: (Material) -> CropConfig?,
    private val findCropByCropItemId: (String) -> CropConfig?,
    private val findCropByJointItemId: (String) -> CropConfig?,
    private val getItemId: (ItemStack) -> String?,
    private val normalizeSimpleId: (String) -> String,
    private val createRegistryItem: (String, Quality, Int, Boolean) -> ItemStack?,
    private val getQuality: (ItemStack) -> Quality,
    private val createSeedItem: (CropConfig, Boolean) -> ItemStack?,
    private val createCropItem: (CropConfig, Boolean, Quality) -> ItemStack?,
    private val createDriedItem: (CropConfig, Boolean, Quality) -> ItemStack?,
    private val createJointItem: (CropConfig, Boolean, String, Quality) -> ItemStack?,
    private val isRussian: () -> Boolean,
    private val isDebug: () -> Boolean,
    private val getMessage: (String) -> String,
    private val getRawMessage: (String) -> String,
    private val worldGuardHook: WorldGuardHook
) : Listener {

    private val progressBarLength = 15

    @EventHandler
    fun onInteract(event: PlayerInteractEvent) {
        val player = event.player
        val action = event.action
        val item = event.item
        val clicked = event.clickedBlock

        // Planting
        if (action == Action.RIGHT_CLICK_BLOCK && clicked != null && item != null) {
            val typeId = item?.let { getItemId(it) }?.let { normalizeSimpleId(it) }
            val targetConfig = findSeedConfig(item, typeId)

            if (targetConfig != null) {
                // Normalize to farmland above clicked block: player can click top of farmland or side
                if (clicked.type != Material.FARMLAND) return

                val cropBlock = clicked.getRelative(BlockFace.UP)
                val cropUpper = cropBlock.getRelative(BlockFace.UP)

                if (cropBlock.type != Material.AIR || cropUpper.type != Material.AIR) {
                    return
                }

                if (!canBuild(player, cropBlock.location)) {
                    event.isCancelled = true
                    return
                }

                val cropName = targetConfig.getDisplayName(isRussian())
                val plantedName = targetConfig.getAccusative(isRussian())

                    // Проверка лицензии перед посадкой
                    val cropId = targetConfig.getId()
                    val cartelManager = plugin.cartel
                    if (cartelManager != null) {
                        val drugId = cartelManager.getDrugIdFromCropId(cropId)
                        if (drugId != null) {
                            if (!cartelManager.hasLicense(player.uniqueId, drugId)) {
                                event.isCancelled = true
                                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cВам нужна лицензия для выращивания $plantedName! Купите её в /md cartel license"))
                                return
                            }
                        }
                    }
                    
                    // Проверка требуемого ранга гровера для посадки семян
                    val seedId = typeId ?: ""
                    if (!hasRequiredGrowerRank(player, seedId, plantedName)) {
                        event.isCancelled = true
                        return
                    }

                if (isDebug()) {
                    val seedId = typeId ?: "unknown"
                    plugin.logger.info("[CropPlant] Planting: seedId=$seedId, cropId=${targetConfig.getId()}, cropName=$cropName")
                }
                cropManager.registerCrop(cropBlock.location, targetConfig)
                player.sendMessage(getMessage("crop-planted").replace("{cropName}", plantedName))

                if (player.gameMode != GameMode.CREATIVE) {
                    item.amount = item.amount - 1
                }
                event.isCancelled = true
                return
            }
        }

        // Check if clicked block is a crop (supports all crop materials)
        if (clicked != null) {
            val clickedConfig = findCropByMaterial(clicked.type)
            if (clickedConfig == null) {
                return
            }
            val data = cropManager.getCrop(clicked) ?: return

            // RIGHT_CLICK: Show progress or "Mature" message
            if (action == Action.RIGHT_CLICK_BLOCK) {
                // Проверка региона отключена - игроки могут просматривать состояние своих культур из любого региона
                // if (!canInteract(player, clicked.location)) {
                //     event.isCancelled = true
                //     return
                // }
                val progress = cropManager.getProgress(data)
                val mature = progress >= 1.0
                
                val msg = if (mature) {
                    getRawMessage("crop-mature")
                        .replace("{cropName}", data.cropName)
                } else {
                    // Специальный формат для растений на пашне (afganka, coca, poppy, tobacco)
                    val cropDisplayName = when (data.cropId) {
                        "afganka" -> "Афганка"
                        "coca" -> "Кока"
                        "poppy" -> "Мак"
                        "tobacco" -> "Табак"
                        else -> null
                    }
                    if (cropDisplayName != null) {
                        val bar = buildProgressBar(10, progress) // 10 символов для бара
                        val percent = (progress * 100).toInt().coerceIn(0, 100)
                        me.manulcraft.manuldrugs.util.Color.cc("&f${cropDisplayName} / Стадия роста: &a${bar}&7 (${percent}%)")
                    } else {
                        val bar = buildProgressBar(progressBarLength, progress)
                        getRawMessage("crop-progress")
                            .replace("{cropName}", data.cropName)
                            .replace("{progressBar}", bar)
                    }
                }
                
                ActionBarUtils.send(player, msg)
                event.isCancelled = true
                return
            }

            // LEFT_CLICK: Harvest crop (bypass BlockBreakEvent)
            if (action == Action.LEFT_CLICK_BLOCK && event.hand == EquipmentSlot.HAND) {
                if (!canBuild(player, clicked.location)) {
                    event.isCancelled = true
                    return
                }
                val progress = cropManager.getProgress(data)
                val mature = progress >= 1.0
                
                // Проверка на ножницы для афганки, коки, мака и табака
                val requiresShears = data.cropId in listOf("afganka", "coca", "poppy", "tobacco")
                if (requiresShears && mature) {
                    val handItem = player.inventory.itemInMainHand
                    if (handItem?.type != Material.SHEARS) {
                        player.sendMessage(getMessage("crop-needs-shears").replace("{cropName}", data.cropName))
                        event.isCancelled = true
                        return
                    }
                }

                // Mark that player is breaking this crop (prevents double drops)
                data.beingBroken = true

                // Remove crop blocks
                val base = data.baseLocation.block
                val upper = base.getRelative(BlockFace.UP)
                base.type = Material.AIR
                if (upper.type != Material.AIR) {
                    upper.type = Material.AIR
                }

                val config = cropConfigs[data.cropId]
                if (config == null) {
                    event.isCancelled = true
                    return
                }

                // Drop items: seed if not mature, crop + seeds if mature
                val quality = data.quality
                val drops = if (mature) {
                    config.getMatureDrops()
                } else {
                    if (config.getImmatureDrops().isEmpty()) {
                        config.getMatureDrops()
                    } else {
                        config.getImmatureDrops()
                    }
                }
                if (isDebug()) {
                    plugin.logger.info("[CropHarvest] Harvesting crop: cropId=${data.cropId}, configId=${config.getId()}, mature=$mature, drops=${drops.size}")
                    drops.forEach { drop ->
                        plugin.logger.info("[CropHarvest]   - ${drop.itemId ?: drop.material}: ${drop.amount.min}-${drop.amount.max} (chance=${drop.chance})")
                    }
                }
                dropEntries(drops, base.location, isRussian(), quality)
                
                // Начисляем опыт гровера за сбор любой культуры с пашни (только если урожай зрелый, случайное значение между min и max)
                if (mature) {
                    val minExp = plugin.config.getDouble("grower.experience.farmlandHarvestMin", 0.1)
                    val maxExp = plugin.config.getDouble("grower.experience.farmlandHarvestMax", 0.1)
                    val randomExp = minExp + (Math.random() * (maxExp - minExp))
                    plugin.cartel?.addGrowerExperience(player, randomExp)
                }

                // Mark harvest time and mark as broken to prevent any further processing
                data.harvestTime = System.currentTimeMillis()
                data.broken = true

                // Remove from manager
                cropManager.removeCrop(clicked)

                event.isCancelled = true

                if (isDebug()) {
                    plugin.logger.info("[CropHarvest] ${player.name} progress=$progress mature=$mature")
                }
                return
            }
        }
    }

    @EventHandler
    fun onBlockBreak(event: BlockBreakEvent) {
        val block = event.block
        
        if (findCropByMaterial(block.type) == null) return
        val breaker = event.player
        if (breaker != null && !canBuild(breaker, block.location)) {
            event.isCancelled = true
            return
        }

        val data = cropManager.getCrop(block) ?: return

        // If this is a LARGE_FERN top block, process it as same crop
        val base = data.baseLocation.block
        if (base == block || block.getRelative(BlockFace.DOWN).location == base.location) {
            // This is our crop
            event.isDropItems = false
            event.isCancelled = true

            // If crop is being broken by interact handler, skip duplicate
            if (data.beingBroken) return

            val progress = cropManager.getProgress(data)
            val mature = progress >= 1.0
            val config = cropConfigs[data.cropId] ?: return

            // Clear blocks
            base.type = Material.AIR
            val upper = base.getRelative(BlockFace.UP)
            if (upper.type != Material.AIR) upper.type = Material.AIR

            val quality = data.quality
            val drops = if (mature) {
                config.getMatureDrops()
            } else {
                if (config.getImmatureDrops().isEmpty()) {
                    config.getMatureDrops()
                } else {
                    config.getImmatureDrops()
                }
            }
            dropEntries(drops, base.location, isRussian(), quality)
            
            // Начисляем опыт гровера за сбор любой культуры с пашни (только если урожай зрелый, случайное значение между min и max)
            if (mature) {
                val minExp = plugin.config.getDouble("grower.experience.farmlandHarvestMin", 0.1)
                val maxExp = plugin.config.getDouble("grower.experience.farmlandHarvestMax", 0.1)
                val randomExp = minExp + (Math.random() * (maxExp - minExp))
                breaker?.let { plugin.cartel?.addGrowerExperience(it, randomExp) }
            }

            data.harvestTime = System.currentTimeMillis()
            data.broken = true
            cropManager.removeCrop(base)
        }
    }

    @EventHandler
    fun onBlockPlace(event: BlockPlaceEvent) {
        val item = event.itemInHand
        if (item == null || item.amount == 0) return

        // Check if this is a custom item
        val typeId = getItemId(item)
        if (typeId == null) return

        // Allow/handle seeds planting here to avoid "cannot place" message
        val normTypeId = normalizeSimpleId(typeId)
        var seedCfg = findCropBySeedItemId(normTypeId)

        if (seedCfg != null) {
            val farmland = event.blockAgainst
            if (farmland != null && farmland.type == Material.FARMLAND) {
                val cropBlock = farmland.getRelative(BlockFace.UP)
                val cropUpper = cropBlock.getRelative(BlockFace.UP)
                if (cropBlock.type == Material.AIR && cropUpper.type == Material.AIR) {
                    val player = event.player
                    if (!canBuild(player, cropBlock.location)) {
                        event.isCancelled = true
                        return
                    }
                    val plantedName = seedCfg.getAccusative(isRussian())
                    
                    // Проверка лицензии перед посадкой
                    val cropId = seedCfg.getId()
                    val cartelManager = plugin.cartel
                    if (cartelManager != null) {
                        val drugId = cartelManager.getDrugIdFromCropId(cropId)
                        if (drugId != null) {
                            if (!cartelManager.hasLicense(player.uniqueId, drugId)) {
                                event.isCancelled = true
                                player.sendMessage(me.manulcraft.manuldrugs.util.Color.cc("&cВам нужна лицензия для выращивания $plantedName! Купите её в /md cartel license"))
                                return
                            }
                        }
                    }
                    
                    // Проверка требуемого ранга гровера для посадки семян
                    if (!hasRequiredGrowerRank(player, normTypeId, plantedName)) {
                        event.isCancelled = true
                        return
                    }
                    
                    cropManager.registerCrop(cropBlock.location, seedCfg)
                    player.sendMessage(getMessage("crop-planted").replace("{cropName}", plantedName))
                    if (player.gameMode != GameMode.CREATIVE) {
                        item.amount = item.amount - 1
                    }
                    event.isCancelled = true
                    return
                }
            }
            // If not placeable, just cancel silently (no block item placement)
            event.isCancelled = true
            return
        }

        if (typeId == "drug_cauldron" || typeId == "lab_furnace" || typeId == "laboratory" || typeId == "crystal_synthesizer" ||
            typeId == "growbox" || typeId == "hashish_press" || typeId == "brick_press" || typeId == "mixing_station") {
            return
        }
        
        if (typeId == "drying_table") {
            event.isCancelled = true
            val player = event.player
            player.sendMessage(getMessage("item-cannot-place"))
            return
        }

        event.isCancelled = true
        val player = event.player
        player.sendMessage(getMessage("item-cannot-place"))

        if (isDebug()) {
            plugin.logger.info("[CustomItem] Blocked placement of $typeId by ${player.name}")
        }
    }

    @EventHandler
    fun onAnvilPrepare(event: PrepareAnvilEvent) {
        val result = event.result ?: return

        val typeId = getItemId(result)
        if (typeId == null) return

        // Block renaming
        event.result = null
        event.viewers.forEach { viewer ->
            if (viewer is Player) {
                viewer.sendMessage(getMessage("anvil-rename-blocked"))
            }
        }
    }

    @EventHandler
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val inv = event.inventory
        val matrix = inv.matrix
        var hasCustom = false
        for (stack in matrix) {
            if (stack != null && getItemId(stack) != null) {
                hasCustom = true
                break
            }
        }

        val recipe = event.recipe
        val key = try {
            (recipe as? org.bukkit.Keyed)?.key
        } catch (e: Throwable) {
            null
        }

        if (!hasCustom) {
            // If result is our custom item, block vanilla crafting with no custom inputs
            val currentResult = inv.result
            val resTypeId = currentResult?.let { getItemId(it) }?.let { normalizeSimpleId(it) }
            if ((key != null && key.namespace.equals(plugin.name, ignoreCase = true)) || resTypeId != null) {
                inv.result = null
            }
            return
        }

        // If vanilla recipe tries to make brown dye from our custom cocoa-beans-based items, block it explicitly
        val currentResult = inv.result
        if (currentResult != null && currentResult.type == Material.BROWN_DYE) {
            inv.result = null
            return
        }

        // Propagate quality into crafted joint/cigarette/powder
        val resultTypeId = currentResult?.let { getItemId(it) }?.let { normalizeSimpleId(it) }
        if (resultTypeId != null) {
            var q = Quality.MQ
            for (st in matrix) {
                if (st != null && getItemId(st) != null) {
                    q = getQuality(st)
                    break
                }
            }

            val jointCfg = findCropByJointItemId(resultTypeId)
            if (jointCfg != null) {
                val recipeType = if (resultTypeId.equals("cigarette", ignoreCase = true)) "cigarette" else "joint"
                inv.result = createJointItem(jointCfg, isRussian(), recipeType, q)
            }
        }

        // If recipe has no key, do not block (avoid killing our own shapeless recipes)
        if (key != null && !key.namespace.equals(plugin.name, ignoreCase = true)) {
            inv.result = null // Block vanilla or foreign recipes involving our custom items
        }
    }

    @EventHandler
    fun onFurnaceSmelt(event: FurnaceSmeltEvent) {
        val source = event.source ?: return
        val result = event.result ?: return
        val srcId = getItemId(source)
        val resId = getItemId(result)
        
        if (srcId == null) {
            // Only block if this recipe is ours (result is our custom item)
            if (resId != null) {
                event.result = ItemStack(Material.AIR)
            }
            return
        }
        
        val cfg = findCropByCropItemId(srcId)
        if (cfg == null || cfg.getItems()?.driedItemId == null) return

        val q = getQuality(source)
        val dried = createDriedItem(cfg, isRussian(), q)
        if (dried != null) {
            event.result = dried
        }
    }

    @EventHandler
    fun onBlockGrow(e: BlockGrowEvent) {
        // Проверяем, является ли растущий блок частью лекарственного растения
        if (cropManager.isCropBlock(e.block)) {
            e.isCancelled = true
        }
    }
    
    @EventHandler
    fun onBlockSpread(e: BlockSpreadEvent) {
        // Предотвращаем появление настоящих арбузов и тыкв из стеблей наших растений
        val sourceBlock = e.source
        val newBlock = e.block
        
        // Проверяем, распространяется ли арбуз или тыква
        val isMelonOrPumpkin = newBlock.type == Material.MELON || newBlock.type == Material.PUMPKIN
        
        if (isMelonOrPumpkin) {
            // Проверяем, является ли источник (стебель) частью нашего растения
            if (cropManager.isCropBlock(sourceBlock)) {
                e.isCancelled = true
                return
            }
            
            // Также проверяем блоки вокруг источника, так как стебель может быть рядом с нашим растением
            val cropBlock = cropManager.getCrop(sourceBlock)
            if (cropBlock != null) {
                e.isCancelled = true
                return
            }
            
            // Проверяем блоки вокруг, на случай если рядом растет наше растение
            val directions = listOf(
                org.bukkit.block.BlockFace.NORTH,
                org.bukkit.block.BlockFace.SOUTH,
                org.bukkit.block.BlockFace.EAST,
                org.bukkit.block.BlockFace.WEST,
                org.bukkit.block.BlockFace.UP,
                org.bukkit.block.BlockFace.DOWN
            )
            
            for (direction in directions) {
                val adjacentBlock = sourceBlock.getRelative(direction)
                if (cropManager.isCropBlock(adjacentBlock)) {
                    e.isCancelled = true
                    return
                }
            }
        }
    }
    
    @EventHandler
    fun onStructureGrow(e: StructureGrowEvent) {
        // Отменяем рост дерева, если саженец является частью лекарственного растения
        val saplingBlock = e.location.block
        if (cropManager.isCropBlock(saplingBlock)) {
            e.isCancelled = true
        }
    }

    private fun buildProgressBar(length: Int, progress: Double): String {
        var filled = (progress * length).toInt()
        if (filled > length) filled = length
        val sb = StringBuilder()
        for (i in 0 until length) {
            if (i < filled) {
                sb.append("§a|")
            } else {
                sb.append("§8|")
            }
        }
        return sb.toString()
    }

    private fun dropEntries(drops: List<CropDefinition.DropEntry>, loc: org.bukkit.Location, ru: Boolean, q: Quality) {
        if (drops.isEmpty()) return
        for (entry in drops) {
            val roll = Math.random()
            if (roll > entry.chance) continue
            val min = minOf(entry.amount.min, entry.amount.max)
            val max = maxOf(entry.amount.min, entry.amount.max)
            val amount = (min + (Math.random() * (max - min + 1)).toInt()).coerceAtLeast(1)
            if (amount <= 0) continue
            
            // Табак всегда выпадает с низким качеством
            val quality = if (entry.itemId == "tobacco") Quality.LQ else q
            
            val stack: ItemStack? = when {
                entry.itemId != null -> createRegistryItem(entry.itemId, quality, amount, ru)
                entry.material != null -> ItemStack(entry.material, amount)
                else -> null
            }
            
            if (stack != null && stack.type != Material.AIR) {
                loc.world?.dropItemNaturally(loc, stack)
            }
        }
    }

    private fun findSeedConfig(item: ItemStack?, normTypeId: String?): CropConfig? {
        if (normTypeId == null) {
            return null
        }
        var cfg = findCropBySeedItemId(normTypeId)
        if (cfg != null) {
            if (isDebug()) {
                plugin.logger.info("[CropPlant] Found crop config by seed ID: $normTypeId -> ${cfg.getId()}")
            }
            return cfg
        }

        // Try matching by seeds category/isSimilar
        for (c in cropConfigs.values) {
            if (c.getItems()?.seedsItemId == null) continue
            val seedId = c.getItems()?.seedsItemId?.let { normalizeSimpleId(it) } ?: continue
            if (normTypeId.equals(seedId, ignoreCase = true)) {
                if (isDebug()) {
                    plugin.logger.info("[CropPlant] Found crop config by matching seed ID: $normTypeId -> ${c.getId()}")
                }
                return c
            }
            val seedStack = createSeedItem(c, isRussian())
            if (seedStack != null && seedStack.isSimilar(item)) {
                if (isDebug()) {
                    plugin.logger.info("[CropPlant] Found crop config by similar seed item: $normTypeId -> ${c.getId()}")
                }
                return c
            }
        }
        if (isDebug()) {
            plugin.logger.warning("[CropPlant] No crop config found for seed ID: $normTypeId")
        }
        return null
    }

    private fun hasRequiredGrowerRank(player: Player, seedId: String, plantedName: String): Boolean {
        val cartelManager = plugin.cartel ?: return true
        val playerData = cartelManager.getPlayerData(player.uniqueId)
        val playerLevel = playerData.growerLevel
        val requiredLevel = cartelManager.getGrowerLevelRequiredForSeed(seedId)
        val requiredRankName = GrowerRank.fromLevel(requiredLevel).displayName
        val playerRankName = GrowerRank.fromLevel(playerLevel).displayName
        val expNeeded = cartelManager.getGrowerExperienceToReachLevel(playerLevel, playerData.growerExperience, requiredLevel)
        if (playerLevel < requiredLevel) {
            player.sendMessage(
                me.manulcraft.manuldrugs.util.Color.cc(
                    "&cНедостаточный ранг гровера для посадки &f$plantedName&c! " +
                    "&fТребуется ранг: &6$requiredRankName&f, ваш ранг: &a$playerRankName&f. " +
                    "&fВам не хватает &b${String.format("%.1f", expNeeded)} &fопыта до этого ранга."
                )
            )
            return false
        }
        return true
    }

    private fun canBuild(player: Player, loc: org.bukkit.Location): Boolean {
        if (!worldGuardHook.canBuild(player, loc)) {
            player.sendMessage(getMessage("wg-no-build"))
            return false
        }
        return true
    }

    private fun canInteract(player: Player, loc: org.bukkit.Location): Boolean {
        if (!worldGuardHook.canInteract(player, loc)) {
            player.sendMessage(getMessage("wg-no-interact"))
            return false
        }
        return true
    }
}

