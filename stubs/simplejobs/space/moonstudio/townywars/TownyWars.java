package space.moonstudio.townywars;

import org.bukkit.entity.Player;

public final class TownyWars {
    private static final TownyWars INSTANCE = new TownyWars();
    public final WarManager warManager = new WarManager();

    public static TownyWars getInstance() {
        return INSTANCE;
    }

    public static final class WarManager {
        public boolean isPlayerInWar(Player player) {
            return false;
        }
    }
}
