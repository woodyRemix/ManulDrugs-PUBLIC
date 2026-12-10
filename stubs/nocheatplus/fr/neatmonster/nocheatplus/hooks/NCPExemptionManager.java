package fr.neatmonster.nocheatplus.hooks;

import fr.neatmonster.nocheatplus.checks.CheckType;
import org.bukkit.entity.Player;

public final class NCPExemptionManager {
    private NCPExemptionManager() {}

    public static boolean isExempted(Player player, CheckType type) {
        return false;
    }

    public static void exemptPermanently(Player player, CheckType type) {}

    public static void unexempt(Player player, CheckType type) {}
}
