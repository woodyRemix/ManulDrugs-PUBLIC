package me.manulcraft.manuldrugs.v2.crops

import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin

/**
 * WorldGuard wrapper that uses direct API calls when WorldGuard is available.
 * Falls back gracefully if WorldGuard is not present.
 * 
 * Uses compile-time dependency on WorldGuard API for type safety,
 * but still checks for WorldGuard at runtime.
 */
class WorldGuardHook(private val plugin: Plugin) {
    companion object {
        const val BYPASS_PERMISSION = "manuldrugs.wg.bypass"
    }

    private var present: Boolean
    private var worldGuard: Any? // WorldGuard instance
    private var wgPlugin: Any? // WorldGuardPlugin instance
    private var regionContainer: Any? // RegionContainer
    private var wrapPlayerMethod: java.lang.reflect.Method?
    private var adaptLocationMethod: java.lang.reflect.Method?
    private var testStateMethod: java.lang.reflect.Method?
    private var createQueryMethod: java.lang.reflect.Method?
    private var getApplicableRegionsMethod: java.lang.reflect.Method?
    private var flagBuild: Any?
    private var flagInteract: Any?

    init {
        var wg: Any? = null
        var wgP: Any? = null
        var rc: Any? = null
        var wrapP: java.lang.reflect.Method? = null
        var adaptL: java.lang.reflect.Method? = null
        var testS: java.lang.reflect.Method? = null
        var createQ: java.lang.reflect.Method? = null
        var getAppReg: java.lang.reflect.Method? = null
        var fBuild: Any? = null
        var fInteract: Any? = null
        var ok = false
        
        try {
            // Try to use direct API calls if available
            plugin.logger.info("WorldGuardHook: Initializing...")
            val wgPluginInstance = plugin.server.pluginManager.getPlugin("WorldGuard")
            plugin.logger.info("WorldGuardHook: WorldGuard plugin instance: ${wgPluginInstance != null}, enabled: ${wgPluginInstance?.isEnabled}")
            if (wgPluginInstance != null && wgPluginInstance.isEnabled) {
                val wgPluginClass = Class.forName("com.sk89q.worldguard.bukkit.WorldGuardPlugin")
                plugin.logger.info("WorldGuardHook: WorldGuardPlugin class found: ${wgPluginClass != null}")
                if (wgPluginClass.isInstance(wgPluginInstance)) {
                    plugin.logger.info("WorldGuardHook: Plugin instance is WorldGuardPlugin")
                    wgP = wgPluginInstance
                    
                    val worldGuardClass = Class.forName("com.sk89q.worldguard.WorldGuard")
                    val getInstanceMethod = worldGuardClass.getMethod("getInstance")
                    wg = getInstanceMethod.invoke(null)
                    
                    val platformMethod = worldGuardClass.getMethod("getPlatform")
                    val platform = platformMethod.invoke(wg)
                    val getRegionContainerMethod = platform.javaClass.getMethod("getRegionContainer")
                    rc = getRegionContainerMethod.invoke(platform)
                    
                    try {
                        plugin.logger.info("WorldGuardHook: Attempting to get methods...")
                        
                        // Используем уже полученный regionContainer для получения класса
                        if (rc != null) {
                            val regionContainerClass = rc.javaClass
                            createQ = regionContainerClass.getMethod("createQuery")
                            plugin.logger.info("WorldGuardHook: createQuery method found: ${createQ != null}")
                            
                            // Создаем query для получения класса RegionQuery
                            val query = createQ.invoke(rc)
                            val regionQueryClass = query.javaClass
                            
                            val bukkitAdapterClass = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter")
                            
                            wrapP = wgPluginClass.getMethod("wrapPlayer", Player::class.java)
                            plugin.logger.info("WorldGuardHook: wrapPlayer method found: ${wrapP != null}")
                            
                            // Пробуем разные методы для преобразования Location
                            // В WorldEdit 7 основной метод adapt(Location)
                            adaptL = try {
                                bukkitAdapterClass.getMethod("adapt", Location::class.java)
                            } catch (e0: NoSuchMethodException) {
                                try {
                                    bukkitAdapterClass.getMethod("asLocation", Location::class.java)
                                } catch (e1: NoSuchMethodException) {
                                    try {
                                        // Пробуем asBlockVector3
                                        bukkitAdapterClass.getMethod("asBlockVector3", Location::class.java)
                                    } catch (e2: NoSuchMethodException) {
                                        try {
                                            // Пробуем asBlockVector
                                            bukkitAdapterClass.getMethod("asBlockVector", Location::class.java)
                                        } catch (e3: NoSuchMethodException) {
                                            try {
                                                // Пробуем toVector
                                                bukkitAdapterClass.getMethod("toVector", Location::class.java)
                                            } catch (e4: NoSuchMethodException) {
                                                plugin.logger.warning("WorldGuardHook: Could not find adaptLocation method. Available methods: ${bukkitAdapterClass.methods.filter { it.parameterCount == 1 && it.parameterTypes[0] == Location::class.java }.joinToString { it.name }}")
                                                null
                                            }
                                        }
                                    }
                                }
                            }
                            plugin.logger.info("WorldGuardHook: adaptLocation method found: ${adaptL != null}, method name: ${adaptL?.name}")
                            
                            // Пробуем найти метод testState с правильными параметрами
                            val testMethods = regionQueryClass.methods.filter { 
                                it.name == "testState" && it.parameterCount == 3
                            }
                            if (testMethods.isNotEmpty()) {
                                testS = testMethods[0]
                                plugin.logger.info("WorldGuardHook: testState method found: ${testS != null}, signature: ${testS?.parameterTypes?.joinToString { it.simpleName }}")
                            } else {
                                plugin.logger.warning("WorldGuardHook: testState method not found. Available methods: ${regionQueryClass.methods.filter { it.name.contains("test") || it.name.contains("State") }.joinToString { it.name }}")
                            }
                            
                            // Пробуем найти метод getApplicableRegions
                            val getAppMethods = regionQueryClass.methods.filter { 
                                it.name == "getApplicableRegions" && it.parameterCount == 1
                            }
                            if (getAppMethods.isNotEmpty()) {
                                getAppReg = getAppMethods[0]
                                plugin.logger.info("WorldGuardHook: getApplicableRegions method found: ${getAppReg != null}, signature: ${getAppReg?.parameterTypes?.joinToString { it.simpleName }}")
                            } else {
                                plugin.logger.warning("WorldGuardHook: getApplicableRegions method not found. Available methods: ${regionQueryClass.methods.filter { it.name.contains("Region") || it.name.contains("Applicable") }.joinToString { it.name }}")
                            }
                            
                            // Пробуем получить класс Flags через classloader WorldGuard плагина
                            try {
                                val flagsClass = if (wgP != null) {
                                    wgP.javaClass.classLoader.loadClass("com.sk89q.worldguard.protection.flags.Flags")
                                } else {
                                    Class.forName("com.sk89q.worldguard.protection.flags.Flags")
                                }
                                fBuild = flagsClass.getField("BUILD").get(null)
                                fInteract = flagsClass.getField("INTERACT").get(null)
                                plugin.logger.info("WorldGuardHook: Flags found: BUILD=${fBuild != null}, INTERACT=${fInteract != null}")
                            } catch (e: Exception) {
                                plugin.logger.warning("WorldGuardHook: Failed to get Flags: ${e.message}")
                            }
                            
                            // Проверяем, что все методы были успешно получены
                            if (wrapP != null && adaptL != null && testS != null && createQ != null && getAppReg != null && fBuild != null && fInteract != null) {
                                ok = true
                                plugin.logger.info("WorldGuardHook: Successfully initialized all methods")
                            } else {
                                plugin.logger.warning("WorldGuardHook: Some methods failed to initialize: wrapP=${wrapP != null}, adaptL=${adaptL != null}, testS=${testS != null}, createQ=${createQ != null}, getAppReg=${getAppReg != null}, fBuild=${fBuild != null}, fInteract=${fInteract != null}")
                            }
                        } else {
                            plugin.logger.warning("WorldGuardHook: regionContainer is null, cannot get methods")
                        }
                    } catch (e: Exception) {
                        plugin.logger.warning("WorldGuardHook: Failed to get methods: ${e.message}")
                        e.printStackTrace()
                        ok = false
                    }
                }
            }
        } catch (e: Exception) {
            // WorldGuard classes not available at runtime
            plugin.logger.warning("WorldGuardHook: Exception during initialization: ${e.message}")
            e.printStackTrace()
            ok = false
        }
        
        this.present = ok
        this.worldGuard = wg
        this.wgPlugin = wgP
        this.regionContainer = rc
        this.wrapPlayerMethod = wrapP
        this.adaptLocationMethod = adaptL
        this.testStateMethod = testS
        this.createQueryMethod = createQ
        this.getApplicableRegionsMethod = getAppReg
        this.flagBuild = fBuild
        this.flagInteract = fInteract
        
        plugin.logger.info("WorldGuardHook: Initialization complete. present=$present, worldGuard=${worldGuard != null}, wgPlugin=${wgPlugin != null}, regionContainer=${regionContainer != null}, wrapPlayerMethod=${wrapPlayerMethod != null}, adaptLocationMethod=${adaptLocationMethod != null}, testStateMethod=${testStateMethod != null}, createQueryMethod=${createQueryMethod != null}")
    }

    private fun allowIfMissing(player: Player?, loc: Location?): Boolean {
        val result = !present || player == null || loc == null || 
               worldGuard == null || wgPlugin == null || regionContainer == null ||
               wrapPlayerMethod == null || adaptLocationMethod == null || 
               testStateMethod == null || createQueryMethod == null
        if (result) {
            plugin.logger.info("WorldGuard allowIfMissing: present=$present, player=${player != null}, loc=${loc != null}, worldGuard=${worldGuard != null}, wgPlugin=${wgPlugin != null}, regionContainer=${regionContainer != null}, wrapPlayerMethod=${wrapPlayerMethod != null}, adaptLocationMethod=${adaptLocationMethod != null}, testStateMethod=${testStateMethod != null}, createQueryMethod=${createQueryMethod != null}")
        }
        return result
    }

    private fun tryReinitialize() {
        if (present) return // Уже инициализировано
        
        plugin.logger.info("WorldGuardHook: Attempting to reinitialize methods...")
        try {
            val wgPluginInstance = plugin.server.pluginManager.getPlugin("WorldGuard")
            if (wgPluginInstance != null && wgPluginInstance.isEnabled) {
                val wgPluginClass = Class.forName("com.sk89q.worldguard.bukkit.WorldGuardPlugin")
                if (wgPluginClass.isInstance(wgPluginInstance)) {
                    if (wgPlugin == null) {
                        wgPlugin = wgPluginInstance
                    }
                    
                    if (worldGuard == null) {
                        val worldGuardClass = Class.forName("com.sk89q.worldguard.WorldGuard")
                        val getInstanceMethod = worldGuardClass.getMethod("getInstance")
                        worldGuard = getInstanceMethod.invoke(null)
                    }
                    
                    if (regionContainer == null && worldGuard != null) {
                        val platformMethod = worldGuard!!.javaClass.getMethod("getPlatform")
                        val platform = platformMethod.invoke(worldGuard)
                        val getRegionContainerMethod = platform.javaClass.getMethod("getRegionContainer")
                        regionContainer = getRegionContainerMethod.invoke(platform)
                    }
                    
                    // Пытаемся получить методы
                    if (wrapPlayerMethod == null) {
                        wrapPlayerMethod = wgPluginClass.getMethod("wrapPlayer", Player::class.java)
                        plugin.logger.info("WorldGuardHook: wrapPlayer method found: ${wrapPlayerMethod != null}")
                    }
                    
                    val bukkitAdapterClass = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter")
                    if (adaptLocationMethod == null) {
                        // Пробуем разные методы для преобразования Location
                        // В WorldEdit 7 основной метод adapt(Location)
                        adaptLocationMethod = try {
                            bukkitAdapterClass.getMethod("adapt", Location::class.java)
                        } catch (e0: NoSuchMethodException) {
                            try {
                                bukkitAdapterClass.getMethod("asLocation", Location::class.java)
                            } catch (e1: NoSuchMethodException) {
                                try {
                                    // Пробуем asBlockVector3
                                    bukkitAdapterClass.getMethod("asBlockVector3", Location::class.java)
                                } catch (e2: NoSuchMethodException) {
                                    try {
                                        // Пробуем asBlockVector
                                        bukkitAdapterClass.getMethod("asBlockVector", Location::class.java)
                                    } catch (e3: NoSuchMethodException) {
                                        try {
                                            // Пробуем toVector
                                            bukkitAdapterClass.getMethod("toVector", Location::class.java)
                                        } catch (e4: NoSuchMethodException) {
                                            plugin.logger.warning("WorldGuardHook: Could not find adaptLocation method. Available methods: ${bukkitAdapterClass.methods.filter { it.parameterCount == 1 && it.parameterTypes[0] == Location::class.java }.joinToString { it.name }}")
                                            null
                                        }
                                    }
                                }
                            }
                        }
//                        plugin.logger.info("WorldGuardHook: adaptLocation method found: ${adaptLocationMethod != null}, method name: ${adaptLocationMethod?.name}")
                    }
                    
                    // Используем уже существующий regionContainer для получения класса
                    if (createQueryMethod == null && regionContainer != null) {
                        try {
                            createQueryMethod = regionContainer!!.javaClass.getMethod("createQuery")
                            //plugin.logger.info("WorldGuardHook: createQuery method found: ${createQueryMethod != null}")
                        } catch (e: Exception) {
                            //plugin.logger.warning("WorldGuardHook: Failed to get createQuery method: ${e.message}")
                        }
                    }
                    
                    // Для RegionQuery нужно сначала создать query, чтобы получить его класс
                    if ((testStateMethod == null || getApplicableRegionsMethod == null) && createQueryMethod != null && regionContainer != null) {
                        try {
                            val query = createQueryMethod!!.invoke(regionContainer)
                            val regionQueryClass = query.javaClass
                            
                            if (testStateMethod == null) {
                                // Пробуем найти метод testState с правильными параметрами
                                val methods = regionQueryClass.methods.filter { 
                                    it.name == "testState" && it.parameterCount == 3
                                }
                                if (methods.isNotEmpty()) {
                                    testStateMethod = methods[0]
                                    //plugin.logger.info("WorldGuardHook: testState method found: ${testStateMethod != null}, signature: ${testStateMethod?.parameterTypes?.joinToString { it.simpleName }}")
                                } else {
                                    //plugin.logger.warning("WorldGuardHook: testState method not found. Available methods: ${regionQueryClass.methods.filter { it.name.contains("test") || it.name.contains("State") }.joinToString { it.name }}")
                                }
                            }
                            
                            if (getApplicableRegionsMethod == null) {
                                // Пробуем найти метод getApplicableRegions
                                val methods = regionQueryClass.methods.filter { 
                                    it.name == "getApplicableRegions" && it.parameterCount == 1
                                }
                                if (methods.isNotEmpty()) {
                                    getApplicableRegionsMethod = methods[0]
                                    //plugin.logger.info("WorldGuardHook: getApplicableRegions method found: ${getApplicableRegionsMethod != null}, signature: ${getApplicableRegionsMethod?.parameterTypes?.joinToString { it.simpleName }}")
                                } else {
                                    //plugin.logger.warning("WorldGuardHook: getApplicableRegions method not found. Available methods: ${regionQueryClass.methods.filter { it.name.contains("Region") || it.name.contains("Applicable") }.joinToString { it.name }}")
                                }
                            }
                        } catch (e: Exception) {
                            plugin.logger.warning("WorldGuardHook: Failed to get RegionQuery methods: ${e.message}")
                            e.printStackTrace()
                        }
                    }
                    
                    if (flagBuild == null || flagInteract == null) {
                        try {
                            // Пробуем получить класс Flags через classloader WorldGuard плагина
                            val flagsClass = if (wgPlugin != null) {
                                wgPlugin!!.javaClass.classLoader.loadClass("com.sk89q.worldguard.protection.flags.Flags")
                            } else {
                                Class.forName("com.sk89q.worldguard.protection.flags.Flags")
                            }
                            if (flagBuild == null) {
                                flagBuild = flagsClass.getField("BUILD").get(null)
                            }
                            if (flagInteract == null) {
                                flagInteract = flagsClass.getField("INTERACT").get(null)
                            }
                            //plugin.logger.info("WorldGuardHook: Flags found: BUILD=${flagBuild != null}, INTERACT=${flagInteract != null}")
                        } catch (e: Exception) {
                            plugin.logger.warning("WorldGuardHook: Failed to get Flags: ${e.message}")
                            e.printStackTrace()
                        }
                    }
                    
                    // Проверяем, что все методы были успешно получены
                    if (wrapPlayerMethod != null && adaptLocationMethod != null && testStateMethod != null && createQueryMethod != null && getApplicableRegionsMethod != null && flagBuild != null && flagInteract != null) {
                        present = true
                        //plugin.logger.info("WorldGuardHook: Successfully reinitialized all methods")
                    } else {
                        //plugin.logger.warning("WorldGuardHook: Some methods still missing after reinitialize: wrapP=${wrapPlayerMethod != null}, adaptL=${adaptLocationMethod != null}, testS=${testStateMethod != null}, createQ=${createQueryMethod != null}, getAppReg=${getApplicableRegionsMethod != null}, fBuild=${flagBuild != null}, fInteract=${flagInteract != null}")
                    }
                }
            }
        } catch (e: Exception) {
            //plugin.logger.warning("WorldGuardHook: Failed to reinitialize: ${e.message}")
            e.printStackTrace()
        }
    }

    fun canBuild(player: Player, loc: Location): Boolean {
        //plugin.logger.info("WorldGuard canBuild: Checking for player ${player.name} at ${loc.blockX},${loc.blockY},${loc.blockZ}")
        
        // Если методы не были найдены при инициализации, попробуем инициализировать снова
        if (!present && (wrapPlayerMethod == null || adaptLocationMethod == null || testStateMethod == null || createQueryMethod == null)) {
            //plugin.logger.info("WorldGuard canBuild: Methods not found, attempting to reinitialize...")
            tryReinitialize()
        }
        
        // Если WorldGuard не инициализирован или нет методов - разрешаем
        if (allowIfMissing(player, loc)) {
            //plugin.logger.info("WorldGuard canBuild: allowIfMissing returned true, allowing build")
            return true
        }
        if (player.hasPermission(BYPASS_PERMISSION)) {
            //plugin.logger.info("WorldGuard canBuild: Player has bypass permission, allowing build")
            return true
        }
        
        return try {
            val query = createQueryMethod!!.invoke(regionContainer)
            val localPlayer = wrapPlayerMethod!!.invoke(wgPlugin, player)
            
            // Используем адаптер для получения локации
            val location = adaptLocationMethod!!.invoke(null, loc)

            // Если это мир "spawn", мы хотим строгую проверку WorldGuard.
            // В других мирах, если пользователь хочет разрешить строительство везде, где нет регионов (wilderness),
            // WorldGuard по умолчанию разрешает это (кроме глобальных регионов с deny).
            // ManulDrugs полагается на WorldGuard. Если WG разрешает, мы разрешаем.

            // Проверяем наличие регионов
            val regions = getApplicableRegionsMethod!!.invoke(query, location)
            val sizeMethod = regions.javaClass.getMethod("size")
            val regionCount = sizeMethod.invoke(regions) as Int
            
            //plugin.logger.info("WorldGuard canBuild: Found $regionCount regions for player ${player.name} at ${loc.blockX},${loc.blockY},${loc.blockZ}")
            
            if (regionCount == 0) {
                return true
            }
            
            // Пробуем использовать testBuild метод
            var buildAllowed = false
            var testBuildUsed = false
            try {
                val testBuildMethod = query.javaClass.methods.find { 
                    it.name == "testBuild" && it.parameterCount == 3 
                }
                if (testBuildMethod != null) {
                    val testBuildResult = testBuildMethod.invoke(query, location, localPlayer, null as Any?)
                    if (testBuildResult is Boolean) {
                        buildAllowed = testBuildResult
                        testBuildUsed = true
                        //plugin.logger.info("WorldGuard canBuild: testBuild returned $buildAllowed")
                    }
                }
            } catch (e: Exception) {
                // Игнорируем
            }
            
            // Если testBuild не доступен, используем testState
            if (!testBuildUsed) {
                // Fix argument type mismatch: testState takes varargs StateFlag...
                val stateFlagClass = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag")
                val flagsArray = java.lang.reflect.Array.newInstance(stateFlagClass, 1)
                java.lang.reflect.Array.set(flagsArray, 0, flagBuild)
                
                val result: Any? = testStateMethod!!.invoke(query, location, localPlayer, flagsArray)
                
                buildAllowed = when {
                    result == null -> {
                        // Проверяем владельцев регионов
                        try {
                            var isOwnerOrMember = false
                            val iteratorMethod = regions.javaClass.methods.find { it.name == "iterator" }
                            if (iteratorMethod != null) {
                                val iterator = iteratorMethod.invoke(regions)
                                val hasNextMethod = iterator.javaClass.methods.find { it.name == "hasNext" }
                                val nextMethod = iterator.javaClass.methods.find { it.name == "next" }
                                
                                while (hasNextMethod?.invoke(iterator) == true && !isOwnerOrMember) {
                                    val region = nextMethod?.invoke(iterator)
                                    if (region != null) {
                                        // Проверяем имя региона - если это __global__, разрешаем
                                        try {
                                            val getIdMethod = region.javaClass.methods.find { it.name == "getId" }
                                            if (getIdMethod != null) {
                                                val regionId = getIdMethod.invoke(region) as? String
                                                //plugin.logger.info("WorldGuard canBuild: Checking region: $regionId")
                                                if (regionId == "__global__") {
                                                    //plugin.logger.info("WorldGuard canBuild: Region is __global__, allowing build")
                                                    isOwnerOrMember = true
                                                    break
                                                }
                                            }
                                        } catch (e: Exception) {
                                            plugin.logger.warning("WorldGuard canBuild: Failed to get region ID: ${e.message}")
                                        }
                                        
                                        val getOwnersMethod = region.javaClass.methods.find { it.name == "getOwners" }
                                        val getMembersMethod = region.javaClass.methods.find { it.name == "getMembers" }
                                        
                                        if (getOwnersMethod != null) {
                                            val owners = getOwnersMethod.invoke(region)
                                            val containsMethod = owners.javaClass.methods.find { 
                                                it.name == "contains" && it.parameterCount == 1 
                                            }
                                            if (containsMethod != null) {
                                                val playerUniqueId = player.uniqueId
                                                val playerName = player.name
                                                val isOwner = containsMethod.invoke(owners, playerUniqueId) == true ||
                                                    containsMethod.invoke(owners, playerName) == true
                                                //plugin.logger.info("WorldGuard canBuild: Player ${player.name} is owner: $isOwner")
                                                if (isOwner) {
                                                    isOwnerOrMember = true
                                                    break
                                                }
                                            }
                                        }
                                        
                                        if (!isOwnerOrMember && getMembersMethod != null) {
                                            val members = getMembersMethod.invoke(region)
                                            val containsMethod = members.javaClass.methods.find { 
                                                it.name == "contains" && it.parameterCount == 1 
                                            }
                                            if (containsMethod != null) {
                                                val playerUniqueId = player.uniqueId
                                                val playerName = player.name
                                                val isMember = containsMethod.invoke(members, playerUniqueId) == true ||
                                                    containsMethod.invoke(members, playerName) == true
                                                //plugin.logger.info("WorldGuard canBuild: Player ${player.name} is member: $isMember")
                                                if (isMember) {
                                                    isOwnerOrMember = true
                                                    break
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            //plugin.logger.info("WorldGuard canBuild: Final isOwnerOrMember result: $isOwnerOrMember")
                            isOwnerOrMember
                        } catch (e: Exception) {
                            plugin.logger.warning("WorldGuard canBuild: Failed to check owners: ${e.message}")
                            e.printStackTrace()
                            false
                        }
                    }
                    result is Boolean -> result
                    else -> {
                        try {
                            val stateFlagStateClass = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag\$State")
                            val allowValue = stateFlagStateClass.getField("ALLOW").get(null)
                            val denyValue = stateFlagStateClass.getField("DENY").get(null)
                            if (result == denyValue) {
                                false
                            } else {
                                result == allowValue
                            }
                        } catch (e: Exception) {
                            false
                        }
                    }
                }
            }
            
            //plugin.logger.info("WorldGuard canBuild: Final result $buildAllowed for player ${player.name}")
            buildAllowed
        } catch (e: Exception) {
            plugin.logger.warning("WorldGuard canBuild: Exception occurred: ${e.message}")
            e.printStackTrace()
            // В случае ошибки разрешаем (чтобы не блокировать игру)
            true
        }
    }

    fun canInteract(player: Player, loc: Location): Boolean {
        if (allowIfMissing(player, loc)) return true
        if (player.hasPermission(BYPASS_PERMISSION)) return true
        
        return try {
            val query = createQueryMethod!!.invoke(regionContainer)
            val localPlayer = wrapPlayerMethod!!.invoke(wgPlugin, player)
            // Используем адаптер для получения локации
            val worldEditLoc = adaptLocationMethod!!.invoke(null, loc)
            
            // Fix argument type mismatch: testState takes varargs StateFlag...
            val stateFlagClass = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag")
            val flagsArray = java.lang.reflect.Array.newInstance(stateFlagClass, 1)
            java.lang.reflect.Array.set(flagsArray, 0, flagInteract)
            
            val result = testStateMethod!!.invoke(query, worldEditLoc, localPlayer, flagsArray)
            
            // testState возвращает StateFlag.State (ALLOW, DENY, или null)
            if (result == null) {
                // Если флаг не установлен, разрешаем по умолчанию
                true
            } else {
                val stateFlagStateClass = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag\$State")
                val allowValue = stateFlagStateClass.getField("ALLOW").get(null)
                result == allowValue
            }
        } catch (e: Exception) {
            // В случае ошибки разрешаем (чтобы не блокировать взаимодействие из-за ошибок)
            true
        }
    }

    /**
     * Checks if the location is inside any WorldGuard region.
     */
    fun isInRegion(loc: Location): Boolean {
        val createQ = createQueryMethod
        val adaptL = adaptLocationMethod
        val getAppReg = getApplicableRegionsMethod
        val rc = regionContainer
        
        if (!present || worldGuard == null || rc == null || 
            adaptL == null || createQ == null || 
            getAppReg == null) {
            //plugin.logger.warning("WorldGuard isInRegion: Methods not available. present=$present, worldGuard=${worldGuard != null}, rc=${rc != null}, adaptL=${adaptL != null}, createQ=${createQ != null}, getAppReg=${getAppReg != null}")
            return false
        }
        
        return try {
            val query = createQ.invoke(rc)
            val worldEditLoc = adaptL.invoke(null, loc)
            val regions = getAppReg.invoke(query, worldEditLoc)
            val sizeMethod = regions.javaClass.getMethod("size")
            val regionCount = sizeMethod.invoke(regions) as Int
            val result = regionCount > 0
            //plugin.logger.info("WorldGuard isInRegion: Found $regionCount regions at ${loc.blockX},${loc.blockY},${loc.blockZ}, result=$result")
            //System.out.println("[ManulDrugs] WorldGuard isInRegion: Found $regionCount regions at ${loc.blockX},${loc.blockY},${loc.blockZ}, result=$result")
            result
        } catch (e: Exception) {
            //plugin.logger.warning("WorldGuard isInRegion: Exception occurred: ${e.message}")
            e.printStackTrace()
            false
        }
    }
}
