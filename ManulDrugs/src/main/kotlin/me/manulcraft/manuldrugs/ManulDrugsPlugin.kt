package me.manulcraft.manuldrugs

import me.manulcraft.manuldrugs.commands.MdCommand
import me.manulcraft.manuldrugs.commands.DrugsCommand
import me.manulcraft.manuldrugs.i18n.Messages
import me.manulcraft.manuldrugs.items.ItemRegistry
import me.manulcraft.manuldrugs.util.Color
import me.manulcraft.manuldrugs.v2.config.DrugsConfigLoader
import me.manulcraft.manuldrugs.v2.engine.ActionBarRenderer
import me.manulcraft.manuldrugs.v2.engine.DrugsEngineV2
import me.manulcraft.manuldrugs.v2.engine.DrugsUseListenerV2
import me.manulcraft.manuldrugs.v2.engine.SubstanceIndex
import me.manulcraft.manuldrugs.v2.effects.CustomEffectEngineV2
import me.manulcraft.manuldrugs.v2.crafting.CraftsConfigLoader
import me.manulcraft.manuldrugs.v2.crafting.CraftsListener
import me.manulcraft.manuldrugs.v2.crafting.CraftsQualityHandler
import me.manulcraft.manuldrugs.v2.crafting.JointCraftRegistrar
import me.manulcraft.manuldrugs.v2.crafting.CigaretteCraftRegistrar
import me.manulcraft.manuldrugs.v2.crafting.BulikCraftRegistrar
import me.manulcraft.manuldrugs.v2.crafting.SyringeCraftRegistrar
import me.manulcraft.manuldrugs.v2.consume.BulikBrewingManager
import me.manulcraft.manuldrugs.v2.consume.AntiExploitListener
import me.manulcraft.manuldrugs.v2.consume.ConsumePdc
import me.manulcraft.manuldrugs.v2.consume.CraftingListener
import me.manulcraft.manuldrugs.v2.consume.InteractListener
import me.manulcraft.manuldrugs.v2.consume.MethodItemFactory
import me.manulcraft.manuldrugs.v2.consume.MethodsConfigLoader
import me.manulcraft.manuldrugs.v2.consume.ConsumeService
import me.manulcraft.manuldrugs.v2.consume.PlaceableVodnikManager
import me.manulcraft.manuldrugs.v2.persistence.YamlPlacedDeviceRepository
import me.manulcraft.manuldrugs.v2.gui.DrugsMenuGui
import me.manulcraft.manuldrugs.v2.gui.DrugsMenuConfigLoader
import me.manulcraft.manuldrugs.v2.gui.MenuGuiV2
import me.manulcraft.manuldrugs.v2.gui.CreationGui
import me.manulcraft.manuldrugs.v2.model.DrugsConfig
import me.manulcraft.manuldrugs.v2.persistence.YamlDrugStateRepository
import me.manulcraft.manuldrugs.v2.persistence.DrugStateRepository
import me.manulcraft.manuldrugs.v2.persistence.PlacedDeviceRepository
import me.manulcraft.manuldrugs.v2.crops.*
import me.manulcraft.manuldrugs.v2.recipes.*
import me.manulcraft.manuldrugs.v2.machines.DrugCauldronManager
import me.manulcraft.manuldrugs.v2.machines.DrugCauldronState
import me.manulcraft.manuldrugs.v2.machines.LabFurnaceManager
import me.manulcraft.manuldrugs.v2.machines.LaboratoryManager
import me.manulcraft.manuldrugs.v2.machines.CrystalSynthesizerManager
import me.manulcraft.manuldrugs.v2.machines.DryerManager
import me.manulcraft.manuldrugs.v2.machines.MachineSounds
import me.manulcraft.manuldrugs.v2.machines.MachineParticles
import me.manulcraft.manuldrugs.v2.cartel.CartelManager
import me.manulcraft.manuldrugs.v2.cartel.CartelRepository
import me.manulcraft.manuldrugs.v2.cartel.CartelListener
import me.manulcraft.manuldrugs.v2.export.ExportService
import me.manulcraft.manuldrugs.util.TelegramNotifier
import me.manulcraft.manuldrugs.util.TelegramLogHandler
import me.manulcraft.manuldrugs.util.TelegramBotListener
import me.manulcraft.manuldrugs.placeholders.GrowerPlaceholders
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.plugin.java.JavaPlugin
import java.util.logging.Logger

class ManulDrugsPlugin : JavaPlugin() {

    lateinit var items: ItemRegistry
        private set
    lateinit var messages: Messages
        private set
    lateinit var drugsV2: DrugsEngineV2
        private set
    private lateinit var repoV2: DrugStateRepository
    private lateinit var placedRepoV2: PlacedDeviceRepository
    private lateinit var actionBar: ActionBarRenderer
    lateinit var drugsConfigV2: DrugsConfig
        private set
    lateinit var substanceIndexV2: SubstanceIndex
        private set
    lateinit var menuV2: MenuGuiV2
        private set
    lateinit var drugsMenuGui: DrugsMenuGui
        private set
    var mainMenuGui: me.manulcraft.manuldrugs.v2.gui.MainMenuGui? = null
        private set
    var creationGui: CreationGui? = null
        private set
    var craftsMenuGui: me.manulcraft.manuldrugs.v2.gui.CraftsMenuGui? = null
        private set
    lateinit var methodItemFactory: MethodItemFactory
        private set

    private var vodnikManager: PlaceableVodnikManager? = null
    
    // Crop system
    private var cropsRegistry: CropsRegistry? = null
    var cropConfigs: Map<String, CropConfig> = emptyMap()
        private set
    private var cropManager: CropManager? = null
    var cropItemFactory: CropItemFactory? = null
        private set
    private var worldGuardHook: WorldGuardHook? = null
    
    // Recipe system
    private var recipeRegistry: RecipeRegistry? = null
    private var recipeRegistrar: RecipeRegistrar? = null
    private var recipeMatcher: RecipeMatcher? = null
    
    // Machines
    private var drugCauldronManager: DrugCauldronManager? = null
    private var labFurnaceManager: LabFurnaceManager? = null
    private var laboratoryManager: LaboratoryManager? = null
    private var crystalSynthesizerManager: CrystalSynthesizerManager? = null
    private var dryerManager: DryerManager? = null
    private var brickPressManager: me.manulcraft.manuldrugs.v2.machines.BrickPressManager? = null
    var mixingStationManager: me.manulcraft.manuldrugs.v2.machines.MixingStationManager? = null
        private set
    var customDrugNamingManager: me.manulcraft.manuldrugs.v2.machines.CustomDrugNamingManager? = null
        private set
    var machinePlacementCooldownManager: me.manulcraft.manuldrugs.v2.machines.MachinePlacementCooldownManager? = null
        private set

    var exportService: ExportService? = null
        private set
    
    // Integration
    var regionProtection: me.manulcraft.manuldrugs.v2.integration.RegionProtectionService? = null
        private set
    
    
    // Cartel system
    private var cartelManager: CartelManager? = null
    
    var growboxManager: me.manulcraft.manuldrugs.v2.crops.growbox.GrowboxManager? = null
    var dryingTableManager: me.manulcraft.manuldrugs.v2.crops.growbox.DryingTableManager? = null
    var hashishPressManager: me.manulcraft.manuldrugs.v2.crops.growbox.HashishPressManager? = null
    var growerRankManager: me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRankManager? = null
    
    // Machine sounds and particles
    @JvmField
    var machineSounds: MachineSounds? = null
    
    @JvmField
    var machineParticles: MachineParticles? = null
    
    val cartel: CartelManager?
        get() = cartelManager
    
    /**
     * Проверяет, является ли локация машиной (для ChemicalSuitListener)
     */
    fun isMachineLocation(location: Location): Boolean {
        val world = location.world ?: return false
        val bx = location.blockX
        val by = location.blockY
        val bz = location.blockZ
        
        // Вспомогательная функция для проверки мап с использованием координат блоков для надежности
        fun checkMap(map: Map<*, *>?): Boolean {
            if (map == null || map.isEmpty()) return false
            return map.keys.any { key ->
                if (key is Location) {
                    key.blockX == bx && key.blockY == by && key.blockZ == bz && key.world?.name == world.name
                } else false
            }
        }

        // Прямой доступ к менеджерам (они в том же классе, поэтому можно без рефлексии для некоторых)
        // Но так как многие поля приватные, используем рефлексию только для доступа к их внутренним мапам
        
        // 1. Drug Cauldron
        drugCauldronManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("cauldrons")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }
        
        // 2. Lab Furnace
        labFurnaceManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("furnaces")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }
        
        // 3. Laboratory
        laboratoryManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("labs")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }
        
        // 4. Crystal Synthesizer
        crystalSynthesizerManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("synths")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }
        
        // 5. Mixing Station
        mixingStationManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("stations")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }
        
        // 6. Dryer
        dryerManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("dryers")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }
        
        // 7. Brick Press
        brickPressManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("presses")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }
        
        // 8. Growbox
        growboxManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("growboxes")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }
        
        // 9. Drying Table
        dryingTableManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("tables")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }
        
        // 10. Hashish Press
        hashishPressManager?.let { manager ->
            try {
                val field = manager.javaClass.getDeclaredField("presses")
                field.isAccessible = true
                if (checkMap(field.get(manager) as? Map<*, *>)) return true
            } catch (e: Exception) { /* Ignore */ }
        }

        return false
    }
    
    /**
     * Проверяет, работает ли механизм (обрабатывает что-то)
     */
    fun isMachineWorking(location: Location): Boolean {
        val normalized = location.clone().apply {
            yaw = 0f
            pitch = 0f
        }
        
        // Проверяем DrugCauldronManager
        drugCauldronManager?.let { manager ->
            val field = manager.javaClass.getDeclaredField("cauldrons")
            field.isAccessible = true
            val cauldrons = field.get(manager) as? Map<*, *> ?: return@let
            val state = cauldrons[normalized] ?: return@let
            val cookProgressField = state.javaClass.getDeclaredField("cookProgressTicks")
            cookProgressField.isAccessible = true
            val cookProgress = cookProgressField.get(state) as? Int ?: 0
            if (cookProgress > 0) return true
        }
        
        // Проверяем LabFurnaceManager
        labFurnaceManager?.let { manager ->
            val field = manager.javaClass.getDeclaredField("furnaces")
            field.isAccessible = true
            val furnaces = field.get(manager) as? Map<*, *> ?: return@let
            val state = furnaces[normalized] ?: return@let
            val cookProgressField = state.javaClass.getDeclaredField("cookProgressTicks")
            cookProgressField.isAccessible = true
            val cookProgress = cookProgressField.get(state) as? Int ?: 0
            if (cookProgress > 0) return true
        }
        
        // Проверяем LaboratoryManager
        laboratoryManager?.let { manager ->
            val field = manager.javaClass.getDeclaredField("labs")
            field.isAccessible = true
            val labs = field.get(manager) as? Map<*, *> ?: return@let
            val state = labs[normalized] ?: return@let
            val cookProgressField = state.javaClass.getDeclaredField("cookProgressTicks")
            cookProgressField.isAccessible = true
            val cookProgress = cookProgressField.get(state) as? Int ?: 0
            if (cookProgress > 0) return true
        }
        
        // Проверяем CrystalSynthesizerManager
        crystalSynthesizerManager?.let { manager ->
            val field = manager.javaClass.getDeclaredField("synths")
            field.isAccessible = true
            val synths = field.get(manager) as? Map<*, *> ?: return@let
            val state = synths[normalized] ?: return@let
            val cookProgressField = state.javaClass.getDeclaredField("cookProgressTicks")
            cookProgressField.isAccessible = true
            val cookProgress = cookProgressField.get(state) as? Int ?: 0
            if (cookProgress > 0) return true
        }
        
        // Проверяем MixingStationManager (использует processing: Boolean)
        mixingStationManager?.let { manager ->
            val field = manager.javaClass.getDeclaredField("stations")
            field.isAccessible = true
            val stations = field.get(manager) as? Map<*, *> ?: return@let
            val state = stations[normalized] ?: return@let
            val processingField = state.javaClass.getDeclaredField("processing")
            processingField.isAccessible = true
            val processing = processingField.get(state) as? Boolean ?: false
            if (processing) return true
        }
        
        // Проверяем DryerManager (нужно проверить структуру)
        dryerManager?.let { manager ->
            val field = manager.javaClass.getDeclaredField("dryers")
            field.isAccessible = true
            val dryers = field.get(manager) as? Map<*, *> ?: return@let
            val state = dryers[normalized] ?: return@let
            // Проверяем, есть ли поле cookProgressTicks или processing
            try {
                val cookProgressField = state.javaClass.getDeclaredField("cookProgressTicks")
                cookProgressField.isAccessible = true
                val cookProgress = cookProgressField.get(state) as? Int ?: 0
                if (cookProgress > 0) return true
            } catch (e: NoSuchFieldException) {
                // Если нет cookProgressTicks, проверяем processing
                try {
                    val processingField = state.javaClass.getDeclaredField("processing")
                    processingField.isAccessible = true
                    val processing = processingField.get(state) as? Boolean ?: false
                    if (processing) return true
                } catch (e2: NoSuchFieldException) {
                    // Dryer может не иметь статуса работы - пропускаем
                }
            }
        }
        
        return false
    }
    
    // Telegram notifications
    private var telegramNotifier: TelegramNotifier? = null
    private var telegramLogHandler: TelegramLogHandler? = null
    private var telegramBotListener: TelegramBotListener? = null

    fun msg(key: String): String = messages.get(key)
    
    fun getRawMessage(key: String): String {
        return messages.getRaw(key)
    }

    override fun onEnable() {
        // ТЕСТ: Проверяем, что onEnable вызывается
        logger.info("=== onEnable() вызван ===")
        System.out.println("=== ManulDrugs onEnable() вызван ===")
        
        
        saveDefaultConfig()
        saveResourceIfMissing("items.yml")
        saveResourceIfMissing("substances.yml")
        saveResourceIfMissing("crafts.yml")
        saveResourceIfMissing("messages.yml")
        saveResourceIfMissing("menu.yml")
        saveResourceIfMissing("methods.yml")
        saveResourceIfMissing("cartel.yml")
        
        // Save data files to data folder
        val dataDir = dataFolder.resolve("data")
        if (!dataDir.exists()) dataDir.mkdirs()
        val cropsFile = dataDir.resolve("crops.yml")
        if (!cropsFile.exists()) {
            saveResource("data/crops.yml", false)
        }
        val recipesFile = dataDir.resolve("recipes.yml")
        if (!recipesFile.exists()) {
            saveResource("data/recipes.yml", false)
        }
        val itemsDataFile = dataDir.resolve("items.yml")
        if (!itemsDataFile.exists()) {
            saveResource("data/items.yml", false)
        }
        val machineSoundsFile = dataDir.resolve("machine-sounds.yml")
        if (!machineSoundsFile.exists()) {
            saveResource("data/machine-sounds.yml", false)
        }
        val machineParticlesFile = dataDir.resolve("machine-particles.yml")
        if (!machineParticlesFile.exists()) {
            saveResource("data/machine-particles.yml", false)
        }

        messages = Messages(this).also { it.reload() }
        
        // Initialize machine sounds and particles
        machineSounds = MachineSounds.load(this, logger)
        machineParticles = MachineParticles.load(this, logger)

        items = ItemRegistry(this).also { it.reload() }
        actionBar = ActionBarRenderer(this)
        
        // Admin CSV export links
        exportService = ExportService(this).also { it.start() }
        // Инициализация Telegram уведомлений
        initializeTelegramNotifications()

        val cfg = DrugsConfigLoader(this).load()
        drugsConfigV2 = cfg
        repoV2 = YamlDrugStateRepository(this).also { it.init() }
        placedRepoV2 = YamlPlacedDeviceRepository(this).also { it.init() }
        val index = SubstanceIndex(cfg)
        substanceIndexV2 = index
        drugsV2 = DrugsEngineV2(this, items, repoV2, cfg, actionBar)

        // Регистрируем крафты из crafts.yml (после создания cropItemFactory)
        // Это будет сделано в initializeCropSystem, после создания cropItemFactory

        server.pluginManager.registerEvents(drugsV2, this)
        
        // v2 consume module: methods.yml + dynamic 2x2 recipes (joint/bong/vodnik/bulik/the_flask/syringe)
        val methodsCfg = runCatching { MethodsConfigLoader(this).load() }.getOrElse { t ->
            logger.warning("Failed to load methods.yml: ${t.message}")
            MethodsConfigLoader(this).load()
        }
        
        // DrugsUseListenerV2 будет зарегистрирован после создания CropItemFactory
        val consumePdc = ConsumePdc(this)
        val methodItems = MethodItemFactory(this, items, consumePdc, methodsCfg)
        methodItemFactory = methodItems
        val consumeService = ConsumeService(this, items, index, drugsV2, methodsCfg)
        val bulik = BulikBrewingManager(this, items, methodsCfg, consumePdc, consumeService, methodItems)
        server.pluginManager.registerEvents(bulik, this)
        // CraftingListener для динамических крафтов (joint/bong/bulik/etc)
        server.pluginManager.registerEvents(CraftingListener(this, items, index, consumePdc, methodsCfg, methodItems, cropItemFactory), this)
        server.pluginManager.registerEvents(AntiExploitListener(consumePdc, msg("methodItemNoPlace")), this)
        server.pluginManager.registerEvents(
            InteractListener(this, items, index, drugsV2, methodsCfg, consumePdc, methodItems, consumeService, bulik),
            this
        )
        vodnikManager = PlaceableVodnikManager(this, items, methodsCfg, consumePdc, methodItems, consumeService, placedRepoV2).also {
            server.pluginManager.registerEvents(it, this)
            it.start()
        }

        val custom = CustomEffectEngineV2(this, drugsV2)
        server.pluginManager.registerEvents(custom, this)
        custom.start()
        menuV2 = MenuGuiV2(this, items, drugsV2)
        server.pluginManager.registerEvents(menuV2, this)
        val menuCfg = DrugsMenuConfigLoader(this).load()
        drugsMenuGui = DrugsMenuGui(this, items, drugsV2, menuCfg)
        server.pluginManager.registerEvents(drugsMenuGui, this)

        val md = MdCommand(this)
        getCommand("md")?.setExecutor(md)
        getCommand("md")?.tabCompleter = md
        // Register /drugs and aliases (лекарства, лекарства, котики) for main menu
        val drugsCmd = DrugsCommand(this)
        getCommand("drugs")?.setExecutor(drugsCmd)
        getCommand("drugs")?.tabCompleter = drugsCmd
        // Aliases are registered automatically via plugin.yml
        
        // Register /mixingnaming command for mixing station naming
        val mixingNamingCmd = me.manulcraft.manuldrugs.commands.MixingNamingCommand(this)
        getCommand("mixingnaming")?.setExecutor(mixingNamingCmd)
        getCommand("mixingnaming")?.tabCompleter = mixingNamingCmd
        
        // Register /крафты and /recipes commands for crafts menu
        val craftsCmd = me.manulcraft.manuldrugs.commands.CraftsCommand(this)
        getCommand("крафты")?.setExecutor(craftsCmd)
        getCommand("крафты")?.tabCompleter = craftsCmd
        getCommand("recipes")?.setExecutor(craftsCmd)
        getCommand("recipes")?.tabCompleter = craftsCmd
        // Aliases are registered automatically via plugin.yml
        
        // Register /pipi command
        val pipiCmd = me.manulcraft.manuldrugs.commands.PipiCommand(this)
        getCommand("pipi")?.setExecutor(pipiCmd)
        getCommand("pipi")?.tabCompleter = pipiCmd
        // Aliases are registered automatically via plugin.yml

        val tickSeconds = config.getInt("ui.tickSeconds", 1).coerceAtLeast(1)
        Bukkit.getScheduler().runTaskTimer(this, Runnable { drugsV2.tickAllOnline() }, 20L, 20L * tickSeconds)

        // Initialize crop system
        System.out.println("[ManulDrugs] [DEBUG] Starting initializeCropSystem()...")
        logger.info("Initializing crop system...")
        runCatching {
            initializeCropSystem()
            System.out.println("[ManulDrugs] [DEBUG] initializeCropSystem() completed")
            logger.info("Crop system initialized successfully")
        }.onFailure { t ->
            System.out.println("[ManulDrugs] [ERROR] Failed to initialize crop system: ${t.message}")
            t.printStackTrace()
            logger.warning("Failed to initialize crop system: ${t.message}")
            t.printStackTrace()
        }
        
        // Initialize recipe system
        runCatching {
            initializeRecipeSystem()
        }.onFailure { t ->
            logger.warning("Failed to initialize recipe system: ${t.message}")
            t.printStackTrace()
        }
        
        // Initialize integration services
        regionProtection = me.manulcraft.manuldrugs.v2.integration.RegionProtectionService(this)
        
        // Initialize machine placement cooldown manager
        machinePlacementCooldownManager = me.manulcraft.manuldrugs.v2.machines.MachinePlacementCooldownManager(this)
        
        // Initialize machines
        runCatching {
            initializeMachines()
        }.onFailure { t ->
            logger.warning("Failed to initialize machines: ${t.message}")
            t.printStackTrace()
        }
        
        // Initialize brick press system
        runCatching {
            initializeBrickPressSystem()
        }.onFailure { t ->
            logger.warning("Failed to initialize brick press system: ${t.message}")
            t.printStackTrace()
        }
        
        // Initialize mixing station system
        runCatching {
            initializeMixingStationSystem()
        }.onFailure { t ->
            logger.warning("Failed to initialize mixing station system: ${t.message}")
            t.printStackTrace()
        }
        
        // Initialize custom drug naming system
        runCatching {
            initializeCustomDrugNamingSystem()
        }.onFailure { t ->
            logger.warning("Failed to initialize custom drug naming system: ${t.message}")
            t.printStackTrace()
        }
        
        // Initialize cartel system
        runCatching {
            initializeCartelSystem()
            // Initialize creation GUI after cartel is initialized
            cartelManager?.let { manager ->
                val gui = CreationGui(this, items, manager)
                creationGui = gui
                server.pluginManager.registerEvents(gui, this)
            }
            // Initialize main menu GUI after cartel is initialized
            val mainMenuConfig = me.manulcraft.manuldrugs.v2.gui.MainMenuConfigLoader(this).load()
            val menuGui = me.manulcraft.manuldrugs.v2.gui.MainMenuGui(this, items, drugsV2, cartelManager, mainMenuConfig, growerRankManager)
            mainMenuGui = menuGui
            server.pluginManager.registerEvents(menuGui, this)
            // Register RanksMenuGui listener (it's created inside MainMenuGui)
            menuGui.ranksMenuGui?.let { server.pluginManager.registerEvents(it, this) }
        }.onFailure { t ->
            logger.warning("Failed to initialize cartel system: ${t.message}")
            t.printStackTrace()
        }
        
        // Initialize growbox system
        runCatching {
            initializeGrowboxSystem()
        }.onFailure { t ->
            logger.warning("Failed to initialize growbox system: ${t.message}")
            t.printStackTrace()
        }
        
        // Register GUI listeners
        runCatching {
            server.pluginManager.registerEvents(me.manulcraft.manuldrugs.v2.gui.CheatMenuListener(), this)
            server.pluginManager.registerEvents(me.manulcraft.manuldrugs.v2.gui.GuideMenuListener(), this)
        }.onFailure { t ->
            logger.warning("Failed to register GUI listeners: ${t.message}")
            t.printStackTrace()
        }
        
        // Register chemical suit listener
        runCatching {
            server.pluginManager.registerEvents(me.manulcraft.manuldrugs.v2.machines.ChemicalSuitListener(this), this)
        }.onFailure { t ->
            logger.warning("Failed to register chemical suit listener: ${t.message}")
            t.printStackTrace()
        }
        
        // Register machine protection listener (hoppers, pistons)
        runCatching {
            server.pluginManager.registerEvents(me.manulcraft.manuldrugs.v2.machines.MachineProtectionListener(this), this)
        }.onFailure { t ->
            logger.warning("Failed to register machine protection listener: ${t.message}")
            t.printStackTrace()
        }
        
        // Start ghost stand cleaner task
        runCatching {
            me.manulcraft.manuldrugs.v2.machines.GhostStandCleaner(this).start()
        }.onFailure { t ->
            logger.warning("Failed to start ghost stand cleaner: ${t.message}")
            t.printStackTrace()
        }


        logger.info("Loaded items=${items.size()}, substances(v2)=${cfg.substances.size}")
        
        // Градиентное сообщение при запуске
        val banner = "&x&6&3&C&5&5&2&l-&x&5&B&B&C&4&B&l-&x&5&2&B&3&4&4&l-&x&4&A&A&A&3&E&l-&x&4&1&A&1&3&7&l-&x&3&9&9&8&3&0&l-&x&3&1&8&F&2&9&l-&x&2&8&8&6&2&2&l-&x&2&0&7&D&1&C&l-&x&1&7&7&4&1&5&l-&x&0&F&6&B&0&E&l-&x&1&7&7&4&1&5&l-&x&2&0&7&D&1&C&l-&x&2&8&8&6&2&2&l-&x&3&1&8&F&2&9&l-&x&3&9&9&8&3&0&l-" +
                "&x&4&A&A&A&3&E&lM&x&5&2&B&3&4&4&lA&x&5&B&B&C&4&B&lN&x&6&3&C&5&5&2&lU&x&5&B&B&D&4&C&lL &x&4&C&A&C&3&F&lD&x&4&4&A&4&3&9&lR&x&3&D&9&C&3&3&lU&x&3&5&9&4&2&D&lG&x&2&E&8&C&2&7&lS &x&1&E&7&B&1&A&lv&x&1&7&7&3&1&4&l1&x&0&F&6&B&0&E&l.&x&1&7&7&4&1&5&l0&x&2&0&7&D&1&C&l.&x&2&8&8&6&2&2&l0" +
                "&x&3&9&9&8&3&0&l-&x&4&1&A&1&3&7&l-&x&4&A&A&A&3&E&l-&x&5&2&B&3&4&4&l-&x&5&B&B&C&4&B&l-&x&6&3&C&5&5&2&l-&x&5&B&B&C&4&B&l-&x&5&2&B&3&4&4&l-&x&4&A&A&A&3&E&l-&x&4&1&A&1&3&7&l-&x&3&9&9&8&3&0&l-&x&3&1&8&F&2&9&l-&x&2&8&8&6&2&2&l-&x&2&0&7&D&1&C&l-&x&1&7&7&4&1&5&l-&x&0&F&6&B&0&E&l-"
        Bukkit.getConsoleSender().sendMessage(Color.cc(banner))
        Bukkit.getConsoleSender().sendMessage(Color.cc("&e&lManulDrugs &7v1.0.0 &7by &e&lovernull &7https://manulcraft.ru"))
        logger.info("Enabled.")
    }

    override fun onDisable() {
        runCatching { exportService?.stop() }
        exportService = null
        // Сохраняем данные всех игроков перед выключением
        if (::drugsV2.isInitialized) {
            try {
                drugsV2.saveAllStates()
            } catch (e: Exception) {
                logger.warning("Failed to save all player states on disable: ${e.message}")
            }
        }
        
        runCatching { vodnikManager?.shutdown(dropItems = true) }
        runCatching { drugCauldronManager?.shutdown() }
        runCatching { labFurnaceManager?.shutdown() }
        runCatching { laboratoryManager?.shutdown() }
        runCatching { crystalSynthesizerManager?.shutdown() }
        runCatching { dryerManager?.shutdown() }
        runCatching { mixingStationManager?.shutdown() }
        runCatching { brickPressManager?.saveAll() }
        runCatching { growboxManager?.saveAll() }
        runCatching { dryingTableManager?.saveAll() }
        runCatching { hashishPressManager?.saveAll() }
        runCatching { cartelManager?.saveAll() } // Сохраняем данные картеля (включая ранги гроверов)
        runCatching { cropManager?.shutdown() } // Сохраняем все данные культур перед выключением
        try { placedRepoV2.close() } catch (_: Throwable) {}
        try { repoV2.close() } catch (_: Throwable) {}
        
        // Отключаем Telegram handler при выключении плагина
        telegramLogHandler?.let { handler ->
            logger.removeHandler(handler)
            handler.close()
        }
        
        // Останавливаем прослушивание команд из Telegram
        telegramBotListener?.stop()
    }

    private fun saveResourceIfMissing(name: String) {
        val out = dataFolder.resolve(name)
        if (!out.exists()) saveResource(name, false)
    }
    
    private fun initializeCropSystem() {
        // Load crops registry
        cropsRegistry = CropsRegistry.load(this, null, logger)
        if (cropsRegistry == null) {
            logger.warning("Failed to load crops registry")
            return
        }
        
        // Create crop configs
        cropConfigs = cropsRegistry!!.all().associate { def ->
            def.id to CropConfig(def)
        }
        
        // Create item factory
        cropItemFactory = CropItemFactory(this, items)
        
        // Регистрируем DrugsUseListenerV2 после создания CropItemFactory для поддержки качеств
        val methodsCfg = runCatching { MethodsConfigLoader(this).load() }.getOrNull()
        server.pluginManager.registerEvents(DrugsUseListenerV2(items, substanceIndexV2!!, drugsV2, methodsCfg, cropItemFactory), this)
        
        // Защита предметов плагина от использования в крафте и размещении
        server.pluginManager.registerEvents(me.manulcraft.manuldrugs.v2.consume.PluginItemProtectionListener(this, items), this)
        
        // Create WorldGuard hook
        worldGuardHook = WorldGuardHook(this)
        
        // Create crop manager
        cropManager = CropManager(
            plugin = this,
            cropConfigs = cropConfigs,
            cropsRegistry = cropsRegistry!!,
            getCropConfig = { id -> cropConfigs[id.lowercase()] },
            findCropByMaterial = { material ->
                cropsRegistry!!.cropIdsForMaterial(material).firstOrNull()?.let { cropConfigs[it] }
            },
            randomQuality = { config -> cropItemFactory!!.randomQuality(config) },
            createRegistryItem = { id, quality, amount, russian ->
                cropItemFactory!!.createRegistryItem(id, quality, amount, russian)
            },
            isRussian = { config.getString("language", "ru") == "ru" },
            isDebug = { config.getBoolean("plugin.debug", false) }
        )
        
        // Create crop listener
        val cropListener = CropListener(
            plugin = this,
            cropManager = cropManager!!,
            cropConfigs = cropConfigs,
            findCropBySeedItemId = { id ->
                cropsRegistry!!.findBySeedItemId(id)?.let { cropConfigs[it.id] }
            },
            findCropByMaterial = { material ->
                cropsRegistry!!.cropIdsForMaterial(material).firstOrNull()?.let { cropConfigs[it] }
            },
            findCropByCropItemId = { id ->
                cropConfigs.values.firstOrNull { it.getItems()?.cropItemId?.equals(id, ignoreCase = true) == true }
            },
            findCropByJointItemId = { id ->
                cropConfigs.values.firstOrNull { it.getItems()?.jointItemId?.equals(id, ignoreCase = true) == true }
            },
            getItemId = { stack -> items.readId(stack) },
            normalizeSimpleId = { id -> id.lowercase() },
            createRegistryItem = { id, quality, amount, russian ->
                cropItemFactory!!.createRegistryItem(id, quality, amount, russian)
            },
            getQuality = { stack -> cropItemFactory!!.getQuality(stack) },
            createSeedItem = { config, russian ->
                cropItemFactory!!.createSeedItem(config, russian)
            },
            createCropItem = { config, russian, quality ->
                cropItemFactory!!.createCropItem(config, russian, quality)
            },
            createDriedItem = { config, russian, quality ->
                cropItemFactory!!.createDriedItem(config, russian, quality)
            },
            createJointItem = { config, russian, recipeType, quality ->
                cropItemFactory!!.createJointItem(config, russian, recipeType, quality)
            },
            isRussian = { config.getString("language", "ru") == "ru" },
            isDebug = { config.getBoolean("plugin.debug", false) },
            getMessage = { key -> msg(key) },
            getRawMessage = { key ->
                // Get raw message without prefix for ActionBar
                val raw = messages.get(key)
                raw.replace(Regex("§[0-9a-fk-or]"), "") // Remove color codes for ActionBar
            },
            worldGuardHook = worldGuardHook!!
        )
        
        server.pluginManager.registerEvents(cropListener, this)
        cropManager!!.startTask()
        
        logger.info("Loaded ${cropConfigs.size} crop types")
        
        // Регистрируем крафты из crafts.yml (динамический подход через события)
        logger.info("Initializing crafts from crafts.yml...")
        
        runCatching {
            val crafts = CraftsConfigLoader(this).load()
            logger.info("crafts.yml: loaded ${crafts.crafts.size} craft definitions")
            
            // Регистрируем динамический обработчик крафтов
            val craftsListener = CraftsListener(
                this,
                items,
                crafts,
                cropItemFactory,
                substanceIndexV2,
                methodItemFactory,
                isRussian = { config.getString("language", "ru") == "ru" }
            )
            server.pluginManager.registerEvents(craftsListener, this)
            
            // Регистрируем крафт косяка через ShapedRecipe (2x2: бумага в 0,1, шишки в 2,3)
            if (substanceIndexV2 != null && methodItemFactory != null && cropItemFactory != null) {
                logger.info("[ManulDrugs] Регистрируем JointCraftRegistrar...")
                System.out.println("[ManulDrugs] Регистрируем JointCraftRegistrar...")
                val jointCraftRegistrar = JointCraftRegistrar(
                    this,
                    items,
                    substanceIndexV2,
                    methodItemFactory,
                    cropItemFactory
                )
                server.pluginManager.registerEvents(jointCraftRegistrar, this)
                logger.info("[ManulDrugs] JointCraftRegistrar зарегистрирован как слушатель событий")
                System.out.println("[ManulDrugs] JointCraftRegistrar зарегистрирован как слушатель событий")
                org.bukkit.Bukkit.getScheduler().runTask(this, Runnable {
                    logger.info("[ManulDrugs] Вызываем register() для JointCraftRegistrar...")
                    System.out.println("[ManulDrugs] Вызываем register() для JointCraftRegistrar...")
                    jointCraftRegistrar.register()
                })
            } else {
                logger.warning("[ManulDrugs] Не удалось зарегистрировать JointCraftRegistrar: substanceIndexV2=${substanceIndexV2 != null}, methodItemFactory=${methodItemFactory != null}, cropItemFactory=${cropItemFactory != null}")
                System.out.println("[ManulDrugs] Не удалось зарегистрировать JointCraftRegistrar")
            }
            
            // Регистрируем крафт сигареты через ShapedRecipe (2x2: бумага в 0,1, табак в 2,3)
            if (substanceIndexV2 != null && methodItemFactory != null && cropItemFactory != null) {
                logger.info("[ManulDrugs] Регистрируем CigaretteCraftRegistrar...")
                System.out.println("[ManulDrugs] Регистрируем CigaretteCraftRegistrar...")
                val cigaretteCraftRegistrar = CigaretteCraftRegistrar(
                    this,
                    items,
                    substanceIndexV2,
                    methodItemFactory,
                    cropItemFactory
                )
                server.pluginManager.registerEvents(cigaretteCraftRegistrar, this)
                logger.info("[ManulDrugs] CigaretteCraftRegistrar зарегистрирован как слушатель событий")
                System.out.println("[ManulDrugs] CigaretteCraftRegistrar зарегистрирован как слушатель событий")
                org.bukkit.Bukkit.getScheduler().runTask(this, Runnable {
                    logger.info("[ManulDrugs] Вызываем register() для CigaretteCraftRegistrar...")
                    System.out.println("[ManulDrugs] Вызываем register() для CigaretteCraftRegistrar...")
                    cigaretteCraftRegistrar.register()
                })
            } else {
                logger.warning("[ManulDrugs] Не удалось зарегистрировать CigaretteCraftRegistrar: substanceIndexV2=${substanceIndexV2 != null}, methodItemFactory=${methodItemFactory != null}, cropItemFactory=${cropItemFactory != null}")
                System.out.println("[ManulDrugs] Не удалось зарегистрировать CigaretteCraftRegistrar")
            }
            
            // Регистрируем крафт булика через ShapedRecipe (слот 1: ляпка гашиша, слот 2: пустой булик, слот 3: сигарета)
            val consumePdcForBulik = ConsumePdc(this)
            if (substanceIndexV2 != null && methodItemFactory != null && cropItemFactory != null) {
                logger.info("[ManulDrugs] Регистрируем BulikCraftRegistrar...")
                System.out.println("[ManulDrugs] Регистрируем BulikCraftRegistrar...")
                val bulikCraftRegistrar = BulikCraftRegistrar(
                    this,
                    items,
                    substanceIndexV2,
                    methodItemFactory,
                    cropItemFactory,
                    consumePdcForBulik
                )
                server.pluginManager.registerEvents(bulikCraftRegistrar, this)
                logger.info("[ManulDrugs] BulikCraftRegistrar зарегистрирован как слушатель событий")
                System.out.println("[ManulDrugs] BulikCraftRegistrar зарегистрирован как слушатель событий")
                org.bukkit.Bukkit.getScheduler().runTask(this, Runnable {
                    logger.info("[ManulDrugs] Вызываем register() для BulikCraftRegistrar...")
                    System.out.println("[ManulDrugs] Вызываем register() для BulikCraftRegistrar...")
                    bulikCraftRegistrar.register()
                })
            } else {
                logger.warning("[ManulDrugs] Не удалось зарегистрировать BulikCraftRegistrar: substanceIndexV2=${substanceIndexV2 != null}, methodItemFactory=${methodItemFactory != null}, cropItemFactory=${cropItemFactory != null}")
                System.out.println("[ManulDrugs] Не удалось зарегистрировать BulikCraftRegistrar")
            }
            
            // Регистрируем крафт шприца с героином через ShapelessRecipe (героин + пустой шприц)
            val consumePdcForSyringe = ConsumePdc(this)
            if (substanceIndexV2 != null && methodItemFactory != null && cropItemFactory != null) {
                logger.info("[ManulDrugs] Регистрируем SyringeCraftRegistrar...")
                System.out.println("[ManulDrugs] Регистрируем SyringeCraftRegistrar...")
                val syringeCraftRegistrar = SyringeCraftRegistrar(
                    this,
                    items,
                    substanceIndexV2,
                    methodItemFactory,
                    cropItemFactory,
                    consumePdcForSyringe
                )
                server.pluginManager.registerEvents(syringeCraftRegistrar, this)
                logger.info("[ManulDrugs] SyringeCraftRegistrar зарегистрирован как слушатель событий")
                System.out.println("[ManulDrugs] SyringeCraftRegistrar зарегистрирован как слушатель событий")
                org.bukkit.Bukkit.getScheduler().runTask(this, Runnable {
                    logger.info("[ManulDrugs] Вызываем register() для SyringeCraftRegistrar...")
                    System.out.println("[ManulDrugs] Вызываем register() для SyringeCraftRegistrar...")
                    syringeCraftRegistrar.register()
                })
            } else {
                logger.warning("[ManulDrugs] Не удалось зарегистрировать SyringeCraftRegistrar: substanceIndexV2=${substanceIndexV2 != null}, methodItemFactory=${methodItemFactory != null}, cropItemFactory=${cropItemFactory != null}")
                System.out.println("[ManulDrugs] Не удалось зарегистрировать SyringeCraftRegistrar")
            }
            
            // Регистрируем обработчик качества для крафтов
            val qualityHandler = CraftsQualityHandler(
                this,
                items,
                cropItemFactory!!,
                crafts,
                isRussian = { config.getString("language", "ru") == "ru" }
            )
            server.pluginManager.registerEvents(qualityHandler, this)
            
            logger.info("Registered ${crafts.crafts.size} crafts from crafts.yml (dynamic)")
        }.onFailure { t ->
            logger.warning("Failed to register crafts: ${t.message}")
            t.printStackTrace()
        }
    }
    
    private fun initializeRecipeSystem() {
        // Load recipe registry
        recipeRegistry = RecipeRegistry.load(this, null, logger)
        if (recipeRegistry == null) {
            logger.warning("Failed to load recipe registry")
            return
        }
        
        // Parse TXT recipes first (source of truth)
        val txtParser = me.manulcraft.manuldrugs.v2.recipes.TxtRecipeParser(this, logger)
        val txtRecipes = txtParser.parseAll()
        logger.info("Parsed ${txtRecipes.size} recipes from TXT files")
        
        // Create recipe matcher with TXT parser
        recipeMatcher = RecipeMatcher(recipeRegistry!!, items, cropItemFactory!!, txtParser)
        
        // Create recipe registrar
        recipeRegistrar = RecipeRegistrar(this, items, cropItemFactory!!, recipeRegistry!!, isRussian = {
            config.getString("language", "ru") == "ru"
        })
        
        // Register recipes
        recipeRegistrar!!.registerAll()
        
        logger.info("Loaded ${recipeRegistry!!.all().size} recipes")
        
        // Initialize crafts menu GUI after recipe registry is loaded
        craftsMenuGui = me.manulcraft.manuldrugs.v2.gui.CraftsMenuGui(this, recipeRegistry!!, items)
        server.pluginManager.registerEvents(craftsMenuGui!!, this)
    }
    
    fun reloadRecipeSystem() {
        try {
            // Отменяем регистрацию старого crafts menu GUI
            val oldCraftsGui = craftsMenuGui
            if (oldCraftsGui != null) {
                org.bukkit.event.HandlerList.unregisterAll(oldCraftsGui)
            }
            
            // Перезагружаем реестр рецептов (используем существующий как previous на случай ошибки)
            val newRegistry = RecipeRegistry.load(this, recipeRegistry, logger)
            if (newRegistry == null) {
                logger.warning("Failed to reload recipe registry, keeping previous")
                return
            }
            
            // Parse TXT recipes first (source of truth)
            val txtParser = me.manulcraft.manuldrugs.v2.recipes.TxtRecipeParser(this, logger)
            val txtRecipes = txtParser.parseAll()
            logger.info("Parsed ${txtRecipes.size} recipes from TXT files")
            
            // Пересоздаем recipe matcher с новым реестром
            recipeMatcher = RecipeMatcher(newRegistry, items, cropItemFactory!!, txtParser)
            
            // Пересоздаем recipe registrar
            recipeRegistrar = RecipeRegistrar(this, items, cropItemFactory!!, newRegistry, isRussian = {
                config.getString("language", "ru") == "ru"
            })
            
            // Перерегистрируем рецепты (purgePluginRecipes вызывается внутри registerAll)
            recipeRegistrar!!.registerAll()
            
            // Обновляем recipeRegistry
            recipeRegistry = newRegistry
            
            logger.info("Reloaded ${recipeRegistry!!.all().size} recipes")
            
            // Пересоздаем crafts menu GUI
            craftsMenuGui = me.manulcraft.manuldrugs.v2.gui.CraftsMenuGui(this, recipeRegistry!!, items)
            server.pluginManager.registerEvents(craftsMenuGui!!, this)
            
        } catch (e: Exception) {
            logger.warning("Failed to reload recipe system: ${e.message}")
            e.printStackTrace()
            throw e
        }
    }
    
    private fun initializeMachines() {
        if (recipeMatcher == null || cropItemFactory == null) {
            logger.warning("Cannot initialize machines: missing dependencies")
            return
        }
        
        val isRussian = { config.getString("language", "ru") == "ru" }
        val getMessage = { key: String -> msg(key) }
        val getRawMessage = { key: String -> getRawMessage(key) }
        
        // Create DrugCauldronManager
        drugCauldronManager = DrugCauldronManager(
            plugin = this,
            items = items,
            cropItemFactory = cropItemFactory!!,
            recipeMatcher = recipeMatcher!!,
            isRussian = isRussian,
            getMessage = getMessage,
            getRawMessage = getRawMessage
        )
        server.pluginManager.registerEvents(drugCauldronManager!!, this)
        
        // Create LabFurnaceManager
        labFurnaceManager = LabFurnaceManager(
            plugin = this,
            recipeMatcher = recipeMatcher!!,
            isRussian = isRussian,
            getMessage = getMessage,
            getRawMessage = getRawMessage
        )
        server.pluginManager.registerEvents(labFurnaceManager!!, this)
        
        // Create LaboratoryManager
        laboratoryManager = LaboratoryManager(
            plugin = this,
            items = items,
            cropItemFactory = cropItemFactory!!,
            recipeMatcher = recipeMatcher!!,
            isRussian = isRussian,
            getMessage = getMessage,
            getRawMessage = getRawMessage
        )
        server.pluginManager.registerEvents(laboratoryManager!!, this)
        
        // Create CrystalSynthesizerManager
        crystalSynthesizerManager = CrystalSynthesizerManager(
            plugin = this,
            items = items,
            cropItemFactory = cropItemFactory!!,
            recipeMatcher = recipeMatcher!!,
            isRussian = isRussian,
            getMessage = getMessage,
            getRawMessage = getRawMessage
        )
        server.pluginManager.registerEvents(crystalSynthesizerManager!!, this)
        
        // Create DryerManager
        dryerManager = DryerManager(
            plugin = this,
            items = items,
            cropItemFactory = cropItemFactory!!,
            isRussian = isRussian,
            getMessage = getMessage,
            getRawMessage = getRawMessage
        )
        server.pluginManager.registerEvents(dryerManager!!, this)
        
        logger.info("Initialized all machines (Cauldron, LabFurnace, Laboratory, CrystalSynthesizer, Dryer)")
    }
    
    private fun initializeTelegramNotifications() {
        val enabled = config.getBoolean("telegram.enabled", false)
        if (!enabled) {
            logger.info("Telegram уведомления отключены")
            return
        }
        
        val botToken = config.getString("telegram.botToken") ?: ""
        val chatId = config.getString("telegram.chatId") ?: ""
        
        if (botToken.isEmpty() || chatId.isEmpty()) {
            logger.warning("Telegram уведомления включены, но botToken или chatId не настроены!")
            return
        }
        
        telegramNotifier = TelegramNotifier(botToken, chatId)
        telegramLogHandler = TelegramLogHandler(telegramNotifier, name)
        
        // Добавляем handler к logger'у плагина
        telegramLogHandler?.let { logger.addHandler(it) }
        
        logger.info("Telegram уведомления включены (бот: ${botToken.take(10)}..., chat: $chatId)")
        
        // Инициализируем прослушивание команд из Telegram, если включено
        val commandsEnabled = config.getBoolean("telegram.commandsEnabled", false)
        if (commandsEnabled) {
            telegramBotListener = TelegramBotListener(botToken, chatId, this)
            telegramBotListener?.start()
            logger.info("Telegram команды включены - теперь можно выполнять команды сервера через бота")
        }
        
        // Отправляем тестовое сообщение (форматируем как обычное сообщение, не как лог)
        Bukkit.getScheduler().runTaskAsynchronously(this, Runnable {
            val testMessage = buildString {
                append("<b>ManulDrugs запущен</b>\n\n")
                append("Telegram уведомления успешно активированы!\n")
                append("Теперь все WARN и ERROR логи будут отправляться в этот чат.")
                if (commandsEnabled) {
                    append("\n\n")
                    append("<b>Команды включены!</b>\n")
                    append("Теперь вы можете выполнять команды сервера, отправляя их боту.\n")
                    append("Например: <code>/list</code> или <code>/say Привет</code>")
                }
            }
            telegramNotifier?.sendMessage(testMessage)
        })
    }
    
    private fun initializeCartelSystem() {
        val repository = CartelRepository(this)
        cartelManager = CartelManager(this, repository, drugsConfigV2)
        
            val cartelListener = CartelListener(this, cartelManager!!)
            server.pluginManager.registerEvents(cartelListener, this)
            
        // Регистрируем PlaceholderAPI расширение (используя рефлексию)
        try {
            if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
                val expansion = GrowerPlaceholders(this)
                if (expansion.register()) {
                    logger.info("PlaceholderAPI расширение успешно зарегистрировано!")
                } else {
                    logger.info("PlaceholderAPI найден, но расширение не удалось зарегистрировать")
                }
            } else {
                logger.info("PlaceholderAPI не найден, плейсхолдеры недоступны")
            }
        } catch (e: Exception) {
            logger.info("PlaceholderAPI недоступен, плейсхолдеры не будут зарегистрированы: ${e.message}")
        }
    }
    
    private fun initializeGrowboxSystem() {
        if (cartelManager == null) {
            logger.warning("Cartel system not initialized, growbox system will have limited functionality")
            return
        }
        
        growboxManager = me.manulcraft.manuldrugs.v2.crops.growbox.GrowboxManager(this, items, cropItemFactory, worldGuardHook!!)
        // GrowboxManager loads chunks on initialization, no need to call loadAll()
        
        dryingTableManager = me.manulcraft.manuldrugs.v2.crops.growbox.DryingTableManager(this, items, cropItemFactory!!)
        dryingTableManager?.loadAll() // Загружаем сохраненные столы сушки
        
        growerRankManager = me.manulcraft.manuldrugs.v2.crops.growbox.GrowerRankManager(this, cartelManager!!)
        
        hashishPressManager = me.manulcraft.manuldrugs.v2.crops.growbox.HashishPressManager(this, items, growerRankManager, cropItemFactory!!)
        hashishPressManager?.loadAll() // Загружаем сохраненные прессы
        
        // GrowboxListener не требуется, так как GrowboxManager уже является Listener
        // GrowboxManager обрабатывает все события напрямую (зарегистрирован в конструкторе)
        // GrowboxManager уже зарегистрирован как Listener в своем конструкторе через Bukkit.getPluginManager().registerEvents(this, plugin)
        
        // Регистрируем listener для пресса для гашиша
        val pressManagerForListener = hashishPressManager
        if (pressManagerForListener != null) {
            val hashishPressListener = me.manulcraft.manuldrugs.v2.crops.growbox.HashishPressListener(
                this,
                items,
                pressManagerForListener
            )
            server.pluginManager.registerEvents(hashishPressListener, this)
        }
        
        logger.info("Initialized growbox system")
        
            // Запускаем задачу проверки заказов (раз в час по умолчанию)
            val checkIntervalHours = config.getInt("cartel.orderCheckInterval", 1).coerceAtLeast(1)
            val checkIntervalTicks = checkIntervalHours * 60 * 60 * 20L // часы -> тики
            
            Bukkit.getScheduler().runTaskTimer(this, Runnable {
                cartelManager?.checkAndGenerateOrders()
            }, checkIntervalTicks, checkIntervalTicks)
            
            // Запускаем задачу проверки просроченных лицензий (раз в день)
            val licenseCheckIntervalHours = 24
            val licenseCheckIntervalTicks = licenseCheckIntervalHours * 60 * 60 * 20L
            
            Bukkit.getScheduler().runTaskTimer(this, Runnable {
                cartelManager?.checkAndRemoveExpiredLicenses()
            }, licenseCheckIntervalTicks, licenseCheckIntervalTicks)
            
            logger.info("Initialized cartel system (order check interval: $checkIntervalHours hour(s), license check: daily)")
    }
    
    private fun initializeBrickPressSystem() {
        
        brickPressManager = me.manulcraft.manuldrugs.v2.machines.BrickPressManager(this, items, cropItemFactory!!)
        brickPressManager?.loadAll() // Загружаем сохраненные прессы
        
        val brickPressListener = me.manulcraft.manuldrugs.v2.machines.BrickPressListener(
            this,
            items,
            brickPressManager!!
        )
        
        server.pluginManager.registerEvents(brickPressListener, this)
        
        logger.info("Initialized brick press system")
    }
    
    private fun initializeMixingStationSystem() {
        if (recipeMatcher == null || cropItemFactory == null) {
            logger.warning("Cannot initialize mixing station: missing dependencies")
            return
        }
        
        val isRussian = { config.getString("language", "ru") == "ru" }
        val getMessage = { key: String -> msg(key) }
        val getRawMessage = { key: String -> getRawMessage(key) }
        
        mixingStationManager = me.manulcraft.manuldrugs.v2.machines.MixingStationManager(
            plugin = this,
            items = items,
            cropItemFactory = cropItemFactory!!,
            isRussian = isRussian,
            getMessage = getMessage,
            getRawMessage = getRawMessage
        )
        server.pluginManager.registerEvents(mixingStationManager!!, this)
        
        logger.info("Initialized mixing station system")
    }
    
    private fun initializeCustomDrugNamingSystem() {
        customDrugNamingManager = me.manulcraft.manuldrugs.v2.machines.CustomDrugNamingManager(this)
        server.pluginManager.registerEvents(customDrugNamingManager!!, this)
        
        logger.info("Initialized custom drug naming system")
    }
}
