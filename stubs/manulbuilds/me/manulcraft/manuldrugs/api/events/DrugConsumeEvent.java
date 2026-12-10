package me.manulcraft.manuldrugs.api.events;

import me.manulcraft.manuldrugs.api.drugs.Drug;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public class DrugConsumeEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Player player;
    private final Drug drug;

    public DrugConsumeEvent(Player player, Drug drug) {
        this.player = player;
        this.drug = drug;
    }

    public Player getPlayer() {
        return player;
    }

    public Drug getDrug() {
        return drug;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
