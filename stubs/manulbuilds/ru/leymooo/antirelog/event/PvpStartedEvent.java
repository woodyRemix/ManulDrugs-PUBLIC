package ru.leymooo.antirelog.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public class PvpStartedEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Player attacker;
    private final Player defender;

    public PvpStartedEvent(Player attacker, Player defender) {
        this.attacker = attacker;
        this.defender = defender;
    }

    public Player getAttacker() {
        return attacker;
    }

    public Player getDefender() {
        return defender;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
