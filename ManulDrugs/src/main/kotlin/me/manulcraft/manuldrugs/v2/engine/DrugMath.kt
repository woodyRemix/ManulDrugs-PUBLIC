package me.manulcraft.manuldrugs.v2.engine

import me.manulcraft.manuldrugs.v2.model.Clamp

object DrugMath {
    fun computeTierFromHigh(high010: Int): Int {
        // Spec: if High=0 => tier 1, High=1 => tier 2 ... (tier=High+1)
        // High is clamped 0..10, but tiers exist only 1..10 -> clamp tier as well.
        return (high010 + 1).coerceIn(1, 10)
    }

    fun tierPenaltyFromTolerance(tolerance010: Int, tierPenaltyByPoint: Map<Int, Int>): Int {
        return tierPenaltyByPoint[tolerance010] ?: 0
    }

    fun durationMultiplierFromTolerance(tolerance010: Int, durationPenaltyByPoint: Map<Int, Double>): Double {
        val penalty = durationPenaltyByPoint[tolerance010] ?: 0.0
        return (1.0 - penalty).coerceIn(0.0, 1.0)
    }

    fun finalTier(high010: Int, tolerance010: Int, tierPenaltyByPoint: Map<Int, Int>): Int {
        val baseTier = computeTierFromHigh(high010)
        val penalty = tierPenaltyFromTolerance(tolerance010, tierPenaltyByPoint)
        return (baseTier - penalty).coerceAtLeast(1)
    }

    fun clampScore(v: Int): Int = Clamp.score010(v)
}


