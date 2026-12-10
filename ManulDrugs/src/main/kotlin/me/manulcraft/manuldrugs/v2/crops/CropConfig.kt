package me.manulcraft.manuldrugs.v2.crops

import org.bukkit.Material

/**
 * Configuration holder for a single crop type loaded from crops.yml.
 */
class CropConfig(
    private val definition: CropDefinition
) {
    fun getId(): String = definition.id
    
    fun getGrowTimeSeconds(): Int = definition.growTimeSeconds
    
    fun getDefinition(): CropDefinition = definition
    
    fun getItems(): CropDefinition.Items? = definition.items
    
    fun getStages(): List<CropDefinition.Stage> = definition.stages
    
    fun getMatureDrops(): List<CropDefinition.DropEntry> = definition.matureDrops
    
    fun getImmatureDrops(): List<CropDefinition.DropEntry> = definition.immatureDrops
    
    fun getDisplayName(russian: Boolean): String {
        return if (russian) definition.names.ru else definition.names.en
    }
    
    fun getGenitive(russian: Boolean): String {
        return if (russian) definition.names.genitiveRu else definition.names.en
    }
    
    fun getAccusative(russian: Boolean): String {
        return if (russian) definition.names.accusativeRu else definition.names.en
    }
    
    fun getNominative(russian: Boolean): String {
        return getDisplayName(russian)
    }
    
    fun getLowerMaterials(): Set<Material> {
        return definition.stages
            .mapNotNull { it.lower.material }
            .toSet()
    }
    
    fun getUpperMaterials(): Set<Material> {
        return definition.stages
            .filter { it.doubleBlock }
            .mapNotNull { it.upper?.material }
            .toSet()
    }
}

